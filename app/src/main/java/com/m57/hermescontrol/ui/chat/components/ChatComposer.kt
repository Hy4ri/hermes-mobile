package com.m57.hermescontrol.ui.chat.components

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.CommandBlocklist
import com.m57.hermescontrol.data.ws.CommandCatalog
import com.m57.hermescontrol.ui.chat.ChatInputPolicy
import com.m57.hermescontrol.ui.chat.canOptimizePhoto
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.util.BidiUtils
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator

/**
 * The chat input bar: a single rounded card with the input on top and a
 * controls row (attach, model/reasoning pill, mic, send) inside it below.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
fun ChatInputBar(
    inputState: TextFieldState,
    onSend: () -> Unit,
    onMicTap: () -> Unit,
    isAgentTyping: Boolean,
    canInterrupt: Boolean = false,
    isConnected: Boolean,
    commandCatalog: CommandCatalog,
    isSessionReady: Boolean,
    sessionPreparationFailed: Boolean = false,
    slashUsageCounts: Map<String, Int> = emptyMap(),
    promptHistory: List<String> = emptyList(),
    promptHistorySuggestionsEnabled: Boolean = true,
    pendingAttachments: List<Attachment> = emptyList(),
    onCameraTap: () -> Unit = {},
    onImageTap: () -> Unit = {},
    onFileTap: () -> Unit = {},
    onRemoveAttachment: (Int) -> Unit = {},
    onSendOriginalChange: (Int, Boolean) -> Unit = { _, _ -> },
    onPreviewAttachment: (Attachment) -> Unit = {},
    // NEW: composer toolbar wiring
    currentSessionModel: String? = null,
    reasoningLevel: String? = null,
    onModelTap: () -> Unit = {},
    onReasoningTap: (String?) -> Unit = {},
    canDisableReasoning: Boolean? = null,
    supportsReasoning: Boolean? = null,
    reasoningEfforts: List<String>? = null,
    configuredEffort: String? = null,
    fastMode: Boolean = false,
    fastSupported: Boolean = false,
    isFastModeChanging: Boolean = false,
    onToggleFastMode: () -> Unit = {},
    showModelProvider: Boolean = false,
    reasoningWireLevel: String? = null,
    pendingReasoningLevel: String? = null,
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
    amplitudeProvider: () -> Float = { 0f },
    onStopGeneration: () -> Unit = {},
    receiveContentListener: ReceiveContentListener? = null,
    isReceivingContent: Boolean = false,
    promptSuggestion: String? = null,
    onDismissPromptSuggestion: () -> Unit = {},
    replyTarget: com.m57.hermescontrol.data.model.ReplyToTarget? = null,
    onDismissReplyTarget: () -> Unit = {},
) {
    val inputText = inputState.text.toString()
    // Allow sending while the agent is mid-turn or awaiting approval: the
    // gateway's prompt.submit busy-input policy queues it as the next turn
    // (tui_gateway/server.py:_handle_busy_submit), so the message is never
    // dropped. Slash commands were already allowed; regular prompts now are too.
    val canSend =
        !isReceivingContent && pendingReasoningLevel == null &&
            ChatInputPolicy.canSend(inputText, pendingAttachments, isConnected, isSessionReady)
    val hasDraft = inputText.isNotBlank() || pendingAttachments.isNotEmpty()

    LaunchedEffect(promptSuggestion, hasDraft) {
        if (promptSuggestion != null && hasDraft) {
            onDismissPromptSuggestion()
        }
    }

    // Attachment tray state
    var showAttachmentTray by remember { mutableStateOf(false) }
    // The voice-note strip renders inside the input field's decoration box, so
    // the field stays composed and focused through the whole hold and the
    // keyboard no longer collapses when recording starts (device follow-up,
    // #1247). The restore below is only a safety net for a focus that still
    // got lost (IME quirk); when the field kept focus, its IME state is left
    // exactly as the user left it.
    val inputFocusRequester = remember { FocusRequester() }
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    var inputFocused by remember { mutableStateOf(false) }
    var restoreInputFocus by remember { mutableStateOf(false) }
    // While a voice note records, the composer's trailing slots must not
    // morph: the send/queue AnimatedVisibility content would be disposed
    // under the holding finger, dropping the pointer loop (and with it the
    // release). The gesture loop already ignores these slots, so hold-start
    // freezes the slot layout synchronously (an effect would land a frame
    // late, after the slots already collapsed) and recording-end thaws them.
    val holdShowSend = remember { mutableStateOf(false) }
    val holdCanInterrupt = remember { mutableStateOf(false) }
    // Snapshot at hold/tap start: whether the keyboard was up (for the restore
    // safety net) and the trailing slot layout (frozen while recording, see
    // above).
    val snapshotComposerForRecording = {
        restoreInputFocus = inputFocused
        holdShowSend.value = hasDraft
        holdCanInterrupt.value = canInterrupt
    }
    val handleMicTap = {
        if (!isRecordingVoice) snapshotComposerForRecording()
        onMicTap()
    }
    val handleMicHoldStart = {
        snapshotComposerForRecording()
        onMicHoldStart()
    }
    // A hold can arm and still fail to start the recorder (permission denied,
    // mic busy). Drop the focus snapshot then, so the end of some later
    // recording cannot pop the keyboard on its behalf (review, PR #1280).
    val handleMicHoldEnd = {
        if (!isRecordingVoice) restoreInputFocus = false
        onMicHoldEnd()
    }
    val handleMicHoldCancel = {
        if (!isRecordingVoice) restoreInputFocus = false
        onMicHoldCancel()
    }
    LaunchedEffect(isRecordingVoice) {
        if (!isRecordingVoice && restoreInputFocus) {
            restoreInputFocus = false
            inputFocusRequester.requestFocus()
            softwareKeyboard?.show()
        }
    }
    // Telegram parity: the strip's hint slides and fades with the drag, so
    // the gesture reports its 1 → 0 cancel fraction here.
    val voiceSlideProgress = remember { mutableStateOf(1f) }
    // The "Slide up to lock recording" tooltip shows until the first
    // successful lock, then stays away (persisted, like Telegram).
    val context = LocalContext.current
    var voiceLockHintDone by remember {
        mutableStateOf(
            context
                .getSharedPreferences(VOICE_PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(VOICE_LOCK_HINT_KEY, false),
        )
    }
    LaunchedEffect(isVoiceNoteLocked) {
        if (isVoiceNoteLocked && !voiceLockHintDone) {
            voiceLockHintDone = true
            // Layoutlib previews stub SharedPreferences.Editor methods as null;
            // a failed hint-pref write must never crash the composer.
            runCatching {
                context
                    .getSharedPreferences(VOICE_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(VOICE_LOCK_HINT_KEY, true)
                    .apply()
            }
        }
    }
    val recording = isRecordingVoice
    val composerShowSend = if (recording) holdShowSend.value else hasDraft
    val composerCanInterrupt = if (recording) holdCanInterrupt.value else canInterrupt

    val palette = composerPalette()
    BackHandler(enabled = showAttachmentTray) { showAttachmentTray = false }

    Box {
        AnimatedVisibility(
            visible = true,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
        ) {
            // One floating card holds the whole composer: suggestions, attachments,
            // the input and the controls row. Flat fill, hairline edge, no shadow.
            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.large,
                color = palette.card,
                border = BorderStroke(width = 1.dp, color = palette.cardBorder),
            ) {
                Column(modifier = Modifier.padding(top = 8.dp, bottom = 10.dp)) {
                    if (isReceivingContent) {
                        val loadingLabel = stringResource(R.string.chat_image_paste_loading)
                        LinearProgressIndicator(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("chat_image_paste_progress")
                                    .semantics { contentDescription = loadingLabel },
                        )
                    }
                    // Commands hidden from the suggestion menu — desktop/CLI-only and
                    // TUI-only commands that don't function on mobile (issue #574).
                    // Single source of truth: CommandBlocklist.UNSUPPORTED, which is
                    // also enforced at dispatch time (issue #576, deliverable #3).
                    val commandNames =
                        (
                            CommandBlocklist.visibleCatalogCommands(commandCatalog) +
                                listOf("/btw", "/queue", "/fork", "/model", "/new", "/stop", "/pet", "/hatch")
                        ).distinct()
                            .filterNot(CommandBlocklist::contains)

                    androidx.compose.animation.AnimatedVisibility(
                        visible = inputText.startsWith("/") && !inputText.contains(" "),
                        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
                    ) {
                        val filteredCommands =
                            ChatInputPolicy.sortSlashSuggestions(
                                commandNames.filter { it.startsWith(inputText, ignoreCase = true) },
                                slashUsageCounts,
                            )
                        if (filteredCommands.isNotEmpty()) {
                            androidx.compose.material3.Surface(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border =
                                    BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                    ),
                            ) {
                                LazyColumn(
                                    modifier = Modifier.heightIn(max = 200.dp),
                                ) {
                                    items(filteredCommands, key = { it }) { cmd ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    cmd,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            },
                                            onClick = { inputState.replaceComposerDraft(cmd) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Prompt-history autocomplete: shared typed prompts from other surfaces
                    // (prompt.history.list) matching the current draft prefix.
                    val historyMatches =
                        promptHistorySuggestions(
                            history = promptHistory,
                            draft = inputText,
                            enabled = promptHistorySuggestionsEnabled,
                        )
                    androidx.compose.animation.AnimatedVisibility(
                        visible = historyMatches.isNotEmpty(),
                        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
                    ) {
                        androidx.compose.material3.Surface(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp)
                                    .testTag("prompt_history_suggestions"),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border =
                                BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                ),
                        ) {
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 160.dp),
                            ) {
                                items(historyMatches, key = { it }) { entry ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                entry,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        },
                                        onClick = { inputState.replaceComposerDraft(entry) },
                                    )
                                }
                            }
                        }
                    }

                    // Attachment preview chips
                    AnimatedVisibility(
                        visible = pendingAttachments.isNotEmpty(),
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        LazyRow(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            itemsIndexed(pendingAttachments) { index, attachment ->
                                AttachmentChip(
                                    attachment = attachment,
                                    onPreview = { onPreviewAttachment(attachment) },
                                    onRemove = { onRemoveAttachment(index) },
                                    onSendOriginalChange = { onSendOriginalChange(index, it) },
                                )
                            }
                        }
                    }

                    if (isConnected && !isSessionReady) {
                        Text(
                            text =
                                stringResource(
                                    if (sessionPreparationFailed) {
                                        R.string.chat_session_not_ready
                                    } else {
                                        R.string.chat_session_preparing
                                    },
                                ),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.placeholder,
                            modifier = Modifier.padding(horizontal = 20.dp).testTag("chat_session_preparing"),
                        )
                    }

                    AnimatedVisibility(
                        visible = replyTarget != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        replyTarget?.let { target ->
                            ReplyTargetBar(
                                target = target,
                                onDismiss = onDismissReplyTarget,
                            )
                        }
                    }

                    val visiblePromptSuggestion =
                        promptSuggestion?.takeIf {
                            it.isNotBlank() &&
                                !hasDraft &&
                                !isAgentTyping &&
                                !isRecordingVoice &&
                                !isTranscribingVoiceNote &&
                                isConnected &&
                                isSessionReady
                        }
                    AnimatedVisibility(
                        visible = visiblePromptSuggestion != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        visiblePromptSuggestion?.let { suggestion ->
                            PromptSuggestionChip(
                                text = suggestion,
                                onAccept = {
                                    inputState.replaceComposerDraft(suggestion)
                                    onDismissPromptSuggestion()
                                    inputFocusRequester.requestFocus()
                                    softwareKeyboard?.show()
                                },
                                onDismiss = onDismissPromptSuggestion,
                            )
                        }
                    }

                    // ── TOP ROW: Borderless input field ──
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val placeholderText =
                            when {
                                !isConnected -> {
                                    stringResource(R.string.chat_input_placeholder_not_connected)
                                }

                                ChatInputPolicy.showQueuePlaceholder(inputText, isAgentTyping) -> {
                                    stringResource(R.string.chat_input_placeholder_queue)
                                }

                                isAgentTyping -> {
                                    stringResource(R.string.chat_input_placeholder_waiting)
                                }

                                else -> {
                                    stringResource(R.string.chat_input_placeholder_type_message)
                                }
                            }

                        val ambientLayoutDirection = LocalLayoutDirection.current
                        val inputLayoutDirection =
                            remember(inputText, ambientLayoutDirection) {
                                BidiUtils.resolveLayoutDirection(
                                    inputText,
                                    fallback = ambientLayoutDirection,
                                )
                            }
                        val isInputRtl = inputLayoutDirection == LayoutDirection.Rtl

                        // The field stays composed while a voice note records —
                        // drawn transparent, with the strip overlaid on top — so
                        // focus and the keyboard survive the hold (device
                        // follow-up, #1247). The overlay is a sibling, not the
                        // field's decoration content: decorationBox content does
                        // not size the field, so the strip would be clipped to
                        // the empty field's line height and vanish (CI, PR
                        // #1351). Keystrokes mid-hold are swallowed, and the
                        // composer's send/stop slots stay frozen — flipping them
                        // under the finger would drop the hold.
                        Box(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp),
                        ) {
                            BasicTextField(
                                state = inputState,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .alpha(if (isRecordingVoice) 0f else 1f)
                                        .heightIn(min = 42.dp, max = 200.dp)
                                        .padding(vertical = 4.dp)
                                        .focusRequester(inputFocusRequester)
                                        .onFocusChanged { focusState ->
                                            inputFocused = focusState.isFocused
                                        }.testTag("chat_input")
                                        .then(
                                            if (receiveContentListener != null) {
                                                Modifier.contentReceiver(receiveContentListener)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                enabled = isConnected,
                                inputTransformation =
                                    InputTransformation {
                                        if (isRecordingVoice) revertAllChanges()
                                    },
                                textStyle =
                                    MaterialTheme.typography.bodyLarge.copy(
                                        color = palette.text,
                                        textAlign = if (isInputRtl) TextAlign.Right else TextAlign.Left,
                                        textDirection = if (isInputRtl) TextDirection.Rtl else TextDirection.Ltr,
                                    ),
                                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 8),
                                cursorBrush = SolidColor(palette.text),
                                decorator = { innerTextField ->
                                    Box(
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment =
                                            if (isInputRtl) {
                                                Alignment.CenterEnd
                                            } else {
                                                Alignment.CenterStart
                                            },
                                    ) {
                                        CompositionLocalProvider(
                                            LocalLayoutDirection provides inputLayoutDirection,
                                        ) {
                                            if (inputText.isEmpty() && !isRecordingVoice) {
                                                Text(
                                                    text = placeholderText,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    textAlign =
                                                        if (isInputRtl) TextAlign.Right else TextAlign.Left,
                                                    color = palette.placeholder,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                            // Full width so the caret/text anchor to the row edge
                                            // (start in RTL), not a wrap-sized box floating mid-row.
                                            Box(modifier = Modifier.fillMaxWidth()) {
                                                innerTextField()
                                            }
                                        }
                                    }
                                },
                            )
                            if (isRecordingVoice) {
                                // On top of the transparent field: keeps the
                                // strip's real 42 dp+ geometry instead of being
                                // clipped to the empty field's line height.
                                VoiceNoteRecordingPanel(
                                    slideProgress = voiceSlideProgress,
                                    locked = isVoiceNoteLocked,
                                    onCancel = onMicHoldCancel,
                                    amplitude = amplitudeProvider,
                                    modifier = Modifier.matchParentSize(),
                                )
                            }
                        }
                    }

                    // ── BOTTOM ROW: Toolbar ──
                    ComposerToolbar(
                        isConnected = isConnected,
                        currentSessionModel = currentSessionModel,
                        reasoningLevel = reasoningLevel,
                        isRecordingVoice = isRecordingVoice,
                        isTranscribingVoiceNote = isTranscribingVoiceNote,
                        enableVoiceNoteHold = enableVoiceNoteHold,
                        showLiveCallButton = showLiveCallButton,
                        onLiveCallTap = onLiveCallTap,
                        canSend = canSend,
                        showSend = composerShowSend,
                        onSend = onSend,
                        canInterrupt = composerCanInterrupt,
                        onStopGeneration = onStopGeneration,
                        onAttachTap = { showAttachmentTray = !showAttachmentTray },
                        onModelTap = onModelTap,
                        onReasoningSelected = onReasoningTap,
                        onMicTap = handleMicTap,
                        onMicHoldStart = handleMicHoldStart,
                        onMicHoldEnd = handleMicHoldEnd,
                        onMicHoldCancel = handleMicHoldCancel,
                        onMicLock = onMicLock,
                        isVoiceNoteLocked = isVoiceNoteLocked,
                        onSlideProgress = { voiceSlideProgress.value = it },
                        modifier = Modifier.testTag("chat_composer_toolbar"),
                        canDisableReasoning = canDisableReasoning,
                        supportsReasoning = supportsReasoning,
                        reasoningEfforts = reasoningEfforts,
                        configuredEffort = configuredEffort,
                        fastMode = fastMode,
                        fastSupported = fastSupported,
                        isFastModeChanging = isFastModeChanging,
                        onToggleFastMode = onToggleFastMode,
                        showModelProvider = showModelProvider,
                        reasoningWireLevel = reasoningWireLevel,
                        pendingReasoningLevel = pendingReasoningLevel,
                        isSessionReady = isSessionReady,
                    )

                    AttachmentTray(
                        visible = showAttachmentTray,
                        onDismissRequest = { showAttachmentTray = false },
                        onCameraTap = onCameraTap,
                        onImageTap = onImageTap,
                        onFileTap = onFileTap,
                    )
                }
            }
        }
        // Anchor at the BOTTOM-end — directly above the mic button the thumb
        // is holding. The earlier top-of-card anchor sat ~130 dp away from the
        // thumb and read as unrelated decoration, so the lock affordance went
        // unnoticed. The content grows upward (wrapContentHeight(Bottom,
        // unbounded)) and the offset lifts it clear of the button top.
        Box(modifier = Modifier.fillMaxWidth().height(0.dp)) {
            VoiceNoteLockHintOverlay(
                visible = isRecordingVoice && !isVoiceNoteLocked,
                showTextHint = !voiceLockHintDone && voiceSlideProgress.value >= 0.8f,
                modifier =
                    Modifier
                        .wrapContentHeight(align = Alignment.Bottom, unbounded = true)
                        .align(Alignment.BottomEnd)
                        .offset(y = (-54).dp)
                        .padding(end = 6.dp),
            )
        }
    }
}

/**
 * Telegram-style lock affordance floating over the composer while a voice
 * note records: the outlined lock icon with the "Slide up to lock recording"
 * tooltip beside it. The tooltip shows only until the first successful lock
 * (persisted in [VOICE_PREFS_NAME]); the icon rides along until the recording
 * locks hands-free.
 */
@Composable
private fun VoiceNoteLockHintOverlay(
    visible: Boolean,
    showTextHint: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!visible) {
        return
    }
    val palette = composerPalette()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showTextHint) {
            Text(
                text = stringResource(R.string.chat_voice_lock_hint),
                style = MaterialTheme.typography.labelSmall,
                color = palette.text,
                maxLines = 1,
                modifier =
                    Modifier
                        .background(palette.card, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier =
                    Modifier
                        .size(36.dp)
                        .background(palette.control, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = palette.placeholder,
                    modifier = Modifier.size(18.dp),
                )
            }
            // The track: a short line from the lock circle down toward the mic
            // button — the affordance reads as "the thing above your thumb",
            // and the direction of the gesture is implied by where it sits.
            Box(
                modifier =
                    Modifier
                        .width(1.5.dp)
                        .height(12.dp)
                        .background(palette.placeholder.copy(alpha = 0.6f)),
            )
        }
    }
}

/** Shared prefs file for the voice-note UI. */
private const val VOICE_PREFS_NAME = "chat_voice_prefs"

/** Set after the first successful hands-free lock, silencing the hint. */
private const val VOICE_LOCK_HINT_KEY = "voice_note_lock_hint_done"

/**
 * Reusable attachment chip composable for showing a pending attachment
 * with a remove button.
 */
@Composable
fun AttachmentChip(
    attachment: Attachment,
    onPreview: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onSendOriginalChange: (Boolean) -> Unit = {},
) {
    val thumbnail = attachment.uri
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (attachment.isImage) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = attachment.name,
                    modifier =
                        Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onPreview)
                            .testTag("attachment_preview"),
                    contentScale = ContentScale.Crop,
                )
                Spacer(modifier = Modifier.width(4.dp))
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = attachment.name,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = attachment.name,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp),
            )
            if (attachment.canOptimizePhoto()) {
                FilterChip(
                    selected = attachment.sendOriginal,
                    onClick = { onSendOriginalChange(!attachment.sendOriginal) },
                    label = { Text(stringResource(R.string.chat_attachment_send_original)) },
                    modifier = Modifier.padding(start = 4.dp).heightIn(min = 48.dp).testTag("attachment_send_original"),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.chat_attach_remove_desc),
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ReplyTargetBar(
    target: com.m57.hermescontrol.data.model.ReplyToTarget,
    onDismiss: () -> Unit,
) {
    val label =
        stringResource(
            if (target.author == "assistant") {
                R.string.chat_reply_to_assistant
            } else {
                R.string.chat_reply_to_you
            },
        )
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .testTag("composer_reply_target_bar"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Reply,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = target.excerpt.replace('\n', ' '),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp).testTag("composer_reply_dismiss"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.chat_reply_dismiss),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PromptSuggestionChip(
    text: String,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ambientDirection = LocalLayoutDirection.current
    val textDirection =
        remember(text, ambientDirection) {
            if (BidiUtils.resolveLayoutDirection(text, fallback = ambientDirection) == LayoutDirection.Rtl) {
                TextDirection.Rtl
            } else {
                TextDirection.Ltr
            }
        }
    val chipDescription = stringResource(R.string.chat_prompt_suggestion_cd, text)

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onAccept)
                .testTag("composer_prompt_suggestion")
                .semantics { contentDescription = chipDescription },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border =
            BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
            ),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(textDirection = textDirection),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(40.dp).testTag("composer_prompt_suggestion_dismiss"),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.chat_prompt_suggestion_dismiss),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private const val PROMPT_HISTORY_SUGGESTION_LIMIT = 5

/**
 * Prompt-history completions for [draft]: newest-first entries starting with the
 * draft (leading whitespace ignored), excluding an exact match. Pure so the
 * matching rule is unit-testable without composing.
 */
internal fun promptHistorySuggestions(
    history: List<String>,
    draft: String,
    enabled: Boolean = true,
): List<String> {
    if (!enabled) return emptyList()
    val prefix = draft.trimStart()
    if (prefix.isEmpty() || prefix.startsWith("/")) return emptyList()
    return history
        .filter { it.length > prefix.length && it.startsWith(prefix, ignoreCase = true) }
        .distinct()
        .take(PROMPT_HISTORY_SUGGESTION_LIMIT)
}
