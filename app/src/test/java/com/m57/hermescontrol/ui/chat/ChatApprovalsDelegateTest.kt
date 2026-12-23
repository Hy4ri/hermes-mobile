package com.m57.hermescontrol.ui.chat

import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.data.ws.WsEvent
import com.m57.hermescontrol.data.ws.WsMethods
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.TypedRpcSender
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatApprovalsDelegateTest {
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)
    private val uiState = MutableStateFlow(ChatUiState(currentSessionId = "storage-session-1"))
    private var runtimeId: String? = null
    private val sentMethods = mutableListOf<String>()
    private val sentParams = mutableListOf<JsonObject>()
    private val trackedRequests = mutableListOf<Pair<String, String>>()
    private val systemMessages = mutableListOf<String>()

    private val delegate =
        ChatApprovalsDelegate(
            scope = testScope,
            ioDispatcher = testDispatcher,
            uiState = uiState,
            runtimeSessionId = { runtimeId },
            rpc =
                object : TypedRpcSender {
                    override fun <P> send(
                        method: RpcMethod<P, *>,
                        params: P,
                        onSent: ((String) -> Unit)?,
                    ): String {
                        sentMethods.add(method.name)
                        sentParams.add(
                            OkHttpProvider.json.encodeToJsonElement(method.params, params) as JsonObject,
                        )
                        val id = "req-id-${sentMethods.size}"
                        onSent?.invoke(id)
                        return id
                    }
                },
            trackRequest = { id, method -> trackedRequests.add(id to method) },
            addSystemMessage = { text -> systemMessages.add(text) },
        )

    @Test
    fun parseApprovalMap_honorsSmartDeniedAndChoicePermutations() {
        val denied =
            parseApprovalMap(
                mapOf("smart_denied" to true),
                sessionId = "s1",
            )!!
        assertEquals(listOf("once", "deny"), denied.choices)

        val full =
            parseApprovalMap(
                mapOf("allow_session" to true, "allow_permanent" to true),
                sessionId = "s1",
            )!!
        assertEquals(listOf("once", "session", "always", "deny"), full.choices)

        val noAlways =
            parseApprovalMap(
                mapOf("allow_session" to true, "allow_permanent" to false),
                sessionId = "s1",
            )!!
        assertEquals(listOf("once", "session", "deny"), noAlways.choices)

        val explicit =
            parseApprovalMap(
                mapOf("choices" to listOf("custom", "deny")),
                sessionId = "s1",
            )!!
        assertEquals(listOf("custom", "deny"), explicit.choices)
    }

    @Test
    fun canonicalApprovalPromptMapAndRespondResultAreHandled() =
        testScope.runTest {
            val canonicalPrompt =
                mapOf(
                    "kind" to "approval",
                    "prompt_id" to "prompt-canonical-1",
                    "execution_generation" to 2,
                    "command" to "rm -rf /tmp/test",
                    "description" to "delete in root path",
                    "choices" to listOf("once", "deny"),
                )
            val parsed = parseApprovalMap(canonicalPrompt, sessionId = "local-1")
            assertNotNull(parsed)
            assertEquals("prompt-canonical-1", parsed!!.requestId)
            assertEquals("rm -rf /tmp/test", parsed.command)

            delegate.maybeSurfacePendingApproval(canonicalPrompt, "local-1")
            delegate.maybeSurfacePendingApproval(canonicalPrompt, "local-1")
            advanceUntilIdle()
            assertEquals(1, uiState.value.messages.count { it.approvalInfo?.requestId == "prompt-canonical-1" })

            delegate.handleApprovalRespondResult(mapOf("status" to "resolved", "prompt_id" to "prompt-canonical-1"))
            assertEquals(listOf("Approval submitted"), systemMessages)
        }

    @Test
    fun handleApprovalRequest_appendsSystemMessageAndSendsAckWithPreferredRuntimeId() =
        testScope.runTest {
            runtimeId = "runtime-session-xyz"
            val event =
                WsEvent.ApprovalRequest(
                    command = "git status",
                    description = "inspect working tree",
                    patternKeys = null,
                    sessionId = "event-session",
                    requestId = "req-123",
                )

            delegate.handleApprovalRequest(event)
            advanceUntilIdle()

            val lastMsg = uiState.value.messages.last()
            assertEquals(MessageRole.SYSTEM, lastMsg.role)
            assertEquals("**Approval Required**\ninspect working tree", lastMsg.content)
            assertEquals("req-123", lastMsg.approvalInfo?.requestId)
            assertFalse(uiState.value.isAgentTyping)

            assertEquals(listOf(WsMethods.APPROVAL_RECEIVED), sentMethods)
            assertEquals(JsonPrimitive("runtime-session-xyz"), sentParams.first()["session_id"])
            assertEquals(JsonPrimitive("req-123"), sentParams.first()["request_id"])
        }

    @Test
    fun respondToApproval_clearsButtonsImmediatelyAndSendsChoiceOnce() =
        testScope.runTest {
            runtimeId = "runtime-session-xyz"
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = "ls",
                    description = null,
                    patternKeys = null,
                    sessionId = null,
                    requestId = "req-999",
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()

            delegate.respondToApproval("approve")
            val messageBeforeIdle = uiState.value.messages.last()
            assertNull(messageBeforeIdle.approvalInfo)

            advanceUntilIdle()
            assertEquals(listOf(WsMethods.APPROVAL_RESPOND, WsMethods.APPROVAL_PENDING), sentMethods)
            assertEquals(JsonPrimitive("once"), sentParams[0]["choice"])
            assertEquals(JsonPrimitive("req-999"), sentParams[0]["request_id"])
            assertEquals(JsonPrimitive(false), sentParams[0]["all"])
            assertEquals(JsonPrimitive("runtime-session-xyz"), sentParams[0]["session_id"])
            assertEquals(JsonPrimitive("runtime-session-xyz"), sentParams[1]["session_id"])
        }

    @Test
    fun maybeSurfacePendingApproval_dedupesExistingOnScreenRequestId() {
        delegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "ls",
                description = null,
                patternKeys = null,
                sessionId = null,
                requestId = "dup-1",
            ),
        )
        val initialCount = uiState.value.messages.size

        delegate.maybeSurfacePendingApproval(
            mapOf("command" to "ls", "request_id" to "dup-1"),
            sessionId = "s1",
        )
        assertEquals(initialCount, uiState.value.messages.size)

        delegate.maybeSurfacePendingApproval(
            mapOf("command" to "pwd", "request_id" to "new-2"),
            sessionId = "s1",
        )
        assertEquals(initialCount + 1, uiState.value.messages.size)
        assertEquals(
            "new-2",
            uiState.value.messages
                .last()
                .approvalInfo
                ?.requestId,
        )
    }

    @Test
    fun handleApprovalPendingResult_dropsMissingRequestId_andDedupesAlreadyShown() {
        val initialCount = uiState.value.messages.size

        // No request_id -> dropped entirely
        delegate.handleApprovalPendingResult(
            mapOf("approvals" to listOf(mapOf("command" to "rm -rf /"))),
        )
        assertEquals(initialCount, uiState.value.messages.size)

        // Valid request_id -> surfaced
        delegate.handleApprovalPendingResult(
            mapOf("approvals" to listOf(mapOf("command" to "git pull", "request_id" to "r-valid"))),
        )
        assertEquals(initialCount + 1, uiState.value.messages.size)
        assertEquals(
            "r-valid",
            uiState.value.messages
                .last()
                .approvalInfo
                ?.requestId,
        )

        // Duplicate request_id -> ignored
        delegate.handleApprovalPendingResult(
            mapOf("approvals" to listOf(mapOf("command" to "git pull", "request_id" to "r-valid"))),
        )
        assertEquals(initialCount + 1, uiState.value.messages.size)
    }

    @Test
    fun handleApprovalRespondResult_appendsDesktopParitySystemMessage() {
        delegate.handleApprovalRespondResult(mapOf("resolved" to 1))
        assertEquals(listOf("Approval submitted"), systemMessages)
    }

    @Test
    fun cancelServerRequest_matchesServerRequestIdOnly() {
        delegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "rm -rf /tmp/x",
                description = "dangerous",
                patternKeys = null,
                sessionId = "session-1",
                requestId = "approval-1",
                serverRequestId = "srq-approval-1",
            ),
        )

        delegate.cancelServerRequest("srq-other")
        assertNotNull(
            uiState.value.messages
                .last()
                .approvalInfo,
        )

        delegate.cancelServerRequest("srq-approval-1")
        assertNull(
            uiState.value.messages
                .last()
                .approvalInfo,
        )
    }

    @Test
    fun liveServerApproval_upgradesMatchingPendingApprovalWithoutDuplicating() {
        delegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "git status",
                description = "inspect",
                patternKeys = null,
                sessionId = "session-1",
                requestId = "approval-business-id",
            ),
        )
        delegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "git status",
                description = "inspect",
                patternKeys = null,
                sessionId = "session-1",
                requestId = "approval-business-id",
                serverRequestId = "srq-approval",
            ),
        )

        assertEquals(1, uiState.value.messages.size)
        assertEquals(
            "srq-approval",
            uiState.value.messages
                .single()
                .approvalInfo
                ?.serverRequestId,
        )
    }

    @Test
    fun serverApproval_usesChoiceAndAllResultPayload() {
        val responses = mutableListOf<Pair<String, JsonElement>>()
        val serverDelegate =
            ChatApprovalsDelegate(
                scope = testScope,
                ioDispatcher = testDispatcher,
                uiState = uiState,
                runtimeSessionId = { "session-1" },
                rpc =
                    object : TypedRpcSender {
                        override fun <P> send(
                            method: RpcMethod<P, *>,
                            params: P,
                            onSent: ((String) -> Unit)?,
                        ): String = error("new approval must not use legacy response")
                    },
                trackRequest = { _, _ -> },
                addSystemMessage = { },
                respondToServerRequest = { id, result -> responses += id to result },
            )
        serverDelegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "rm -rf /tmp/x",
                description = "dangerous",
                patternKeys = null,
                sessionId = "session-1",
                requestId = "approval-1",
                serverRequestId = "srq-approval",
            ),
        )

        serverDelegate.respondToApproval("approve")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("srq-approval", responses.single().first)
        assertEquals(
            "once",
            responses
                .single()
                .second.jsonObject["choice"]
                ?.jsonPrimitive
                ?.content,
        )
        assertEquals(
            "false",
            responses
                .single()
                .second.jsonObject["all"]
                ?.jsonPrimitive
                ?.content,
        )
    }

    @Test
    fun respondToApproval_withTargetRequestId_resolvesOnlyMatchingCardAndLeavesOthersIntact() =
        testScope.runTest {
            runtimeId = "runtime-session-multi"
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = "git status",
                    description = "card 1",
                    patternKeys = null,
                    sessionId = null,
                    requestId = "req-1",
                ),
            )
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = "git push",
                    description = "card 2",
                    patternKeys = null,
                    sessionId = null,
                    requestId = "req-2",
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()

            assertEquals(2, uiState.value.messages.size)
            assertNotNull(uiState.value.messages[0].approvalInfo)
            assertNotNull(uiState.value.messages[1].approvalInfo)

            // Resolve card 1 specifically
            delegate.respondToApproval("deny", targetRequestId = "req-1")

            // Card 1 buttons cleared; Card 2 remains pending
            assertNull(uiState.value.messages[0].approvalInfo)
            assertNotNull(uiState.value.messages[1].approvalInfo)
            assertEquals(
                "req-2",
                uiState.value.messages[1]
                    .approvalInfo
                    ?.requestId,
            )

            advanceUntilIdle()
            assertEquals(listOf(WsMethods.APPROVAL_RESPOND, WsMethods.APPROVAL_PENDING), sentMethods)
            assertEquals(JsonPrimitive("deny"), sentParams[0]["choice"])
            assertEquals(JsonPrimitive("req-1"), sentParams[0]["request_id"])
        }

    @Test
    fun respondToApproval_withUnknownRequestId_doesNotResolveAnyCard() =
        testScope.runTest {
            runtimeId = "runtime-session-unknown"
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = "pwd",
                    description = "card 1",
                    patternKeys = null,
                    sessionId = null,
                    requestId = "req-real",
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()

            delegate.respondToApproval("deny", targetRequestId = "req-nonexistent")
            advanceUntilIdle()

            // Real card was untouched
            assertNotNull(
                uiState.value.messages
                    .single()
                    .approvalInfo,
            )
            assertTrue(sentMethods.isEmpty())
        }

    @Test
    fun respondToApproval_withServerRequestIdTarget_resolvesMatchingServerRequest() {
        val responses = mutableListOf<Pair<String, JsonElement>>()
        val serverDelegate =
            ChatApprovalsDelegate(
                scope = testScope,
                ioDispatcher = testDispatcher,
                uiState = uiState,
                runtimeSessionId = { "session-1" },
                rpc =
                    object : TypedRpcSender {
                        override fun <P> send(
                            method: RpcMethod<P, *>,
                            params: P,
                            onSent: ((String) -> Unit)?,
                        ): String = error("new approval must not use legacy response")
                    },
                trackRequest = { _, _ -> },
                addSystemMessage = { },
                respondToServerRequest = { id, result -> responses += id to result },
            )

        serverDelegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "ls",
                description = "card 1",
                patternKeys = null,
                sessionId = "session-1",
                requestId = "app-1",
                serverRequestId = "srq-1",
            ),
        )
        serverDelegate.handleApprovalRequest(
            WsEvent.ApprovalRequest(
                command = "rm",
                description = "card 2",
                patternKeys = null,
                sessionId = "session-1",
                requestId = "app-2",
                serverRequestId = "srq-2",
            ),
        )

        serverDelegate.respondToApproval("deny", targetRequestId = "srq-1")
        testDispatcher.scheduler.advanceUntilIdle()

        val messages = uiState.value.messages
        assertEquals(2, messages.size)
        assertNull(messages[0].approvalInfo)
        assertNotNull(messages[1].approvalInfo)
        assertEquals("srq-2", messages[1].approvalInfo?.serverRequestId)

        assertEquals(1, responses.size)
        assertEquals("srq-1", responses.single().first)
        assertEquals(
            "deny",
            responses
                .single()
                .second.jsonObject["choice"]
                ?.jsonPrimitive
                ?.content,
        )
    }

    @Test
    fun handleApprovalPendingResult_skipsMalformedSandboxEntryAndKeepsKindFields() =
        testScope.runTest {
            delegate.handleApprovalPendingResult(
                mapOf(
                    "approvals" to
                        listOf(
                            mapOf("request_id" to "bad", "kind" to "access"),
                            mapOf(
                                "request_id" to "good",
                                "kind" to "network",
                                "host" to "example.com",
                                "label" to "Example",
                                "risk" to "Reaches the internet",
                            ),
                        ),
                ),
            )
            advanceUntilIdle()

            val info =
                uiState.value.messages
                    .single()
                    .approvalInfo!!
            assertEquals("good", info.requestId)
            assertEquals(com.m57.hermescontrol.data.ws.ApprovalKind.NETWORK, info.kind)
            assertEquals("example.com", info.host)
            assertEquals("Reaches the internet", info.risk)
            // Only the valid entry is acknowledged.
            assertEquals(listOf(WsMethods.APPROVAL_RECEIVED), sentMethods)
            assertEquals(JsonPrimitive("good"), sentParams.first()["request_id"])
        }

    @Test
    fun respondToApproval_denyOnSandboxCardSendsReason_commandCardIgnoresIt() =
        testScope.runTest {
            runtimeId = "rt"
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = null,
                    description = null,
                    patternKeys = null,
                    sessionId = "rt",
                    requestId = "folder-1",
                    kind = com.m57.hermescontrol.data.ws.ApprovalKind.ACCESS,
                    path = "/data",
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()

            delegate.respondToApproval("deny", "folder-1", reason = "  not now ")
            advanceUntilIdle()

            assertEquals(WsMethods.APPROVAL_RESPOND, sentMethods.first())
            assertEquals(JsonPrimitive("not now"), sentParams.first()["reason"])

            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest("ls", null, null, "rt", requestId = "cmd-1"),
            )
            advanceUntilIdle()
            sentParams.clear()
            delegate.respondToApproval("deny", "cmd-1", reason = "x")
            advanceUntilIdle()
            assertNull(sentParams.first()["reason"])
        }

    @Test
    fun parseApprovalMap_parsesMetadataAndDropsIncompleteOptionalBlocks() {
        val parsed =
            parseApprovalMap(
                mapOf(
                    "command" to "rm -rf /tmp/x",
                    "runs_on" to "docker",
                    "why" to "Recursive delete",
                    "boundary" to
                        mapOf(
                            "host" to "tool_host",
                            "availability" to "verified",
                            "mounts" to mapOf("scope" to "listed", "source" to "verified", "paths" to listOf("/work")),
                            "network" to mapOf("policy" to "off", "source" to "verified"),
                        ),
                    "effect" to
                        mapOf(
                            "action" to "delete",
                            "recipients" to listOf("team@example.com"),
                            "reversible" to false,
                        ),
                    "rule_proposal" to
                        mapOf(
                            "kind" to "command_patterns",
                            "scope" to "profile",
                            "pattern_keys" to listOf("rm_rf"),
                        ),
                ),
                sessionId = "s1",
            )!!
        assertEquals("docker", parsed.runsOn)
        assertEquals("Recursive delete", parsed.why)
        assertEquals("listed", parsed.boundary?.mounts?.scope)
        assertEquals("off", parsed.boundary?.network?.policy)
        assertEquals("delete", parsed.effect?.action)
        assertEquals(false, parsed.effect?.reversible)
        assertEquals(listOf("rm_rf"), parsed.ruleProposal?.patternKeys)

        val incomplete =
            parseApprovalMap(
                mapOf(
                    "command" to "ls",
                    "boundary" to mapOf("host" to "tool_host"),
                    "rule_proposal" to
                        mapOf(
                            "kind" to "command_patterns",
                            "scope" to "profile",
                            "pattern_keys" to emptyList<String>(),
                        ),
                ),
                sessionId = "s1",
            )!!
        assertNull(incomplete.boundary)
        assertNull(incomplete.ruleProposal)
    }

    @Test
    fun cancelServerRequest_preservesExpiredCardWithRuleProposalAndSavesRuleOnly() =
        testScope.runTest {
            val proposal =
                com.m57.hermescontrol.data.ws.RuleProposal(
                    kind = "command_patterns",
                    scope = "profile",
                    patternKeys = listOf("git_push"),
                )
            val calledMethods = mutableListOf<String>()
            val saveDelegate =
                ChatApprovalsDelegate(
                    scope = testScope,
                    ioDispatcher = testDispatcher,
                    uiState = uiState,
                    runtimeSessionId = { "rt" },
                    rpc =
                        object : TypedRpcSender {
                            override fun <P> send(
                                method: RpcMethod<P, *>,
                                params: P,
                                onSent: ((String) -> Unit)?,
                            ): String {
                                calledMethods.add(method.name)
                                return "id-1"
                            }
                        },
                    trackRequest = { _, _ -> },
                    addSystemMessage = { systemMessages.add(it) },
                    rpcCaller =
                        object : com.m57.hermescontrol.data.ws.contract.TypedRpcCaller {
                            @Suppress("UNCHECKED_CAST")
                            override suspend fun <P, R> call(
                                method: RpcMethod<P, R>,
                                params: P,
                            ): R {
                                calledMethods.add(method.name)
                                return com.m57.hermescontrol.data.ws.contract.ApprovalSaveRuleResult(
                                    status = "saved",
                                    patternKeys = listOf("git_push"),
                                ) as R
                            }
                        },
                )

            saveDelegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = "git push",
                    description = null,
                    patternKeys = listOf("git_push"),
                    sessionId = "rt",
                    requestId = "exp-1",
                    ruleProposal = proposal,
                ),
            )
            saveDelegate.cancelServerRequest("exp-1")
            val expired =
                uiState.value.messages
                    .last()
                    .approvalInfo
            assertNotNull(expired)
            assertTrue(expired!!.expired)
            assertTrue(expired.choices.orEmpty().isEmpty())

            advanceUntilIdle()
            calledMethods.clear()
            saveDelegate.respondToApproval("save_rule", "exp-1", null)
            advanceUntilIdle()
            assertEquals(listOf(WsMethods.APPROVAL_SAVE_RULE), calledMethods)
            assertNull(
                uiState.value.messages
                    .last()
                    .approvalInfo,
            )
            assertTrue(systemMessages.last().contains("Saved approval rule"))
        }

    @Test
    fun respondToApproval_batchedScheduleIncludeSubsetAllAndDeny() =
        testScope.runTest {
            runtimeId = "rt-sched"
            val jobs =
                listOf(
                    com.m57.hermescontrol.data.ws
                        .ApprovalJob(index = 1, name = "Backup", summary = "daily 02:00"),
                    com.m57.hermescontrol.data.ws
                        .ApprovalJob(index = 2, name = "Digest", summary = "weekdays 09:00"),
                )

            // 1. Legacy approval.respond with subset include=[2]
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = null,
                    description = "Create 2 jobs",
                    patternKeys = null,
                    sessionId = "rt-sched",
                    requestId = "sched-1",
                    kind = com.m57.hermescontrol.data.ws.ApprovalKind.SCHEDULE,
                    jobs = jobs,
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()
            delegate.respondToApproval("once", "sched-1", include = listOf(2))
            advanceUntilIdle()
            val respondIdx = sentMethods.indexOf(WsMethods.APPROVAL_RESPOND)
            assertTrue(respondIdx >= 0)
            val subsetArray = sentParams[respondIdx]["include"] as? JsonArray
            assertNotNull(subsetArray)
            assertEquals(listOf(2), subsetArray!!.map { it.jsonPrimitive.content.toInt() })

            // 2. Legacy approval.respond with include=null omits include (absent = all)
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = null,
                    description = "Create 2 jobs",
                    patternKeys = null,
                    sessionId = "rt-sched",
                    requestId = "sched-2",
                    kind = com.m57.hermescontrol.data.ws.ApprovalKind.SCHEDULE,
                    jobs = jobs,
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()
            delegate.respondToApproval("once", "sched-2", include = null)
            advanceUntilIdle()
            val allIdx = sentMethods.indexOf(WsMethods.APPROVAL_RESPOND)
            assertTrue(allIdx >= 0)
            assertNull(sentParams[allIdx]["include"])

            // 3. Deny always omits include even when non-null list is passed
            delegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = null,
                    description = "Create 2 jobs",
                    patternKeys = null,
                    sessionId = "rt-sched",
                    requestId = "sched-3",
                    kind = com.m57.hermescontrol.data.ws.ApprovalKind.SCHEDULE,
                    jobs = jobs,
                ),
            )
            advanceUntilIdle()
            sentMethods.clear()
            sentParams.clear()
            delegate.respondToApproval("deny", "sched-3", include = listOf(1))
            advanceUntilIdle()
            val denyIdx = sentMethods.indexOf(WsMethods.APPROVAL_RESPOND)
            assertTrue(denyIdx >= 0)
            assertNull(sentParams[denyIdx]["include"])

            // 4. Canonical ServerRequest payload includes "include": [2]
            val serverReplies = mutableListOf<Pair<String, JsonElement>>()
            val srqDelegate =
                ChatApprovalsDelegate(
                    scope = testScope,
                    ioDispatcher = testDispatcher,
                    uiState = uiState,
                    runtimeSessionId = { "rt-sched" },
                    rpc =
                        object : TypedRpcSender {
                            override fun <P> send(
                                method: RpcMethod<P, *>,
                                params: P,
                                onSent: ((String) -> Unit)?,
                            ): String = "id-x"
                        },
                    trackRequest = { _, _ -> },
                    addSystemMessage = {},
                    respondToServerRequest = { id, payload -> serverReplies.add(id to payload) },
                )
            srqDelegate.handleApprovalRequest(
                WsEvent.ApprovalRequest(
                    command = null,
                    description = "Create 2 jobs",
                    patternKeys = null,
                    sessionId = "rt-sched",
                    requestId = "sched-4",
                    serverRequestId = "srq-sched-4",
                    kind = com.m57.hermescontrol.data.ws.ApprovalKind.SCHEDULE,
                    jobs = jobs,
                ),
            )
            srqDelegate.respondToApproval("once", "sched-4", include = listOf(2))
            advanceUntilIdle()
            assertEquals(1, serverReplies.size)
            assertEquals("srq-sched-4", serverReplies.first().first)
            val srqInclude =
                serverReplies
                    .first()
                    .second
                    .jsonObject["include"]
                    ?.jsonArray
                    ?.map { it.jsonPrimitive.content.toInt() }
            assertEquals(listOf(2), srqInclude)
        }
}
