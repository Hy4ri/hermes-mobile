package com.m57.hermescontrol.notification

import android.content.Context
import android.util.Log
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.local.NotificationDeliveryDao
import com.m57.hermescontrol.data.local.NotificationDeliveryEntity
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class NotificationEvent(
    val owner: DataScope,
    val enrollment: String,
    val sourceKey: String,
    val kind: String,
    val destinationKey: String,
    val observedAt: Long = System.currentTimeMillis(),
) {
    val scopeKey: String get() = owner.persistentKey("notifications")

    fun toLedgerRow() =
        NotificationDeliveryEntity(
            scopeKey,
            enrollment,
            sourceKey,
            kind,
            destinationKey,
            observedAt,
            NotificationDeliveryState.PENDING,
        )
}

internal enum class DeliveryResult {
    POSTED,
    ALREADY_OBSERVED,
    SUPPRESSED,
    UNAVAILABLE,
}

/** No network work inside the lock. Claim and post are serialized across the app's producers. */
internal class NotificationDeliveryCoordinator(
    private val store: suspend (Context) -> NotificationDeliveryDao,
    private val enrollment: (DataScope) -> String?,
) {
    private val dispatch = Mutex()

    suspend fun deliver(
        context: Context,
        event: NotificationEvent,
        isEligible: () -> Boolean,
        alreadyActive: () -> Boolean = { false },
        post: () -> Boolean,
    ): DeliveryResult =
        dispatch.withLock {
            try {
                if (enrollment(event.owner) != event.enrollment ||
                    !isEligible()
                ) {
                    return@withLock DeliveryResult.SUPPRESSED
                }
                val dao = store(context)
                if (enrollment(event.owner) != event.enrollment ||
                    !isEligible()
                ) {
                    return@withLock DeliveryResult.SUPPRESSED
                }
                dao.insertIgnore(event.toLedgerRow())

                suspend fun transition(
                    from: String,
                    to: String,
                ): Boolean = dao.transitionState(event.scopeKey, event.enrollment, event.sourceKey, from, to) == 1

                if (!transition(NotificationDeliveryState.PENDING, NotificationDeliveryState.CLAIMED)) {
                    // A previous process might have posted before writing POSTED. Don't re-alert a
                    // missing card, which might already have been dismissed.
                    val recoveredState =
                        if (alreadyActive()) NotificationDeliveryState.POSTED else NotificationDeliveryState.AMBIGUOUS
                    transition(NotificationDeliveryState.CLAIMED, recoveredState)
                    return@withLock DeliveryResult.ALREADY_OBSERVED
                }

                val posted =
                    if (enrollment(event.owner) != event.enrollment || !isEligible()) {
                        false
                    } else {
                        try {
                            post()
                        } catch (_: SecurityException) {
                            false
                        }
                    }
                transition(
                    NotificationDeliveryState.CLAIMED,
                    if (posted) NotificationDeliveryState.POSTED else NotificationDeliveryState.SUPPRESSED,
                )
                if (posted) DeliveryResult.POSTED else DeliveryResult.SUPPRESSED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("NotificationDelivery", "Delivery unavailable: " + e.javaClass.simpleName)
                DeliveryResult.UNAVAILABLE
            }
        }

    /** Order a checkpoint transaction against sign-in retirement, without doing network work under the lock. */
    suspend fun recordIfCurrent(
        owner: DataScope,
        epoch: String,
        isEligible: () -> Boolean,
        record: suspend () -> Unit,
    ): Boolean =
        dispatch.withLock {
            if (enrollment(owner) != epoch || !isEligible()) return@withLock false
            record()
            true
        }

    internal suspend fun retireEnrollment(
        context: Context,
        epoch: String,
        cancelCards: () -> Unit,
    ) {
        dispatch.withLock {
            cancelCards()
            store(context).purgeEnrollment(epoch)
        }
    }

    companion object {
        val process =
            NotificationDeliveryCoordinator(
                { HermesDatabase.get(it).notificationDeliveryDao() },
                AuthManager::notificationEnrollment,
            )
    }
}

internal fun replyCompletionSourceKey(
    sessionId: String,
    admissionId: String,
): String = "reply:${sessionId.length}:$sessionId:$admissionId"
