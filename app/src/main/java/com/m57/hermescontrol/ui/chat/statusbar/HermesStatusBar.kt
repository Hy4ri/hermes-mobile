package com.m57.hermescontrol.ui.chat.statusbar

import android.util.Log
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val TAG = "HermesStatusBar"

/** Fixed height of the chip row above the composer. */
val statusBarRowHeight = 28.dp

/** Every chip renders at this height so the row reads as one consistent band. */
val statusBarChipHeight = 24.dp

/**
 * The model chip's fixed width as a fraction of the row — independent of the
 * model name's length (the name scrolls inside it). At ~387 dp this is
 * ~77 dp, roughly half the width the full-name pill used to take.
 */
private const val MODEL_CHIP_ROW_FRACTION = 0.2f

val statusBarModelChipMinWidth = 64.dp
val statusBarModelChipMaxWidth = 120.dp

/**
 * The persistent chat status readout: one thin row of read-only chips
 * (connection, model, context, throughput, cache, spend) with progressive
 * reveal — chips drop by priority as width runs out, never ellipsized.
 *
 * Read-only v1: no tap targets, no popovers. Each chip carries a
 * `contentDescription` and a `chat_status_chip_<id>` test tag.
 *
 * Every projected chip is measured every pass via [SubcomposeLayout]:
 * dropped chips compose into the measurement pass only (never placed), so
 * their widths stay known and they can return when space frees up without
 * reserving a visible slot or a gap.
 *
 * A bar that is ON but has no data renders a single "no data" chip and logs
 * the per-chip reasons, so it is visibly distinguishable from a bar that is
 * OFF (zero height) — silence never renders without a trace.
 */
@Composable
fun HermesStatusBar(
    projection: StatusBarProjection,
    modifier: Modifier = Modifier,
    /**
     * When set (fixed-height placements B/C), the row is clipped to this
     * height so the row cannot grow past the strip.
     */
    visibleHeightLimit: Dp? = null,
) {
    val density = LocalDensity.current
    // Measured widths (px) for every chip the projection produced, kept
    // across fits so a chip re-added when space frees up does not jitter.
    val chipWidthsPx = remember { mutableStateMapOf<String, Int>() }
    var rowWidthPx by remember { mutableStateOf(0) }
    val gapPx = with(density) { 6.dp.roundToPx() }

    // Log omitted chips once per reason set — never render silence silently.
    LaunchedEffect(projection.diagnostics) {
        projection.diagnostics.forEach { (id, reason) ->
            Log.d(TAG, "chip '$id' omitted: $reason")
        }
    }

    val fittedIds =
        remember(projection.chips, chipWidthsPx.toMap(), rowWidthPx) {
            val widthsDp = chipWidthsPx.mapValues { (_, px) -> with(density) { px.toDp().value.toDouble() } }
            fitStatusBarChips(
                chips = projection.chips,
                chipWidthsDp = widthsDp,
                measure = with(density) { rowWidthPx.toDp().value.toDouble() },
                gapDp = with(density) { gapPx.toDp().value.toDouble() },
            ).map { it.id }.toSet()
        }

    val rowModifier =
        if (visibleHeightLimit != null) {
            modifier
                .fillMaxWidth()
                .height(visibleHeightLimit)
                .clipToBounds()
                .padding(horizontal = 12.dp)
                .onSizeChanged { size -> rowWidthPx = size.width }
        } else {
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .onSizeChanged { size -> rowWidthPx = size.width }
        }

    SubcomposeLayout(modifier = rowModifier) { constraints ->
        val chipConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        // The model chip has a FIXED width independent of the text: about a
        // fifth of the row (roughly half the width the old full-name pill
        // took), clamped so a phone-width row stays readable. Longer names
        // scroll horizontally inside the chip.
        val modelWidthPx =
            with(density) {
                if (constraints.maxWidth == Constraints.Infinity) {
                    statusBarModelChipMaxWidth.roundToPx()
                } else {
                    (constraints.maxWidth * MODEL_CHIP_ROW_FRACTION)
                        .roundToInt()
                        .coerceIn(statusBarModelChipMinWidth.roundToPx(), statusBarModelChipMaxWidth.roundToPx())
                }
            }

        val chipHeightPx = with(density) { statusBarChipHeight.roundToPx() }

        fun chipConstraintsFor(id: String): Constraints =
            if (id == StatusBarChipKind.MODEL.id) {
                chipConstraints.copy(minWidth = modelWidthPx, maxWidth = modelWidthPx)
            } else {
                chipConstraints
            }

        // Measure every projected chip (visible or dropped) so widths are
        // known before the fit decides who stays. Dropped chips are never
        // placed, so they cost nothing on screen.
        val measuredWidths =
            projection.chips.associate { chip ->
                chip.id to
                    subcompose("measure-${chip.id}") {
                        // Measurement pass only — no auto-scroll here so a
                        // dropped chip is not animating invisibly.
                        StatusBarChipView(chip = chip, autoScroll = false)
                    }.first().measure(chipConstraintsFor(chip.id)).width
            }
        measuredWidths.forEach { (id, width) ->
            if (chipWidthsPx[id] != width) chipWidthsPx[id] = width
        }

        val visibleChips = projection.chips.filter { it.id in fittedIds }
        val placeables =
            visibleChips.map { chip ->
                subcompose("visible-${chip.id}") {
                    StatusBarChipView(chip = chip, autoScroll = true)
                }.first().measure(chipConstraintsFor(chip.id).copy(minHeight = chipHeightPx, maxHeight = chipHeightPx))
            }

        val emptyPlaceable =
            if (visibleChips.isEmpty()) {
                subcompose("empty") {
                    Text(
                        text = "no data",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .testTag("chat_status_bar_empty")
                                .semantics { contentDescription = "Status bar: no data yet" },
                    )
                }.first().measure(chipConstraints)
            } else {
                null
            }

        val rowHeight =
            (placeables.maxOfOrNull { it.height } ?: 0)
                .coerceAtLeast(emptyPlaceable?.height ?: 0)
                .coerceAtLeast(1)

        layout(constraints.maxWidth.coerceAtLeast(0), rowHeight) {
            val rowWidth = constraints.maxWidth.coerceAtLeast(0)
            var x = 0
            visibleChips.forEachIndexed { index, chip ->
                val placeable = placeables[index]
                val y = (rowHeight - placeable.height) / 2
                if (chip.id == StatusBarChipKind.SPEND.id) {
                    // Anchored to the row's right edge (inside the width) so
                    // the balance never runs off-screen.
                    placeable.placeRelative(rowWidth - placeable.width, y)
                } else {
                    placeable.placeRelative(x, y)
                    x += placeable.width + gapPx
                }
            }
            emptyPlaceable?.placeRelative(0, (rowHeight - emptyPlaceable.height) / 2)
        }
    }
}

private const val AUTO_SCROLL_END_PAUSE_MS = 1_500L
private const val AUTO_SCROLL_MIN_TRAVEL_MS = 12_000L
private const val AUTO_SCROLL_MAX_TRAVEL_MS = 30_000L

/** Deliberately slow (1/10 of the first pass): ~120 s per 1000 dp of travel. */
private const val AUTO_SCROLL_MS_PER_DP = 120.0

/**
 * Loops the model chip's text left → right → left while it overflows its
 * fixed width, so the full name is readable without a swipe. The loop yields
 * to a finger drag: before each leg it waits for the scroll to go idle, and
 * a chip whose text already fits does nothing.
 */
@Composable
private fun AutoScrollLoop(scrollState: ScrollState) {
    val density = LocalDensity.current
    LaunchedEffect(scrollState.maxValue) {
        val maxValue = scrollState.maxValue
        if (maxValue <= 0) return@LaunchedEffect
        val travelMs =
            with(density) { maxValue.toDp().value * AUTO_SCROLL_MS_PER_DP }
                .coerceIn(AUTO_SCROLL_MIN_TRAVEL_MS.toDouble(), AUTO_SCROLL_MAX_TRAVEL_MS.toDouble())
                .toInt()
        while (true) {
            awaitIdleScroll(scrollState)
            delay(AUTO_SCROLL_END_PAUSE_MS)
            scrollState.animateScrollTo(maxValue, tween(travelMs, easing = LinearEasing))
            awaitIdleScroll(scrollState)
            delay(AUTO_SCROLL_END_PAUSE_MS)
            scrollState.animateScrollTo(0, tween(travelMs, easing = LinearEasing))
        }
    }
}

private suspend fun awaitIdleScroll(scrollState: ScrollState) {
    while (scrollState.isScrollInProgress) delay(100)
}

@Composable
private fun StatusBarChipView(
    chip: StatusBarChip,
    /**
     * The model chip scrolls its (fixed-width) text; when true it also loops
     * left → right → left automatically so the full name is readable without
     * a swipe. A finger drag always wins: the loop waits while one is active.
     */
    autoScroll: Boolean = false,
) {
    val isConnection = chip.id == StatusBarChipKind.CONNECTION.id
    val isModel = chip.id == StatusBarChipKind.MODEL.id
    // The connection chip is a bare dot when online; non-online states add
    // a word so a red dot is never ambiguous.
    val showConnectionText = isConnection && chip.text.isNotEmpty()
    val statusColors = LocalHermesStatusColors.current
    // Tabular digits: tps/cache/cost tick every few seconds and must not make
    // the row (or the chips after them) jitter as digit widths change.
    val chipTextStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    Surface(
        modifier =
            Modifier
                .testTag("chat_status_chip_${chip.id}")
                .semantics(mergeDescendants = true) { contentDescription = chip.contentDescription }
                .then(
                    if (chip.onClick != null) {
                        Modifier.clickable(onClick = chip.onClick)
                    } else {
                        Modifier
                    },
                ),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (chip.warning) statusColors.warning else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier =
                Modifier
                    .height(statusBarChipHeight)
                    .padding(
                        horizontal =
                            when {
                                isConnection && !showConnectionText -> 6.dp
                                isModel -> 8.dp
                                else -> 10.dp
                            },
                    ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isConnection) {
                val online = chip.text.isEmpty()
                Box(
                    modifier =
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (online) statusColors.success else statusColors.error),
                )
            }
            if (!isConnection || showConnectionText) {
                if (isModel) {
                    // Compact pill with internal horizontal scroll (same
                    // affordance the composer model pill had): the full name
                    // stays reachable by swiping inside the chip.
                    val scrollState = rememberScrollState()
                    if (autoScroll) {
                        AutoScrollLoop(scrollState)
                    }
                    Text(
                        text = chip.text,
                        style = chipTextStyle,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        modifier =
                            Modifier
                                .clipToBounds()
                                .horizontalScroll(scrollState),
                    )
                } else {
                    Text(
                        text = chip.text,
                        style = chipTextStyle,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
