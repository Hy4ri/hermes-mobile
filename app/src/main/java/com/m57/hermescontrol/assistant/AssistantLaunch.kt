package com.m57.hermescontrol.assistant

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.assistant.panel.AssistantPanelActivity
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
 * [AssistActivity]). It opens the assistant panel over the current app, or, when
 * the panel is turned off, parks a launch request in [AssistantLaunch] and brings
 * [MainActivity] to the front.
 *
 * [AuthManager] initializes asynchronously, so a cold launch cannot read settings
 * yet. The panel then opens first and checks the setting once it is readable, and
 * the full-app mode is resolved by [resolveMode] at consume time in the chat.
 */
object AssistantLauncher {
    /** Called on the main thread once a gesture's panel has started. */
    internal var onPanelOpened: (() -> Unit)? = null

    /** [gesture] is the same for every attempt of one gesture, so only one of them can open the panel. */
    internal fun launch(
        context: Context,
        gesture: Long = AssistantGestures.begin(),
    ) {
        // The assist trampoline and the voice session both come through here. A capture already owns this gesture.
        if (ScreenCaptures.blocksGesture()) return
        if (opensPanel()) {
            context.startActivity(
                Intent(context, AssistantPanelActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(EXTRA_GESTURE, gesture)
                },
            )
        } else {
            launchFullApp(context)
        }
    }

    internal fun opensPanel(): Boolean =
        AuthManager.initializationState.value != AuthManager.InitializationState.Ready ||
            panelEnabled()

    /** Only Live voice may auto-dial. Recheck after a cold start before accessing the microphone. */
    internal fun panelEnabled(): Boolean =
        AuthManager.getAssistantLaunchMode() == AssistantLaunchMode.LIVE_VOICE && AuthManager.isAssistantPanelEnabled()

    /** The full app consumes the selected launch mode, including Open only (#2182). */
    internal fun launchFullApp(context: Context) {
        GestureScreen.clear()
        AssistantLaunch.offer()
        bringAppToFront(context)
    }

    internal fun bringAppToFront(context: Context) {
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

/** Which gesture this launch belongs to, for [AssistantGestures]. */
internal const val EXTRA_GESTURE = "com.m57.hermescontrol.assistant.GESTURE"

/** Tells the panel it is being brought back from a screen capture, not opened by a new gesture. */
internal const val EXTRA_SCREEN_CAPTURE_RETURN = "com.m57.hermescontrol.assistant.SCREEN_CAPTURE_RETURN"

internal fun screenCaptureReturnIntent(context: Context): Intent =
    Intent(context, AssistantPanelActivity::class.java).apply {
        addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
        )
        putExtra(EXTRA_SCREEN_CAPTURE_RETURN, true)
    }

/** Brings the existing panel task forward. Safe to call with an application context. */
internal fun bringAssistantPanelBack(context: Context) {
    ScreenCaptures.noteReturn()
    context.startActivity(screenCaptureReturnIntent(context))
}
