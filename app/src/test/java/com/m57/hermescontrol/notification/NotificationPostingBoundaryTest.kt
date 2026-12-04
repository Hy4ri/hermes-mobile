package com.m57.hermescontrol.notification

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPostingBoundaryTest {
    @After
    fun tearDown() {
        unmockkStatic(NotificationManagerCompat::class)
        RequestNoticeCoordinator.clearActions()
    }

    private fun mockNotificationEnabled(enabled: Boolean): Context {
        val context = mockk<Context>(relaxed = true)
        val compat = mockk<NotificationManagerCompat>()
        every { compat.areNotificationsEnabled() } returns enabled
        mockkStatic(NotificationManagerCompat::class)
        every { NotificationManagerCompat.from(context) } returns compat
        return context
    }

    @Test
    fun `postIfEligible suppresses when owner is ineligible`() {
        val context = mockNotificationEnabled(true)
        var posted = false
        val result =
            LiveNotificationPostingBoundary.postIfEligible(
                context = context,
                channelId = "hermes_chat",
                isOwnerEligible = { false },
                onEligiblePost = {
                    posted = true
                    true
                },
            )
        assertEquals(DeliveryResult.SUPPRESSED, result)
        assertFalse(posted)
    }

    @Test
    fun `postIfEligible suppresses when Android notifications are disabled`() {
        val context = mockNotificationEnabled(false)
        var posted = false
        val result =
            LiveNotificationPostingBoundary.postIfEligible(
                context = context,
                channelId = "hermes_chat",
                isOwnerEligible = { true },
                onEligiblePost = {
                    posted = true
                    true
                },
            )
        assertEquals(DeliveryResult.SUPPRESSED, result)
        assertFalse(posted)
    }

    @Test
    fun `postIfEligible returns ALREADY_OBSERVED when in-memory dedupe rejects`() {
        val context = mockNotificationEnabled(true)
        var posted = false
        val result =
            LiveNotificationPostingBoundary.postIfEligible(
                context = context,
                channelId = "hermes_chat",
                isOwnerEligible = { true },
                canPost = { false },
                onEligiblePost = {
                    posted = true
                    true
                },
            )
        assertEquals(DeliveryResult.ALREADY_OBSERVED, result)
        assertFalse(posted)
    }

    @Test
    fun `postIfEligible posts when eligible and not deduped`() {
        val context = mockNotificationEnabled(true)
        var posted = false
        val result =
            LiveNotificationPostingBoundary.postIfEligible(
                context = context,
                channelId = "hermes_chat",
                isOwnerEligible = { true },
                canPost = { true },
                onEligiblePost = {
                    posted = true
                    true
                },
            )
        assertEquals(DeliveryResult.POSTED, result)
        assertTrue(posted)
    }

    @Test
    fun `opaque action tokens are revoked when request key is retired`() {
        val token = RequestNoticeCoordinator.issueActionToken("srv:scope1:req1", ApprovalActionHandler.CHOICE_ONCE)
        assertEquals(
            "srv:scope1:req1" to ApprovalActionHandler.CHOICE_ONCE,
            RequestNoticeCoordinator.resolveActionToken(token),
        )
        RequestNoticeCoordinator.revokeActionsForKey("srv:scope1:req1")
        assertNull(RequestNoticeCoordinator.resolveActionToken(token))
    }
}
