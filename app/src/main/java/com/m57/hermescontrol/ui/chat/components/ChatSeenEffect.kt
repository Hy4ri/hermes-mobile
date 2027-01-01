package com.m57.hermescontrol.ui.chat.components

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.session.SessionAttentionStore
import com.m57.hermescontrol.data.session.SessionReadMarker
import com.m57.hermescontrol.data.session.sessionAttentionScopeKey

/**
 * Issue #1642: the open session is "seen". Clear its Done/Failed mark and suppress new ones while it is on
 * screen; leaving it or backgrounding the app lets later completions mark it again.
 */
@Composable
internal fun ChatSeenEffect(sessionId: String?) {
    LifecycleResumeEffect(sessionId) {
        SessionAttentionStore.setViewing(
            sessionAttentionScopeKey(AuthManager.currentDataScope()),
            sessionId,
        )
        // Shared read watermark: mark read now and again on leaving, so every device clears the Done badge.
        val markReadOnLeave = SessionReadMarker.shared.chatOpened(sessionId)
        onPauseOrDispose {
            SessionAttentionStore.setViewing(null, null)
            markReadOnLeave()
        }
    }
}
