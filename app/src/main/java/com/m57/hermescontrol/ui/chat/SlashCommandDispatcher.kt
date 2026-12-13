package com.m57.hermescontrol.ui.chat

/**
 * Parses slash commands and returns a [SlashResult] describing what action
 * the ViewModel should take.
 *
 * Pure logic — no I/O, no Android dependencies.
 *
 * Only commands that MUST be handled client-side (immediate UX) are here.
 * `/fork` and `/model` are NOT sent via [SlashResult.RpcDispatch] (which maps
 * to the `command.dispatch` RPC — that RPC only knows quick/plugin/bundle/skill
 * commands and 4018s on everything else). They are real backend commands that
 * get their own results: `/fork` goes via the `session.branch_whole` RPC (with
 * fallback to `session.branch` on older gateways) and `/model`
 * via the `config.set` RPC (key="model" → gateway `_apply_model_switch`; the
 * TUI gateway's `prompt.submit` does NOT parse slash commands, so sending it as
 * a normal prompt makes the LLM treat it as text). `/update` is intercepted
 * too: the backend handler is interactive + session-exiting (confirmation modal
 * + relaunch as `hermes update`), so it can never produce the single response
 * the slash worker waits for and always dies with a 45s "slash worker timed
 * out" (issue #862). Everything else is forwarded to the backend via
 * [SlashResult.RpcDispatch].
 */
class SlashCommandDispatcher {
    fun dispatch(command: String): SlashResult {
        val parts = command.split(" ", limit = 2)
        val cmd = parts[0].lowercase()

        return when (cmd) {
            "/stop" -> {
                SlashResult.Stop
            }

            "/interrupt" -> {
                SlashResult.Interrupt
            }

            "/new", "/reset" -> {
                SlashResult.NewSession
            }

            "/fork", "/branch" -> {
                SlashResult.SessionBranch
            }

            "/model" -> {
                SlashResult.ModelSwitch
            }

            "/reasoning" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.ReasoningSwitch(level = arg)
            }

            "/update" -> {
                SlashResult.Update
            }

            "/queue", "/q" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                queueManagementVerb(arg)?.let { return SlashResult.QueueManage(it) }
                // Bubble shows the queued TEXT (prefix stripped) so the
                // optimistic user message matches the server echo exactly —
                // otherwise the transcript sync keeps both copies (logical
                // dedupe can't match "/queue foo" vs "foo") and the echoed
                // bubble lands below its answer. Bare command keeps the raw
                // text so the usage message has something to sit under.
                SlashResult.QueuePrompt(displayContent = arg.ifBlank { command })
            }

            "/resume", "/history" -> {
                SlashResult.OpenHistory
            }

            "/btw" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.SideQuestion(question = arg)
            }

            "/undo" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Undo(count = arg)
            }

            "/retry" -> {
                SlashResult.Retry
            }

            "/steer", "/s" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Steer(text = arg)
            }

            "/bg" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Background(text = arg)
            }

            "/reload" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                val tokens = arg.split(Regex("\\s+")).filter { it.isNotEmpty() }
                when (tokens.firstOrNull()?.lowercase()) {
                    "mcp" -> {
                        val flag = tokens.getOrNull(1)?.lowercase()
                        SlashResult.ReloadMcp(
                            confirm = flag == "now",
                            always = flag == "always",
                        )
                    }

                    "skills" -> {
                        SlashResult.ReloadSkills
                    }

                    else -> {
                        SlashResult.RpcDispatch
                    }
                }
            }

            "/rollback" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Rollback(arg = arg)
            }

            "/agents", "/tasks" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Agents(arg = arg)
            }

            "/compress", "/compact" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Compress(focusTopic = arg)
            }

            "/pet" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Pet(parsePetAction(arg))
            }

            "/hatch" -> {
                val arg = command.split(" ", limit = 2).getOrElse(1) { "" }.trim()
                SlashResult.Hatch(prompt = arg)
            }

            else -> {
                SlashResult.RpcDispatch
            }
        }
    }

    /**
     * CLI-only `/queue list|edit|move|remove|clear` management verbs (hermes-agent
     * `cli_loops_mixin._QUEUE_VERBS`). The gateway has no queue-management RPC, so these must not be
     * submitted as prompt text. Same disambiguation as the CLI: list-style verbs only count when alone,
     * index verbs when alone or followed by a number, so `/queue list the files` still queues a prompt.
     */
    private fun queueManagementVerb(arg: String): String? {
        val tokens = arg.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val verb = tokens.firstOrNull() ?: return null
        return when {
            verb in QUEUE_STANDALONE_VERBS && tokens.size == 1 -> verb
            verb in QUEUE_INDEX_VERBS && (tokens.size == 1 || tokens[1].toIntOrNull() != null) -> verb
            else -> null
        }
    }

    private fun parsePetAction(arg: String): PetSlashAction {
        if (arg.isBlank()) return PetSlashAction.OpenSettings
        if (arg.equals("off", ignoreCase = true)) return PetSlashAction.Disable
        val tokens = arg.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.first().equals("scale", ignoreCase = true)) {
            val raw = tokens.getOrNull(1)
            val parsed = raw?.toDoubleOrNull()
            return if (parsed != null && parsed.isFinite()) {
                PetSlashAction.SetScale(parsed)
            } else {
                PetSlashAction.InvalidScale(raw.orEmpty())
            }
        }
        // Also accept bare numeric scale shorthand (e.g. "/pet 0.5").
        if (tokens.size == 1) {
            val bareScale = tokens[0].toDoubleOrNull()
            if (bareScale != null && bareScale.isFinite()) {
                return PetSlashAction.SetScale(bareScale)
            }
        }
        return PetSlashAction.Select(slug = arg)
    }

    private companion object {
        val QUEUE_STANDALONE_VERBS = setOf("list", "ls", "show", "clear")
        val QUEUE_INDEX_VERBS = setOf("edit", "set", "rm", "remove", "delete", "del", "pop", "move")
    }
}

sealed interface PetSlashAction {
    data object OpenSettings : PetSlashAction

    data object Disable : PetSlashAction

    data class Select(
        val slug: String,
    ) : PetSlashAction

    data class SetScale(
        val scale: Double,
    ) : PetSlashAction

    data class InvalidScale(
        val raw: String,
    ) : PetSlashAction
}

/**
 * The result of dispatching a slash command.
 */
sealed class SlashResult {
    /** Interrupt the active session (client-side immediate). */
    data object Interrupt : SlashResult()

    /** Desktop `/stop`: interrupt the active turn, then kill background processes (`process.stop`). */
    data object Stop : SlashResult()

    /** Create a new session (client-side immediate). */
    data object NewSession : SlashResult()

    /** Execute through slash.exec, with command.dispatch as the desktop-compatible fallback. */
    data object RpcDispatch : SlashResult()

    /** Fork the active conversation via the session.branch WebSocket RPC. */
    data object SessionBranch : SlashResult()

    /**
     * Hot-swap the current session's model via the backend `config.set` RPC
     * (key="model" → `_apply_model_switch`). NOT command.dispatch (4018s on
     * /model) and NOT prompt.submit (LLM would treat it as text). The value
     * string carries the flags `parse_model_flags` understands:
     * `/model <model> --provider <slug> --session`.
     */
    data object ModelSwitch : SlashResult()

    /**
     * Handle `/reasoning` through the gateway's first-class config RPCs rather
     * than command.dispatch (which 4018s on it). [level] intentionally carries
     * the raw argument tail: it may be an effort, a display word
     * (`show`/`hide`/`full`/`clamp`), or include `--global` / `--session`.
     */
    data class ReasoningSwitch(
        val level: String,
    ) : SlashResult()

    /**
     * Trigger the backend update via the REST action API
     * (`POST /api/hermes/update`, the System screen's flow) and track it in
     * the shared [com.m57.hermescontrol.ui.common.ActionProgressDialog].
     * NOT sent via slash.exec — the backend `/update` handler is interactive +
     * session-exiting (confirmation modal + relaunch), so it can never produce
     * the single WS response the slash worker waits for and always times out
     * after 45s (issue #862).
     */
    data object Update : SlashResult()

    /**
     * Open the session history tab client-side (issue #864). /resume and
     * /history are CLI-flavored interactive commands the mobile gateway path
     * can't answer usefully — same class of problem as /update (#862). The
     * user picks a past session from history and resumes it from there.
     */
    data object OpenHistory : SlashResult()

    /**
     * Queue a prompt to run after the current turn. NOT command.dispatch —
     * the backend's `queue` shim (methods_tools.py) only echoes the text back
     * as a `send` payload that re-submits as a normal prompt, losing the
     * queue semantics (a busy session then REDIRECTS the live turn instead —
     * verified on-device). The ViewModel submits directly via `prompt.submit`
     * with `queued=true`, which the gateway honors as "run after, never
     * interrupt" regardless of `display.busy_input_mode`.
     *
     * [displayContent] is the optimistic user-bubble text: the queued text
     * with the command prefix stripped (or the raw command when there is no
     * argument). Matching the server echo verbatim lets the transcript sync
     * dedupe the two copies of the same logical message.
     */
    data class QueuePrompt(
        val displayContent: String,
    ) : SlashResult()

    /**
     * A `/queue` management verb (list/edit/move/remove/clear). Not supported on mobile: the gateway
     * exposes no queue-management RPC, so the ViewModel answers locally instead of queueing the text.
     */
    data class QueueManage(
        val verb: String,
    ) : SlashResult()

    /**
     * Context-aware side question about the current session (issue #1015).
     * Dispatched via the `prompt.btw` RPC. Answers without mutating the
     * session's history or invalidating prompt caching.
     */
    data class SideQuestion(
        val question: String,
    ) : SlashResult()

    /**
     * Rewind conversation turns via `session.mutate` (`operation="rewind"`) on authority
     * gateways, or legacy `command.dispatch("undo")` on older gateways (#2055).
     */
    data class Undo(
        val count: String,
    ) : SlashResult()

    /**
     * Rewind the latest user turn and resubmit it (`session.mutate` rewind + prompt submit, #2055).
     */
    data object Retry : SlashResult()

    /**
     * Steer the active turn via `session.steer` (`/steer` / `/s`, #2058).
     */
    data class Steer(
        val text: String,
    ) : SlashResult()

    /**
     * Run a background prompt via `prompt.background` (`/bg`, #2058).
     */
    data class Background(
        val text: String,
    ) : SlashResult()

    /**
     * Reload MCP servers via `reload.mcp` (`/reload mcp [now|always]`, #2058).
     */
    data class ReloadMcp(
        val confirm: Boolean = false,
        val always: Boolean = false,
    ) : SlashResult()

    /**
     * Reload skills via `skills.reload` (`/reload skills`, #2058).
     */
    data object ReloadSkills : SlashResult()

    /**
     * Inspect or restore filesystem checkpoints via `rollback.list`/`diff`/`restore` (`/rollback`, #2058).
     */
    data class Rollback(
        val arg: String,
    ) : SlashResult()

    /**
     * Inspect active subagents or pause/resume delegations via `subagent.list` / `delegation.pause`
     * (`/agents` / `/tasks`, #2058).
     */
    data class Agents(
        val arg: String,
    ) : SlashResult()

    /**
     * Compress session context via the session.compress WebSocket RPC.
     */
    data class Compress(
        val focusTopic: String,
    ) : SlashResult()

    /**
     * Client-side Petdex slash command (/pet, /pet <slug>, /pet off, /pet scale <n>).
     * Dispatched directly via pet.* RPCs or opens Pet settings without hitting prompt.submit.
     */
    data class Pet(
        val action: PetSlashAction,
    ) : SlashResult()

    /**
     * Client-side Petdex hatch command (/hatch [prompt]). Opens the pet creation screen
     * with [prompt] prefilled without hitting prompt.submit.
     */
    data class Hatch(
        val prompt: String,
    ) : SlashResult()
}
