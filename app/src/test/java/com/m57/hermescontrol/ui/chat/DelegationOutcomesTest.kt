package com.m57.hermescontrol.ui.chat

import android.util.Log
import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.data.model.FailedDelegation
import com.m57.hermescontrol.data.model.SubagentListItem
import com.m57.hermescontrol.data.model.SubagentListResponse
import com.m57.hermescontrol.data.ws.SubagentRepository
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.ui.chat.tool.ToolViewStatus
import com.m57.hermescontrol.ui.chat.tool.render.DelegateTaskRenderer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DelegationOutcomesTest {
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private val mockRepository = mockk<SubagentRepository>()

    @Before
    fun setup() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
    }

    @Test
    fun decodesSubagentListOutcomesAndTaskIndexFromWirePayload() {
        val wire =
            mapOf(
                "subagents" to
                    listOf(
                        mapOf(
                            "subagent_id" to "sub-1",
                            "delegation_id" to "del-42",
                            "task_index" to 1,
                            "status" to "running",
                            "goal" to "Audit parser",
                        ),
                    ),
                "delegations" to
                    listOf(
                        mapOf(
                            "delegation_id" to "del-41",
                            "task_index" to 0,
                            "status" to "failed",
                            "goal" to "Old task",
                            "error" to "timeout",
                        ),
                    ),
                "outcomes" to
                    listOf(
                        mapOf(
                            "delegation_id" to "del-42-1",
                            "task_index" to 0,
                            "status" to "ok",
                        ),
                        mapOf(
                            "delegation_id" to "del-42-2",
                            "task_index" to 1,
                            "status" to "cancelled",
                        ),
                    ),
            )

        val decoded = SubagentRepository.decode<SubagentListResponse>(wire)
        assertNotNull(decoded)
        assertEquals(1, decoded!!.subagents.single().taskIndex)
        assertEquals("del-42", decoded.subagents.single().delegationId)
        assertEquals(0, decoded.delegations.single().taskIndex)
        assertEquals(2, decoded.outcomes.size)
        assertEquals("del-42-1", decoded.outcomes[0].delegationId)
        assertEquals(0, decoded.outcomes[0].taskIndex)
        assertEquals("ok", decoded.outcomes[0].status)
    }

    @Test
    fun mergeDelegationOutcomesIgnoresNonTerminalNormalizesAndEvictsOldestWholeCalls() {
        val raw =
            listOf(
                DelegationOutcome("del-1", 0, "running"),
                DelegationOutcome("del-1", 1, "queued"),
                DelegationOutcome("del-1", 2, "dispatched"),
                DelegationOutcome("del-1", 3, ""),
                DelegationOutcome("del-1-1", 0, "ok"),
                DelegationOutcome("del-1-2", 1, "timeout"),
                DelegationOutcome("del-1-2", 2, "stopped"),
            )

        val merged = mergeDelegationOutcomes(emptyList(), raw)
        assertEquals(
            listOf(
                DelegationOutcome("del-1-1", 0, "completed"),
                DelegationOutcome("del-1-2", 1, "failed"),
                DelegationOutcome("del-1-2", 2, "cancelled"),
            ),
            merged,
        )

        // Create 35 calls of 20 tasks each (700 tasks total > 512, 35 calls > 32):
        // oldest whole calls must be evicted while newest calls remain intact as whole calls.
        val many =
            (1..35).flatMap { call ->
                (0 until 20).map { idx ->
                    DelegationOutcome("call-$call-${idx + 1}", idx, "ok")
                }
            }
        val bounded = mergeDelegationOutcomes(emptyList(), many)
        val retainedCalls = bounded.map { delegationCallKey(it.delegationId) }.distinct()
        assertEquals(MAX_DELEGATION_HISTORY_CALLS, retainedCalls.size)
        assertFalse("call-1" in retainedCalls)
        assertTrue("call-35" in retainedCalls)
        // Every retained call keeps all 20 of its tasks intact (no partial-call eviction).
        assertEquals(MAX_DELEGATION_HISTORY_CALLS * 20, bounded.size)
    }

    @Test
    fun hydrateSubagentsSettlesMatchingIndicatorsPreservesPushPrecedenceAndGuardsSessionScope() =
        testScope.runTest {
            var activeRuntime = "session-A"
            val uiState =
                MutableStateFlow(
                    ChatUiState(
                        currentSessionId = "session-A",
                        subagentIndicators =
                            listOf(
                                SubagentIndicator(
                                    type = "subagent.progress",
                                    goal = "Task 0",
                                    delegationId = "del-10",
                                    taskIndex = 0,
                                    status = "queued",
                                    subagentId = "sub-0",
                                    lastEventTimestamp = 100L,
                                ),
                                SubagentIndicator(
                                    type = "subagent.progress",
                                    goal = "Task 1 (newer push)",
                                    delegationId = "del-10",
                                    taskIndex = 1,
                                    status = "running",
                                    subagentId = "sub-1",
                                    lastEventTimestamp = Long.MAX_VALUE,
                                ),
                            ),
                    ),
                )
            val delegate =
                ChatSubagentsDelegate(
                    uiState = uiState,
                    scope = testScope,
                    ioDispatcher = testDispatcher,
                    runtimeSessionId = { activeRuntime },
                    subagentRepository = mockRepository,
                )

            coEvery { mockRepository.listSubagents("session-A") } returns
                SubagentListResponse(
                    subagents = emptyList(),
                    outcomes =
                        listOf(
                            DelegationOutcome("del-10-1", 0, "ok"),
                            DelegationOutcome("del-10-2", 1, "failed"),
                        ),
                )

            delegate.hydrateSubagents("session-A")
            advanceUntilIdle()

            val settled0 = uiState.value.subagentIndicators.first { it.subagentId == "sub-0" }
            assertEquals("completed", settled0.status)
            assertEquals("subagent.complete", settled0.type)
            assertTrue(settled0.isComplete)

            // Newer push event must not be overwritten by older snapshot outcome.
            val live1 = uiState.value.subagentIndicators.first { it.subagentId == "sub-1" }
            assertEquals("running", live1.status)
            assertTrue(live1.isRunning)

            assertEquals(2, uiState.value.delegationOutcomes.size)

            // Cross-session isolation: an in-flight response for session-A arriving after switching
            // to session-B must not leak outcomes or indicators into session-B.
            val deferred = CompletableDeferred<SubagentListResponse?>()
            coEvery { mockRepository.listSubagents("session-A") } coAnswers { deferred.await() }
            delegate.hydrateSubagents("session-A")
            activeRuntime = "session-B"
            uiState.value = ChatUiState(currentSessionId = "session-B")
            deferred.complete(
                SubagentListResponse(
                    subagents = listOf(SubagentListItem(subagentId = "sub-leak", status = "running", goal = "Leak")),
                    outcomes = listOf(DelegationOutcome("del-leak", 0, "ok")),
                ),
            )
            advanceUntilIdle()

            assertTrue(uiState.value.subagentIndicators.isEmpty())
            assertTrue(uiState.value.delegationOutcomes.isEmpty())
        }

    @Test
    fun subagentCompleteEventRecordsDelegationOutcomeOnState() {
        val state = ChatUiState(currentSessionId = "s1")
        val result =
            ChatWsEventReducer.reduce(
                state = state,
                streamingState = StreamingState(),
                event =
                    WsEvent.SubagentEvent(
                        type = "subagent.complete",
                        payload =
                            mapOf(
                                "subagent_id" to "sub-7",
                                "delegation_id" to "del-77-1",
                                "task_index" to 0,
                                "status" to "ok",
                                "goal" to "Check logs",
                            ),
                        sessionId = "s1",
                    ),
                currentSessionId = "s1",
            )

        assertEquals(
            "del-77-1",
            result.state.subagentIndicators
                .single()
                .delegationId,
        )
        assertEquals(
            listOf(DelegationOutcome("del-77-1", 0, "completed")),
            result.state.delegationOutcomes,
        )
    }

    @Test
    fun delegateTaskRendererSettlesDispatchedCardByExactDelegationIdAndTaskIndex() {
        val payload =
            """
            {
              "name": "delegate_task",
              "args": {
                "tasks": [
                  { "goal": "Audit auth" },
                  { "goal": "Audit billing" }
                ]
              },
              "result": {
                "status": "dispatched",
                "delegation_id": "del-42",
                "count": 2,
                "goals": ["Audit auth", "Audit billing"],
                "note": "Running in background"
              }
            }
            """.trimIndent()
        val baseView = parseToolOutput(payload, "delegate_task", isRunning = false)!!
        assertEquals("Dispatched 2 background tasks", baseView.title)

        // Outcomes for another call must never settle this card.
        val wrongCall =
            DelegateTaskRenderer.applyOutcomes(
                payload,
                baseView,
                listOf(
                    DelegationOutcome("del-99", 0, "completed"),
                    DelegationOutcome("del-99", 1, "completed"),
                ),
            )
        assertEquals("Dispatched 2 background tasks", wrongCall.title)

        // Exact delegation (including async split units) settles both rows cleanly.
        val settledDone =
            DelegateTaskRenderer.applyOutcomes(
                payload,
                baseView,
                listOf(
                    DelegationOutcome("del-42-1", 0, "completed"),
                    DelegationOutcome("del-42-2", 1, "completed"),
                ),
            )
        assertEquals("2 of 2 done", settledDone.title)
        assertTrue(settledDone.detail.contains("[x] Audit auth"))
        assertTrue(settledDone.detail.contains("[x] Audit billing"))
        assertFalse(settledDone.detail.contains("Running in background"))

        // Mixed failed + pending keeps note and sets WARNING status.
        val settledPartial =
            DelegateTaskRenderer.applyOutcomes(
                payload,
                baseView,
                listOf(DelegationOutcome("del-42-1", 0, "failed")),
            )
        assertEquals("0 of 2 done · 1 failed · 1 pending", settledPartial.title)
        assertEquals(ToolViewStatus.WARNING, settledPartial.status)
        assertTrue(settledPartial.detail.contains("[!] Audit auth"))
        assertTrue(settledPartial.detail.contains("[ ] Audit billing"))
        assertTrue(settledPartial.detail.contains("Running in background"))

        // Cancelled fan-out settles cleanly as cancelled.
        val settledCancelled =
            DelegateTaskRenderer.applyOutcomes(
                payload,
                baseView,
                listOf(
                    DelegationOutcome("del-42", 0, "cancelled"),
                    DelegationOutcome("del-42", 1, "interrupted"),
                ),
            )
        assertEquals("0 of 2 done · 2 cancelled", settledCancelled.title)
        assertTrue(settledCancelled.detail.contains("[-] Audit auth"))
        assertTrue(settledCancelled.detail.contains("[-] Audit billing"))

        // Stringified JSON result payloads also settle cleanly.
        val stringifiedPayload =
            """
            {
              "name": "delegate_task",
              "args": "{\"goal\":\"Check prod\"}",
              "result": "{\"status\":\"dispatched\",\"delegation_id\":\"del-str\",\"count\":1,\"goals\":[\"Check prod\"]}"
            }
            """.trimIndent()
        val stringifiedSettled =
            DelegateTaskRenderer.applyOutcomes(
                stringifiedPayload,
                baseView,
                listOf(DelegationOutcome("del-str-1", 0, "ok")),
            )
        assertEquals("1 of 1 done", stringifiedSettled.title)
        assertTrue(stringifiedSettled.detail.contains("[x] Check prod"))
    }

    @Test
    fun hydrateSubagentsFoldsFailedDelegationsIntoOutcomes() =
        testScope.runTest {
            val uiState =
                MutableStateFlow(
                    ChatUiState(
                        currentSessionId = "session-F",
                        subagentIndicators =
                            listOf(
                                SubagentIndicator(
                                    type = "subagent.progress",
                                    goal = "Broken task",
                                    delegationId = "del-fail-1",
                                    taskIndex = 0,
                                    status = "queued",
                                    subagentId = "sub-fail-0",
                                    lastEventTimestamp = 50L,
                                ),
                            ),
                    ),
                )
            val delegate =
                ChatSubagentsDelegate(
                    uiState = uiState,
                    scope = testScope,
                    ioDispatcher = testDispatcher,
                    runtimeSessionId = { "session-F" },
                    subagentRepository = mockRepository,
                )

            coEvery { mockRepository.listSubagents("session-F") } returns
                SubagentListResponse(
                    subagents = emptyList(),
                    delegations =
                        listOf(
                            FailedDelegation(
                                delegationId = "del-fail",
                                taskIndex = 0,
                                status = "failed",
                                goal = "Broken task",
                                error = "timeout",
                            ),
                        ),
                    outcomes = emptyList(),
                )

            delegate.hydrateSubagents("session-F")
            advanceUntilIdle()

            val indicator = uiState.value.subagentIndicators.single()
            assertEquals("failed", indicator.status)
            assertTrue(indicator.isFailed)
            assertEquals(
                listOf(DelegationOutcome("del-fail", 0, "failed")),
                uiState.value.delegationOutcomes,
            )
        }
}
