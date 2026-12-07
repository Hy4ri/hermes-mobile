package com.m57.hermescontrol.ui.settings

import android.app.Application
import android.content.pm.PackageManager
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.update.AppUpdateCache
import com.m57.hermescontrol.data.update.AppUpdateChecker
import com.m57.hermescontrol.data.update.AppUpdateState
import com.m57.hermescontrol.data.update.UpdateInfo
import com.m57.hermescontrol.data.update.UpdateNoticeManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

/**
 * AppUpdateViewModel state machine (issue #867): silent first-launch check,
 * check/update flows, the unknown-sources gate, and the installer launch.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: Application
    private lateinit var packageManager: PackageManager
    private lateinit var checker: AppUpdateChecker
    private var rcUpdatesEnabled = false

    private val currentVersion = "1.21.0"

    private fun updateInfo(
        tag: String = "v1.22.0",
        apkName: String = "hermes-mobile-v1.22.0.apk",
    ): UpdateInfo =
        UpdateInfo(
            tagName = tag,
            assets =
                listOf(
                    UpdateInfo.Asset(
                        name = apkName,
                        size = 12345678L,
                        browserDownloadUrl = "https://example.com/$apkName",
                    ),
                ),
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        UpdateNoticeManager.resetForTests()
        UpdateNoticeManager.enabled = true
        AppUpdateCache.reset()
        mockkObject(AuthManager)
        every { AuthManager.getUpdateCheckDoneForVersion() } returns null
        every { AuthManager.setUpdateCheckDoneForVersion(any()) } returns Unit
        every { AuthManager.setLastKnownLatestTag(any()) } returns Unit
        every { AuthManager.getLastUpdateCheckTimestamp() } returns 0L
        every { AuthManager.setLastUpdateCheckTimestamp(any()) } returns Unit
        every { AuthManager.getDismissedUpdateTag() } returns null
        every { AuthManager.setDismissedUpdateTag(any()) } returns Unit
        rcUpdatesEnabled = false
        every { AuthManager.isCheckingReleaseCandidateUpdates() } answers { rcUpdatesEnabled }
        every { AuthManager.setCheckReleaseCandidateUpdates(any()) } answers {
            rcUpdatesEnabled = firstArg()
        }

        app = mockk(relaxed = true)
        every { app.cacheDir } returns File(System.getProperty("java.io.tmpdir") ?: "/tmp")
        every { app.packageName } returns "com.m57.hermescontrol"
        packageManager = mockk(relaxed = true)
        every { app.packageManager } returns packageManager
        every { packageManager.canRequestPackageInstalls() } returns true

        checker = mockk()
        coEvery { checker.fetchLatestRelease() } returns updateInfo()
        val downloadDestination = slot<File>()
        coEvery { checker.downloadApk(any(), capture(downloadDestination), any()) } coAnswers {
            downloadDestination.captured.writeBytes(byteArrayOf(1))
            true
        }
    }

    @After
    fun tearDown() {
        UpdateNoticeManager.resetForTests()
        UpdateNoticeManager.enabled = false
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): AppUpdateViewModel = AppUpdateViewModel(app, checker, currentVersion, testDispatcher)

    // ── Silent first-launch check ───────────────────────────────────────

    // ── Manual check ────────────────────────────────────────────────────

    @Test
    fun checkForUpdate_stableReleasePromptsInstalledRc() =
        runTest {
            coEvery { checker.fetchLatestRelease() } returns updateInfo(tag = "v1.25")
            val vm = AppUpdateViewModel(app, checker, "1.25.rc.1", testDispatcher)
            advanceUntilIdle()

            vm.checkForUpdate()
            advanceUntilIdle()

            assertTrue(vm.state.value is AppUpdateState.UpdateAvailable)
            assertEquals("v1.25", (vm.state.value as AppUpdateState.UpdateAvailable).latestTag)
            assertEquals(vm.state.value, AppUpdateCache.state.value)
        }

    @Test
    fun checkForUpdate_marksDoneOnlyAfterSuccessfulDiscovery() =
        runTest {
            coEvery { checker.fetchLatestRelease() } throws IOException("boom")

            val vm = createViewModel()
            advanceUntilIdle()

            coVerify(exactly = 0) { AuthManager.setUpdateCheckDoneForVersion(currentVersion) }
        }

    // ── Update flow ─────────────────────────────────────────────────────

    @Test
    fun startUpdate_withoutUnknownSourcesPermission_opensGate() =
        runTest {
            every { packageManager.canRequestPackageInstalls() } returns false

            val vm = createViewModel()
            advanceUntilIdle()

            vm.startUpdate()
            advanceUntilIdle()

            assertEquals(AppUpdateState.NeedsUnknownSourcesPermission, vm.state.value)
            coVerify(exactly = 0) { checker.downloadApk(any(), any(), any()) }
        }

    @Test
    fun cancelDownload_cancelsJobAndRestoresAvailableState() =
        runTest {
            val vm = createViewModel()
            advanceUntilIdle()

            // In-flight download
            coEvery { checker.downloadApk(any(), any(), any()) } coAnswers {
                kotlinx.coroutines.delay(10000)
                true
            }

            vm.startUpdate()
            testDispatcher.scheduler.advanceTimeBy(100)

            assertTrue(vm.state.value is AppUpdateState.Downloading)

            vm.cancelDownload()
            advanceUntilIdle()

            assertTrue(vm.state.value is AppUpdateState.UpdateAvailable)
        }

    @Test
    fun dismissCurrentUpdate_persistsDismissedTagAndHidesDialog() =
        runTest {
            val vm = createViewModel()
            advanceUntilIdle()

            AppUpdateCache.showDialog()
            assertTrue(AppUpdateCache.isDialogVisible)

            vm.dismissCurrentUpdate()
            advanceUntilIdle()

            verify(exactly = 1) { AuthManager.setDismissedUpdateTag("v1.22.0") }
            assertFalse(AppUpdateCache.isDismissed("v1.22.0"))
            assertFalse(AppUpdateCache.isDialogVisible)
        }

    // ── Release candidate channel (opt-in) ──────────────────────────────

    @Test
    fun init_doesNotAdoptCachedRcOfferOnStableChannel() =
        runTest {
            AppUpdateCache.update(
                AppUpdateState.UpdateAvailable("v1.25.0-rc.3", "https://example.com/rc.apk", 1L),
            )

            val vm = createViewModel()
            advanceUntilIdle()

            coVerify(exactly = 1) { checker.fetchLatestRelease(false) }
            assertEquals(
                AppUpdateState.UpdateAvailable(
                    "v1.22.0",
                    "https://example.com/hermes-mobile-v1.22.0.apk",
                    12345678L,
                ),
                vm.state.value,
            )
        }

    @Test
    fun setCheckReleaseCandidateUpdates_persistsAndRechecksOnRcChannel() =
        runTest {
            val vm = createViewModel()
            advanceUntilIdle()
            coEvery { checker.fetchLatestRelease(true) } returns updateInfo(tag = "v1.25.0-rc.3")

            vm.setCheckReleaseCandidateUpdates(true)
            advanceUntilIdle()

            assertTrue(vm.checkReleaseCandidateUpdates.value)
            verify(exactly = 1) { UpdateNoticeManager.channelChanged(true) }
            verify(exactly = 1) { AuthManager.setCheckReleaseCandidateUpdates(true) }
            coVerify(exactly = 1) { checker.fetchLatestRelease(true) }
            assertEquals("v1.25.0-rc.3", (vm.state.value as AppUpdateState.UpdateAvailable).latestTag)
            assertEquals(vm.state.value, AppUpdateCache.state.value)
        }

    @Test
    fun setCheckReleaseCandidateUpdates_offDropsStaleRcBeforeCheckingStable() =
        runTest {
            rcUpdatesEnabled = true
            coEvery { checker.fetchLatestRelease(true) } returns updateInfo(tag = "v1.25.0-rc.3")

            val vm = createViewModel()
            advanceUntilIdle()
            assertEquals("v1.25.0-rc.3", (vm.state.value as AppUpdateState.UpdateAvailable).latestTag)

            // Back on the stable channel the installed version is current.
            coEvery { checker.fetchLatestRelease(false) } returns updateInfo(tag = "1.21.0")
            vm.setCheckReleaseCandidateUpdates(false)
            advanceUntilIdle()

            assertFalse(vm.checkReleaseCandidateUpdates.value)
            assertEquals(AppUpdateState.UpToDate("1.21.0"), vm.state.value)
            assertEquals(AppUpdateState.UpToDate("1.21.0"), AppUpdateCache.state.value)
            // The RC offer must be gone everywhere, so startUpdate() is a no-op.
            vm.startUpdate()
            advanceUntilIdle()
            coVerify(exactly = 0) { checker.downloadApk(any(), any(), any()) }
        }

    // ── Channel-switch races ────────────────────────────────────────────
    //
    // The real fetch bottoms out in a blocking OkHttp `execute()`, which cannot
    // be interrupted by coroutine cancellation. `withContext(NonCancellable)`
    // models that faithfully: the job is cancelled, the call still finishes, and
    // its result must not be published.

    @Test
    fun lateRcResultAfterOptOut_neverPublishesRcOrInstalls() =
        runTest {
            rcUpdatesEnabled = true
            val rcGate = CompletableDeferred<Unit>()
            coEvery { checker.fetchLatestRelease(true) } coAnswers {
                withContext(NonCancellable) { rcGate.await() }
                updateInfo(tag = "v1.25.0-rc.3")
            }
            coEvery { checker.fetchLatestRelease(false) } returns updateInfo(tag = "1.21.0")

            val vm = createViewModel()
            advanceUntilIdle()
            assertTrue("RC check must start in flight", vm.state.value is AppUpdateState.Checking)

            // User opts out while the RC check is still mid-request.
            vm.setCheckReleaseCandidateUpdates(false)
            // Let the un-interruptible RC request finish AFTER the channel switch.
            rcGate.complete(Unit)
            advanceUntilIdle()

            assertFalse(vm.checkReleaseCandidateUpdates.value)
            assertEquals(AppUpdateState.UpToDate("1.21.0"), vm.state.value)
            assertEquals(AppUpdateState.UpToDate("1.21.0"), AppUpdateCache.state.value)
            verify(exactly = 1) { AuthManager.setLastKnownLatestTag("1.21.0") }
            verify(exactly = 0) { AuthManager.setLastKnownLatestTag("v1.25.0-rc.3") }

            // And the stale RC offer must not be installable.
            vm.startUpdate()
            advanceUntilIdle()
            coVerify(exactly = 0) { checker.downloadApk(any(), any(), any()) }
        }

    @Test
    fun cancelledCheck_neverSurfacesAnErrorState() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            coEvery { checker.fetchLatestRelease(false) } coAnswers {
                gate.await()
                updateInfo()
            }
            coEvery { checker.fetchLatestRelease(true) } returns updateInfo()

            val vm = createViewModel()
            val seen = mutableListOf<AppUpdateState>()
            backgroundScope.launch { vm.state.collect { seen += it } }
            advanceUntilIdle()
            assertTrue(vm.state.value is AppUpdateState.Checking)

            // Switching channels cancels the in-flight stable check.
            vm.setCheckReleaseCandidateUpdates(true)
            advanceUntilIdle()

            // A cancelled check must never be reported as a failed one — not even
            // momentarily, because the next legitimate result would mask it.
            assertTrue(
                "cancellation must not emit an error state: $seen",
                seen.none { it is AppUpdateState.Error },
            )
            assertEquals(
                AppUpdateState.UpdateAvailable(
                    "v1.22.0",
                    "https://example.com/hermes-mobile-v1.22.0.apk",
                    12345678L,
                ),
                vm.state.value,
            )
            coVerify(exactly = 1) { checker.fetchLatestRelease(true) }
        }

    @Test
    fun startUpdate_refusesCachedRcOfferOnStableChannel() =
        runTest {
            coEvery { checker.fetchLatestRelease(false) } returns updateInfo(tag = "1.21.0")
            val vm = createViewModel()
            advanceUntilIdle()
            assertEquals(AppUpdateState.UpToDate("1.21.0"), vm.state.value)

            // A late RC result lands in the shared cache behind this ViewModel's
            // back while the user is on the stable channel.
            AppUpdateCache.update(
                AppUpdateState.UpdateAvailable("v1.25.0-rc.3", "https://example.com/rc.apk", 1L),
            )

            vm.startUpdate()
            advanceUntilIdle()

            coVerify(exactly = 0) { checker.downloadApk(any(), any(), any()) }
            // Refusal clears the stale offer and re-checks instead of dead-ending.
            assertEquals(AppUpdateState.UpToDate("1.21.0"), vm.state.value)
            assertEquals(AppUpdateState.UpToDate("1.21.0"), AppUpdateCache.state.value)
        }

    @Test
    fun resumeInstallAfterPermission_refusesStaleRcOffer() =
        runTest {
            coEvery { checker.fetchLatestRelease(false) } returns updateInfo(tag = "1.21.0")
            val vm = createViewModel()
            advanceUntilIdle()

            AppUpdateCache.update(
                AppUpdateState.UpdateAvailable("v1.25.0-rc.3", "https://example.com/rc.apk", 1L),
            )

            vm.resumeInstallAfterPermission()
            advanceUntilIdle()

            coVerify(exactly = 0) { checker.downloadApk(any(), any(), any()) }
            verify(exactly = 0) { app.startActivity(any()) }
        }
}
