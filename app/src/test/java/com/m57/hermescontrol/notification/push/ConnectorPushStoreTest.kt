package com.m57.hermescontrol.notification.push

import com.m57.hermescontrol.data.local.DataScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal class InMemoryPushKvStore : ConnectorPushKeyValueStore {
    private val map = mutableMapOf<String, String>()

    override fun getString(key: String): String? = map[key]

    override fun getAll(): Map<String, String> = map.toMap()

    override fun putString(
        key: String,
        value: String,
    ) {
        map[key] = value
    }

    override fun remove(key: String) {
        map.remove(key)
    }
}

class ConnectorPushStoreTest {
    private fun enrollment(
        owner: DataScope,
        epoch: String,
        instance: String,
        installId: String,
    ) = ConnectorPushEnrollment(
        scopeKey = ConnectorPushStore.scopeKey(owner),
        connectionProfileId = owner.connectionProfileId,
        baseUrl = owner.baseUrl,
        activeProfileId = owner.activeProfileId,
        notificationEnrollment = epoch,
        relayUrl = "https://push.example.com",
        installId = installId,
        installKey = "k".repeat(43),
        previewKeyBase64 = "cHJldmlldw==",
        unifiedPushInstance = instance,
    )

    @Test
    fun isolatesProfilesOnSameGatewayWithoutLeakage() {
        val store = ConnectorPushStore(InMemoryPushKvStore())
        val defaultScope = DataScope("gw-1", "https://hermes.lan", "default")
        val workScope = DataScope("gw-1", "https://hermes.lan", "work")

        store.put(enrollment(defaultScope, "epoch-1", "inst-default", "id-default"))
        store.put(enrollment(workScope, "epoch-1", "inst-work", "id-work"))

        assertEquals("id-default", store.get(defaultScope)?.installId)
        assertEquals("id-work", store.get(workScope)?.installId)
        assertEquals("default", store.findByUnifiedPushInstance("inst-default")?.activeProfileId)
        assertEquals("work", store.findByUnifiedPushInstance("inst-work")?.activeProfileId)

        store.remove(defaultScope)
        assertNull(store.get(defaultScope))
        assertNotNull(store.get(workScope))
    }

    @Test
    fun retireEnrollmentPurgesOnlyMatchingEpoch() {
        val store = ConnectorPushStore(InMemoryPushKvStore())
        val gw1Default = DataScope("gw-1", "https://hermes1.lan", "default")
        val gw1Work = DataScope("gw-1", "https://hermes1.lan", "work")
        val gw2Default = DataScope("gw-2", "https://hermes2.lan", "default")

        store.put(enrollment(gw1Default, "epoch-gw1", "inst-1", "id-1"))
        store.put(enrollment(gw1Work, "epoch-gw1", "inst-2", "id-2"))
        store.put(enrollment(gw2Default, "epoch-gw2", "inst-3", "id-3"))

        val retired = store.removeByNotificationEnrollment("epoch-gw1")
        assertEquals(2, retired.size)
        assertNull(store.get(gw1Default))
        assertNull(store.get(gw1Work))
        assertNotNull(store.get(gw2Default))

        val updated = store.updateEndpoint("inst-3", "https://ntfy.example/up3", true)
        assertTrue(updated?.relayRegistered == true)
        assertEquals("https://ntfy.example/up3", store.get(gw2Default)?.unifiedPushEndpoint)
    }

    @Test
    fun registeredEndpointEpochsRequiresRelayRegistrationEndpointAndCurrentEpoch() {
        val registered = DataScope("gw-1", "https://hermes1.lan", "default")
        val noEndpoint = DataScope("gw-1", "https://hermes1.lan", "work")
        val notRelayRegistered = DataScope("gw-2", "https://hermes2.lan", "default")
        val unpaired = DataScope("gw-3", "https://hermes3.lan", "default")

        val epochs =
            ConnectorPushManager.registeredEndpointEpochs(
                listOf(
                    enrollment(registered, "epoch-1", "inst-1", "id-1").copy(
                        unifiedPushEndpoint = "https://ntfy.example/up1",
                        relayRegistered = true,
                    ),
                    enrollment(noEndpoint, "epoch-2", "inst-2", "id-2").copy(
                        unifiedPushEndpoint = null,
                        relayRegistered = true,
                    ),
                    enrollment(notRelayRegistered, "epoch-3", "inst-3", "id-3").copy(
                        unifiedPushEndpoint = "https://ntfy.example/up3",
                        relayRegistered = false,
                    ),
                ),
            )

        assertEquals(mapOf(ConnectorPushStore.scopeKey(registered) to "epoch-1"), epochs)
        assertTrue(ConnectorPushManager.hasRegisteredEndpoint(registered, epochs) { "epoch-1" })
        assertFalse(ConnectorPushManager.hasRegisteredEndpoint(registered, epochs) { "epoch-rotated" })
        assertFalse(ConnectorPushManager.hasRegisteredEndpoint(registered, epochs) { null })
        assertFalse(ConnectorPushManager.hasRegisteredEndpoint(noEndpoint, epochs) { "epoch-2" })
        assertFalse(ConnectorPushManager.hasRegisteredEndpoint(notRelayRegistered, epochs) { "epoch-3" })
        assertFalse(ConnectorPushManager.hasRegisteredEndpoint(unpaired, epochs) { "epoch-4" })
    }
}
