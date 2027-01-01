package com.m57.hermescontrol.assistant

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import androidx.annotation.RequiresApi

/**
 * Top-level digital-assistant service. The system keeps this running while Hermes Mobile is the default assistant.
 * The gesture is handled in [AssistantSession], which also keeps the picture Android sends with it for the panel's Screen
 * action. Without one, Screen asks this service to show a session with a screenshot, which newer versions refuse.
 */
class AssistantService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        active = this
        allowScreenshot(AssistantLauncher.opensPanel())
    }

    override fun onShutdown() {
        if (active === this) active = null
        super.onShutdown()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onPrepareToShowSession(
        args: Bundle,
        flags: Int,
    ) {
        super.onPrepareToShowSession(args, flags)
        // Earlier than the session, on the releases that have this callback. The session claims the token itself.
        allowScreenshot(
            ScreenCaptures.allows(args.getString(SCREEN_CAPTURE_TOKEN)) || AssistantLauncher.opensPanel(),
        )
    }

    companion object {
        @Volatile
        private var active: AssistantService? = null

        fun isActive(context: Context): Boolean =
            isActiveService(context, ComponentName(context, AssistantService::class.java))

        /** False when this process has no running assistant service, so the caller keeps the panel where it is. */
        fun requestScreenCapture(token: String): Boolean {
            val service = active ?: return false
            if (!isActive(service)) return false
            return try {
                // The system reads this when it is asked to show, before any session callback, and the last session
                // left the screenshot off. A gesture that slips in between has no token, so its picture is dropped.
                service.allowScreenshot(true)
                service.showSession(
                    Bundle().apply { putString(SCREEN_CAPTURE_TOKEN, token) },
                    VoiceInteractionSession.SHOW_WITH_SCREENSHOT or VoiceInteractionSession.SHOW_SOURCE_APPLICATION,
                )
                true
            } catch (_: RuntimeException) {
                runCatching { service.allowScreenshot(AssistantLauncher.opensPanel()) }
                false
            }
        }

        private fun AssistantService.allowScreenshot(allow: Boolean) =
            setDisabledShowContext(
                disabledShowContext(
                    allowScreenshot = allow,
                    assistFlag = VoiceInteractionSession.SHOW_WITH_ASSIST,
                    screenshotFlag = VoiceInteractionSession.SHOW_WITH_SCREENSHOT,
                ),
            )
    }
}
