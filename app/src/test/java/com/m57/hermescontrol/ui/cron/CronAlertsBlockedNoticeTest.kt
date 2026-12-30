package com.m57.hermescontrol.ui.cron

import android.app.NotificationManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CronAlertsBlockedNoticeTest {
    private fun blocked(
        enabled: Boolean = true,
        allowed: Boolean = true,
        importance: Int? = NotificationManager.IMPORTANCE_DEFAULT,
    ) = cronAlertsBlocked(enabled, allowed, importance)

    @Test
    fun `blocked when Android stops the app or only the cron channel`() {
        assertTrue(blocked(allowed = false))
        assertTrue(blocked(importance = NotificationManager.IMPORTANCE_NONE))
    }

    @Test
    fun `silent when alerts can arrive or were never asked for`() {
        assertFalse(blocked())
        assertFalse(blocked(importance = NotificationManager.IMPORTANCE_LOW))
        assertFalse(blocked(importance = null))
        assertFalse(blocked(enabled = false, allowed = false))
    }
}
