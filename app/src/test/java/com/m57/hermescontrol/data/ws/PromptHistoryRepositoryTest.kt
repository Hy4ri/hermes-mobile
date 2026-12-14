package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.PromptHistoryAddParams
import com.m57.hermescontrol.data.ws.contract.PromptHistoryAddResult
import com.m57.hermescontrol.data.ws.contract.PromptHistoryListParams
import com.m57.hermescontrol.data.ws.contract.PromptHistoryListResult
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for #2069: `prompt.history.list` / `.add` must suppress global
 * `WsEvent.RpcError` broadcasts and stop retrying after `-32601` until reset.
 */
class PromptHistoryRepositoryTest {
    @Test
    fun `default caller suppresses global RpcError events on list and add`() =
        runTest {
            mockkObject(HermesWsClient)
            try {
                coEvery {
                    HermesWsClient.call(
                        RpcMethods.PROMPT_HISTORY_LIST,
                        any<PromptHistoryListParams>(),
                        any(),
                        suppressErrorEvent = true,
                    )
                } returns PromptHistoryListResult(listOf("hello"))
                coEvery {
                    HermesWsClient.call(
                        RpcMethods.PROMPT_HISTORY_ADD,
                        any<PromptHistoryAddParams>(),
                        any(),
                        suppressErrorEvent = true,
                    )
                } returns PromptHistoryAddResult(ok = true)

                val repo = PromptHistoryRepository()
                assertEquals(listOf("hello"), repo.list())
                assertTrue(repo.add("world"))

                coVerify(exactly = 1) {
                    HermesWsClient.call(
                        RpcMethods.PROMPT_HISTORY_LIST,
                        any<PromptHistoryListParams>(),
                        any(),
                        suppressErrorEvent = true,
                    )
                }
                coVerify(exactly = 1) {
                    HermesWsClient.call(
                        RpcMethods.PROMPT_HISTORY_ADD,
                        any<PromptHistoryAddParams>(),
                        any(),
                        suppressErrorEvent = true,
                    )
                }
            } finally {
                unmockkObject(HermesWsClient)
            }
        }

    @Test
    fun `method not found latches unsupported until resetSupportState`() =
        runTest {
            val calls = mutableListOf<String>()
            var failUnsupported = true
            val fakeCaller =
                object : TypedRpcCaller {
                    @Suppress("UNCHECKED_CAST")
                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                    ): R {
                        calls += method.name
                        if (failUnsupported) {
                            throw HermesWsClient.HermesRpcException(
                                message = "unknown method: ${method.name}",
                                code = -32601,
                            )
                        }
                        return when (method) {
                            RpcMethods.PROMPT_HISTORY_LIST -> PromptHistoryListResult(listOf("saved")) as R
                            RpcMethods.PROMPT_HISTORY_ADD -> PromptHistoryAddResult(ok = true) as R
                            else -> error("Unexpected method: ${method.name}")
                        }
                    }
                }

            val repo = PromptHistoryRepository(caller = fakeCaller)

            assertNull(repo.list())
            // Latched: subsequent add() and list() must not hit the gateway.
            assertFalse(repo.add("first prompt"))
            assertFalse(repo.add("second prompt"))
            assertNull(repo.list())
            assertEquals(listOf(WsMethods.PROMPT_HISTORY_LIST), calls)

            // Reconnect / gateway upgrade resets the latch and resumes calls.
            failUnsupported = false
            repo.resetSupportState()
            assertEquals(listOf("saved"), repo.list())
            assertTrue(repo.add("after upgrade"))
            assertEquals(
                listOf(
                    WsMethods.PROMPT_HISTORY_LIST,
                    WsMethods.PROMPT_HISTORY_LIST,
                    WsMethods.PROMPT_HISTORY_ADD,
                ),
                calls,
            )
        }

    @Test
    fun `method not found from add also latches unsupported`() =
        runTest {
            val calls = mutableListOf<String>()
            val fakeCaller =
                object : TypedRpcCaller {
                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                    ): R {
                        calls += method.name
                        throw HermesWsClient.HermesRpcException(
                            message = "unknown method: prompt.history.add",
                            code = -32601,
                        )
                    }
                }

            val repo = PromptHistoryRepository(caller = fakeCaller)
            assertFalse(repo.add("one"))
            assertFalse(repo.add("two"))
            assertNull(repo.list())
            assertEquals(listOf(WsMethods.PROMPT_HISTORY_ADD), calls)
        }

    @Test
    fun `transient non-32601 error does not permanently latch unsupported`() =
        runTest {
            var attempts = 0
            val fakeCaller =
                object : TypedRpcCaller {
                    @Suppress("UNCHECKED_CAST")
                    override suspend fun <P, R> call(
                        method: RpcMethod<P, R>,
                        params: P,
                    ): R {
                        attempts++
                        if (attempts == 1) {
                            throw HermesWsClient.HermesRpcException("Request timed out", code = -1)
                        }
                        return PromptHistoryAddResult(ok = true) as R
                    }
                }

            val repo = PromptHistoryRepository(caller = fakeCaller)
            assertFalse(repo.add("first"))
            assertTrue(repo.add("second"))
            assertEquals(2, attempts)
        }
}
