package com.m57.hermescontrol.notification

import android.content.Context
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.local.NotificationCheckpointEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import com.m57.hermescontrol.data.model.CronJob
import com.m57.hermescontrol.data.ws.contract.InboxItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.format.DateTimeParseException

private const val MAX_OWNER_LOCKS = 64
internal const val CRON_PENDING_EXPIRY_MS = 24 * 60 * 60 * 1000L

internal class CronSnapshotDelivery(
    private val store: suspend (Context) -> NotificationDeliveryDao = {
        HermesDatabase.get(it).notificationDeliveryDao()
    },
    private val enrollment: (DataScope) -> String? = AuthManager::notificationEnrollment,
    private val revision: () -> String = AuthManager::cronNotificationRevision,
    private val coordinator: NotificationDeliveryCoordinator = NotificationDeliveryCoordinator.process,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val stripes = Array(MAX_OWNER_LOCKS) { Mutex() }

    private fun lockFor(scopeKey: String): Mutex = stripes[Math.floorMod(scopeKey.hashCode(), stripes.size)]

    suspend fun refreshAndDeliver(
        context: Context,
        owner: DataScope,
        isEligible: () -> Boolean,
        loadJobs: suspend () -> List<CronJob>?,
        inboxItemFor: suspend (CronRunAlert) -> InboxItem? = { null },
        postAlert: (CronRunAlert) -> Boolean,
    ): Boolean =
        try {
            refresh(context, owner, isEligible, loadJobs, inboxItemFor, postAlert)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("CronSnapshotDelivery", "Refresh unavailable: " + e.javaClass.simpleName)
            false
        }

    private suspend fun refresh(
        context: Context,
        owner: DataScope,
        isEligible: () -> Boolean,
        loadJobs: suspend () -> List<CronJob>?,
        inboxItemFor: suspend (CronRunAlert) -> InboxItem?,
        postAlert: (CronRunAlert) -> Boolean,
    ): Boolean {
        val currentRevision = revision()
        val scopeKey = owner.persistentKey("notifications")
        val namesBySourceKey =
            lockFor(scopeKey).withLock {
                if (!isEligible()) return false
                val epoch = enrollment(owner)?.takeIf(String::isNotBlank) ?: return false
                val jobs = loadJobs() ?: return false
                if (!isEligible() || revision() != currentRevision || enrollment(owner) != epoch) return false

                val dao = store(context)
                val streamKey = "cron:snapshot"
                val stored = dao.getCheckpoint(scopeKey, epoch, streamKey)?.cursor
                val prefix = "$currentRevision\n"
                val priorState =
                    CronSnapshotStateCodec.decode(
                        stored?.takeIf { it.startsWith(prefix) }?.removePrefix(prefix),
                    )
                val reduction = CronSnapshotReducer.reduce(priorState, jobs)
                val observedAt = nowMs()
                val names = HashMap<String, String>(reduction.alerts.size)
                val pendingRows =
                    reduction.alerts.map { alert ->
                        val sourceKey = cronSourceKey(alert.jobId, alert.lastRunAt)
                        names[sourceKey] = alert.name
                        NotificationDeliveryEntity(
                            scopeKey = scopeKey,
                            epoch = epoch,
                            sourceKey = sourceKey,
                            kind = alert.outcome.toDeliveryKind() + ":" + currentRevision,
                            destinationKey = alert.jobId,
                            observedAt = observedAt,
                            state = NotificationDeliveryState.PENDING,
                        )
                    }
                val checkpoint =
                    NotificationCheckpointEntity(
                        scopeKey = scopeKey,
                        epoch = epoch,
                        streamKey = streamKey,
                        cursor = prefix + CronSnapshotStateCodec.encode(reduction.state),
                        updatedAt = observedAt,
                    )
                val recorded =
                    coordinator.recordIfCurrent(owner, epoch, { revision() == currentRevision && isEligible() }) {
                        dao.recordEventsAndCheckpoint(pendingRows, checkpoint)
                    }
                if (!recorded) return false
                names
            }

        val epoch = enrollment(owner)?.takeIf(String::isNotBlank) ?: return true
        val dao = store(context)
        val pending = dao.getDeliveriesByState(scopeKey, epoch, NotificationDeliveryState.PENDING)
        val now = nowMs()
        for (row in pending) {
            if (!row.kind.startsWith("cron:")) continue
            if (revision() != currentRevision || !isEligible()) return false
            if (now - row.observedAt > CRON_PENDING_EXPIRY_MS || !row.kind.endsWith(":$currentRevision")) {
                dao.transitionState(
                    scopeKey,
                    epoch,
                    row.sourceKey,
                    NotificationDeliveryState.PENDING,
                    NotificationDeliveryState.SUPPRESSED,
                )
                continue
            }
            val outcome = parseDeliveryKind(row.kind.substringBeforeLast(':'))
            if (outcome == null) {
                dao.transitionState(
                    scopeKey,
                    epoch,
                    row.sourceKey,
                    NotificationDeliveryState.PENDING,
                    NotificationDeliveryState.SUPPRESSED,
                )
                continue
            }
            val safeTitle =
                namesBySourceKey[row.sourceKey]
                    ?.lineSequence()
                    ?.firstOrNull()
                    ?.trim()
                    ?.takeIf(String::isNotEmpty)
                    ?: row.destinationKey.ifBlank { "Cron job" }
            val lastRunAt = parseCronSourceTimestamp(row.sourceKey) ?: Instant.ofEpochMilli(row.observedAt)
            val run =
                CronRunAlert(
                    jobId = row.destinationKey,
                    name = safeTitle,
                    outcome = outcome,
                    lastRunAt = lastRunAt,
                )
            // A completed run filed to the Inbox opens and quotes its item; resolved first, as delivery cannot suspend.
            val item = if (outcome == CronRunOutcome.Completed) inboxItemFor(run) else null
            val alert =
                run.copy(inboxSessionId = item?.sessionId?.takeIf(String::isNotBlank), preview = item?.preview)
            val event =
                NotificationEvent(
                    owner = owner,
                    enrollment = epoch,
                    sourceKey = row.sourceKey,
                    kind = row.kind,
                    destinationKey = row.destinationKey,
                    observedAt = row.observedAt,
                )
            coordinator.deliver(
                context = context,
                event = event,
                isEligible = { revision() == currentRevision && isEligible() },
                post = { postAlert(alert) },
            )
        }
        return true
    }

    companion object {
        val process = CronSnapshotDelivery()
    }
}

internal fun cronSourceKey(
    jobId: String,
    lastRunAt: Instant,
): String = "cron:${jobId.length}:$jobId:$lastRunAt"

private fun CronRunOutcome.toDeliveryKind(): String =
    when (this) {
        CronRunOutcome.Completed -> "cron:ok"
        CronRunOutcome.Failed -> "cron:error"
        CronRunOutcome.DeliveryFailed -> "cron:delivery_failed"
    }

private fun parseDeliveryKind(kind: String): CronRunOutcome? =
    when (kind) {
        "cron:ok" -> CronRunOutcome.Completed
        "cron:error" -> CronRunOutcome.Failed
        "cron:delivery_failed" -> CronRunOutcome.DeliveryFailed
        else -> null
    }

private fun parseCronSourceTimestamp(sourceKey: String): Instant? {
    if (!sourceKey.startsWith("cron:")) return null
    val lenEnd = sourceKey.indexOf(':', startIndex = 5)
    if (lenEnd <= 5) return null
    val jobIdLen = sourceKey.substring(5, lenEnd).toIntOrNull() ?: return null
    val tsStart = lenEnd + 1 + jobIdLen + 1
    if (tsStart >= sourceKey.length) return null
    return try {
        Instant.parse(sourceKey.substring(tsStart))
    } catch (_: DateTimeParseException) {
        null
    }
}
