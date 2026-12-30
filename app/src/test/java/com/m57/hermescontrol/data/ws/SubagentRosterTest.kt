package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.KanbanBoard
import com.m57.hermescontrol.data.model.KanbanBoardResponse
import com.m57.hermescontrol.data.model.KanbanBoardsResponse
import com.m57.hermescontrol.data.model.KanbanColumn
import com.m57.hermescontrol.data.model.KanbanTask
import com.m57.hermescontrol.data.model.LiveWorkCounts
import com.m57.hermescontrol.data.model.LiveWorkRoster
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.notification.KanbanBoardPresenceCache
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `subagent.roster` decoding and the -32601 fallback (#387). */
class SubagentRosterTest {
    private fun source(
        board: suspend () -> List<KanbanColumn>? = { null },
        request: suspend () -> Any?,
    ) = HermesSessionLiveStatusSource(
        rpcRequest = { null },
        rosterRequest = request,
        boardRequest = board,
        eventsProvider = { MutableSharedFlow() },
        connectionStatusProvider = { MutableStateFlow(ConnectionStatus.CONNECTED) },
    )

    private val boardWithOpenCard: suspend () -> List<KanbanColumn>? = {
        listOf(
            KanbanColumn("running", listOf(KanbanTask(id = "t1", title = "x", status = "running", sessionId = "chat"))),
        )
    }

    @Test
    fun `board work counts open cards per conversation`() =
        runBlocking {
            assertEquals(
                mapOf("chat" to LiveWorkCounts(boardCards = 1, boardWorking = 1)),
                source(board = boardWithOpenCard) { error("roster not read") }.fetchBoardWork(),
            )
        }

    @Test
    fun `a gateway without the roster still reports board cards`() =
        runBlocking {
            val source =
                source(board = boardWithOpenCard) { throw HermesWsClient.HermesRpcException("x", code = -32601) }
            assertEquals(LiveWorkRoster.Unsupported, source.fetchLiveWorkRoster())
            assertEquals(mapOf("chat" to LiveWorkCounts(boardCards = 1, boardWorking = 1)), source.fetchBoardWork())
        }

    @Test
    fun `a failed board read is null and no board is empty`() =
        runBlocking {
            assertNull(
                source(board = { throw IllegalStateException("kanban plugin missing") }) { null }.fetchBoardWork(),
            )
            assertNull(source(board = { null }) { null }.fetchBoardWork())
            assertEquals(emptyMap<String, LiveWorkCounts>(), source(board = { emptyList() }) { null }.fetchBoardWork())
        }

    @Test
    fun `the board probe records a gateway without Kanban and retries other failures`() =
        runBlocking {
            KanbanBoardPresenceCache.resetForTest()
            val scope = DataScope("gateway", "https://agent.example", "default", 1)
            var probes = 0
            var reads = 0
            val board: suspend () -> NetworkResult<KanbanBoardResponse> = {
                reads++
                NetworkResult.Success(KanbanBoardResponse())
            }

            fun failing(code: Int): suspend () -> NetworkResult<KanbanBoardsResponse> =
                {
                    probes++
                    NetworkResult.Failure(NetworkError.Http(code, "x"))
                }

            // A 5xx is not an answer: presence stays unknown and the next refresh probes again.
            assertNull(readCurrentBoard(scope, failing(500), board))
            assertNull(KanbanBoardPresenceCache.knownFor(scope))
            // A 404 means no Kanban plugin: recorded, so later refreshes send nothing.
            assertEquals(emptyList<KanbanColumn>(), readCurrentBoard(scope, failing(404), board))
            assertEquals(emptyList<KanbanColumn>(), readCurrentBoard(scope, failing(404), board))
            assertEquals(2, probes)
            assertEquals(0, reads)

            KanbanBoardPresenceCache.resetForTest()
            val withBoard: suspend () -> NetworkResult<KanbanBoardsResponse> = {
                NetworkResult.Success(KanbanBoardsResponse(boards = listOf(KanbanBoard("default"))))
            }
            assertEquals(emptyList<KanbanColumn>(), readCurrentBoard(scope, withBoard, board))
            assertEquals(1, reads)
            KanbanBoardPresenceCache.resetForTest()
        }

    @Test
    fun `decode reads counts keyed by stored session id`() {
        val raw =
            Json.parseToJsonElement(
                """{"sessions":[{"session_id":"s1","subagents":2,"background":1},{"session_id":"s2","background":3}]}""",
            )
        assertEquals(
            mapOf("s1" to LiveWorkCounts(2, 1), "s2" to LiveWorkCounts(0, 3)),
            SubagentRosterDecoder.decode(raw),
        )
    }

    @Test
    fun `decode drops rows without an id or without live work`() {
        val raw =
            mapOf(
                "sessions" to
                    listOf(
                        mapOf("session_id" to "", "subagents" to 1),
                        mapOf("subagents" to 1),
                        mapOf("session_id" to "idle", "subagents" to 0, "background" to 0),
                        mapOf("session_id" to "neg", "subagents" to -4),
                        mapOf("session_id" to "ok", "subagents" to 1, "extra" to "x"),
                    ),
            )
        assertEquals(mapOf("ok" to LiveWorkCounts(subagents = 1)), SubagentRosterDecoder.decode(raw))
    }

    @Test
    fun `decode returns empty for no sessions and null for a malformed reply`() {
        assertTrue(SubagentRosterDecoder.decode(mapOf("sessions" to emptyList<Any>()))!!.isEmpty())
        assertNull(SubagentRosterDecoder.decode(null))
        assertNull(SubagentRosterDecoder.decode(mapOf("other" to 1)))
        assertNull(SubagentRosterDecoder.decode(mapOf("sessions" to "nope")))
    }

    @Test
    fun `fetch maps a reply to counts`() =
        runBlocking {
            val roster =
                source {
                    mapOf("sessions" to listOf(mapOf("session_id" to "s1", "subagents" to 1)))
                }.fetchLiveWorkRoster()
            assertEquals(LiveWorkRoster.Counts(mapOf("s1" to LiveWorkCounts(subagents = 1))), roster)
        }

    @Test
    fun `method not found means unsupported, other failures mean unavailable`() =
        runBlocking {
            assertEquals(
                LiveWorkRoster.Unsupported,
                source { throw HermesWsClient.HermesRpcException("unknown method", code = -32601) }
                    .fetchLiveWorkRoster(),
            )
            assertEquals(
                LiveWorkRoster.Unavailable,
                source { throw HermesWsClient.HermesRpcException("boom", code = 5000) }.fetchLiveWorkRoster(),
            )
            assertEquals(LiveWorkRoster.Unavailable, source { throw RuntimeException("timeout") }.fetchLiveWorkRoster())
            assertEquals(LiveWorkRoster.Unavailable, source { mapOf("bad" to 1) }.fetchLiveWorkRoster())
        }

    @Test
    fun `roster is profile scoped and in the typed contract`() {
        assertTrue(WsMethods.SUBAGENT_ROSTER in WsMethods.PROFILE_SCOPED_METHODS)
        assertTrue(GatewayContract.methods.contains(WsMethods.SUBAGENT_ROSTER))
    }
}
