package com.m57.hermescontrol.data.repository

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.GeminiLiveModelsResponse
import com.m57.hermescontrol.data.model.VoiceLiveHistoryMessage
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.data.model.VoiceLiveReleaseOutcome
import com.m57.hermescontrol.data.model.VoiceLiveReleaseRequest
import com.m57.hermescontrol.data.model.VoiceLiveReleaseResponse
import com.m57.hermescontrol.data.model.VoiceLiveSessionRequest
import com.m57.hermescontrol.data.model.VoiceLiveSessionResponse
import com.m57.hermescontrol.data.model.VoiceLiveStatusResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.TokenRefreshAuthenticator
import com.m57.hermescontrol.data.remote.mapHttpError
import kotlinx.coroutines.CancellationException
import retrofit2.Response
import java.io.IOException

/**
 * REST client for the gateway's Live Voice broker (`/api/audio/voice-live` routes).
 *
 * The gateway owns every vendor credential: it reports engine readiness, mints single-use
 * WebSocket grants or exchanges GPT-Live's SDP offer, and releases a session on hang-up. Every
 * call pins the [DataScope] it was issued for so a later connection/profile switch cannot send
 * another profile's release or status request; release also fires at most once per `release_id`.
 */
open class VoiceLiveRepository(
    private val scopeProvider: () -> DataScope? = { runCatching { AuthManager.currentDataScope() }.getOrNull() },
    private val serviceProvider: suspend (DataScope, Long) -> HermesApiService = ::scopedService,
) {
    open suspend fun fetchStatus(scope: DataScope? = scopeProvider()): NetworkResult<VoiceLiveStatusResponse> {
        val captured = scope ?: return missingScope()
        val result =
            apiCall {
                serviceProvider(captured, DEFAULT_TIMEOUT_MS).getVoiceLiveStatus(captured.profileForRequest())
            }
        return when (result) {
            is NetworkResult.Success -> NetworkResult.Success(result.data.normalized())
            is NetworkResult.Failure -> result
        }
    }

    open suspend fun createSession(
        engine: VoiceLiveMode,
        sdp: String = "",
        history: List<VoiceLiveHistoryMessage> = emptyList(),
        model: String? = null,
        voice: String? = null,
        resumeHandle: String = "",
        noSearch: Boolean = false,
        scope: DataScope? = scopeProvider(),
        timeoutMs: Long = SESSION_TIMEOUT_MS,
    ): NetworkResult<VoiceLiveSessionResponse> {
        require(engine.isLiveEngine) { "Not a live voice engine: ${engine.wire}" }
        val captured = scope ?: return missingScope()
        val body =
            VoiceLiveSessionRequest(
                engine = engine.wire,
                sdp = sdp,
                history = history.takeIf { it.isNotEmpty() },
                model = model?.takeIf { it.isNotBlank() },
                voice = voice?.takeIf { it.isNotBlank() },
                resumeHandle = resumeHandle,
                noSearch = noSearch,
            )
        return apiCall {
            serviceProvider(captured, timeoutMs).createVoiceLiveSession(body, captured.profileForRequest())
        }
    }

    /**
     * End the session [releaseId] names at hang-up. The caller passes the opening call's captured
     * [scope] so a profile switch mid-call still releases against the profile that opened it.
     * Fires at most once per non-blank id; an older gateway without the route (404/405) answers
     * `unknown` instead of failing the hang-up.
     */
    open suspend fun releaseSession(
        engine: VoiceLiveMode,
        releaseId: String,
        scope: DataScope? = scopeProvider(),
    ): NetworkResult<VoiceLiveReleaseResponse> {
        if (releaseId.isBlank()) {
            return NetworkResult.Success(VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.UNKNOWN))
        }
        val shouldSend = synchronized(releaseLock) { releasedIds.add(releaseId) }
        if (!shouldSend) {
            return NetworkResult.Success(VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.UNKNOWN))
        }
        val captured = scope ?: return missingScope()
        val result =
            apiCall {
                serviceProvider(captured, RELEASE_TIMEOUT_MS)
                    .releaseVoiceLiveSession(
                        VoiceLiveReleaseRequest(engine = engine.wire, releaseId = releaseId),
                        captured.profileForRequest(),
                    )
            }
        return when (result) {
            is NetworkResult.Success -> {
                result
            }

            is NetworkResult.Failure -> {
                val code = (result.error as? NetworkError.Http)?.code
                if (code == 404 || code == 405) {
                    NetworkResult.Success(
                        VoiceLiveReleaseResponse(ok = true, outcome = VoiceLiveReleaseOutcome.UNKNOWN),
                    )
                } else {
                    result
                }
            }
        }
    }

    open suspend fun fetchGeminiModels(
        includeAll: Boolean = false,
        scope: DataScope? = scopeProvider(),
    ): NetworkResult<GeminiLiveModelsResponse> {
        val captured = scope ?: return missingScope()
        return apiCall {
            serviceProvider(captured, DEFAULT_TIMEOUT_MS)
                .getGeminiLiveModels(includeAll = includeAll, profile = captured.profileForRequest())
        }
    }

    private val releaseLock = Any()
    private val releasedIds = HashSet<String>()

    private fun DataScope.profileForRequest(): String? = activeProfileId.takeIf { it.isNotBlank() }

    private suspend fun <T> apiCall(call: suspend () -> Response<T>): NetworkResult<T> =
        try {
            val response = call()
            if (response.isSuccessful) {
                val body = response.body()
                if (body != null) {
                    NetworkResult.Success(body)
                } else {
                    NetworkResult.Failure(
                        NetworkError.Unknown(
                            "Empty response from gateway",
                            IllegalStateException("empty body"),
                        ),
                    )
                }
            } else {
                val errorBody = runCatching { response.errorBody()?.string() }.getOrNull()
                NetworkResult.Failure(mapHttpError(response.code(), errorBody))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            NetworkResult.Failure(
                NetworkError.Connection(
                    "Network connection failure: ${e.message ?: "Unknown connection error"}",
                    e,
                ),
            )
        } catch (e: Exception) {
            NetworkResult.Failure(
                NetworkError.Unknown(
                    "An unexpected error occurred: ${e.localizedMessage ?: e.message}",
                    e,
                ),
            )
        }

    private fun <T> missingScope(): NetworkResult<T> =
        NetworkResult.Failure(
            NetworkError.Unknown(
                "No active gateway connection",
                IllegalStateException("missing data scope"),
            ),
        )

    companion object {
        /** Above the gateway's whole-start budget (`live_auth.STARTUP_BUDGET_S`, 40 s). */
        const val SESSION_TIMEOUT_MS = 45_000L
        const val DEFAULT_TIMEOUT_MS = 20_000L
        const val RELEASE_TIMEOUT_MS = 15_000L

        /**
         * The bearer token for the gateway [scope] names, or null when it signs in with a cookie. A hang-up can
         * release its session after a gateway switch, so the selected gateway's auth mode and token never
         * stand in for another gateway's.
         */
        internal fun bearerFor(scope: DataScope): String? {
            val profile = checkVoiceOwner(scope)
            val gated =
                profile.wsAuthParam?.let { it == "ticket" }
                    ?: (AuthManager.getSelectedProfileId() == profile.id && AuthManager.isGatedMode())
            val token = if (gated) null else AuthManager.getProfileToken(profile.id)
            // Account edits may race the keychain read. Never substitute the newly selected gateway's token.
            checkVoiceOwner(scope)
            return token
        }

        private fun checkVoiceOwner(scope: DataScope): ConnectionProfile {
            val profile = AuthManager.getConnectionProfiles().firstOrNull { it.id == scope.connectionProfileId }
            checkNotNull(profile) { "Voice connection was removed" }
            val endpoint = ServerEndpoint.parseForBuild(scope.baseUrl).baseUrl
            check(ServerEndpoint.parseForBuild(profile.resolvedBaseUrl).baseUrl == endpoint) {
                "Voice connection changed servers"
            }
            check(AuthManager.authGenerationFlow.value == scope.inMemoryAuthGeneration) { "Voice login changed" }
            return profile
        }

        private suspend fun scopedService(
            scope: DataScope,
            timeoutMs: Long,
        ): HermesApiService {
            val endpoint = ServerEndpoint.parseForBuild(scope.baseUrl).baseUrl
            val token = bearerFor(scope)
            val cookies =
                if (CookieManager.isInitialized()) {
                    CookieManager.cookieJar.snapshotForRequest(scope.connectionProfileId, endpoint)
                } else {
                    emptyList()
                }
            val service =
                ApiClient.createScopedService(
                    scope = scope,
                    token = token,
                    cookies = cookies,
                    requestTimeoutMs = timeoutMs,
                    authenticator = TokenRefreshAuthenticator,
                )
            checkVoiceOwner(scope)
            return service
        }
    }
}
