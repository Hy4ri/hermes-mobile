package com.m57.hermescontrol.ui.pet

import androidx.compose.ui.graphics.ImageBitmap
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.InMemoryPetPreferencesStore
import com.m57.hermescontrol.data.pet.PetRepository
import com.m57.hermescontrol.data.pet.PetSheetCache
import com.m57.hermescontrol.data.ws.ChangeEvents
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetGalleryResult
import com.m57.hermescontrol.data.ws.contract.PetInfoMetaResult
import com.m57.hermescontrol.data.ws.contract.PetInfoResult
import com.m57.hermescontrol.data.ws.contract.PetOkResult
import com.m57.hermescontrol.data.ws.contract.PetScaleParams
import com.m57.hermescontrol.data.ws.contract.PetScaleResult
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.PetSlugResult
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class PetViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val scopeA = DataScope("conn-a", "http://192.168.1.57:9119", "default", 1L)
    private val scopeB = DataScope("conn-a", "http://192.168.1.57:9119", "work", 1L)

    private fun b64(tag: String): String = Base64.getEncoder().encodeToString("PNG-$tag".toByteArray())

    private fun fullInfo(
        slug: String = "boba",
        displayName: String = "Boba",
        revision: String = "1:1",
        scale: Double = 0.5,
    ) = PetInfoResult(
        enabled = true,
        slug = slug,
        displayName = displayName,
        spritesheetBase64 = b64(revision),
        spritesheetRevision = revision,
        scale = scale,
    )

    private class RecordingRpcCaller(
        private val handler: suspend (String, Any?) -> Any,
    ) : TypedRpcCaller {
        val calls = mutableListOf<String>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <P, R> call(
            method: RpcMethod<P, R>,
            params: P,
        ): R {
            calls += method.name
            return handler(method.name, params) as R
        }
    }

    @Test
    fun petChangedHandlesNewRevisionScaleOnlyAndDisabledWithoutExtraRpcs() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val changeEvents = MutableSharedFlow<WsEvent.ChangeEvent>(extraBufferCapacity = 8)
            val changeAvail = MutableStateFlow(true)
            val connStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
            var currentRev = "1:1"

            val rpc =
                RecordingRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO -> fullInfo(revision = currentRev, scale = 0.5)
                        else -> error("unexpected: $method")
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = changeEvents,
                    changeEventsAvailable = changeAvail,
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            runCurrent()

            // New revision via pet.changed -> exactly 1 pet.info
            changeEvents.emit(
                WsEvent.ChangeEvent(
                    ChangeEvents.PET,
                    mapOf(
                        "enabled" to true,
                        "slug" to "boba",
                        "displayName" to "Boba",
                        "scale" to 0.5,
                        "spritesheetRevision" to "1:1",
                    ),
                ),
            )
            runCurrent()
            assertTrue(vm.petInfo.value.enabled)
            assertEquals(listOf(WsMethods.PET_INFO), rpc.calls)

            // Same revision, new scale -> 0 additional RPCs, scale updates
            changeEvents.emit(
                WsEvent.ChangeEvent(
                    ChangeEvents.PET,
                    mapOf(
                        "enabled" to true,
                        "slug" to "boba",
                        "displayName" to "Boba",
                        "scale" to 1.2,
                        "spritesheetRevision" to "1:1",
                    ),
                ),
            )
            runCurrent()
            assertEquals(1.2f, vm.petInfo.value.scale, 0.001f)
            assertEquals(1, rpc.calls.size)

            // enabled=false -> hides immediately with 0 RPCs
            changeEvents.emit(
                WsEvent.ChangeEvent(ChangeEvents.PET, mapOf("enabled" to false)),
            )
            runCurrent()
            assertFalse(vm.petInfo.value.enabled)
            assertNull(vm.petInfo.value.bitmap)
            assertEquals(1, rpc.calls.size)
        }

    @Test
    fun wsConnectAndReconnectTriggerMetaRefresh() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val changeEvents = MutableSharedFlow<WsEvent.ChangeEvent>()
            val connStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
            val rpc =
                RecordingRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "1:1",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(revision = "1:1")
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            PetViewModel(
                repository = repo,
                preferences = InMemoryPetPreferencesStore(),
                changeEvents = changeEvents,
                changeEventsAvailable = MutableStateFlow(true),
                connectionStatus = connStatus,
                scopeProvider = { scopeA },
                coroutineScopeOverride = backgroundScope,
            )
            runCurrent()
            assertTrue(rpc.calls.isEmpty())

            // Connect -> meta + full
            connStatus.value = ConnectionStatus.CONNECTED
            runCurrent()
            assertEquals(listOf(WsMethods.PET_INFO_META, WsMethods.PET_INFO), rpc.calls)

            // Disconnect + reconnect -> meta only (revision matches)
            connStatus.value = ConnectionStatus.DISCONNECTED
            runCurrent()
            connStatus.value = ConnectionStatus.CONNECTED
            runCurrent()
            assertEquals(
                listOf(WsMethods.PET_INFO_META, WsMethods.PET_INFO, WsMethods.PET_INFO_META),
                rpc.calls,
            )
        }

    @Test
    fun backstopPollRespectsCadenceAndStopsWhenHidden() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val changeAvail = MutableStateFlow(false)
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            var enabled = false

            val rpc =
                RecordingRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            if (enabled) {
                                PetInfoMetaResult(
                                    enabled = true,
                                    slug = "boba",
                                    displayName = "Boba",
                                    scale = 0.5,
                                    spritesheetRevision = "1:1",
                                )
                            } else {
                                PetInfoMetaResult(enabled = false)
                            }
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(revision = "1:1")
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = changeAvail,
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            runCurrent()
            // Initial connect refresh happened (1 meta call).
            assertEquals(1, rpc.calls.size)

            // Hidden -> no polling even after 120 s.
            advanceTimeBy(120_000)
            runCurrent()
            assertEquals(1, rpc.calls.size)

            // Visible, no change events, inactive -> polls every 10 s.
            vm.setChatVisible(true)
            runCurrent()
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(2, rpc.calls.size)

            // Enable pet -> active poll cadence slows to 60 s.
            enabled = true
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(vm.petInfo.value.enabled)
            val callsAfterEnable = rpc.calls.size

            advanceTimeBy(59_000)
            runCurrent()
            assertEquals(callsAfterEnable, rpc.calls.size)

            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(callsAfterEnable + 1, rpc.calls.size)

            // Background / hide -> stops polling completely.
            vm.setChatVisible(false)
            runCurrent()
            val callsWhenHidden = rpc.calls.size
            advanceTimeBy(180_000)
            runCurrent()
            assertEquals(callsWhenHidden, rpc.calls.size)
        }

    @Test
    fun profileSwitchDropsInFlightOldScopeResultAndReloadsNewScope() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            val gateScopeA = CompletableDeferred<PetInfoMetaResult>()
            var callCount = 0

            val rpc =
                RecordingRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            callCount++
                            if (callCount == 1) {
                                gateScopeA.await()
                            } else {
                                PetInfoMetaResult(
                                    enabled = true,
                                    slug = "fox",
                                    displayName = "Fox",
                                    scale = 0.6,
                                    spritesheetRevision = "2:2",
                                )
                            }
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(slug = "fox", displayName = "Fox", revision = "2:2", scale = 0.6)
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = MutableStateFlow(true),
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            runCurrent()
            // Scope A request is suspended in flight. Switch to Scope B!
            vm.onScopeChanged(scopeB)
            runCurrent()
            assertEquals("fox", vm.petInfo.value.slug)

            // Now complete Scope A's stale response — it was cancelled and must NOT overwrite Scope B.
            gateScopeA.complete(
                PetInfoMetaResult(
                    enabled = true,
                    slug = "boba",
                    displayName = "Boba",
                    scale = 0.5,
                    spritesheetRevision = "1:1",
                ),
            )
            runCurrent()
            assertEquals("fox", vm.petInfo.value.slug)
            assertEquals("Fox", vm.petInfo.value.displayName)
        }

    @Test
    fun setPetEnabledFalseCallsDisableAndHidesImmediately() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            val disableGate = CompletableDeferred<PetOkResult>()

            val rpc =
                RecordingRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "1:1",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(slug = "boba", displayName = "Boba", revision = "1:1", scale = 0.5)
                        }

                        WsMethods.PET_DISABLE -> {
                            disableGate.await()
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = MutableStateFlow(true),
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            runCurrent()
            assertTrue(vm.petInfo.value.enabled)

            vm.setPetEnabled(false)
            runCurrent()
            // Hidden immediately before pet.disable completes.
            assertFalse(vm.petInfo.value.enabled)
            assertTrue(WsMethods.PET_DISABLE in rpc.calls)

            disableGate.complete(PetOkResult(ok = true))
            runCurrent()
            assertFalse(vm.petInfo.value.enabled)
            assertNull(vm.actionError.value)
        }

    @Test
    fun setPetEnabledTrueSelectsLastActiveSlugOrOpensGallery() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            var galleryActive = "boba"
            var selectedSlug: String? = null
            var petEnabled = false

            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = petEnabled,
                                slug = if (petEnabled) "boba" else null,
                                displayName = if (petEnabled) "Boba" else null,
                                scale = 0.5,
                                spritesheetRevision = if (petEnabled) "1:1" else null,
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(slug = "boba", displayName = "Boba", revision = "1:1", scale = 0.5)
                        }

                        WsMethods.PET_GALLERY -> {
                            assertTrue((params as PetGalleryParams).localOnly)
                            PetGalleryResult(enabled = false, active = galleryActive)
                        }

                        WsMethods.PET_SELECT -> {
                            selectedSlug = (params as PetSlugParams).slug
                            petEnabled = true
                            PetSlugResult(ok = true, slug = selectedSlug!!, displayName = "Boba")
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = MutableStateFlow(true),
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            val openGalleryEvents = mutableListOf<Unit>()
            val collector =
                backgroundScope.launch {
                    vm.openGalleryEvents.collect { openGalleryEvents += it }
                }
            runCurrent()
            assertFalse(vm.petInfo.value.enabled)

            // Last active slug exists -> calls pet.select("boba") and does not open gallery.
            vm.setPetEnabled(true)
            runCurrent()
            assertEquals("boba", selectedSlug)
            assertTrue(vm.petInfo.value.enabled)
            assertEquals(0, openGalleryEvents.size)

            // When no active slug exists in gallery -> emits openGalleryEvents instead of pet.select.
            petEnabled = false
            galleryActive = ""
            selectedSlug = null
            vm.setPetEnabled(true)
            runCurrent()
            assertNull(selectedSlug)
            assertEquals(1, openGalleryEvents.size)
            collector.cancel()
        }

    @Test
    fun scaleSliderDebounces300MsAndRollsBackOnError() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            val sentScales = mutableListOf<Double>()
            var failScale = false

            val rpc =
                RecordingRpcCaller { method, params ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "1:1",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(slug = "boba", displayName = "Boba", revision = "1:1", scale = 0.5)
                        }

                        WsMethods.PET_SCALE -> {
                            val s = (params as PetScaleParams).scale!!
                            sentScales += s
                            if (failScale) {
                                throw HermesWsClient.HermesRpcException("scale write failed")
                            }
                            PetScaleResult(ok = true, scale = s)
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = MutableStateFlow(true),
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            runCurrent()
            assertEquals(0.5f, vm.petInfo.value.scale, 0.001f)

            // Rapid slider drags within 300ms -> only one pet.scale sent after 300ms.
            vm.onScalePreviewChanged(0.8f)
            advanceTimeBy(100)
            vm.onScalePreviewChanged(1.2f)
            advanceTimeBy(150)
            vm.onScalePreviewChanged(1.5f)
            runCurrent()
            assertEquals(1.5f, vm.pendingScale.value!!, 0.001f)
            assertEquals(0, sentScales.size)

            advanceTimeBy(299)
            runCurrent()
            assertEquals(0, sentScales.size)

            advanceTimeBy(1)
            runCurrent()
            assertEquals(1, sentScales.size)
            assertEquals(1.5, sentScales.single(), 0.001)
            assertEquals(1.5f, vm.petInfo.value.scale, 0.001f)
            assertNull(vm.pendingScale.value)

            // Failure rolls back to server value (1.5f) and surfaces error message.
            failScale = true
            vm.onScalePreviewChanged(2.4f)
            runCurrent()
            assertEquals(2.4f, vm.pendingScale.value!!, 0.001f)
            advanceTimeBy(300)
            runCurrent()
            assertNull(vm.pendingScale.value)
            assertEquals(1.5f, vm.petInfo.value.scale, 0.001f)
            assertEquals("scale write failed", vm.actionError.value)
        }

    @Test
    fun profileLockedConfigWriteSurfacesLockMessage() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)

            val rpc =
                RecordingRpcCaller { method, _ ->
                    when (method) {
                        WsMethods.PET_INFO_META -> {
                            PetInfoMetaResult(
                                enabled = true,
                                slug = "boba",
                                displayName = "Boba",
                                scale = 0.5,
                                spritesheetRevision = "1:1",
                            )
                        }

                        WsMethods.PET_INFO -> {
                            fullInfo(slug = "boba", displayName = "Boba", revision = "1:1", scale = 0.5)
                        }

                        WsMethods.PET_DISABLE -> {
                            throw HermesWsClient.HermesRpcException(HermesWsClient.PROFILE_LOCKED_MESSAGE)
                        }

                        else -> {
                            error("unexpected: $method")
                        }
                    }
                }
            val repo = PetRepository(rpc, PetSheetCache(tempFolder.root), dispatcher) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = InMemoryPetPreferencesStore(),
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = MutableStateFlow(true),
                    connectionStatus = connStatus,
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            runCurrent()
            assertTrue(vm.petInfo.value.enabled)

            vm.setPetEnabled(false)
            runCurrent()
            // Rolled back to enabled and surfaced the ProfileLock message.
            assertTrue(vm.petInfo.value.enabled)
            assertEquals(HermesWsClient.PROFILE_LOCKED_MESSAGE, vm.actionError.value)
        }

    @Test
    fun roamEnabledDefaultsToFalseAndPersistsToPreferences() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val prefs = InMemoryPetPreferencesStore()
            val repo =
                PetRepository(
                    RecordingRpcCaller { _, _ -> PetInfoMetaResult(enabled = false) },
                    PetSheetCache(tempFolder.root),
                    dispatcher,
                ) { bitmap }
            val vm =
                PetViewModel(
                    repository = repo,
                    preferences = prefs,
                    changeEvents = MutableSharedFlow(),
                    changeEventsAvailable = MutableStateFlow(true),
                    connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED),
                    scopeProvider = { scopeA },
                    coroutineScopeOverride = backgroundScope,
                )
            assertFalse(vm.roamEnabled.value)
            assertFalse(prefs.isRoamEnabled())

            vm.setRoamEnabled(true)
            assertTrue(vm.roamEnabled.value)
            assertTrue(prefs.isRoamEnabled())

            vm.setRoamEnabled(false)
            assertFalse(vm.roamEnabled.value)
            assertFalse(prefs.isRoamEnabled())
        }
}
