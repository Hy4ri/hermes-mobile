package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.ModelOptionsResponse
import com.m57.hermescontrol.data.model.PickerFallbackRoute
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.contract.ModelOptionsParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement

/** Issue #1164: profile-configured inventory; never pass a live chat session override. */
class ModelOptionsRepository(
    private val connected: () -> Boolean = {
        HermesWsClient.connectionStatus.value == ConnectionStatus.CONNECTED
    },
    private val request: suspend (ModelOptionsParams) -> JsonElement = { params ->
        HermesWsClient.call(RpcMethods.MODEL_OPTIONS, params, suppressErrorEvent = true)
    },
    private val rest: suspend (Boolean, Boolean, Boolean) -> NetworkResult<ModelOptionsResponse> =
        { refresh, includeUnconfigured, pickerUsage ->
            safeApiRead {
                ApiClient.hermesApi.getModelOptions(
                    refresh = refresh,
                    includeUnconfigured = includeUnconfigured,
                    pickerUsage = pickerUsage,
                )
            }
        },
) {
    suspend fun load(
        refresh: Boolean = false,
        includeUnconfigured: Boolean = false,
        pickerUsage: Boolean = false,
    ): NetworkResult<ModelOptionsResponse> {
        currentCoroutineContext().ensureActive()
        if (connected()) {
            try {
                val json =
                    request(
                        ModelOptionsParams(
                            refresh = refresh,
                            includeUnconfigured = includeUnconfigured,
                            pickerUsage = pickerUsage.takeIf { it },
                        ),
                    )
                return NetworkResult.Success(OkHttpProvider.json.decodeFromJsonElement<ModelOptionsResponse>(json))
            } catch (e: CancellationException) {
                // A disconnected socket may cancel the independent RPC deferred. Only fall back
                // if the screen's own coroutine is still active; never swallow caller cancellation.
                currentCoroutineContext().ensureActive()
            } catch (_: Exception) {
                // Older gateways and malformed payloads keep the existing HTTP behavior.
            }
        }
        currentCoroutineContext().ensureActive()
        return rest(refresh, includeUnconfigured, pickerUsage)
    }

    /**
     * Read the active session's serving fallback route (`model.options` with `session_id`)
     * without mutating the shared profile-scoped [ModelCatalogStore] (#1164).
     */
    suspend fun loadSessionServingFallback(sessionId: String): PickerFallbackRoute? {
        currentCoroutineContext().ensureActive()
        if (!connected()) return null
        return try {
            val json =
                request(
                    ModelOptionsParams(
                        sessionId = sessionId,
                        explicitOnly = true,
                    ),
                )
            OkHttpProvider.json.decodeFromJsonElement<ModelOptionsResponse>(json).servingFallback
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (_: Exception) {
            null
        }
    }
}
