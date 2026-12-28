package com.m57.hermescontrol.assistant

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.data.local.AuthManager
import kotlinx.serialization.Serializable

/**
 * What an assist gesture should open:
 *
 *  - [LIVE_VOICE] — cold/warm-launch straight into a Live Voice call (listening).
 *  - [NEW_CHAT]   — open a fresh chat with the microphone armed.
 *  - [OPEN_CHAT]  — open the app without starting Live Voice or microphone recording.
 */
@Serializable
enum class AssistantLaunchMode {
    LIVE_VOICE,
    NEW_CHAT,
    OPEN_CHAT,
}

/**
 * One-shot handoff for assist-gesture launches. [offer] parks a launch request
 * when the gesture fires — from [AssistantSession.onShow] or [AssistActivity],
 * both of which run in this process — and the chat [take]s it once it is
 * connected, session-ready, and not behind the app lock, so a cold start, a
 * rotation, or a sign-in detour never drops or duplicates it.
 *
 * The gesture only *requests* the launch; the UI consumes the request at the
 * first moment it can actually honour it. Requests expire after [TTL_MS] so a
 * gesture fired while offline, signed out, or locked does not unexpectedly
 * start Live Voice much later.
 */
object AssistantLaunch {
    internal const val TTL_MS = 30_000L

    private var pendingSince: Long? by mutableStateOf(null)

    /** True while a launch request is parked (not yet consumed or expired). */
    val pending: Boolean
        get() = pendingSince != null

    /** Park a launch request. Last gesture wins (refreshes the TTL). */
    fun offer() {
        pendingSince = SystemClock.elapsedRealtime()
    }

    /** Consume the parked request; false if nothing was pending or it expired. */
    fun take(): Boolean {
        val since = pendingSince ?: return false
        pendingSince = null
        return SystemClock.elapsedRealtime() - since <= TTL_MS
    }

    /** Drop anything parked (tests / cancellation). */
    fun clear() {
        pendingSince = null
    }
}

/**
 * Single entry point used by both assist triggers ([AssistantSession.onShow] and
 * [AssistActivity]): park a launch request in [AssistantLaunch] and bring
 * [MainActivity] to the front. The configured mode is deliberately NOT read
 * here — [AuthManager] initializes asynchronously, so a cold assist launch
 * would fall back to the default; [resolveMode] is called at consume time in
 * the chat instead, once [AuthManager] is ready.
 */
object AssistantLauncher {
    fun launch(context: Context) {
        AssistantLaunch.offer()
        context.startActivity(
            Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            },
        )
    }

    /**
     * The configured mode, resolved at consume time. Falls back to
     * [AssistantLaunchMode.LIVE_VOICE] only if settings are not ready yet.
     */
    fun resolveMode(): AssistantLaunchMode =
        runCatching { AuthManager.getAssistantLaunchMode() }.getOrDefault(AssistantLaunchMode.LIVE_VOICE)
}
