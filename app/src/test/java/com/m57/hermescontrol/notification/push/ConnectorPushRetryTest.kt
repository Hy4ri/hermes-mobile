package com.m57.hermescontrol.notification.push

import android.content.Context
import com.m57.hermescontrol.data.local.DataScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectorPushRetryTest {
    private val context = mockk<Context>(relaxed = true)
    private val owner = DataScope("gw-1", "https://hermes.lan", "default")
    private val staleOwner = DataScope("gw-2", "https://stale.lan", "work")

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
}
