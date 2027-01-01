package com.m57.hermescontrol.voice.live

import android.app.NotificationManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallControlsOnLockScreenTest {
    private val shown =
        CallControlsOnLockScreen(
            notificationsOn = true,
            channelImportance = NotificationManager.IMPORTANCE_DEFAULT,
            channelIsSecret = false,
            isPosted = true,
            lockScreenShowsNotifications = true,
            lockScreenShowsSilent = false,
        )

    @Test
    fun `a phone that hides silent notifications still shows the call`() = assertTrue(shown.areVisible)

    @Test
    fun `a call made silent counts as hidden only where silent ones are hidden`() {
        val silent = shown.copy(channelImportance = NotificationManager.IMPORTANCE_LOW)

        assertFalse(silent.areVisible)
        assertTrue(silent.copy(lockScreenShowsSilent = true).areVisible)
    }

    @Test
    fun `anything else that hides Mute and Hang up counts as hidden`() {
        assertFalse("Notifications off", shown.copy(notificationsOn = false).areVisible)
        assertFalse("Channel off", shown.copy(channelImportance = NotificationManager.IMPORTANCE_NONE).areVisible)
        assertFalse("Channel minimised", shown.copy(channelImportance = NotificationManager.IMPORTANCE_MIN).areVisible)
        assertFalse("No channel", shown.copy(channelImportance = null).areVisible)
        assertFalse("Hidden on the lock screen", shown.copy(channelIsSecret = true).areVisible)
        assertFalse("Swiped away or never posted", shown.copy(isPosted = false).areVisible)
        assertFalse("Lock screen shows none", shown.copy(lockScreenShowsNotifications = false).areVisible)
    }
}
