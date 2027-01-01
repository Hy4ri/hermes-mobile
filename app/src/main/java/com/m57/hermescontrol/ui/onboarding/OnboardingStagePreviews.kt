package com.m57.hermescontrol.ui.onboarding

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.UserMessageBubbleShape
import com.m57.hermescontrol.theme.userBubbleColors
import com.m57.hermescontrol.ui.chat.label
import com.m57.hermescontrol.ui.chat.orb.ORB_SIZE
import com.m57.hermescontrol.ui.chat.orb.Orb
import com.m57.hermescontrol.ui.chat.orb.OrbFrame
import com.m57.hermescontrol.ui.chat.orb.activity.activityFrame
import com.m57.hermescontrol.ui.common.languageLabel
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import kotlinx.coroutines.delay
import kotlin.math.pow

@Composable
internal fun OnboardingStageLivePreview(
    stage: OnboardingStage,
    state: SettingsOnboardingUiState,
    modifier: Modifier = Modifier,
) {
    OnboardingPreviewFrame(modifier = modifier) {
        AnimatedContent(
            targetState = stage,
            label = "onboarding_stage_preview",
        ) { activeStage ->
            when (activeStage) {
                OnboardingStage.THEME -> ThemeStagePreview(state)
                OnboardingStage.CHAT -> ChatFeelStagePreview(state)
                OnboardingStage.NAVIGATION_AND_ALERTS -> NavigationAlertsStagePreview(state)
                OnboardingStage.EXTRAS -> ExtrasStagePreview(state)
            }
        }
    }
}

@Composable
private fun OnboardingPreviewFrame(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                )
                Text(
                    text = stringResource(R.string.onboarding_preview_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                )
            }
            content()
        }
    }
}

@Composable
private fun ThemeStagePreview(state: SettingsOnboardingUiState) {
    val statusColors = LocalHermesStatusColors.current
    val bubbleColors = userBubbleColors(MaterialTheme.colorScheme, state.bubbleStyle)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColors.success),
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_preview_theme_chip),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = UserMessageBubbleShape,
                    color = bubbleColors.container,
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_preview_theme_user),
                        style = MaterialTheme.typography.bodyMedium,
                        color = bubbleColors.content,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Text(
                text = stringResource(R.string.onboarding_preview_theme_agent),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun ChatFeelStagePreview(state: SettingsOnboardingUiState) {
    val currentDensity = LocalDensity.current
    val previewDensity =
        remember(currentDensity, state.chatFontScale) {
            Density(
                density = currentDensity.density,
                fontScale = currentDensity.fontScale * state.chatFontScale,
            )
        }
    val statusColors = LocalHermesStatusColors.current
    val fullReply = stringResource(R.string.onboarding_preview_chat_reply)
    val words = remember(fullReply) { fullReply.split(" ") }
    val inspectionMode = LocalInspectionMode.current
    val context = LocalContext.current
    val reducedMotion = remember(context, inspectionMode) { inspectionMode || isReduceMotionEnabled(context) }

    var visibleWords by remember(fullReply) { mutableIntStateOf(words.size) }
    LaunchedEffect(state.typingEffectEnabled, fullReply, reducedMotion) {
        if (!state.typingEffectEnabled || reducedMotion) {
            visibleWords = words.size
            return@LaunchedEffect
        }
        visibleWords = 1
        for (count in 2..words.size) {
            delay(55L)
            visibleWords = count
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnimatedVisibility(visible = state.welcomeOrbEnabled) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        StaticOrbPreview(
                            frame = remember { Orb.Searching.large(0.0).visible() },
                            size = 28.dp,
                        )
                        Text(
                            text = stringResource(R.string.onboarding_preview_chat_welcome_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            AnimatedContent(
                targetState = state.groupConsecutiveTools,
                label = "onboarding_tools_preview",
            ) { grouped ->
                if (grouped) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Build,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.onboarding_preview_chat_tools_grouped),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Icon(
                                imageVector = Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ToolChipPreview(
                            name = stringResource(R.string.onboarding_preview_chat_tool_one),
                            accent = statusColors.success,
                        )
                        ToolChipPreview(
                            name = stringResource(R.string.onboarding_preview_chat_tool_two),
                            accent = statusColors.success,
                        )
                    }
                }
            }

            CompositionLocalProvider(LocalDensity provides previewDensity) {
                Text(
                    text = words.take(visibleWords).joinToString(" "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.activityOrb) {
                        LiveMiniActivityOrb(size = 18.dp)
                    } else {
                        Box(
                            modifier =
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    Text(
                        text = stringResource(R.string.onboarding_preview_chat_thinking),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                AnimatedVisibility(visible = state.messageStatsEnabled) {
                    Text(
                        text = stringResource(R.string.onboarding_preview_chat_stats),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        stringResource(
                            R.string.onboarding_preview_chat_busy_prefix,
                            state.busySendMode.label(),
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        stringResource(
                            if (state.autoScrollEnabled) {
                                R.string.onboarding_preview_chat_autoscroll_on
                            } else {
                                R.string.onboarding_preview_chat_autoscroll_off
                            },
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ToolChipPreview(
    name: String,
    accent: Color,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun StaticOrbPreview(
    frame: OrbFrame,
    size: Dp,
) {
    val ink = MaterialTheme.colorScheme.primary
    Canvas(modifier = Modifier.size(size)) {
        val unit = this.size.minDimension / ORB_SIZE.toFloat()
        frame.lines.forEach {
            drawLine(
                color = ink.orbFade(it.white, it.alpha),
                start = Offset(it.x1.toFloat(), it.y1.toFloat()) * unit,
                end = Offset(it.x2.toFloat(), it.y2.toFloat()) * unit,
                strokeWidth = it.width.toFloat() * unit,
            )
        }
        frame.dots.forEach {
            drawCircle(
                color = ink.orbFade(it.white, it.alpha),
                radius = it.r.toFloat() * unit,
                center = Offset(it.x.toFloat(), it.y.toFloat()) * unit,
            )
        }
    }
}

@Composable
private fun LiveMiniActivityOrb(size: Dp) {
    val inspectionMode = LocalInspectionMode.current
    val context = LocalContext.current
    val reducedMotion = remember(context, inspectionMode) { inspectionMode || isReduceMotionEnabled(context) }
    var elapsedMs by remember { mutableLongStateOf(if (reducedMotion) 800L else 0L) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) return@LaunchedEffect
        var prev = SystemClock.uptimeMillis()
        while (true) {
            delay(40L)
            val now = SystemClock.uptimeMillis()
            elapsedMs += now - prev
            prev = now
        }
    }

    val frame = remember(elapsedMs) { activityFrame(elapsedMs).visible() }
    StaticOrbPreview(frame = frame, size = size)
}

private fun Color.orbFade(
    white: Double,
    opacity: Double,
): Color = copy(alpha = ((1 - white.coerceIn(0.0, 1.0)).pow(0.38) * opacity).toFloat().coerceIn(0f, 1f))

@Composable
private fun NavigationAlertsStagePreview(state: SettingsOnboardingUiState) {
    val statusColors = LocalHermesStatusColors.current

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Notification / background status preview banner
        val bannerMode =
            when {
                state.notifySessionCompletions -> 2
                state.keepConnectedInBackground -> 1
                else -> 0
            }
        AnimatedContent(targetState = bannerMode, label = "onboarding_alert_banner") { mode ->
            when (mode) {
                2 -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.onboarding_preview_alert_reply_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.onboarding_preview_alert_reply_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }

                1 -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Wifi,
                                contentDescription = null,
                                tint = statusColors.success,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.onboarding_preview_alert_bg_connected),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                else -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.onboarding_preview_alert_off),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Start screen mockup
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            AnimatedContent(
                targetState = state.defaultStartScreen,
                label = "onboarding_start_screen_preview",
            ) { startScreen ->
                when (startScreen) {
                    DefaultStartScreen.CHAT -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Chat,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_default_start_screen_chat),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color =
                                        if (state.restoreLastSession) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                ) {
                                    Text(
                                        text =
                                            stringResource(
                                                if (state.restoreLastSession) {
                                                    R.string.onboarding_preview_start_resumes
                                                } else {
                                                    R.string.onboarding_preview_start_fresh
                                                },
                                            ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color =
                                            if (state.restoreLastSession) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(0.65f)
                                        .height(10.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth(0.85f)
                                        .height(10.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                    }

                    DefaultStartScreen.HISTORY -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_default_start_screen_history),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            MiniHistoryRow(
                                title = stringResource(R.string.onboarding_preview_history_row_one),
                                time = stringResource(R.string.onboarding_preview_time_now),
                                active = true,
                            )
                            MiniHistoryRow(
                                title = stringResource(R.string.onboarding_preview_history_row_two),
                                time = stringResource(R.string.onboarding_preview_time_2h),
                                active = false,
                            )
                            MiniHistoryRow(
                                title = stringResource(R.string.onboarding_preview_history_row_three),
                                time = stringResource(R.string.onboarding_preview_time_yesterday),
                                active = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniHistoryRow(
    title: String,
    time: String,
    active: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = time,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtrasStagePreview(state: SettingsOnboardingUiState) {
    val iconToPreview = state.selectedLauncherIcon ?: state.activeLauncherIcon ?: LauncherIcon.Default
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val iconBitmap =
        remember(resources, configuration, iconToPreview) {
            runCatching {
                resources.getDrawable(iconToPreview.image, null).toBitmap(128, 128).asImageBitmap()
            }.getOrNull()
        }

    val voiceInputLabel =
        stringResource(
            when (state.voiceInputMode) {
                VoiceInputMode.GATEWAY -> R.string.settings_voice_input_gateway
                VoiceInputMode.ON_DEVICE -> R.string.settings_voice_input_on_device
            },
        )
    val ttsLabel =
        stringResource(
            when (state.ttsMode) {
                TtsMode.GATEWAY -> R.string.settings_tts_mode_gateway
                TtsMode.ON_DEVICE -> R.string.settings_tts_mode_on_device
            },
        )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (state.launcherIconAvailable && iconBitmap != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)),
                    )
                    Text(
                        text = stringResource(iconToPreview.label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SummaryBadge(
                    icon = Icons.Filled.Language,
                    text = languageLabel(state.appLanguage),
                )
                SummaryBadge(
                    icon = Icons.Filled.Mic,
                    text = stringResource(R.string.onboarding_preview_extras_mic, voiceInputLabel),
                )
                SummaryBadge(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    text = stringResource(R.string.onboarding_preview_extras_voice, ttsLabel),
                )
                if (state.autoSpeakReplies) {
                    SummaryBadge(
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        text = stringResource(R.string.onboarding_preview_extras_auto_read),
                        emphasized = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryBadge(
    icon: ImageVector,
    text: String,
    emphasized: Boolean = false,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color =
            if (emphasized) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint =
                    if (emphasized) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color =
                    if (emphasized) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
