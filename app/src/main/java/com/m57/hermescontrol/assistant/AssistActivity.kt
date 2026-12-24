package com.m57.hermescontrol.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible trampoline for ACTION_ASSIST (PLAN.md §2.2). Some OEMs and Android
 * versions route the assist gesture (earbud button, power-button hold) as a
 * plain ACTION_ASSIST intent instead of binding the VoiceInteractionService;
 * this catches that path and hands off to [AssistantLauncher], which parks the
 * preferred launch mode in [AssistantLaunch] and brings the app to the front —
 * mirroring [AssistantSession.onShow] so both trigger paths behave identically.
 *
 * Screen/assist context is intentionally NOT forwarded in v1 (PLAN.md §1: opt-in
 * later, with a privacy explanation).
 */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.action == Intent.ACTION_ASSIST) {
            AssistantLauncher.launch(this)
        }
        finish()
    }
}
