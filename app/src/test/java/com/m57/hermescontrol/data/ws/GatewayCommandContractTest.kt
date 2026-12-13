package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.CommandDispatchParams
import com.m57.hermescontrol.data.ws.contract.ConfigSetParams
import com.m57.hermescontrol.data.ws.contract.RpcMethod
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.data.ws.contract.SessionEventsSinceResult
import com.m57.hermescontrol.data.ws.contract.SlashExecParams
import com.m57.hermescontrol.ui.chat.SlashCommandDispatcher
import com.m57.hermescontrol.ui.chat.SlashResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Semantic contract checks for session-authority gateways (#2055 class).
 *
 * [GatewayRouteContractTest] verifies RPC method names and top-level param keys against
 * `openrpc.json`, which cannot see inside generic sub-dispatchers (`command.dispatch`,
 * `slash.exec`, `config.set`, `session.mutate`). This suite checks the semantic verbs inside
 * those RPCs against the vendored `command-parity.md` and `openrpc.json` snapshots so refused
 * commands, alias leaks, and stale legacy dispatchers fail CI before shipping.
 */
class GatewayCommandContractTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun commandParitySnapshotIsValidAndMatchesHeaderCount() {
        assertEquals(
            "Parsed row count must match header in command-parity.md",
            GatewayCommandContract.declaredRegistryCount,
            GatewayCommandContract.commands.size,
        )
        assertTrue(
            "Expected refused commands in command-parity.md",
            GatewayCommandContract.refusedCommands.isNotEmpty(),
        )
        assertEquals(GatewayCommandContract.Verdict.REFUSED, GatewayCommandContract.verdictFor("/undo")?.verdict)
        assertEquals(GatewayCommandContract.Verdict.REFUSED, GatewayCommandContract.verdictFor("/retry")?.verdict)
        assertEquals(GatewayCommandContract.Verdict.READ, GatewayCommandContract.verdictFor("/help")?.verdict)
        assertTrue(
            "Expected rewind in session.mutate operations: ${GatewayCommandContract.sessionMutateOperations}",
            "rewind" in GatewayCommandContract.sessionMutateOperations,
        )
    }

    @Test
    fun hardcodedCommandDispatchAndSlashExecCallSitesAreAllowedOnAuthorityRoute() =
        runTest {
            val callSites = findLiteralCommandCallSites(mainSourceRoot())
            assertTrue(
                "Expected to discover at least one literal command.dispatch / slash.exec call site",
                callSites.isNotEmpty(),
            )

            val problems = mutableListOf<String>()
            val seenTracked = mutableSetOf<String>()
            for (site in callSites) {
                val (wireMethod, wireParams) =
                    when (site.kind) {
                        CallKind.COMMAND_DISPATCH -> {
                            wireOnAuthority(
                                RpcMethods.COMMAND_DISPATCH,
                                CommandDispatchParams(name = site.command, arg = "", sessionId = SESSION),
                                backgroundScope,
                            )
                        }

                        CallKind.SLASH_EXEC -> {
                            wireOnAuthority(
                                RpcMethods.SLASH_EXEC,
                                SlashExecParams(command = site.command, sessionId = SESSION),
                                backgroundScope,
                            )
                        }
                    }

                if (wireMethod == WsMethods.COMMAND_DISPATCH || wireMethod == WsMethods.SLASH_EXEC) {
                    val entry = GatewayCommandContract.verdictFor(site.command)
                    if (entry?.verdict == GatewayCommandContract.Verdict.REFUSED) {
                        val gapKey = "${site.kind.rpcName}|${entry.primary}"
                        if (gapKey in TRACKED_CALL_SITE_GAPS) {
                            seenTracked += gapKey
                        } else {
                            val loc = "${site.file}:${site.line}"
                            problems +=
                                "$loc: ${site.kind.rpcName}(\"${site.command}\") stays on $wireMethod " +
                                "on the authority route, which refuses ${entry.primary} with " +
                                "4001 unsupported_command (Desktop: ${entry.desktop} | Ink: ${entry.ink})"
                        }
                    }
                } else {
                    val schemaProblems =
                        GatewayContract.routeParamProblems(
                            wireMethod,
                            wireParams.keys,
                            authority = true,
                        )
                    schemaProblems.forEach { problems += "${site.file}:${site.line}: $it" }
                    if (wireMethod == WsMethods.SESSION_MUTATE) {
                        val op = (wireParams["operation"] as? JsonPrimitive)?.contentOrNull
                        if (op !in GatewayCommandContract.sessionMutateOperations) {
                            problems +=
                                "${site.file}:${site.line}: rewritten session.mutate operation '$op' is not in " +
                                "${GatewayCommandContract.sessionMutateOperations}"
                        }
                    }
                }
            }

            val stale = TRACKED_CALL_SITE_GAPS.keys - seenTracked
            stale.sorted().forEach { key ->
                problems += "Stale TRACKED_CALL_SITE_GAPS entry '$key' (${TRACKED_CALL_SITE_GAPS[key]}): remove it"
            }

            assertTrue(
                "Authority-route command.dispatch / slash.exec call-site failures:\n" +
                    problems.joinToString("\n"),
                problems.isEmpty(),
            )
        }

    @Test
    fun everyRefusedUpstreamCommandAndAliasIsHandledOrBlocked() {
        val dispatcher = SlashCommandDispatcher()
        val primaryFailures = mutableListOf<String>()
        val aliasFailures = mutableListOf<String>()
        val seenTracked = mutableSetOf<String>()

        for (entry in GatewayCommandContract.refusedCommands) {
            for (name in entry.allNames) {
                val blocked = CommandBlocklist.contains(name)
                val dispatched = dispatcher.dispatch(name)
                if (!blocked && dispatched is SlashResult.RpcDispatch) {
                    if (name in TRACKED_COMMAND_GAPS) {
                        seenTracked += name
                        continue
                    }
                    val detail =
                        buildString {
                            append(name)
                            if (name != entry.primary) append(" (alias of ${entry.primary})")
                            append(" -> RpcDispatch (4001 unsupported_command on authority)")
                            append(" [Desktop: ${entry.desktop} | Ink: ${entry.ink}]")
                        }
                    if (name == entry.primary) {
                        primaryFailures += detail
                    } else {
                        aliasFailures += detail
                    }
                }
            }
        }

        // Also verify explicit CommandBlocklist pass-through exceptions against the upstream verdict.
        val reloadVerdict = GatewayCommandContract.verdictFor("/reload")
        val subcommandFailures = mutableListOf<String>()
        if (reloadVerdict?.verdict == GatewayCommandContract.Verdict.REFUSED) {
            for (sub in listOf("/reload mcp", "/reload skills")) {
                if (!CommandBlocklist.contains(sub) && dispatcher.dispatch(sub) is SlashResult.RpcDispatch) {
                    if (sub in TRACKED_COMMAND_GAPS) {
                        seenTracked += sub
                    } else {
                        subcommandFailures +=
                            "$sub -> CommandBlocklist allows pass-through to RpcDispatch, " +
                            "but /reload is REFUSED on authority"
                    }
                }
            }
        }

        val stale = (TRACKED_COMMAND_GAPS.keys - seenTracked).sorted()
        val allFailures =
            buildList {
                if (primaryFailures.isNotEmpty()) {
                    add("Primary refused commands falling through to RpcDispatch (${primaryFailures.size}):")
                    addAll(primaryFailures.map { "  - $it" })
                }
                if (aliasFailures.isNotEmpty()) {
                    add("Refused command aliases leaking through to RpcDispatch (${aliasFailures.size}):")
                    addAll(aliasFailures.map { "  - $it" })
                }
                if (subcommandFailures.isNotEmpty()) {
                    add("Blocklist subcommand pass-throughs hitting refused parent (${subcommandFailures.size}):")
                    addAll(subcommandFailures.map { "  - $it" })
                }
                if (stale.isNotEmpty()) {
                    add("Stale TRACKED_COMMAND_GAPS entries (fixed upstream or in app; remove them):")
                    addAll(stale.map { "  - $it (${TRACKED_COMMAND_GAPS[it]})" })
                }
            }

        assertTrue(allFailures.joinToString("\n"), allFailures.isEmpty())
    }

    @Test
    fun sessionMutateOperationsAndConfigSetKeysMatchAuthorityContract() =
        runTest {
            val mutations = SessionMutations()
            mutations.adoptEvent(
                type = "session.info",
                sessionId = SESSION,
                payload = JsonObject(mapOf("revision" to JsonPrimitive(1))),
            )

            val legacySamples =
                listOf(
                    WsMethods.SESSION_TITLE to
                        JsonObject(mapOf("session_id" to JsonPrimitive(SESSION), "title" to JsonPrimitive("t"))),
                    WsMethods.SESSION_ARCHIVE to
                        JsonObject(mapOf("session_id" to JsonPrimitive(SESSION), "archived" to JsonPrimitive(true))),
                    WsMethods.SESSION_COMPRESS to
                        JsonObject(mapOf("session_id" to JsonPrimitive(SESSION))),
                    WsMethods.SESSION_DELETE to
                        JsonObject(mapOf("session_id" to JsonPrimitive(SESSION))),
                    WsMethods.SESSION_WORKSPACE_MOVE to
                        JsonObject(mapOf("session_key" to JsonPrimitive(SESSION), "cwd" to JsonPrimitive("/tmp"))),
                    WsMethods.SESSION_BRANCH to
                        JsonObject(mapOf("session_id" to JsonPrimitive(SESSION))),
                    WsMethods.SESSION_BRANCH_WHOLE to
                        JsonObject(mapOf("session_id" to JsonPrimitive(SESSION))),
                    WsMethods.CONFIG_SET to
                        JsonObject(
                            mapOf(
                                "session_id" to JsonPrimitive(SESSION),
                                "key" to JsonPrimitive("model"),
                                "value" to JsonPrimitive("claude-sonnet-4-5"),
                            ),
                        ),
                )

            val problems = mutableListOf<String>()
            for ((method, params) in legacySamples) {
                val prepared = mutations.prepare(method, params, generation = 1)
                assertNotNull("Expected SessionMutations.prepare to rewrite $method", prepared)
                val op = (prepared!!["operation"] as? JsonPrimitive)?.contentOrNull
                if (op !in GatewayCommandContract.sessionMutateOperations) {
                    problems +=
                        "SessionMutations.prepare($method) produced unknown operation '$op' " +
                        "(contract: ${GatewayCommandContract.sessionMutateOperations})"
                }
                problems +=
                    GatewayContract.routeParamProblems(WsMethods.SESSION_MUTATE, prepared.keys, authority = true)
            }

            // Session-scoped config.set key="model" is refused with use_session_mutation_model on authority
            // and must always be rewritten to session.mutate(operation="model").
            val (modelMethod, modelWireParams) =
                wireOnAuthority(
                    RpcMethods.CONFIG_SET,
                    ConfigSetParams(key = "model", value = "claude-sonnet-4-5", sessionId = SESSION),
                    backgroundScope,
                )
            if (modelMethod != WsMethods.SESSION_MUTATE ||
                (modelWireParams["operation"] as? JsonPrimitive)?.contentOrNull != "model"
            ) {
                problems +=
                    "config.set(key=\"model\") must rewrite to session.mutate(operation=\"model\") on authority, " +
                    "got $modelMethod with $modelWireParams"
            }

            assertTrue(problems.joinToString("\n"), problems.isEmpty())
        }

    private fun <P, R> wireOnAuthority(
        method: RpcMethod<P, R>,
        params: P,
        scope: CoroutineScope,
    ): Pair<String, Map<String, JsonElement>> {
        val channel =
            RpcChannel(
                scope = scope,
                json = json,
                sendRequest = { _, _, _ -> "" },
                sendFrame = { true },
                removeQueuedMessage = {},
                onIdleCheck = {},
            )
        val tracker = ReplayTracker(scope, { SessionEventsSinceResult() }, {})
        channel.handleIncomingFrame(
            """{"method":"event","params":{"type":"gateway.ready","payload":{"session_authority":true}}}""",
            tracker,
        ) {}
        channel.handleIncomingFrame(
            """{"method":"event","params":{"type":"session.info","session_id":"$SESSION","seq":1,""" +
                """"payload":{"revision":1,"execution_generation":1}}}""",
            tracker,
        ) {}

        val request = channel.createRequest(method.name, channel.encodeParams(method, params))
        return request.method to request.params
    }

    private enum class CallKind(
        val rpcName: String,
    ) {
        COMMAND_DISPATCH(WsMethods.COMMAND_DISPATCH),
        SLASH_EXEC(WsMethods.SLASH_EXEC),
    }

    private data class LiteralCallSite(
        val file: String,
        val line: Int,
        val kind: CallKind,
        val command: String,
    )

    private fun mainSourceRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val direct = File(cwd, "src/main/java")
        if (direct.isDirectory) return direct
        val nested = File(cwd, "app/src/main/java")
        if (nested.isDirectory) return nested
        error("Could not locate app/src/main/java from user.dir=${cwd.absolutePath}")
    }

    private fun findLiteralCommandCallSites(root: File): List<LiteralCallSite> {
        val results = mutableListOf<LiteralCallSite>()
        val patterns =
            listOf(
                CallKind.COMMAND_DISPATCH to COMMAND_DISPATCH_LITERAL_RE,
                CallKind.SLASH_EXEC to SLASH_EXEC_LITERAL_RE,
            )
        root
            .walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .forEach { file ->
                val raw = file.readText()
                val stripped = stripCommentsPreservingNewlines(raw)
                val relPath = file.relativeTo(root).path
                for ((kind, regex) in patterns) {
                    regex.findAll(stripped).forEach { match ->
                        val line = stripped.substring(0, match.range.first).count { it == '\n' } + 1
                        results +=
                            LiteralCallSite(
                                file = relPath,
                                line = line,
                                kind = kind,
                                command = match.groupValues[1],
                            )
                    }
                }
            }
        return results
    }

    private fun stripCommentsPreservingNewlines(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inString = false
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            when {
                inString -> {
                    out.append(c)
                    if (c == '\\' && next != null) {
                        out.append(next)
                        i += 2
                        continue
                    }
                    if (c == '"') inString = false
                    i++
                }

                c == '"' -> {
                    inString = true
                    out.append(c)
                    i++
                }

                c == '/' && next == '/' -> {
                    while (i < source.length && source[i] != '\n') i++
                }

                c == '/' && next == '*' -> {
                    i += 2
                    while (i < source.length) {
                        if (source[i] == '*' && source.getOrNull(i + 1) == '/') {
                            i += 2
                            break
                        }
                        if (source[i] == '\n') out.append('\n')
                        i++
                    }
                }

                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    private companion object {
        const val SESSION = "s1"

        val COMMAND_DISPATCH_LITERAL_RE =
            Regex("""CommandDispatchParams\s*\([^)]*?name\s*=\s*"([^"]+)"[^)]*?\)""", RegexOption.DOT_MATCHES_ALL)
        val SLASH_EXEC_LITERAL_RE =
            Regex("""SlashExecParams\s*\([^)]*?command\s*=\s*"([^"]+)"[^)]*?\)""", RegexOption.DOT_MATCHES_ALL)

        /**
         * Open, issue-tracked hardcoded call-site gaps. Any entry that stops failing breaks CI
         * so it must be removed as soon as the issue is fixed.
         */
        val TRACKED_CALL_SITE_GAPS =
            mapOf(
                "command.dispatch|/undo" to "#2055: ChatViewModel.performUndo still sends command.dispatch(\"undo\")",
            )

        /**
         * Open, issue-tracked command/alias fallthrough gaps. Any entry that stops failing breaks CI
         * so it must be removed as soon as the issue is fixed.
         */
        val TRACKED_COMMAND_GAPS =
            mapOf(
                "/retry" to "#2055: missing canonical retry route",
                "/agents" to "#2058: missing canonical agents route",
                "/tasks" to "#2058: alias of /agents",
                "/backup" to "#2058: missing canonical/local backup route or blocklist entry",
                "/bg" to "#2058: missing prompt.background route",
                "/palette" to "#2058: missing local palette route or blocklist entry",
                "/reload mcp" to "#2058: CommandBlocklist allows pass-through to refused /reload",
                "/reload skills" to "#2058: CommandBlocklist allows pass-through to refused /reload",
                "/reset" to "#2058: alias of /new missing from SlashCommandDispatcher",
                "/rewind" to "#2058: missing local rewind route or blocklist entry",
                "/rollback" to "#2058: missing rollback.* route",
                "/steer" to "#2058: missing canonical steer route",
                "/s" to "#2058: alias of /steer",
                "/wake" to "#2058: missing local wake route or blocklist entry",
                "/compose" to "#2059: alias of blocked /prompt",
                "/discard" to "#2059: unblocked terminal-only command",
                "/exit" to "#2059: alias of blocked /quit",
                "/learning" to "#2059: alias of blocked /journey",
                "/mcp" to "#2059: unblocked terminal-only command",
                "/memory-graph" to "#2059: alias of blocked /journey",
                "/mute" to "#2059: unblocked messaging-only command",
                "/restart" to "#2059: unblocked messaging-only command",
                "/sb" to "#2059: alias of blocked /statusbar",
                "/sethome" to "#2059: unblocked messaging-only command",
                "/start" to "#2059: unblocked messaging-only command",
                "/topic" to "#2059: unblocked messaging-only command",
                "/ts" to "#2059: alias of blocked /timestamps",
                "/worktree" to "#2059: unblocked terminal-only command",
            )
    }
}
