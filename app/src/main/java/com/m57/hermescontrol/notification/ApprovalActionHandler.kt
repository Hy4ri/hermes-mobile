package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.ApprovalRespondParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Result of answering an approval from the notification shade. */
internal enum class ApprovalActionOutcome {
    /** A modern response frame was queued on the socket. This is not server acceptance. */
    SENT,

    /** The gateway confirmed it resolved the pending approval (legacy `approval.respond`). */
    RESOLVED,

    /** The request is no longer open (answered, cancelled, or unknown after a restart). */
    STALE,

    /** The profile changed since the alert; the action must not apply. */
    SCOPE_CHANGED,

    /** No live socket for the connection that delivered the request. */
    DISCONNECTED,

    /** The send failed or the gateway did not confirm. */
    FAILED,

    /** App lock is on or the choice is not allowed for this request. */
    REFUSED,
}

/** Transport seam so the action rules are unit-testable without a socket. */
internal interface ApprovalTransport {
    val isConnected: Boolean
    val generation: Int

    fun respondServerRequest(
        id: String,
        result: JsonElement,
    ): Boolean

    fun respondServerRequestOnSocket(
        id: String,
        result: JsonElement,
        expectedGeneration: Int,
    ): Boolean = generation == expectedGeneration && respondServerRequest(id, result)

    /** Number of approvals the gateway reports as resolved. */
    suspend fun respondLegacy(params: ApprovalRespondParams): Int

    suspend fun respondLegacyOnSocket(
        params: ApprovalRespondParams,
        expectedGeneration: Int,
    ): Int = if (generation == expectedGeneration) respondLegacy(params) else 0
}

internal class HermesApprovalTransport(
    private val owner: DataScope,
) : ApprovalTransport {
    override val isConnected: Boolean get() = HermesWsClient.isConnected
    override val generation: Int get() = HermesWsClient.connectionGeneration

    override fun respondServerRequest(
        id: String,
        result: JsonElement,
    ): Boolean = respondServerRequestOnSocket(id, result, generation)

    override fun respondServerRequestOnSocket(
        id: String,
        result: JsonElement,
        expectedGeneration: Int,
    ): Boolean = HermesWsClient.respondToServerRequestOnSocket(id, result, owner, expectedGeneration)

    override suspend fun respondLegacy(params: ApprovalRespondParams): Int = respondLegacyOnSocket(params, generation)

    override suspend fun respondLegacyOnSocket(
        params: ApprovalRespondParams,
        expectedGeneration: Int,
    ): Int {
        val result =
            HermesWsClient.callOnSocket(
                RpcMethods.APPROVAL_RESPOND,
                params,
                owner,
                expectedGeneration,
                timeoutMs = 5_000L,
                suppressErrorEvent = true,
            )
        return parseApprovalRespondResolvedCount(result)
    }
}

internal fun parseApprovalRespondResolvedCount(result: JsonElement?): Int {
    val obj = result as? JsonObject ?: return 0
    val resolved = obj["resolved"] as? JsonPrimitive
    resolved?.intOrNull?.let { return it }
    if (resolved?.booleanOrNull == true) return 1
    // Canonical session authority answers `approval.respond` with `{status: "resolved"|"already_resolved", prompt_id}`.
    val status = (obj["status"] as? JsonPrimitive)?.content
    return if (status == "resolved") 1 else 0
}

/**
 * Shared state for request notifications: the open notices and a signal to
 * the chat UI when the shade already answered one.
 */
internal object RequestNoticeCoordinator {
    val notices = PendingRequestNotices()

    private val answered = MutableSharedFlow<String>(extraBufferCapacity = 16)
    private val actionTokens = ConcurrentHashMap<String, Pair<String, String>>()

    /** JSON-RPC ids of server requests answered from a notification. */
    val answeredServerRequests: SharedFlow<String> = answered.asSharedFlow()

    fun publishAnswered(serverRequestId: String) {
        answered.tryEmit(serverRequestId)
    }

    fun issueActionToken(
        key: String,
        choice: String,
    ): String {
        val token = UUID.randomUUID().toString()
        actionTokens[token] = key to choice
        return token
    }

    fun resolveActionToken(token: String): Pair<String, String>? = actionTokens[token]

    fun revokeActionsForKey(key: String) {
        actionTokens.entries.removeIf { it.value.first == key }
    }

    fun clearActions() {
        actionTokens.clear()
    }
}

internal object ApprovalActionHandler {
    private val responding = ConcurrentHashMap.newKeySet<String>()

    const val CHOICE_ONCE = "once"
    const val CHOICE_DENY = "deny"

    /**
     * Answer exactly the request named by [key] with "once" or "deny".
     * Only those two choices exist here: no session, permanent, or allow-all.
     */
    suspend fun handle(
        key: String,
        choice: String,
        currentScopeId: String,
        appLocked: Boolean,
        transport: ApprovalTransport,
        notices: PendingRequestNotices = RequestNoticeCoordinator.notices,
    ): ApprovalActionOutcome {
        if (!responding.add(key)) return ApprovalActionOutcome.STALE
        try {
            if (appLocked) return ApprovalActionOutcome.REFUSED
            if (choice != CHOICE_ONCE && choice != CHOICE_DENY) return ApprovalActionOutcome.REFUSED
            val (notice, generation) = notices.find(key) ?: return ApprovalActionOutcome.STALE
            if (!notice.answerable) return ApprovalActionOutcome.REFUSED
            if (choice == CHOICE_ONCE && !notice.canApproveOnce) return ApprovalActionOutcome.REFUSED
            if (choice == CHOICE_DENY && !notice.canDeny) return ApprovalActionOutcome.REFUSED
            if (notice.scopeId != currentScopeId) return ApprovalActionOutcome.SCOPE_CHANGED
            // Request ids belong to the socket that delivered them.
            if (!transport.isConnected || transport.generation != generation) {
                return ApprovalActionOutcome.DISCONNECTED
            }

            val serverRequestId = notice.serverRequestId
            if (serverRequestId != null) {
                val queued =
                    notices.postIfOpen(key, generation) {
                        val sent =
                            transport.respondServerRequestOnSocket(
                                serverRequestId,
                                buildJsonObject {
                                    put("choice", choice)
                                    put("all", false)
                                },
                                generation,
                            )
                        if (sent) notices.close(key)
                        sent
                    }
                if (!queued) {
                    return if (notices.find(key) ==
                        null
                    ) {
                        ApprovalActionOutcome.STALE
                    } else {
                        ApprovalActionOutcome.FAILED
                    }
                }
                RequestNoticeCoordinator.revokeActionsForKey(key)
                RequestNoticeCoordinator.publishAnswered(serverRequestId)
                return ApprovalActionOutcome.SENT
            }

            val sessionId = notice.sessionId ?: return ApprovalActionOutcome.REFUSED
            val requestId = notice.legacyRequestId ?: return ApprovalActionOutcome.REFUSED
            val resolved =
                try {
                    transport.respondLegacyOnSocket(
                        ApprovalRespondParams(
                            sessionId = sessionId,
                            choice = choice,
                            all = false,
                            requestId = requestId,
                        ),
                        generation,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return ApprovalActionOutcome.FAILED
                }
            if (resolved <= 0 || notices.find(key) == null || transport.generation != generation) {
                // The gateway no longer holds this approval or the socket/notice retired while awaiting.
                notices.close(key)
                RequestNoticeCoordinator.revokeActionsForKey(key)
                return ApprovalActionOutcome.STALE
            }
            notices.close(key)
            RequestNoticeCoordinator.revokeActionsForKey(key)
            return ApprovalActionOutcome.RESOLVED
        } finally {
            responding.remove(key)
        }
    }
}
