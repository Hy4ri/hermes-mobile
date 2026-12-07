package com.m57.hermescontrol.data.ws.contract

import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.GatewayContract
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.WsProfileParams
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientHelloTypesTest {
    private val json = OkHttpProvider.json

    @Test
    fun clientHelloParamsOmitsDefaultEmptyMapsAndNulls() {
        val encoded =
            json.encodeToJsonElement(
                ClientHelloParams.serializer(),
                ClientHelloParams(capabilities = ClientCapabilitiesParams(serverRequests = true)),
            )
        assertEquals(
            buildJsonObject {
                putJsonObject("capabilities") { put("server_requests", true) }
            },
            encoded,
        )
    }

    @Test
    fun clientHelloParamsEncodesAllFieldsMatchingContract() {
        val encoded =
            json
                .encodeToJsonElement(
                    ClientHelloParams.serializer(),
                    ClientHelloParams(
                        capabilities = ClientCapabilitiesParams(serverRequests = true),
                        replayEpoch = "ep-1",
                        watermarks = mapOf("s1" to 42),
                        sessionEpochs = mapOf("s1" to "ep-1"),
                        sessionProfiles = mapOf("s1" to "work"),
                    ),
                ).jsonObject

        assertEquals(
            setOf("capabilities", "replay_epoch", "watermarks", "session_epochs", "session_profiles"),
            encoded.keys,
        )
        assertEquals(
            emptyList<String>(),
            GatewayContract.paramKeyProblems(WsMethods.CLIENT_HELLO, encoded.keys),
        )
    }

    @Test
    fun clientHelloIsNotProfileScopedBecauseSchemaForbidsTopLevelProfile() {
        assertFalse(WsMethods.CLIENT_HELLO in WsMethods.PROFILE_SCOPED_METHODS)
        val params = mapOf<String, Any>("watermarks" to mapOf("s1" to 1))
        val decorated = WsProfileParams.decorate(WsMethods.CLIENT_HELLO, params)
        assertFalse("profile" in decorated)
    }

    @Test
    fun sessionResumedResultDecodesFullAndMinimalPayloads() {
        val fullRaw =
            """
            {
              "capabilities_result": {
                "server_requests": ["approval", "clarify"],
                "declines_not_shown": true,
                "canonical_clarify_batch": true,
                "client_activity": true
              },
              "skin_etag": "abc123",
              "per_session_replay": [
                {
                  "session_id": "s1",
                  "events": [{"type": "message.token", "session_id": "s1", "seq": 6, "payload": {"text": "hi"}}],
                  "latest_seq": 6,
                  "last_sequence": 6,
                  "epoch": "ep-1",
                  "replay_epoch": "ep-1",
                  "truncated": false,
                  "snapshot_required": false,
                  "count": 1,
                  "open_requests": null,
                  "error": null
                },
                {
                  "session_id": "s2",
                  "events": [],
                  "latest_seq": 0,
                  "last_sequence": 0,
                  "epoch": "",
                  "replay_epoch": "",
                  "truncated": false,
                  "snapshot_required": false,
                  "count": 0,
                  "error": "not_found"
                }
              ],
              "open_requests": [
                {"id": "req-1", "method": "approval", "params": {"session_id": "s1"}}
              ]
            }
            """.trimIndent()
        val full = json.decodeFromString(SessionResumedResult.serializer(), fullRaw)
        assertTrue(full.capabilitiesResult is JsonObject)
        assertEquals("abc123", full.skinEtag)
        assertEquals(2, full.perSessionReplay.size)
        assertEquals("s1", full.perSessionReplay[0].sessionId)
        assertEquals(6, full.perSessionReplay[0].latestSeq)
        assertEquals("not_found", full.perSessionReplay[1].error)
        assertEquals(1, full.openRequests.size)

        val minimal = json.decodeFromString(SessionResumedResult.serializer(), "{}")
        assertEquals("", minimal.skinEtag)
        assertTrue(minimal.perSessionReplay.isEmpty())
        assertTrue(minimal.openRequests.isEmpty())
    }

    @Test
    fun descriptorIsRegisteredWithContractName() {
        assertTrue("client.hello not in RpcMethods.all", RpcMethods.CLIENT_HELLO in RpcMethods.all)
        assertEquals(WsMethods.CLIENT_HELLO, RpcMethods.CLIENT_HELLO.name)
        assertEquals(
            emptyList<String>(),
            GatewayContract.paramsDescriptorProblems(
                RpcMethods.CLIENT_HELLO.name,
                RpcMethods.CLIENT_HELLO.params.descriptor,
            ),
        )
        // Verify unknown keys in capabilities_result don't break decoding
        val decoded =
            json.decodeFromString(
                SessionResumedResult.serializer(),
                Json.parseToJsonElement("""{"capabilities_result":{"future_flag":true}}""").toString(),
            )
        assertEquals(true, decoded.capabilitiesResult?.containsKey("future_flag"))
    }
}
