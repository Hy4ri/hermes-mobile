package com.m57.hermescontrol.notification

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared live-only posting boundary for notifications that are never persisted
 * to the Room delivery ledger (gateway requests and generic live-only session
 * completions).
 *
 * Checks Android notification permission, target channel enablement, and owner
 * eligibility immediately before posting, and serializes in-memory dedupe/post
 * or retirement.
 */
internal object LiveNotificationPostingBoundary {
    private val mutex = Mutex()

    fun isChannelEnabled(
        context: Context,
        channelId: String,
    ): Boolean {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
            val channel = manager.getNotificationChannel(channelId)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                return false
            }
        }
        return true
    }

    suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }

    fun postIfEligible(
        context: Context,
        channelId: String,
        isOwnerEligible: () -> Boolean,
        canPost: () -> Boolean = { true },
        onEligiblePost: () -> Boolean,
    ): DeliveryResult {
        if (!isOwnerEligible() || !isChannelEnabled(context, channelId)) {
            return DeliveryResult.SUPPRESSED
        }
        if (!canPost()) {
            return DeliveryResult.ALREADY_OBSERVED
        }
        return if (onEligiblePost()) {
            DeliveryResult.POSTED
        } else {
            DeliveryResult.SUPPRESSED
        }
    }
}
