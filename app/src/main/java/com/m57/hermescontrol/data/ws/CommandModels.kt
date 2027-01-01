package com.m57.hermescontrol.data.ws

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Per-command catalog metadata from `commands.catalog` (`CommandCatalogMeta`).
 */
@Serializable
data class CommandCatalogMeta(
    @SerialName("argument_mode") val argumentMode: String? = null,
    val desktop: Boolean? = null,
    @SerialName("desktop_subcommands") val desktopSubcommands: List<String>? = null,
    @SerialName("desktop_bare_only") val desktopBareOnly: Boolean? = null,
    @SerialName("slash_exec") val slashExec: String? = null,
)

/**
 * Response from `commands.catalog` RPC — full catalog of available
 * slash commands, subcommands, alias mappings, and per-command metadata.
 */
@Serializable
data class CommandCatalog(
    val pairs: List<List<String>> = emptyList(),
    val sub: Map<String, List<String>> = emptyMap(),
    val canon: Map<String, String> = emptyMap(),
    val categories: List<CommandCategory> = emptyList(),
    val meta: Map<String, CommandCatalogMeta> = emptyMap(),
    val skillCount: Double = 0.0,
    val warning: String = "",
) {
    /** Looks up [CommandCatalogMeta] for [command] (resolving aliases via [canon]). */
    fun metaFor(command: String): CommandCatalogMeta? {
        val raw =
            command
                .trim()
                .split(Regex("\\s+"), limit = 2)
                .firstOrNull()
                ?.lowercase() ?: return null
        val canonical = canon[raw]?.lowercase() ?: raw
        return meta[canonical]
            ?: meta[canonical.removePrefix("/")]
            ?: meta[raw]
            ?: meta[raw.removePrefix("/")]
    }

    /** True when the gateway restricts [command] to its bare form on local/desktop clients (#2207). */
    fun isDesktopBareOnly(command: String): Boolean {
        val entry = metaFor(command) ?: return false
        if (entry.desktopBareOnly == true) return true
        val allowed = entry.desktopSubcommands ?: return false
        return allowed.isNotEmpty() && allowed.all { it.isEmpty() }
    }
}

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
            "/mail", // client-local (cli_only); refused on authority (#2254)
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

    /**
     * True when [command] passes static [contains] but its argument form is refused by the
     * gateway catalog's `desktop_bare_only` metadata (e.g. `/suggestions accept 1`).
     */
    fun isBlockedByCatalog(
        command: String,
        catalog: CommandCatalog,
    ): Boolean {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val name = tokens.firstOrNull() ?: return false
        return tokens.size > 1 && catalog.isDesktopBareOnly(name)
    }

    /** Human-readable command label for blocklist refusal messages. */
    fun blockedLabel(
        command: String,
        catalog: CommandCatalog? = null,
    ): String {
        val tokens = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val name = tokens.firstOrNull() ?: return command
        val sub = tokens.getOrNull(1)
        return if (
            sub != null &&
            (name.equals("/reload", ignoreCase = true) || catalog?.isDesktopBareOnly(name) == true)
        ) {
            "$name $sub"
        } else {
            name
        }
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
