package com.m57.hermescontrol.ui.chat.tool.render

import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.data.remote.OkHttpProvider
import com.m57.hermescontrol.ui.chat.normalizeDelegationOutcomeStatus
import com.m57.hermescontrol.ui.chat.sameDelegation
import com.m57.hermescontrol.ui.chat.tool.ToolCall
import com.m57.hermescontrol.ui.chat.tool.ToolJson
import com.m57.hermescontrol.ui.chat.tool.ToolRenderer
import com.m57.hermescontrol.ui.chat.tool.ToolView
import com.m57.hermescontrol.ui.chat.tool.ToolViewStatus
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `delegate_task`: fan-out of subagent tasks.
 * Covers joined results, background dispatch handles, and list/steer/stop acks.
 */
internal object DelegateTaskRenderer : ToolRenderer {
    private fun goals(call: ToolCall): List<String> {
        val tasks = call.args?.get("tasks") as? JsonArray
        val fromTasks =
            tasks?.mapIndexedNotNull { i, el ->
                ToolJson
                    .parseMaybeObject(el)
                    ?.let { ToolJson.firstString(it, listOf("goal")) }
                    ?.ifEmpty { "Task ${i + 1}" }
            } ?: emptyList()
        if (fromTasks.isNotEmpty()) return fromTasks
        return ToolJson
            .firstString(call.args, listOf("goal"))
            .takeIf { it.isNotEmpty() }
            ?.let { listOf(it) } ?: emptyList()
    }

    private fun action(call: ToolCall) = ToolJson.firstString(call.args, listOf("action")).ifEmpty { "spawn" }

    override fun pendingTitle(call: ToolCall): String =
        when (action(call)) {
            "list" -> {
                "Listing subagents"
            }

            "steer" -> {
                "Steering subagent"
            }

            "stop" -> {
                "Stopping subagent"
            }

            else -> {
                val n = goals(call).size.coerceAtLeast(1)
                "Delegating $n task${if (n == 1) "" else "s"}"
            }
        }

    override fun doneTitle(call: ToolCall): String {
        val result = call.result
        return when {
            action(call) == "list" -> {
                val n = ToolJson.intValue(result?.get("count")) ?: 0
                "$n subagent${if (n == 1) "" else "s"}"
            }

            action(call) == "steer" -> {
                "Steer queued"
            }

            action(call) == "stop" -> {
                "Stop requested"
            }

            ToolJson.firstString(result, listOf("status")) == "dispatched" -> {
                val n = ToolJson.intValue(result?.get("count")) ?: goals(call).size
                "Dispatched $n background task${if (n == 1) "" else "s"}"
            }

            else -> {
                val results = result?.get("results") as? JsonArray
                val n = results?.size ?: goals(call).size.coerceAtLeast(1)
                val failed =
                    results?.count {
                        ToolJson.firstString(ToolJson.parseMaybeObject(it), listOf("status")) == "failed"
                    } ?: 0
                if (failed > 0) {
                    "Delegated $n tasks · $failed failed"
                } else {
                    "Delegated $n task${if (n == 1) "" else "s"}"
                }
            }
        }
    }

    override fun subtitle(call: ToolCall): String = ToolJson.compactPreview(goals(call).firstOrNull() ?: "", 120)

    override fun detail(call: ToolCall): String {
        val result = call.result
        // list action: one row per live subagent
        (result?.get("subagents") as? JsonArray)?.let { subs ->
            return subs
                .mapNotNull { el ->
                    val s = ToolJson.parseMaybeObject(el) ?: return@mapNotNull null
                    val goal = ToolJson.compactPreview(ToolJson.firstString(s, listOf("goal")), 80)
                    val status = ToolJson.firstString(s, listOf("status"))
                    val secs = ToolJson.numberValue(s["running_seconds"])
                    val time = secs?.let { " · ${ToolJson.formatDurationSeconds(it)}" } ?: ""
                    "- [$status] $goal$time"
                }.joinToString("\n")
        }
        // joined spawn: per-task result rows
        val rows =
            (result?.get("results") as? JsonArray)?.mapNotNull { el ->
                val r = ToolJson.parseMaybeObject(el) ?: return@mapNotNull null
                val idx = ToolJson.intValue(r["task_index"]) ?: 0
                val ok = ToolJson.firstString(r, listOf("status")) != "failed"
                val marker = if (ok) "[x]" else "[!]"
                val goal = goals(call).getOrNull(idx) ?: "Task ${idx + 1}"
                val model = ToolJson.firstString(r, listOf("model"))
                val dur =
                    ToolJson
                        .numberValue(r["duration_seconds"])
                        ?.let { ToolJson.formatDurationSeconds(it) } ?: ""
                val meta = listOf(model, dur).filter { it.isNotEmpty() }.joinToString(" · ")
                val summary =
                    ToolJson.compactPreview(
                        ToolJson.firstString(r, listOf("summary", "error")),
                        160,
                    )
                buildString {
                    append("$marker ${ToolJson.compactPreview(goal, 80)}")
                    if (meta.isNotEmpty()) append("  ($meta)")
                    if (summary.isNotEmpty()) append("\n    $summary")
                }
            } ?: emptyList()
        if (rows.isNotEmpty()) return rows.joinToString("\n")
        // dispatched handle / steer / stop acks
        val note = ToolJson.firstString(result, listOf("note"))
        val goalsArr =
            (result?.get("goals") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                ?.joinToString("\n") { "- ${ToolJson.compactPreview(it, 100)}" } ?: ""
        return listOf(goalsArr, note).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    /**
     * Overlays durable `subagent.list` [outcomes] onto a background-dispatched `delegate_task`
     * card so reloaded fan-out rows settle without borrowing text or crossing calls/sessions.
     */
    internal fun applyOutcomes(
        content: String,
        baseView: ToolView,
        outcomes: List<DelegationOutcome>,
    ): ToolView {
        if (outcomes.isEmpty()) return baseView
        if (!content.contains("dispatched") || !content.contains("delegation_id")) return baseView

        val root =
            try {
                OkHttpProvider.json.parseToJsonElement(content.trim()) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return baseView
        val embeddedName = ToolJson.firstString(root, listOf("name"))
        if (embeddedName.isNotEmpty() && embeddedName != "delegate_task") return baseView
        val rawArgs = root["args"]
        val rawResult = root["result"] ?: root
        val call = ToolCall.of("delegate_task", rawArgs, rawResult)
        val result = call.result ?: return baseView
        if (ToolJson.firstString(result, listOf("status")) != "dispatched") return baseView

        val callDelegationId =
            ToolJson.firstString(result, listOf("delegation_id")).trim().takeIf { it.isNotEmpty() }
                ?: return baseView

        val resultGoals =
            (result["goals"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                ?: emptyList()
        val titles = goals(call).ifEmpty { resultGoals }
        if (titles.isEmpty()) return baseView

        val handleEntries = parseHandleEntries(result)
        var matchedOutcomes = 0
        var done = 0
        var failed = 0
        var cancelled = 0
        var waiting = 0

        val detailRows =
            titles.mapIndexed { index, goal ->
                val handle = handleEntries[index]
                val status: String
                val noteText: String
                if (handle != null) {
                    status =
                        if (handle.refused) {
                            "interrupted"
                        } else {
                            settledHandleStatus(ToolJson.firstString(handle.entry, listOf("status")))
                        }
                    noteText =
                        ToolJson.compactPreview(
                            ToolJson.firstString(
                                handle.entry,
                                if (handle.refused) listOf("error", "summary") else listOf("summary", "error"),
                            ),
                            160,
                        )
                } else {
                    val outcome =
                        outcomes.lastOrNull {
                            it.taskIndex == index && sameDelegation(it.delegationId, callDelegationId)
                        }
                    val normalized = outcome?.let { normalizeDelegationOutcomeStatus(it.status) }
                    if (normalized != null) {
                        matchedOutcomes++
                        status = normalized
                    } else {
                        status = "dispatched"
                    }
                    noteText = ""
                }

                when (status) {
                    "completed" -> done++
                    "failed" -> failed++
                    "cancelled", "interrupted" -> cancelled++
                    else -> waiting++
                }

                val marker =
                    when (status) {
                        "completed" -> "[x]"
                        "failed" -> "[!]"
                        "cancelled", "interrupted" -> "[-]"
                        else -> "[ ]"
                    }
                buildString {
                    append("$marker ${ToolJson.compactPreview(goal, 80)}")
                    if (noteText.isNotEmpty()) append("\n    $noteText")
                }
            }

        if (matchedOutcomes == 0) return baseView

        val total = titles.size
        val title =
            buildString {
                append("$done of $total done")
                if (failed > 0) append(" · $failed failed")
                if (cancelled > 0) append(" · $cancelled cancelled")
                if (waiting > 0) append(" · $waiting pending")
            }
        val note = if (waiting > 0) ToolJson.firstString(result, listOf("note")) else ""
        val detail = listOf(detailRows.joinToString("\n"), note).filter { it.isNotEmpty() }.joinToString("\n\n")
        val viewStatus =
            when {
                failed > 0 && done == 0 && waiting == 0 -> ToolViewStatus.ERROR
                failed > 0 -> ToolViewStatus.WARNING
                else -> baseView.status
            }

        return baseView.copy(
            status = viewStatus,
            title = title,
            detail = ToolJson.clampForDisplay(detail),
        )
    }

    private data class HandleEntry(
        val entry: JsonObject,
        val refused: Boolean,
    )

    private fun parseHandleEntries(result: JsonObject): Map<Int, HandleEntry> {
        val entries = mutableMapOf<Int, HandleEntry>()
        for ((key, refused) in listOf("inline_results" to false, "refused" to true)) {
            val arr = result[key] as? JsonArray ?: continue
            for (el in arr) {
                val obj = ToolJson.parseMaybeObject(el) ?: continue
                val idx = ToolJson.intValue(obj["task_index"]) ?: continue
                if (idx >= 0) {
                    entries[idx] = HandleEntry(obj, refused)
                }
            }
        }
        return entries
    }

    private fun settledHandleStatus(raw: String): String =
        when (raw.trim().lowercase()) {
            "", "ok", "completed", "done" -> "completed"
            "cancelled", "canceled", "interrupted", "stopped" -> "interrupted"
            else -> "failed"
        }
}
