package com.m57.hermescontrol.ui.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.AnalyticsTotals
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsTotals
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
    private var usage: suspend (DataScope, String, Int) -> NetworkResult<AnalyticsResponse> =
        { _, _, days -> NetworkResult.Success(AnalyticsResponse(period_days = days)) }
    private var models: suspend (DataScope, String, Int) -> NetworkResult<ModelsAnalyticsResponse> =
        { _, _, days -> NetworkResult.Success(ModelsAnalyticsResponse(period_days = days)) }
    private var profiles: suspend (DataScope) -> NetworkResult<List<AnalyticsProfileOption>> =
        { NetworkResult.Success(listOf(AnalyticsProfileOption("default", "Default"))) }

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

            usage = { _, _, _ -> unavailable }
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
            models = { _, _, _ -> delayedModels.await() }
            val vm = viewModel()
            runCurrent()
            assertNotNull(vm.uiState.value.usage.data)
            assertTrue(vm.uiState.value.models.loading)
            delayedModels.complete(unavailable)
            runCurrent()
            assertFalse(vm.uiState.value.loading)
            assertNotNull(vm.uiState.value.models.error)

            usage = { _, _, _ -> unavailable }
            vm.refresh()
            runCurrent()
            assertNotNull(vm.uiState.value.usage.data)
            assertNotNull(vm.uiState.value.usage.error)
        }

    @Test
    fun scopeChangeDropsPreviousSuccessesAndPendingResults() =
        runTest(dispatcher) {
            val delayedModels = CompletableDeferred<NetworkResult<ModelsAnalyticsResponse>>()
            models =
                { owner, _, _ -> if (owner == scope) delayedModels.await() else unavailable }
            val vm = viewModel()
            runCurrent()
            assertNotNull(vm.uiState.value.usage.data)

            usage = { _, _, _ -> unavailable }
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

    // #2064
    @Test
    fun allProfilesFansOutMergesAndCachesIndependentlyFromActiveProfile() =
        runTest(dispatcher) {
            profiles =
                {
                    NetworkResult.Success(
                        listOf(
                            AnalyticsProfileOption("default", "Default"),
                            AnalyticsProfileOption("other", "Other"),
                            AnalyticsProfileOption("third", "Third"),
                        ),
                    )
                }
            val inputByProfile = mapOf("default" to 100L, "other" to 200L, "third" to 300L)
            usage =
                { _, profile, days ->
                    NetworkResult.Success(
                        AnalyticsResponse(
                            period_days = days,
                            totals = AnalyticsTotals(total_input = inputByProfile[profile], total_sessions = 1),
                        ),
                    )
                }
            models =
                { _, profile, days ->
                    NetworkResult.Success(
                        ModelsAnalyticsResponse(
                            period_days = days,
                            totals = ModelsAnalyticsTotals(total_input = inputByProfile[profile]),
                        ),
                    )
                }
            val vm = viewModel()
            runCurrent()
            assertTrue(vm.uiState.value.canShowAllProfiles)
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )

            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            runCurrent()
            assertEquals(AnalyticsScopeMode.AllProfiles, vm.uiState.value.scopeMode)
            assertEquals(
                600L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            assertEquals(
                3,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_sessions,
            )
            assertEquals(AnalyticsPartialStatus(3, 3), vm.uiState.value.usage.partial)
            assertEquals(
                600L,
                vm.uiState.value.models.data
                    ?.totals
                    ?.total_input,
            )

            // Cache is keyed by (mode, days): switching back synchronously restores
            // the active-profile entry for the same window, not the merged one.
            vm.setScopeMode(AnalyticsScopeMode.ActiveProfile)
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            runCurrent()
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )

            vm.setDays(7)
            runCurrent()
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            assertEquals(
                7,
                vm.uiState.value.usage.data
                    ?.period_days,
            )

            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            runCurrent()
            assertEquals(
                600L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            assertEquals(
                7,
                vm.uiState.value.usage.data
                    ?.period_days,
            )

            vm.setScopeMode(AnalyticsScopeMode.ActiveProfile)
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            runCurrent()
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )

            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            assertEquals(
                600L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            runCurrent()
            assertEquals(
                600L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
        }

    // #2064
    @Test
    fun allProfilesPartialFailureRendersSucceededProfilesAndCounts() =
        runTest(dispatcher) {
            profiles =
                {
                    NetworkResult.Success(
                        listOf(
                            AnalyticsProfileOption("default", "Default"),
                            AnalyticsProfileOption("other", "Other"),
                            AnalyticsProfileOption("third", "Third"),
                        ),
                    )
                }
            usage =
                { _, profile, days ->
                    if (profile == "third") {
                        unavailable
                    } else {
                        NetworkResult.Success(
                            AnalyticsResponse(
                                period_days = days,
                                totals = AnalyticsTotals(total_input = if (profile == "default") 100L else 200L),
                            ),
                        )
                    }
                }
            val vm = viewModel()
            runCurrent()
            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            runCurrent()

            assertNotNull(vm.uiState.value.usage.data)
            assertEquals(
                300L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            assertEquals(AnalyticsPartialStatus(2, 3), vm.uiState.value.usage.partial)
            assertNotNull(vm.uiState.value.usage.error)
            assertFalse(vm.uiState.value.usage.loading)
            assertEquals(AnalyticsPartialStatus(3, 3), vm.uiState.value.models.partial)
            assertNull(vm.uiState.value.models.error)
        }

    // #2064
    @Test
    fun allProfilesTotalFailureShowsErrorWithNoData() =
        runTest(dispatcher) {
            profiles =
                {
                    NetworkResult.Success(
                        listOf(
                            AnalyticsProfileOption("default", "Default"),
                            AnalyticsProfileOption("other", "Other"),
                        ),
                    )
                }
            usage = { _, _, _ -> unavailable }
            models = { _, _, _ -> unavailable }
            val vm = viewModel()
            runCurrent()
            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            runCurrent()

            assertNull(vm.uiState.value.usage.data)
            assertNotNull(vm.uiState.value.usage.error)
            assertEquals(AnalyticsPartialStatus(0, 2), vm.uiState.value.usage.partial)
            assertNull(vm.uiState.value.models.data)
            assertEquals(AnalyticsPartialStatus(0, 2), vm.uiState.value.models.partial)
        }

    // #2064
    @Test
    fun scopeChangeCancelsInFlightAllProfilesFanOutAndResetsToActiveProfile() =
        runTest(dispatcher) {
            profiles =
                {
                    NetworkResult.Success(
                        listOf(
                            AnalyticsProfileOption("default", "Default"),
                            AnalyticsProfileOption("other", "Other"),
                        ),
                    )
                }
            val delayedOther = CompletableDeferred<NetworkResult<AnalyticsResponse>>()
            usage =
                { _, profile, days ->
                    if (profile == "other") {
                        delayedOther.await()
                    } else {
                        NetworkResult.Success(
                            AnalyticsResponse(
                                period_days = days,
                                totals = AnalyticsTotals(total_input = 100L),
                            ),
                        )
                    }
                }
            val vm = viewModel()
            runCurrent()
            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            runCurrent()
            assertTrue(vm.uiState.value.usage.loading)
            assertEquals(AnalyticsPartialStatus(1, 2), vm.uiState.value.usage.partial)

            scopes.value = scope.copy(baseUrl = "https://other.test")
            runCurrent()
            assertEquals(AnalyticsScopeMode.ActiveProfile, vm.uiState.value.scopeMode)
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            assertNull(vm.uiState.value.usage.partial)

            delayedOther.complete(
                NetworkResult.Success(
                    AnalyticsResponse(period_days = 30, totals = AnalyticsTotals(total_input = 9999L)),
                ),
            )
            runCurrent()
            assertEquals(
                100L,
                vm.uiState.value.usage.data
                    ?.totals
                    ?.total_input,
            )
            assertEquals(AnalyticsScopeMode.ActiveProfile, vm.uiState.value.scopeMode)
        }

    // #2064
    @Test
    fun profileListFailureDoesNotBlockActiveProfileAnalytics() =
        runTest(dispatcher) {
            profiles = { unavailable }
            val vm = viewModel()
            runCurrent()

            assertNotNull(vm.uiState.value.usage.data)
            assertEquals(
                30,
                vm.uiState.value.usage.data
                    ?.period_days,
            )
            assertTrue(
                vm.uiState.value.availableProfiles
                    .isEmpty(),
            )
            assertFalse(vm.uiState.value.canShowAllProfiles)

            vm.setScopeMode(AnalyticsScopeMode.AllProfiles)
            assertEquals(AnalyticsScopeMode.ActiveProfile, vm.uiState.value.scopeMode)
        }

    private fun viewModel(): AnalyticsViewModel =
        ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    AnalyticsViewModel(
                        scopes,
                        { scopes.value },
                        { owner, profile, days -> usage(owner, profile, days) },
                        { owner, profile, days -> models(owner, profile, days) },
                        { owner -> profiles(owner) },
                    ) as T
            },
        )[AnalyticsViewModel::class.java]
}
