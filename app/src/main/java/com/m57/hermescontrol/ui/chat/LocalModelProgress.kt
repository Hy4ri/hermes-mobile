package com.m57.hermescontrol.ui.chat

/**
 * Determinate local-model progress parsed from gateway `thinking.delta` or
 * session-resume `wait_notice` frames emitted by `hermes-agent`
 * (`agent/chat_completion_local._managed_local_load_notice` and
 * `agent/chat_completion_stream_monitor._show_prompt_progress`).
 */
sealed interface LocalModelProgress {
    /** Real 0..100 percent from llama-server, or null when the server omitted a total. */
    val percent: Int?

    /** Cold weight load into VRAM/RAM (`⏳ loading <model> into memory — 43% ...`). */
    data class LoadingModel(
        val model: String,
        override val percent: Int,
    ) : LocalModelProgress

    /** Prompt prefill before the first generated token (`⚙ processing prompt — 31%` or percentless). */
    data class ProcessingPrompt(
        override val percent: Int?,
    ) : LocalModelProgress
}

private val LOAD_MODEL_REGEX =
    Regex("""^⏳\uFE0F?\s*loading\s+(.+?)\s+into memory\s+—\s+(\d{1,3})%""", RegexOption.IGNORE_CASE)

private val PROCESS_PROMPT_REGEX =
    Regex("""^⚙\uFE0F?\s*processing prompt(?:\s+—\s+(\d{1,3})%)?""", RegexOption.IGNORE_CASE)

private val NETWORK_WAIT_REGEX =
    Regex("""^🌐\s*waiting for network\s+—\s+can't reach (\S+?)\.(?:\s|$)""", RegexOption.IGNORE_CASE)

/**
 * Extracts the unreachable host from a `🌐 Waiting for network` frame
 * (`agent/turn_recovery_autorecover._announce_wait`), or returns null for every other frame.
 *
 * Mirrors Desktop's `parseNetworkWait` (`apps/desktop/src/store/provider-wait.ts`).
 */
fun parseNetworkWaitHost(text: String): String? {
    val value = text.trim()
    if (value.isEmpty()) return null
    return NETWORK_WAIT_REGEX
        .find(value)
        ?.groupValues
        ?.getOrNull(1)
        ?.takeIf { it.isNotEmpty() }
}

/**
 * Parses a managed-local model load or prompt prefill wait frame into structured
 * progress, or returns null for every other `thinking.delta` frame (kawaii spinner
 * rewrites, generic wait notices, empty clears).
 *
 * Mirrors Desktop's `parseModelLoadWait` (`apps/desktop/src/store/provider-wait.ts`).
 */
fun parseLocalModelProgress(text: String): LocalModelProgress? {
    val value = text.trim()
    if (value.isEmpty()) return null

    LOAD_MODEL_REGEX.find(value)?.let { match ->
        val model = match.groupValues[1].trim()
        val pct = match.groupValues[2].toIntOrNull()?.coerceIn(0, 100) ?: return null
        if (model.isNotEmpty()) {
            return LocalModelProgress.LoadingModel(model = model, percent = pct)
        }
    }

    PROCESS_PROMPT_REGEX.find(value)?.let { match ->
        val rawPct = match.groupValues[1]
        val pct =
            if (rawPct.isEmpty()) {
                null
            } else {
                rawPct.toIntOrNull()?.coerceIn(0, 100)
            }
        return LocalModelProgress.ProcessingPrompt(percent = pct)
    }

    return null
}
