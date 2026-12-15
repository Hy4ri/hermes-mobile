package com.m57.hermescontrol.voice.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R

/** Abstraction over [VoiceLiveCallService] start/update/stop so unit tests stay pure JVM. */
interface VoiceLiveCallServiceController {
    /** Starts the foreground microphone service; returns false if the OS blocked it (e.g. SecurityException). */
    fun start(
        engineLabel: String,
        isMuted: Boolean,
    ): Boolean

    fun update(
        engineLabel: String,
        isMuted: Boolean,
    )

    fun stop()
}

/**
 * Process-local bridge connecting notification actions (`Mute`, `Hang Up`) back to the active
 * `ChatVoiceLiveDelegate`, so lock-screen controls work even while the activity is stopped.
 */
object VoiceLiveCallController {
    @Volatile
    var onToggleMute: (() -> Unit)? = null

    @Volatile
    var onHangUp: (() -> Unit)? = null
}

/**
 * Foreground microphone service keeping a live voice call alive when the screen locks or the user
 * switches apps, with ongoing notification actions for Mute and Hang Up.
 */
class VoiceLiveCallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        when (intent?.action) {
            ACTION_TOGGLE_MUTE -> {
                VoiceLiveCallController.onToggleMute?.invoke()
                return START_NOT_STICKY
            }

            ACTION_HANG_UP -> {
                VoiceLiveCallController.onHangUp?.invoke()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }

        val engineLabel = intent?.getStringExtra(EXTRA_ENGINE_LABEL).orEmpty().ifBlank { "Live Voice" }
        val isMuted = intent?.getBooleanExtra(EXTRA_IS_MUTED, false) == true
        ensureChannel()
        val notification = buildNotification(engineLabel, isMuted)
        val started =
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                true
            }.getOrDefault(false)
        if (!started) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                "Live Voice Call",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Ongoing Hermes Live Voice call controls"
                setShowBadge(false)
            }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(
        engineLabel: String,
        isMuted: Boolean,
    ): Notification {
        val openAppIntent =
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val contentPending =
            PendingIntent.getActivity(
                this,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val muteIntent =
            Intent(this, VoiceLiveCallService::class.java).apply {
                action = ACTION_TOGGLE_MUTE
            }
        val mutePending =
            PendingIntent.getService(
                this,
                1,
                muteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val hangUpIntent =
            Intent(this, VoiceLiveCallService::class.java).apply {
                action = ACTION_HANG_UP
            }
        val hangUpPending =
            PendingIntent.getService(
                this,
                2,
                hangUpIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val statusText = if (isMuted) "$engineLabel · Muted" else "$engineLabel · Live"
        val muteLabel = if (isMuted) "Unmute" else "Mute"

        return NotificationCompat
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Hermes Live Voice")
            .setContentText(statusText)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPending)
            .addAction(0, muteLabel, mutePending)
            .addAction(0, "Hang Up", hangUpPending)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "hermes_voice_live_call"
        const val NOTIFICATION_ID = 41_902
        const val ACTION_START = "com.m57.hermescontrol.voice.live.START"
        const val ACTION_UPDATE = "com.m57.hermescontrol.voice.live.UPDATE"
        const val ACTION_STOP = "com.m57.hermescontrol.voice.live.STOP"
        const val ACTION_TOGGLE_MUTE = "com.m57.hermescontrol.voice.live.TOGGLE_MUTE"
        const val ACTION_HANG_UP = "com.m57.hermescontrol.voice.live.HANG_UP"
        const val EXTRA_ENGINE_LABEL = "engine_label"
        const val EXTRA_IS_MUTED = "is_muted"
    }
}

/** Android implementation of [VoiceLiveCallServiceController] that catches Android 14+ SecurityExceptions. */
class AndroidVoiceLiveCallServiceController(
    context: Context,
) : VoiceLiveCallServiceController {
    private val appContext = context.applicationContext

    override fun start(
        engineLabel: String,
        isMuted: Boolean,
    ): Boolean =
        runCatching {
            val intent =
                Intent(appContext, VoiceLiveCallService::class.java).apply {
                    action = VoiceLiveCallService.ACTION_START
                    putExtra(VoiceLiveCallService.EXTRA_ENGINE_LABEL, engineLabel)
                    putExtra(VoiceLiveCallService.EXTRA_IS_MUTED, isMuted)
                }
            ContextCompat.startForegroundService(appContext, intent)
            true
        }.getOrDefault(false)

    override fun update(
        engineLabel: String,
        isMuted: Boolean,
    ) {
        runCatching {
            val intent =
                Intent(appContext, VoiceLiveCallService::class.java).apply {
                    action = VoiceLiveCallService.ACTION_UPDATE
                    putExtra(VoiceLiveCallService.EXTRA_ENGINE_LABEL, engineLabel)
                    putExtra(VoiceLiveCallService.EXTRA_IS_MUTED, isMuted)
                }
            appContext.startService(intent)
        }
    }

    override fun stop() {
        runCatching {
            appContext.stopService(Intent(appContext, VoiceLiveCallService::class.java))
        }
    }
}
