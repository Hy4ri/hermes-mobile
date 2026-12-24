package com.m57.hermescontrol.assistant

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.data.local.AuthManager
import kotlinx.serialization.Serializable

/**
 * What an assist gesture should open (PLAN.md §3). Mirrors the official app's
 * "Collapsed Voice Button" preference:
 *
 *  - [LIVE_VOICE] — cold/warm-launch straight into a Live Voice call (listening).
 *  - [NEW_CHAT]   — open a fresh chat with the microphone armed.
 */
@Serializable
enum class AssistantLaunchMode {
    LIVE_VOICE,
    NEW_CHAT,
}

/**
 * One-shot handoff for assist-gesture launches (PLAN.md §3; mirrors the iOS
 * `IntentBridge` consume-once launch buffer). [offer] parks the requested mode when
 * the gesture fires — from [AssistantSession.onShow] or [AssistActivity], both of which
 * run in this process — and the chat [take]s it once it is connected and ready, so a
 * cold start, a rotation, or a sign-in detour never drops or duplicates it.
 *
 * This is the Android analogue of the iOS commit `fc121ec` ("arm dictation on the
 * first `.ready` transition"): the gesture only *requests* the launch; the UI consumes
 * the request at the first moment it can actually honour it.
 */
object AssistantLaunch {
    var pending: AssistantLaunchMode? by mutableStateOf(null)
        private set

    /** Park [mode] for the chat to consume. Last gesture wins. */
    fun offer(mode: AssistantLaunchMode) {
        pending = mode
    }

    /** Consume and clear the parked mode (null if nothing is pending). */
    fun take(): AssistantLaunchMode? = pending.also { pending = null }

    /** Drop anything parked (tests / cancellation). */
    fun clear() {
        pending = null
    }
}

/**
 * Single entry point used by both assist triggers ([AssistantSession.onShow] and
 * [AssistActivity]): read the user's preferred launch mode, park it in [AssistantLaunch],
 * and bring [MainActivity] to the front. The mode is read defensively because the assist
 * gesture can fire on a cold launch before [AuthManager] has finished initializing.
 */
object AssistantLauncher {
    fun launch(context: Context) {
        AssistantLaunch.offer(currentMode())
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

    /** The configured mode, or [AssistantLaunchMode.LIVE_VOICE] if settings aren't ready. */
    fun currentMode(): AssistantLaunchMode =
        runCatching { AuthManager.getAssistantLaunchMode() }.getOrDefault(AssistantLaunchMode.LIVE_VOICE)
}
