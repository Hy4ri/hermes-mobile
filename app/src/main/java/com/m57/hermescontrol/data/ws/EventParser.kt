package com.m57.hermescontrol.data.ws

import android.util.Log
import com.m57.hermescontrol.data.model.parseMessageReactions
import com.m57.hermescontrol.data.ws.contract.SessionControlParser
import com.m57.hermescontrol.ui.chat.extractTodosFromMap
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Converts raw [JsonRpcResponse] objects into typed [WsEvent] instances.
 *
 * The Hermes TUI gateway sends events as JSON-RPC **notifications** (no `id`
 * field). The `method` is always `"event"` and the event type lives in
 * `params.type`. The event payload is in `params.payload`.
 *
 * Regular RPC responses have an `id` and either a `result` or `error`.
 */
object EventParser {
    private const val TAG = "EventParser"

    fun parse(
        response: JsonRpcResponse,
        rawJson: String = "",
    ): WsEvent {
        // JSON-RPC is peer-to-peer: an inbound frame with both `id` and `method`
        // is a request from the gateway, not a response to one of our calls.
        val id = response.id
        if (response.method != null && id != null) {
            @Suppress("UNCHECKED_CAST")
            val requestParams = response.params?.toAny() as? Map<String, Any?> ?: emptyMap()
            return WsEvent.ServerRequest(id, response.method, requestParams)
        }

        // A response has no method and carries a result or error member.
        if (response.method == null && id != null && (response.result != null || response.error != null)) {
            return if (response.error != null) {
                WsEvent.RpcError(id, response.error)
            } else {
                WsEvent.RpcResult(id, response.result?.toAny())
            }
        }

        // ── Notification / event (no id, has method) ─────────────────────
        val jsonParams = response.params ?: return WsEvent.Unknown(rawJson)
        // Issue #1163: token events need only scalar lookups, never recursive map/list copies.
        val eventType = jsonParams["type"].eventStringOrNull()
        if (eventType == "message.token" || eventType == "message.delta" ||
            eventType == "thinking.delta" || eventType == "reasoning.delta"
        ) {
            val sessionId = jsonParams.eventSessionId()
            val payload = jsonParams["payload"] as? JsonObject
            val token = payload?.get("text").eventStringOrNull() ?: ""
            return when (eventType) {
                "thinking.delta" -> {
                    WsEvent.ThinkingDelta(token, sessionId)
                }

                "reasoning.delta" -> {
                    WsEvent.ReasoningDelta(token, sessionId)
                }

                else -> {
                    val stamp =
                        payload?.let {
                            segmentStampOf(it["turn_id"].scalar(), it["segment"].scalar(), it["offset"].scalar())
                        }
                    WsEvent.MessageToken(token, sessionId, stamp)
                }
            }
        }
        @Suppress("UNCHECKED_CAST")
        val params = jsonParams.toAny() as Map<String, Any?>
        return parseParams(params, rawJson)
    }

    private fun JsonElement?.scalar(): Any? = (this as? JsonPrimitive)?.toAny()

    /**
     * Parses an event object (bare params map containing `type`, `session_id`, `seq`, `payload`).
     * Used both for live notifications and for event lists returned by `session.events.since`.
     */
    fun parseParams(
        params: Map<String, Any?>,
        rawJson: String = "",
    ): WsEvent {
        val eventType = params["type"] as? String ?: return WsEvent.Unknown(rawJson)

        @Suppress("UNCHECKED_CAST")
        val payload = params["payload"] as? Map<String, Any?>

        // B7 (Jun 21 2026, kanban t_240): extract session_id from params first, fallback to payload
        val sessionId = params["session_id"] as? String ?: payload?.get("session_id") as? String

        return when (eventType) {
            "connection.request", "connection.update" -> {
                val snapshot = payload?.let { ConnectionOperationParser.parse(it, sessionId) }
                // Operation payloads may carry credential defaults and OAuth URLs.
                // Never retain the raw frame when a malformed operation degrades to Unknown.
                if (snapshot == null) {
                    WsEvent.Unknown("")
                } else if (eventType == "connection.request") {
                    WsEvent.ConnectionRequest(snapshot)
                } else {
                    WsEvent.ConnectionUpdate(snapshot)
                }
            }

            "gateway.ready" -> {
                WsEvent.GatewayReady(payload)
            }

            "session.info" -> {
                WsEvent.SessionInfo(payload, sessionId)
            }

            "message.start" -> {
                val userAttachmentRefs =
                    (payload?.get("user_attachment_refs") as? List<*>)
                        ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
                        .orEmpty()
                WsEvent.MessageStart(
                    sessionId = sessionId,
                    turnId = turnIdOf(payload?.get("turn_id")),
                    userText = payload?.get("user_text") as? String,
                    userAttachmentRefs = userAttachmentRefs,
                    userSubmissionId =
                        (payload?.get("user_submission_id") as? String)
                            ?.trim()
                            ?.takeIf(String::isNotEmpty),
                    userPromptDeferred = payload?.get("user_prompt_deferred") == true,
                    userPromptBatch = payload?.get("user_prompt_batch") == true,
                    displayKind =
                        (payload?.get("display_kind") as? String)
                            ?.trim()
                            ?.takeIf(String::isNotEmpty),
                    displayText = (payload?.get("display_text") as? String)?.takeIf(String::isNotBlank),
                    notificationCategory =
                        (payload?.get("notification_category") as? String)
                            ?.trim()
                            ?.takeIf(String::isNotEmpty),
                    text = payload?.get("text") as? String,
                    admissionId =
                        ((payload?.get("admission_id") as? String) ?: (params["admission_id"] as? String))
                            ?.trim()
                            ?.takeIf(String::isNotEmpty),
                )
            }

            "message.token", "message.delta" -> {
                val token = payload?.get("text") as? String ?: ""
                val stamp = payload?.let { segmentStampOf(it["turn_id"], it["segment"], it["offset"]) }
                WsEvent.MessageToken(token, sessionId, stamp)
            }

            "message.interim" -> {
                WsEvent.MessageInterim(
                    sessionId = sessionId,
                    stamp = payload?.let { segmentStampOf(it["turn_id"], it["segment"], null) },
                    text = payload?.get("text") as? String ?: "",
                    alreadyStreamed = payload?.get("already_streamed") as? Boolean ?: false,
                )
            }

            "thinking.delta" -> {
                val token = payload?.get("text") as? String ?: ""
                WsEvent.ThinkingDelta(token, sessionId)
            }

            "reasoning.delta" -> {
                val token = payload?.get("text") as? String ?: ""
                WsEvent.ReasoningDelta(token, sessionId)
            }

            "reasoning.started" -> {
                WsEvent.ReasoningStarted(sessionId)
            }

            "reasoning.available" -> {
                val text = payload?.get("text") as? String
                WsEvent.ReasoningAvailable(sessionId, text)
            }

            "message.complete" -> {
                val text = payload?.get("text") as? String ?: ""
                val reasoning = payload?.get("reasoning") as? String
                val completionId =
                    payload?.get("completion_id") as? String
                        ?: java.util.UUID
                            .randomUUID()
                            .toString()
                val runtimeFooter =
                    (payload?.get("runtime_footer") as? String)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                val continuedSessionId =
                    (payload?.get("continued_session_id") as? String)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                WsEvent.MessageComplete(
                    text,
                    sessionId,
                    reasoning,
                    rawPayload = payload,
                    completionId = completionId,
                    paused = payload?.get("paused") == true,
                    admissionId = payload?.get("admission_id") as? String,
                    silent = payload?.get("silent") == true,
                    runtimeFooter = runtimeFooter,
                    continuedSessionId = continuedSessionId,
                )
            }

            "message.done" -> {
                WsEvent.MessageDone(sessionId)
            }

            "tool.start" -> {
                val name = payload?.get("name") as? String
                WsEvent.ToolStart(name, payload, sessionId)
            }

            "tool.complete" -> {
                val name = payload?.get("name") as? String
                WsEvent.ToolComplete(name, payload, sessionId)
            }

            "tool.progress" -> {
                val toolId = payload?.get("tool_id") as? String
                val name = payload?.get("name") as? String
                val preview = payload?.get("preview") as? String
                WsEvent.ToolProgress(name, preview, sessionId, toolId)
            }

            "tool.generating" -> {
                val toolId = payload?.get("tool_id") as? String
                val name = payload?.get("name") as? String
                WsEvent.ToolGenerating(name, sessionId, toolId)
            }

            "subagent.spawn_requested",
            "subagent.start",
            "subagent.progress",
            "subagent.thinking",
            "subagent.tool",
            "subagent.complete",
            -> {
                WsEvent.SubagentEvent(eventType, payload, sessionId)
            }

            "tool.output_risk" -> {
                val toolId = payload?.get("tool_id") as? String ?: ""
                val name = payload?.get("name") as? String ?: ""
                val risk = (payload?.get("risk") as? String)?.lowercase() ?: "low"
                val redacted = payload?.get("redacted") as? Boolean ?: false

                @Suppress("UNCHECKED_CAST")
                val findings = (payload?.get("findings") as? List<*>)?.filterIsInstance<String>() ?: emptyList()

                WsEvent.ToolOutputRisk(toolId, name, risk, findings, redacted, sessionId)
            }

            "clarify.request" -> {
                // Gateway sends "question"/"choices" — fall back to "text"/"options" for any
                // older client or test that still uses the legacy field names. (Issue #206)
                // Batch clarify (issue #18450): gateway sends "questions" array of {qid, question, choices, multi_select}.
                val rawQuestions = payload?.get("questions") as? List<*>
                // Canonical owner prompts carry `prompt_id` + `execution_generation` (#1779).
                val clarifyId =
                    payload?.get("clarify_id") as? String
                        ?: payload?.get("request_id") as? String
                        ?: payload?.get("prompt_id") as? String
                val executionGeneration = (payload?.get("execution_generation") as? Number)?.toInt()

                val parsedQuestions =
                    if (rawQuestions != null && rawQuestions.isNotEmpty()) {
                        rawQuestions.mapIndexedNotNull { index, item ->
                            val map = item as? Map<*, *> ?: return@mapIndexedNotNull null
                            val qText = map["question"] as? String ?: return@mapIndexedNotNull null
                            val qid = map["qid"] as? String ?: "q$index"

                            @Suppress("UNCHECKED_CAST")
                            val qChoices = (map["choices"] as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                            val qMulti = map["multi_select"] as? Boolean ?: false
                            WsEvent.ClarifyQuestion(
                                qid = qid,
                                question = qText,
                                choices = qChoices,
                                multiSelect = qMulti,
                            )
                        }
                    } else {
                        val text =
                            payload?.get("question") as? String
                                ?: payload?.get("text") as? String
                        val rawOptions = payload?.get("choices") ?: payload?.get("options")

                        @Suppress("UNCHECKED_CAST")
                        val options = (rawOptions as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                        val qid = payload?.get("qid") as? String ?: payload?.get("question_id") as? String
                        val multi = payload?.get("multi_select") as? Boolean ?: false
                        if ((!text.isNullOrBlank() || options.isNotEmpty()) && qid != null) {
                            listOf(
                                WsEvent.ClarifyQuestion(
                                    qid = qid,
                                    question = text.orEmpty(),
                                    choices = options,
                                    multiSelect = multi,
                                ),
                            )
                        } else {
                            emptyList()
                        }
                    }

                val primary = parsedQuestions.firstOrNull()
                val legacyText =
                    if (parsedQuestions.size > 1) {
                        parsedQuestions.mapIndexed { index, q -> "${index + 1}. ${q.question}" }.joinToString("\n\n")
                    } else if (primary != null) {
                        primary.question
                    } else {
                        payload?.get("question") as? String
                            ?: payload?.get("text") as? String
                    }

                @Suppress("UNCHECKED_CAST")
                val legacyOptions =
                    primary?.choices
                        ?: (payload?.get("choices") ?: payload?.get("options"))
                            .let { (it as? List<*>)?.filterIsInstance<String>() }
                val legacyQid =
                    primary?.qid
                        ?: payload?.get("qid") as? String
                        ?: payload?.get("question_id") as? String
                val legacyMulti =
                    primary?.multiSelect
                        ?: payload?.get("multi_select") as? Boolean
                        ?: false

                WsEvent.ClarifyRequest(
                    text = legacyText,
                    options = legacyOptions,
                    clarifyId = clarifyId,
                    sessionId = sessionId,
                    questionId = legacyQid,
                    multiSelect = legacyMulti,
                    questions = parsedQuestions,
                    executionGeneration = executionGeneration,
                )
            }

            "clarify.expire" -> {
                val clarifyId =
                    payload?.get("request_id") as? String
                        ?: payload?.get("clarify_id") as? String
                        ?: payload?.get("prompt_id") as? String
                WsEvent.ClarifyExpire(clarifyId, sessionId)
            }

            "clarify.settled" -> {
                val clarifyId =
                    payload?.get("prompt_id") as? String
                        ?: payload?.get("clarify_id") as? String
                        ?: payload?.get("request_id") as? String
                WsEvent.ClarifyExpire(clarifyId, sessionId, settled = true)
            }

            "request.cancel" -> {
                val requestId = payload?.get("id") as? String ?: ""
                val requestMethod = payload?.get("method") as? String ?: ""
                val reason = payload?.get("reason") as? String ?: ""
                WsEvent.ServerRequestCancelled(requestId, requestMethod, reason, sessionId)
            }

            "turn.finishing" -> {
                WsEvent.TurnFinishing(sessionId = sessionId)
            }

            "status.update" -> {
                val status = payload?.get("status") as? String
                val outcome =
                    (payload?.get("outcome") as? String)
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                WsEvent.StatusUpdate(status, payload, sessionId, outcome = outcome)
            }

            "error" -> {
                val message =
                    payload?.get("message") as? String
                        ?: payload?.get("error") as? String
                WsEvent.GatewayError(message)
            }

            "background.complete" -> {
                WsEvent.BackgroundComplete(payload)
            }

            // Change events (issue #784, #2005): gateway watches on-disk signatures
            // and broadcasts these so screens can refresh on change.
            "cron.changed",
            "sessions.changed",
            "platforms.changed",
            "pairing.changed",
            "projects.changed",
            "pet.changed",
            "model_catalog.changed",
            -> {
                WsEvent.ChangeEvent(eventType, payload)
            }

            "pet.generate.progress" -> {
                val token = payload?.get("token") as? String ?: ""
                val count = payload?.get("count").asFlexibleInt() ?: 0
                val index = payload?.get("index").asFlexibleInt()
                val dataUri =
                    (payload?.get("dataUri") as? String)
                        ?: (payload?.get("data_uri") as? String)
                WsEvent.PetGenerateProgress(
                    token = token,
                    count = count,
                    index = index,
                    dataUri = dataUri,
                )
            }

            "pet.hatch.progress" -> {
                val event = payload?.get("event") as? String ?: ""
                val detail = payload?.get("detail") as? String
                val state = payload?.get("state") as? String
                val done = payload?.get("done").asFlexibleInt()
                val total = payload?.get("total").asFlexibleInt()
                WsEvent.PetHatchProgress(
                    event = event,
                    detail = detail,
                    state = state,
                    done = done,
                    total = total,
                )
            }

            "groups.changed" -> {
                WsEvent.GroupsChanged(
                    roomIds = (payload?.get("room_ids") as? List<*>)?.filterIsInstance<String>(),
                    broadcastId = (payload?.get("broadcast_id") as? String)?.takeIf { it.isNotEmpty() },
                )
            }

            "review.summary" -> {
                val text = (payload?.get("text") as? String)?.trim() ?: ""
                WsEvent.ReviewSummary(text, sessionId)
            }

            "btw.complete" -> {
                val taskId = payload?.get("task_id") as? String ?: ""
                val question = payload?.get("question") as? String ?: ""
                val text = (payload?.get("text") as? String)?.trim() ?: ""
                WsEvent.BtwComplete(taskId, question, text, sessionId)
            }

            "prompt.suggestion" -> {
                val text = (payload?.get("text") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val turnId = turnIdOf(payload?.get("turn_id"))
                if (text == null || turnId == null) {
                    WsEvent.Unknown(rawJson)
                } else {
                    WsEvent.PromptSuggestion(text = text, turnId = turnId, sessionId = sessionId)
                }
            }

            "session.updated" -> {
                WsEvent.SessionUpdated(payload)
            }

            "session.title" -> {
                // Payload session_id is the stored key; the envelope id (if any) is the runtime id.
                val storedId = (payload?.get("session_id") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val title = (payload?.get("title") as? String)?.trim()?.takeIf { it.isNotEmpty() }
                if (storedId == null || title == null) {
                    WsEvent.Unknown(rawJson)
                } else {
                    WsEvent.SessionTitle(storedId, title, (params["session_id"] as? String)?.takeIf { it.isNotBlank() })
                }
            }

            "session.reclaimed" -> {
                fun id(key: String) = (payload?.get(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                val runtimeId = id("session_id")
                val storedId = id("stored_session_id")
                if (runtimeId == null && storedId == null) {
                    WsEvent.Unknown(rawJson)
                } else {
                    WsEvent.SessionReclaimed(runtimeId, storedId, id("reason"))
                }
            }

            "session.usage" -> {
                WsEvent.SessionUsage(payload, sessionId)
            }

            "session.control.update" -> {
                val snapshot = SessionControlParser.parseSnapshot(payload?.get("control"))
                if (snapshot == null) {
                    WsEvent.Unknown(rawJson)
                } else {
                    WsEvent.SessionControlUpdated(snapshot, sessionId)
                }
            }

            "todo.updated" -> {
                val revision =
                    (payload?.get("revision") as? Number)?.toInt()
                        ?: (params["revision"] as? Number)?.toInt()
                val rawTodos = payload ?: params
                val todos = extractTodosFromMap(rawTodos) ?: emptyList()
                WsEvent.TodoUpdated(todos, revision, sessionId)
            }

            "reaction" -> {
                val kind = payload?.get("kind") as? String ?: ""
                WsEvent.ReactionEvent(kind)
            }

            "message.reaction" -> {
                val rowId = (payload?.get("row_id") as? Number)?.toLong()
                if (rowId == null) {
                    WsEvent.Unknown(rawJson)
                } else {
                    WsEvent.MessageReactionUpdated(
                        rowId = rowId,
                        reactions = parseMessageReactions(payload["reactions"]),
                        role = payload["role"] as? String ?: "",
                        sessionId = sessionId,
                    )
                }
            }

            "approval.request" -> {
                // A folder/site request without a path/host (or an unknown kind) is refused: no card.
                val kindFields = payload?.let(::parseApprovalKindFields)
                if (payload != null && kindFields == null) return WsEvent.Unknown(rawJson)
                val command = payload?.get("command") as? String
                val description = payload?.get("description") as? String

                @Suppress("UNCHECKED_CAST")
                val patternKeys = (payload?.get("pattern_keys") as? List<*>)?.filterIsInstance<String>()
                // The canonical owner names the prompt `prompt_id`; it is the id `approval.respond` echoes.
                val requestId = (payload?.get("request_id") ?: payload?.get("prompt_id")) as? String

                @Suppress("UNCHECKED_CAST")
                val rawChoices = (payload?.get("choices") as? List<*>)?.filterIsInstance<String>()
                val allowPermanent = payload?.get("allow_permanent") as? Boolean
                val allowSession = payload?.get("allow_session") as? Boolean
                val smartDenied = payload?.get("smart_denied") as? Boolean
                // Backend default (server.py `_approval_request_payload`):
                // smart-denied → once/deny only; else once + session? + always? + deny.
                val choices =
                    rawChoices ?: run {
                        if (smartDenied == true || kindFields?.kind?.isOnceOrDenyOnly == true) {
                            listOf("once", "deny")
                        } else {
                            buildList {
                                add("once")
                                if (allowSession != false) {
                                    add("session")
                                    if (allowPermanent != false) add("always")
                                }
                                add("deny")
                            }
                        }
                    }
                val meta = payload?.let(::parseApprovalMetadata) ?: ApprovalMetadata()
                WsEvent.ApprovalRequest(
                    command,
                    description,
                    patternKeys,
                    sessionId,
                    requestId,
                    choices,
                    allowPermanent,
                    smartDenied,
                    kind = kindFields?.kind ?: ApprovalKind.COMMAND,
                    path = kindFields?.path,
                    access = kindFields?.access,
                    host = kindFields?.host,
                    label = kindFields?.label,
                    risk = kindFields?.risk,
                    jobs = kindFields?.jobs,
                    createdAt = (payload?.get("created_at") as? Number)?.toDouble(),
                    deadlineAt = (payload?.get("deadline_at") as? Number)?.toDouble(),
                    remainingSeconds = (payload?.get("remaining_s") as? Number)?.toDouble(),
                    restored = payload?.get("restored") == true,
                    runsOn = meta.runsOn,
                    boundary = meta.boundary,
                    why = meta.why,
                    ruleProposal = meta.ruleProposal,
                    effect = meta.effect,
                )
            }

            "approval.settled" -> {
                val requestId =
                    payload?.get("prompt_id") as? String
                        ?: payload?.get("request_id") as? String
                        ?: ""
                WsEvent.ServerRequestCancelled(requestId, "approval", "settled", sessionId)
            }

            "sudo.request" -> {
                val requestId = payload?.get("request_id") as? String
                WsEvent.SudoRequest(requestId, sessionId)
            }

            "sudo.expire" -> {
                val requestId = payload?.get("request_id") as? String
                WsEvent.SudoExpire(requestId, sessionId)
            }

            "secret.request" -> {
                val requestId = payload?.get("request_id") as? String
                val envVar = payload?.get("env_var") as? String
                val prompt = payload?.get("prompt") as? String
                WsEvent.SecretRequest(requestId, sessionId, envVar, prompt)
            }

            "secret.expire" -> {
                val requestId = payload?.get("request_id") as? String
                WsEvent.SecretExpire(requestId, sessionId)
            }

            // ── Credential Vault prompts (issue #1090) ──────────────────
            "vault.unlock.request" -> {
                val requestId = payload?.get("request_id") as? String
                val backend = payload?.get("backend") as? String
                val displayName = payload?.get("display_name") as? String
                WsEvent.VaultUnlockRequest(requestId, sessionId, backend, displayName)
            }

            "vault.unlock.expire" -> {
                val requestId = payload?.get("request_id") as? String
                WsEvent.VaultUnlockExpire(requestId, sessionId)
            }

            "vault.save_login.request" -> {
                val requestId = payload?.get("request_id") as? String
                val origin = payload?.get("origin") as? String
                val site = payload?.get("site") as? String
                WsEvent.VaultSaveLoginRequest(requestId, sessionId, origin, site)
            }

            "vault.save_login.expire" -> {
                val requestId = payload?.get("request_id") as? String
                WsEvent.VaultSaveLoginExpire(requestId, sessionId)
            }

            "vault.code.request" -> {
                val requestId = payload?.get("request_id") as? String
                val site = payload?.get("site") as? String
                val hint = payload?.get("hint") as? String
                WsEvent.VaultCodeRequest(requestId, sessionId, site, hint)
            }

            "vault.code.expire" -> {
                val requestId = payload?.get("request_id") as? String
                WsEvent.VaultCodeExpire(requestId, sessionId)
            }

            "notification.show" -> {
                val text = payload?.get("text") as? String
                val level = payload?.get("level") as? String
                val kind = payload?.get("kind") as? String
                val ttlValue = payload?.get("ttl_ms")
                val validTtl = ttlValue == null || ttlValue is Int || ttlValue is Long
                if (text.isNullOrBlank() || level.isNullOrBlank() || kind.isNullOrBlank() || !validTtl) {
                    WsEvent.Unknown(rawJson)
                } else {
                    val ttlMs = (ttlValue as? Number)?.toLong()
                    val key = payload["key"] as? String
                    val id = payload["id"] as? String
                    WsEvent.NotificationShow(
                        text = text,
                        level = level,
                        kind = kind,
                        ttlMs = ttlMs,
                        key = key,
                        id = id,
                        sessionId = sessionId,
                    )
                }
            }

            "notification.clear" -> {
                val key = payload?.get("key") as? String
                if (key == null || key.isBlank()) {
                    WsEvent.Unknown(rawJson)
                } else {
                    WsEvent.NotificationClear(
                        key = key,
                        sessionId = sessionId,
                    )
                }
            }

            "agent.step" -> {
                WsEvent.Unknown(rawJson)
            }

            "plugin.card" -> {
                parsePluginCard(payload, sessionId, rawJson)
            }

            "provider.auth.changed" -> {
                val health =
                    payload?.let {
                        com.m57.hermescontrol.data.ws.contract
                            .parseProviderAuthHealth(it)
                    }
                if (health != null) WsEvent.ProviderAuthChanged(health) else WsEvent.Unknown(rawJson)
            }

            else -> {
                if (eventType.startsWith("plugin.") && eventType.count { it == '.' } >= 2) {
                    val pluginId = eventType.substringAfter("plugin.").substringBefore(".")
                    if (pluginId.isNotBlank()) {
                        return WsEvent.PluginEvent(
                            sessionId = sessionId,
                            pluginId = pluginId,
                            eventType = eventType,
                            payloadJson = rawJson,
                        )
                    }
                }
                Log.w(TAG, "Unknown event type: $eventType")
                WsEvent.Unknown(rawJson)
            }
        }
    }

    private fun parsePluginCard(
        payload: Map<String, Any?>?,
        sessionId: String?,
        rawJson: String,
    ): WsEvent {
        val pluginId = (payload?.get("plugin_id") as? String)?.trim().orEmpty()
        val cardId = (payload?.get("card_id") as? String)?.trim().orEmpty()
        val text = payload?.get("text") as? String
        if (pluginId.isEmpty() || cardId.isEmpty() || text.isNullOrBlank()) {
            return WsEvent.Unknown(rawJson)
        }
        val directive = payload["directive"] as? Map<*, *>
        val directiveName = (directive?.get("name") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val directiveAttrs =
            (directive?.get("attrs") as? Map<*, *>)
                ?.mapNotNull { (key, value) ->
                    val name = key as? String ?: return@mapNotNull null
                    val attr = value as? String ?: return@mapNotNull null
                    name to attr
                }?.toMap()
                .orEmpty()
        return WsEvent.PluginCard(
            sessionId = sessionId,
            pluginId = pluginId,
            cardId = cardId,
            text = text,
            directiveName = directiveName,
            directiveAttrs = directiveAttrs,
        )
    }

    private fun Any?.asFlexibleInt(): Int? =
        when (this) {
            is Number -> toInt()
            is String -> trim().toIntOrNull()
            else -> null
        }
}
