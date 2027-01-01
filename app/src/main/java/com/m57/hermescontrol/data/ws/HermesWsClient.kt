package com.m57.hermescontrol.data.ws

import android.util.Log
import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ReplyToTarget
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import com.m57.hermescontrol.data.ws.contract.CanonicalAttachment
import com.m57.hermescontrol.data.ws.contract.ClientCapabilitiesParams
import com.m57.hermescontrol.data.ws.contract.ClientHelloParams
import com.m57.hermescontrol.data.ws.contract.PromptImageRef
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.notification.DetachedReplyAdmissions
import com.m57.hermescontrol.notification.ReplyAdmissionKey
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Connection status for the WebSocket client. */
enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    NO_NETWORK,
    AUTH_EXPIRED,
}

/**
 * WebSocket client for the Hermes Dashboard JSON-RPC 2.0 interface.
 * Facade coordinating transport, RPC correlation, replay tracking, and connection health.
 */
object HermesWsClient {
    private const val TAG = "HermesWsClient"
    private const val DEFAULT_HELLO_HANDSHAKE_TIMEOUT_MS = 10_000L

    private fun monotonicTimeMs(): Long = System.nanoTime() / 1_000_000L

    private val outboundLock = Any()
    private val wsScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val reconnectPolicy = ReconnectPolicy()

    /** Normalized WS backend keys that advertised `resumed_handshake: true` in `gateway.ready`. */
    private val helloCapableBackends = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var helloHandshakeJob: Job? = null

    @VisibleForTesting
    @Volatile
    internal var helloHandshakeTimeoutMsForTest: Long = DEFAULT_HELLO_HANDSHAKE_TIMEOUT_MS

    private val parsedEvents =
        MutableSharedFlow<WsEvent>(
            extraBufferCapacity = 2048,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    val events: SharedFlow<WsEvent> = parsedEvents.asSharedFlow()

    private fun emitParsed(event: WsEvent) {
        val enriched =
            if (event is WsEvent.MessageComplete && !event.paused &&
                event.admissionId != null && event.sessionId != null
            ) {
                val owner = AuthManager.currentDataScope()
                if (owner != null) {
                    val sessionId = event.storedSessionId ?: event.sessionId
                    val key = ReplyAdmissionKey(owner, sessionId, event.admissionId)
                    DetachedReplyAdmissions.process.recordLiveCompletion(key, event.completionId)
                    event.copy(admissionOwner = owner)
                } else {
                    event
                }
            } else {
                event
            }
        parsedEvents.tryEmit(enriched)
    }

    private fun detachedAdmissionOwner() =
        if (AuthManager.initializationState.value == AuthManager.InitializationState.Ready &&
            AuthManager.isNotifySessionCompletions() && !ProfileLock.isLocked
        ) {
            AuthManager.currentDataScope()
        } else {
            null
        }

    private val connectionHealth =
        ConnectionHealth(
            scope = wsScope,
            isConnected = { transport.isConnected },
            pingRequest = { timeoutMs ->
                request(WsMethods.GATEWAY_PING, emptyMap(), timeoutMs = timeoutMs).await()
            },
            cancelSocket = { transport.cancelSocket() },
            pendingReply = { transport.pendingReply },
            nowMs = ::monotonicTimeMs,
            log = { Log.w(TAG, it) },
            debugLog = { Log.d(TAG, it) },
        )

    private val replayTracker =
        ReplayTracker(
            scope = wsScope,
            fetchEventsSince = {
                call(RpcMethods.SESSION_EVENTS_SINCE, it, timeoutMs = 10_000L)
            },
            emitEvent = ::emitParsed,
            resolveStoredSessionId = { ActiveSessionHolder.resolveStoredSessionId(it) },
            onReplayFailure = { sid, e -> Log.w(TAG, "Replay failed for session $sid: ${e.message}") },
            activeProfileProvider = { AuthManager.activeProfileId.value },
        )

    private val presence =
        ClientPresenceReporter(clock = System::currentTimeMillis, send = { params ->
            runCatching {
                send(
                    RpcMethods.CLIENT_ACTIVITY.name,
                    rpcChannel.encodeParams(RpcMethods.CLIENT_ACTIVITY, params),
                    onSent = { id -> rpcChannel.registerQuietRequest(id) },
                    queueIfDisconnected = false,
                )
            }
        })

    internal val rpcChannel: RpcChannel =
        RpcChannel(
            scope = wsScope,
            json = OkHttpProvider.json,
            sendRequest = { method, params, onSent -> send(method, params, onSent) },
            sendFrame = { frameJson -> transport.sendDirectFrame(frameJson) },
            removeQueuedMessage = { transport.removeQueuedMessage(it) },
            onIdleCheck = { transport.disconnectIfIdleInBackground() },
            logRejected = { method, id -> Log.w(TAG, "Rejecting pending request on disconnect: $method (id=$id)") },
            outboundLock = outboundLock,
            onResult = { id -> transport.onRpcResult(id) },
            onError = { id -> transport.onRpcError(id) },
            resolveStoredSessionId = { ActiveSessionHolder.resolveStoredSessionId(it) },
            logParseFailure = { e -> Log.e(TAG, "Failed to parse message: ${e.javaClass.simpleName}") },
            decorateParams = { method, params -> WsProfileParams.decorate(method, params) },
            createSourceHost = { AuthManager.baseUrlFlow.value },
            logQuietRefusal = { Log.i(TAG, "client hello/activity refused: $it") },
            detachedAdmissions = DetachedReplyAdmissions.process,
            detachedAdmissionOwner = ::detachedAdmissionOwner,
            onGatewayMessage = connectionHealth::onGatewayMessage,
        )

    private val transport: WsTransport =
        WsTransport(
            scope = wsScope,
            outboundLock = outboundLock,
            reconnectPolicy = reconnectPolicy,
            connectionHealth = connectionHealth,
            replayTracker = replayTracker,
            rpcChannel = rpcChannel,
            onRawMessage = { rawFrame ->
                rpcChannel.handleIncomingFrame(rawFrame, replayTracker, ::emitParsed)
            },
            shouldDeferReplayForHello = { backendKey ->
                backendKey.isNotEmpty() && backendKey in helloCapableBackends
            },
            onSocketDisconnected = { clearPendingMessages ->
                helloHandshakeJob?.cancel()
                helloHandshakeJob = null
                if (clearPendingMessages) {
                    helloCapableBackends.clear()
                }
            },
        )

    val connectionStatus: StateFlow<ConnectionStatus> = transport.connectionStatus

    var pendingReply: Boolean by transport::pendingReply
        private set

    var lastPongTimestamp: Long by connectionHealth::lastPongTimestamp
        private set

    val isHealthy: Boolean get() = connectionHealth.isHealthy
    val lastLatencyMs: StateFlow<Long?> = connectionHealth.lastLatencyMs

    suspend fun ping(timeoutMs: Long = ConnectionHealth.LIVENESS_PROBE_TIMEOUT_MS): Long =
        connectionHealth.ping(timeoutMs)

    private val _credentialWarning = MutableStateFlow<String?>(null)
    val credentialWarning: StateFlow<String?> = _credentialWarning.asStateFlow()

    fun clearCredentialWarning() {
        _credentialWarning.value = null
    }

    init {
        wsScope.launch {
            parsedEvents.collect { transport.observeEvent(it) }
        }
        wsScope.launch {
            events.collect { event ->
                val data: Map<String, Any?>? =
                    when (event) {
                        is WsEvent.GatewayReady -> event.data
                        is WsEvent.SessionInfo -> event.data
                        else -> null
                    }
                val warning = data?.get("credential_warning") as? String
                if (!warning.isNullOrBlank()) _credentialWarning.value = warning
            }
        }
        wsScope.launch {
            events.filterIsInstance<WsEvent.ChangeEvent>().collect { ChangeEventHub.emit(it) }
        }
        wsScope.launch {
            rpcChannel.clientActivity.collect { presence.setSupported(it) }
        }
        wsScope.launch {
            ActiveSessionHolder.activeSessionId.collect { presence.setSessions(listOfNotNull(it)) }
        }
        wsScope.launch {
            events.filterIsInstance<WsEvent.GroupsChanged>().collect { ChangeEventHub.emit(it) }
        }
        wsScope.launch {
            events.collect { event ->
                if (event is WsEvent.GatewayReady) {
                    handleGatewayReady(event)
                }
            }
        }
    }

    private fun handleGatewayReady(event: WsEvent.GatewayReady) {
        ChangeEventHub.setChangeEventsAvailable(event.data?.get("change_events") == true)
        val epoch = event.data?.get("replay_epoch") as? String
        val resumedHandshake = event.data?.get("resumed_handshake") == true
        val generation = transport.currentGeneration
        val backendKey = transport.currentBackendKey

        if (!resumedHandshake) {
            if (!backendKey.isNullOrEmpty()) helloCapableBackends.remove(backendKey)
            replayTracker.fallbackIfArmedForHello(readyEpoch = epoch)
            sendLegacyCapabilitiesProbe()
            sendClientIdentityHello()
            return
        }

        if (!backendKey.isNullOrEmpty()) helloCapableBackends.add(backendKey)
        val replayPlan = replayTracker.prepareHelloPlan(epoch)
        val helloParams =
            ClientHelloParams(
                capabilities = ClientCapabilitiesParams(serverRequests = true),
                replayEpoch = replayPlan?.replayEpoch,
                watermarks = replayPlan?.watermarks.orEmpty(),
                sessionEpochs = replayPlan?.sessionEpochs.orEmpty(),
                sessionProfiles = replayPlan?.sessionProfiles.orEmpty(),
            )

        // Send client.hello synchronously FIRST so it precedes the separate client identity call.
        val helloDeferred =
            runCatching {
                requestHelloOnSocket(
                    params = helloParams,
                    expectedGeneration = generation,
                    timeoutMs = helloHandshakeTimeoutMsForTest,
                )
            }.getOrNull()

        if (helloDeferred == null) {
            if (transport.currentGeneration == generation) {
                if (!backendKey.isNullOrEmpty()) helloCapableBackends.remove(backendKey)
                sendLegacyCapabilitiesProbe()
                if (replayPlan != null) {
                    replayTracker.fallbackToPerSessionReplay(replayPlan.generation)
                }
                sendClientIdentityHello()
            }
            return
        }

        // Keep client identity in its own call on both paths: upstream session_hello.py
        // refuses the entire client.hello with 4001 if capabilities.client fails validation.
        sendClientIdentityHello()

        helloHandshakeJob?.cancel()
        helloHandshakeJob =
            wsScope.launch {
                try {
                    val result = rpcChannel.awaitResult(RpcMethods.CLIENT_HELLO, helloDeferred)
                    if (transport.currentGeneration != generation) return@launch
                    rpcChannel.applyCapabilitiesResult(result.capabilitiesResult)
                    if (replayPlan != null) {
                        replayTracker.completeHelloReplay(
                            generation = replayPlan.generation,
                            sessions = replayPlan.sessions,
                            snapshots = result.perSessionReplay,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (transport.currentGeneration != generation) return@launch
                    Log.i(TAG, "client.hello failed (${e.message}); falling back to legacy handshake")
                    if (!backendKey.isNullOrEmpty()) helloCapableBackends.remove(backendKey)
                    sendLegacyCapabilitiesProbe()
                    if (replayPlan != null) {
                        replayTracker.fallbackToPerSessionReplay(replayPlan.generation)
                    }
                }
            }
    }

    private fun requestHelloOnSocket(
        params: ClientHelloParams,
        expectedGeneration: Int,
        timeoutMs: Long,
    ): CompletableDeferred<Any?> {
        val encodedParams = rpcChannel.encodeParams(RpcMethods.CLIENT_HELLO, params)
        return rpcChannel.requestOnSocket(
            method = RpcMethods.CLIENT_HELLO.name,
            params = encodedParams,
            timeoutMs = timeoutMs,
            suppressErrorEvent = true,
            suppressResultEvent = true,
        ) { rpcMethod, rpcParams, onSent ->
            val request = rpcChannel.createRequest(rpcMethod, rpcParams)
            transport.sendOnConnectedSocket(
                request = request,
                expectedGeneration = expectedGeneration,
                onSent = onSent,
            )
        }
    }

    private fun sendLegacyCapabilitiesProbe() {
        runCatching {
            send(
                RpcMethods.CLIENT_CAPABILITIES.name,
                rpcChannel.encodeParams(
                    RpcMethods.CLIENT_CAPABILITIES,
                    ClientCapabilitiesParams(serverRequests = true),
                ),
                onSent = { id -> rpcChannel.registerCapabilityRequest(id) },
                queueIfDisconnected = false,
            )
        }
    }

    private fun sendClientIdentityHello() {
        // Its own call, so an older backend refuses only the hello and keeps server_requests.
        runCatching {
            send(
                RpcMethods.CLIENT_CAPABILITIES.name,
                rpcChannel.encodeParams(
                    RpcMethods.CLIENT_CAPABILITIES,
                    ClientCapabilitiesParams(client = clientIdentity(BuildConfig.VERSION_NAME)),
                ),
                onSent = { id -> rpcChannel.registerQuietRequest(id) },
                queueIfDisconnected = false,
            )
        }
    }

    /** True once this connection's `client.capabilities` reply advertised `declines_not_shown`. */
    val declinesNotShown: Boolean get() = rpcChannel.declinesNotShown

    /** True once this connection's `client.capabilities` reply advertised `canonical_clarify_batch`. */
    val canonicalClarifyBatch: Boolean get() = rpcChannel.canonicalClarifyBatch

    /** True once this connection's `gateway.ready` advertised a canonical session authority. */
    val sessionAuthority: Boolean get() = rpcChannel.sessionAuthority

    @VisibleForTesting
    val isConnected: Boolean get() = transport.isConnected

    /** False while the socket still belongs to an earlier login, endpoint or profile. True without a socket. */
    internal val isSocketOfCurrentScope: Boolean get() = transport.scopeMatchesBoundSocket()

    /** Socket generation; server-request ids are only valid on the socket that delivered them. */
    internal val connectionGeneration: Int get() = transport.currentGeneration

    fun setAppForeground(foreground: Boolean) {
        presence.setForeground(foreground)
        transport.setAppForeground(foreground)
    }

    /** Any touch or key in the app; feeds `client.activity` idle time. */
    fun noteUserInteraction() = presence.onInteraction()

    /** Whether the app may post notifications, reported as `can_alert`. */
    fun setCanAlert(canAlert: Boolean) = presence.setCanAlert(canAlert)

    fun acquireExternalActivityConnectionLease() = transport.acquireExternalActivityConnectionLease()

    fun releaseExternalActivityConnectionLease() = transport.releaseExternalActivityConnectionLease()

    fun acquireBackgroundConnectionLease() = transport.acquireBackgroundConnectionLease()

    fun releaseBackgroundConnectionLease() = transport.releaseBackgroundConnectionLease()

    /** Keeps the connection for a live call of [owner] until [releaseCallHold]. */
    fun holdForCall(owner: DataScope) = transport.holdForCall(owner)

    fun releaseCallHold() = transport.releaseCallHold()

    @VisibleForTesting
    internal fun hasBackgroundConnectionLease(): Boolean = transport.hasBackgroundConnectionLease()

    private fun openSocket() = transport.openSocket()

    fun connect() = transport.connect()

    fun reconnectForNetworkChange(
        networkAvailable: Boolean = com.m57.hermescontrol.data.remote.NetworkMonitor.isConnected.value,
        openReplacement: () -> Unit = ::openSocket,
    ) = transport.reconnectForNetworkChange(networkAvailable, openReplacement)

    internal suspend fun refreshWsTicketIfNeeded(generation: Int): Boolean =
        transport.refreshWsTicketIfNeeded(generation, AuthManager.currentDataScope())

    internal suspend fun mintWsTicket(): String? = transport.mintWsTicket()

    fun disconnect(clearPendingMessages: Boolean = false) = transport.disconnect(clearPendingMessages)

    class HermesRpcException(
        message: String,
        val code: Int = 0,
        val data: JsonElement? = null,
    ) : Exception(message)

    const val REQUEST_TIMEOUT_MS: Long = 120_000L

    internal fun request(
        method: String,
        params: Map<String, Any> = emptyMap(),
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
        suppressErrorEvent: Boolean = false,
    ): CompletableDeferred<Any?> {
        // #1643: persistent config writes need the owner while a profile lock is on.
        if (!ProfileLock.allowsRpc(method, params)) {
            return CompletableDeferred<Any?>().apply {
                completeExceptionally(
                    HermesRpcException(PROFILE_LOCKED_MESSAGE),
                )
            }
        }
        return rpcChannel.request(method, params, timeoutMs, suppressErrorEvent)
    }

    const val PROFILE_LOCKED_MESSAGE = "Profile lock is on: global settings need the owner PIN"

    fun <P, R> requestTyped(
        method: RpcMethod<P, R>,
        params: P,
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
        suppressErrorEvent: Boolean = false,
    ): CompletableDeferred<Any?> =
        request(method.name, rpcChannel.encodeParams(method, params), timeoutMs, suppressErrorEvent)

    suspend fun <P, R> call(
        method: RpcMethod<P, R>,
        params: P,
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
        suppressErrorEvent: Boolean = false,
    ): R = rpcChannel.awaitResult(method, requestTyped(method, params, timeoutMs, suppressErrorEvent))

    internal suspend fun <P, R> callOnSocket(
        method: RpcMethod<P, R>,
        params: P,
        expectedOwner: DataScope,
        expectedGeneration: Int,
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
        suppressErrorEvent: Boolean = false,
    ): R =
        rpcChannel.awaitResult(
            method,
            requestTypedOnSocket(
                method = method,
                params = params,
                expectedOwner = expectedOwner,
                expectedGeneration = expectedGeneration,
                timeoutMs = timeoutMs,
                suppressErrorEvent = suppressErrorEvent,
            ),
        )

    private fun <P, R> requestTypedOnSocket(
        method: RpcMethod<P, R>,
        params: P,
        expectedOwner: DataScope,
        expectedGeneration: Int,
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
        suppressErrorEvent: Boolean = false,
    ): CompletableDeferred<Any?> {
        val encodedParams = rpcChannel.encodeParams(method, params)
        return rpcChannel.requestOnSocket(
            method = method.name,
            params = encodedParams,
            timeoutMs = timeoutMs,
            suppressErrorEvent = suppressErrorEvent,
        ) { rpcMethod, rpcParams, onSent ->
            if (AuthManager.currentDataScope() != expectedOwner) {
                throw HermesRpcException("Socket owner changed")
            }
            if (!ProfileLock.allowsRpc(rpcMethod, rpcParams)) throw HermesRpcException(PROFILE_LOCKED_MESSAGE)
            val request = rpcChannel.createRequest(rpcMethod, rpcParams)
            try {
                transport.sendOnConnectedSocket(
                    request = request,
                    expectedGeneration = expectedGeneration,
                    onSent = onSent,
                )
            } catch (t: Throwable) {
                rpcChannel.forgetDetachedAdmission(request.id)
                throw t
            }
        }
    }

    fun rejectAllPending(
        error: HermesRpcException =
            HermesRpcException("Connection lost — request cancelled"),
    ) = rpcChannel.rejectAllPending(error)

    fun respondToServerRequest(
        id: String,
        result: JsonElement,
    ): Boolean = rpcChannel.respondToServerRequest(id, result)

    internal fun respondToServerRequestOnSocket(
        id: String,
        result: JsonElement,
        owner: DataScope,
        generation: Int,
    ): Boolean =
        synchronized(outboundLock) {
            if (AuthManager.currentDataScope() != owner ||
                transport.currentGeneration != generation ||
                !transport.scopeMatchesBoundSocket()
            ) {
                return@synchronized false
            }
            rpcChannel.respondToServerRequest(id, result)
        }

    fun respondToServerRequestError(
        id: String,
        code: Int,
        message: String,
    ): Boolean = rpcChannel.respondToServerRequestError(id, code, message)

    internal fun send(
        method: String,
        params: Map<String, Any> = emptyMap(),
        onSent: ((String) -> Unit)? = null,
    ): String = send(method, params, onSent, queueIfDisconnected = true)

    fun <P, R> send(
        method: RpcMethod<P, R>,
        params: P,
        onSent: ((String) -> Unit)? = null,
    ): String = send(method.name, rpcChannel.encodeParams(method, params), onSent)

    private fun send(
        method: String,
        params: Map<String, Any>,
        onSent: ((String) -> Unit)?,
        queueIfDisconnected: Boolean,
    ): String {
        // A fire-and-forget write has no caller to fail; drop it and report a local id.
        if (!ProfileLock.allowsRpc(method, params)) return "profile-locked-${java.util.UUID.randomUUID()}"
        return transport.send(
            rpcChannel.createRequest(method, params),
            onSent = onSent,
            queueIfDisconnected = queueIfDisconnected,
        )
    }

    fun sendMessage(
        sessionId: String,
        text: String,
        onSent: ((String) -> Unit)? = null,
        queued: Boolean = false,
        surface: String? = null,
        voiceContext: String? = null,
        voiceTurn: Boolean? = null,
        goalResume: String? = null,
        replyTo: ReplyToTarget? = null,
    ): String =
        transport.sendMessage(
            sessionId,
            text,
            onSent,
            queued,
            surface = surface,
            voiceContext = voiceContext,
            voiceTurn = voiceTurn,
            goalResume = goalResume,
            replyTo = replyTo,
        )

    fun sendMessage(
        sessionId: String,
        text: String,
        onSent: ((String) -> Unit)?,
        queued: Boolean,
        submissionId: String,
        surface: String? = null,
        voiceContext: String? = null,
        voiceTurn: Boolean? = null,
        goalResume: String? = null,
        replyTo: ReplyToTarget? = null,
    ): String =
        transport.sendMessage(
            sessionId,
            text,
            onSent,
            queued,
            submissionId = submissionId,
            surface = surface,
            voiceContext = voiceContext,
            voiceTurn = voiceTurn,
            goalResume = goalResume,
            replyTo = replyTo,
        )

    fun sendMessageWithImages(
        sessionId: String,
        text: String,
        attachments: List<PromptImageRef>,
        onSent: ((String) -> Unit)? = null,
        queued: Boolean = false,
        submissionId: String? = null,
        goalResume: String? = null,
        replyTo: ReplyToTarget? = null,
        surface: String? = null,
        voiceContext: String? = null,
        voiceTurn: Boolean? = null,
    ): String =
        transport.sendMessage(
            sessionId,
            text,
            onSent,
            queued,
            attachments,
            submissionId,
            surface = surface,
            voiceContext = voiceContext,
            voiceTurn = voiceTurn,
            goalResume = goalResume,
            replyTo = replyTo,
        )

    fun sendRedirect(
        sessionId: String,
        text: String,
        onSent: ((String) -> Unit)? = null,
        attachments: List<CanonicalAttachment>? = null,
    ): String = transport.sendRedirect(sessionId, text, attachments, onSent)

    @VisibleForTesting
    internal fun getSeqWatermarks(): Map<String, Int> = replayTracker.getSeqWatermarks()

    @VisibleForTesting
    internal fun setSeqWatermark(
        sessionId: String,
        seq: Int,
    ) = replayTracker.setSeqWatermark(sessionId, seq)

    @VisibleForTesting
    internal fun clearSeqWatermarks() = replayTracker.clearSeqWatermarks()

    /** Stops replaying these deleted sessions after a reconnect (see [ReplayTracker.forget]). */
    fun forgetDeletedSessions(sessionIds: Set<String>) = replayTracker.forget(sessionIds)

    @VisibleForTesting
    internal fun isReplayInFlight(): Boolean = replayTracker.isReplayInFlight()

    @VisibleForTesting
    internal fun isHelloCapableBackendForTest(wsUrl: String): Boolean =
        normalizeWsBackendKey(wsUrl) in helloCapableBackends

    @VisibleForTesting
    internal fun clearHelloCapableBackendsForTest() {
        helloCapableBackends.clear()
        helloHandshakeTimeoutMsForTest = DEFAULT_HELLO_HANDSHAKE_TIMEOUT_MS
    }

    @VisibleForTesting
    internal fun setReplayEpochForTest(epoch: String?) = replayTracker.setReplayEpochForTest(epoch)

    @VisibleForTesting
    internal suspend fun fetchReplayForTest() = replayTracker.fetchReplayForTest()

    @VisibleForTesting
    internal fun probeLivenessOnTransportChange(
        timeoutMs: Long = ConnectionHealth.LIVENESS_PROBE_TIMEOUT_MS,
        onFailureAction: () -> Unit = { transport.cancelSocket() },
    ) = connectionHealth.probeLivenessOnTransportChange(timeoutMs, onFailureAction)

    @VisibleForTesting
    internal fun setLastLatencyForTest(latency: Long?) = connectionHealth.setLastLatencyForTest(latency)

    @VisibleForTesting
    internal fun forceHealthCheckForTest(staleMillis: Long) = connectionHealth.forceHealthCheckForTest(staleMillis)

    @VisibleForTesting
    internal fun setReconnectBackoffForTest(initialMillis: Long) = transport.setReconnectBackoffForTest(initialMillis)

    @VisibleForTesting
    internal fun setConnectionStatusForTest(status: ConnectionStatus) = transport.setConnectionStatusForTest(status)

    @VisibleForTesting
    internal val connectedForTest: AtomicBoolean
        get() = transport.connectedForTest

    @VisibleForTesting
    internal val intentionalCloseForTest: AtomicBoolean
        get() = transport.intentionalCloseForTest

    @VisibleForTesting
    internal val connectionGenerationForTest: AtomicInteger
        get() = transport.connectionGenerationForTest

    @VisibleForTesting
    internal val messageQueueForTest: ConcurrentLinkedQueue<String>
        get() = transport.messageQueueForTest

    @VisibleForTesting
    internal val outboundLockForTest: Any
        get() = transport.outboundLockForTest

    @VisibleForTesting
    internal val acceptQueuedMessagesForTest: AtomicBoolean
        get() = transport.acceptQueuedMessagesForTest

    @VisibleForTesting
    internal val connectionStatusForTest: MutableStateFlow<ConnectionStatus>
        get() = transport.connectionStatusForTest

    @VisibleForTesting
    internal var webSocketForTest: WebSocket? by transport::webSocketForTest

    @VisibleForTesting
    internal var currentBackoffForTest: Long by transport::currentBackoffForTest

    @VisibleForTesting
    internal var reconnectJobForTest: Job? by transport::reconnectJobForTest

    @VisibleForTesting
    internal var outboundDrainJobForTest: Job? by transport::outboundDrainJobForTest

    @VisibleForTesting
    internal fun awaitOpenSocketIdleForTest() = transport.awaitOpenSocketIdleForTest()

    @VisibleForTesting
    internal fun scheduleReconnectForTest() = transport.scheduleReconnectForTest()

    @VisibleForTesting
    internal fun createListenerForTest(generation: Int): WebSocketListener = transport.createListenerForTest(generation)

    @VisibleForTesting
    internal fun pendingCallIdsForTest(): Set<String> = rpcChannel.pendingCallIdsForTest()

    @VisibleForTesting
    internal fun pendingCallTimeoutForTest(id: String): Job? = rpcChannel.pendingCallTimeoutForTest(id)

    @VisibleForTesting
    internal fun formatSafeOutgoingFrameLog(
        id: String,
        method: String,
        paramsKeys: Collection<String>?,
        byteLength: Int,
        queued: Boolean = false,
    ): String = transport.formatSafeOutgoingFrameLog(id, method, paramsKeys, byteLength, queued)

    @VisibleForTesting
    internal fun formatSafeQueuedFrameLog(msg: String): String = transport.formatSafeQueuedFrameLog(msg)

    @VisibleForTesting
    internal fun formatSafeIncomingFrameLog(text: String): String = transport.formatSafeIncomingFrameLog(text)
}
