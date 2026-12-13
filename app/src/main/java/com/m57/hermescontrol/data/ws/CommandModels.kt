package com.m57.hermescontrol.data.ws

import kotlinx.serialization.Serializable

/**
 * Response from `commands.catalog` RPC — full catalog of available
 * slash commands, subcommands, and alias mappings.
 */
@Serializable
data class CommandCatalog(
    val pairs: List<List<String>> = emptyList(),
    val sub: Map<String, List<String>> = emptyMap(),
    val canon: Map<String, String> = emptyMap(),
    val categories: List<CommandCategory> = emptyList(),
    val skillCount: Double = 0.0,
    val warning: String = "",
)

/**
 * A named category within the command catalog.
 */
@Serializable
data class CommandCategory(
    val name: String,
    val pairs: List<List<String>>,
)

/**
 * Desktop/CLI-only and TUI-only slash commands that do NOT function on mobile
 * (issue #574). Source of truth for the backend `cli_only` / TUI-only flags
 * returned by `commands.catalog`.
 *
 * Two consumers:
 * 1. The slash-command suggestion menu hides these (so users don't discover
 *    dead commands).
 * 2. [com.m57.hermescontrol.ui.chat.ChatViewModel.handleSlashCommand] blocks
 *    them at dispatch time (issue #576, deliverable #3) — a user who types one
 *    anyway gets a clear "not supported on mobile" message instead of a doomed
 *    RPC that produces TUI-only output or a confusing error.
 */
object CommandBlocklist {
    val UNSUPPORTED: Set<String> =
        setOf(
            "/clear",
            "/redraw",
            // "/history" is NOT blocked — it's handled client-side (issue
            // #864) by opening the session history tab.
            "/save",
            "/prompt",
            "/compose", // alias of /prompt (#2059)
            "/snapshot",
            "/handoff",
            "/journey",
            "/learning", // alias of /journey (#2059)
            "/memory-graph", // alias of /journey (#2059)
            "/config",
            "/statusbar",
            "/sb", // alias of /statusbar (#2059)
            "/timestamps",
            "/ts", // alias of /timestamps (#2059)
            "/verbose",
            "/skin",
            "/indicator",
            "/busy",
            "/tools",
            "/toolsets",
            "/skills",
            // "/pet" and "/hatch" are NOT blocked — handled client-side (#2005).
            "/cron",
            "/reload",
            "/browser",
            "/plugins",
            "/billing",
            "/platforms",
            "/copy",
            "/paste",
            "/image",
            "/quit",
            "/exit", // alias of /quit (#2059)
            // TUI-only & client-local CLI extras (#2058, #2059)
            "/logs",
            "/mouse",
            "/discard",
            "/mcp",
            "/worktree",
            "/rewind",
            "/backup",
            "/palette",
            "/wake",
            // Messaging-only commands (#2059)
            "/mute",
            "/restart",
            "/sethome",
            "/start",
            "/topic",
        )

    private val SUPPORTED_RELOAD_SUBCOMMANDS: Set<String> = setOf("mcp", "skills")

    /**
     * True if [command] (e.g. "/clear" or "/CLEAR arg") is blocked on mobile.
     * Bare "/reload" (CLI-only .env reload) and unknown "/reload <other>" subcommands
     * stay blocked, while "/reload mcp [now|always]", "/reload skills", and legacy
     * "/reload-mcp" / "/reload-skills" pass through.
     */
    fun contains(command: String): Boolean {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val name = tokens.firstOrNull()?.lowercase() ?: return false
        if (name == "/reload") {
            val sub = tokens.getOrNull(1)?.lowercase()
            return sub !in SUPPORTED_RELOAD_SUBCOMMANDS
        }
        return name in UNSUPPORTED
    }

    /** Human-readable command label for blocklist refusal messages. */
    fun blockedLabel(command: String): String {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val name = tokens.firstOrNull() ?: return command
        val sub = tokens.getOrNull(1)
        return if (name.equals("/reload", ignoreCase = true) && sub != null) "$name $sub" else name
    }

    /**
     * Expands supported subcommands for partially-supported commands (such as "/reload mcp"
     * and "/reload skills") and filters out unsupported entries from [catalog].
     */
    fun visibleCatalogCommands(catalog: CommandCatalog): List<String> =
        catalog.pairs
            .flatMap { pair ->
                val cmd = pair.firstOrNull() ?: return@flatMap emptyList()
                if (cmd.equals("/reload", ignoreCase = true)) {
                    val subs =
                        catalog.sub[cmd]
                            ?: catalog.sub["/reload"]
                            ?: SUPPORTED_RELOAD_SUBCOMMANDS.toList()
                    subs
                        .map { "$cmd $it" }
                        .filterNot(::contains)
                } else if (contains(cmd)) {
                    emptyList()
                } else {
                    listOf(cmd)
                }
            }
}
