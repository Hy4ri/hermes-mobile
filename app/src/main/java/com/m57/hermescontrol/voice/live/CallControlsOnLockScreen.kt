package com.m57.hermescontrol.voice.live

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

/** What decides whether the lock screen shows the call notification, the only Mute and Hang up there. */
internal data class CallControlsOnLockScreen(
    val notificationsOn: Boolean,
    /** Null while the channel does not exist yet. */
    val channelImportance: Int?,
    val channelIsSecret: Boolean,
    val isPosted: Boolean,
    val lockScreenShowsNotifications: Boolean,
    val lockScreenShowsSilent: Boolean,
) {
    val areVisible: Boolean
        get() =
            notificationsOn && isPosted && !channelIsSecret && lockScreenShowsNotifications &&
                when {
                    channelImportance == null -> false
                    channelImportance <= NotificationManager.IMPORTANCE_MIN -> false
                    channelImportance < NotificationManager.IMPORTANCE_DEFAULT -> lockScreenShowsSilent
                    else -> true
                }

    companion object {
        fun areVisible(context: Context): Boolean = read(context).areVisible

        private fun read(context: Context): CallControlsOnLockScreen {
            val manager = context.getSystemService(NotificationManager::class.java)
            val channel = manager?.getNotificationChannel(VoiceLiveCallService.CHANNEL_ID)
            return CallControlsOnLockScreen(
                notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled(),
                channelImportance = channel?.importance,
                channelIsSecret = channel?.lockscreenVisibility == Notification.VISIBILITY_SECRET,
                isPosted =
                    runCatching {
                        manager?.activeNotifications.orEmpty().any { it.id == VoiceLiveCallService.NOTIFICATION_ID }
                    }.getOrDefault(false),
                lockScreenShowsNotifications = context.secureFlag("lock_screen_show_notifications", unknown = true),
                // Unknown counts as hidden, so a phone that keeps this to itself never strands a call.
                lockScreenShowsSilent = context.secureFlag("lock_screen_show_silent_notifications", unknown = false),
            )
        }

        private fun Context.secureFlag(
            name: String,
            unknown: Boolean,
        ): Boolean = runCatching { Settings.Secure.getInt(contentResolver, name) != 0 }.getOrDefault(unknown)
    }
}
