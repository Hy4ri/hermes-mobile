package com.m57.hermescontrol.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationDeliverySummaryTest {
    @Test
    fun `activeLiveSocketReasons is empty when UnifiedPush-only and Kanban has no active boards`() {
        val reasons =
            activeLiveSocketReasons(
                keepConnectedInBackground = false,
                notifySessionCompletions = true,
                notifySessionPushOnly = true,
                pushEndpointRegistered = true,
                notifyCronCompletions = false,
                notifyKanbanAlerts = true,
                kanbanHasActiveBoards = false,
            )
        assertTrue(reasons.isEmpty())
    }

    @Test
    fun `activeLiveSocketReasons surfaces Kanban alerts alongside UnifiedPush when boards are active`() {
        val reasons =
            activeLiveSocketReasons(
                keepConnectedInBackground = false,
                notifySessionCompletions = true,
                notifySessionPushOnly = true,
                pushEndpointRegistered = true,
                notifyCronCompletions = false,
                notifyKanbanAlerts = true,
                kanbanHasActiveBoards = true,
            )
        assertEquals(listOf(LiveSocketReason.KANBAN_ALERTS), reasons)
    }

    @Test
    fun `activeLiveSocketReasons includes session completions when push endpoint is unregistered`() {
        val reasons =
            activeLiveSocketReasons(
                keepConnectedInBackground = true,
                notifySessionCompletions = true,
                notifySessionPushOnly = true,
                pushEndpointRegistered = false,
                notifyCronCompletions = true,
                notifyKanbanAlerts = false,
                kanbanHasActiveBoards = true,
            )
        assertEquals(
            listOf(
                LiveSocketReason.KEEP_CONNECTED,
                LiveSocketReason.SESSION_COMPLETIONS,
                LiveSocketReason.CRON_COMPLETIONS,
            ),
            reasons,
        )
    }
}
