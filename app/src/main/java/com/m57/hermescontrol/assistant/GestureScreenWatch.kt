package com.m57.hermescontrol.assistant

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * Drops [GestureScreen]'s picture without needing the panel, which can already be stopped behind a picker when the
 * phone locks. The unlock counts too: a phone can lock without its screen going off.
 */
internal class GestureScreenWatch(
    context: Context,
) : GestureScreen.Watch {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null

    override fun start(gone: () -> Unit) {
        val listener =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context?,
                    intent: Intent?,
                ) = gone()
            }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_USER_PRESENT) }
        ContextCompat.registerReceiver(app, listener, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        receiver = listener
        val expires = SystemClock.elapsedRealtime() + GestureScreen.KEEP_MS
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        val checkLock =
            object : Runnable {
                override fun run() {
                    if (keyguard.isKeyguardLocked || SystemClock.elapsedRealtime() >= expires) {
                        gone()
                    } else {
                        handler.postDelayed(this, LOCK_CHECK_MS)
                    }
                }
            }
        handler.post(checkLock)
    }

    override fun stop() {
        handler.removeCallbacksAndMessages(null)
        receiver?.let { runCatching { app.unregisterReceiver(it) } }
        receiver = null
    }

    private companion object {
        const val LOCK_CHECK_MS = 1_000L
    }
}
