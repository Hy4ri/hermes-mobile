package com.m57.hermescontrol.data.remote

import com.m57.hermescontrol.data.model.HermesUpdateOffer
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class HermesUpdateContractTest {
    private fun withApi(test: suspend (MockWebServer, HermesApiService) -> Unit) {
        MockWebServer().use { server ->
            val api =
                Retrofit
                    .Builder()
                    .baseUrl(server.url("/"))
                    .addConverterFactory(OkHttpProvider.json.asConverterFactory("application/json".toMediaType()))
                    .build()
                    .create(HermesApiService::class.java)
            runBlocking { test(server, api) }
        }
    }

    @Test
    fun `trigger and status retain action identity and decode the durable snake case receipt`() =
        withApi { server, api ->
            server.enqueue(
                MockResponse().setBody("""{"ok":true,"name":"hermes-update","pid":42,"action_id":"run-a"}"""),
            )
            val trigger = requireNotNull(api.updateHermes().body())
            assertEquals("POST", server.takeRequest().method)
            assertEquals("run-a", trigger.action_id)

            server.enqueue(
                MockResponse().setBody(
                    """
                    {"name":"hermes-update","running":false,"exit_code":null,
                     "receipt":{"action_id":"run-a","finished_at":"2026-12-07T11:30:00Z","outcome":"success",
                                "post_version":"0.23.5","followups":[{"step":"restart","reason":"deferred"}]}}
                    """.trimIndent(),
                ),
            )
            val status = requireNotNull(api.getActionStatus("hermes-update", actionId = trigger.action_id).body())
            val request = server.takeRequest()
            assertEquals("/api/actions/hermes-update/status", request.requestUrl?.encodedPath)
            assertEquals("run-a", request.requestUrl?.queryParameter("action_id"))
            val receipt = requireNotNull(status.receipt)
            assertEquals("run-a", receipt.actionId)
            assertEquals("2026-12-07T11:30:00Z", receipt.finishedAt)
            assertEquals("0.23.5", receipt.postVersion)
            assertEquals("restart", receipt.followups?.single()?.step)
        }

    @Test
    fun `unknown current held and rollback are distinct server check results`() =
        withApi { server, api ->
            server.enqueue(
                MockResponse().setBody(
                    """{"behind":null,"update_available":false,"can_apply":true,"message":"Couldn't reach the update source"}""",
                ),
            )
            val unknown = checkResult(api, server)
            assertEquals(HermesUpdateOffer.UNKNOWN, unknown.offer)
            assertFalse(unknown.canApply)

            server.enqueue(MockResponse().setBody("""{"behind":0,"update_available":false,"can_apply":true}"""))
            assertEquals(HermesUpdateOffer.CURRENT, checkResult(api, server).offer)

            server.enqueue(
                MockResponse().setBody("""{"behind":0,"update_available":false,"can_apply":true,"held":"downgrade"}"""),
            )
            assertEquals(HermesUpdateOffer.HELD, checkResult(api, server).offer)

            server.enqueue(
                MockResponse().setBody(
                    """{"behind":-1,"update_available":true,"can_apply":true,"rollback_to":"0.23.5"}""",
                ),
            )
            val rollback = checkResult(api, server)
            assertEquals(HermesUpdateOffer.ROLLBACK, rollback.offer)
            assertTrue(rollback.canApply)
            assertEquals("0.23.5", rollback.rollback_to)

            server.enqueue(
                MockResponse().setBody(
                    """{"install_method":"apt","can_apply":false,"update_command":"pkg upgrade hermes-agent"}""",
                ),
            )
            val managed = checkResult(api, server)
            assertFalse(managed.canApply)
            assertEquals("pkg upgrade hermes-agent", managed.externalCommand)
        }

    private suspend fun checkResult(
        api: HermesApiService,
        server: MockWebServer,
    ) = requireNotNull(api.checkHermesUpdate(force = true).body()).also {
        assertEquals("/api/hermes/update/check?force=true", server.takeRequest().path)
    }
}
