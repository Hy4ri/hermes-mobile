package com.m57.hermescontrol.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplyToTargetTest {
    @Test
    fun `parseReplyTo rejects malformed entries and enforces backend bounds`() {
        assertNull(
            parseReplyTo(
                Json.parseToJsonElement("""{"reply_to":{"author":"system","excerpt":"hi","message_id":"m1"}}"""),
            ),
        )
        assertNull(
            parseReplyTo(
                Json.parseToJsonElement("""{"reply_to":{"author":"assistant","excerpt":"  ","message_id":"m1"}}"""),
            ),
        )
        assertNull(parseReplyTo(Json.parseToJsonElement("""{"reply_to":{"author":"assistant","excerpt":"hi"}}""")))
        assertNull(
            parseReplyTo(Json.parseToJsonElement("""{"reply_to":{"author":"user","excerpt":"hi","row_id":true}}""")),
        )
        assertNull(
            parseReplyTo(Json.parseToJsonElement("""{"reply_to":{"author":"user","excerpt":"hi","row_id":0}}""")),
        )

        val longExcerpt = "a".repeat(2500)
        val parsed =
            parseReplyTo(
                Json.parseToJsonElement(
                    """{"reply_to":{"author":"assistant","excerpt":"$longExcerpt","row_id":42}}""",
                ),
            )
        assertEquals("assistant", parsed?.author)
        assertEquals(2000, parsed?.excerpt?.length)
        assertEquals(42L, parsed?.rowId)
    }
}
