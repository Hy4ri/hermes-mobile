package com.m57.hermescontrol.ui.pet.create

import androidx.compose.ui.graphics.ImageBitmap
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.PetCancelParams
import com.m57.hermescontrol.data.ws.contract.PetDraft
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.data.ws.contract.PetGalleryParams
import com.m57.hermescontrol.data.ws.contract.PetGalleryResult
import com.m57.hermescontrol.data.ws.contract.PetGenProvider
import com.m57.hermescontrol.data.ws.contract.PetGenerateParams
import com.m57.hermescontrol.data.ws.contract.PetGenerateResult
import com.m57.hermescontrol.data.ws.contract.PetGenerateStatusResult
import com.m57.hermescontrol.data.ws.contract.PetHatchParams
import com.m57.hermescontrol.data.ws.contract.PetHatchResult
import com.m57.hermescontrol.data.ws.contract.PetOkResult
import com.m57.hermescontrol.data.ws.contract.PetSlugParams
import com.m57.hermescontrol.data.ws.contract.PetSlugResult
import com.m57.hermescontrol.data.ws.contract.PetSpritePayload
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import com.m57.hermescontrol.notification.PetHatchNotificationSink
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class PetCreateViewModelTest {
    private data class RecordedCall(
        val method: String,
        val params: Any?,
        val timeoutMs: Long?,
    )

    private class RecordingRpcCaller(
        private val handler: suspend (String, Any?, Long?) -> Any,
    ) : TypedRpcCaller {
        val calls = mutableListOf<RecordedCall>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <P, R> call(
            method: RpcMethod<P, R>,
            params: P,
        ): R {
            calls += RecordedCall(method.name, params, null)
            return handler(method.name, params, null) as R
        }

        @Suppress("UNCHECKED_CAST")
        override suspend fun <P, R> call(
            method: RpcMethod<P, R>,
            params: P,
            timeoutMs: Long,
        ): R {
            calls += RecordedCall(method.name, params, timeoutMs)
            return handler(method.name, params, timeoutMs) as R
        }
    }

    private class RecordingHatchLease : PetHatchLease {
        var acquireCount = 0
        var releaseCount = 0
        val isHeld: Boolean get() = acquireCount > releaseCount

        override fun acquire() {
            acquireCount++
        }

        override fun release() {
            releaseCount++
        }
    }

    private class RecordingNotifier : PetHatchNotificationSink {
        val progressEvents = mutableListOf<String>()
        val completedNames = mutableListOf<String>()
        val failedNames = mutableListOf<String>()
        var cancelled = 0

        override fun showProgress(
            petName: String,
            statusText: String,
            done: Int?,
            total: Int?,
        ) {
            progressEvents += "$petName:$statusText:$done/$total"
        }

        override fun showComplete(petName: String) {
            completedNames += petName
        }

        override fun showFailed(
            petName: String,
            message: String?,
        ) {
            failedNames += "$petName:${message.orEmpty()}"
        }

        override fun cancelAll() {
            cancelled++
        }
    }

    private fun availableStatus() =
        PetGenerateStatusResult(
            available = true,
            providers =
                listOf(
                    PetGenProvider(name = "gemini", label = "Gemini", default = true),
                    PetGenProvider(name = "openai", label = "OpenAI", default = false),
                ),
        )

    private fun sampleGenerateResult(token: String = "tok-1") =
        PetGenerateResult(
            ok = true,
            token = token,
            drafts =
                listOf(
                    PetDraft(0, "data:image/png;base64,DRAFT0"),
                    PetDraft(1, "data:image/png;base64,DRAFT1"),
                ),
        )

    @Test
    fun statusUnavailableDisablesGeneration() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val caller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> {
                            PetGenerateStatusResult(
                                available = false,
                                providers = emptyList(),
                            )
                        }

                        else -> {
                            error("Unexpected RPC: $method")
                        }
                    }
                }
            val vm =
                PetCreateViewModel(
                    rpcCaller = caller,
                    events = MutableSharedFlow(extraBufferCapacity = 8),
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = RecordingHatchLease(),
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                )
            runCurrent()

            vm.updatePrompt("A sleepy fox")
            assertEquals(PetGenerateAvailability.Unavailable, vm.uiState.value.availability)
            assertFalse(vm.uiState.value.canGenerate)

            vm.generate()
            runCurrent()
            assertEquals(listOf(WsMethods.PET_GENERATE_STATUS), caller.calls.map { it.method })
        }

    @Test
    fun generateStreamsDraftsWithTokenFenceAndUses15MinTimeout() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val rpcDeferred = CompletableDeferred<PetGenerateResult>()
            val caller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> rpcDeferred.await()
                        else -> error("Unexpected RPC: $method")
                    }
                }
            val events = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val vm =
                PetCreateViewModel(
                    rpcCaller = caller,
                    events = events,
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = RecordingHatchLease(),
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                )
            runCurrent()

            vm.updatePrompt("Sleepy red panda")
            vm.selectStyle("chibi")
            vm.selectDraftCount(3)
            vm.selectProvider("openai")
            vm.generate()
            runCurrent()

            val genCall = caller.calls.last()
            assertEquals(WsMethods.PET_GENERATE, genCall.method)
            assertEquals(PetCreateViewModel.PET_CREATE_RPC_TIMEOUT_MS, genCall.timeoutMs)
            val params = genCall.params as PetGenerateParams
            assertEquals("Sleepy red panda", params.prompt)
            assertEquals("chibi", params.style)
            assertEquals(3, params.count)
            assertEquals("openai", params.provider)

            events.emit(WsEvent.PetGenerateProgress(token = "tok-A", count = 3))
            events.emit(
                WsEvent.PetGenerateProgress(
                    token = "tok-OTHER",
                    count = 3,
                    index = 0,
                    dataUri = "data:image/png;base64,WRONG",
                ),
            )
            events.emit(
                WsEvent.PetGenerateProgress(
                    token = "tok-A",
                    count = 3,
                    index = 0,
                    dataUri = "data:image/png;base64,DRAFT0",
                ),
            )
            runCurrent()

            val generating = vm.uiState.value.phase as PetCreatePhase.Generating
            assertEquals("tok-A", generating.token)
            assertEquals(1, generating.drafts.size)
            assertEquals("data:image/png;base64,DRAFT0", generating.drafts.first().dataUri)

            rpcDeferred.complete(
                PetGenerateResult(
                    ok = true,
                    token = "tok-A",
                    drafts =
                        listOf(
                            PetDraft(0, "data:image/png;base64,DRAFT0"),
                            PetDraft(1, "data:image/png;base64,DRAFT1"),
                            PetDraft(2, "data:image/png;base64,DRAFT2"),
                        ),
                ),
            )
            runCurrent()

            val ready = vm.uiState.value.phase as PetCreatePhase.DraftsReady
            assertEquals("tok-A", ready.token)
            assertEquals(3, ready.drafts.size)
            assertEquals(0, ready.selectedIndex)
        }

    @Test
    fun cancelUsesInitFrameTokenBeforeAnyDraftAndShowsCancelledNotFailed() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val rpcDeferred = CompletableDeferred<PetGenerateResult>()
            val caller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> rpcDeferred.await()
                        WsMethods.PET_CANCEL -> PetOkResult(ok = true)
                        else -> error("Unexpected RPC: $method")
                    }
                }
            val events = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val vm =
                PetCreateViewModel(
                    rpcCaller = caller,
                    events = events,
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = RecordingHatchLease(),
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                )
            runCurrent()

            vm.updatePrompt("Pixel dragon")
            vm.generate()
            runCurrent()

            events.emit(WsEvent.PetGenerateProgress(token = "tok-cancel-1", count = 4))
            runCurrent()

            vm.cancelGenerate()
            runCurrent()

            val cancelCall = caller.calls.first { it.method == WsMethods.PET_CANCEL }
            assertEquals(PetCancelParams(token = "tok-cancel-1"), cancelCall.params)

            rpcDeferred.completeExceptionally(HermesWsClient.HermesRpcException("cancelled by user", 4999))
            runCurrent()

            assertTrue(vm.uiState.value.phase is PetCreatePhase.Cancelled)
        }

    @Test
    fun referenceImageEncoderDownscalesAndCapsUnder4MiBAsDataUrl() {
        assertEquals(1024 to 768, ReferenceImageEncoder.computeScaledSize(4032, 3024))
        assertEquals(512 to 256, ReferenceImageEncoder.computeScaledSize(512, 256))

        val pngPayload = byteArrayOf(1, 2, 3, 4)
        val encodedPng =
            ReferenceImageEncoder.encodeWithSizeCap(
                width = 2048,
                height = 1024,
                hasAlpha = true,
                encodePng = { w, h ->
                    assertEquals(1024, w)
                    assertEquals(512, h)
                    pngPayload
                },
                encodeJpeg = { _, _, _ -> error("Should not fall back to JPEG when PNG fits") },
            )
        assertEquals("image/png", encodedPng.mimeType)
        assertEquals(
            "data:image/png;base64,${Base64.getEncoder().encodeToString(pngPayload)}",
            encodedPng.dataUri,
        )

        val triedQualities = mutableListOf<Int>()
        val encodedJpeg =
            ReferenceImageEncoder.encodeWithSizeCap(
                width = 3000,
                height = 2000,
                hasAlpha = false,
                maxBytes = 100,
                encodePng = { _, _ -> error("Opaque image should not encode PNG") },
                encodeJpeg = { _, _, quality ->
                    triedQualities += quality
                    if (quality > 74) ByteArray(200) else ByteArray(80)
                },
            )
        assertEquals("image/jpeg", encodedJpeg.mimeType)
        assertEquals(80, encodedJpeg.byteCount)
        assertEquals(listOf(90, 82, 74), triedQualities)
        assertTrue(encodedJpeg.dataUri.startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun hatchSendsFullParamsStreamsRowProgressSurfacesWarningsAndAdoptOrDiscard() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val hatchDeferred = CompletableDeferred<PetHatchResult>()
            val lease = RecordingHatchLease()
            val notifier = RecordingNotifier()
            val bitmap = mockk<ImageBitmap>(relaxed = true)
            val caller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> sampleGenerateResult("draft-tok-9")
                        WsMethods.PET_GALLERY -> PetGalleryResult(enabled = true, active = "", pets = emptyList())
                        WsMethods.PET_HATCH -> hatchDeferred.await()
                        WsMethods.PET_SELECT -> PetSlugResult(ok = true, slug = "mochi", displayName = "Mochi")
                        WsMethods.PET_REMOVE -> PetSlugResult(ok = true, slug = "mochi")
                        else -> error("Unexpected RPC: $method")
                    }
                }
            val events = MutableSharedFlow<WsEvent>(extraBufferCapacity = 16)
            val vm =
                PetCreateViewModel(
                    rpcCaller = caller,
                    events = events,
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = lease,
                    notifier = notifier,
                    decodeBitmap = { bitmap },
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                    cancelTokenFactory = { "cancel-fresh-1" },
                )
            runCurrent()

            vm.updatePrompt("A cozy fox")
            vm.selectStyle("cute")
            vm.selectProvider("gemini")
            vm.generate()
            runCurrent()

            vm.selectDraft(1)
            vm.updatePetName("Mochi")
            vm.hatch()
            runCurrent()

            assertTrue(lease.isHeld)
            val hatchCall = caller.calls.last { it.method == WsMethods.PET_HATCH }
            assertEquals(PetCreateViewModel.PET_CREATE_RPC_TIMEOUT_MS, hatchCall.timeoutMs)
            val params = hatchCall.params as PetHatchParams
            assertEquals("draft-tok-9", params.token)
            assertEquals(1, params.index)
            assertEquals("Mochi", params.name)
            assertEquals("A cozy fox", params.prompt)
            assertEquals("cute", params.style)
            assertEquals("gemini", params.provider)
            assertEquals("cancel-fresh-1", params.cancelToken)

            events.emit(WsEvent.PetHatchProgress(event = "row", state = "waving", done = 3, total = 9))
            runCurrent()

            val hatching = vm.uiState.value.phase as PetCreatePhase.Hatching
            assertEquals("Drawing waving (3/9)", hatching.progressLabel)

            hatchDeferred.complete(
                PetHatchResult(
                    ok = true,
                    slug = "mochi",
                    displayName = "Mochi",
                    warnings = listOf("Row 'waiting' reused idle frames"),
                    pet =
                        PetSpritePayload(
                            slug = "mochi",
                            displayName = "Mochi",
                            spritesheetBase64 = Base64.getEncoder().encodeToString("PNG".toByteArray()),
                        ),
                ),
            )
            runCurrent()

            assertFalse(lease.isHeld)
            assertEquals(1, lease.acquireCount)
            assertEquals(1, lease.releaseCount)
            assertEquals(listOf("Mochi"), notifier.completedNames)

            val hatched = vm.uiState.value.phase as PetCreatePhase.Hatched
            assertEquals("mochi", hatched.slug)
            assertEquals(listOf("Row 'waiting' reused idle frames"), hatched.warnings)
            assertNotNull(hatched.petInfo)

            vm.adoptHatchedPet()
            runCurrent()
            val selectCall = caller.calls.last { it.method == WsMethods.PET_SELECT }
            assertEquals(PetSlugParams("mochi"), selectCall.params)
            assertEquals(PetHatchAction.Adopt, (vm.uiState.value.phase as PetCreatePhase.Hatched).completedAction)

            vm.discardHatchedPet()
            runCurrent()
            val removeCall = caller.calls.last { it.method == WsMethods.PET_REMOVE }
            assertEquals(PetSlugParams("mochi"), removeCall.params)
            assertEquals(PetHatchAction.Discard, (vm.uiState.value.phase as PetCreatePhase.Hatched).completedAction)
        }

    @Test
    fun hatchRecoversViaLocalGalleryDiffAfterSocketDrop() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val hatchDeferred = CompletableDeferred<PetHatchResult>()
            val lease = RecordingHatchLease()
            val notifier = RecordingNotifier()
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            var galleryPollCount = 0
            val caller =
                RecordingRpcCaller { method, params, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> {
                            availableStatus()
                        }

                        WsMethods.PET_GENERATE -> {
                            sampleGenerateResult("draft-tok-2")
                        }

                        WsMethods.PET_HATCH -> {
                            hatchDeferred.await()
                        }

                        WsMethods.PET_GALLERY -> {
                            assertEquals(PetGalleryParams(localOnly = true), params)
                            galleryPollCount++
                            when (galleryPollCount) {
                                // Snapshot before hatch: already has an older generated pet.
                                1 -> {
                                    PetGalleryResult(
                                        enabled = true,
                                        pets =
                                            listOf(
                                                PetGalleryEntry(
                                                    slug = "old-pet",
                                                    displayName = "Old Pet",
                                                    installed = true,
                                                    generated = true,
                                                ),
                                            ),
                                    )
                                }

                                // First poll right after reconnect: not finished yet.
                                2 -> {
                                    PetGalleryResult(
                                        enabled = true,
                                        pets =
                                            listOf(
                                                PetGalleryEntry(
                                                    slug = "old-pet",
                                                    displayName = "Old Pet",
                                                    installed = true,
                                                    generated = true,
                                                ),
                                            ),
                                    )
                                }

                                // Second poll: newly hatched generated pet appears!
                                else -> {
                                    PetGalleryResult(
                                        enabled = true,
                                        pets =
                                            listOf(
                                                PetGalleryEntry(
                                                    slug = "old-pet",
                                                    displayName = "Old Pet",
                                                    installed = true,
                                                    generated = true,
                                                ),
                                                PetGalleryEntry(
                                                    slug = "pip",
                                                    displayName = "Pip",
                                                    installed = true,
                                                    generated = true,
                                                ),
                                            ),
                                    )
                                }
                            }
                        }

                        else -> {
                            error("Unexpected RPC: $method")
                        }
                    }
                }

            val vm =
                PetCreateViewModel(
                    rpcCaller = caller,
                    events = MutableSharedFlow(extraBufferCapacity = 8),
                    connectionStatus = connStatus,
                    hatchLease = lease,
                    notifier = notifier,
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                    nowMs = { testScheduler.currentTime },
                )
            runCurrent()

            vm.updatePrompt("Pip the sparrow")
            vm.generate()
            runCurrent()
            vm.updatePetName("Pip")
            vm.hatch()
            runCurrent()

            // Socket drops mid-hatch and the RPC fails with a disconnect error.
            connStatus.value = ConnectionStatus.RECONNECTING
            runCurrent()
            hatchDeferred.completeExceptionally(IOException("WebSocket disconnected"))
            runCurrent()

            val reconnecting = vm.uiState.value.phase as PetCreatePhase.Hatching
            assertTrue(reconnecting.reconnecting)
            assertTrue(lease.isHeld)

            // Socket reconnects -> first gallery diff has no new pet yet -> stays Hatching.
            connStatus.value = ConnectionStatus.CONNECTED
            runCurrent()
            assertTrue(vm.uiState.value.phase is PetCreatePhase.Hatching)

            // Next poll after interval finds the new generated pet "Pip" and resolves success.
            advanceTimeBy(PetCreateViewModel.HATCH_RECOVERY_POLL_INTERVAL_MS)
            runCurrent()

            val hatched = vm.uiState.value.phase as PetCreatePhase.Hatched
            assertEquals("pip", hatched.slug)
            assertEquals("Pip", hatched.displayName)
            assertFalse(lease.isHeld)
            assertEquals(listOf("Pip"), notifier.completedNames)
        }

    @Test
    fun hatchRecoveryTimesOutAfter15MinAndOffersRetry() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val hatchDeferred = CompletableDeferred<PetHatchResult>()
            val lease = RecordingHatchLease()
            val connStatus = MutableStateFlow(ConnectionStatus.CONNECTED)
            val caller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> sampleGenerateResult("draft-tok-3")
                        WsMethods.PET_HATCH -> hatchDeferred.await()
                        WsMethods.PET_GALLERY -> PetGalleryResult(enabled = true, pets = emptyList())
                        else -> error("Unexpected RPC: $method")
                    }
                }

            val vm =
                PetCreateViewModel(
                    rpcCaller = caller,
                    events = MutableSharedFlow(extraBufferCapacity = 8),
                    connectionStatus = connStatus,
                    hatchLease = lease,
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                    nowMs = { testScheduler.currentTime },
                )
            runCurrent()

            vm.updatePrompt("Ghost")
            vm.generate()
            runCurrent()
            vm.updatePetName("Ghost")
            vm.hatch()
            runCurrent()

            connStatus.value = ConnectionStatus.DISCONNECTED
            runCurrent()
            hatchDeferred.completeExceptionally(IOException("Socket closed"))
            runCurrent()

            connStatus.value = ConnectionStatus.CONNECTED
            advanceTimeBy(PetCreateViewModel.PET_CREATE_RPC_TIMEOUT_MS + 1_000L)
            runCurrent()

            assertTrue(vm.uiState.value.phase is PetCreatePhase.Failed)
            assertFalse(lease.isHeld)
        }

    @Test
    fun hatchLeaseReleasedOnFailureCancelAndClear() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)

            // 1. Failure releases lease.
            val failLease = RecordingHatchLease()
            val failCaller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> sampleGenerateResult("tok-f")
                        WsMethods.PET_GALLERY -> PetGalleryResult(enabled = true, pets = emptyList())
                        WsMethods.PET_HATCH -> throw HermesWsClient.HermesRpcException("provider error", 5000)
                        else -> error("Unexpected RPC: $method")
                    }
                }
            val failVm =
                PetCreateViewModel(
                    rpcCaller = failCaller,
                    events = MutableSharedFlow(extraBufferCapacity = 8),
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = failLease,
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                )
            runCurrent()
            failVm.updatePrompt("Fox")
            failVm.generate()
            runCurrent()
            failVm.hatch()
            runCurrent()
            assertTrue(failVm.uiState.value.phase is PetCreatePhase.Failed)
            assertFalse(failLease.isHeld)

            // 2. Cancel releases lease.
            val cancelLease = RecordingHatchLease()
            val cancelDeferred = CompletableDeferred<PetHatchResult>()
            val cancelCaller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> sampleGenerateResult("tok-c")
                        WsMethods.PET_GALLERY -> PetGalleryResult(enabled = true, pets = emptyList())
                        WsMethods.PET_HATCH -> cancelDeferred.await()
                        WsMethods.PET_CANCEL -> PetOkResult(ok = true)
                        else -> error("Unexpected RPC: $method")
                    }
                }
            val cancelVm =
                PetCreateViewModel(
                    rpcCaller = cancelCaller,
                    events = MutableSharedFlow(extraBufferCapacity = 8),
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = cancelLease,
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                    cancelTokenFactory = { "cancel-tok-2" },
                )
            runCurrent()
            cancelVm.updatePrompt("Fox")
            cancelVm.generate()
            runCurrent()
            cancelVm.hatch()
            runCurrent()
            assertTrue(cancelLease.isHeld)

            cancelVm.cancelHatch()
            runCurrent()
            assertEquals(
                PetCancelParams("cancel-tok-2"),
                cancelCaller.calls.last { it.method == WsMethods.PET_CANCEL }.params,
            )
            cancelDeferred.completeExceptionally(HermesWsClient.HermesRpcException("cancelled", 4999))
            runCurrent()
            assertTrue(cancelVm.uiState.value.phase is PetCreatePhase.Cancelled)
            assertFalse(cancelLease.isHeld)

            // 3. ViewModel clear releases lease.
            val clearLease = RecordingHatchLease()
            val clearDeferred = CompletableDeferred<PetHatchResult>()
            val clearCaller =
                RecordingRpcCaller { method, _, _ ->
                    when (method) {
                        WsMethods.PET_GENERATE_STATUS -> availableStatus()
                        WsMethods.PET_GENERATE -> sampleGenerateResult("tok-clr")
                        WsMethods.PET_GALLERY -> PetGalleryResult(enabled = true, pets = emptyList())
                        WsMethods.PET_HATCH -> clearDeferred.await()
                        else -> error("Unexpected RPC: $method")
                    }
                }
            val clearVm =
                PetCreateViewModel(
                    rpcCaller = clearCaller,
                    events = MutableSharedFlow(extraBufferCapacity = 8),
                    connectionStatus = MutableStateFlow(ConnectionStatus.CONNECTED),
                    hatchLease = clearLease,
                    dispatcher = dispatcher,
                    decodeDispatcher = dispatcher,
                )
            runCurrent()
            clearVm.updatePrompt("Fox")
            clearVm.generate()
            runCurrent()
            clearVm.hatch()
            runCurrent()
            assertTrue(clearLease.isHeld)

            val onClearedMethod = PetCreateViewModel::class.java.getDeclaredMethod("onCleared")
            onClearedMethod.isAccessible = true
            onClearedMethod.invoke(clearVm)
            assertFalse(clearLease.isHeld)
        }
}
