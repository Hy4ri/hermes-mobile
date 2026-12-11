package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.McpServer
import com.m57.hermescontrol.data.model.McpServersResponse
import com.m57.hermescontrol.data.model.Toolset
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.HermesApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class ChatMcpDelegateTest {
    private val mockApi = mockk<HermesApiService>(relaxed = true)

    private val scopeA =
        DataScope(
            connectionProfileId = "conn-a",
            baseUrl = "http://10.0.0.1",
            activeProfileId = "default",
        )
    private val scopeB =
        DataScope(
            connectionProfileId = "conn-b",
            baseUrl = "http://10.0.0.2",
            activeProfileId = "default",
        )

    private val webToolset = Toolset(name = "web", label = "Web", enabled = false)
    private val pluginServer = McpServer(name = "github", enabled = false, source = "plugin")

    @Before
    fun setUp() {
        mockkObject(AuthManager)
        mockkObject(ApiClient)
        every { ApiClient.hermesApi } returns mockApi
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `toggleToolset failure reverts optimistic update and surfaces error`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            every { AuthManager.currentDataScope() } returns scopeA
            coEvery { mockApi.getToolsets() } returns Response.success(listOf(webToolset))
            coEvery { mockApi.getMcpServers() } returns Response.success(McpServersResponse(emptyList()))
            coEvery { mockApi.toggleToolset("web", any()) } returns
                Response.error<Unit>(500, "boom".toResponseBody(null))

            val delegate = ChatMcpDelegate(scope = this, ioDispatcher = dispatcher)
            delegate.open()
            advanceUntilIdle()

            assertFalse(
                delegate.state.value.toolsets
                    .first()
                    .enabled,
            )

            delegate.toggleToolset(
                delegate.state.value.toolsets
                    .first(),
            )
            assertTrue(
                delegate.state.value.toolsets
                    .first()
                    .enabled,
            ) // optimistic flip

            advanceUntilIdle()
            assertFalse(
                delegate.state.value.toolsets
                    .first()
                    .enabled,
            ) // rolled back
            assertNotNull(delegate.state.value.errorMessage)
        }

    @Test
    fun `toggleMcpServer ignores plugin-owned server`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            every { AuthManager.currentDataScope() } returns scopeA
            coEvery { mockApi.getToolsets() } returns Response.success(emptyList<Toolset>())
            coEvery { mockApi.getMcpServers() } returns Response.success(McpServersResponse(listOf(pluginServer)))

            val delegate = ChatMcpDelegate(scope = this, ioDispatcher = dispatcher)
            delegate.open()
            advanceUntilIdle()

            delegate.toggleMcpServer(
                delegate.state.value.mcpServers
                    .first(),
            )
            advanceUntilIdle()

            assertFalse(
                delegate.state.value.mcpServers
                    .first()
                    .enabled,
            ) // unchanged
            coVerify(exactly = 0) { mockApi.toggleMcpServer(any(), any()) }
        }

    @Test
    fun `load clears scope-owned state when scope changes mid-flight`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            every { AuthManager.currentDataScope() } returnsMany listOf(scopeA, scopeB)
            coEvery { mockApi.getToolsets() } returns Response.success(listOf(webToolset))
            coEvery { mockApi.getMcpServers() } returns Response.success(McpServersResponse(emptyList()))

            val delegate = ChatMcpDelegate(scope = this, ioDispatcher = dispatcher)
            delegate.open()
            advanceUntilIdle()

            assertTrue(
                delegate.state.value.toolsets
                    .isEmpty(),
            )
            assertFalse(delegate.state.value.isLoading)
            assertEquals(null, delegate.state.value.errorMessage)
        }

    @Test
    fun `toggleToolset clears scope-owned state when scope changes mid-flight`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            every { AuthManager.currentDataScope() } returns scopeA
            coEvery { mockApi.getToolsets() } returns Response.success(listOf(webToolset))
            coEvery { mockApi.getMcpServers() } returns Response.success(McpServersResponse(emptyList()))

            val delegate = ChatMcpDelegate(scope = this, ioDispatcher = dispatcher)
            delegate.open()
            advanceUntilIdle()
            assertTrue(
                delegate.state.value.toolsets
                    .isNotEmpty(),
            )

            // Scope flips after load: the toggle reads scopeA, the fence observes scopeB.
            every { AuthManager.currentDataScope() } returnsMany listOf(scopeA, scopeB)
            coEvery { mockApi.toggleToolset("web", any()) } returns Response.success(Unit)

            delegate.toggleToolset(
                delegate.state.value.toolsets
                    .first(),
            )
            advanceUntilIdle()

            assertTrue(
                delegate.state.value.toolsets
                    .isEmpty(),
            ) // cleared on scope fence
            assertFalse(delegate.state.value.isLoading)
        }
}
