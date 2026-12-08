package com.m57.hermescontrol.ui.pet

import androidx.compose.ui.graphics.ImageBitmap
import com.m57.hermescontrol.data.pet.PetThumbCache
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.PetExportResult
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetGalleryResult
import com.m57.hermescontrol.data.ws.contract.PetRenameParams
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.PetSlugResult
import com.m57.hermescontrol.data.ws.contract.PetThumbParams
import com.m57.hermescontrol.data.ws.contract.PetThumbResult
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class PetGalleryViewModelTest {
    private class RecordingRpcCaller(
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

    private fun dataUri(tag: String): String =
        "data:image/png;base64," + Base64.getEncoder().encodeToString("IMG-$tag".toByteArray())

    @Test
    fun loadShowsLocalFirstThenMergesRemoteManifest() =
        runTest {
            val remoteGate = CompletableDeferred<PetGalleryResult>()
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            val p = params as PetGalleryParams
                            if (p.localOnly) {
                                PetGalleryResult(
                                    enabled = true,
                                    active = "boba",
                                    pets =
                                        listOf(
                                            PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true),
                                        ),
                                )
                            } else {
                                remoteGate.await()
                            }
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            val vm =
                PetGalleryViewModel(
                    rpcCaller = rpc,
                    thumbCache = PetThumbCache(rpcCaller = rpc),
                    coroutineScopeOverride = backgroundScope,
                )
            vm.load()
            runCurrent()

            // Local results visible while remote is still in flight.
            assertFalse(vm.uiState.value.isLoadingInitial)
            assertTrue(vm.uiState.value.isLoadingRemote)
            assertEquals(
                listOf("boba"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )

            // Remote completes and merges without dropping local entry.
            remoteGate.complete(
                PetGalleryResult(
                    enabled = true,
                    active = "boba",
                    pets =
                        listOf(
                            PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true, curated = true),
                            PetGalleryEntry(slug = "mochi", displayName = "Mochi", installed = false, curated = true),
                            PetGalleryEntry(slug = "zuzu", displayName = "Zuzu", installed = false, curated = false),
                        ),
                ),
            )
            runCurrent()
            assertFalse(vm.uiState.value.isLoadingRemote)
            assertFalse(vm.uiState.value.remoteManifestOffline)
            assertEquals(
                listOf("boba", "mochi", "zuzu"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )
        }

    @Test
    fun rankingAndDiacriticsInsensitiveSearchFilterDisplayNameAndSlug() =
        runTest {
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            val p = params as PetGalleryParams
                            if (p.localOnly) {
                                PetGalleryResult(enabled = false, active = "", pets = emptyList())
                            } else {
                                PetGalleryResult(
                                    enabled = false,
                                    active = "",
                                    pets =
                                        listOf(
                                            PetGalleryEntry(
                                                slug = "z-other",
                                                displayName = "Zebra",
                                                installed = false,
                                                curated = false,
                                            ),
                                            PetGalleryEntry(
                                                slug = "cafe-cat",
                                                displayName = "Café Cat",
                                                installed = false,
                                                curated = true,
                                            ),
                                            PetGalleryEntry(
                                                slug = "my-pet",
                                                displayName = "Zoe",
                                                installed = true,
                                                generated = true,
                                            ),
                                            PetGalleryEntry(
                                                slug = "alpha-curated",
                                                displayName = "Alpha",
                                                installed = false,
                                                curated = true,
                                            ),
                                        ),
                                )
                            }
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            val vm = PetGalleryViewModel(rpcCaller = rpc, coroutineScopeOverride = backgroundScope)
            vm.load()
            runCurrent()

            // Ranking: installed -> curated (alphabetical) -> rest.
            assertEquals(
                listOf("my-pet", "alpha-curated", "cafe-cat", "z-other"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )

            // Search by diacritics-stripped displayName ("cafe" matches "Café Cat").
            vm.setSearchQuery("CAFE")
            assertEquals(
                listOf("cafe-cat"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )

            // Search by slug.
            vm.setSearchQuery("z-other")
            assertEquals(
                listOf("z-other"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )

            // Filter by Created.
            vm.setSearchQuery("")
            vm.setFilter(PetGalleryFilter.CREATED)
            assertEquals(
                listOf("my-pet"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )
        }

    @Test
    fun thumbCacheEnforcesLruLimitDedupesConcurrentRequestsTimesOutAndNeverCachesFailure() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            var thumbCalls = 0
            val dedupeGate = CompletableDeferred<PetThumbResult>()
            var failNext = false

            val rpc =
                RecordingRpcCaller { method, params ->
                    assertEquals(WsMethods.PET_THUMB, method)
                    thumbCalls++
                    val slug = (params as PetThumbParams).slug
                    when (slug) {
                        "concurrent" -> {
                            dedupeGate.await()
                        }

                        "slow" -> {
                            delay(20_000L)
                            PetThumbResult(ok = true, slug = slug, dataUri = dataUri(slug))
                        }

                        "flaky" -> {
                            if (failNext) {
                                throw HermesWsClient.HermesRpcException("thumb failed")
                            }
                            PetThumbResult(ok = true, slug = slug, dataUri = dataUri(slug))
                        }

                        else -> {
                            PetThumbResult(ok = true, slug = slug, dataUri = dataUri(slug))
                        }
                    }
                }

            val cache =
                PetThumbCache(
                    rpcCaller = rpc,
                    maxEntries = 120,
                    timeoutMs = 15_000L,
                    decodeDispatcher = dispatcher,
                    decodeBitmap = { bitmap },
                )

            // 1. Concurrent requests for one slug dedupe to a single RPC.
            val d1 = async { cache.getOrLoad("concurrent") }
            val d2 = async { cache.getOrLoad("concurrent") }
            runCurrent()
            assertEquals(1, thumbCalls)
            dedupeGate.complete(PetThumbResult(ok = true, slug = "concurrent", dataUri = dataUri("concurrent")))
            val results = awaitAll(d1, d2)
            assertNotNull(results[0])
            assertNotNull(results[1])
            assertEquals(1, thumbCalls)

            // 2. Timeout at 15 s returns null and is NOT cached.
            val slowDeferred = async { cache.getOrLoad("slow") }
            runCurrent()
            advanceTimeBy(15_001L)
            runCurrent()
            assertNull(slowDeferred.await())
            assertNull(cache.getCached("slow"))

            // 3. Failure returns null and is NOT cached; subsequent call succeeds.
            failNext = true
            assertNull(cache.getOrLoad("flaky"))
            assertNull(cache.getCached("flaky"))
            failNext = false
            assertNotNull(cache.getOrLoad("flaky"))
            assertNotNull(cache.getCached("flaky"))

            // 4. Max 120 entries enforced by LRU eviction.
            for (i in 1..130) {
                assertNotNull(cache.getOrLoad("pet-$i"))
            }
            assertEquals(120, cache.size())
            assertNull(cache.getCached("pet-1"))
            assertNotNull(cache.getCached("pet-130"))
        }

    @Test
    fun adoptMarksOnlyTargetCardBusyAndRestoresStateOnError() =
        runTest {
            val selectGate = CompletableDeferred<PetSlugResult>()
            var shouldFail = false
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            PetGalleryResult(
                                enabled = true,
                                active = "boba",
                                pets =
                                    listOf(
                                        PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true),
                                        PetGalleryEntry(slug = "mochi", displayName = "Mochi", installed = false),
                                    ),
                            )
                        }

                        WsMethods.PET_SELECT -> {
                            assertNotNull((params as PetSlugParams).slug)
                            if (shouldFail) {
                                throw HermesWsClient.HermesRpcException("profile locked")
                            }
                            selectGate.await()
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            val vm = PetGalleryViewModel(rpcCaller = rpc, coroutineScopeOverride = backgroundScope)
            vm.load()
            runCurrent()

            vm.adopt("mochi")
            runCurrent()
            assertEquals(setOf("mochi"), vm.uiState.value.busySlugs)

            selectGate.complete(PetSlugResult(ok = true, slug = "mochi", displayName = "Mochi"))
            runCurrent()
            assertTrue(
                vm.uiState.value.busySlugs
                    .isEmpty(),
            )
            assertEquals("mochi", vm.uiState.value.activeSlug)
            assertTrue(
                vm.uiState.value.entries
                    .first { it.slug == "mochi" }
                    .installed,
            )

            // Failure restores previous activeSlug and surfaces error.
            shouldFail = true
            vm.adopt("boba")
            runCurrent()
            assertTrue(
                vm.uiState.value.busySlugs
                    .isEmpty(),
            )
            assertEquals("mochi", vm.uiState.value.activeSlug)
            assertEquals("profile locked", vm.uiState.value.actionError)
        }

    @Test
    fun remoteManifestFailureKeepsInstalledPetsVisibleWithOfflineBanner() =
        runTest {
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            val p = params as PetGalleryParams
                            if (p.localOnly) {
                                PetGalleryResult(
                                    enabled = true,
                                    active = "boba",
                                    pets =
                                        listOf(
                                            PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true),
                                        ),
                                )
                            } else {
                                throw HermesWsClient.HermesRpcException("catalog unreachable")
                            }
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            val vm = PetGalleryViewModel(rpcCaller = rpc, coroutineScopeOverride = backgroundScope)
            vm.load()
            runCurrent()

            assertFalse(vm.uiState.value.isLoadingInitial)
            assertFalse(vm.uiState.value.isLoadingRemote)
            assertNull(vm.uiState.value.loadError)
            assertTrue(vm.uiState.value.remoteManifestOffline)
            assertEquals(
                listOf("boba"),
                vm.uiState.value.filteredEntries
                    .map { it.slug },
            )
        }

    @Test
    fun renameRekeysCardKeepsActiveAndRejectsBlankName() =
        runTest {
            var renameParam: PetRenameParams? = null
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            PetGalleryResult(
                                enabled = true,
                                active = "boba",
                                pets =
                                    listOf(
                                        PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true),
                                    ),
                            )
                        }

                        WsMethods.PET_RENAME -> {
                            renameParam = params as PetRenameParams
                            PetSlugResult(ok = true, slug = "super-boba", displayName = "Super Boba")
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            val vm = PetGalleryViewModel(rpcCaller = rpc, coroutineScopeOverride = backgroundScope)
            vm.load()
            runCurrent()

            // Blank name rejected client-side without RPC.
            vm.rename("boba", "   ")
            runCurrent()
            assertNull(renameParam)
            assertNotNull(vm.uiState.value.actionError)

            // Valid rename re-keys card and preserves active state.
            vm.rename("boba", " Super Boba ")
            runCurrent()
            assertEquals(PetRenameParams(slug = "boba", name = "Super Boba"), renameParam)
            assertEquals("super-boba", vm.uiState.value.activeSlug)
            assertEquals(
                listOf("super-boba"),
                vm.uiState.value.entries
                    .map { it.slug },
            )
            assertEquals(
                "Super Boba",
                vm.uiState.value.entries
                    .single()
                    .displayName,
            )
            assertNull(vm.uiState.value.actionError)
        }

    @Test
    fun removeHidesActivePetAndLabelsDeleteVsUninstall() =
        runTest {
            val removedSlugs = mutableListOf<String>()
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            PetGalleryResult(
                                enabled = true,
                                active = "custom-fox",
                                pets =
                                    listOf(
                                        PetGalleryEntry(
                                            slug = "custom-fox",
                                            displayName = "Custom Fox",
                                            installed = true,
                                            generated = true,
                                        ),
                                        PetGalleryEntry(
                                            slug = "boba",
                                            displayName = "Boba",
                                            installed = true,
                                            generated = false,
                                            spritesheetUrl = "https://example.com/boba.png",
                                        ),
                                    ),
                            )
                        }

                        WsMethods.PET_REMOVE -> {
                            val slug = (params as PetSlugParams).slug
                            removedSlugs += slug
                            PetSlugResult(ok = true, slug = slug)
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            assertEquals("Delete", PetGalleryViewModel.removeActionLabel(generated = true))
            assertEquals("Uninstall", PetGalleryViewModel.removeActionLabel(generated = false))

            val vm = PetGalleryViewModel(rpcCaller = rpc, coroutineScopeOverride = backgroundScope)
            val activeRemovedEvents = mutableListOf<Unit>()
            val collector = backgroundScope.launch { vm.activePetRemovedEvents.collect { activeRemovedEvents += it } }
            vm.load()
            runCurrent()

            // Remove active generated pet -> companion hides and card removed.
            vm.remove("custom-fox")
            runCurrent()
            assertEquals(listOf("custom-fox"), removedSlugs)
            assertEquals("", vm.uiState.value.activeSlug)
            assertFalse(vm.uiState.value.enabled)
            assertEquals(1, activeRemovedEvents.size)
            assertEquals(
                listOf("boba"),
                vm.uiState.value.entries
                    .map { it.slug },
            )

            // Uninstall catalog pet -> remains in catalog with installed=false.
            vm.remove("boba")
            runCurrent()
            assertEquals(listOf("custom-fox", "boba"), removedSlugs)
            assertFalse(
                vm.uiState.value.entries
                    .single()
                    .installed,
            )
            collector.cancel()
        }

    @Test
    fun exportDecodesZipBase64WritesBytesAndReportsWriteFailure() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val rawZip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x01, 0x02, 0x03)
            val encodedZip = Base64.getEncoder().encodeToString(rawZip)
            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_GALLERY -> {
                            PetGalleryResult(
                                enabled = true,
                                active = "boba",
                                pets =
                                    listOf(
                                        PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true),
                                    ),
                            )
                        }

                        WsMethods.PET_EXPORT -> {
                            assertEquals("boba", (params as PetSlugParams).slug)
                            PetExportResult(ok = true, filename = "boba-pet.zip", zipBase64 = encodedZip)
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }

            val vm =
                PetGalleryViewModel(
                    rpcCaller = rpc,
                    ioDispatcher = dispatcher,
                    coroutineScopeOverride = backgroundScope,
                )
            vm.load()
            runCurrent()

            vm.prepareExport("boba")
            runCurrent()
            val pending = vm.uiState.value.pendingExport
            assertNotNull(pending)
            assertEquals("boba-pet.zip", pending!!.filename)

            // Write succeeds with exact decoded zip bytes.
            val out = ByteArrayOutputStream()
            vm.completeExport(pending) {
                PetExport.decodeAndWrite(pending.zipBase64) { out }
            }
            runCurrent()
            assertArrayEquals(rawZip, out.toByteArray())
            assertEquals("boba-pet.zip", vm.uiState.value.actionNotice)
            assertNull(vm.uiState.value.actionError)

            // Write failure surfaces error message.
            vm.completeExport(pending) {
                PetExport.decodeAndWrite(pending.zipBase64) { throw IOException("disk full") }
            }
            runCurrent()
            assertEquals("disk full", vm.uiState.value.actionError)
        }
}
