package com.m57.hermescontrol.ui.plugins

import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AgentPluginInstallBody
import com.m57.hermescontrol.data.model.PluginCapabilityDisclosure
import com.m57.hermescontrol.data.model.PluginCatalogCapabilities
import com.m57.hermescontrol.data.model.PluginCatalogEntry
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.PluginUpdateRequest
import com.m57.hermescontrol.data.model.PluginUpdateResult
import com.m57.hermescontrol.data.model.PluginsHubResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import com.m57.hermescontrol.data.ws.PluginAutoUpdateState
import com.m57.hermescontrol.data.ws.PluginInspectResult
import com.m57.hermescontrol.data.ws.PluginManageRepository
import com.m57.hermescontrol.data.ws.PluginRemovalRepository
import com.m57.hermescontrol.data.ws.PluginRemovalResult
import com.m57.hermescontrol.data.ws.PluginUpdateAllResult
import com.m57.hermescontrol.data.ws.PluginUpdateAllRow
import com.m57.hermescontrol.data.ws.contract.PluginCapabilityConsent
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class PluginsViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockApi: HermesApiService
    private val removablePlugin =
        PluginInfo(name = "snyk", runtimeStatus = "inactive", canRemove = true, source = "user")

    private val sampleCatalogEntry =
        PluginCatalogEntry(
            name = "snyk",
            catalogName = "snyk",
            repo = "https://github.com/NousResearch/hermes-plugin-snyk",
            sha = "30e0adfeaa181190bc1f81cf434a94aa6a56015f",
            shaShort = "30e0adf",
            description = "Security scanning for dependencies and code.",
            maintainer = "NousResearch",
            tier = "official",
            capabilities =
                PluginCatalogCapabilities(
                    providesTools = listOf("snyk_test"),
                ),
            installed = false,
            updateAvailable = false,
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockApi = mockk()
        mockkObject(ApiClient)
        every { ApiClient.hermesApi } returns mockApi
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun `update waits for consent and only accepts on explicit confirmation`() {
        coEvery { mockApi.updatePlugin("snyk", PluginUpdateRequest(false)) } returns
            Response.success(PluginUpdateResult(consentRequired = true, deltaLines = listOf("tools: scan")))
        coEvery { mockApi.updatePlugin("snyk", PluginUpdateRequest(true)) } returns
            Response.success(PluginUpdateResult(ok = true))
        coEvery { mockApi.getPlugins() } returns Response.success(PluginsHubResponse(emptyList()))
        val viewModel = PluginsViewModel()
        viewModel.updatePlugin("snyk")
        viewModel.updatePlugin("snyk")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(
            listOf("tools: scan"),
            viewModel.uiState.value.updateConsent
                ?.result
                ?.capabilityDelta,
        )
        assertNull(viewModel.uiState.value.toastMessage)
        assertNull(viewModel.uiState.value.rowBusy)
        coVerify(exactly = 0) { mockApi.updatePlugin(any(), PluginUpdateRequest(true)) }
        coVerify(exactly = 0) { mockApi.getPlugins() }
        viewModel.confirmPluginUpdate()
        viewModel.confirmPluginUpdate()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(viewModel.uiState.value.updateConsent)
        assertEquals(R.string.plugins_update_success, viewModel.uiState.value.toastRes)
        coVerify(exactly = 1) { mockApi.updatePlugin("snyk", PluginUpdateRequest(false)) }
        coVerify(exactly = 1) { mockApi.updatePlugin("snyk", PluginUpdateRequest(true)) }
        coVerify(exactly = 1) { mockApi.getPlugins() }
    }

    @Test
    fun `cancel consent never retries the update`() {
        coEvery { mockApi.updatePlugin(any(), any()) } returns
            Response.success(PluginUpdateResult(consentRequired = true))
        val viewModel = PluginsViewModel()
        viewModel.updatePlugin("snyk")
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.cancelPluginUpdate()
        viewModel.confirmPluginUpdate()
        testDispatcher.scheduler.advanceUntilIdle()
        assertNull(viewModel.uiState.value.updateConsent)
        assertNull(viewModel.uiState.value.toastMessage)
        coVerify(exactly = 1) { mockApi.updatePlugin(any(), any()) }
    }

    @Test
    fun `ok false is a failure even with HTTP 200 and unchanged true`() {
        coEvery { mockApi.updatePlugin(any(), any()) } returns
            Response.success(PluginUpdateResult(unchanged = true, error = "Update refused"))
        val viewModel = PluginsViewModel()
        viewModel.updatePlugin("snyk")
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(R.string.plugins_update_failed, viewModel.uiState.value.toastRes)
        assertTrue(
            viewModel.uiState.value.toastArgs
                .contains("Update refused"),
        )
        assertNull(viewModel.uiState.value.rowBusy)
        coVerify(exactly = 0) { mockApi.getPlugins() }
    }

    @Test
    fun `scope switch discards late update consent`() {
        val reply = CompletableDeferred<Response<PluginUpdateResult>>()
        coEvery { mockApi.updatePlugin(any(), any()) } coAnswers { reply.await() }
        val viewModel = PluginsViewModel()
        viewModel.updatePlugin("snyk")
        testDispatcher.scheduler.runCurrent()
        viewModel.clearScopeOwnedState()
        reply.complete(Response.success(PluginUpdateResult(consentRequired = true)))
        testDispatcher.scheduler.advanceUntilIdle()
        viewModel.confirmPluginUpdate()
        assertNull(viewModel.uiState.value.updateConsent)
        assertNull(viewModel.uiState.value.rowBusy)
        assertNull(viewModel.uiState.value.toastMessage)
        coVerify(exactly = 1) { mockApi.updatePlugin(any(), any()) }
    }

    @Test
    fun `inactive plugin can be removed after confirmation and verified refresh`() {
        coEvery { mockApi.getPlugins() } returnsMany
            listOf(
                Response.success(PluginsHubResponse(plugins = listOf(removablePlugin))),
                Response.success(PluginsHubResponse(plugins = emptyList())),
            )
        val removal = mockk<PluginRemovalRepository>()
        coEvery { removal.remove("snyk") } returns PluginRemovalResult(ok = true, name = "snyk")
        val viewModel = PluginsViewModel(removal)
        viewModel.loadPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.requestRemovePlugin("snyk")
        assertEquals("snyk", viewModel.uiState.value.removeConfirmPlugin)
        viewModel.confirmRemovePlugin()
        assertEquals("snyk", viewModel.uiState.value.rowBusy)
        assertEquals(1, viewModel.uiState.value.plugins.size)
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(
            viewModel.uiState.value.plugins
                .isEmpty(),
        )
        assertEquals(R.string.plugins_uninstalled, viewModel.uiState.value.toastRes)
        assertNull(viewModel.uiState.value.rowBusy)
        coVerify(exactly = 1) { removal.remove("snyk") }
        coVerify(exactly = 2) { mockApi.getPlugins() }
    }

    @Test
    fun `built in plugin cannot enter removal flow even if asked directly`() {
        coEvery { mockApi.getPlugins() } returns
            Response.success(
                PluginsHubResponse(
                    plugins = listOf(PluginInfo(name = "builtin", source = "bundled", canRemove = true)),
                ),
            )
        val removal = mockk<PluginRemovalRepository>()
        val viewModel = PluginsViewModel(removal)
        viewModel.loadPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.requestRemovePlugin("builtin")
        viewModel.confirmRemovePlugin()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.removeConfirmPlugin)
        coVerify(exactly = 0) { removal.remove(any()) }
    }

    @Test
    fun `gateway refusal and disconnection leave plugin in list with reason`() {
        coEvery { mockApi.getPlugins() } returns
            Response.success(PluginsHubResponse(plugins = listOf(removablePlugin)))
        val removal = mockk<PluginRemovalRepository>()
        coEvery { removal.remove("snyk") } returns PluginRemovalResult(ok = false, error = "not a user install")
        val viewModel = PluginsViewModel(removal)
        viewModel.loadPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.requestRemovePlugin("snyk")
        viewModel.confirmRemovePlugin()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.plugins.size)
        assertEquals(R.string.plugins_uninstall_failed, viewModel.uiState.value.toastRes)
        assertTrue(
            viewModel.uiState.value.toastArgs
                .contains("not a user install"),
        )

        coEvery { removal.remove("snyk") } throws IllegalStateException("socket disconnected")
        viewModel.requestRemovePlugin("snyk")
        viewModel.confirmRemovePlugin()
        testDispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.plugins.size)
        assertEquals(R.string.plugins_uninstall_failed, viewModel.uiState.value.toastRes)
        assertTrue(
            viewModel.uiState.value.toastArgs
                .contains("socket disconnected"),
        )
        coVerify(exactly = 1) { mockApi.getPlugins() }
    }

    @Test
    fun `success reply without verified removal retains row and reports mismatch`() {
        coEvery { mockApi.getPlugins() } returns
            Response.success(PluginsHubResponse(plugins = listOf(removablePlugin)))
        val removal = mockk<PluginRemovalRepository>()
        coEvery { removal.remove("snyk") } returns PluginRemovalResult(ok = true, name = "snyk")
        val viewModel = PluginsViewModel(removal)
        viewModel.loadPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.requestRemovePlugin("snyk")
        viewModel.confirmRemovePlugin()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.plugins.size)
        assertEquals(R.string.plugins_uninstall_still_listed, viewModel.uiState.value.toastRes)
    }

    @Test
    fun `failed verification preserves row without success toast`() {
        coEvery { mockApi.getPlugins() } returnsMany
            listOf(
                Response.success(PluginsHubResponse(plugins = listOf(removablePlugin))),
                Response.error(503, "offline".toResponseBody()),
            )
        val removal = mockk<PluginRemovalRepository>()
        coEvery { removal.remove("snyk") } returns PluginRemovalResult(ok = true, name = "snyk")
        val viewModel = PluginsViewModel(removal)
        viewModel.loadPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.requestRemovePlugin("snyk")
        viewModel.confirmRemovePlugin()
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.plugins.size)
        assertEquals(R.string.plugins_removal_unverified, viewModel.uiState.value.toastRes)
    }

    @Test
    fun `scope switch discards late remove reply`() {
        coEvery { mockApi.getPlugins() } returns
            Response.success(PluginsHubResponse(plugins = listOf(removablePlugin)))
        val reply = CompletableDeferred<PluginRemovalResult>()
        val removal = mockk<PluginRemovalRepository>()
        coEvery { removal.remove("snyk") } coAnswers { reply.await() }
        val viewModel = PluginsViewModel(removal)
        viewModel.loadPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.requestRemovePlugin("snyk")
        viewModel.confirmRemovePlugin()
        testDispatcher.scheduler.runCurrent()
        viewModel.clearScopeOwnedState()
        reply.complete(PluginRemovalResult(ok = true, name = "snyk"))
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue(
            viewModel.uiState.value.plugins
                .isEmpty(),
        )
        assertNull(viewModel.uiState.value.toastMessage)
        coVerify(exactly = 1) { mockApi.getPlugins() }
    }

    @Test
    fun `update all with only review rows does not refresh the plugin list`() {
        val manage = mockk<PluginManageRepository>()
        coEvery { manage.updateAll(any()) } returns
            PluginUpdateAllResult(
                results = listOf(PluginUpdateAllRow(name = "camofox", status = "needs_review", detail = "adds a tool")),
            )
        val viewModel = PluginsViewModel(pluginManage = manage)

        viewModel.updateAllPlugins()
        testDispatcher.scheduler.advanceUntilIdle()

        val summary = viewModel.uiState.value.updateAllSummary!!
        assertEquals(0, summary.updated)
        assertEquals(1, summary.needsReview)
        coVerify(exactly = 0) { mockApi.getPlugins() }
    }

    @Test
    fun `update all ignores a second request while the sweep is running`() {
        val manage = mockk<PluginManageRepository>()
        val reply = CompletableDeferred<PluginUpdateAllResult>()
        coEvery { manage.updateAll(any()) } coAnswers { reply.await() }
        val viewModel = PluginsViewModel(pluginManage = manage)

        viewModel.updateAllPlugins()
        viewModel.updateAllPlugins()
        testDispatcher.scheduler.runCurrent()
        reply.complete(PluginUpdateAllResult(results = listOf(PluginUpdateAllRow(name = "snyk", status = "current"))))
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { manage.updateAll(any()) }
        assertFalse(viewModel.uiState.value.updateAllBusy)
    }

    @Test
    fun `scope switch discards a late update all result`() {
        val manage = mockk<PluginManageRepository>()
        val reply = CompletableDeferred<PluginUpdateAllResult>()
        coEvery { manage.updateAll(any()) } coAnswers { reply.await() }
        val viewModel = PluginsViewModel(pluginManage = manage)

        viewModel.updateAllPlugins()
        testDispatcher.scheduler.runCurrent()
        viewModel.clearScopeOwnedState()
        reply.complete(PluginUpdateAllResult(results = listOf(PluginUpdateAllRow(name = "snyk", status = "updated"))))
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.updateAllSummary)
        assertFalse(viewModel.uiState.value.updateAllBusy)
        assertNull(viewModel.uiState.value.toastMessage)
        coVerify(exactly = 0) { mockApi.getPlugins() }
    }

    @Test
    fun `auto update read failure hides the switch instead of inventing a state`() {
        val manage = mockk<PluginManageRepository>()
        coEvery { manage.autoUpdateState(any()) } throws IllegalStateException("unknown method")
        val viewModel = PluginsViewModel(pluginManage = manage)

        viewModel.loadAutoUpdate()
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.autoUpdate)
        assertNull(viewModel.uiState.value.toastMessage)
    }

    @Test
    fun `auto update write failure keeps the previous real state`() {
        val manage = mockk<PluginManageRepository>()
        coEvery { manage.autoUpdateState(any()) } returns PluginAutoUpdateState(autoApply = false, checkHours = 24.0)
        coEvery { manage.setAutoUpdate(any(), any()) } throws IllegalStateException("managed by a package manager")
        val viewModel = PluginsViewModel(pluginManage = manage)
        viewModel.loadAutoUpdate()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.setAutoUpdate(true)
        testDispatcher.scheduler.advanceUntilIdle()

        assertFalse(
            viewModel.uiState.value.autoUpdate!!
                .autoApply,
        )
        assertFalse(viewModel.uiState.value.autoUpdateBusy)
        assertEquals(R.string.plugins_auto_update_save_failed, viewModel.uiState.value.toastRes)
        assertTrue(
            viewModel.uiState.value.toastArgs
                .contains("managed by a package manager"),
        )
    }

    @Test
    fun `scope switch discards a late auto update write`() {
        val manage = mockk<PluginManageRepository>()
        coEvery { manage.autoUpdateState(any()) } returns PluginAutoUpdateState(autoApply = false, checkHours = 24.0)
        val reply = CompletableDeferred<PluginAutoUpdateState>()
        coEvery { manage.setAutoUpdate(any(), any()) } coAnswers { reply.await() }
        val viewModel = PluginsViewModel(pluginManage = manage)
        viewModel.loadAutoUpdate()
        testDispatcher.scheduler.advanceUntilIdle()

        viewModel.setAutoUpdate(true)
        testDispatcher.scheduler.runCurrent()
        viewModel.clearScopeOwnedState()
        reply.complete(PluginAutoUpdateState(autoApply = true, checkHours = 24.0))
        testDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.autoUpdate)
        assertFalse(viewModel.uiState.value.autoUpdateBusy)
        assertNull(viewModel.uiState.value.toastMessage)
    }

    @Test
    fun `install pauses for capability consent and submits sha and hash on confirm`() {
        val manage = mockk<PluginManageRepository>()
        val disclosure =
            PluginCapabilityDisclosure(
                declared = listOf("network"),
                hash = "hash-abc",
                descriptions = mapOf("network" to "Make outbound HTTP requests"),
            )
        coEvery { manage.inspectPlugin(any(), any(), any(), any()) } returns
            PluginInspectResult(
                ok = true,
                sha = "deadbeef",
                agentName = "weather-plugin",
                capabilities = disclosure,
            )
        val installedBodies = mutableListOf<AgentPluginInstallBody>()
        coEvery { mockApi.installPlugin(capture(installedBodies)) } returns Response.success(Unit)
        coEvery { mockApi.getPlugins() } returns Response.success(PluginsHubResponse(plugins = emptyList()))

        val viewModel = PluginsViewModel(pluginManage = manage)
        viewModel.updateInstallUrl("owner/weather-plugin")
        viewModel.installPluginFromUrl()
        settleRealIo { viewModel.uiState.value.installConsent != null }

        assertEquals(0, installedBodies.size)
        val consent = viewModel.uiState.value.installConsent!!
        assertEquals("weather-plugin", consent.displayName)
        assertEquals("deadbeef", consent.sha)

        viewModel.confirmPluginInstall()
        settleRealIo { installedBodies.isNotEmpty() && !viewModel.uiState.value.installBusy }

        assertEquals("deadbeef", installedBodies.single().inspectedSha)
        assertEquals(
            PluginCapabilityConsent(sha = "deadbeef", hash = "hash-abc"),
            installedBodies.single().capabilityConsent,
        )
    }

    @Test
    fun `install falls back directly when inspect fails on older gateway`() {
        val manage = mockk<PluginManageRepository>()
        coEvery { manage.inspectPlugin(any(), any(), any(), any()) } throws RuntimeException("unsupported")
        val installedBodies = mutableListOf<AgentPluginInstallBody>()
        coEvery { mockApi.installPlugin(capture(installedBodies)) } returns Response.success(Unit)
        coEvery { mockApi.getPlugins() } returns Response.success(PluginsHubResponse(plugins = emptyList()))

        val viewModel = PluginsViewModel(pluginManage = manage)
        viewModel.updateInstallUrl("owner/legacy-plugin")
        viewModel.installPluginFromUrl()
        settleRealIo { installedBodies.isNotEmpty() && !viewModel.uiState.value.installBusy }

        assertNull(viewModel.uiState.value.installConsent)
        assertNull(installedBodies.single().capabilityConsent)
    }

    @Test
    fun `checkUpdates clears stale resource toast before starting`() {
        val manage = mockk<PluginManageRepository>()
        coEvery { manage.checkUpdates(any()) } returns emptyList()

        val viewModel = PluginsViewModel(pluginManage = manage)
        viewModel.installPluginFromUrl()
        assertEquals(R.string.plugins_identifier_required, viewModel.uiState.value.toastRes)

        viewModel.checkUpdates()
        assertEquals(0, viewModel.uiState.value.toastRes)
        assertEquals(emptyList<Any>(), viewModel.uiState.value.toastArgs)
        assertNull(viewModel.uiState.value.toastMessage)

        settleRealIo { !viewModel.uiState.value.checkUpdatesBusy }
        assertEquals(R.string.plugins_all_installed_up_to_date, viewModel.uiState.value.toastRes)
    }

    private fun settleRealIo(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (condition()) return
            Thread.sleep(10)
        }
        testDispatcher.scheduler.advanceUntilIdle()
        assertTrue("Timed out waiting for real IO work", condition())
    }
}
