package com.m57.hermescontrol.ui.kanban

import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.KanbanDetailEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class KanbanEventMessage {
    CREATED,
    CREATED_BY,
    MOVED,
    ASSIGNED,
    UNASSIGNED,
    COMMENTED,
    COMMENTED_ANONYMOUS,
    CLAIMED_REVIEW,
    CLAIMED_WORKER,
    WORKER_STARTED,
    COMPLETED,
    BLOCKED,
    UNBLOCKED,
    RECLAIMED,
    SPECIFIED,
    PROMOTED,
    SCHEDULED,
    ARCHIVED,
    PRIORITY,
    UNKNOWN,
}

data class FormattedKanbanEvent(
    val label: String,
    val detail: String? = null,
    // Localized detail template, preferred over the raw [detail] at render time;
    // [detailArgs] feeds its positional placeholders.
    val detailRes: Int? = null,
    val detailArgs: List<Any> = emptyList(),
    val message: KanbanEventMessage = KanbanEventMessage.UNKNOWN,
    val arguments: List<String> = emptyList(),
)

object KanbanEventFormatter {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun format(event: KanbanDetailEvent): FormattedKanbanEvent {
        val payloadMap = extractPayloadMap(event.payload)

        fun str(key: String): String? {
            val element = payloadMap[key] ?: return null
            return when {
                element is JsonPrimitive && element.isString -> element.content.takeIf { it.isNotBlank() }
                element is JsonPrimitive -> element.content.takeIf { it.isNotBlank() }
                else -> null
            }
        }

        fun col(key: String): String? = str(key)?.let(::capitalizeColumn)

        return when (event.kind.lowercase()) {
            "created" -> {
                val status = col("status") ?: "Todo"
                val assignee = str("assignee")
                val label = if (assignee != null) "Created in $status by $assignee" else "Created in $status"
                FormattedKanbanEvent(
                    label = label,
                    message = if (assignee != null) KanbanEventMessage.CREATED_BY else KanbanEventMessage.CREATED,
                    arguments = listOfNotNull(status, assignee),
                )
            }

            "status" -> {
                formatStatusEvent(str("reason"), str("parent"), col("status"))
            }

            "assigned" -> {
                val assignee = str("assignee")
                FormattedKanbanEvent(
                    label = if (assignee != null) "Assigned to $assignee" else "Unassigned",
                    message = if (assignee != null) KanbanEventMessage.ASSIGNED else KanbanEventMessage.UNASSIGNED,
                    arguments = listOfNotNull(assignee),
                )
            }

            "commented" -> {
                val author = str("author")
                FormattedKanbanEvent(
                    label = if (author != null) "Comment by $author" else "Comment",
                    message =
                        if (author != null) {
                            KanbanEventMessage.COMMENTED
                        } else {
                            KanbanEventMessage.COMMENTED_ANONYMOUS
                        },
                    arguments = listOfNotNull(author),
                )
            }

            "claimed" -> {
                val source = str("source_status")
                FormattedKanbanEvent(
                    label = if (source == "review") "Claimed for review" else "Claimed by worker",
                    message =
                        if (source ==
                            "review"
                        ) {
                            KanbanEventMessage.CLAIMED_REVIEW
                        } else {
                            KanbanEventMessage.CLAIMED_WORKER
                        },
                )
            }

            "spawned" -> {
                val pid = str("pid") ?: payloadMap["pid"]?.toString()
                FormattedKanbanEvent(
                    label = "Worker started",
                    detail = if (pid != null && pid != "null") "PID $pid" else null,
                    message = KanbanEventMessage.WORKER_STARTED,
                    arguments = listOfNotNull(pid?.takeIf { it != "null" }),
                )
            }

            "completed" -> {
                FormattedKanbanEvent(label = "Completed", message = KanbanEventMessage.COMPLETED)
            }

            "blocked" -> {
                val reason = str("reason")
                FormattedKanbanEvent(label = "Blocked", detail = reason, message = KanbanEventMessage.BLOCKED)
            }

            "unblocked" -> {
                val status = col("status")
                val label = if (status != null) "Unblocked ($status)" else "Unblocked"
                FormattedKanbanEvent(
                    label = label,
                    message = KanbanEventMessage.UNBLOCKED,
                    arguments = listOfNotNull(status),
                )
            }

            "reclaimed" -> {
                val reason = str("reason")
                FormattedKanbanEvent(label = "Reclaimed", detail = reason, message = KanbanEventMessage.RECLAIMED)
            }

            "specified" -> {
                FormattedKanbanEvent(label = "Specified", message = KanbanEventMessage.SPECIFIED)
            }

            "promoted" -> {
                FormattedKanbanEvent(label = "Promoted to ready", message = KanbanEventMessage.PROMOTED)
            }

            "scheduled" -> {
                val reason = str("reason")
                FormattedKanbanEvent(label = "Scheduled", detail = reason, message = KanbanEventMessage.SCHEDULED)
            }

            "archived" -> {
                FormattedKanbanEvent(label = "Archived", message = KanbanEventMessage.ARCHIVED)
            }

            "reprioritized" -> {
                val priority = str("priority") ?: payloadMap["priority"]?.toString() ?: "?"
                FormattedKanbanEvent(
                    label = "Priority set to $priority",
                    message = KanbanEventMessage.PRIORITY,
                    arguments = listOf(priority),
                )
            }

            else -> {
                val label = event.kind.replace('_', ' ').replaceFirstChar { it.uppercase() }
                val detail =
                    payloadMap.entries
                        .filter { (_, v) -> v is JsonPrimitive }
                        .joinToString(" ") { (k, v) -> "$k=${(v as JsonPrimitive).content}" }
                        .ifBlank { null }
                FormattedKanbanEvent(label = label, detail = detail)
            }
        }
    }

    private fun formatStatusEvent(
        reason: String?,
        parent: String?,
        status: String?,
    ): FormattedKanbanEvent {
        val targetStatus = status ?: "?"
        // "parent_reopened" renders through localized templates; other reasons
        // are server-provided and stay raw.
        val isParentReopened = reason == "parent_reopened"
        return FormattedKanbanEvent(
            label = "Moved to $targetStatus",
            detail = if (isParentReopened) null else reason,
            detailRes =
                when {
                    isParentReopened && parent != null -> R.string.kanban_event_parent_task_reopened
                    isParentReopened -> R.string.kanban_event_parent_reopened
                    else -> null
                },
            detailArgs = if (isParentReopened && parent != null) listOf(parent) else emptyList(),
            message = KanbanEventMessage.MOVED,
            arguments = listOf(targetStatus),
        )
    }

    private fun extractPayloadMap(element: JsonElement?): Map<String, JsonElement> {
        if (element == null) return emptyMap()
        if (element is JsonObject) return element
        if (element is JsonPrimitive && element.isString) {
            val content = element.content.trim()
            if (content.startsWith("{") && content.endsWith("}")) {
                runCatching {
                    val parsed = json.parseToJsonElement(content)
                    if (parsed is JsonObject) return parsed
                }
            }
            return if (content.isNotEmpty()) mapOf("raw" to element) else emptyMap()
        }
        return emptyMap()
    }
}

/** Capitalized English column name for event payloads; localization happens at render time. */
private fun capitalizeColumn(raw: String): String =
    when (raw.lowercase()) {
        "triage" -> "Triage"
        "todo" -> "Todo"
        "scheduled" -> "Scheduled"
        "ready" -> "Ready"
        "running" -> "Running"
        "blocked" -> "Blocked"
        "review" -> "Review"
        "done" -> "Done"
        "archived" -> "Archived"
        else -> raw.replaceFirstChar { it.uppercase() }
    }
