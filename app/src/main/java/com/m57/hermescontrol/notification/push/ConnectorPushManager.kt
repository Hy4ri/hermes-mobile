package com.m57.hermescontrol.notification.push

import android.content.Context
import android.util.Log
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkMonitor
import com.m57.hermescontrol.notification.AndroidNotificationSink
import com.m57.hermescontrol.notification.BackgroundConnectionController
import com.m57.hermescontrol.notification.ChatNotificationService
import com.m57.hermescontrol.notification.LiveNotificationPostingBoundary
import com.m57.hermescontrol.notification.NotificationChannels
import com.m57.hermescontrol.notification.NotificationPresenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.UnifiedPush
import java.util.UUID

enum class ConnectorAvailability {
    UNKNOWN,
    NOT_INSTALLED,
    AVAILABLE,
    ERROR,
}

data class ConnectorPushUiStatus(
    val availability: ConnectorAvailability = ConnectorAvailability.UNKNOWN,
    val pluginVersion: String? = null,
    val serverPaired: Boolean = false,
    val localPaired: Boolean = false,
    val relayUrl: String? = null,
    val source: String? = null,
    val distributorInstalled: Boolean = false,
    val distributorName: String? = null,
    val availableDistributors: List<String> = emptyList(),
    val endpointRegistered: Boolean = false,
    val isBusy: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Coordinates official `hermes-mobile-app-connector` detection, per-profile pairing,
 * UnifiedPush registration, and retirement cleanup on logout/unpair/token rotation.
 */
object ConnectorPushManager {
    private const val TAG = "ConnectorPushManager"
    private val relayClient = ConnectorRelayClient()
    internal val deliveryHandler = ConnectorPushDeliveryHandler()

    private val _statusChanges = MutableStateFlow(0L)
    val statusChanges: StateFlow<Long> = _statusChanges.asStateFlow()

    private val registeredEndpointsLock = Any()
    private val relayRetryMutex = Mutex()

    // Cached scopeKey -> notificationEnrollment for pairings with an active relay-registered endpoint.
    private val _registeredEndpoints = MutableStateFlow<Map<String, String>>(emptyMap())
    val registeredEndpoints: StateFlow<Map<String, String>> = _registeredEndpoints.asStateFlow()

    private fun notifyStatusChanged() {
        _statusChanges.value = System.currentTimeMillis()
    }

    internal fun isRegisteredEnrollment(enrollment: ConnectorPushEnrollment): Boolean =
        enrollment.relayRegistered && !enrollment.unifiedPushEndpoint.isNullOrBlank()

    internal fun registeredEndpointEpochs(enrollments: List<ConnectorPushEnrollment>): Map<String, String> =
        enrollments
            .filter(::isRegisteredEnrollment)
            .associate { it.scopeKey to it.notificationEnrollment }

    internal fun hasRegisteredEndpoint(
        owner: DataScope,
        registeredEpochs: Map<String, String>,
        currentEnrollment: (DataScope) -> String?,
    ): Boolean {
        val expectedEpoch = registeredEpochs[ConnectorPushStore.scopeKey(owner)] ?: return false
        return currentEnrollment(owner) == expectedEpoch
    }

    fun hasRegisteredEndpoint(
        owner: DataScope,
        currentEnrollment: (DataScope) -> String? = AuthManager::notificationEnrollment,
    ): Boolean = hasRegisteredEndpoint(owner, _registeredEndpoints.value, currentEnrollment)

    fun warmRegisteredEndpoints(
        context: Context,
        scope: CoroutineScope,
    ) {
        val appContext = context.applicationContext
        scope.launch(Dispatchers.IO) {
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            val store = ConnectorPushStore.getInstance(appContext) ?: return@launch
            refreshRegisteredEndpoints(store)
            retryPendingEndpointRegistrations(appContext)
            NetworkMonitor.networkChanges
                .filter { it }
                .collect {
                    retryPendingEndpointRegistrations(appContext)
                }
        }
    }

    /**
     * Retries relay registration for any locally paired scope that already has a
     * UnifiedPush endpoint URL but previously failed to register it with the relay
     * (e.g. offline, relay unreachable, or process killed during initial callback).
     */
    internal suspend fun retryPendingEndpointRegistrations(
        context: Context,
        storeOverride: ConnectorPushStore? = null,
        client: ConnectorRelayClient = relayClient,
        currentEnrollment: (DataScope) -> String? = AuthManager::notificationEnrollment,
    ): Int =
        relayRetryMutex.withLock {
            val store = storeOverride ?: ConnectorPushStore.getInstance(context) ?: return@withLock 0
            val pending =
                store.all().filter { enrollment ->
                    !enrollment.relayRegistered &&
                        !enrollment.unifiedPushEndpoint.isNullOrBlank() &&
                        currentEnrollment(
                            DataScope(
                                connectionProfileId = enrollment.connectionProfileId,
                                baseUrl = enrollment.baseUrl,
                                activeProfileId = enrollment.activeProfileId,
                            ),
                        ) == enrollment.notificationEnrollment
                }
            if (pending.isEmpty()) return@withLock 0
            val deviceId = store.deviceId()
            var succeeded = 0
            for (enrollment in pending) {
                val endpoint = enrollment.unifiedPushEndpoint ?: continue
                val ok =
                    client.registerEndpoint(
                        relayUrl = enrollment.relayUrl,
                        installKey = enrollment.installKey,
                        deviceId = deviceId,
                        unifiedPushEndpoint = endpoint,
                    )
                if (ok) {
                    store.updateEndpoint(enrollment.unifiedPushInstance, endpoint, true)
                    succeeded++
                }
            }
            if (succeeded > 0) {
                refreshRegisteredEndpoints(store)
                notifyStatusChanged()
            }
            succeeded
        }

    private fun refreshRegisteredEndpoints(store: ConnectorPushStore) {
        val changed =
            synchronized(registeredEndpointsLock) {
                val next = registeredEndpointEpochs(store.all())
                val updated = _registeredEndpoints.value != next
                _registeredEndpoints.value = next
                updated
            }
        if (changed &&
            AuthManager.initializationState.value == AuthManager.InitializationState.Ready &&
            !ChatNotificationService.isAppInForeground()
        ) {
            BackgroundConnectionController.default.reconcileState()
        }
    }

    fun availableDistributors(context: Context): List<String> =
        try {
            UnifiedPush.getDistributors(context)
        } catch (_: Exception) {
            emptyList()
        }

    fun savedDistributor(context: Context): String? =
        try {
            UnifiedPush.getSavedDistributor(context)
        } catch (_: Exception) {
            null
        }

    fun selectDistributor(
        context: Context,
        owner: DataScope?,
        distributor: String,
    ) {
        if (distributor.isBlank()) return
        try {
            UnifiedPush.saveDistributor(context, distributor)
            val store = ConnectorPushStore.getInstance(context)
            val local = owner?.let { store?.get(it) }
            if (local != null) {
                UnifiedPush.register(
                    context = context,
                    instance = local.unifiedPushInstance,
                    messageForDistributor = "Hermes Mobile (${local.activeProfileId})",
                )
            }
            notifyStatusChanged()
        } catch (e: Exception) {
            Log.w(TAG, "UnifiedPush distributor switch skipped: " + e.javaClass.simpleName)
        }
    }

    /** Posts a local diagnostic notification so users can verify sound/channel settings in 1 tap. */
    fun sendLocalTestAlert(context: Context): Boolean {
        NotificationChannels.ensureAll(context)
        if (!LiveNotificationPostingBoundary.isChannelEnabled(context, NotificationChannels.CHAT)) {
            return false
        }
        val enrollment = AuthManager.currentDataScope()?.let(AuthManager::notificationEnrollment)
        val notification =
            NotificationPresenter
                .baseBuilder(
                    context = context,
                    channelId = NotificationChannels.CHAT,
                    title = context.getString(R.string.settings_notifications_test_alert_title),
                    body = context.getString(R.string.settings_notifications_test_alert_body),
                    enrollment = enrollment,
                ).build()
        return AndroidNotificationSink.post(
            context = context,
            tag = "hermes-test-alert",
            id = TEST_ALERT_NOTIFICATION_ID,
            notification = notification,
        )
    }

    private const val TEST_ALERT_NOTIFICATION_ID = 10_099

    /**
     * Checks `GET /api/plugins/hermes-mobile-app-connector/setup` and `/pair` for [owner]
     * over the existing authenticated dashboard connection.
     */
    suspend fun inspectStatus(
        context: Context,
        owner: DataScope,
    ): ConnectorPushUiStatus {
        val distributors = availableDistributors(context)
        val distributor = savedDistributor(context) ?: distributors.firstOrNull()
        val store = ConnectorPushStore.getInstance(context)
        val initialLocal = store?.get(owner)
        if (initialLocal != null &&
            !initialLocal.relayRegistered &&
            !initialLocal.unifiedPushEndpoint.isNullOrBlank() &&
            AuthManager.notificationEnrollment(owner) == initialLocal.notificationEnrollment
        ) {
            retryPendingEndpointRegistrations(context, storeOverride = store)
        }
        val local = store?.get(owner)
        val localEnrollmentValid =
            local != null && AuthManager.notificationEnrollment(owner) == local.notificationEnrollment
        val localEndpointRegistered = localEnrollmentValid && isRegisteredEnrollment(local)

        return try {
            val api = ApiClient.hermesApi
            val setupResponse = api.getMobileConnectorSetup()
            if (setupResponse.code() == 404 || setupResponse.code() == 405) {
                return ConnectorPushUiStatus(
                    availability = ConnectorAvailability.NOT_INSTALLED,
                    localPaired = localEnrollmentValid,
                    relayUrl = local?.relayUrl,
                    distributorInstalled = distributors.isNotEmpty(),
                    distributorName = distributor,
                    availableDistributors = distributors,
                    endpointRegistered = localEndpointRegistered,
                )
            }
            if (!setupResponse.isSuccessful) {
                return ConnectorPushUiStatus(
                    availability = ConnectorAvailability.ERROR,
                    localPaired = localEnrollmentValid,
                    relayUrl = local?.relayUrl,
                    distributorInstalled = distributors.isNotEmpty(),
                    distributorName = distributor,
                    availableDistributors = distributors,
                    endpointRegistered = localEndpointRegistered,
                    errorMessage = "HTTP ${setupResponse.code()}",
                )
            }
            val setup = setupResponse.body()
            val pairStatus =
                try {
                    api.getMobileConnectorPairStatus().takeIf { it.isSuccessful }?.body()
                } catch (_: Exception) {
                    null
                }
            ConnectorPushUiStatus(
                availability = ConnectorAvailability.AVAILABLE,
                pluginVersion = setup?.pluginVersion?.takeIf { it.isNotBlank() },
                serverPaired = pairStatus?.paired == true,
                localPaired = localEnrollmentValid,
                relayUrl = local?.relayUrl ?: pairStatus?.relayUrl,
                source = pairStatus?.source ?: local?.source,
                distributorInstalled = distributors.isNotEmpty(),
                distributorName = distributor,
                availableDistributors = distributors,
                endpointRegistered = localEndpointRegistered,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConnectorPushUiStatus(
                availability = ConnectorAvailability.ERROR,
                localPaired = localEnrollmentValid,
                relayUrl = local?.relayUrl,
                distributorInstalled = distributors.isNotEmpty(),
                distributorName = distributor,
                availableDistributors = distributors,
                endpointRegistered = localEndpointRegistered,
                errorMessage = e.message ?: e.javaClass.simpleName,
            )
        }
    }

    /**
     * Explicitly pairs [owner] with `POST /api/plugins/hermes-mobile-app-connector/pair`,
     * persists encrypted install/preview keys scoped to [owner], and registers a per-scope
     * UnifiedPush instance if a distributor is installed.
     */
    suspend fun pair(
        context: Context,
        owner: DataScope,
        relayUrlInput: String,
    ): Result<ConnectorPushEnrollment> {
        val normalizedRelay =
            ConnectorPreviewCrypto.normalizeRelayUrl(relayUrlInput)
                ?: return Result.failure(
                    IllegalArgumentException("Relay URL must use https:// (or http://localhost for local testing)."),
                )
        val notificationEpoch =
            AuthManager.notificationEnrollment(owner)
                ?: return Result.failure(IllegalStateException("Not signed in to this gateway profile."))
        val store =
            ConnectorPushStore.getInstance(context)
                ?: return Result.failure(IllegalStateException("Encrypted push storage unavailable."))

        val existing = store.get(owner)
        val candidateKey = existing?.installKey?.takeIf { ConnectorPreviewCrypto.isValidInstallKey(it) }
        val response =
            try {
                ApiClient.hermesApi.pairMobileConnector(
                    ConnectorPairRequest(
                        relayUrl = normalizedRelay,
                        installKey = candidateKey,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return Result.failure(e)
            }

        if (!response.isSuccessful) {
            return Result.failure(IllegalStateException("Pairing failed (HTTP ${response.code()})."))
        }
        val body =
            response.body()
                ?: return Result.failure(IllegalStateException("Empty pairing response from gateway."))

        val upInstance = existing?.unifiedPushInstance?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val effectiveRelay =
            ConnectorPreviewCrypto.normalizeRelayUrl(body.relayUrl) ?: normalizedRelay

        val enrollment =
            ConnectorPushEnrollment(
                scopeKey = ConnectorPushStore.scopeKey(owner),
                connectionProfileId = owner.connectionProfileId,
                baseUrl = owner.baseUrl.trimEnd('/'),
                activeProfileId = owner.activeProfileId,
                notificationEnrollment = notificationEpoch,
                relayUrl = effectiveRelay,
                installId = body.installId,
                installKey = body.installKey,
                previewKeyBase64 = body.previewKey,
                unifiedPushInstance = upInstance,
                unifiedPushEndpoint = existing?.unifiedPushEndpoint,
                relayRegistered = false,
                source = body.source,
                pairedAtMs = System.currentTimeMillis(),
            )
        store.put(enrollment)

        val registered =
            if (!enrollment.unifiedPushEndpoint.isNullOrBlank()) {
                relayClient.registerEndpoint(
                    relayUrl = enrollment.relayUrl,
                    installKey = enrollment.installKey,
                    deviceId = store.deviceId(),
                    unifiedPushEndpoint = enrollment.unifiedPushEndpoint,
                )
            } else {
                false
            }
        val finalEnrollment =
            if (registered) {
                store.updateEndpoint(upInstance, enrollment.unifiedPushEndpoint, true) ?: enrollment
            } else {
                enrollment
            }
        refreshRegisteredEndpoints(store)

        registerUnifiedPushIfAvailable(context, upInstance, owner.activeProfileId)
        notifyStatusChanged()
        return Result.success(finalEnrollment)
    }

    /**
     * Unpairs [owner] locally and on the server (`DELETE /pair`), unregisters from the
     * relay and UnifiedPush distributor, and clears encrypted keys.
     */
    suspend fun unpair(
        context: Context,
        owner: DataScope,
    ): Result<Unit> {
        val store = ConnectorPushStore.getInstance(context)
        val removed = store?.remove(owner)
        if (removed != null) {
            refreshRegisteredEndpoints(store)
            try {
                UnifiedPush.unregister(context, removed.unifiedPushInstance)
            } catch (_: Exception) {
                // Best effort when distributor is absent.
            }
            relayClient.unregisterEndpoint(
                relayUrl = removed.relayUrl,
                installKey = removed.installKey,
                deviceId = store.deviceId(),
            )
        }
        return try {
            val response = ApiClient.hermesApi.unpairMobileConnector()
            notifyStatusChanged()
            if (response.isSuccessful || response.code() == 404) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException("Server unpair returned HTTP ${response.code()}."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notifyStatusChanged()
            Result.failure(e)
        }
    }

    /**
     * Called by [com.m57.hermescontrol.notification.NotificationEnrollmentCleanup] when a
     * gateway session is logged out, removed, edited, or rotated. Removes all pairings bound
     * to [epoch] so stale deliveries can never alert or leak across profiles.
     */
    internal suspend fun retireEnrollment(
        context: Context,
        epoch: String,
    ) {
        val store = ConnectorPushStore.getInstance(context) ?: return
        val retired = store.removeByNotificationEnrollment(epoch)
        if (retired.isEmpty()) return
        refreshRegisteredEndpoints(store)
        val deviceId = store.deviceId()
        for (item in retired) {
            try {
                UnifiedPush.unregister(context, item.unifiedPushInstance)
            } catch (_: Exception) {
                // Best effort.
            }
            try {
                relayClient.unregisterEndpoint(item.relayUrl, item.installKey, deviceId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best effort.
            }
        }
        notifyStatusChanged()
    }

    internal suspend fun onUnifiedPushEndpoint(
        context: Context,
        instance: String,
        endpointUrl: String,
    ) {
        val store = ConnectorPushStore.getInstance(context) ?: return
        val enrollment = store.findByUnifiedPushInstance(instance) ?: return
        val ok =
            relayClient.registerEndpoint(
                relayUrl = enrollment.relayUrl,
                installKey = enrollment.installKey,
                deviceId = store.deviceId(),
                unifiedPushEndpoint = endpointUrl,
            )
        store.updateEndpoint(instance, endpointUrl, ok)
        refreshRegisteredEndpoints(store)
        notifyStatusChanged()
    }

    internal fun onUnifiedPushUnregistered(
        context: Context,
        instance: String,
    ) {
        val store = ConnectorPushStore.getInstance(context) ?: return
        store.updateEndpoint(instance, null, false)
        refreshRegisteredEndpoints(store)
        notifyStatusChanged()
    }

    internal fun onUnifiedPushFailed(
        reason: FailedReason,
        instance: String,
    ) {
        Log.w(TAG, "UnifiedPush registration failed for instance=$instance reason=$reason")
        notifyStatusChanged()
    }

    private fun registerUnifiedPushIfAvailable(
        context: Context,
        instance: String,
        profileName: String,
    ) {
        try {
            val saved = UnifiedPush.getSavedDistributor(context)
            val distributor = saved ?: UnifiedPush.getDistributors(context).firstOrNull() ?: return
            if (saved == null) {
                UnifiedPush.saveDistributor(context, distributor)
            }
            UnifiedPush.register(
                context = context,
                instance = instance,
                messageForDistributor = "Hermes Mobile ($profileName)",
            )
        } catch (e: Exception) {
            Log.w(TAG, "UnifiedPush register skipped: " + e.javaClass.simpleName)
        }
    }
}
