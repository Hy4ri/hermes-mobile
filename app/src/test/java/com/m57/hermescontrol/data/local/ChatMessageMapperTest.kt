package com.m57.hermescontrol.data.local

import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.MessageProvenance
import com.m57.hermescontrol.ui.chat.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatMessageMapperTest {
    @Test
    fun entityToUiModel_mapsUnknownRoleToAssistant() {
        assertEquals(MessageRole.ASSISTANT, createEntityWithRole("UNKNOWN").toUiModel().role)
        assertEquals(MessageRole.ASSISTANT, createEntityWithRole("").toUiModel().role)
    }

    @Test
    fun entityToUiModel_mapsUnknownToolStatusToNull() {
        assertNull(createEntityWithToolStatus("UNKNOWN").toUiModel().toolStatus)
        assertNull(createEntityWithToolStatus("").toUiModel().toolStatus)
        assertNull(createEntityWithToolStatus(null).toUiModel().toolStatus)
    }

    private fun createEntityWithRole(role: String): ChatMessageEntity =
        ChatMessageEntity(
            id = "id",
            sessionId = "session",
            role = role,
            content = "content",
            timestamp = 0L,
        )

    private fun createEntityWithToolStatus(status: String?): ChatMessageEntity =
        ChatMessageEntity(
            id = "id",
            sessionId = "session",
            role = "TOOL",
            content = "content",
            timestamp = 0L,
            toolStatus = status,
        )

    @Test
    fun roundTripPreservesLocalPendingProvenance() {
        val roundTripped =
            ChatMessage(
                id = "pending",
                role = MessageRole.USER,
                content = "not submitted",
                messageProvenance = MessageProvenance.LOCAL_PENDING,
            ).toEntity("s").toUiModel()
        assertEquals(MessageProvenance.LOCAL_PENDING, roundTripped.messageProvenance)
    }

    @Test
    fun unknownPersistedProvenanceDoesNotInventDeliveryEvidence() {
        val entity =
            ChatMessageEntity(
                id = "legacy",
                sessionId = "s",
                role = "USER",
                content = "ambiguous",
                timestamp = 1L,
                messageProvenance = "future-value",
            )
        assertEquals(MessageProvenance.UNKNOWN, entity.toUiModel().messageProvenance)
    }

    @Test
    fun sessionStartMarkerDoesNotAcquireLocalOrder() {
        val entity =
            ChatMessageEntity(
                id = "uuid-session-created",
                sessionId = "s",
                role = "SYSTEM",
                content = "Session created",
                timestamp = 1000L,
                sortGroup = 1,
                sortOrder = 5L,
            )

        val ui = entity.toUiModel()

        assertNull(ui.localOrder)
        assertEquals(MessageRole.SYSTEM, ui.role)
        assertEquals("Session created", ui.content)
    }
}
