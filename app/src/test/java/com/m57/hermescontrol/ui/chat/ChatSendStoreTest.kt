package com.m57.hermescontrol.ui.chat

import android.content.SharedPreferences
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.BusySendMode
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSendStoreTest {
    private fun pending(
        id: String,
        text: String,
        state: PendingSendState = PendingSendState.ACCEPTED,
    ) = PendingSend(id, "scope", "session", text, mode = BusySendMode.QUEUE, state = state)

    private fun mappedHistoryAliases(
        incoming: List<ChatMessage>,
        existing: List<ChatMessage>,
    ): List<ChatMessage> =
        incoming.zip(matchTranscriptMessages(incoming, existing)) { rest, match ->
            match?.copy(restId = rest.canonicalRestId) ?: rest
        }

    @Test
    fun rejectedReasonSurvivesStoredRowsAndLegacyRowLoadsWithoutReason() {
        var saved: String? =
            """[{"id":"old","scope":"scope","sessionId":"session","text":"old prompt","mode":"QUEUE","state":"REJECTED"}]"""
        val prefs = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { prefs.getString("rows", null) } answers { saved }
        every { prefs.edit() } returns editor
        every { editor.putString("rows", any()) } answers {
            saved = secondArg()
            editor
        }
        every { editor.commit() } returns true
        val store = ChatSendStore(prefs)
        assertEquals(null, store.all().single().refusalReason)
        store.update("old") { it.copy(refusalReason = "SESSION_NOT_OWNED") }
        val restored = ChatSendStore(prefs).all().single()
        assertEquals(PendingSendState.REJECTED, restored.state)
        assertEquals("SESSION_NOT_OWNED", restored.refusalReason)
    }

    @Test
    fun durableAliasConfirmsAttachmentAndSteerNormalizedReceipt() {
        val local = ChatMessage("send-1", MessageRole.USER, "See attachment")
        val rest =
            ChatMessage(
                "rest-session-10",
                MessageRole.USER,
                """
                [OUT-OF-BAND USER MESSAGE — direct steering]
                @file:files/agent-vault/hermes/attachments/note.txt

                See attachment
                [/OUT-OF-BAND USER MESSAGE]
                """.trimIndent(),
            )

        val confirmed =
            pendingSendIdsConfirmedByDurableAliases(
                mappedHistoryAliases(listOf(rest), listOf(local)),
                listOf(pending("send-1", "See attachment")),
            )

        assertEquals(setOf("send-1"), confirmed)
    }

    @Test
    fun rowIdOnHistoryPageConfirmsAcceptedReceiptWithoutMergeMatch() {
        val receipts =
            listOf(
                pending("send-1", "A").copy(userRowId = 334755L),
                pending("send-2", "B").copy(userRowId = 999L),
                pending("send-3", "C"),
            )

        val confirmed = pendingSendIdsConfirmedByRowIds(setOf(334755L), receipts)

        assertEquals(setOf("send-1"), confirmed)
    }

    @Test
    fun rowIdReceiptIsNotDowngradedButIdlessReceiptIs() {
        val withRow = pending("send-1", "A").copy(userRowId = 334755L)
        val idless = pending("send-2", "B")

        assertTrue(!canDemoteAcceptedReceipt(withRow))
        assertTrue(canDemoteAcceptedReceipt(idless))
    }

    @Test
    fun durableAliasConsumesOnlyOneDuplicateReceiptOccurrence() {
        val existing =
            listOf(
                ChatMessage("send-1", MessageRole.USER, "repeat"),
                ChatMessage("send-2", MessageRole.USER, "repeat"),
            )
        val aliases =
            mappedHistoryAliases(
                listOf(ChatMessage("rest-session-10", MessageRole.USER, "repeat")),
                existing,
            )

        val confirmed =
            pendingSendIdsConfirmedByDurableAliases(
                aliases,
                listOf(pending("send-1", "repeat"), pending("send-2", "repeat")),
            )

        assertEquals(setOf("send-1"), confirmed)
    }

    @Test
    fun repeatedHydrationDoesNotConfirmAnotherDuplicateReceipt() {
        val aliases =
            mappedHistoryAliases(
                listOf(ChatMessage("rest-session-10", MessageRole.USER, "repeat")),
                listOf(ChatMessage("send-1", MessageRole.USER, "repeat")),
            )
        val first =
            pendingSendIdsConfirmedByDurableAliases(
                aliases,
                listOf(pending("send-1", "repeat"), pending("send-2", "repeat")),
            )
        val remaining = listOf(pending("send-2", "repeat")).filterNot { it.id in first }

        assertTrue(pendingSendIdsConfirmedByDurableAliases(aliases, remaining).isEmpty())
    }

    @Test
    fun durableAliasDoesNotConfirmQueuedOrParkedReceipts() {
        val aliases =
            listOf(
                ChatMessage("queued", MessageRole.USER, "same", restId = "rest-session-10"),
                ChatMessage("parked", MessageRole.USER, "same", restId = "rest-session-11"),
            )

        val confirmed =
            pendingSendIdsConfirmedByDurableAliases(
                aliases,
                listOf(
                    pending("queued", "same", PendingSendState.QUEUED),
                    pending("parked", "same", PendingSendState.PARKED),
                ),
            )

        assertTrue(confirmed.isEmpty())
    }

    @Test
    fun promoteMovesTheChosenMessageAheadOfEarlierQueuedMessages() {
        val store = ChatSendStore()
        store.put(PendingSend("first", "scope", "session", "one", mode = BusySendMode.QUEUE))
        store.put(PendingSend("second", "scope", "session", "two", mode = BusySendMode.QUEUE))

        store.promote("second")

        assertEquals(listOf("second", "first"), store.all().map { it.id })
    }

    @Test
    fun recreationPreservesQueueAndQuarantinesAmbiguousSendsAcrossScopes() {
        var saved: String? = null
        val prefs = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { prefs.getString("rows", null) } answers { saved }
        every { prefs.edit() } returns editor
        every { editor.putString("rows", any()) } answers {
            saved = secondArg()
            editor
        }
        every { editor.commit() } returns true

        val first = ChatSendStore(prefs)
        first.put(
            PendingSend(
                "queued",
                "connection-a",
                "session-a",
                "later",
                attachments = listOf(Attachment("file:///private/photo", "photo.png", "image/png", 3)),
                mode = BusySendMode.QUEUE,
            ),
        )
        first.put(
            PendingSend(
                "sending",
                "connection-b",
                "session-b",
                "maybe",
                mode = BusySendMode.CORRECT,
                state = PendingSendState.SENDING,
            ),
        )
        first.park("connection-a", "session-a")

        val restored = ChatSendStore(prefs)
        assertEquals(PendingSendState.PARKED, restored.all().single { it.id == "queued" }.state)
        assertEquals(PendingSendState.UNKNOWN, restored.all().single { it.id == "sending" }.state)
        assertEquals("connection-a", restored.all().single { it.id == "queued" }.scope)
        assertEquals(
            "file:///private/photo",
            restored
                .all()
                .single { it.id == "queued" }
                .attachments
                .single()
                .uri,
        )
        assertEquals("session-b", restored.all().single { it.id == "sending" }.sessionId)

        restored.remove("queued")
        assertTrue(ChatSendStore(prefs).all().none { it.id == "queued" })
        assertEquals(1, ChatSendStore(prefs).all().size)
    }

    @Test
    fun recreationQuarantinesAcceptedReceiptWithoutAutomaticReplay() {
        var saved: String? = null
        val prefs = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { prefs.getString("rows", null) } answers { saved }
        every { prefs.edit() } returns editor
        every { editor.putString("rows", any()) } answers {
            saved = secondArg()
            editor
        }
        every { editor.commit() } returns true

        ChatSendStore(prefs).put(
            PendingSend(
                "accepted",
                "connection-a",
                "session-a",
                "possibly accepted",
                mode = BusySendMode.QUEUE,
                state = PendingSendState.ACCEPTED,
            ),
        )

        val restored = ChatSendStore(prefs).all().single()

        assertEquals(PendingSendState.ACCEPTED, restored.state)
        assertTrue(restored.requiresExactReconciliation)
        assertEquals(0, restored.attempts)
    }

    @Test
    fun uncertainReceiptGhostsAreHiddenWithoutConfirmingChangedServerIdentity() {
        val local = ChatMessage("send-1", MessageRole.USER, "repeat", serverRowId = 10)
        val server = ChatMessage("rest-session-20", MessageRole.USER, "repeat", serverRowId = 20)
        val reply = ChatMessage("rest-session-21", MessageRole.ASSISTANT, "done", serverRowId = 21)
        val receipt = pending("send-1", "repeat", PendingSendState.UNKNOWN).copy(userRowId = 10)
        val merged = mergeTranscriptWithLive(listOf(server, reply), listOf(local), preserveLiveIds = true)

        assertEquals(
            listOf(server.id, reply.id),
            messagesWithoutUnconfirmedReceipts(merged, listOf(receipt)).map { it.id },
        )
        assertTrue(pendingSendIdsConfirmedByDurableAliases(merged, listOf(receipt)).isEmpty())
    }

    @Test
    fun queuedBubblesAndConfirmedAliasesStayInTheTranscript() {
        val queued = ChatMessage("queued", MessageRole.USER, "later")
        val confirmed = ChatMessage("confirmed", MessageRole.USER, "delivered", restId = "rest-session-10")
        val pending = listOf(pending("queued", "later", PendingSendState.QUEUED), pending("confirmed", "delivered"))

        assertEquals(listOf(queued, confirmed), messagesWithoutUnconfirmedReceipts(listOf(queued, confirmed), pending))
    }

    @Test
    fun normalSendingAndAcceptedPromptsAreNotRecoveryItems() {
        val sends = PendingSendState.entries.map { pending(it.name, "prompt", it) }

        assertEquals(
            setOf(
                PendingSendState.QUEUED,
                PendingSendState.PARKED,
                PendingSendState.UNKNOWN,
                PendingSendState.REJECTED,
            ),
            sends.filter { it.needsRecovery }.map { it.state }.toSet(),
        )
        val live = sends.filterNot { it.needsRecovery }.map { ChatMessage(it.id, MessageRole.USER, it.text) }
        assertEquals(live, messagesWithoutUnconfirmedReceipts(live, sends))
    }

    @Test
    fun acknowledgementPersistsButDismissalRequiresExactReleasedUnknownSnapshot() {
        val store = ChatSendStore()
        val unknown = pending("unknown", "uncertain", PendingSendState.UNKNOWN)
        val queued = pending("queued", "later", PendingSendState.QUEUED)
        store.put(unknown)
        store.put(queued)
        assertEquals(false, store.dismissReleasedUnknown(unknown))
        store.update(unknown.id) { it.copy(userOrderingReleased = true) }
        val acknowledged = store.all().first()
        assertEquals(PendingSendState.UNKNOWN, acknowledged.state)
        assertEquals(false, store.dismissReleasedUnknown(unknown))
        assertEquals(false, store.dismissReleasedUnknown(acknowledged.copy(attempts = 1)))
        assertEquals(true, store.dismissReleasedUnknown(acknowledged))
        assertEquals(false, store.dismissReleasedUnknown(acknowledged))
        assertEquals(listOf(queued), store.all())
    }

    @Test
    fun promotionClearsAcknowledgementBeforeRetry() {
        val store = ChatSendStore()
        store.put(pending("unknown", "uncertain", PendingSendState.UNKNOWN).copy(userOrderingReleased = true))
        store.promote("unknown")
        assertEquals(PendingSendState.QUEUED, store.all().single().state)
        assertEquals(false, store.all().single().userOrderingReleased)
    }

    @Test
    fun submissionIdConfirmsAcceptedAndUnknownReceiptsEvenWhenTextWasRewritten() {
        val imageOnly =
            pending("send-img-only", "", PendingSendState.ACCEPTED).copy(requiresExactReconciliation = true)
        val unknownPhoto = pending("send-img-unknown", "Read code", PendingSendState.UNKNOWN)
        val unrelated = pending("send-other", "Other", PendingSendState.UNKNOWN)
        val restRows =
            listOf(
                ChatMessage(
                    id = "rest-session-3",
                    role = MessageRole.USER,
                    content = "What do you see in this image?\n\n[Image attached at: /srv/a.png]\n[screenshot]",
                    serverRowId = 3L,
                    submissionId = "send-img-only",
                ),
                ChatMessage(
                    id = "rest-session-5",
                    role = MessageRole.USER,
                    content = "Read code\n\n[Image attached at: /srv/b.png]\n[screenshot]",
                    serverRowId = 5L,
                    submissionId = "send-img-unknown",
                ),
            )

        assertEquals(
            setOf("send-img-only", "send-img-unknown"),
            pendingSendIdsConfirmedBySubmissionIds(
                restRows.mapNotNull { it.submissionId }.toSet(),
                listOf(imageOnly, unknownPhoto, unrelated),
            ),
        )
        assertEquals(
            setOf("send-img-only", "send-img-unknown"),
            pendingSendIdsConfirmedByDurableAliases(
                restRows,
                listOf(imageOnly, unknownPhoto, unrelated),
            ),
        )
    }
}
