package com.m57.hermescontrol.data.remote

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/**
 * MockWebServer-based tests for [HermesApiService].
 *
 * Tests the Retrofit serialization + HTTP layer independently of the
 * real Hermes Gateway. Each test starts a local mock server, enqueues
 * canned JSON responses, and asserts the parsed response objects.
 */
class HermesApiServiceMockWebServerTest {
    private lateinit var mockServer: MockWebServer
    private lateinit var api: HermesApiService

    @Before
    fun setUp() {
        mockServer = MockWebServer()
        mockServer.start()

        api =
            Retrofit
                .Builder()
                .baseUrl(mockServer.url("/"))
                .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(HermesApiService::class.java)
    }

    @After
    fun tearDown() {
        mockServer.shutdown()
    }

    @Test
    fun getSessionMessages_withJsonObjectToolResult_deserializesSuccessfully() =
        runBlocking {
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {
                            "messages": [
                                {
                                    "role": "tool",
                                    "content": {"status": "ok", "items": [1, 2]},
                                    "type": "tool_result"
                                }
                            ]
                        }
                        """.trimIndent(),
                    ),
            )

            val response = api.getSessionMessages("test-session-id")
            assertTrue(response.isSuccessful)

            val body = response.body()
            assertNotNull(body)
            assertEquals(1, body!!.messages.size)
            assertEquals("tool", body.messages[0].role)
            assertEquals("{\"status\":\"ok\",\"items\":[1,2]}", body.messages[0].contentText)
        }

    @Test
    fun getSessionMessages_preservesSessionIdSlashes() =
        runBlocking {
            val sessionId = "session/with/slashes"
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{ "messages": [] }"""),
            )

            api.getSessionMessages(sessionId)

            val request = mockServer.takeRequest()
            assertEquals(
                "path should contain the session ID with slashes preserved",
                "/api/sessions/session/with/slashes/messages?offset=0&include_compacted=true",
                request.path,
            )
        }

    @Test
    fun getOAuthProviders_toleratesNumericExpiresAt() =
        runBlocking {
            mockServer.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """
                        {"providers":[{"id":"codex","name":"Codex","flow":"external",
                        "status":{"logged_in":true,"expires_at":1790766533634,"last_refresh":1790766000000}}]}
                        """.trimIndent(),
                    ),
            )

            val response = api.getOAuthProviders()
            assertTrue(response.isSuccessful)
            val status = response.body()!!.providers[0].status
            assertEquals("1790766533634", status.expiresAt)
            assertEquals("1790766000000", status.lastRefresh)
        }
}
