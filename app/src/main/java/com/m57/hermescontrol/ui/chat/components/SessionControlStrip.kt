package com.m57.hermescontrol.ui.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.ws.contract.GoalSnapshot
import com.m57.hermescontrol.data.ws.contract.LoopSnapshot
import com.m57.hermescontrol.data.ws.contract.SessionControlSnapshot
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.chat.SessionControlUiState
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator

/**
 * Unobtrusive glanceable strip shown in `ChatScreen` when the active session has a live
 * goal, loop, or legacy heartbeat (#1247). Tapping opens [SessionControlSheet].
 */
@Composable
internal fun SessionControlStrip(
    state: SessionControlUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot = state.snapshot
    val visible = snapshot?.hasAny == true
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier,
    ) {
        if (snapshot == null || !snapshot.hasAny) return@AnimatedVisibility
        val summary = buildStripSummary(snapshot)
        val layoutDirection = LocalLayoutDirection.current
        val statusColors = LocalHermesStatusColors.current
        val isPaused = summary.status.equals("paused", ignoreCase = true)
        val isBusyAction = state.pendingAction != null
        val tint =
            if (isPaused) {
                statusColors.warning
            } else {
                MaterialTheme.colorScheme.primary
            }

        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onClick)
                    .testTag("session_control_strip"),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp,
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isBusyAction) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = tint,
                    )
                } else {
                    Icon(
                        imageVector = summary.icon,
                        contentDescription = summary.kindLabel,
                        modifier = Modifier.size(16.dp),
                        tint = tint,
                    )
                }

                Text(
                    text = summary.headline,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                summary.meta?.let { meta ->
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }

                if (snapshot.activeCount > 1) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.session_control_more_badge, snapshot.activeCount - 1),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = stringResource(R.string.session_control_sheet_title),
                    modifier =
                        Modifier
                            .size(18.dp)
                            .scale(
                                scaleX = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f,
                                scaleY = 1f,
                            ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private data class StripSummary(
    val icon: ImageVector,
    val kindLabel: String,
    val headline: String,
    val status: String,
    val meta: String?,
)

@Composable
private fun buildStripSummary(snapshot: SessionControlSnapshot): StripSummary {
    snapshot.goal?.let { goal ->
        val kindLabel = stringResource(R.string.session_control_goal_label)
        val title = goal.title.trim().ifEmpty { kindLabel }
        val turns =
            if (goal.maxTurns > 0) {
                stringResource(R.string.session_control_turns_ratio, goal.turnsUsed, goal.maxTurns)
            } else {
                stringResource(R.string.session_control_turns_count, goal.turnsUsed)
            }
        val statusTag = goal.status.trim().takeIf { it.isNotEmpty() }
        val meta = listOfNotNull(statusTag, turns).joinToString(" · ")
        return StripSummary(
            icon = Icons.Outlined.Flag,
            kindLabel = kindLabel,
            headline = title,
            status = goal.status,
            meta = meta,
        )
    }

    snapshot.loop?.let { loop ->
        val kindLabel = stringResource(R.string.session_control_loop_label)
        val prompt = loop.prompt.trim().ifEmpty { kindLabel }
        val ticks =
            if (loop.maxTicks > 0) {
                stringResource(R.string.session_control_ticks_ratio, loop.ticksFired, loop.maxTicks)
            } else {
                stringResource(R.string.session_control_ticks_count, loop.ticksFired)
            }
        val statusTag = loop.status.trim().takeIf { it.isNotEmpty() }
        val meta = listOfNotNull(statusTag, ticks).joinToString(" · ")
        return StripSummary(
            icon = Icons.Outlined.Repeat,
            kindLabel = kindLabel,
            headline = prompt,
            status = loop.status,
            meta = meta,
        )
    }

    val hb = snapshot.heartbeat!!
    val kindLabel = stringResource(R.string.session_control_heartbeat_label)
    val prompt = hb.prompt.trim().ifEmpty { kindLabel }
    val fires = stringResource(R.string.session_control_fires_count, hb.fireCount)
    val statusTag = hb.status.trim().takeIf { it.isNotEmpty() }
    val meta = listOfNotNull(statusTag, fires).joinToString(" · ")
    return StripSummary(
        icon = Icons.Outlined.FavoriteBorder,
        kindLabel = kindLabel,
        headline = prompt,
        status = hb.status,
        meta = meta,
    )
}

@Preview(name = "Strip Goal + Loop Light", showBackground = true)
@Composable
private fun SessionControlStripPreviewLight() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        SessionControlStrip(
            state =
                SessionControlUiState(
                    snapshot =
                        SessionControlSnapshot(
                            goal =
                                GoalSnapshot(
                                    title = "Ship session control parity for mobile",
                                    status = "active",
                                    turnsUsed = 4,
                                    maxTurns = 20,
                                ),
                            loop =
                                LoopSnapshot(
                                    prompt = "Watch CI status every 2 minutes",
                                    status = "active",
                                    ticksFired = 3,
                                    maxTicks = 10,
                                ),
                        ),
                ),
            onClick = {},
        )
    }
}

@Preview(name = "Strip Paused Dark", showBackground = true)
@Composable
private fun SessionControlStripPreviewDark() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        SessionControlStrip(
            state =
                SessionControlUiState(
                    snapshot =
                        SessionControlSnapshot(
                            loop =
                                LoopSnapshot(
                                    prompt = "Check deploy health on staging",
                                    status = "paused",
                                    ticksFired = 5,
                                ),
                        ),
                ),
            onClick = {},
        )
    }
}
