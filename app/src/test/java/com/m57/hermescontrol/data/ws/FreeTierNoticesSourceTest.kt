package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeTierNoticesSourceTest {
    @Test
    fun `method not found caches unsupported until reset`() =
        runTest {
            var calls = 0
            val caller =
                object : TypedRpcCaller {
                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                    ): R {
                        calls++
                        throw HermesWsClient.HermesRpcException("Method not found", -32601)
                    }

                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                        timeoutMs: Long,
                    ): R = call(method, params)
                }

            val source = FreeTierNoticesSource(caller)
            source.refresh()
            source.refresh()
            assertEquals(1, calls)
            assertTrue(source.notices.value.isEmpty())

            source.reset()
            source.refresh()
            assertEquals(2, calls)
        }

    @Test
    fun `dismiss hides dismissible notice without hiding non-dismissible limit card`() =
        runTest {
            val payload: JsonElement =
                Json.parseToJsonElement(
                    """
                    {
                      "notices": [
                        {
                          "id": "tray-1",
                          "placement": "tray",
                          "title": "Low balance",
                          "dismissible": true
                        },
                        {
                          "id": "limit-1",
                          "placement": "limit_card",
                          "title": "Limit reached",
                          "dismissible": false
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            val caller =
                object : TypedRpcCaller {
                    @Suppress("UNCHECKED_CAST")
                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                    ): R = payload as R

                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                        timeoutMs: Long,
                    ): R = call(method, params)
                }

            val source = FreeTierNoticesSource(caller)
            source.refresh()
            assertEquals("tray-1", source.activeTrayNotice()?.id)
            assertEquals("limit-1", source.activeLimitCard()?.id)

            source.dismiss("tray-1")
            source.dismiss("limit-1")
            assertNull(source.activeTrayNotice())
            assertNotNull(source.activeLimitCard())
            assertEquals("limit-1", source.activeLimitCard()?.id)
        }
}
