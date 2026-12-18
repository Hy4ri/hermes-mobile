package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.ws.EventParser
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.contract.GoalSnapshot
import com.m57.hermescontrol.data.ws.contract.LoopSnapshot
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionControlAction
import com.m57.hermescontrol.data.ws.contract.SessionControlArgs
import com.m57.hermescontrol.data.ws.contract.SessionControlDispatch
import com.m57.hermescontrol.data.ws.contract.SessionControlParams
import com.m57.hermescontrol.data.ws.contract.SessionControlReadParams
import com.m57.hermescontrol.data.ws.contract.SessionControlReadResult
import com.m57.hermescontrol.data.ws.contract.SessionControlResult
import com.m57.hermescontrol.data.ws.contract.SessionControlSnapshot
import com.m57.hermescontrol.data.ws.contract.TypedRpcCaller
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSessionControlDelegateTest {
    private class FakeRpcCaller(
        private val handler: suspend (RpcMethod<*, *>, Any?) -> Any,
    ) : TypedRpcCaller {
        val calls = mutableListOf<Pair<String, Any?>>()

        @Suppress("UNCHECKED_CAST")
        override suspend fun <P, R> call(
            method: RpcMethod<P, R>,
            params: P,
        ): R {
            calls += method.name to params
            return handler(method, params) as R
        }
    }

    private fun sampleSnapshot(
        goalStatus: String = "active",
        revision: String = "rev-1",
    ) = SessionControlSnapshot(
        goal =
            GoalSnapshot(
                title = "Ship #1247",
                status = goalStatus,
                turnsUsed = 2,
                maxTurns = 10,
            ),
        revision = revision,
        updatedAt = 100.0,
    )

    @Test
    fun livePushWinsOverStaleInFlightRead() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val gate = CompletableDeferred<SessionControlReadResult>()
            val caller =
                FakeRpcCaller { method, _ ->
                    check(method.name == RpcMethods.SESSION_CONTROL_READ.name)
                    gate.await()
                }
            val delegate =
                ChatSessionControlDelegate(
                    scope = scope,
                    ioDispatcher = dispatcher,
                    runtimeSessionId = { "s1" },
                    rpcCaller = caller,
                )

            delegate.hydrate(background = false)
            advanceUntilIdle()
            assertTrue(delegate.state.value.isLoading)

            val pushed = sampleSnapshot(goalStatus = "paused", revision = "rev-2")
            delegate.applyUpdate(pushed)
            assertEquals(
                "paused",
                delegate.state.value.snapshot
                    ?.goal
                    ?.status,
            )

            // Late read response with older state must not overwrite the push.
            gate.complete(SessionControlReadResult(control = sampleSnapshot(goalStatus = "active", revision = "rev-1")))
            advanceUntilIdle()
            assertEquals(
                "paused",
                delegate.state.value.snapshot
                    ?.goal
                    ?.status,
            )
            assertFalse(delegate.state.value.isLoading)
        }

    @Test
    fun resetFencesInFlightHydrationFromOldSession() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val gate = CompletableDeferred<SessionControlReadResult>()
            val caller = FakeRpcCaller { _, _ -> gate.await() }
            var currentSid: String? = "s1"
            val delegate =
                ChatSessionControlDelegate(
                    scope = scope,
                    ioDispatcher = dispatcher,
                    runtimeSessionId = { currentSid },
                    rpcCaller = caller,
                )

            delegate.hydrate(background = false)
            advanceUntilIdle()

            currentSid = "s2"
            delegate.reset()
            gate.complete(SessionControlReadResult(control = sampleSnapshot()))
            advanceUntilIdle()

            assertNull(delegate.state.value.snapshot)
            assertFalse(delegate.state.value.isLoading)
        }

    @Test
    fun methodNotFoundLatchesUnsupportedQuietly() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val caller =
                FakeRpcCaller { _, _ ->
                    throw HermesWsClient.HermesRpcException("Method not found", -32601)
                }
            val delegate =
                ChatSessionControlDelegate(
                    scope = scope,
                    ioDispatcher = dispatcher,
                    runtimeSessionId = { "s1" },
                    rpcCaller = caller,
                )

            delegate.hydrate(background = true)
            advanceUntilIdle()

            assertTrue(delegate.state.value.unsupported)
            assertNull(delegate.state.value.error)

            // Subsequent background refresh skips probing while latched.
            delegate.refreshAfterTurn()
            advanceUntilIdle()
            assertEquals(1, caller.calls.size)
        }

    @Test
    fun runActionPreventsDuplicateInFlightAndAppliesReturnedSnapshot() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val gate = CompletableDeferred<SessionControlResult>()
            val caller = FakeRpcCaller { _, _ -> gate.await() }
            val delegate =
                ChatSessionControlDelegate(
                    scope = scope,
                    ioDispatcher = dispatcher,
                    runtimeSessionId = { "s1" },
                    rpcCaller = caller,
                )
            delegate.applyUpdate(sampleSnapshot(goalStatus = "active"))

            delegate.runAction(SessionControlAction.GOAL_PAUSE)
            // Second tap while in flight is ignored.
            delegate.runAction(SessionControlAction.GOAL_CLEAR)
            advanceUntilIdle()

            assertEquals(1, caller.calls.size)
            assertEquals(SessionControlAction.GOAL_PAUSE, delegate.state.value.pendingAction)
            val sent = caller.calls.single().second as SessionControlParams
            assertEquals("s1", sent.sessionId)
            assertEquals(SessionControlAction.GOAL_PAUSE, sent.action)

            gate.complete(
                SessionControlResult(
                    control = sampleSnapshot(goalStatus = "paused", revision = "rev-2"),
                    dispatch = SessionControlDispatch(notice = "Goal paused"),
                ),
            )
            advanceUntilIdle()

            assertNull(delegate.state.value.pendingAction)
            assertEquals(
                "paused",
                delegate.state.value.snapshot
                    ?.goal
                    ?.status,
            )
            assertEquals("Goal paused", delegate.state.value.notice)
        }

    @Test
    fun runActionFailurePreservesExistingSnapshotAndSurfacesError() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val scope = TestScope(dispatcher)
            val caller =
                FakeRpcCaller { _, _ ->
                    throw HermesWsClient.HermesRpcException("Session is busy", 4004)
                }
            val delegate =
                ChatSessionControlDelegate(
                    scope = scope,
                    ioDispatcher = dispatcher,
                    runtimeSessionId = { "s1" },
                    rpcCaller = caller,
                )
            delegate.applyUpdate(sampleSnapshot(goalStatus = "active"))

            delegate.runAction(
                SessionControlAction.SUBGOAL_ADD,
                SessionControlArgs(text = "Check CI"),
            )
            advanceUntilIdle()

            assertNull(delegate.state.value.pendingAction)
            assertEquals(
                "active",
                delegate.state.value.snapshot
                    ?.goal
                    ?.status,
            )
            assertTrue(
                delegate.state.value.error
                    ?.contains("Session is busy") == true,
            )
        }

    @Test
    fun eventParserParsesSessionControlUpdateWithBarrierAndRejectsMalformed() {
        val valid =
            EventParser.parseParams(
                params =
                    mapOf(
                        "type" to "session.control.update",
                        "session_id" to "s-live",
                        "payload" to
                            mapOf(
                                "control" to
                                    mapOf(
                                        "revision" to "r9",
                                        "updated_at" to 1234.5,
                                        "goal" to
                                            mapOf(
                                                "title" to "Fix parity",
                                                "status" to "waiting",
                                                "turns_used" to 3,
                                                "max_turns" to 12,
                                                "subgoals" to listOf("Wire RPC", "Add sheet"),
                                                "wait_barrier" to
                                                    mapOf(
                                                        "type" to "pid",
                                                        "target" to 9001,
                                                        "reason" to "Build running",
                                                    ),
                                            ),
                                        "loop" to
                                            mapOf(
                                                "prompt" to "Watch CI",
                                                "status" to "paused",
                                                "ticks_fired" to 4,
                                                "max_ticks" to 10,
                                                "deferred_by_goal" to true,
                                            ),
                                        "heartbeat" to null,
                                    ),
                            ),
                    ),
            )

        assertTrue(valid is WsEvent.SessionControlUpdated)
        val event = valid as WsEvent.SessionControlUpdated
        assertEquals("s-live", event.sessionId)
        assertEquals("r9", event.control.revision)
        assertEquals("Fix parity", event.control.goal?.title)
        assertEquals(
            "9001",
            event.control.goal
                ?.waitBarrier
                ?.targetLabel,
        )
        assertEquals(
            "pid",
            event.control.goal
                ?.waitBarrier
                ?.type,
        )
        assertEquals(listOf("Wire RPC", "Add sheet"), event.control.goal?.subgoals)
        assertEquals(
            LoopSnapshot(prompt = "Watch CI", status = "paused", ticksFired = 4, maxTicks = 10, deferredByGoal = true),
            event.control.loop,
        )

        val malformed =
            EventParser.parseParams(
                params =
                    mapOf(
                        "type" to "session.control.update",
                        "session_id" to "s-live",
                        "payload" to mapOf("control" to "not-an-object"),
                    ),
                rawJson = "{\"raw\":true}",
            )
        assertTrue(malformed is WsEvent.Unknown)
    }
}
