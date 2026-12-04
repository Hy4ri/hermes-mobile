package com.m57.hermescontrol.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val scope = DataScope("connection", "https://example.test", "default")
    private val scopes = MutableStateFlow<DataScope?>(scope)
    private val store = ViewModelStore()
    private val unavailable = NetworkResult.Failure(NetworkError.Http(503, "Unavailable"))
    private var usage: suspend (DataScope, Int) -> NetworkResult<AnalyticsResponse> =
        { _, days -> NetworkResult.Success(AnalyticsResponse(period_days = days)) }
    private var models: suspend (DataScope, Int) -> NetworkResult<ModelsAnalyticsResponse> =
        { _, days -> NetworkResult.Success(ModelsAnalyticsResponse(period_days = days)) }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun failedWindowNeverUsesPreviousWindowData() =
        runTest(dispatcher) {
            val vm = viewModel()
            runCurrent()
            assertEquals(
                30,
                vm.uiState.value.usage.data
                    ?.period_days,
            )

            usage = { _, _ -> unavailable }
            vm.setDays(7)
            assertNull(vm.uiState.value.usage.data)
            runCurrent()
            assertNull(vm.uiState.value.usage.data)
            assertNotNull(vm.uiState.value.usage.error)
            assertEquals(
                7,
                vm.uiState.value.models.data
                    ?.period_days,
            )

            vm.setDays(30)
            assertEquals(
                30,
                vm.uiState.value.usage.data
                    ?.period_days,
            )
            runCurrent()
            assertNotNull(vm.uiState.value.usage.error)
            vm.setDays(7)
            assertNull(vm.uiState.value.usage.data)
        }

    @Test
    fun usageCanRenderBeforeSlowModelsAndKeepSameWindowOnFailure() =
        runTest(dispatcher) {
            val delayedModels = CompletableDeferred<NetworkResult<ModelsAnalyticsResponse>>()
            models = { _, _ -> delayedModels.await() }
            val vm = viewModel()
            runCurrent()
            assertNotNull(vm.uiState.value.usage.data)
            assertTrue(vm.uiState.value.models.loading)
            delayedModels.complete(unavailable)
            runCurrent()
            assertFalse(vm.uiState.value.loading)
            assertNotNull(vm.uiState.value.models.error)

            usage = { _, _ -> unavailable }
            vm.refresh()
            runCurrent()
            assertNotNull(vm.uiState.value.usage.data)
            assertNotNull(vm.uiState.value.usage.error)
        }

    @Test
    fun scopeChangeDropsPreviousSuccessesAndPendingResults() =
        runTest(dispatcher) {
            val delayedModels = CompletableDeferred<NetworkResult<ModelsAnalyticsResponse>>()
            models = { owner, _ -> if (owner == scope) delayedModels.await() else unavailable }
            val vm = viewModel()
            runCurrent()
            assertNotNull(vm.uiState.value.usage.data)

            usage = { _, _ -> unavailable }
            for (owner in listOf(
                scope.copy(activeProfileId = "other"),
                scope.copy(baseUrl = "https://other.test"),
                scope.copy(inMemoryAuthGeneration = 1),
            )) {
                scopes.value = owner
                runCurrent()
                assertNull(vm.uiState.value.usage.data)
                assertNotNull(vm.uiState.value.usage.error)
            }
            delayedModels.complete(NetworkResult.Success(ModelsAnalyticsResponse(period_days = 30)))
            runCurrent()
            assertNull(vm.uiState.value.models.data)

            scopes.value = scope
            runCurrent()
            assertNull(vm.uiState.value.usage.data)
            assertNotNull(vm.uiState.value.models.data)
        }

    private fun viewModel(): AnalyticsViewModel =
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AnalyticsViewModel(scopes, {
                        scopes.value
                    }, { owner, days -> usage(owner, days) }, { owner, days -> models(owner, days) }) as T
            },
        )[AnalyticsViewModel::class.java]
}
