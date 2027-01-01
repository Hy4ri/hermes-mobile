package com.m57.hermescontrol.assistant.panel

import androidx.lifecycle.ViewModel
import com.m57.hermescontrol.AppForegroundHosts
import com.m57.hermescontrol.ui.chat.SharedViewModelOwner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full app and the panel share one chat and one connection; neither may take them from the other. */
class PanelLifecycleTest {
    private class Chat : ViewModel() {
        var cleared = false

        override fun onCleared() {
            cleared = true
        }
    }

    @After
    fun tearDown() = AppForegroundHosts.resetForTest()

    @Test
    fun `both activities get one chat that ends with the last of them`() {
        val owner = SharedViewModelOwner(Chat::class)
        owner.acquire()
        assertNull("A lease alone must not open the chat", owner.current)
        val chat = owner.get(::Chat)
        owner.acquire()
        assertSame(chat, owner.get(::Chat))

        owner.release()
        assertFalse(chat.cleared)
        owner.release()
        assertTrue(chat.cleared)
        assertNull(owner.current)

        owner.acquire()
        assertNotSame(chat, owner.get(::Chat))
    }

    @Test
    fun `stopping one activity keeps the connection of the other in the foreground`() {
        AppForegroundHosts.onResumed("main", isMain = true)
        AppForegroundHosts.onPaused("main")
        AppForegroundHosts.onResumed("panel", isMain = false)
        assertFalse(AppForegroundHosts.isMainResumed)

        // Closing the panel over the visible full app, and later leaving the app.
        assertFalse(AppForegroundHosts.onStopped("panel"))
        assertTrue(AppForegroundHosts.onStopped("main"))
    }

    @Test
    fun `leaving the panel closes it unless it comes back by itself or the full app took over`() {
        fun action(
            rotating: Boolean = false,
            screenOn: Boolean = true,
            phoneLocked: Boolean = false,
            authenticating: Boolean = false,
            mainResumed: Boolean = false,
            capturing: Boolean = false,
            callControlsVisible: Boolean = true,
            hasLiveCall: Boolean = false,
        ) = panelStopAction(
            rotating,
            screenOn,
            phoneLocked,
            authenticating,
            mainResumed,
            isCapturing = capturing,
            callControlsVisible = callControlsVisible,
            hasLiveCall = hasLiveCall,
        )

        assertEquals(PanelStopAction.CLOSE, action())
        assertEquals(PanelStopAction.KEEP, action(rotating = true))
        assertEquals(PanelStopAction.KEEP, action(screenOn = false))
        assertEquals(PanelStopAction.KEEP, action(phoneLocked = true))
        assertEquals(PanelStopAction.CLOSE, action(phoneLocked = true, callControlsVisible = false, hasLiveCall = true))
        assertEquals(PanelStopAction.CLOSE, action(screenOn = false, callControlsVisible = false, hasLiveCall = true))
        assertEquals(PanelStopAction.KEEP, action(phoneLocked = true, callControlsVisible = false))
        assertEquals(PanelStopAction.KEEP, action(authenticating = true))
        assertEquals(PanelStopAction.HAND_OVER, action(mainResumed = true))
        assertEquals(PanelStopAction.KEEP, action(capturing = true))
        // moveTaskToBack reveals the full app. The capture still belongs to this panel.
        assertEquals(PanelStopAction.KEEP, action(capturing = true, mainResumed = true))
    }
}
