package com.m57.hermescontrol.data.wrapped

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.AnalyticsResponse
import com.m57.hermescontrol.data.model.ModelsAnalyticsResponse
import com.m57.hermescontrol.data.model.SessionInfo
import com.m57.hermescontrol.data.model.SessionStatsResponse
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.update.WhatsNewNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * State holder for the 2026 Wrapped year-end recap sheet.
 * Auto-shows once to existing users (both Play and non-Play builds) between Dec 20, 2026
 * and Jan 3, 2027 after silently prefetching 365-day usage analytics.
 * Always reopenable manually from Settings or the seasonal Analytics banner.
 */
object Wrapped2026Notice {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var isOpen by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    internal var summary by mutableStateOf<Wrapped2026Summary?>(null)
        private set

    var isOfflineFallback by mutableStateOf(false)
        private set

    var chatBannerDismissed by mutableStateOf(false)
        private set

    private var cachedOwner: DataScope? = null
    private var fetchJob: Job? = null
    private var autoCheckedThisProcess = false

    fun isInWindow(date: LocalDate = LocalDate.now()): Boolean = isWrapped2026Window(date)

    fun syncChatBannerState() {
        chatBannerDismissed = AuthManager.getYearEnd2026BannerDismissed()
    }

    fun dismissChatBanner() {
        chatBannerDismissed = true
        AuthManager.setYearEnd2026BannerDismissed(true)
    }

    fun shouldShowChatBanner(date: LocalDate = LocalDate.now()): Boolean = isInWindow(date) && !chatBannerDismissed

    suspend fun checkOnLaunch(
        context: Context,
        launchWasDirectIntent: Boolean,
        isAppLocked: () -> Boolean,
        currentDate: LocalDate = LocalDate.now(),
        fetchUsage: suspend (DataScope) -> NetworkResult<AnalyticsResponse> = ::defaultFetchUsage,
    ) {
        if (autoCheckedThisProcess || isOpen) return
        if (!isWrapped2026Window(currentDate)) return
        if (AuthManager.getYearEnd2026Seen()) return
        if (isFreshInstall(context)) return
        if (launchWasDirectIntent || WhatsNewNotice.release != null) return
        val dataScope = AuthManager.currentDataScope() ?: return
        if (!AuthManager.isGatedMode() && AuthManager.getToken().isNullOrBlank()) return

        autoCheckedThisProcess = true
        val result =
            try {
                fetchUsage(dataScope)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                autoCheckedThisProcess = false
                return
            }

        val response =
            (result as? NetworkResult.Success)?.data ?: run {
                autoCheckedThisProcess = false
                return
            }

        val extras = fetchExtras(dataScope)
        val built =
            buildWrapped2026Summary(
                usage = response,
                today = currentDate,
                sessionStats = extras.sessionStats,
                modelsAnalytics = extras.modelsAnalytics,
                recentSessions = extras.recentSessions,
            )
        val shouldShow =
            shouldAutoShowWrapped2026(
                date = currentDate,
                seen = AuthManager.getYearEnd2026Seen(),
                isFreshInstall = false,
                launchWasDirectIntent = launchWasDirectIntent,
                whatsNewShowing = WhatsNewNotice.release != null,
                appLockBlocked = isAppLocked(),
                hasEnoughHistory = built.hasEnoughHistory,
            )
        if (!shouldShow) return

        // Confirm the user did not switch servers or profiles while prefetching.
        if (AuthManager.currentDataScope() != dataScope) return

        cachedOwner = dataScope
        summary = built
        isOfflineFallback = false
        loading = false
        isOpen = true
    }

    fun openManually(
        currentDate: LocalDate = LocalDate.now(),
        fetchUsage: suspend (DataScope) -> NetworkResult<AnalyticsResponse> = ::defaultFetchUsage,
    ) {
        val dataScope = AuthManager.currentDataScope()
        if (dataScope != cachedOwner) {
            summary = null
            cachedOwner = dataScope
        }
        isOfflineFallback = false
        isOpen = true

        if (dataScope == null || (!AuthManager.isGatedMode() && AuthManager.getToken().isNullOrBlank())) {
            loading = false
            summary = null
            isOfflineFallback = true
            return
        }

        fetchJob?.cancel()
        loading = summary == null
        fetchJob =
            scope.launch {
                val result =
                    try {
                        fetchUsage(dataScope)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                if (!isOpen || AuthManager.currentDataScope() != dataScope) return@launch
                val response = (result as? NetworkResult.Success)?.data
                if (response == null) {
                    loading = false
                    if (summary == null) isOfflineFallback = true
                    return@launch
                }
                val extras = fetchExtras(dataScope)
                if (!isOpen || AuthManager.currentDataScope() != dataScope) return@launch
                loading = false
                val built =
                    buildWrapped2026Summary(
                        usage = response,
                        today = currentDate,
                        sessionStats = extras.sessionStats,
                        modelsAnalytics = extras.modelsAnalytics,
                        recentSessions = extras.recentSessions,
                    )
                cachedOwner = dataScope
                summary = built
                isOfflineFallback = !built.hasEnoughHistory
            }
    }

    fun dismiss(markSeen: Boolean = true) {
        fetchJob?.cancel()
        fetchJob = null
        loading = false
        isOpen = false
        if (markSeen) {
            AuthManager.setYearEnd2026Seen(true)
        }
    }

    private data class WrappedExtras(
        val sessionStats: SessionStatsResponse? = null,
        val modelsAnalytics: ModelsAnalyticsResponse? = null,
        val recentSessions: List<SessionInfo> = emptyList(),
    )

    private suspend fun fetchExtras(scope: DataScope): WrappedExtras =
        coroutineScope {
            val statsDeferred =
                async {
                    try {
                        (safeApiRead { ApiClient.hermesApi.getSessionStats() } as? NetworkResult.Success)?.data
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            val modelsDeferred =
                async {
                    try {
                        (
                            safeApiRead {
                                ApiClient.hermesApi.getModelsAnalytics(
                                    days = WRAPPED_WINDOW_DAYS,
                                    profile = scope.activeProfileId,
                                    scope = scope,
                                )
                            } as? NetworkResult.Success
                        )?.data
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                }
            val sessionsDeferred =
                async {
                    try {
                        val res =
                            safeApiRead {
                                ApiClient.hermesApi.getSessions(
                                    limit = 100,
                                    offset = 0,
                                    order = "recent",
                                    archived = "include",
                                )
                            }
                        (res as? NetworkResult.Success)?.data?.sessions.orEmpty()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            WrappedExtras(
                sessionStats = statsDeferred.await(),
                modelsAnalytics = modelsDeferred.await(),
                recentSessions = sessionsDeferred.await(),
            )
        }

    private suspend fun defaultFetchUsage(scope: DataScope): NetworkResult<AnalyticsResponse> =
        safeApiRead {
            ApiClient.hermesApi.getAnalytics(
                days = WRAPPED_WINDOW_DAYS,
                profile = scope.activeProfileId,
                scope = scope,
            )
        }

    private fun isFreshInstall(context: Context): Boolean =
        runCatching {
            val info =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(0),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.getPackageInfo(context.packageName, 0)
                }
            info.firstInstallTime == info.lastUpdateTime
        }.getOrDefault(true)
}
