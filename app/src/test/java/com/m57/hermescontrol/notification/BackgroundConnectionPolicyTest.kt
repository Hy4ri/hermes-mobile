package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.ws.ConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundConnectionPolicyTest {
    private val connected =
        BackgroundConnectionSnapshot(
            appInForeground = false,
            keepConnectedOptIn = true,
            pendingReply = false,
            isEligibleForConnection = true,
            status = ConnectionStatus.CONNECTED,
        )

    @Test
    fun `ineligible foreground and unrecoverable sockets release demand`() {
        val demanding = connected.copy(pendingReply = true)
        val cases =
            mapOf(
                "foreground" to demanding.copy(appInForeground = true),
                "ineligible" to demanding.copy(isEligibleForConnection = false),
                "expired auth" to demanding.copy(status = ConnectionStatus.AUTH_EXPIRED),
                "disconnected without reconnect" to
                    demanding.copy(status = ConnectionStatus.DISCONNECTED, isAutoReconnect = false),
                "offline without reconnect" to
                    demanding.copy(
                        status = ConnectionStatus.NO_NETWORK,
                        isAutoReconnect = false,
                        hasActiveNetwork = false,
                    ),
                "no opt-in or pending reply" to connected.copy(keepConnectedOptIn = false),
            )
        for ((name, snapshot) in cases) {
            assertEquals(
                name,
                BackgroundConnectionDecision(false, false, BackgroundNotificationState.None),
                evaluate(snapshot),
            )
        }
    }

    @Test
    fun `keep-connected completion opt-in and pending replies hold the appropriate lease`() {
        val cases =
            listOf(
                connected to
                    BackgroundConnectionDecision(
                        true,
                        true,
                        BackgroundNotificationState.ConnectedInBackground,
                    ),
                connected.copy(keepConnectedOptIn = false, notifyCompletionsOptIn = true) to
                    BackgroundConnectionDecision(true, true, BackgroundNotificationState.ConnectedInBackground),
                connected.copy(pendingReply = true) to
                    BackgroundConnectionDecision(true, true, BackgroundNotificationState.WaitingForReplies),
                connected.copy(keepConnectedOptIn = false, pendingReply = true) to
                    BackgroundConnectionDecision(true, false, BackgroundNotificationState.WaitingForReplies),
                connected.copy(appInForeground = true, isDeparting = true) to
                    BackgroundConnectionDecision(true, true, BackgroundNotificationState.ConnectedInBackground),
            )
        for ((snapshot, expected) in cases) assertEquals(snapshot.toString(), expected, evaluate(snapshot))
    }

    @Test
    fun `recoverable network states retain the lease and report distinct progress`() {
        val cases =
            listOf(
                connected.copy(status = ConnectionStatus.NO_NETWORK, hasActiveNetwork = false) to
                    BackgroundNotificationState.WaitingForNetwork,
                connected.copy(status = ConnectionStatus.RECONNECTING) to BackgroundNotificationState.Reconnecting,
                connected.copy(status = ConnectionStatus.CONNECTING, isAutoReconnect = false) to
                    BackgroundNotificationState.Connecting,
            )
        for ((snapshot, notice) in cases) {
            assertEquals(snapshot.toString(), BackgroundConnectionDecision(true, true, notice), evaluate(snapshot))
        }
    }

    private fun evaluate(snapshot: BackgroundConnectionSnapshot) = BackgroundConnectionPolicy.evaluate(snapshot)
}
