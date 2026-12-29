package com.m57.hermescontrol.notification

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.KanbanScreen
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.local.NotificationCheckpointEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import com.m57.hermescontrol.data.model.KanbanBoard
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.repository.KanbanRepository
import com.m57.hermescontrol.data.repository.KanbanRepositoryImpl
import com.m57.hermescontrol.data.ws.KanbanEventsClient
import com.m57.hermescontrol.data.ws.KanbanEventsEnvelope
import com.m57.hermescontrol.data.ws.KanbanLiveStatus
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal const val MAX_MONITORED_BOARDS = 12
private const val KANBAN_PENDING_TTL_MS = 24 * 60 * 60 * 1000L
private const val KANBAN_NOTIFICATION_KIND = "kanban"

internal val KANBAN_BOARD_SLUG_PATTERN = Regex("[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}")
internal val KANBAN_TASK_ID_PATTERN = Regex("t_[a-zA-Z0-9_-]{4,64}")

internal enum class KanbanAlertKind { COMPLETED, NEEDS_ATTENTION }

/** Notifications are for terminal or human-action events, never heartbeat noise. */
internal fun kanbanEventAlertKind(kind: String): KanbanAlertKind? =
    when (kind) {
        "completed" -> KanbanAlertKind.COMPLETED
        "blocked", "needs_input", "review_requested", "failed" -> KanbanAlertKind.NEEDS_ATTENTION
        else -> null
    }

/** Collision-free notification tag across scopes, boards, tasks, and events. */
internal fun kanbanNotificationTag(
    scopeKey: String,
    board: String,
    taskId: String,
    eventId: Long,
): String = "kanban:$scopeKey:$board:$taskId:$eventId"

/** Durable stream key for Room checkpoints. */
internal fun kanbanStreamKey(board: String): String = "kanban:$board"

/** Durable source key for Room delivery ledger. */
internal fun kanbanSourceKey(
    board: String,
    eventId: Long,
): String = "kanban:${board.length}:$board:$eventId"

/** Preserve Kanban alert events only when the user has opted in. */
internal fun shouldNotifyKanbanEvent(
    enabled: Boolean,
    kind: String,
): Boolean = enabled && kanbanEventAlertKind(kind) != null

/** Validate, de-duplicate, and cap untrusted board slugs from the dashboard API. */
internal fun selectKanbanAlertBoards(ids: List<String>): List<String> =
    ids
        .filter { KANBAN_BOARD_SLUG_PATTERN.matches(it) }
        .distinct()
        .take(MAX_MONITORED_BOARDS)

/**
 * Whether [boards] indicates real Kanban usage worth holding a background connection for.
 *
 * Hermes always creates an unarchived `default` board even on gateways where Kanban is never
 * used (`total == 0`, empty `counts`), so a lone empty `default` board does not count as active.
 */
internal fun hasActiveKanbanBoards(boards: List<KanbanBoard>): Boolean =
    boards.any { board ->
        if (board.archived) return@any false
        val taskCount = board.total ?: board.counts.values.sum()
        taskCount > 0 || board.id != "default"
    }

/**
 * Per-scope cache of whether the gateway has at least one active Kanban board with tasks or a
 * custom (non-default) board.
 *
 * Lets `notifyKanbanAlerts` keep the background connection alive only when Kanban is actually in
 * use, with zero FGS demand and zero streams on an unused empty `default` board or when Kanban
 * alerts are turned off.
 */
internal object KanbanBoardPresenceCache {
    private val presence = ConcurrentHashMap<String, Boolean>()

    fun record(
        owner: DataScope?,
        hasActiveBoards: Boolean,
    ) {
        if (owner == null) return
        presence[owner.persistentKey("kanban-presence")] = hasActiveBoards
    }

    fun hasActiveBoards(owner: DataScope?): Boolean {
        if (owner == null) return false
        return presence[owner.persistentKey("kanban-presence")] == true
    }

    /** Recorded presence for [owner], or null when nothing has checked this scope yet. */
    fun knownFor(owner: DataScope?): Boolean? = owner?.let { presence[it.persistentKey("kanban-presence")] }

    fun resetForTest() {
        presence.clear()
    }
}

/** Board discovery uses the Kanban screen's authenticated REST client (token and cookie modes). */
internal suspend fun loadKanbanAlertBoards(repository: KanbanRepository): List<String> =
    when (val result = repository.getBoards(includeArchived = false)) {
        is NetworkResult.Success -> {
            if (!hasActiveKanbanBoards(result.data.boards)) {
                emptyList()
            } else {
                selectKanbanAlertBoards(
                    result.data.boards
                        .filterNot { it.archived }
                        .map { it.id },
                )
            }
        }

        is NetworkResult.Failure -> {
            emptyList()
        }
    }

/**
 * Alerts on Kanban task completion / human-attention events while the app is
 * backgrounded. Watches every active board (not just the server-current one,
 * since the Kanban screen selects boards locally) with one bounded events
 * stream per board. Lives inside [ChatNotificationService], so it only runs
 * when the user's existing background-connection opt-in holds that service.
 *
 * Per (DataScope, enrollment, board) event cursors and pending deliveries are
 * persisted in Room so reconnects never replay and pending events survive
 * reattach without repeating after a protected crash.
 */
internal class KanbanBackgroundAlertMonitor(
    private val context: Context,
    private val repository: KanbanRepository = KanbanRepositoryImpl(),
    private val daoProvider: suspend (Context) -> NotificationDeliveryDao = {
        HermesDatabase.get(it).notificationDeliveryDao()
    },
    private val coordinator: NotificationDeliveryCoordinator = NotificationDeliveryCoordinator.process,
    private val kanbanAlertsEnabledFlow: Flow<Boolean> =
        AuthManager.serverStore.stateFlow
            .map { it.notifyKanbanAlerts }
            .distinctUntilChanged(),
    private val onBoardPresenceChanged: () -> Unit = { BackgroundConnectionController.default.reconcileState() },
) {
    private var monitorJob: Job? = null

    fun start(scope: CoroutineScope) {
        stop()
        // Open zero streams when muted or when no active boards exist.
        monitorJob =
            scope.launch(Dispatchers.IO) {
                combine(
                    AuthManager.dataScopeFlow,
                    kanbanAlertsEnabledFlow.distinctUntilChanged(),
                ) { owner, enabled -> owner to enabled }
                    .distinctUntilChanged()
                    .collectLatest { (owner, enabled) ->
                        if (owner == null || !enabled) return@collectLatest
                        try {
                            val enrollment = AuthManager.notificationEnrollment(owner) ?: return@collectLatest
                            val dao = daoProvider(context)
                            val scopeKey = owner.persistentKey("notifications")
                            emitPendingDeliveries(dao, owner, scopeKey, enrollment)
                            val boards = loadKanbanAlertBoards(repository)
                            KanbanBoardPresenceCache.record(owner, boards.isNotEmpty())
                            if (boards.isEmpty()) {
                                onBoardPresenceChanged()
                                return@collectLatest
                            }
                            coroutineScope {
                                for (board in boards) {
                                    launch { watchBoard(dao, owner, scopeKey, enrollment, board) }
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Kanban background alerts unavailable: " + e.javaClass.simpleName)
                        }
                    }
            }
    }

    fun stop() {
        monitorJob?.cancel()
        monitorJob = null
    }

    private suspend fun watchBoard(
        dao: NotificationDeliveryDao,
        owner: DataScope,
        scopeKey: String,
        enrollment: String,
        board: String,
    ) {
        var retryDelay = 2_000L
        while (isAuthorizedScope(owner, enrollment)) {
            try {
                if (!consumeBoard(dao, owner, scopeKey, enrollment, board)) return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never process a later batch past a failed Room write.
                Log.w(TAG, "Kanban board retry: " + e.javaClass.simpleName)
            }
            delay(retryDelay)
            retryDelay = (retryDelay * 2).coerceAtMost(60_000)
        }
    }

    private fun isAuthorizedScope(
        owner: DataScope,
        enrollment: String,
    ): Boolean =
        AuthManager.currentDataScope() == owner &&
            AuthManager.notificationEnrollment(owner) == enrollment

    private suspend fun emitPendingDeliveries(
        dao: NotificationDeliveryDao,
        owner: DataScope,
        scopeKey: String,
        enrollment: String,
    ) {
        if (!isAuthorizedScope(owner, enrollment)) return
        val pending = dao.getDeliveriesByState(scopeKey, enrollment, NotificationDeliveryState.PENDING)
        pending.forEach { entity ->
            if (entity.kind != KANBAN_NOTIFICATION_KIND || !isAuthorizedScope(owner, enrollment)) return@forEach
            if (!AuthManager.isNotifyKanbanAlerts() ||
                System.currentTimeMillis() - entity.observedAt > KANBAN_PENDING_TTL_MS
            ) {
                dao.transitionState(
                    scopeKey,
                    enrollment,
                    entity.sourceKey,
                    NotificationDeliveryState.PENDING,
                    NotificationDeliveryState.SUPPRESSED,
                )
                return@forEach
            }
            val parts = entity.destinationKey.split("/", limit = 4)
            if (parts.size < 4) return@forEach
            val board = parts[0]
            val taskId = parts[1]
            val kind = runCatching { KanbanAlertKind.valueOf(parts[2]) }.getOrNull() ?: return@forEach
            val eventId = parts[3].toLongOrNull() ?: return@forEach
            val event =
                NotificationEvent(
                    owner = owner,
                    enrollment = enrollment,
                    sourceKey = entity.sourceKey,
                    kind = entity.kind,
                    destinationKey = entity.destinationKey,
                    observedAt = entity.observedAt,
                )
            coordinator.deliver(
                context = context,
                event = event,
                isEligible = {
                    AuthManager.isNotifyKanbanAlerts() &&
                        isAuthorizedScope(owner, enrollment)
                },
                post = {
                    if (!isAuthorizedScope(owner, enrollment)) {
                        false
                    } else {
                        notifyTask(owner, scopeKey, board, taskId, eventId, kind)
                    }
                },
            )
        }
    }

    /** True requests a retry from the durable Room cursor after a local problem. */
    private suspend fun consumeBoard(
        dao: NotificationDeliveryDao,
        owner: DataScope,
        scopeKey: String,
        enrollment: String,
        board: String,
    ): Boolean =
        coroutineScope {
            val streamKey = kanbanStreamKey(board)
            if (!isAuthorizedScope(owner, enrollment)) return@coroutineScope false
            val existing =
                dao
                    .getCheckpoint(
                        scopeKey,
                        enrollment,
                        streamKey,
                    )?.cursor
                    ?.toLongOrNull()
                    ?.takeIf { it >= 0 }
            var cursor =
                existing ?: when (val result = repository.getBoard(board = board)) {
                    is NetworkResult.Success -> {
                        result.data.authorizedLatestEventId?.takeIf { it >= 0 }
                            ?: return@coroutineScope false
                    }

                    is NetworkResult.Failure -> {
                        return@coroutineScope false
                    }
                }
            if (!isAuthorizedScope(owner, enrollment)) return@coroutineScope false
            if (existing == null) {
                val recorded =
                    coordinator.recordIfCurrent(owner, enrollment, { isAuthorizedScope(owner, enrollment) }) {
                        dao.upsertCheckpoint(
                            NotificationCheckpointEntity(
                                scopeKey,
                                enrollment,
                                streamKey,
                                cursor.toString(),
                                System.currentTimeMillis(),
                            ),
                        )
                    }
                if (!recorded) return@coroutineScope false
            }

            val channel = Channel<KanbanEventsEnvelope>(capacity = 64)
            val client = KanbanEventsClient()
            val retry =
                java.util.concurrent.atomic
                    .AtomicBoolean(false)
            try {
                client.connect(
                    this,
                    board,
                    since = cursor,
                    onEvents = { batch ->
                        val offered = channel.trySend(batch)
                        if (offered.isFailure && !offered.isClosed) {
                            retry.set(true)
                            channel.close()
                        }
                    },
                    onStatus = { status ->
                        if (status == KanbanLiveStatus.AUTH_FAILED || status == KanbanLiveStatus.BOARD_UNAVAILABLE) {
                            channel.close()
                        }
                    },
                    autoAdvanceCursor = false,
                )
                for (batch in channel) {
                    for (event in batch.events.sortedBy { it.id }) {
                        if (!isAuthorizedScope(owner, enrollment)) return@coroutineScope false
                        if (event.id <= cursor) continue
                        val checkpoint =
                            NotificationCheckpointEntity(
                                scopeKey,
                                enrollment,
                                streamKey,
                                event.id.toString(),
                                System.currentTimeMillis(),
                            )
                        val kind =
                            event.kind
                                .takeIf { shouldNotifyKanbanEvent(AuthManager.isNotifyKanbanAlerts(), it) }
                                ?.let(::kanbanEventAlertKind)
                        val taskId = event.taskId?.takeIf(KANBAN_TASK_ID_PATTERN::matches)
                        val source =
                            if (kind == null || taskId == null) {
                                null
                            } else {
                                NotificationEvent(
                                    owner,
                                    enrollment,
                                    kanbanSourceKey(board, event.id),
                                    KANBAN_NOTIFICATION_KIND,
                                    "$board/$taskId/${kind.name}/${event.id}",
                                    checkpoint.updatedAt,
                                )
                            }
                        val recorded =
                            coordinator.recordIfCurrent(owner, enrollment, { isAuthorizedScope(owner, enrollment) }) {
                                if (source == null) {
                                    dao.upsertCheckpoint(checkpoint)
                                } else {
                                    dao.recordEventAndCheckpoint(source.toLedgerRow(), checkpoint)
                                }
                            }
                        if (!recorded) return@coroutineScope false
                        if (source != null && kind != null && taskId != null) {
                            coordinator.deliver(
                                context,
                                source,
                                isEligible = {
                                    isAuthorizedScope(owner, enrollment) &&
                                        AuthManager.isNotifyKanbanAlerts()
                                },
                                post = { notifyTask(owner, scopeKey, board, taskId, event.id, kind) },
                            )
                        }
                        cursor = event.id
                        client.acknowledgeCursor(cursor)
                    }
                }
                retry.get()
            } finally {
                channel.cancel()
                client.disconnect()
            }
        }

    private fun notifyTask(
        owner: DataScope,
        scopeKey: String,
        board: String,
        taskId: String,
        eventId: Long,
        kind: KanbanAlertKind,
    ): Boolean {
        if (!AuthManager.isNotifyKanbanAlerts() || !ProfileLock.allows(KanbanScreen)) return false
        val epoch = AuthManager.notificationEnrollment(owner) ?: return false
        val cardScope = "$scopeKey:$epoch"
        if (!LiveNotificationPostingBoundary.isChannelEnabled(
                context,
                NotificationChannels.KANBAN,
            )
        ) {
            return false
        }
        NotificationChannels.ensureChannel(context, NotificationChannels.KANBAN)
        val intent =
            NotificationDestination
                .Kanban(
                    gateway =
                        NotificationGatewayTarget(
                            profileId = owner.connectionProfileId,
                            baseUrl = owner.baseUrl,
                            activeProfileId = owner.activeProfileId,
                            enrollment = epoch,
                        ),
                    board = board,
                    taskId = taskId,
                ).toIntent(context)
        val tag = kanbanNotificationTag(cardScope, board, taskId, eventId)
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                tag.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val label =
            context.getString(
                when (kind) {
                    KanbanAlertKind.COMPLETED -> R.string.kanban_alert_completed
                    KanbanAlertKind.NEEDS_ATTENTION -> R.string.kanban_alert_needs_attention
                },
            )
        val text = "$taskId · $label · $board"
        val notification =
            NotificationCompat
                .Builder(context, NotificationChannels.KANBAN)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.kanban_alert_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .markNotificationEnrollment(epoch)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
        return AndroidNotificationSink.post(context, tag, 0, notification)
    }

    private companion object {
        const val TAG = "KanbanBackgroundAlerts"
    }
}
