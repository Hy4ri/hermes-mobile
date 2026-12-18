@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.VoiceLiveMode
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.VoiceLiveCaption
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState

/**
 * Compact floating pill mounted above `ChatInputBar` when the user collapses the live call sheet
 * to inspect chat messages, tool outputs, or attachments mid-call.
 */
@Composable
fun VoiceLiveFloatingPill(
    state: VoiceLiveUiState,
    onExpand: () -> Unit,
    onToggleMute: () -> Unit,
    onHangUp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val visible = state.isActive && !state.isExpanded
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(motion.fastEffectsSpec()) + slideInVertically(motion.fastSpatialSpec()) { it / 5 },
        exit = fadeOut(motion.fastEffectsSpec()) + slideOutVertically(motion.fastSpatialSpec()) { it / 5 },
    ) {
        val latestLine =
            state.activeToolStatus
                ?: state.liveHearingText.takeIf { it.isNotBlank() }
                ?: state.captions.lastOrNull()?.text
                ?: when (state.phase) {
                    VoiceLivePhase.CONNECTING -> stringResource(R.string.voice_live_phase_connecting)
                    VoiceLivePhase.THINKING -> stringResource(R.string.voice_live_phase_thinking)
                    VoiceLivePhase.SPEAKING -> stringResource(R.string.voice_live_phase_speaking)
                    else -> stringResource(R.string.voice_live_phase_listening)
                }
        val level =
            if (state.phase == VoiceLivePhase.SPEAKING) {
                state.assistantLevel
            } else if (state.isMuted) {
                0f
            } else {
                state.micLevel
            }

        Surface(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("voice_live_floating_pill"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            tonalElevation = 4.dp,
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = state.engineDisplayName }
                        .clickable(enabled = visible, onClick = onExpand)
                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniAudioMeter(
                    level = level,
                    modifier = Modifier.size(width = 24.dp, height = 20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    if (state.elapsedSeconds > 0L) {
                        Text(
                            text = formatElapsedCallTime(state.elapsedSeconds),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.72f),
                        )
                    }
                    Text(
                        text = latestLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                HermesIconButton(
                    imageVector = if (state.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    label = stringResource(if (state.isMuted) R.string.voice_live_unmute else R.string.voice_live_mute),
                    onClick = onToggleMute,
                    enabled = visible,
                    tint =
                        if (state.isMuted) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    modifier = Modifier.size(38.dp).testTag("voice_live_pill_mute"),
                )

                val hangUpDesc = stringResource(R.string.voice_live_hang_up)
                HermesTooltip(hangUpDesc) {
                    FilledIconButton(
                        onClick = onHangUp,
                        enabled = visible,
                        colors =
                            IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                        modifier = Modifier.size(36.dp).testTag("voice_live_pill_hangup"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = hangUpDesc,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniAudioMeter(
    level: Float,
    modifier: Modifier = Modifier,
) {
    val barColor = MaterialTheme.colorScheme.primary
    val weights = listOf(0.45f, 0.85f, 1.0f, 0.75f, 0.4f)
    Canvas(modifier = modifier) {
        val count = weights.size
        val gap = 2.dp.toPx()
        val barWidth = (size.width - gap * (count - 1)) / count
        val clamped = level.coerceIn(0.08f, 1f)
        for (i in 0 until count) {
            val h = size.height * (0.22f + clamped * weights[i] * 0.78f)
            val top = (size.height - h) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x = i * (barWidth + gap), y = top),
                size = Size(width = barWidth, height = h),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "LargeFont", showBackground = true, fontScale = 1.5f)
@Preview(name = "Narrow", showBackground = true, widthDp = 320)
@Preview(name = "RTL", showBackground = true, locale = "ar")
@Composable
fun VoiceLiveFloatingPillPreview() {
    HermesControlTheme {
        Column(modifier = Modifier.padding(8.dp)) {
            VoiceLiveFloatingPill(
                state =
                    VoiceLiveUiState(
                        phase = VoiceLivePhase.LISTENING,
                        isExpanded = false,
                        engine = VoiceLiveMode.GPT_LIVE,
                        elapsedSeconds = 42L,
                        micLevel = 0.5f,
                        captions =
                            listOf(
                                VoiceLiveCaption(
                                    id = "c1",
                                    speaker = LiveSpeaker.ASSISTANT,
                                    text = "Ready when you are.",
                                ),
                            ),
                    ),
                onExpand = {},
                onToggleMute = {},
                onHangUp = {},
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}
