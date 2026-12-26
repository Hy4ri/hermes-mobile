package com.m57.hermescontrol.data.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Lenient boolean serializer that decodes both JSON booleans (`true`/`false`)
 * and raw SQLite numeric booleans (`1`/`0`), as well as string representations (`"true"`/`"1"`).
 *
 * This guards against backend versions (e.g. Hermes Agent <= 0.19.0) where database
 * boolean flags like `pinned` are returned as raw integer values (issue #966).
 */
@OptIn(ExperimentalSerializationApi::class)
object LenientNullableBooleanSerializer : KSerializer<Boolean?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientNullableBoolean", PrimitiveKind.BOOLEAN)

    override fun deserialize(decoder: Decoder): Boolean? {
        if (decoder is JsonDecoder) {
            val element = decoder.decodeJsonElement()
            if (element is JsonPrimitive) {
                element.booleanOrNull?.let { return it }
                element.intOrNull?.let { return it != 0 }
                val str = element.content.trim().lowercase()
                return when (str) {
                    "true", "1" -> true
                    "false", "0" -> false
                    "null", "" -> null
                    else -> null
                }
            }
            return null
        }
        return decoder.decodeBoolean()
    }

    override fun serialize(
        encoder: Encoder,
        value: Boolean?,
    ) {
        if (value == null) {
            encoder.encodeNull()
        } else {
            encoder.encodeBoolean(value)
        }
    }
}

@Serializable
data class SessionListResponse(
    val sessions: List<SessionInfo>,
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
    val storage: Map<String, String> = emptyMap(),
)

@Serializable
data class SessionInfo(
    val id: String,
    val title: String? = null,
    val created_at: String? = null,
    val message_count: Int? = null,
    val status: String? = null,
    val preview: String? = null,
    val started_at: Double? = null,
    val source: String? = null,
    val parent_session_id: String? = null,
    val display_name: String? = null,
    val model: String? = null,
    val terminal_backend: String? = null,
    // Workspace the session ran in. The project label resolves from these
    // (explicit project folder, else the repo root, else the cwd leaf).
    val cwd: String? = null,
    val git_repo_root: String? = null,
    // Epoch seconds of the latest message (backend-computed, present on all
    // list rows). Recency source of truth; started_at is the fallback.
    val last_active: Double? = null,
    // Shared session-database fields (epoch seconds), set by every surface: desktop, Signal, other
    // gateways. Null against a backend that predates them. `unread` is the backend's derived read state
    // (`last_read_at` watermark vs `last_active`; no watermark = read), the flag desktop paints from.
    val last_activity_at: Double? = null,
    val last_activity_description: String? = null,
    val last_read_at: Double? = null,
    @Serializable(with = LenientNullableBooleanSerializer::class)
    val unread: Boolean? = null,
    // Original root id when this row is a compression-projected tip. Branch
    // children reference the ROOT id in parent_session_id, so tree building
    // must alias this id to this row (desktop byVisibleId parity).
    @SerialName("_lineage_root_id")
    val lineageRootId: String? = null,
    // Lineage markers the backend lifts out of model_config. `/new` and
    // idle/daily rotation keep parent_session_id but stamp _reset_from: those
    // rows are new conversations, not forks. Genuine /branch stamps
    // _branched_from. See forkParentId().
    @SerialName("_reset_from")
    val resetFrom: String? = null,
    @SerialName("_branched_from")
    val branchedFrom: String? = null,
    // Durable "keep" flag: pinned sessions are exempt from the auto-archive
    // sweep and are surfaced first in the history list (sorted client-side).
    // Uses LenientNullableBooleanSerializer to tolerate both JSON booleans and raw SQLite ints (issue #966).
    @Serializable(with = LenientNullableBooleanSerializer::class)
    val pinned: Boolean? = null,
    // Session-level hidden flag (issue #1019): background agent sessions or internal routines.
    // Uses LenientNullableBooleanSerializer to tolerate booleans, raw SQLite ints (0/1), and strings.
    @Serializable(with = LenientNullableBooleanSerializer::class)
    val hidden: Boolean? = null,
    // Soft-archive flag (issue #1496): archived rows are excluded from the default list.
    @Serializable(with = LenientNullableBooleanSerializer::class)
    val archived: Boolean? = null,
    // Runtime lifecycle metadata returned by GET /api/sessions (used by SessionActivityWidget, #2057).
    @Serializable(with = LenientNullableBooleanSerializer::class)
    val is_active: Boolean? = null,
    val ended_at: Double? = null,
    val end_reason: String? = null,
    // Recorded cron-run verdict on run-history rows (GET /api/cron/jobs/{id}/runs).
    val execution_outcome: CronExecutionOutcome? = null,
    // Tri-state project membership persisted on the backend:
    // null = infer from folder/cwd, "" = explicitly detached (no project), non-empty = explicit project id.
    val project_id: String? = null,
)

/** Explicit tri-state project membership update on `PATCH /api/sessions/{id}`. */
@Serializable
data class ProjectMembershipEdit(
    val state: String,
    @SerialName("project_id") val projectId: String? = null,
) {
    companion object {
        fun assigned(projectId: String): ProjectMembershipEdit =
            ProjectMembershipEdit(state = "assigned", projectId = projectId)

        fun detached(): ProjectMembershipEdit = ProjectMembershipEdit(state = "detached")
    }
}

@Serializable
data class SessionStatsResponse(
    val total: Int = 0,
    // Backend GET /api/sessions/stats returns "messages" (total stored
    // messages) — the value the Sessions stats row shows.
    val messages: Int = 0,
)

@Serializable
data class SessionRenameRequest(
    // All fields are optional: the backend PATCH accepts any subset
    // (SessionRename model: title/archived/pinned/hidden, omitted = unchanged).
    val title: String? = null,
    val pinned: Boolean? = null,
    val hidden: Boolean? = null,
    val archived: Boolean? = null,
    // Read watermark: false = read now, true = unread, null = leave (backend SessionRename.unread).
    val unread: Boolean? = null,
    // Tri-state project membership edit (backend SessionRename.project_membership). Omitted when null.
    @SerialName("project_membership") val projectMembership: ProjectMembershipEdit? = null,
    // Mutation identity, as for DELETE: current backends refuse an unfenced PATCH
    // (409 client_upgrade_required). Omitted on older backends, which accept that.
    @SerialName("request_id") val requestId: String? = null,
    @SerialName("expected_revision") val expectedRevision: Int? = null,
    @SerialName("expected_generation") val expectedGeneration: Int? = null,
    // PATCH resolves the owning profile from the BODY; the ?profile= query is ignored (issue #1670).
    val profile: String? = null,
)

@Serializable
data class BulkDeleteRequest(
    val ids: List<String>,
    // Destructive POSTs read the profile off the BODY (not the ?profile=
    // query rewrite) — an unnamed bulk delete is refused with 400 on a
    // multi-profile backend. Null stays valid for single-profile hosts.
    val profile: String? = null,
)

@Serializable
data class BulkDeleteResponse(
    val ok: Boolean = false,
    val deleted: Int = 0,
    // Sessions the backend kept because an agent turn holds an active write
    // guard. Absent on older gateways, hence the empty default.
    @SerialName("skipped_active") val skippedActive: List<String> = emptyList(),
)

@Serializable
data class PruneRequest(
    // Server contract: `older_than_days` (hermes_cli/web_models.py SessionPrune).
    // The old `days` key was unknown to the backend, so the user's choice was
    // silently dropped and the server pruned its own 90-day default.
    @SerialName("older_than_days") val olderThanDays: Int,
    // Archiving is a visibility flag, not a keep flag: an auto-archiving server
    // hides every chat idle for a few days, and a prune that skipped archived
    // rows matched nothing there. The backend defaults this to false, so the app
    // asks for archived rows too unless the user clears the option. No Kotlin
    // default on purpose: Json omits defaults, and an omitted key would silently
    // fall back to the backend's archived-skipping behaviour.
    @SerialName("include_archived") val includeArchived: Boolean,
    // Preview only: the server counts the matches and deletes nothing.
    @SerialName("dry_run") val dryRun: Boolean = false,
    // Destructive POSTs read the profile off the BODY (not the ?profile= query
    // rewrite): on a multi-profile backend an unnamed prune is refused with
    // 400 (web_routers/_common.py destructive_profile). Null stays valid for
    // single-profile hosts.
    val profile: String? = null,
)

@Serializable
data class PruneResponse(
    val ok: Boolean = false,
    // Rows deleted by a real prune.
    val removed: Int = 0,
    // Rows the same request would delete; sent by a dry run.
    val matched: Int = 0,
    // Open sessions the backend keeps alive during a prune.
    @SerialName("skipped_open") val skippedOpen: Int = 0,
    // Dry-run only: the exact rows a prune deletes, oldest first. The app needs
    // their ids to prune row by row when the bulk endpoint is refused.
    val sessions: List<PruneCandidate> = emptyList(),
)

@Serializable
data class PruneCandidate(
    val id: String,
    val title: String? = null,
    val source: String? = null,
)

/**
 * Owner counters a destructive write must quote (GET api/sessions/{id}/mutation-snapshot).
 * Current backends refuse an unfenced write with 409, so the app reads these first.
 * Kept as [JsonElement] because old rows carry the counters as either an int or a string.
 */
@Serializable
data class SessionMutationSnapshot(
    @SerialName("session_id") val sessionId: String = "",
    val exists: Boolean = false,
    @SerialName("runtime_revision") val runtimeRevision: JsonElement? = null,
    @SerialName("runtime_generation") val runtimeGeneration: JsonElement? = null,
)

/**
 * Parent id to nest this session under, or null for a top-level conversation.
 * Desktop parity (session-branch-tree.ts#forkParentId): reset children are
 * siblings, `_branched_from` wins, legacy forks fall back to parent_session_id.
 */
fun SessionInfo.forkParentId(): String? {
    if (!resetFrom.isNullOrBlank()) return null
    branchedFrom?.trim()?.takeIf(String::isNotEmpty)?.let { return it }
    return parent_session_id?.trim()?.takeIf(String::isNotEmpty)
}
