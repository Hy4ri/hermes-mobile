package com.m57.hermescontrol.ui.chat.statusbar

/**
 * One readout in the persistent chat status bar.
 *
 * [id] is stable and doubles as the test-tag suffix (`chat_status_chip_<id>`)
 * and the `Log.d` key when the chip degrades or drops. [contentDescription]
 * is the accessibility announcement for the chip.
 *
 * [onClick] is null for read-only chips (v1 rule: the bar carries no tap
 * targets). The model chip is the one deliberate exception: it replaces the
 * composer's model pill, so it inherits that pill's open-model-picker action.
 */
data class StatusBarChip(
    val id: String,
    val text: String,
    val contentDescription: String,
    val onClick: (() -> Unit)? = null,
    /** Renders in the warning colour — e.g. the spend chip on a low balance. */
    val warning: Boolean = false,
)

/**
 * Chip kinds in drop-priority order (index = priority; lower never drops
 * before higher). Connection and model never drop; context drops before
 * spend. See [projectStatusBarChips].
 */
enum class StatusBarChipKind(
    val id: String,
) {
    CONNECTION("connection"),
    MODEL("model"),
    CONTEXT("context"),
    TPS("tps"),
    CACHE("cache"),
    SPEND("spend"),
}
