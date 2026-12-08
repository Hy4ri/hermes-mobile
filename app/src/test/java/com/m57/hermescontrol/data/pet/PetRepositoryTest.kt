package com.m57.hermescontrol.data.pet

import androidx.compose.ui.graphics.ImageBitmap
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.PetInfoMetaResult
import com.m57.hermescontrol.data.ws.contract.PetInfoParams
import com.m57.hermescontrol.data.ws.contract.PetInfoResult
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import io.mockk.mockk
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

class PetRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scopeA =
        DataScope(
            connectionProfileId = "conn-a",
            baseUrl = "http://192.168.1.57:9119",
            activeProfileId = "default",
            inMemoryAuthGeneration = 1L,
        )

    private val scopeB =
        DataScope(
            connectionProfileId = "conn-a",
            baseUrl = "http://192.168.1.57:9119",
            activeProfileId = "work",
            inMemoryAuthGeneration = 1L,
        )

    private fun fakePngBase64(tag: String): String = Base64.getEncoder().encodeToString("PNG-$tag".toByteArray())

    private fun fullResult(
        slug: String = "boba",
        displayName: String = "Boba",
        revision: String = "100:200",
        scale: Double = 0.5,
        base64: String? = fakePngBase64(revision),
        unchanged: Boolean? = null,
    ) = PetInfoResult(
        enabled = true,
        slug = slug,
        displayName = displayName,
        mime = "image/png",
        spritesheetBase64 = base64,
        spritesheetRevision = revision,
        spritesheetUnchanged = unchanged,
        frameW = 192,
        frameH = 208,
        framesPerState = 6,
        framesByState = mapOf("idle" to 6, "wave" to 4),
        framesByRow = mapOf("idle" to 6, "waving" to 4),
        loopMs = 1100,
        scale = scale,
        stateRows =
            listOf(
                "idle",
                "running-right",
                "running-left",
                "waving",
                "jumping",
                "failed",
                "waiting",
                "running",
                "review",
            ),
    )

    private class FakeRpcCaller(
        private val handler: suspend (String, Any?) -> Any,
    ) : TypedRpcCaller {
        val calls = mutableListOf<Pair<String, Any?>>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <P, R> call(
            method: RpcMethod<P, R>,
            params: P,
        ): R {
            calls += method.name to params
            return handler(method.name, params) as R
        }
    }

    @Test
    fun refreshSkipsFullPetInfoWhenCachedRevisionMatchesMeta() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val cache = PetSheetCache(tempFolder.root)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            var decodeCount = 0

            val rpc =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "100:200",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullResult(revision = "100:200", scale = 0.5)
                        }

                        else -> {
                            error("unexpected method: $method")
                        }
                    }
                }

            val repo =
                PetRepository(
                    rpcCaller = rpc,
                    cache = cache,
                    decodeDispatcher = dispatcher,
                    decodeBitmap = {
                        decodeCount++
                        bitmap
                    },
                )

            val first = repo.refresh(scopeA)
            assertTrue(first.enabled)
            assertEquals("boba", first.slug)
            assertNotNull(first.bitmap)
            assertEquals(listOf(WsMethods.PET_INFO_META, WsMethods.PET_INFO), rpc.calls.map { it.first })
            assertEquals(1, decodeCount)

            // Second refresh with matching revision: meta only, zero pet.info calls.
            val second = repo.refresh(scopeA)
            assertTrue(second.enabled)
            assertEquals("100:200", second.spritesheetRevision)
            assertEquals(
                listOf(WsMethods.PET_INFO_META, WsMethods.PET_INFO, WsMethods.PET_INFO_META),
                rpc.calls.map { it.first },
            )
            assertEquals(1, decodeCount)
        }

    @Test
    fun newRevisionPassesKnownRevisionAndHandlesSpritesheetUnchanged() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val cache = PetSheetCache(tempFolder.root)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            var currentRev = "100:200"
            var serverUnchanged = false

            val rpc =
                FakeRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba v2",
                                scale = 0.7,
                                spritesheetRevision = currentRev,
                            )
                        }

                        WsMethods.PET_INFO -> {
                            if (serverUnchanged) {
                                fullResult(
                                    displayName = "Boba v2",
                                    revision = currentRev,
                                    scale = 0.7,
                                    base64 = null,
                                    unchanged = true,
                                )
                            } else {
                                fullResult(revision = currentRev, scale = 0.5)
                            }
                        }

                        else -> {
                            error("unexpected method: $method")
                        }
                    }
                }

            val repo = PetRepository(rpc, cache, dispatcher) { bitmap }
            repo.refresh(scopeA)

            // Revision moves; gateway replies spritesheetUnchanged=true.
            currentRev = "101:200"
            serverUnchanged = true
            val updated = repo.refresh(scopeA)

            val petInfoCalls = rpc.calls.filter { it.first == WsMethods.PET_INFO }
            assertEquals(2, petInfoCalls.size)
            assertEquals(PetInfoParams(knownRevision = "100:200"), petInfoCalls[1].second)
            assertTrue(updated.enabled)
            assertEquals("Boba v2", updated.displayName)
            assertEquals(0.7f, updated.scale, 0.001f)
            assertNotNull(updated.bitmap)
        }

    @Test
    fun olderGatewayMissingMetaFallsBackToFullPetInfo() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val cache = PetSheetCache(tempFolder.root)
            val bitmap = mockk<ImageBitmap>(relaxed = true)

            val rpc =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> throw HermesWsClient.HermesRpcException("Method not found", -32601)
                        WsMethods.PET_INFO -> fullResult(revision = "10:20")
                        else -> error("unexpected method: $method")
                    }
                }

            val repo = PetRepository(rpc, cache, dispatcher) { bitmap }
            val result = repo.refresh(scopeA)

            assertTrue(result.enabled)
            assertEquals("boba", result.slug)
            assertNotNull(result.bitmap)
            assertEquals(listOf(WsMethods.PET_INFO_META, WsMethods.PET_INFO), rpc.calls.map { it.first })
        }

    @Test
    fun cacheIsIsolatedPerDataScope() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val cache = PetSheetCache(tempFolder.root)
            val bitmapA = mockk<ImageBitmap>(relaxed = true)
            val bitmapB = mockk<ImageBitmap>(relaxed = true)
            val decodedTags = mutableListOf<String>()

            val rpcA =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "rev-a",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullResult(slug = "boba", revision = "rev-a", base64 = fakePngBase64("A"))
                        }

                        else -> {
                            error("unexpected")
                        }
                    }
                }
            val repoA =
                PetRepository(rpcA, cache, dispatcher) { bytes ->
                    decodedTags += String(bytes)
                    bitmapA
                }
            repoA.refresh(scopeA)

            // New repository reading scopeB must NOT see scopeA's disk cache.
            assertNull(cache.read(scopeB))
            assertNotNull(cache.read(scopeA))

            val rpcB =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "rev-a",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullResult(slug = "boba", revision = "rev-a", base64 = fakePngBase64("B"))
                        }

                        else -> {
                            error("unexpected")
                        }
                    }
                }
            val repoB =
                PetRepository(rpcB, cache, dispatcher) { bytes ->
                    decodedTags += String(bytes)
                    bitmapB
                }
            val resultB = repoB.refresh(scopeB)
            assertTrue(resultB.enabled)
            assertEquals(listOf(WsMethods.PET_INFO_META, WsMethods.PET_INFO), rpcB.calls.map { it.first })
            assertEquals(listOf("PNG-A", "PNG-B"), decodedTags)
        }

    @Test
    fun enabledFalseClearsMemoryButPreservesDiskSheet() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val cache = PetSheetCache(tempFolder.root)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            var enabled = true

            val rpc =
                FakeRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            if (enabled) {
                                PetInfoMetaResult(
                                    enabled = true,
                                    slug = "boba",
                                    displayName = "Boba",
                                    scale = 0.5,
                                    spritesheetRevision = "1:2",
                                )
                            } else {
                                PetInfoMetaResult(enabled = false)
                            }
                        }

                        WsMethods.PET_INFO -> {
                            fullResult(revision = "1:2")
                        }

                        else -> {
                            error("unexpected")
                        }
                    }
                }

            val repo = PetRepository(rpc, cache, dispatcher) { bitmap }
            repo.refresh(scopeA)
            assertTrue(repo.petInfo.value.enabled)
            assertNotNull(cache.read(scopeA))

            enabled = false
            val disabled = repo.refresh(scopeA)
            assertFalse(disabled.enabled)
            assertNull(disabled.bitmap)
            assertFalse(repo.petInfo.value.enabled)
            // Disk sheet is preserved so re-enabling does not re-download.
            assertNotNull(cache.read(scopeA))

            enabled = true
            val reEnabled = repo.refresh(scopeA)
            assertTrue(reEnabled.enabled)
            assertNotNull(reEnabled.bitmap)
            // Still only 1 pet.info call total.
            assertEquals(1, rpc.calls.count { it.first == WsMethods.PET_INFO })
        }

    @Test
    fun petRpcSerializersPreserveCamelCaseKeysUnderSnakeCaseJson() {
        val encodedParams =
            OkHttpProvider.json.encodeToJsonElement(
                RpcMethods.PET_INFO.params,
                PetInfoParams(knownRevision = "rev-42"),
            ) as JsonObject
        assertEquals(JsonPrimitive("rev-42"), encodedParams["knownRevision"])
        assertNull(encodedParams["known_revision"])

        val wireInfo =
            buildJsonObject {
                put("enabled", true)
                put("slug", "boba")
                put("displayName", "Boba")
                put("mime", "image/png")
                put("spritesheetBase64", "AAAA")
                put("spritesheetRevision", "rev-42")
                put("spritesheetUnchanged", false)
                put("frameW", 32)
                put("frameH", 32)
                put("framesPerState", 4)
                put("loopMs", 650)
                put("scale", 0.45)
                put(
                    "stateRows",
                    buildJsonArray {
                        add(JsonPrimitive("idle"))
                        add(JsonPrimitive("run"))
                    },
                )
            }
        val decodedInfo = OkHttpProvider.json.decodeFromJsonElement(RpcMethods.PET_INFO.result, wireInfo)
        assertTrue(decodedInfo.enabled)
        assertEquals("Boba", decodedInfo.displayName)
        assertEquals("AAAA", decodedInfo.spritesheetBase64)
        assertEquals("rev-42", decodedInfo.spritesheetRevision)
        assertEquals(32, decodedInfo.frameW)
        assertEquals(4, decodedInfo.framesPerState)
        assertEquals(listOf("idle", "run"), decodedInfo.stateRows)

        val wireMeta =
            buildJsonObject {
                put("enabled", true)
                put("slug", "boba")
                put("displayName", "Boba")
                put("scale", 0.45)
                put("spritesheetRevision", "rev-42")
            }
        val decodedMeta = OkHttpProvider.json.decodeFromJsonElement(RpcMethods.PET_INFO_META.result, wireMeta)
        assertEquals("Boba", decodedMeta.displayName)
        assertEquals("rev-42", decodedMeta.spritesheetRevision)
    }
}
