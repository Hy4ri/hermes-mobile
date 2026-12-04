package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.config.ServerStoreState
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetachedReplyAdmissionsTest {
    private val a = DataScope("a", "https://a.test", AuthManager.DEFAULT_PROFILE_ID, 42)
    private val b = a.copy(connectionProfileId = "b", baseUrl = "https://b.test")
    private val key = ReplyAdmissionKey(a, "session", "admission")
    private var clock = 0L
    private val tracker = DetachedReplyAdmissions { clock }

    private fun ack(
        owner: DataScope = a,
        session: String = key.sessionId,
        status: String = "started",
    ) {
        tracker.acknowledge("rpc", owner, session, key.admissionId, status)
    }

    @Test
    fun onlyExactBoundAcknowledgmentArmsAnUnexpiredWatch() {
        ack()
        tracker.sent("rpc", a, key.sessionId)
        ack(owner = b)
        tracker.sent("rpc", a, key.sessionId)
        ack(session = "different")
        tracker.sent("rpc", a, key.sessionId)
        ack(status = "terminal")
        assertTrue(tracker.pending.value.isEmpty())
        tracker.sent("rpc", a, key.sessionId)
        ack(status = "queued")
        assertEquals(
            key,
            tracker.pending.value
                .single()
                .key,
        )
        clock =
            tracker.pending.value
                .single()
                .deadlineMs
        assertFalse(tracker.claimDetached(key, willAlert = true))
    }

    @Test
    fun primaryBeforeAckOrBeforeDetachedClaimWins() {
        tracker.primarySettled(key)
        tracker.sent("rpc", a, key.sessionId)
        ack()
        assertTrue(tracker.pending.value.isEmpty())

        val other = key.copy(admissionId = "other")
        tracker.sent("rpc", a, key.sessionId)
        tracker.acknowledge("rpc", a, key.sessionId, other.admissionId, "started")
        tracker.primarySettled(other)
        assertFalse(tracker.claimDetached(other, willAlert = true))
    }

    @Test
    fun observedFrameDoesNotClearPendingUntilTheOwnerSeesIt() {
        tracker.sent("rpc", a, key.sessionId)
        ack()
        tracker.recordLiveCompletion(key, "visible-turn")
        assertTrue(tracker.hasPending(a))
        tracker.markVisible(b, key.sessionId, "visible-turn")
        assertTrue(tracker.hasPending(a))
        tracker.markVisible(a, key.sessionId, "visible-turn")
        assertFalse(tracker.hasPending(a))
        tracker.restore(listOf(ReplyAdmission(key, clock + 1000)))
        assertFalse(tracker.hasPending(a))
    }

    @Test
    fun detachedClaimSuppressesOnlyTheSameScopedAdmissionOnReturn() {
        tracker.sent("rpc", a, key.sessionId)
        ack()
        assertTrue(tracker.claimDetached(key, willAlert = true))
        tracker.primarySettled(key)
        assertTrue(tracker.alreadyAlerted(key))
        assertFalse(tracker.alreadyAlerted(key.copy(owner = b)))
        assertFalse(tracker.claimDetached(key, willAlert = true))
    }

    @Test
    fun onlyInactiveMatchingSavedGatewayIsEligible() {
        val pending = listOf(ReplyAdmission(key, 1_000))
        val settings =
            ServerStoreState(
                connectionProfiles = listOf(ConnectionProfile(id = "a", name = "A", baseUrl = a.baseUrl)),
                selectedProfileId = "b",
                notifySessionCompletions = true,
            )
        assertEquals(pending, detachedReplyCandidates(settings, false, 42, pending))
        assertTrue(detachedReplyCandidates(settings.copy(selectedProfileId = "a"), false, 42, pending).isEmpty())
        assertTrue(
            detachedReplyCandidates(settings.copy(notifySessionCompletions = false), false, 42, pending).isEmpty(),
        )
        assertTrue(
            detachedReplyCandidates(settings.copy(connectionProfiles = emptyList()), false, 42, pending).isEmpty(),
        )
        assertTrue(detachedReplyCandidates(settings, true, 42, pending).isEmpty())
        assertTrue(detachedReplyCandidates(settings, false, 43, pending).isEmpty())
    }
}
