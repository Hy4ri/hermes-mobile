package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ActiveSessionsResponse
import com.m57.hermescontrol.data.model.KanbanBoardResponse
import com.m57.hermescontrol.data.model.KanbanBoardsResponse
import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.LiveSessionSnapshot
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionActiveListParams
import com.m57.hermescontrol.data.ws.contract.SubagentRosterParams
import com.m57.hermescontrol.notification.KanbanBoardPresenceCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.serializer

/**
 * Interface for polling and observing live session statuses.
 */
interface SessionLiveStatusSource {
    suspend fun fetchActiveSessionsSnapshot(): LiveSessionSnapshot?

    /** Live subagent/background counts per stored session (`subagent.roster`, #387). */
    suspend fun fetchLiveWorkRoster(): LiveWorkRoster = LiveWorkRoster.Unsupported

    /**
     * Open Kanban cards per stored session, read apart from the roster so a gateway without `subagent.roster` still
     * reports them. Empty when the gateway has no board; null when the read failed.
     */
    suspend fun fetchBoardWork(): Map<String, LiveWorkCounts>? = emptyMap()

    val events: Flow<WsEvent>
    val connectionStatus: StateFlow<ConnectionStatus>
}

/**
 * Decodes untyped RPC responses from `session.active_list` into a [LiveSessionSnapshot].
 */
object SessionLiveStatusDecoder {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }

    fun decodeSnapshot(rawResult: Any?): LiveSessionSnapshot? {
        if (rawResult == null) return null
        val response =
            try {
                decodeResponse(rawResult)
            } catch (_: Exception) {
                return null
            } ?: return null

        val statusByStoredId = mutableMapOf<String, SessionLiveStatus>()
        val storedIdByRuntimeId = mutableMapOf<String, String>()
        val sessionsByStoredId = mutableMapOf<String, com.m57.hermescontrol.data.model.ActiveSessionItem>()

        for (item in response.sessions) {
            val runtimeId = item.id?.trim()
            val storedId = item.sessionKey?.trim()
            if (runtimeId.isNullOrEmpty() || storedId.isNullOrEmpty()) {
                continue
            }
            storedIdByRuntimeId[runtimeId] = storedId
            sessionsByStoredId[storedId] = item
            when (item.status?.trim()?.lowercase()) {
                "working" -> {
                    statusByStoredId[storedId] = SessionLiveStatus.WORKING
                }

                "waiting" -> {
                    statusByStoredId[storedId] = SessionLiveStatus.WAITING
                }

                else -> {
                    // idle, starting, unknown -> no live indicator
                }
            }
        }

        return LiveSessionSnapshot(
            statusByStoredId = statusByStoredId,
            storedIdByRuntimeId = storedIdByRuntimeId,
            sessionsByStoredId = sessionsByStoredId,
        )
    }

    private fun decodeResponse(result: Any): ActiveSessionsResponse? {
        val element: JsonElement =
            when (result) {
                is JsonElement -> {
                    result
                }

                is Map<*, *> -> {
                    anyToJsonElement(result)
                }

                is List<*> -> {
                    JsonArray(result.map { anyToJsonElement(it) })
                }

                else -> {
                    val str = result.toString()
                    try {
                        json.parseToJsonElement(str)
                    } catch (_: Exception) {
                        return null
                    }
                }
            }
        if (element !is JsonObject || !element.containsKey("sessions")) {
            return null
        }
        return json.decodeFromJsonElement(serializer<ActiveSessionsResponse>(), element)
    }

    @Suppress("UNCHECKED_CAST")
    internal fun anyToJsonElement(value: Any?): JsonElement =
        when (value) {
            null -> {
                JsonNull
            }

            is JsonElement -> {
                value
            }

            is Map<*, *> -> {
                JsonObject(
                    (value as Map<String, Any?>).mapValues { (_, v) -> anyToJsonElement(v) },
                )
            }

            is List<*> -> {
                JsonArray(value.map { anyToJsonElement(it) })
            }

            is String -> {
                JsonPrimitive(value)
            }

            is Boolean -> {
                JsonPrimitive(value)
            }

            is Number -> {
                JsonPrimitive(value)
            }

            else -> {
                JsonPrimitive(value.toString())
            }
        }
}

/**
 * Production implementation of [SessionLiveStatusSource] backed by [HermesWsClient].
 */
class HermesSessionLiveStatusSource(
    private val rpcRequest: suspend () -> Any? = {
        HermesWsClient.call(
            RpcMethods.SESSION_ACTIVE_LIST,
            SessionActiveListParams(),
            suppressErrorEvent = true,
        )
    },
    private val rosterRequest: suspend () -> Any? = {
        HermesWsClient.call(RpcMethods.SUBAGENT_ROSTER, SubagentRosterParams, suppressErrorEvent = true)
    },
    /** The current board's full cards (they carry `session_id`): empty when there is no board, null when the read fails. */
    private val boardRequest: suspend () -> List<KanbanColumn>? = { readCurrentBoard() },
    eventsProvider: () -> Flow<WsEvent> = { HermesWsClient.events },
    connectionStatusProvider: () -> StateFlow<ConnectionStatus> = { HermesWsClient.connectionStatus },
) : SessionLiveStatusSource {
    override val events: Flow<WsEvent> by lazy { eventsProvider() }
    override val connectionStatus: StateFlow<ConnectionStatus> by lazy { connectionStatusProvider() }

    override suspend fun fetchActiveSessionsSnapshot(): LiveSessionSnapshot? =
        try {
            val raw = rpcRequest()
            SessionLiveStatusDecoder.decodeSnapshot(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    override suspend fun fetchLiveWorkRoster(): LiveWorkRoster =
        try {
            SubagentRosterDecoder.decode(rosterRequest())?.let { LiveWorkRoster.Counts(it) }
                ?: LiveWorkRoster.Unavailable
        } catch (e: CancellationException) {
            throw e
        } catch (e: HermesWsClient.HermesRpcException) {
            if (e.code == METHOD_NOT_FOUND) LiveWorkRoster.Unsupported else LiveWorkRoster.Unavailable
        } catch (_: Exception) {
            LiveWorkRoster.Unavailable
        }

    override suspend fun fetchBoardWork(): Map<String, LiveWorkCounts>? =
        try {
            boardRequest()?.let(BoardLiveWork::countBySession)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private companion object {
        /** JSON-RPC "method not found": a gateway older than v0.22.6 has no `subagent.roster`. */
        const val METHOD_NOT_FOUND = -32601
    }
}

/**
 * Reads the current board only when the scope is known to have one. Unknown presence is probed once through
 * `GET /boards`, which records it, so a gateway without Kanban costs one probe, not a failing board read per poll.
 * Returns no columns when there is no board, and null when presence is still unknown or the read fails.
 */
internal suspend fun readCurrentBoard(
    scope: DataScope? = AuthManager.currentDataScope(),
    probeBoards: suspend () -> NetworkResult<KanbanBoardsResponse> = {
        safeApiRead { ApiClient.kanbanApi.getBoards() }
    },
    readBoard: suspend () -> NetworkResult<KanbanBoardResponse> = { safeApiRead { ApiClient.kanbanApi.getBoard() } },
): List<KanbanColumn>? {
    if (scope == null) return null
    if (KanbanBoardPresenceCache.knownFor(scope) == null) {
        // Only an answer is recorded: a 404 means no Kanban plugin, other failures are retried on the next refresh.
        when (val probe = probeBoards()) {
            is NetworkResult.Success -> {
                KanbanBoardPresenceCache.record(scope, probe.data.boards.isNotEmpty())
            }

            is NetworkResult.Failure -> {
                if ((probe.error as? NetworkError.Http)?.code == HTTP_NOT_FOUND) {
                    KanbanBoardPresenceCache.record(scope, false)
                }
            }
        }
    }
    when (KanbanBoardPresenceCache.knownFor(scope)) {
        null -> return null
        false -> return emptyList()
        true -> Unit
    }
    return (readBoard() as? NetworkResult.Success)?.data?.columns
}

private const val HTTP_NOT_FOUND = 404
