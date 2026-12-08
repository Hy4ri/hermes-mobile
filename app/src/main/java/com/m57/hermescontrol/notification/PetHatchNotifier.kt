package com.m57.hermescontrol.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R

/**
 * Notification boundary for pet hatch progress and completion (issue #2005).
 *
 * Progress and completion notifications are shown only while the app is backgrounded;
 * tapping returns to `PetCreateScreen`.
 */
interface PetHatchNotificationSink {
    fun showProgress(
        petName: String,
        statusText: String,
        done: Int?,
        total: Int?,
    )

    fun showComplete(petName: String)

    fun showFailed(
        petName: String,
        message: String?,
    )

    fun cancelAll()
}

object NoOpPetHatchNotificationSink : PetHatchNotificationSink {
    override fun showProgress(
        petName: String,
        statusText: String,
        done: Int?,
        total: Int?,
    ) = Unit

    override fun showComplete(petName: String) = Unit

    override fun showFailed(
        petName: String,
        message: String?,
    ) = Unit

    override fun cancelAll() = Unit
}

class AndroidPetHatchNotifier(
    context: Context,
    private val isAppInForeground: () -> Boolean = { ChatNotificationService.isAppInForeground() },
) : PetHatchNotificationSink {
    private val appContext = context.applicationContext

    override fun showProgress(
        petName: String,
        statusText: String,
        done: Int?,
        total: Int?,
    ) {
        if (isAppInForeground()) {
            cancelProgress()
            return
        }
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        ensureServiceChannel(manager)
        val hasDeterminate = done != null && total != null && total > 0
        val notification =
            NotificationCompat
                .Builder(appContext, ChatNotificationService.SERVICE_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(appContext.getString(R.string.pet_hatch_notif_progress_title, petName))
                .setContentText(statusText)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setProgress(
                    if (hasDeterminate) total else 0,
                    if (hasDeterminate) done.coerceIn(0, total) else 0,
                    !hasDeterminate,
                ).setContentIntent(createContentIntent())
                .build()
        AndroidNotificationSink.post(
            context = appContext,
            tag = null,
            id = PET_HATCH_PROGRESS_NOTIFICATION_ID,
            notification = notification,
        )
    }

    override fun showComplete(petName: String) {
        cancelProgress()
        if (isAppInForeground()) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        ensureChatNotificationChannel(appContext, manager)
        val notification =
            NotificationCompat
                .Builder(appContext, ChatNotificationService.CHAT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(appContext.getString(R.string.pet_hatch_notif_complete_title, petName))
                .setContentText(appContext.getString(R.string.pet_hatch_notif_complete_body))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(createContentIntent())
                .build()
        AndroidNotificationSink.post(
            context = appContext,
            tag = null,
            id = PET_HATCH_COMPLETE_NOTIFICATION_ID,
            notification = notification,
        )
    }

    override fun showFailed(
        petName: String,
        message: String?,
    ) {
        cancelProgress()
        if (isAppInForeground()) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        ensureChatNotificationChannel(appContext, manager)
        val body = message?.takeIf { it.isNotBlank() } ?: appContext.getString(R.string.pet_hatch_notif_failed_body)
        val notification =
            NotificationCompat
                .Builder(appContext, ChatNotificationService.CHAT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(appContext.getString(R.string.pet_hatch_notif_failed_title, petName))
                .setContentText(body)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(createContentIntent())
                .build()
        AndroidNotificationSink.post(
            context = appContext,
            tag = null,
            id = PET_HATCH_COMPLETE_NOTIFICATION_ID,
            notification = notification,
        )
    }

    override fun cancelAll() {
        cancelProgress()
    }

    private fun cancelProgress() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        manager.cancel(PET_HATCH_PROGRESS_NOTIFICATION_ID)
    }

    private fun createContentIntent(): PendingIntent {
        val intent =
            Intent(appContext, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_PET_CREATE_FROM_NOTIFICATION
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        return PendingIntent.getActivity(
            appContext,
            PET_HATCH_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureServiceChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (manager.getNotificationChannel(ChatNotificationService.SERVICE_CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        ChatNotificationService.SERVICE_CHANNEL_ID,
                        appContext.getString(R.string.notif_channel_service_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        setShowBadge(false)
                    },
                )
            }
        }
    }

    companion object {
        internal const val PET_HATCH_PROGRESS_NOTIFICATION_ID = 20_100
        internal const val PET_HATCH_COMPLETE_NOTIFICATION_ID = 20_101
        private const val PET_HATCH_REQUEST_CODE = 20_100
    }
}
