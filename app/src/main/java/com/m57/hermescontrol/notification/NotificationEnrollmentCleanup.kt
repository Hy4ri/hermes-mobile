package com.m57.hermescontrol.notification

import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.local.NotificationDeliveryState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val LEDGER_RETENTION_MS = 7 * 24 * 60 * 60 * 1000L
private const val EXTRA_NOTIFICATION_ENROLLMENT = "hermes_notification_enrollment"

internal fun NotificationCompat.Builder.markNotificationEnrollment(epoch: String?): NotificationCompat.Builder =
    if (epoch == null) {
        this
    } else {
        addExtras(Bundle().apply { putString(EXTRA_NOTIFICATION_ENROLLMENT, epoch) })
    }

internal object NotificationEnrollmentCleanup {
    private val wakeups = Channel<Unit>(Channel.CONFLATED)

    fun wake() {
        wakeups.trySend(Unit)
    }

    fun start(
        context: Context,
        scope: CoroutineScope,
    ) {
        scope.launch(Dispatchers.IO) {
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            val manager = context.getSystemService(NotificationManager::class.java)

            fun removeCards(predicate: (String?, Int, String?) -> Boolean) {
                try {
                    manager?.activeNotifications?.forEach { card ->
                        val epoch = card.notification.extras.getString(EXTRA_NOTIFICATION_ENROLLMENT)
                        if (predicate(card.tag, card.id, epoch)) manager.cancel(card.tag, card.id)
                    }
                } catch (e: Exception) {
                    Log.w("NotificationCleanup", "Cannot remove cards: " + e.javaClass.simpleName)
                }
            }

            removeCards { tag, id, _ -> id == ChatNotificationService.PENDING_NOTIFICATION_ID && tag == null }
            try {
                HermesDatabase.get(context).notificationDeliveryDao().pruneAllTerminalDeliveriesBefore(
                    listOf(
                        NotificationDeliveryState.POSTED,
                        NotificationDeliveryState.SUPPRESSED,
                        NotificationDeliveryState.AMBIGUOUS,
                        NotificationDeliveryState.CLAIMED,
                    ),
                    System.currentTimeMillis() - LEDGER_RETENTION_MS,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("NotificationCleanup", "Cannot prune ledger: " + e.javaClass.simpleName)
            }
            wake()
            for (signal in wakeups) {
                for (epoch in AuthManager.retiredNotificationEnrollments()) {
                    try {
                        NotificationDeliveryCoordinator.process.retireEnrollment(context, epoch) {
                            removeCards { _, _, cardEpoch -> cardEpoch == epoch }
                        }
                        com.m57.hermescontrol.notification.push.ConnectorPushManager
                            .retireEnrollment(context, epoch)
                        AuthManager.acknowledgeRetiredNotificationEnrollment(epoch)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("NotificationCleanup", "Cannot purge enrollment: " + e.javaClass.simpleName)
                    }
                }
            }
        }
    }
}
