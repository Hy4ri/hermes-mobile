package com.m57.hermescontrol.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible trampoline for ACTION_ASSIST. Some OEMs and Android versions route
 * the assist gesture (earbud button, power-button hold) as a plain ACTION_ASSIST
 * intent instead of binding the VoiceInteractionService; this catches that path
 * and hands off to [AssistantLauncher], which opens the assistant panel or the
 * full app — mirroring [AssistantSession.onShow] so both trigger paths behave
 * identically.
 *
 * Screen/assist context is intentionally NOT read or forwarded.
 */
class AssistActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A capture is already bringing the panel back. This gesture must not open it again.
        if (savedInstanceState == null &&
            intent?.action == Intent.ACTION_ASSIST &&
            !ScreenCaptures.blocksGesture()
        ) {
            AssistantLauncher.launch(this)
        }
        finish()
    }
}
