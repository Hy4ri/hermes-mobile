package com.m57.hermescontrol.supporter

import android.app.Activity
import android.content.Context
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.shortcuts.LauncherIconStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Application-scoped entry point for Supporter Pack entitlement and Google Play Billing.
 *
 * Initialized once from [com.m57.hermescontrol.HermesControlApp.onCreate] and refreshed on
 * [com.m57.hermescontrol.MainActivity.onResume]. In GitHub/F-Droid builds (playDistribution=false),
 * [createSupporterBillingGateway] supplies a no-op gateway so zero Play Billing code is linked and
 * existing Ko-fi and free flows stay unchanged.
 */
internal object SupporterPackManager {
    private val lock = Any()
    private val fallbackState =
        MutableStateFlow(
            SupporterPackUiState(
                access = SupporterAccess.NotOwned,
                availability = SupporterStoreAvailability.NotSupportedInBuild,
            ),
        )

    @Volatile
    private var controller: SupporterPackController? = null

    val uiState: StateFlow<SupporterPackUiState>
        get() = controller?.uiState ?: fallbackState.asStateFlow()

    fun initialize(
        context: Context,
        scope: CoroutineScope,
    ) {
        val appContext = context.applicationContext
        val created =
            synchronized(lock) {
                if (controller != null) return
                val gateway = createSupporterBillingGateway(appContext)
                val storage = SharedPrefsSupporterEntitlementStorage(appContext)
                SupporterPackController(
                    gateway = gateway,
                    storage = storage,
                    scope = scope,
                    publishAccess = SupporterPackAccess::publish,
                    onEntitlementRevoked = {
                        scope.launch(Dispatchers.IO) {
                            runCatching { resetAlternateLauncherIcon(appContext) }
                        }
                    },
                ).also { controller = it }
            }
        created.start()
    }

    fun refreshOnForeground() {
        controller?.refreshOnForeground()
    }

    fun buy(activity: Activity) {
        controller?.buy(activity)
    }

    fun restore() {
        controller?.restore()
    }

    fun retryLoad() {
        controller?.retryLoad()
    }

    private fun resetAlternateLauncherIcon(context: Context) {
        val store = LauncherIconStore(context)
        if (!store.available) return
        val active = store.selection.active
        if (active != null && active != LauncherIcon.Default) {
            store.selection.apply(LauncherIcon.Default, entitled = false)
        }
    }
}
