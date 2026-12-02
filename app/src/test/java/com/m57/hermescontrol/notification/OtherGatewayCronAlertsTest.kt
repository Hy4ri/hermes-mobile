package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.config.ConnectionProfile
import com.m57.hermescontrol.data.config.ServerStoreState
import org.junit.Assert.assertEquals
import org.junit.Test

class OtherGatewayCronAlertsTest {
    private val selected =
        ConnectionProfile(id = "selected", name = "A", baseUrl = "http://a.local/", wsAuthParam = "token")
    private val secondary =
        ConnectionProfile(id = "secondary", name = "B", baseUrl = "http://b.local/", wsAuthParam = "ticket")
    private val optedIn =
        ServerStoreState(
            selectedProfileId = selected.id,
            connectionProfiles =
                listOf(
                    selected,
                    secondary,
                    secondary.copy(id = "unknown-auth", wsAuthParam = null),
                    secondary.copy(id = "no-endpoint", baseUrl = null),
                ),
            notifyCronCompletions = true,
            notifyCronAcrossConnections = true,
        )

    @Test
    fun requiresBothOptIns() {
        assertEquals(emptyList<ConnectionProfile>(), otherCronProfiles(optedIn.copy(notifyCronCompletions = false)))
        assertEquals(
            emptyList<ConnectionProfile>(),
            otherCronProfiles(optedIn.copy(notifyCronAcrossConnections = false)),
        )
        assertEquals(emptyList<ConnectionProfile>(), otherCronProfiles(ServerStoreState()))
    }

    @Test
    fun excludesSelectedAndDoesNotInheritEndpointOrAuthMode() {
        assertEquals(listOf(secondary), otherCronProfiles(optedIn))
        assertEquals(listOf(selected), otherCronProfiles(optedIn.copy(selectedProfileId = secondary.id)))
    }
}
