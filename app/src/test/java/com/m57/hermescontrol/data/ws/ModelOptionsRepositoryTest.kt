package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.model.ModelOptionsResponse
import com.m57.hermescontrol.data.model.PickerFallbackRoute
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.ws.contract.ModelOptionsParams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelOptionsRepositoryTest {
    private val fallback = NetworkResult.Success(ModelOptionsResponse(emptyList()))

    @Test
    fun `connected uses raw JSON and preserves refresh flags without REST`() =
        runTest {
            val repository =
                ModelOptionsRepository(
                    connected = { true },
                    request = { params ->
                        assertEquals(ModelOptionsParams(refresh = true, includeUnconfigured = false), params)
                        Json.parseToJsonElement("""{"providers":[{"slug":"test","name":"Test","models":["a"]}]}""")
                    },
                    rest = { _, _, _ -> error("REST must not run") },
                )
            val result = repository.load(true) as NetworkResult.Success
            assertEquals(
                "test",
                result.data.providers
                    .single()
                    .slug,
            )
            assertTrue(WsMethods.MODEL_OPTIONS in WsMethods.PROFILE_SCOPED_METHODS)
        }

    @Test
    fun `disconnected bypasses RPC`() =
        runTest {
            val repository =
                ModelOptionsRepository(
                    connected = { false },
                    request = { error("RPC must not run") },
                    rest = { refresh, _, _ ->
                        assertTrue(refresh)
                        fallback
                    },
                )
            assertEquals(fallback, repository.load(true))
        }

    @Test
    fun `RPC failure and malformed envelopes use REST`() =
        runTest {
            for (wire in listOf(null, "{}", "[]", """{"providers":null}""")) {
                var restCalls = 0
                val repository =
                    ModelOptionsRepository(
                        connected = { true },
                        request = { if (wire == null) error("Unsupported method") else Json.parseToJsonElement(wire) },
                        rest = { _, _, _ ->
                            restCalls++
                            fallback
                        },
                    )
                assertEquals(fallback, repository.load())
                assertEquals(1, restCalls)
            }
        }

    @Test
    fun `cancelled screen never falls back`() =
        runTest {
            val started = CompletableDeferred<Unit>()
            var restCalls = 0
            val repository =
                ModelOptionsRepository(
                    connected = { true },
                    request = {
                        started.complete(Unit)
                        awaitCancellation()
                    },
                    rest = { _, _, _ ->
                        restCalls++
                        fallback
                    },
                )
            val job = async { repository.load() }
            started.await()
            job.cancel()
            job.join()
            assertEquals(0, restCalls)
        }

    @Test
    fun `include unconfigured flag is propagated to RPC and REST`() =
        runTest {
            val rpcRepository =
                ModelOptionsRepository(
                    connected = { true },
                    request = { params ->
                        assertEquals(
                            ModelOptionsParams(refresh = false, includeUnconfigured = true),
                            params,
                        )
                        Json.parseToJsonElement("""{"providers":[]}""")
                    },
                    rest = { _, _, _ -> error("REST must not run") },
                )
            assertTrue(rpcRepository.load(includeUnconfigured = true) is NetworkResult.Success)

            var restIncludeUnconfigured: Boolean? = null
            val restRepository =
                ModelOptionsRepository(
                    connected = { false },
                    request = { error("RPC must not run") },
                    rest = { _, includeUnconfigured, _ ->
                        restIncludeUnconfigured = includeUnconfigured
                        fallback
                    },
                )
            assertEquals(fallback, restRepository.load(includeUnconfigured = true))
            assertEquals(true, restIncludeUnconfigured)
        }

    @Test
    fun `loadSessionServingFallback passes session_id and explicit_only over RPC without REST`() =
        runTest {
            val repository =
                ModelOptionsRepository(
                    connected = { true },
                    request = { params ->
                        assertEquals(
                            ModelOptionsParams(sessionId = "sess-42", explicitOnly = true),
                            params,
                        )
                        Json.parseToJsonElement(
                            """{"providers":[],"serving_fallback":{"provider":"openrouter","model":"backup-1"}}""",
                        )
                    },
                    rest = { _, _, _ -> error("REST must not run") },
                )
            assertEquals(
                PickerFallbackRoute(model = "backup-1", provider = "openrouter"),
                repository.loadSessionServingFallback("sess-42"),
            )

            val disconnectedRepository =
                ModelOptionsRepository(
                    connected = { false },
                    request = { error("RPC must not run") },
                    rest = { _, _, _ -> error("REST must not run") },
                )
            assertNull(disconnectedRepository.loadSessionServingFallback("sess-42"))
        }
}
