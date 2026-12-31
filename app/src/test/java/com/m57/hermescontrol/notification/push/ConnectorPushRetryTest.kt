package com.m57.hermescontrol.notification.push

import android.content.Context
import android.util.Log
import com.m57.hermescontrol.data.local.DataScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.unifiedpush.android.connector.FailedReason

class ConnectorPushRetryTest {
    private val context = mockk<Context>(relaxed = true)
    private val owner = DataScope("gw-1", "https://hermes.lan", "default")
    private val staleOwner = DataScope("gw-2", "https://stale.lan", "work")
    private lateinit var originalDelays: List<Long>
    private lateinit var originalScope: CoroutineScope

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.w(any(), any<String>(), any()) } returns 0
        originalDelays = ConnectorPushManager.unifiedPushRetryDelaysMs
        originalScope = ConnectorPushManager.retryScope
        ConnectorPushManager.resetRegistrationStateForTests()
    }

    @After
    fun tearDown() {
        ConnectorPushManager.resetRegistrationStateForTests()
        ConnectorPushManager.unifiedPushRetryDelaysMs = originalDelays
        ConnectorPushManager.retryScope = originalScope
        unmockkStatic(Log::class)
    }

    private fun makeEnrollment(
        scope: DataScope,
        epoch: String,
        instance: String,
        endpoint: String?,
        relayRegistered: Boolean,
    ): ConnectorPushEnrollment =
        ConnectorPushEnrollment(
            scopeKey = ConnectorPushStore.scopeKey(scope),
            connectionProfileId = scope.connectionProfileId,
            baseUrl = scope.baseUrl,
            activeProfileId = scope.activeProfileId,
            notificationEnrollment = epoch,
            relayUrl = "https://push.example.com",
            installId = "install-$instance",
            installKey = "key-$instance",
            previewKeyBase64 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
            unifiedPushInstance = instance,
            unifiedPushEndpoint = endpoint,
            relayRegistered = relayRegistered,
        )

    @Test
    fun retriesPendingEndpointAndMarksRegisteredWhenRelaySucceeds() =
        runBlocking {
            val store =
                ConnectorPushStore(InMemoryPushKvStore()).apply {
                    put(
                        makeEnrollment(
                            scope = owner,
                            epoch = "epoch-1",
                            instance = "up-1",
                            endpoint = "https://ntfy.example/topic-1",
                            relayRegistered = false,
                        ),
                    )
                    put(
                        makeEnrollment(
                            scope = staleOwner,
                            epoch = "epoch-old",
                            instance = "up-stale",
                            endpoint = "https://ntfy.example/topic-stale",
                            relayRegistered = false,
                        ),
                    )
                }
            val relayClient = mockk<ConnectorRelayClient>()
            coEvery {
                relayClient.registerEndpoint(
                    relayUrl = "https://push.example.com",
                    installKey = "key-up-1",
                    deviceId = any(),
                    unifiedPushEndpoint = "https://ntfy.example/topic-1",
                )
            } returns true

            val succeeded =
                ConnectorPushManager.retryPendingEndpointRegistrations(
                    context = context,
                    storeOverride = store,
                    client = relayClient,
                    currentEnrollment = { scope ->
                        if (scope == owner) "epoch-1" else "epoch-new"
                    },
                )

            assertEquals(1, succeeded)
            assertTrue(store.findByUnifiedPushInstance("up-1")?.relayRegistered == true)
            assertFalse(store.findByUnifiedPushInstance("up-stale")?.relayRegistered == true)
            coVerify(exactly = 1) {
                relayClient.registerEndpoint(
                    relayUrl = "https://push.example.com",
                    installKey = "key-up-1",
                    deviceId = any(),
                    unifiedPushEndpoint = "https://ntfy.example/topic-1",
                )
            }
        }

    @Test
    fun keepsEnrollmentPendingWhenRelayReturnsFalse() =
        runBlocking {
            val store =
                ConnectorPushStore(InMemoryPushKvStore()).apply {
                    put(
                        makeEnrollment(
                            scope = owner,
                            epoch = "epoch-1",
                            instance = "up-retry",
                            endpoint = "https://ntfy.example/topic-retry",
                            relayRegistered = false,
                        ),
                    )
                }
            val relayClient = mockk<ConnectorRelayClient>()
            coEvery {
                relayClient.registerEndpoint(any(), any(), any(), any())
            } returns false

            val succeeded =
                ConnectorPushManager.retryPendingEndpointRegistrations(
                    context = context,
                    storeOverride = store,
                    client = relayClient,
                    currentEnrollment = { "epoch-1" },
                )

            assertEquals(0, succeeded)
            assertFalse(store.findByUnifiedPushInstance("up-retry")?.relayRegistered == true)
        }

    @Test
    fun retryMissingUnifiedPushReRegistersOnlyActiveMissingEndpointsAndRespectsCooldown() {
        val registeredOwner = DataScope("gw-3", "https://ready.lan", "default")
        val store =
            ConnectorPushStore(InMemoryPushKvStore()).apply {
                put(makeEnrollment(owner, "epoch-1", "up-missing", endpoint = null, relayRegistered = false))
                put(makeEnrollment(staleOwner, "epoch-old", "up-stale", endpoint = null, relayRegistered = false))
                put(
                    makeEnrollment(
                        registeredOwner,
                        "epoch-3",
                        "up-ready",
                        endpoint = "https://ntfy.example/topic-ready",
                        relayRegistered = true,
                    ),
                )
            }
        var now = 100_000L
        val calls = mutableListOf<String>()
        val epochLookup: (DataScope) -> String? = { scope ->
            when (scope) {
                owner -> "epoch-1"
                registeredOwner -> "epoch-3"
                else -> "epoch-different"
            }
        }

        val first =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = epochLookup,
                nowMs = { now },
                registerAction = { _, instance, _ ->
                    calls.add(instance)
                    true
                },
            )
        assertEquals(1, first)
        assertEquals(listOf("up-missing"), calls)

        // Within cooldown: automatic retry is suppressed to prevent broadcast loops.
        now += ConnectorPushManager.MIN_REREGISTER_COOLDOWN_MS - 1L
        val suppressed =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = epochLookup,
                nowMs = { now },
                registerAction = { _, instance, _ ->
                    calls.add(instance)
                    true
                },
            )
        assertEquals(0, suppressed)

        // Explicit Refresh (force=true) bypasses cooldown.
        val forced =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = epochLookup,
                nowMs = { now },
                force = true,
                registerAction = { _, instance, _ ->
                    calls.add(instance)
                    true
                },
            )
        assertEquals(1, forced)

        // After cooldown elapses: automatic retry runs again.
        now += ConnectorPushManager.MIN_REREGISTER_COOLDOWN_MS
        val afterCooldown =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = epochLookup,
                nowMs = { now },
                registerAction = { _, instance, _ ->
                    calls.add(instance)
                    true
                },
            )
        assertEquals(1, afterCooldown)
        assertEquals(listOf("up-missing", "up-missing", "up-missing"), calls)
    }

    @Test
    fun followUpRetryStopsOnceUnifiedPushEndpointArrives() =
        runBlocking {
            val store =
                ConnectorPushStore(InMemoryPushKvStore()).apply {
                    put(makeEnrollment(owner, "epoch-1", "up-2237", endpoint = null, relayRegistered = false))
                }
            ConnectorPushManager.retryScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            ConnectorPushManager.unifiedPushRetryDelaysMs = listOf(0L, 0L, 0L)

            var attempts = 0
            val job =
                ConnectorPushManager.scheduleUnifiedPushFollowUpRetry(
                    context = context,
                    instance = "up-2237",
                    profileName = "default",
                    storeOverride = store,
                    currentEnrollment = { "epoch-1" },
                    registerAction = { _, instance, _ ->
                        attempts++
                        // Simulate ntfy delivering NEW_ENDPOINT after the first follow-up retry.
                        store.updateEndpoint(instance, "https://ntfy.example/topic-2237", true)
                        true
                    },
                )
            job?.join()

            assertEquals(1, attempts)
            assertTrue(store.findByUnifiedPushInstance("up-2237")?.relayRegistered == true)
        }

    @Test
    fun actionRequiredFailureBlocksBackgroundRetriesUntilExplicitRetryAndIncrementsStatusTick() {
        val store =
            ConnectorPushStore(InMemoryPushKvStore()).apply {
                put(makeEnrollment(owner, "epoch-1", "up-fail", endpoint = null, relayRegistered = false))
            }
        val tickBefore = ConnectorPushManager.statusChanges.value

        ConnectorPushManager.onUnifiedPushFailed(FailedReason.ACTION_REQUIRED, "up-fail")
        val tickAfterFirst = ConnectorPushManager.statusChanges.value
        ConnectorPushManager.onUnifiedPushFailed(FailedReason.ACTION_REQUIRED, "up-fail")
        val tickAfterSecond = ConnectorPushManager.statusChanges.value

        assertTrue(tickAfterFirst > tickBefore)
        assertTrue(tickAfterSecond > tickAfterFirst)
        assertEquals(FailedReason.ACTION_REQUIRED, ConnectorPushManager.lastFailureReason("up-fail"))

        // Background retry skips terminal ACTION_REQUIRED failures.
        val blocked =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = { "epoch-1" },
                registerAction = { _, _, _ -> true },
            )
        assertEquals(0, blocked)

        // Screen resume / explicit Refresh (allowTerminalRetry=true) clears failure and retries.
        val retried =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = { "epoch-1" },
                allowTerminalRetry = true,
                registerAction = { _, _, _ -> true },
            )
        assertEquals(1, retried)
        assertNull(ConnectorPushManager.lastFailureReason("up-fail"))

        // Transient NETWORK failure is still eligible for automatic retry after cooldown.
        ConnectorPushManager.onUnifiedPushFailed(FailedReason.NETWORK, "up-fail")
        val transientRetried =
            ConnectorPushManager.retryMissingUnifiedPushRegistrations(
                context = context,
                storeOverride = store,
                currentEnrollment = { "epoch-1" },
                nowMs = { System.currentTimeMillis() + ConnectorPushManager.MIN_REREGISTER_COOLDOWN_MS + 1L },
                registerAction = { _, _, _ -> true },
            )
        assertEquals(1, transientRetried)
        assertNull(ConnectorPushManager.lastFailureReason("up-fail"))
    }
}
