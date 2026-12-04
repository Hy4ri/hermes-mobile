package com.m57.hermescontrol.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.Context

/** The OS post boundary. Sources still own authorization, delivery state and request lifetime. */
internal object AndroidNotificationSink {
    fun post(
        context: Context,
        tag: String?,
        id: Int,
        notification: Notification,
    ): Boolean {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        return try {
            if (tag == null) manager.notify(id, notification) else manager.notify(tag, id, notification)
            true
        } catch (_: SecurityException) {
            // Android can revoke notification permission between eligibility and posting.
            false
        }
    }
}
