package com.m57.hermescontrol.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.m57.hermescontrol.R

/**
 * Single source of truth for all Android notification channels in Hermes Mobile.
 *
 * Keeps existing [SERVICE] (`hermes_service`) and [CHAT] (`hermes_chat`) channel IDs
 * unchanged so user OS overrides survive app upgrades, while giving approvals,
 * automations (cron), and Kanban alerts dedicated channels users can tune independently.
 */
object NotificationChannels {
    const val SERVICE = "hermes_service"
    const val CHAT = "hermes_chat"
    const val APPROVALS = "hermes_approvals"
    const val AUTOMATIONS = "hermes_automations"
    const val KANBAN = "hermes_kanban"

    val ALL_ALERT_CHANNELS: List<String> = listOf(CHAT, APPROVALS, AUTOMATIONS, KANBAN)

    fun channelForPushKind(kind: String): String =
        when (kind.trim().lowercase()) {
            "approval", "clarify", "credential", "sudo", "secret", "vault" -> APPROVALS
            "cron" -> AUTOMATIONS
            "kanban" -> KANBAN
            else -> CHAT
        }

    fun ensureAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureAll(context, manager)
    }

    fun ensureAll(
        context: Context,
        manager: NotificationManager,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        ensureChannel(context, manager, SERVICE)
        ensureChannel(context, manager, CHAT)
        ensureChannel(context, manager, APPROVALS)
        ensureChannel(context, manager, AUTOMATIONS)
        ensureChannel(context, manager, KANBAN)
    }

    fun ensureChannel(
        context: Context,
        channelId: String,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(context, manager, channelId)
    }

    fun ensureChannel(
        context: Context,
        manager: NotificationManager,
        channelId: String,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (manager.getNotificationChannel(channelId) != null) return
        val channel =
            when (channelId) {
                SERVICE -> {
                    NotificationChannel(
                        SERVICE,
                        context.getString(R.string.notif_channel_service_name),
                        NotificationManager.IMPORTANCE_MIN,
                    ).apply {
                        description = context.getString(R.string.notif_channel_service_desc)
                    }
                }

                CHAT -> {
                    NotificationChannel(
                        CHAT,
                        context.getString(R.string.notif_channel_chat_name),
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = context.getString(R.string.notif_channel_chat_desc)
                        enableVibration(true)
                    }
                }

                APPROVALS -> {
                    NotificationChannel(
                        APPROVALS,
                        context.getString(R.string.notif_channel_approvals_name),
                        NotificationManager.IMPORTANCE_HIGH,
                    ).apply {
                        description = context.getString(R.string.notif_channel_approvals_desc)
                        enableVibration(true)
                    }
                }

                AUTOMATIONS -> {
                    NotificationChannel(
                        AUTOMATIONS,
                        context.getString(R.string.notif_channel_automations_name),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = context.getString(R.string.notif_channel_automations_desc)
                    }
                }

                KANBAN -> {
                    NotificationChannel(
                        KANBAN,
                        context.getString(R.string.notif_channel_kanban_name),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = context.getString(R.string.notif_channel_kanban_desc)
                    }
                }

                else -> {
                    return
                }
            }
        manager.createNotificationChannel(channel)
    }
}
