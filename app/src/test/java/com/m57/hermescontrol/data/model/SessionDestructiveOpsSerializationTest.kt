package com.m57.hermescontrol.data.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Wire-shape pins for the destructive session ops. The backend reads the
 * profile off these request BODIES (`SessionPrune` / `BulkDeleteSessions`) —
 * the `?profile=` query rewrite never reaches them — and its prune model is
 * `older_than_days` (the old `days` key was silently ignored, leaving the
 * server to prune its own 90-day default).
 */
class SessionDestructiveOpsSerializationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun pruneRequest_sendsServerFieldNames() {
        val encoded = json.encodeToString(PruneRequest(olderThanDays = 7, includeArchived = true, profile = "work"))
        val body = json.parseToJsonElement(encoded).jsonObject

        assertEquals("7", body["older_than_days"]!!.jsonPrimitive.content)
        assertEquals("work", body["profile"]!!.jsonPrimitive.content)
        // The old key must be gone: the backend ignores it.
        assertFalse(body.containsKey("days"))
    }

    @Test
    fun pruneRequest_alwaysSendsIncludeArchived() {
        // Json drops default values, so this key has no Kotlin default: an omitted
        // include_archived means the backend skips archived rows and, on an
        // auto-archiving store, deletes nothing at all.
        val included =
            json
                .parseToJsonElement(
                    json.encodeToString(PruneRequest(olderThanDays = 30, includeArchived = true)),
                ).jsonObject
        val excluded =
            json
                .parseToJsonElement(
                    json.encodeToString(PruneRequest(olderThanDays = 30, includeArchived = false)),
                ).jsonObject

        assertEquals("true", included["include_archived"]!!.jsonPrimitive.content)
        assertEquals("false", excluded["include_archived"]!!.jsonPrimitive.content)
    }

    @Test
    fun sessionPatch_sendsMutationIdentityOnlyWhenFenced() {
        val fenced =
            json
                .parseToJsonElement(
                    json.encodeToString(
                        SessionRenameRequest(
                            pinned = true,
                            requestId = "r-1",
                            expectedRevision = 3,
                            expectedGeneration = 0,
                        ),
                    ),
                ).jsonObject
        assertEquals("r-1", fenced["request_id"]!!.jsonPrimitive.content)
        assertEquals("3", fenced["expected_revision"]!!.jsonPrimitive.content)
        assertEquals("0", fenced["expected_generation"]!!.jsonPrimitive.content)

        // An older backend without the snapshot endpoint gets the body it always accepted.
        val plain = json.parseToJsonElement(json.encodeToString(SessionRenameRequest(title = "New"))).jsonObject
        assertEquals(setOf("title"), plain.keys)
    }
}
