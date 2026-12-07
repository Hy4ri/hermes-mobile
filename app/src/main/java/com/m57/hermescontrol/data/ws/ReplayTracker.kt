package com.m57.hermescontrol.data.ws

import androidx.annotation.VisibleForTesting
import com.m57.hermescontrol.data.ws.contract.SessionEventsSinceParams
import com.m57.hermescontrol.data.ws.contract.SessionEventsSinceResult
import com.m57.hermescontrol.data.ws.contract.SessionReplaySnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Snapshot of armed replay state to ride inside a folded `client.hello` frame.
 */
internal data class HelloReplayPlan(
    val generation: Int,
    val sessions: List<String>,
    val replayEpoch: String?,
    val watermarks: Map<String, Int>,
    val sessionEpochs: Map<String, String>,
    val sessionProfiles: Map<String, String>,
)

/**
 * Tracks session event sequence watermarks and orchestrates event replay on reconnect.
 *
 * Extracted from [HermesWsClient] (issue #1016, issue #1376).
 * Supports both per-session `session.events.since` fan-out and the folded
 * `client.hello` reconnect handshake with same-socket fallback.
 */
internal class ReplayTracker(
    private val scope: CoroutineScope,
    private val fetchEventsSince: suspend (SessionEventsSinceParams) -> SessionEventsSinceResult,
    private val emitEvent: (WsEvent) -> Unit,
    private val resolveStoredSessionId: (String?) -> String? = { it },
    private val onReplayFailure: (String, Exception) -> Unit = { _, _ -> },
    private val activeProfileProvider: () -> String? = { null },
) {
    companion object {
        /** Matches `ClientHelloParams` schema `maxProperties: 256`. */
        internal const val MAX_HELLO_SESSIONS = 256

        /** Bounds waiting for `gateway.ready` when armed for `client.hello`. */
        internal const val DEFAULT_HELLO_READY_WAIT_MS = 10_000L
    }

    private val stateLock = Any()
    private val lastSeenSeq = ConcurrentHashMap<String, Int>()
    private val sessionEpochs = ConcurrentHashMap<String, String>()
    private val sessionProfiles = ConcurrentHashMap<String, String>()

    @Volatile
    private var replayEpoch: String? = null

    @Volatile
    private var replayInFlight: Boolean = false

    @Volatile
    private var replayGeneration: Int = 0

    private var deferredForHelloGeneration: Int? = null
    private var heldSessions: List<String> = emptyList()

    private val replayHold = ConcurrentHashMap<String, MutableList<Pair<Int?, WsEvent>>>()

    @Volatile
    private var replayJob: Job? = null

    @Volatile
    private var deferredReplayTimeoutJob: Job? = null

    /**
     * Synchronously arms the hold buffers for all known sessions and launches
     * per-session `session.events.since` replay in [scope].
     * Arming synchronously ensures racing live frames are held instead of advancing watermarks.
     */
    fun triggerReplay() {
        synchronized(stateLock) {
            if (lastSeenSeq.isEmpty() || replayInFlight) return
            val gen = ++replayGeneration
            replayInFlight = true
            deferredForHelloGeneration = null
            deferredReplayTimeoutJob?.cancel()
            deferredReplayTimeoutJob = null
            val sessions = lastSeenSeq.keys().toList()
            heldSessions = sessions
            for (sid in sessions) {
                replayHold[sid] = Collections.synchronizedList(mutableListOf())
            }
            replayJob?.cancel()
            replayJob =
                scope.launch {
                    fetchReplay(sessions, gen)
                }
        }
    }

    /**
     * Synchronously arms hold buffers on socket open for a backend known to advertise
     * `resumed_handshake`, deferring replay until `gateway.ready` triggers `client.hello`.
     *
     * If `gateway.ready` does not arrive within [readyWaitTimeoutMs], falls back to
     * per-session `session.events.since` on the same socket.
     *
     * Returns true if a deferred hello hold was armed, false if there are no watermarks
     * or a replay is already in flight.
     */
    fun armForHello(readyWaitTimeoutMs: Long = DEFAULT_HELLO_READY_WAIT_MS): Boolean {
        synchronized(stateLock) {
            if (lastSeenSeq.isEmpty() || replayInFlight) return false
            val gen = ++replayGeneration
            replayInFlight = true
            deferredForHelloGeneration = gen
            val sessions = lastSeenSeq.keys().toList().take(MAX_HELLO_SESSIONS)
            heldSessions = sessions
            for (sid in sessions) {
                replayHold[sid] = Collections.synchronizedList(mutableListOf())
            }
            replayJob?.cancel()
            replayJob = null
            deferredReplayTimeoutJob?.cancel()
            deferredReplayTimeoutJob =
                scope.launch {
                    delay(readyWaitTimeoutMs)
                    fallbackToPerSessionReplay(gen)
                }
            return true
        }
    }

    /**
     * Called when `gateway.ready` arrives with `resumed_handshake == true`.
     *
     * Cancels the ready-wait fallback timer, reconciles [readyEpoch], and returns a
     * [HelloReplayPlan] if this socket was armed for `client.hello`. Returns null when
     * no replay was deferred (cold connect, epoch restart handled via resync, or legacy
     * per-session replay already running from socket open) so nothing is replayed twice.
     */
    fun prepareHelloPlan(readyEpoch: String?): HelloReplayPlan? {
        var resyncSessions: List<String> = emptyList()
        var drainedHolds: List<Pair<String, List<Pair<Int?, WsEvent>>>> = emptyList()
        val plan =
            synchronized(stateLock) {
                deferredReplayTimeoutJob?.cancel()
                deferredReplayTimeoutJob = null
                val armedGen = deferredForHelloGeneration
                deferredForHelloGeneration = null

                val epochChanged =
                    !readyEpoch.isNullOrEmpty() && replayEpoch != null && replayEpoch != readyEpoch
                if (!readyEpoch.isNullOrEmpty()) {
                    replayEpoch = readyEpoch
                }
                if (epochChanged) {
                    lastSeenSeq.clear()
                    sessionEpochs.clear()
                    sessionProfiles.clear()
                    if (armedGen != null && replayGeneration == armedGen) {
                        resyncSessions = heldSessions
                        replayGeneration++
                        drainedHolds = extractHeldLocked(heldSessions)
                        heldSessions = emptyList()
                        replayInFlight = false
                    }
                    return@synchronized null
                }
                if (armedGen == null || replayGeneration != armedGen) {
                    return@synchronized null
                }
                val sessions = heldSessions
                val watermarks = LinkedHashMap<String, Int>(sessions.size)
                val epochs = LinkedHashMap<String, String>()
                val profiles = LinkedHashMap<String, String>()
                val fallbackProfile = activeProfileProvider()?.takeIf { it.isNotBlank() }
                val fallbackEpoch = replayEpoch?.takeIf { it.isNotEmpty() }
                for (sid in sessions) {
                    val seq = lastSeenSeq[sid] ?: continue
                    watermarks[sid] = seq
                    val ep = sessionEpochs[sid] ?: fallbackEpoch
                    if (!ep.isNullOrEmpty()) epochs[sid] = ep
                    val prof = sessionProfiles[sid] ?: fallbackProfile
                    if (!prof.isNullOrBlank()) profiles[sid] = prof
                }
                if (watermarks.isEmpty()) {
                    replayGeneration++
                    drainedHolds = extractHeldLocked(sessions)
                    heldSessions = emptyList()
                    replayInFlight = false
                    return@synchronized null
                }
                HelloReplayPlan(
                    generation = armedGen,
                    sessions = watermarks.keys.toList(),
                    replayEpoch = fallbackEpoch,
                    watermarks = watermarks,
                    sessionEpochs = epochs,
                    sessionProfiles = profiles,
                )
            }

        for (sid in resyncSessions) {
            emitEvent(WsEvent.TranscriptResyncRequired(sid))
        }
        emitDrainedHolds(drainedHolds)
        return plan
    }

    /**
     * Applies the batched `per_session_replay` windows returned by `client.hello`
     * and releases the held live frames for [sessions].
     */
    fun completeHelloReplay(
        generation: Int,
        sessions: List<String>,
        snapshots: List<SessionReplaySnapshot>,
    ) {
        if (replayGeneration != generation) return
        try {
            for (snapshot in snapshots) {
                if (replayGeneration != generation) return
                val sid = snapshot.sessionId.takeIf { it.isNotBlank() } ?: continue
                applyReplayWindow(sid, snapshot)
            }
        } finally {
            releaseHeldSessions(sessions, generation)
        }
    }

    /**
     * Fallback to per-session `session.events.since` on the same socket when `client.hello`
     * fails (`-32601`, timeout, or error) or `gateway.ready` never arrives in time.
     */
    fun fallbackToPerSessionReplay(generation: Int) {
        var releaseEmpty = false
        synchronized(stateLock) {
            if (replayGeneration != generation || !replayInFlight) return
            deferredForHelloGeneration = null
            deferredReplayTimeoutJob?.cancel()
            deferredReplayTimeoutJob = null
            if (replayJob?.isActive == true) return
            val sessions = heldSessions
            if (sessions.isEmpty()) {
                releaseEmpty = true
            } else {
                replayJob?.cancel()
                replayJob =
                    scope.launch {
                        fetchReplay(sessions, generation)
                    }
            }
        }
        if (releaseEmpty) {
            releaseHeldSessions(emptyList(), generation)
        }
    }

    /**
     * Called when `gateway.ready` arrives WITHOUT `resumed_handshake == true`:
     * reconciles [readyEpoch] and, if `onOpen` had armed a deferred hello hold,
     * either emits [WsEvent.TranscriptResyncRequired] (on epoch change) or fans out
     * `session.events.since` on the same socket.
     */
    fun fallbackIfArmedForHello(readyEpoch: String? = null) {
        var resyncSessions: List<String> = emptyList()
        var drainedHolds: List<Pair<String, List<Pair<Int?, WsEvent>>>> = emptyList()
        var genToFallback: Int? = null
        synchronized(stateLock) {
            val epochChanged =
                !readyEpoch.isNullOrEmpty() && replayEpoch != null && replayEpoch != readyEpoch
            if (!readyEpoch.isNullOrEmpty()) {
                replayEpoch = readyEpoch
            }
            val armedGen = deferredForHelloGeneration
            if (epochChanged) {
                lastSeenSeq.clear()
                sessionEpochs.clear()
                sessionProfiles.clear()
                if (armedGen != null && replayGeneration == armedGen) {
                    deferredForHelloGeneration = null
                    deferredReplayTimeoutJob?.cancel()
                    deferredReplayTimeoutJob = null
                    resyncSessions = heldSessions
                    replayGeneration++
                    drainedHolds = extractHeldLocked(heldSessions)
                    heldSessions = emptyList()
                    replayInFlight = false
                }
                return@synchronized
            }
            genToFallback = armedGen
        }
        for (sid in resyncSessions) {
            emitEvent(WsEvent.TranscriptResyncRequired(sid))
        }
        emitDrainedHolds(drainedHolds)
        genToFallback?.let { fallbackToPerSessionReplay(it) }
    }

    /**
     * Updates replay epoch from `gateway.ready`.
     * When [epoch] is non-empty and changes from a previous non-null value, resets sequence watermarks.
     */
    fun updateEpoch(epoch: String?) {
        if (!epoch.isNullOrEmpty()) {
            if (replayEpoch != null && replayEpoch != epoch) {
                lastSeenSeq.clear()
                sessionEpochs.clear()
                sessionProfiles.clear()
            }
            replayEpoch = epoch
        }
    }

    /**
     * Checks if an incoming event is a duplicate against the current watermark for [sessionId].
     * Returns true if [seq] <= watermark.
     */
    fun isDuplicate(
        sessionId: String,
        seq: Int,
    ): Boolean {
        val prev = lastSeenSeq[sessionId] ?: 0
        return seq <= prev
    }

    /**
     * Processes an incoming live event with sequence tracking.
     * Evaluates [eventFactory] only after checking for duplicates.
     * If duplicate, drops it without calling [eventFactory].
     * If replay is in flight for [sessionId], buffers it in replayHold.
     * Otherwise advances watermark and emits the event.
     */
    fun acceptLiveEvent(
        sessionId: String,
        seq: Int,
        eventFactory: () -> WsEvent,
    ) {
        if (isDuplicate(sessionId, seq)) {
            return
        }
        val finalEvent = decorateEvent(eventFactory())
        val holdList = if (replayInFlight) replayHold[sessionId] else null
        if (holdList != null) {
            holdList.add(seq to finalEvent)
            return
        }
        lastSeenSeq[sessionId] = seq
        activeProfileProvider()?.takeIf { it.isNotBlank() }?.let { sessionProfiles[sessionId] = it }
        emitEvent(finalEvent)
    }

    /**
     * Processes an incoming live event with sequence tracking.
     * If duplicate, drops it.
     * If replay is in flight for [sessionId], buffers it in replayHold.
     * Otherwise advances watermark and emits the event.
     */
    fun acceptLiveEvent(
        sessionId: String,
        seq: Int,
        event: WsEvent,
    ) {
        acceptLiveEvent(sessionId, seq) { event }
    }

    private fun decorateEvent(event: WsEvent): WsEvent =
        if (event is WsEvent.MessageComplete) {
            event.copy(
                storedSessionId = resolveStoredSessionId(event.sessionId),
            )
        } else {
            event
        }

    private suspend fun fetchReplay(
        sessionsToReplay: List<String> = lastSeenSeq.keys().toList(),
        generation: Int = replayGeneration,
    ) {
        try {
            for (sid in sessionsToReplay) {
                if (replayGeneration != generation) return
                val lastSeen = lastSeenSeq[sid] ?: continue
                try {
                    val res =
                        fetchEventsSince(
                            SessionEventsSinceParams(sessionId = sid, lastSeen = lastSeen),
                        )
                    if (replayGeneration != generation) return
                    applyReplayWindow(
                        sid = sid,
                        snapshot =
                            SessionReplaySnapshot(
                                sessionId = sid,
                                events = res.events,
                                latestSeq = res.latestSeq,
                                epoch = res.epoch,
                                truncated = res.truncated,
                            ),
                    )
                } catch (e: Exception) {
                    if (replayGeneration != generation) return
                    onReplayFailure(sid, e)
                    emitEvent(WsEvent.TranscriptResyncRequired(sid))
                }
            }
        } finally {
            withContext(NonCancellable) {
                releaseHeldSessions(sessionsToReplay, generation)
            }
        }
    }

    private fun applyReplayWindow(
        sid: String,
        snapshot: SessionReplaySnapshot,
    ) {
        if (snapshot.error != null) {
            if (snapshot.error == "not_found") {
                lastSeenSeq.remove(sid)
                sessionEpochs.remove(sid)
                sessionProfiles.remove(sid)
            } else {
                onReplayFailure(sid, IllegalStateException("Replay error for $sid: ${snapshot.error}"))
                emitEvent(WsEvent.TranscriptResyncRequired(sid))
            }
            return
        }

        val processEpoch = snapshot.epoch?.takeIf { it.isNotEmpty() }
        val processEpochChanged = processEpoch != null && replayEpoch != null && replayEpoch != processEpoch
        val sessionEpoch = snapshot.replayEpoch?.takeIf { it.isNotEmpty() }
        val prevSessionEpoch = sessionEpochs[sid]
        val sessionEpochChanged =
            !processEpochChanged && sessionEpoch != null && prevSessionEpoch != null && prevSessionEpoch != sessionEpoch
        val truncated = snapshot.truncated == true || snapshot.snapshotRequired == true
        val latestSeq = snapshot.latestSeq ?: snapshot.lastSequence

        if (processEpochChanged) {
            replayEpoch = processEpoch
            lastSeenSeq.clear()
            sessionEpochs.clear()
            sessionProfiles.clear()
            emitEvent(WsEvent.TranscriptResyncRequired(sid))
            return
        }
        if (processEpoch != null && replayEpoch == null) {
            replayEpoch = processEpoch
        }
        if (sessionEpochChanged) {
            sessionEpochs[sid] = sessionEpoch
            lastSeenSeq.remove(sid)
            emitEvent(WsEvent.TranscriptResyncRequired(sid))
            return
        }
        if (sessionEpoch != null) {
            sessionEpochs[sid] = sessionEpoch
        }
        if (truncated) {
            // Ring buffer could not cover the gap or authority requires a full snapshot —
            // fast-forward watermark and request full transcript resync.
            if (latestSeq != null) lastSeenSeq[sid] = latestSeq
            emitEvent(WsEvent.TranscriptResyncRequired(sid))
            return
        }

        val eventsList = snapshot.events ?: return
        for (element in eventsList) {
            @Suppress("UNCHECKED_CAST")
            val eventMap = (element as? JsonObject)?.toAny() as? Map<String, Any?> ?: continue
            val eventSeq = (eventMap["seq"] as? Number)?.toInt()
            val eventSid = (eventMap["session_id"] as? String) ?: sid
            if (eventSeq != null && eventSid.isNotEmpty()) {
                val prev = lastSeenSeq[eventSid] ?: 0
                if (eventSeq <= prev) continue
                lastSeenSeq[eventSid] = eventSeq
            }
            val parsedEvent = EventParser.parseParams(eventMap)
            val finalEvent = decorateEvent(parsedEvent)
            emitEvent(finalEvent)
        }
    }

    private fun releaseHeldSessions(
        sessions: List<String>,
        generation: Int,
    ) {
        val drained =
            synchronized(stateLock) {
                if (replayGeneration != generation) return
                val list = extractHeldLocked(sessions)
                heldSessions = emptyList()
                deferredForHelloGeneration = null
                deferredReplayTimeoutJob?.cancel()
                deferredReplayTimeoutJob = null
                replayInFlight = false
                list
            }
        emitDrainedHolds(drained)
    }

    private fun extractHeldLocked(sessions: List<String>): List<Pair<String, List<Pair<Int?, WsEvent>>>> {
        val result = ArrayList<Pair<String, List<Pair<Int?, WsEvent>>>>(sessions.size)
        for (sid in sessions) {
            val held = replayHold.remove(sid) ?: continue
            val copy = synchronized(held) { held.toList() }
            if (copy.isNotEmpty()) result.add(sid to copy)
        }
        return result
    }

    private fun emitDrainedHolds(drained: List<Pair<String, List<Pair<Int?, WsEvent>>>>) {
        for ((sid, held) in drained) {
            for ((heldSeq, heldEvent) in held) {
                if (heldSeq != null) {
                    val prev = lastSeenSeq[sid] ?: 0
                    if (heldSeq <= prev) continue
                    lastSeenSeq[sid] = heldSeq
                }
                emitEvent(heldEvent)
            }
        }
    }

    /**
     * Cancels any in-flight replay or deferred hello hold when a socket drops,
     * while preserving [lastSeenSeq] watermarks and epochs for the next reconnect.
     */
    fun cancelInFlightReplay() {
        synchronized(stateLock) {
            replayGeneration++
            deferredForHelloGeneration = null
            deferredReplayTimeoutJob?.cancel()
            deferredReplayTimeoutJob = null
            replayJob?.cancel()
            replayJob = null
            replayHold.clear()
            heldSessions = emptyList()
            replayInFlight = false
        }
    }

    /**
     * Complete teardown matching disconnect (issue #1016).
     * Cancels any active replay job and clears all holds, watermarks, and epoch.
     */
    fun clear() {
        synchronized(stateLock) {
            replayGeneration++
            lastSeenSeq.clear()
            sessionEpochs.clear()
            sessionProfiles.clear()
            replayHold.clear()
            heldSessions = emptyList()
            replayEpoch = null
            deferredForHelloGeneration = null
            deferredReplayTimeoutJob?.cancel()
            deferredReplayTimeoutJob = null
            replayJob?.cancel()
            replayJob = null
            replayInFlight = false
        }
    }

    /**
     * Drops the replay state of deleted sessions. Without this, a reconnect asks the
     * gateway for their missed events (`session.events.since`) and gets 4001 not_found.
     */
    fun forget(sessionIds: Set<String>) {
        sessionIds.forEach { sid ->
            lastSeenSeq.remove(sid)
            sessionEpochs.remove(sid)
            sessionProfiles.remove(sid)
            replayHold.remove(sid)
        }
    }

    @VisibleForTesting
    internal fun getSeqWatermarks(): Map<String, Int> = HashMap(lastSeenSeq)

    @VisibleForTesting
    internal fun setSeqWatermark(
        sessionId: String,
        seq: Int,
    ) {
        lastSeenSeq[sessionId] = seq
    }

    @VisibleForTesting
    internal fun clearSeqWatermarks() {
        clear()
    }

    @VisibleForTesting
    internal fun isReplayInFlight(): Boolean = replayInFlight

    @VisibleForTesting
    internal fun isArmedForHello(): Boolean = synchronized(stateLock) { deferredForHelloGeneration != null }

    @VisibleForTesting
    internal fun setReplayEpochForTest(epoch: String?) {
        replayEpoch = epoch
    }

    @VisibleForTesting
    internal suspend fun fetchReplayForTest() {
        fetchReplay()
    }
}
