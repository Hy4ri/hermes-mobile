package com.m57.hermescontrol.data.ws

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Vendored snapshot of the backend's generated gateway command parity table
 * (`apps/docs/content/en/developer-guide/gateway-command-parity.md` in hermes-agent), test-only.
 * Refresh alongside `openrpc.json` via `scripts/sync-gateway-contract.sh`; provenance is in `SOURCE`.
 */
object GatewayCommandContract {
    enum class Verdict {
        READ,
        CONTROL,
        REFUSED,
    }

    data class CommandEntry(
        val primary: String,
        val aliases: List<String>,
        val verdict: Verdict,
        val rawGatewayCell: String,
        val ink: String,
        val desktop: String,
        val notes: String,
    ) {
        val allNames: List<String> get() = listOf(primary) + aliases
    }

    private val rawMarkdown: String by lazy {
        val stream =
            requireNotNull(
                GatewayCommandContract::class.java.getResourceAsStream("/gateway-contract/command-parity.md"),
            ) {
                "gateway-contract/command-parity.md missing from test resources"
            }
        stream.bufferedReader().use { it.readText() }
    }

    val declaredRegistryCount: Int by lazy {
        val match = REGISTRY_COUNT_RE.find(rawMarkdown)
        requireNotNull(match) { "Could not parse registry count header in command-parity.md" }
        match.groupValues[1].toInt()
    }

    val commands: List<CommandEntry> by lazy {
        rawMarkdown
            .lineSequence()
            .filter { it.startsWith("| `/") }
            .mapNotNull(::parseRow)
            .toList()
    }

    val byName: Map<String, CommandEntry> by lazy {
        buildMap {
            for (entry in commands) {
                for (name in entry.allNames) {
                    put(normalizeCommand(name), entry)
                }
            }
        }
    }

    val refusedCommands: List<CommandEntry> by lazy {
        commands.filter { it.verdict == Verdict.REFUSED }
    }

    /**
     * Valid `session.mutate` operation names advertised by the vendored `openrpc.json`
     * (`x-canonical-methods` -> `session.mutate` summary).
     */
    val sessionMutateOperations: Set<String> by lazy {
        val stream =
            requireNotNull(
                GatewayCommandContract::class.java.getResourceAsStream("/gateway-contract/openrpc.json"),
            ) {
                "gateway-contract/openrpc.json missing from test resources"
            }
        val root = Json.parseToJsonElement(stream.bufferedReader().use { it.readText() }).jsonObject
        val canonical = (root["x-canonical-methods"] as? JsonArray).orEmpty().map { it.jsonObject }
        val mutate =
            requireNotNull(canonical.firstOrNull { it["name"]?.jsonPrimitive?.content == WsMethods.SESSION_MUTATE }) {
                "session.mutate missing from x-canonical-methods in openrpc.json"
            }
        val summary = mutate["summary"]?.jsonPrimitive?.content.orEmpty()
        val match = MUTATE_OPS_RE.find(summary)
        requireNotNull(match) { "Could not parse session.mutate operations from summary: $summary" }
        match.groupValues[1]
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun verdictFor(commandOrName: String): CommandEntry? = byName[normalizeCommand(commandOrName)]

    fun normalizeCommand(raw: String): String {
        val firstToken =
            raw
                .trim()
                .split(WHITESPACE_RE, limit = 2)
                .firstOrNull()
                .orEmpty()
                .lowercase()
        if (firstToken.isEmpty()) return ""
        return if (firstToken.startsWith("/")) firstToken else "/$firstToken"
    }

    private fun parseRow(line: String): CommandEntry? {
        val cols =
            line
                .split("|")
                .drop(1)
                .dropLast(1)
                .map { it.trim() }
        if (cols.size < 7) return null
        val cmdCol = cols[0]
        val gatewayCell = cols[1]
        val ink = cols[3]
        val desktop = cols[4]
        val notes = cols[6]

        val primary =
            PRIMARY_CMD_RE
                .find(cmdCol)
                ?.groupValues
                ?.get(1)
                ?.lowercase() ?: return null
        val aliases =
            ALIAS_PAREN_RE
                .findAll(cmdCol)
                .flatMap { match ->
                    match.groupValues[1]
                        .split(ALIAS_SPLIT_RE)
                        .asSequence()
                        .map { it.trim().lowercase() }
                        .filter { it.startsWith("/") }
                }.distinct()
                .toList()

        val verdict =
            when {
                gatewayCell == "refused" -> Verdict.REFUSED
                gatewayCell.startsWith("control") -> Verdict.CONTROL
                gatewayCell.startsWith("read") -> Verdict.READ
                else -> error("Unknown gateway verdict '$gatewayCell' for $primary in command-parity.md")
            }

        return CommandEntry(
            primary = primary,
            aliases = aliases,
            verdict = verdict,
            rawGatewayCell = gatewayCell,
            ink = ink,
            desktop = desktop,
            notes = notes,
        )
    }

    private val REGISTRY_COUNT_RE = Regex("""(\d+)\s+registry commands:""")
    private val PRIMARY_CMD_RE = Regex("""`(/[\w-]+)`""")
    private val ALIAS_PAREN_RE = Regex("""\(([^)]+)\)""")
    private val ALIAS_SPLIT_RE = Regex("""[,\s]+""")
    private val WHITESPACE_RE = Regex("""\s+""")
    private val MUTATE_OPS_RE = Regex("""\(([^)]+)\)""")
}
