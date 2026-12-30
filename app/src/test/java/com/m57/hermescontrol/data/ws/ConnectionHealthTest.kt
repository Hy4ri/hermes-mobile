package com.m57.hermescontrol.data.ws

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionHealthTest {
    private class Fixture(
        val scope: CoroutineScope,
        var connected: Boolean = true,
        var pingDelayMs: Long = 100L,
        var pingShouldFail: Boolean = false,
        var pendingReplyState: Boolean = false,
        var initialTimeMs: Long = 100_000L,
        val clock: (() -> Long)? = null,
        val failAfterTimeout: Boolean = false,
    ) {
        var currentTimeMs: Long = initialTimeMs
        val pingCalls = mutableListOf<Long>()
        val cancelCalls = AtomicInteger(0)
        val logs = mutableListOf<String>()
        val debugLogs = mutableListOf<String>()

        val health: ConnectionHealth =
            ConnectionHealth(
                scope = scope,
                isConnected = { connected },
                pingRequest = { timeoutMs ->
                    pingCalls.add(timeoutMs)
                    if (pingShouldFail) {
                        if (failAfterTimeout) delay(timeoutMs)
                        throw IllegalStateException("Timed out after ${timeoutMs}ms")
                    }
                    if (pingDelayMs > 0) {
                        delay(pingDelayMs)
                        currentTimeMs += pingDelayMs
                    }
                },
                cancelSocket = {
                    cancelCalls.incrementAndGet()
                },
                pendingReply = { pendingReplyState },
                nowMs = { clock?.invoke() ?: currentTimeMs },
                log = { logs.add(it) },
                debugLog = { debugLogs.add(it) },
            )
    }

    @Test
    fun pingClockElapsedAndFlowUpdates() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingDelayMs = 120L,
                    initialTimeMs = 1_000L,
                )
            try {
                assertEquals(1_000L, fixture.currentTimeMs)
                val latency = fixture.health.ping(timeoutMs = 5000L)
                assertEquals(120L, latency)
                assertEquals(120L, fixture.health.lastLatencyMs.value)
                assertEquals(1_120L, fixture.health.lastPongTimestamp)
                assertEquals(listOf(5000L), fixture.pingCalls)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun pingFailureLeavesPreviousLatencyUntouched() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingDelayMs = 50L,
                    initialTimeMs = 5_000L,
                )
            try {
                val firstLatency = fixture.health.ping(timeoutMs = 5000L)
                assertEquals(50L, firstLatency)
                assertEquals(50L, fixture.health.lastLatencyMs.value)

                fixture.pingShouldFail = true
                try {
                    fixture.health.ping(timeoutMs = 2000L)
                    fail("Expected ping failure")
                } catch (expected: IllegalStateException) {
                    // Expected
                }

                // Previous latency state is preserved
                assertEquals(50L, fixture.health.lastLatencyMs.value)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun stopResetsLatencyToNull() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingDelayMs = 40L,
                )
            try {
                fixture.health.ping()
                assertEquals(40L, fixture.health.lastLatencyMs.value)

                fixture.health.stop()
                assertNull(fixture.health.lastLatencyMs.value)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun onInboundFrameUpdatesPongTimestamp() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    initialTimeMs = 10_000L,
                )
            try {
                assertEquals(0L, fixture.health.lastPongTimestamp)

                fixture.health.onInboundFrame()
                assertEquals(10_000L, fixture.health.lastPongTimestamp)

                fixture.currentTimeMs = 25_000L
                fixture.health.onInboundFrame()
                assertEquals(25_000L, fixture.health.lastPongTimestamp)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun slowLargeFrameSilenceDoesNotCancelSocket() =
        runTest {
            // Issue #1701: one large frame on a slow relay can leave ~45 s without a complete
            // inbound frame. The old 30 s limit cancelled a healthy socket here.
            val fixture = Fixture(scope = this, connected = true, initialTimeMs = 100_000L)
            try {
                fixture.health.onInboundFrame()
                fixture.health.forceHealthCheckForTest(45_000L)
                assertEquals(0, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun isHealthyStrictlyEnforcesStaleThreshold() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    connected = true,
                    initialTimeMs = 50_000L,
                )
            try {
                fixture.health.onInboundFrame()
                assertEquals(50_000L, fixture.health.lastPongTimestamp)

                val limit = ConnectionHealth.STALE_THRESHOLD_MS
                // now - lastPong < limit is healthy
                fixture.currentTimeMs = 50_000L + limit - 1
                assertTrue(fixture.health.isHealthy)

                // now - lastPong == limit is NOT healthy (< limit required)
                fixture.currentTimeMs = 50_000L + limit
                assertFalse(fixture.health.isHealthy)

                // now - lastPong > limit is NOT healthy
                fixture.currentTimeMs = 50_000L + limit + 1
                assertFalse(fixture.health.isHealthy)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun isHealthyDisconnectedGuard() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    connected = true,
                    initialTimeMs = 10_000L,
                )
            try {
                fixture.health.onInboundFrame()
                assertTrue(fixture.health.isHealthy)

                fixture.connected = false
                assertFalse(fixture.health.isHealthy)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun forceHealthCheckForTestWatchdogStrictThresholdCancelsSocket() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    connected = true,
                    initialTimeMs = 100_000L,
                )
            try {
                fixture.health.onInboundFrame()

                // At the stale threshold, no cancellation
                fixture.health.forceHealthCheckForTest(ConnectionHealth.STALE_THRESHOLD_MS)
                assertEquals(0, fixture.cancelCalls.get())

                // Past the stale threshold, cancels socket
                fixture.health.forceHealthCheckForTest(ConnectionHealth.STALE_THRESHOLD_MS + 1)
                assertEquals(1, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun periodicHeartbeatSkipsRecentInboundTrafficAndResumesAfterSilence() =
        runTest {
            val fixture =
                Fixture(scope = backgroundScope, pingDelayMs = 0L, clock = { testScheduler.currentTime })
            val interval = ConnectionHealth.HEARTBEAT_INTERVAL_MS
            fixture.health.start()
            runCurrent()
            repeat(3) {
                advanceTimeBy(interval - 1)
                fixture.health.onInboundFrame()
                fixture.health.onGatewayMessage()
                advanceTimeBy(1)
                runCurrent()
                assertTrue(fixture.pingCalls.isEmpty())
                assertNull(fixture.health.lastLatencyMs.value)
            }
            // A raw frame without a decoded RPC must not suppress the next ping.
            advanceTimeBy(interval - 1)
            fixture.health.onInboundFrame()
            assertTrue(fixture.pingCalls.isEmpty())
            runCurrent()
            assertEquals(listOf(ConnectionHealth.LIVENESS_PROBE_TIMEOUT_MS), fixture.pingCalls)
        }

    @Test
    fun stalledSocketAfterTrafficIsPingedOneIntervalLaterAndThenCancelled() =
        runTest {
            val fixture =
                Fixture(
                    scope = backgroundScope,
                    pingShouldFail = true,
                    clock = { testScheduler.currentTime },
                    failAfterTimeout = true,
                )
            val interval = ConnectionHealth.HEARTBEAT_INTERVAL_MS
            val attempt = interval + ConnectionHealth.LIVENESS_PROBE_TIMEOUT_MS
            fixture.health.start()
            runCurrent()
            // Traffic just after start must not push the first ping out to the second interval tick.
            advanceTimeBy(100L)
            fixture.health.onInboundFrame()
            fixture.health.onGatewayMessage()
            advanceTimeBy(interval)
            assertTrue(fixture.pingCalls.isEmpty())
            runCurrent()
            assertEquals(1, fixture.pingCalls.size)

            // Unanswered pings take the full timeout. The third ends exactly at the stale limit, which is allowed.
            advanceTimeBy(3 * attempt - interval)
            runCurrent()
            assertEquals(3, fixture.pingCalls.size)
            assertEquals(0, fixture.cancelCalls.get())

            advanceTimeBy(attempt)
            runCurrent()
            assertEquals(4, fixture.pingCalls.size)
            assertEquals(1, fixture.cancelCalls.get())
        }

    @Test
    fun steadyInboundTrafficStillGetsAPingEveryMinuteAndRetriesAFailedOne() =
        runTest {
            val fixture =
                Fixture(
                    scope = backgroundScope,
                    pingShouldFail = true,
                    clock = { testScheduler.currentTime },
                    failAfterTimeout = true,
                )
            fixture.health.start()
            runCurrent()

            fun receiveFor(durationMs: Long) =
                repeat((durationMs / 1_000L).toInt()) {
                    advanceTimeBy(1_000L)
                    fixture.health.onInboundFrame()
                    fixture.health.onGatewayMessage()
                    runCurrent()
                }

            // Events keep arriving, but the gateway never answers requests.
            receiveFor(ConnectionHealth.MAX_PING_GAP_MS - 1_000L)
            assertTrue(fixture.pingCalls.isEmpty())
            receiveFor(1_000L)
            assertEquals(1, fixture.pingCalls.size)
            receiveFor(ConnectionHealth.LIVENESS_PROBE_TIMEOUT_MS)
            assertEquals(1, fixture.logs.count { "Health check ping failed" in it })

            // The failed ping is retried on the next heartbeat instead of a minute later.
            fixture.pingShouldFail = false
            fixture.pingDelayMs = 0L
            receiveFor(ConnectionHealth.HEARTBEAT_INTERVAL_MS - 1_000L)
            assertEquals(1, fixture.pingCalls.size)
            receiveFor(1_000L)
            assertEquals(2, fixture.pingCalls.size)

            // Once a ping is answered, the next one is a minute away again.
            receiveFor(ConnectionHealth.MAX_PING_GAP_MS - 1_000L)
            assertEquals(2, fixture.pingCalls.size)
            receiveFor(1_000L)
            assertEquals(3, fixture.pingCalls.size)
            assertEquals(0, fixture.cancelCalls.get())
        }

    @Test
    fun reconnectStartsAFreshHeartbeatWindow() =
        runTest {
            val fixture =
                Fixture(scope = backgroundScope, pingDelayMs = 0L, clock = { testScheduler.currentTime })
            val interval = ConnectionHealth.HEARTBEAT_INTERVAL_MS
            fixture.health.start()
            runCurrent()
            advanceTimeBy(interval - 1_000L)
            fixture.health.onInboundFrame()
            fixture.health.onGatewayMessage()

            fixture.connected = false
            fixture.health.stop()
            advanceTimeBy(500L)
            fixture.connected = true
            fixture.health.start()
            runCurrent()

            // Neither the old connection's timer nor its traffic may set the new connection's schedule.
            // Steady traffic leaves only the one-minute limit, counted from the reconnect.
            repeat((ConnectionHealth.MAX_PING_GAP_MS / 1_000L).toInt()) {
                assertTrue(fixture.pingCalls.isEmpty())
                advanceTimeBy(1_000L)
                fixture.health.onInboundFrame()
                fixture.health.onGatewayMessage()
                runCurrent()
            }
            assertEquals(1, fixture.pingCalls.size)
        }

    @Test
    fun periodicHeartbeatCancelsSocketWhenStaleThresholdExceeded() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    connected = true,
                    pingShouldFail = true,
                    pingDelayMs = 0L,
                    initialTimeMs = 10_000L,
                )
            try {
                fixture.health.start()
                runCurrent()
                fixture.health.onInboundFrame()

                val interval = ConnectionHealth.HEARTBEAT_INTERVAL_MS
                val beatsWithinLimit = ConnectionHealth.STALE_THRESHOLD_MS / interval
                // Every heartbeat up to and including the stale threshold keeps the socket.
                repeat(beatsWithinLimit.toInt()) {
                    advanceTimeBy(interval)
                    fixture.currentTimeMs += interval
                    runCurrent()
                    assertEquals(0, fixture.cancelCalls.get())
                }

                // The next heartbeat past the threshold cancels the socket.
                fixture.currentTimeMs += 1L
                advanceTimeBy(interval)
                fixture.currentTimeMs += interval
                runCurrent()
                assertEquals(1, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun setLastLatencyForTestSetsFlowDirectly() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                )
            try {
                assertNull(fixture.health.lastLatencyMs.value)
                fixture.health.setLastLatencyForTest(75L)
                assertEquals(75L, fixture.health.lastLatencyMs.value)
                fixture.health.setLastLatencyForTest(null)
                assertNull(fixture.health.lastLatencyMs.value)
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnTransportChangeSuccess() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingDelayMs = 25L,
                )
            try {
                var customActionCalled = false
                fixture.health.probeLivenessOnTransportChange(
                    timeoutMs = 5000L,
                    onFailureAction = { customActionCalled = true },
                )
                runCurrent()

                assertEquals(listOf(5000L), fixture.pingCalls)
                assertFalse(customActionCalled)
                assertEquals(0, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnTransportChangeFailureInvokesCustomAction() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                )
            try {
                var customActionCalled = false
                fixture.health.probeLivenessOnTransportChange(
                    timeoutMs = 4000L,
                    onFailureAction = { customActionCalled = true },
                )
                runCurrent()

                assertEquals(listOf(4000L), fixture.pingCalls)
                assertTrue(customActionCalled)
                assertEquals(0, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnTransportChangeFailureInvokesDefaultCancelSocket() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                )
            try {
                fixture.health.probeLivenessOnTransportChange(
                    timeoutMs = 5000L,
                )
                runCurrent()

                assertEquals(listOf(5000L), fixture.pingCalls)
                assertEquals(1, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnWakeIdleCancelsImmediatelyOnFailure() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                    pendingReplyState = false,
                )
            try {
                fixture.health.probeLivenessOnWake(deferredOnce = false)
                runCurrent()

                assertEquals(listOf(5000L), fixture.pingCalls)
                assertEquals(1, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnWakePendingReplyFirstFailureDefers3000MsAndRetriesOnce() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                    pendingReplyState = true,
                )
            try {
                fixture.health.probeLivenessOnWake(deferredOnce = false)
                runCurrent()

                // First probe fails, but because pendingReply=true, it does not cancel immediately.
                // It schedules a deferred retry after 3000ms.
                assertEquals(1, fixture.pingCalls.size)
                assertEquals(0, fixture.cancelCalls.get())

                // Advance before 3000ms
                advanceTimeBy(2999L)
                runCurrent()
                assertEquals(1, fixture.pingCalls.size)
                assertEquals(0, fixture.cancelCalls.get())

                // Advance to 3000ms - second ping is executed
                advanceTimeBy(1L)
                runCurrent()
                assertEquals(2, fixture.pingCalls.size)
                // Second probe fails, now it cancels
                assertEquals(1, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnWakePendingReplySecondProbeSucceedsLeavesSocketOpen() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                    pendingReplyState = true,
                    pingDelayMs = 10L,
                )
            try {
                fixture.health.probeLivenessOnWake(deferredOnce = false)
                runCurrent()

                // First attempt failed, pending deferred retry in 3000ms
                assertEquals(1, fixture.pingCalls.size)
                assertEquals(0, fixture.cancelCalls.get())

                // Before retry fires, recovery occurs: pings now succeed
                fixture.pingShouldFail = false

                advanceTimeBy(3000L)
                runCurrent()

                assertEquals(2, fixture.pingCalls.size)
                assertEquals(0, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun cancelForegroundProbeCancelsPendingProbe() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                    pendingReplyState = true,
                )
            try {
                fixture.health.probeLivenessOnWake(deferredOnce = false)
                runCurrent()

                assertEquals(1, fixture.pingCalls.size)
                assertEquals(0, fixture.cancelCalls.get())

                // Cancel the scheduled retry
                fixture.health.cancelForegroundProbe()

                advanceTimeBy(5000L)
                runCurrent()

                // No second probe should have been made, no cancellation
                assertEquals(1, fixture.pingCalls.size)
                assertEquals(0, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnTransportChangeSuccessLogsAtDebugLevelWithoutWarning() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingDelayMs = 25L,
                )
            try {
                fixture.health.probeLivenessOnTransportChange(timeoutMs = 5000L)
                runCurrent()
                advanceTimeBy(25L)
                runCurrent()

                assertEquals(listOf(5000L), fixture.pingCalls)
                assertEquals(
                    listOf(
                        "Network transport changed — probing WebSocket liveness",
                        "WebSocket liveness probe succeeded on new transport",
                    ),
                    fixture.debugLogs,
                )
                assertTrue(fixture.logs.isEmpty())
                assertEquals(0, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }

    @Test
    fun probeLivenessOnTransportChangeFailureLogsDebugAndWarningAndCancelsSocket() =
        runTest {
            val fixture =
                Fixture(
                    scope = this,
                    pingShouldFail = true,
                )
            try {
                fixture.health.probeLivenessOnTransportChange(timeoutMs = 5000L)
                runCurrent()

                assertEquals(listOf(5000L), fixture.pingCalls)
                assertEquals(
                    listOf("Network transport changed — probing WebSocket liveness"),
                    fixture.debugLogs,
                )
                assertEquals(
                    listOf("Transport change liveness probe failed — cancelling socket"),
                    fixture.logs,
                )
                assertEquals(1, fixture.cancelCalls.get())
            } finally {
                fixture.health.stop()
            }
        }
}
