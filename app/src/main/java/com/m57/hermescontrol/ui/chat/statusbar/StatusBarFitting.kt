package com.m57.hermescontrol.ui.chat.statusbar

/**
 * Pure progressive-reveal fit for the status bar.
 *
 * [chipWidthsDp] maps chip id → measured width in dp (the renderer measures
 * every chip once, including dropped ones, so re-adding a chip when space
 * frees up is stable). Chips are kept in priority order.
 *
 * Connection and model are pinned: they survive the fit even when their
 * width is tight. The spend chip is reserved-first — its width (plus a gap)
 * is held back before any lower-priority chip is admitted, and it is placed
 * right-aligned at the row edge by the renderer. That ordering means a
 * tight row drops cache, then tps, before it ever drops spend — and nothing
 * is ever laid out past the row edge (the old pinning placed spend beyond
 * the screen).
 *
 * [measure] is the width available to the chip row. When it is not yet
 * known (0 or negative — pre-layout), every chip is kept; the renderer
 * re-fits on the first real measurement.
 */
fun fitStatusBarChips(
    chips: List<StatusBarChip>,
    chipWidthsDp: Map<String, Double>,
    measure: Double,
    gapDp: Double,
): List<StatusBarChip> {
    if (measure <= 0.0) return chips
    val spendChip = chips.firstOrNull { it.id == StatusBarChipKind.SPEND.id }
    val spendWidth = spendChip?.let { chipWidthsDp[it.id] }
    val spendReserve = if (spendChip != null && spendWidth != null) gapDp + spendWidth else 0.0
    val available = measure - spendReserve

    val kept = mutableListOf<StatusBarChip>()
    var used = 0.0
    for (chip in chips) {
        if (chip.id == StatusBarChipKind.SPEND.id) continue
        val width = chipWidthsDp[chip.id] ?: continue
        val required = if (kept.isEmpty()) width else used + gapDp + width
        val pinned =
            chip.id == StatusBarChipKind.CONNECTION.id || chip.id == StatusBarChipKind.MODEL.id
        if (!pinned && required > available) break
        kept += chip
        used = required
    }

    if (spendChip != null && spendWidth != null) {
        val total = if (kept.isEmpty()) spendWidth else used + gapDp + spendWidth
        // Only when it fits the row — a clipped chip is worse than a missing one.
        if (total <= measure) kept += spendChip
    }
    return kept
}

/**
 * dp needed to render [chips] whole, or null when any width is still
 * unmeasured. Used to decide whether a re-fit is even possible.
 */
fun statusBarChipsWidthDp(
    chips: List<StatusBarChip>,
    chipWidthsDp: Map<String, Double>,
    gapDp: Double,
): Double? {
    if (chips.isEmpty()) return 0.0
    var total = 0.0
    for (chip in chips) {
        val width = chipWidthsDp[chip.id] ?: return null
        total += width
    }
    return total + gapDp * (chips.size - 1)
}
