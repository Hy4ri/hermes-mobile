package com.m57.hermescontrol.ui.bots.group

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.ws.HostedDriverStatus
import com.m57.hermescontrol.data.ws.HostedMemberActivity
import com.m57.hermescontrol.theme.LocalSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Gateway timestamps are Unix seconds, including fractional seconds, not milliseconds. */
internal fun hostedAgeSeconds(
    timestamp: Double?,
    nowMillis: Long,
): Long? {
    if (timestamp == null || !timestamp.isFinite() || timestamp < 0) return null
    return (nowMillis / 1_000.0 - timestamp).coerceAtLeast(0.0).toLong()
}

/** Collection owns the clock. Cancellation on leaving STARTED stops all ticks. */
internal fun hostedProgressClock(nowMillis: () -> Long = System::currentTimeMillis): Flow<Long> =
    flow {
        while (true) {
            emit(nowMillis())
            delay(1_000)
        }
    }

internal suspend fun collectHostedProgress(
    lifecycle: Lifecycle,
    nowMillis: () -> Long = System::currentTimeMillis,
    onTick: (Long) -> Unit,
) {
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        hostedProgressClock(nowMillis).collect(onTick)
    }
}

@Composable
internal fun HostedMemberProgress(
    driver: HostedDriverStatus?,
    owner: HostedOwner?,
    roomId: String?,
) {
    val activity = driver?.memberActivity
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val ticking =
        owner?.connected == true &&
            activity.orEmpty().any {
                it.status in setOf("running", "stopping") &&
                    (hostedAgeSeconds(it.startedAt, 0) != null || hostedAgeSeconds(it.progressAt, 0) != null)
            }
    // The identity includes timestamps: replacing an attempt resets the clock immediately.
    val now by produceState(System.currentTimeMillis(), lifecycle, owner, roomId, activity, ticking) {
        value = System.currentTimeMillis()
        if (ticking) {
            collectHostedProgress(lifecycle) { value = it }
        }
    }
    val spacing = LocalSpacing.current
    val maximumRounds = driver?.maxRounds?.takeIf { it > 0 }
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        maximumRounds?.let {
            Text(
                stringResource(R.string.hosted_round_limit, it),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (activity.isNullOrEmpty()) {
            Text(
                stringResource(
                    if (activity == null) R.string.hosted_activity_unavailable else R.string.hosted_activity_empty,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            activity.forEach { member ->
                HostedMemberActivityRow(member = member, maximumRounds = maximumRounds, now = now)
            }
        }
    }
}

@Composable
private fun HostedMemberActivityRow(
    member: HostedMemberActivity,
    maximumRounds: Int?,
    now: Long,
) {
    val spacing = LocalSpacing.current
    val active = member.status == "running" || member.status == "stopping"
    val statusColor =
        when (member.status) {
            "running" -> MaterialTheme.colorScheme.primary
            "stopping" -> MaterialTheme.colorScheme.error
            "queued" -> MaterialTheme.colorScheme.tertiary
            else -> MaterialTheme.colorScheme.outline
        }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                Text(
                    text = member.memberId,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                member.roundIndex?.takeIf { it >= 0 && it < Int.MAX_VALUE }?.let { round ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text =
                                if (maximumRounds == null) {
                                    stringResource(R.string.hosted_round, round + 1)
                                } else {
                                    stringResource(R.string.hosted_round_of, round + 1, maximumRounds)
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(
                    text =
                        when (member.status) {
                            "queued" -> stringResource(R.string.hosted_activity_queued)
                            "running" -> stringResource(R.string.hosted_activity_running)
                            "stopping" -> stringResource(R.string.hosted_activity_stopping)
                            else -> member.status
                        },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                )
            }
            val meta =
                listOfNotNull(
                    member.tool?.takeIf(String::isNotBlank)?.let { stringResource(R.string.hosted_tool, it) },
                    member.threadId?.takeIf(String::isNotBlank)?.let { stringResource(R.string.hosted_thread, it) },
                )
            if (meta.isNotEmpty()) {
                Text(
                    text = meta.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (active) {
                val timing =
                    listOfNotNull(
                        hostedAgeSeconds(member.startedAt, now)?.let {
                            stringResource(R.string.hosted_elapsed, it)
                        },
                        hostedAgeSeconds(member.progressAt, now)?.let {
                            stringResource(R.string.hosted_progress_age, it)
                        },
                    )
                if (timing.isNotEmpty()) {
                    Text(
                        text = timing.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
