package com.m57.hermescontrol.assistant

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import androidx.annotation.RequiresApi

/**
 * Handles a single assistant invocation. Every trigger (long-press Home / corner
 * swipe / earbud button) routes through [AssistantLauncher], which parks the
 * user's preferred launch mode in [AssistantLaunch] and brings the app to the
 * front; the chat then consumes that request and opens Live Voice (or a mic-armed
 * new chat) — straight into listening, not an empty chat (PLAN.md §3).
 *
 * [onShow] fires for every invocation; [onHandleAssist] additionally receives
 * the assist data. Both route to the same guarded launch so the app opens
 * exactly once per session. The deprecated 3-arg [onHandleAssist] is kept so
 * the launch works on every supported API level (the framework's
 * [AssistState] default forwards to it below API 29).
 */
class AssistantSession(
    context: Context,
) : VoiceInteractionSession(context) {
    private var launchHandled = false

    override fun onShow(
        args: Bundle?,
        showFlags: Int,
    ) {
        super.onShow(args, showFlags)
        launchHermesAndFinish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onHandleAssist(
        data: Bundle?,
        structure: AssistStructure?,
        content: AssistContent?,
    ) {
        launchHermesAndFinish()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onHandleAssist(state: AssistState) {
        launchHermesAndFinish()
    }

    private fun launchHermesAndFinish() {
        if (launchHandled) return
        launchHandled = true

        AssistantLauncher.launch(context)

        finish()
    }
}
