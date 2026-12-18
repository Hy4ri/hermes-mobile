package com.m57.hermescontrol.ui.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.text.BidiFormatter
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.model.normalizeAdvertisedReasoningEfforts
import kotlinx.coroutines.withTimeoutOrNull
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch

/**
 * Bottom controls row for the chat composer, rendered inside the composer card.
 *
 * Layout: [+ attach] [model · reasoning pill ──free space──] [mic] [action]
 *
 * All controls are flat and borderless; hierarchy comes from fill brightness.
 * The pill shows the model and the reasoning level side by side — tapping the
 * model half opens the model picker, tapping the level half opens the level menu.
 *
 * The trailing action button morphs: while a send is possible it sends,
 * otherwise it carries the mic action. The flat mic button only appears next
 * to it while it is in send mode, so dictation stays reachable at all times.
 *
 * The reasoning menu picks a level (instead of cycling).
 * When [canDisableReasoning] is false the "None" level is disabled with a
 * "reasoning always on" hint (issue #946). Absent key (null) means no
 * restriction is known — full scale offered.
 * When [supportsReasoning] is false the model takes no reasoning parameter
 * and the level menu is disabled.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ComposerToolbar(
    isConnected: Boolean,
    currentSessionModel: String?,
    reasoningLevel: String?,
    onAttachTap: () -> Unit,
    onModelTap: () -> Unit,
    onReasoningSelected: (String?) -> Unit,
    onMicTap: () -> Unit,
    modifier: Modifier = Modifier,
    canSend: Boolean = false,
    showSend: Boolean = canSend,
    onSend: () -> Unit = {},
    canDisableReasoning: Boolean? = null,
    supportsReasoning: Boolean? = null,
    reasoningEfforts: List<String>? = null,
    fastMode: Boolean = false,
    fastSupported: Boolean = false,
    isFastModeChanging: Boolean = false,
    onToggleFastMode: () -> Unit = {},
    showModelProvider: Boolean = false,
    reasoningWireLevel: String? = null,
    pendingReasoningLevel: String? = null,
    isSessionReady: Boolean = true,
    canInterrupt: Boolean = false,
    onMicHoldStart: () -> Unit = {},
    onMicHoldEnd: () -> Unit = {},
    onMicHoldCancel: () -> Unit = {},
    onMicLock: () -> Unit = {},
    isVoiceNoteLocked: Boolean = false,
    isRecordingVoice: Boolean = false,
    isTranscribingVoiceNote: Boolean = false,
    enableVoiceNoteHold: Boolean = true,
    showLiveCallButton: Boolean = false,
    onLiveCallTap: () -> Unit = {},
    onSlideProgress: (Float) -> Unit = {},
    onStopGeneration: () -> Unit = {},
    inlineField: (@Composable () -> Unit)? = null,
) {
    var showReasoningMenu by remember { mutableStateOf(false) }
    val compact = inlineField != null
    val regular = composerPalette()
    val palette = if (compact) regular.copy(control = regular.card) else regular
    val reasoningDisabledForModel = supportsReasoning == false
    val canDisable = canDisableReasoning

    // Telegram-style voice notes: hold to record, release to send, slide left
    // to cancel, slide up to lock hands-free. Both mic controls run the same
    // single pointer loop (micHoldHandler), which owns the whole press until
    // finger-up — so the release that submits the note can never be lost
    // between recompositions.
    val currentIsConnected = rememberUpdatedState(isConnected)
    val currentShowSend = rememberUpdatedState(showSend)
    val currentCanInterrupt = rememberUpdatedState(canInterrupt)
    val currentIsVoiceNoteLocked = rememberUpdatedState(isVoiceNoteLocked)
    val currentIsTranscribingVoiceNote = rememberUpdatedState(isTranscribingVoiceNote)
    val currentEnableVoiceNoteHold = rememberUpdatedState(enableVoiceNoteHold)
    val currentOnMicHoldStart = rememberUpdatedState(onMicHoldStart)
    val currentOnMicHoldEnd = rememberUpdatedState(onMicHoldEnd)
    val currentOnMicHoldCancel = rememberUpdatedState(onMicHoldCancel)
    val currentOnMicLock = rememberUpdatedState(onMicLock)
    val currentOnSlideProgress = rememberUpdatedState(onSlideProgress)
    // The mic button is under the thumb during the gesture, so the outcome —
    // lock or cancel — must be felt as well as seen.
    val haptic = LocalHapticFeedback.current
    // Telegram's slide-to-cancel span: a third of the composer width, capped
    // at [MAX_CANCEL_DISTANCE_DP]. The gesture modifier sits on the mic button
    // itself (only ~40 dp wide), so the span derives from the screen width.
    val cancelDistancePx =
        with(LocalDensity.current) {
            minOf(
                LocalConfiguration.current.screenWidthDp.dp
                    .toPx() * 0.35f,
                MAX_CANCEL_DISTANCE_DP.dp.toPx(),
            )
        }
    val flatMicGesture =
        Modifier.pointerInput(Unit) {
            micHoldHandler(
                isEnabled = {
                    currentEnableVoiceNoteHold.value &&
                        currentIsConnected.value && currentShowSend.value && !currentCanInterrupt.value &&
                        !currentIsVoiceNoteLocked.value && !currentIsTranscribingVoiceNote.value
                },
                onHoldStart = { currentOnMicHoldStart.value() },
                onHoldEnd = { currentOnMicHoldEnd.value() },
                onHoldCancel = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnMicHoldCancel.value()
                },
                onHoldLock = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnMicLock.value()
                },
                onSlideProgress = { currentOnSlideProgress.value(it) },
                cancelDistance = cancelDistancePx,
            )
        }
    val actionMicGesture =
        Modifier.pointerInput(Unit) {
            micHoldHandler(
                isEnabled = {
                    currentEnableVoiceNoteHold.value &&
                        currentIsConnected.value && !currentShowSend.value && !currentCanInterrupt.value &&
                        !currentIsVoiceNoteLocked.value && !currentIsTranscribingVoiceNote.value
                },
                onHoldStart = { currentOnMicHoldStart.value() },
                onHoldEnd = { currentOnMicHoldEnd.value() },
                onHoldCancel = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnMicHoldCancel.value()
                },
                onHoldLock = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnMicLock.value()
                },
                onSlideProgress = { currentOnSlideProgress.value(it) },
                cancelDistance = cancelDistancePx,
            )
        }

    val modelControl: @Composable () -> Unit = {
        // Model + reasoning pill — wraps its content inside the free space,
        // pushing the mic/action buttons to the far end
        val modelScrollState = rememberScrollState()
        val modelPlaceholder = stringResource(R.string.chat_model_label)
        val modelLabel =
            currentSessionModel?.let { model ->
                // Model ids are Latin: isolate them so an RTL locale keeps them intact.
                BidiFormatter.getInstance().unicodeWrap(composerModelLabel(model, showProvider = showModelProvider))
            } ?: modelPlaceholder
        LaunchedEffect(modelLabel) {
            modelScrollState.scrollTo(0)
        }
        Box(contentAlignment = Alignment.CenterStart) {
            Row(
                modifier =
                    Modifier
                        .width(IntrinsicSize.Max)
                        .height(ControlSize)
                        .clip(CircleShape)
                        .background(palette.control),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clipToBounds()
                            .horizontalScroll(modelScrollState)
                            .clickable(onClick = onModelTap)
                            .testTag("model_chip"),
                ) {
                    Text(
                        text = modelLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.onControl,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        modifier =
                            Modifier
                                .fillMaxHeight()
                                .wrapContentHeight()
                                .padding(start = 16.dp, end = 6.dp),
                    )
                }

                Box {
                    val reasoningInteractive = isConnected && isSessionReady && pendingReasoningLevel == null
                    Row(
                        modifier =
                            Modifier
                                .fillMaxHeight()
                                .clickable(enabled = reasoningInteractive) { showReasoningMenu = true }
                                .padding(start = 6.dp, end = 12.dp)
                                .testTag("reasoning_chip"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val levelColor =
                            palette.onControlVariant.copy(
                                alpha = if (reasoningInteractive) 1f else 0.38f,
                            )
                        if (fastMode) {
                            Icon(
                                imageVector = Icons.Filled.Bolt,
                                contentDescription = stringResource(R.string.chat_fast_mode_label),
                                tint = levelColor,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        if (pendingReasoningLevel != null) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text =
                                if (reasoningDisabledForModel) {
                                    if (fastMode) {
                                        stringResource(
                                            R.string.chat_fast_mode_label,
                                        )
                                    } else {
                                        stringResource(R.string.chat_reasoning_none_label)
                                    }
                                } else {
                                    val targetEffort = pendingReasoningLevel ?: reasoningLevel
                                    val wire = if (pendingReasoningLevel != null) null else reasoningWireLevel
                                    val rLabel =
                                        buildReasoningLabel(
                                            level = targetEffort,
                                            wireLevel = wire,
                                            defaultLabel = stringResource(R.string.chat_reasoning_default),
                                        )
                                    if (fastMode) {
                                        "${stringResource(
                                            R.string.chat_fast_mode_label,
                                        )} · $rLabel"
                                    } else {
                                        rLabel
                                    }
                                },
                            style = MaterialTheme.typography.bodyMedium,
                            color = levelColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        // Chevron marks the level half of the pill as a menu trigger
                        Icon(
                            imageVector = Icons.Filled.ExpandMore,
                            contentDescription = stringResource(R.string.chat_reasoning_menu_desc),
                            tint = levelColor,
                            modifier = Modifier.size(16.dp),
                        )
                    }

                    DropdownMenu(
                        expanded = showReasoningMenu,
                        onDismissRequest = { showReasoningMenu = false },
                        modifier = Modifier.widthIn(min = 220.dp),
                    ) {
                        // ── Fast Mode Toggle Item ──
                        val fastAvailable = isConnected && fastSupported
                        DropdownMenuItem(
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = null,
                                    tint =
                                        if (fastMode) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            text = {
                                Column {
                                    Text(
                                        text = stringResource(R.string.chat_fast_mode_label),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (fastMode) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    if (!fastSupported) {
                                        Text(
                                            text = stringResource(R.string.chat_fast_mode_unavailable),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                        )
                                    }
                                }
                            },
                            trailingIcon = {
                                if (isFastModeChanging) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                } else {
                                    Switch(
                                        checked = fastMode,
                                        onCheckedChange = null, // MenuItem click owns the trigger
                                        enabled = fastAvailable && !isFastModeChanging,
                                        modifier =
                                            Modifier
                                                .scale(0.85f)
                                                .testTag("fast_mode_switch"),
                                    )
                                }
                            },
                            onClick = {
                                if (fastAvailable && !isFastModeChanging) {
                                    onToggleFastMode()
                                }
                            },
                            enabled = fastAvailable && !isFastModeChanging,
                        )

                        HorizontalDivider()

                        Text(
                            text = stringResource(R.string.chat_reasoning_section),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        if (canDisable == false) {
                            Text(
                                text = stringResource(R.string.chat_reasoning_always_on),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            )
                        }
                        if (reasoningDisabledForModel) {
                            Text(
                                text = stringResource(R.string.chat_reasoning_unsupported),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            )
                        }
                        val availableLevels = composerReasoningMenuLevels(reasoningEfforts)
                        val requestedLevel = pendingReasoningLevel ?: reasoningLevel
                        val effectiveWireLevel = if (pendingReasoningLevel != null) null else reasoningWireLevel
                        val selectedLevel =
                            checkedReasoningEffort(
                                requestedLevel = requestedLevel,
                                wireLevel = effectiveWireLevel,
                                availableLevels = availableLevels.map { it.first },
                            )
                        availableLevels.forEach { (level, label) ->
                            val isNone = level == "none"
                            val noneDisabled = isNone && (canDisable == false || reasoningDisabledForModel)
                            val isSelected = selectedLevel.equals(level, ignoreCase = true)
                            val isClampedTarget =
                                isSelected && effectiveWireLevel != null &&
                                    !effectiveWireLevel.equals(level, ignoreCase = true)
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(
                                            text = label,
                                            fontWeight =
                                                if (isSelected) {
                                                    MaterialTheme.typography.bodyMedium.fontWeight
                                                } else {
                                                    null
                                                },
                                            color =
                                                when {
                                                    noneDisabled -> {
                                                        MaterialTheme.colorScheme.onSurface.copy(
                                                            alpha = 0.38f,
                                                        )
                                                    }

                                                    isSelected -> {
                                                        MaterialTheme.colorScheme.primary
                                                    }

                                                    else -> {
                                                        MaterialTheme.colorScheme.onSurface
                                                    }
                                                },
                                        )
                                        if (isClampedTarget) {
                                            Text(
                                                text =
                                                    stringResource(
                                                        R.string.chat_reasoning_clamped_desc,
                                                        label,
                                                        buildReasoningLabel(reasoningWireLevel, defaultLabel = ""),
                                                    ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                                            )
                                        }
                                    }
                                },
                                onClick = {
                                    showReasoningMenu = false
                                    onReasoningSelected(level)
                                },
                                enabled = !noneDisabled && !reasoningDisabledForModel && pendingReasoningLevel == null,
                            )
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth().testTag("composer_toolbar")) {
        // Use the worst-case action count so starting a draft/recording never
        // moves the gesture owner between rows. Only width/font changes adapt.
        val separateModelRow = !compact && maxWidth < 192.dp + 136.dp * LocalDensity.current.fontScale
        Column {
            if (separateModelRow) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp)) {
                    modelControl()
                }
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (compact) 0.dp else 12.dp)
                        .padding(top = if (compact) 0.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 8.dp),
            ) {
                FilledIconButton(
                    onClick = onAttachTap,
                    shapes = IconButtonDefaults.shapes(),
                    enabled = isConnected,
                    colors = flatIconButtonColors(palette),
                    modifier = Modifier.size(ControlSize).testTag("attachment_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.chat_attach_file),
                    )
                }

                if (inlineField != null) {
                    Box(Modifier.weight(1f)) { inlineField() }
                } else if (!separateModelRow) {
                    Box(Modifier.weight(1f)) { modelControl() }
                } else {
                    Spacer(Modifier.weight(1f))
                }

                // Dedicated Live Voice call trigger next to the Mic / action buttons.
                AnimatedVisibility(
                    visible = showLiveCallButton,
                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                    exit = fadeOut() + scaleOut(targetScale = 0.8f),
                ) {
                    FilledIconButton(
                        onClick = onLiveCallTap,
                        shapes = IconButtonDefaults.shapes(),
                        enabled = isConnected,
                        colors = flatIconButtonColors(palette),
                        modifier = Modifier.size(ControlSize).testTag("live_voice_call_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = stringResource(R.string.voice_live_start_call),
                        )
                    }
                }

                // Flat slot — mic while idle. While a generation can be interrupted and a
                // draft exists, Stop moves here so the rightmost action button stays
                // Send (desktop parity: a payload keeps Send primary mid-turn; an empty
                // draft makes Stop primary). During session preparation the mic stays
                // here and the action button is a disabled send: Stop must not appear
                // when there is nothing to interrupt (review, PR #1250).
                AnimatedVisibility(
                    visible = showSend && (!compact || canInterrupt),
                    enter = fadeIn() + scaleIn(initialScale = 0.8f),
                    exit = fadeOut() + scaleOut(targetScale = 0.8f),
                ) {
                    if (canInterrupt) {
                        FilledIconButton(
                            onClick = onStopGeneration,
                            shapes = IconButtonDefaults.shapes(),
                            colors = flatIconButtonColors(palette),
                            modifier =
                                Modifier
                                    .size(ControlSize)
                                    .testTag("stop_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Stop,
                                contentDescription = stringResource(R.string.chat_voice_stop_generating),
                            )
                        }
                    } else if (isRecordingVoice && isVoiceNoteLocked) {
                        // A locked voice note is recording while a draft is present:
                        // the recording strip owns Cancel and the rightmost action
                        // button owns Send, so a second mic control here would only
                        // duplicate the stop affordance. Unlocked holds keep the mic
                        // node composed because it owns the active gesture.
                    } else if (isTranscribingVoiceNote) {
                        // Server transcription is single-flight and cannot be
                        // stopped by tapping: show progress in the mic slot and
                        // keep it non-interactive.
                        val idleColors = flatIconButtonColors(palette)
                        Box(
                            modifier =
                                Modifier
                                    .size(ControlSize)
                                    .clip(CircleShape)
                                    .background(idleColors.disabledContainerColor)
                                    .combinedClickable(enabled = false, onClick = {})
                                    .testTag("mic_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp).testTag("voice_transcribing_indicator"),
                                strokeWidth = 2.dp,
                                color = idleColors.disabledContentColor,
                            )
                        }
                    } else {
                        // Plain Box, not FilledIconButton: the hold gesture must sit
                        // innermost in the pointer-modifier chain so it consumes the
                        // release before the tap handler — impossible while the button
                        // supplies its own clickable (review, PR #1280). Same
                        // arrangement as the action button below.
                        val micColors = flatIconButtonColors(palette)
                        Box(
                            modifier =
                                Modifier
                                    .size(ControlSize)
                                    .clip(CircleShape)
                                    .background(
                                        if (isConnected) micColors.containerColor else micColors.disabledContainerColor,
                                    ).combinedClickable(
                                        enabled = isConnected,
                                        onClick = onMicTap,
                                    ).testTag("mic_button")
                                    .then(flatMicGesture),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Mic,
                                contentDescription = stringResource(R.string.chat_mic),
                                tint = if (isConnected) micColors.contentColor else micColors.disabledContentColor,
                            )
                        }
                    }
                }

                // Action button — send when a send is possible, mic / stop otherwise
                // While a recording is locked this button finishes the voice note, so
                // it must stay enabled even when the draft alone would not send
                // (review, PR #1280).
                // Stop owns the action button only when there is no draft to send;
                // with a draft it lives in the flat slot above.
                val actionStops = canInterrupt && !showSend
                val actionTranscribing = isTranscribingVoiceNote && !showSend
                val actionEnabled =
                    if (actionTranscribing) {
                        false
                    } else if (isVoiceNoteLocked) {
                        true
                    } else if (showSend) {
                        canSend
                    } else {
                        isConnected
                    }
                // Keep the gesture-owning Box composed as the action changes. Only its
                // outline animates; replacing it with an IconButton would steal mic releases.
                val actionCorner by animateDpAsState(
                    targetValue =
                        when {
                            compact -> 24.dp
                            actionStops -> 12.dp
                            showSend || isVoiceNoteLocked -> 16.dp
                            else -> 24.dp
                        },
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "composer_action_corner",
                )
                val quietMic = compact && !actionStops && !showSend && !isVoiceNoteLocked
                val actionContainer =
                    if (actionTranscribing || quietMic) palette.control else palette.action
                val actionContent =
                    if (actionTranscribing || quietMic) palette.onControl else palette.onAction
                val actionColors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = actionContainer,
                        contentColor = actionContent,
                    )
                val actionTint = if (actionEnabled) actionColors.contentColor else actionColors.disabledContentColor
                Box(
                    modifier =
                        Modifier
                            .size(ControlSize)
                            .clip(RoundedCornerShape(actionCorner))
                            .semantics {
                                customActions =
                                    when {
                                        isRecordingVoice -> {
                                            listOf(
                                                CustomAccessibilityAction("Discard recording") {
                                                    onMicHoldCancel()
                                                    true
                                                },
                                                CustomAccessibilityAction("Finish recording") {
                                                    onMicHoldEnd()
                                                    true
                                                },
                                            )
                                        }

                                        isConnected && enableVoiceNoteHold && !isTranscribingVoiceNote -> {
                                            listOf(
                                                CustomAccessibilityAction("Start locked recording") {
                                                    onMicTap()
                                                    true
                                                },
                                            )
                                        }

                                        else -> {
                                            emptyList()
                                        }
                                    }
                            }.combinedClickable(
                                enabled = actionEnabled,
                                onClick = {
                                    when {
                                        // A locked recording always finishes with this
                                        // button, draft or agent state regardless
                                        // (review, PR #1280).
                                        isVoiceNoteLocked -> onMicTap()

                                        actionStops -> onStopGeneration()

                                        actionTranscribing -> Unit

                                        showSend -> onSend()

                                        else -> onMicTap()
                                    }
                                },
                            ).testTag(
                                when {
                                    isVoiceNoteLocked -> "voice_note_send_button"
                                    actionStops -> "stop_button"
                                    showSend -> "send_button"
                                    actionTranscribing -> "mic_button"
                                    else -> "mic_button"
                                },
                            ).then(
                                if (showSend || canInterrupt || isTranscribingVoiceNote) {
                                    Modifier
                                } else {
                                    actionMicGesture
                                },
                            ).padding(if (compact) 5.dp else 0.dp)
                            .background(
                                if (actionEnabled) actionColors.containerColor else actionColors.disabledContainerColor,
                                RoundedCornerShape(actionCorner),
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Crossfade(
                        targetState =
                            when {
                                isVoiceNoteLocked -> ActionGlyph.SEND
                                actionStops -> ActionGlyph.STOP
                                showSend -> ActionGlyph.SEND
                                actionTranscribing -> ActionGlyph.PROGRESS
                                else -> ActionGlyph.VOICE
                            },
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "composer_action_glyph",
                    ) { glyph ->
                        when (glyph) {
                            ActionGlyph.SEND -> {
                                Icon(
                                    imageVector =
                                        if (compact) {
                                            Icons.Filled.ArrowUpward
                                        } else {
                                            Icons.AutoMirrored.Filled.Send
                                        },
                                    contentDescription =
                                        if (isVoiceNoteLocked) {
                                            stringResource(R.string.chat_voice_send_desc)
                                        } else {
                                            stringResource(R.string.chat_send_desc)
                                        },
                                    tint = actionTint,
                                )
                            }

                            ActionGlyph.STOP -> {
                                Icon(
                                    imageVector = Icons.Default.Stop,
                                    contentDescription =
                                        if (canInterrupt) {
                                            stringResource(R.string.chat_voice_stop_generating)
                                        } else {
                                            stringResource(R.string.chat_stop_listening)
                                        },
                                    tint = actionTint,
                                )
                            }

                            ActionGlyph.PROGRESS -> {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp).testTag("voice_transcribing_indicator"),
                                    strokeWidth = 2.dp,
                                    color = actionTint,
                                )
                            }

                            ActionGlyph.VOICE -> {
                                Icon(
                                    imageVector = Icons.Outlined.Mic,
                                    contentDescription = stringResource(R.string.chat_mic),
                                    tint = actionTint,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private val ControlSize = 48.dp

private enum class ActionGlyph { SEND, STOP, PROGRESS, VOICE }

@Composable
private fun flatIconButtonColors(palette: ComposerPalette): IconButtonColors =
    IconButtonDefaults.filledIconButtonColors(
        containerColor = palette.control,
        contentColor = palette.onControl,
    )

/**
 * Model label for the composer pill:
 * When [showProvider] is true, shows the session's "provider/model" id with
 * only the "custom:" marker removed from the provider ("custom:acme/glm-5.3"
 * → "acme/glm-5.3"). The provider is kept so the same model served by
 * different providers never renders identically.
 * When [showProvider] is false (default), shows only the model name ("openai/gpt-5"
 * → "gpt-5", "custom:acme/glm-5.3" → "glm-5.3").
 */
internal fun composerModelLabel(
    sessionModel: String,
    showProvider: Boolean = false,
): String {
    val slash = sessionModel.indexOf('/')
    if (slash <= 0) return sessionModel

    val rawProvider = sessionModel.substring(0, slash)
    val model = sessionModel.substring(slash + 1)
    if (model.isBlank()) return sessionModel

    if (rawProvider == CUSTOM_PROVIDER_PREFIX) return sessionModel

    if (!showProvider) {
        val leaf = sessionModel.substringAfterLast('/')
        return if (leaf.isNotBlank()) leaf else sessionModel
    }

    val provider =
        if (rawProvider.startsWith(CUSTOM_PROVIDER_PREFIX) && rawProvider.length > CUSTOM_PROVIDER_PREFIX.length) {
            rawProvider.removePrefix(CUSTOM_PROVIDER_PREFIX)
        } else {
            rawProvider
        }
    return "$provider/$model"
}

private const val CUSTOM_PROVIDER_PREFIX = "custom:"

/**
 * Build a human-readable label from a reasoning effort level.
 *
 * @param level One of: "none", "minimal", "low", "medium", "high",
 *              "xhigh", "max", "ultra", or null for model default.
 * @return Display string such as "None", "Low", "XHigh", "Ultra", etc.
 */
fun buildReasoningLabel(
    level: String?,
    wireLevel: String? = null,
    defaultLabel: String = "Default",
): String {
    val reqLabel =
        when (level) {
            null -> defaultLabel
            "none" -> "None"
            "minimal" -> "Minimal"
            "low" -> "Low"
            "medium" -> "Med"
            "high" -> "High"
            "xhigh" -> "XHigh"
            "max" -> "Max"
            "ultra" -> "Ultra"
            else -> level
        }
    if (wireLevel != null && !wireLevel.equals(level, ignoreCase = true) && level != "none") {
        val wireLabel =
            when (wireLevel) {
                "minimal" -> "Minimal"
                "low" -> "Low"
                "medium" -> "Med"
                "high" -> "High"
                "xhigh" -> "XHigh"
                "max" -> "Max"
                "ultra" -> "Ultra"
                else -> wireLevel
            }
        return "$reqLabel→$wireLabel"
    }
    return reqLabel
}

/**
 * Telegram-style mic gesture: press and hold past [HOLD_TO_RECORD_THRESHOLD_MS]
 * records a voice note, release sends it, dragging into the cancel zone
 * cancels, and sliding up past [MIC_SLIDE_LOCK_DP] locks the recording
 * hands-free. Short taps use the control's normal click handler for dictation,
 * so touch and accessibility actions share one callback path.
 *
 * Distances and outcomes mirror Telegram's recorder: the full cancel distance
 * is a third of the composer capped at [MAX_CANCEL_DISTANCE_DP]; releasing
 * below [CANCEL_RELEASE_ALPHA] of it cancels (dragging back out before release
 * un-cancels); dragging all the way cancels mid-gesture; [onSlideProgress]
 * reports the 1 → 0 drag fraction so the recording strip can track and fade
 * its hint; locking only arms while the gesture stays clear of the cancel zone
 * ([LOCK_MIN_ALPHA]).
 *
 * The whole down-to-up sequence lives in this one pointer loop, so the release
 * that submits can never be lost to a recomposition between press and
 * finger-up — an earlier interaction-source based approach could lose it and
 * leave the recorder running until some later tap "sent" the stale clip.
 *
 * Once the hold phase arms, every event is consumed: the shared click handler
 * otherwise also observes the stationary release that ends a hold (there is no
 * drag to cancel it), and re-dispatches the tap action — the system dictation
 * intent launched every time a voice note was sent (regression, #1247).
 */
private suspend fun PointerInputScope.micHoldHandler(
    isEnabled: () -> Boolean,
    onHoldStart: () -> Unit,
    onHoldEnd: () -> Unit,
    onHoldCancel: () -> Unit,
    onHoldLock: () -> Unit,
    onSlideProgress: (Float) -> Unit,
    cancelDistance: Float,
) {
    val lockSlop = MIC_SLIDE_LOCK_DP.dp.toPx()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (!isEnabled()) {
            return@awaitEachGesture
        }

        fun slideAlpha(position: Offset): Float =
            (1f + (position.x - down.position.x) / cancelDistance).coerceIn(0f, 1f)

        fun slidUp(position: Offset): Boolean = position.y - down.position.y < -lockSlop

        // Phase 1 — a finger-up before the threshold is a plain tap, left to
        // the click handler. Dragging into the cancel zone aborts the gesture.
        // Events are not consumed yet, so the tap path stays intact.
        var earlyUp = false
        var gestureAborted = false
        withTimeoutOrNull(HOLD_TO_RECORD_THRESHOLD_MS) {
            while (true) {
                val event = awaitPointerEvent()
                val change =
                    event.changes.firstOrNull { it.id == down.id }
                        ?: run {
                            gestureAborted = true
                            return@withTimeoutOrNull
                        }
                if (!change.pressed) {
                    earlyUp = true
                    return@withTimeoutOrNull
                }
                if (change.isConsumed || slideAlpha(change.position) < CANCEL_RELEASE_ALPHA) {
                    gestureAborted = true
                    return@withTimeoutOrNull
                }
            }
        }
        if (gestureAborted) {
            return@awaitEachGesture
        }
        if (earlyUp) {
            return@awaitEachGesture
        }

        // Phase 2 — the threshold passed with the finger down: record until
        // the finger lifts (send, unless dragged into the cancel zone), drags
        // all the way left (cancel), or slides up (lock hands-free).
        onHoldStart()
        var send = false
        var lock = false
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val alpha = slideAlpha(change.position)
                onSlideProgress(alpha)
                if (!change.pressed) {
                    change.consume()
                    send = alpha >= CANCEL_RELEASE_ALPHA
                    break
                }
                if (change.isConsumed) {
                    change.consume()
                    break
                }
                if (alpha <= 0f) {
                    change.consume()
                    break
                }
                if (slidUp(change.position) && alpha >= LOCK_MIN_ALPHA) {
                    lock = true
                    change.consume()
                    break
                }
                change.consume()
            }
        } finally {
            onSlideProgress(1f)
            when {
                lock -> onHoldLock()
                send -> onHoldEnd()
                else -> onHoldCancel()
            }
        }
    }
}

/** A press shorter than this is a tap; longer arms voice-note recording. */
private const val HOLD_TO_RECORD_THRESHOLD_MS = 400L

/** Sliding this far up from the mic button locks the recording hands-free. */
private const val MIC_SLIDE_LOCK_DP = 57

/** Full slide-to-cancel distance: a third of the composer (Telegram). */
private const val MAX_CANCEL_DISTANCE_DP = 140

/** Releasing below this drag fraction of the cancel distance cancels. */
private const val CANCEL_RELEASE_ALPHA = 0.45f

/** Locking only arms while the gesture stays clear of the cancel zone. */
private const val LOCK_MIN_ALPHA = 0.7f

private val COMPOSER_REASONING_LEVEL_LABELS: List<Pair<String, String>> =
    listOf(
        "none" to "None",
        "minimal" to "Minimal",
        "low" to "Low",
        "medium" to "Med",
        "high" to "High",
        "xhigh" to "XHigh",
        "max" to "Max",
        "ultra" to "Ultra",
    )

internal fun composerReasoningMenuLevels(advertisedEfforts: List<String>?): List<Pair<String, String>> {
    val allowed = normalizeAdvertisedReasoningEfforts(advertisedEfforts) ?: return COMPOSER_REASONING_LEVEL_LABELS
    val allowedSet = allowed.toSet()
    return COMPOSER_REASONING_LEVEL_LABELS.filter { (level, _) -> level in allowedSet }
}

internal fun checkedReasoningEffort(
    requestedLevel: String?,
    wireLevel: String?,
    availableLevels: List<String>,
): String? {
    if (requestedLevel != null && availableLevels.any { it.equals(requestedLevel, ignoreCase = true) }) {
        return requestedLevel
    }
    if (wireLevel != null && availableLevels.any { it.equals(wireLevel, ignoreCase = true) }) {
        return wireLevel
    }
    return requestedLevel
}
