package com.m57.hermescontrol.assistant.panel

import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.components.SpeechText
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.pet.isReduceMotionEnabled
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState

private val PanelMaxWidth = 640.dp

/** Height of one round button. The message field is at least this tall. */
private val ControlSize = 52.dp
private val ControlGap = 8.dp
private val HeaderActionSize = 48.dp
private val RowTopPadding = 8.dp

/** The untouched message box stays about this wide: the add button and a short hint. */
private val CompactFieldMax = 168.dp
private val OrbSize = 72.dp
private val OrbSizeWithKeyboard = 36.dp
private val ReplyMaxHeight = 132.dp
private val PanelResize = tween<IntSize>(durationMillis = 280, easing = FastOutSlowInEasing)

internal class PanelActions(
    val onClose: () -> Unit = {},
    val onOpenApp: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onShowAgents: () -> Unit = {},
    val onSelectAgent: (PanelAgent) -> Unit = {},
    val onToggleMute: () -> Unit = {},
    val onToggleSpeaker: () -> Unit = {},
    val onStartCall: () -> Unit = {},
    val onEndCall: () -> Unit = {},
    /** Ends the call and stays open for typing. */
    val onChooseText: () -> Unit = {},
    val onRetry: () -> Unit = {},
    /** Sends the text of the input field and clears it when the chat took it. */
    val onSend: () -> Unit = {},
    val onPick: (PanelPick) -> Unit = {},
    val onRemoveAttachment: (Int) -> Unit = {},
    val onLoadSkills: () -> Unit = {},
    /** Puts the skill's text in the input field. */
    val onSkill: (Skill) -> Unit = {},
    val onLoadPlugins: () -> Unit = {},
    /** Puts the plugin's text in the input field. It does not enable or change the plugin. */
    val onPlugin: (PluginInfo) -> Unit = {},
)

/**
 * Places the panel on the bottom edge and leaves the app behind it visible. A tap outside closes it. It has no
 * semantics of its own: the Close button is the accessible way out.
 */
@Composable
internal fun PanelFrame(
    onClose: () -> Unit,
    abovePanel: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    // A sibling and not the parent of the panel, so that the panel and shortcut own only their own touches.
    Box(Modifier.fillMaxSize().pointerInput(onClose) { detectTapGestures { onClose() } })
    Layout(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                ).imePadding(),
        content = {
            Surface(
                modifier = Modifier.widthIn(max = PanelMaxWidth).fillMaxWidth().testTag("assistant_panel"),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding()) { content() }
            }
            Box { abovePanel() }
        },
    ) { children, constraints ->
        val available = constraints.copy(minWidth = 0, minHeight = 0)
        val panel = children[0].measure(available)
        val inset = 12.dp.roundToPx()
        val gap = 4.dp.roundToPx()
        val shortcut = children[1].measure(available.copy(maxWidth = (panel.width - 2 * inset).coerceAtLeast(0)))
        val panelX = (constraints.maxWidth - panel.width) / 2
        val panelY = constraints.maxHeight - panel.height
        layout(constraints.maxWidth, constraints.maxHeight) {
            panel.placeRelative(panelX, panelY)
            // Do not shrink the panel or overlay the IME to fit a shortcut on a short screen.
            if (shortcut.width > 0 && shortcut.height + gap <= panelY) {
                shortcut.placeRelative(panelX + inset, panelY - shortcut.height - gap)
            }
        }
    }
}

/** A panel with one message and its actions: locked, loading or unusable. */
@Composable
internal fun PanelNotice(
    message: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    action: Pair<String, () -> Unit>? = null,
    secondaryAction: Pair<String, () -> Unit>? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        title?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExpressiveTextButton(onClick = onClose) { Text(stringResource(R.string.action_close)) }
            secondaryAction?.let { (label, onClick) -> ExpressiveTextButton(onClick = onClick) { Text(label) } }
            action?.let { (label, onClick) ->
                ExpressiveTextButton(onClick = onClick, modifier = Modifier.testTag("assistant_panel_action")) {
                    Text(label)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AssistantPanelContent(
    state: AssistantPanelState,
    chat: ChatUiState?,
    call: VoiceLiveUiState,
    reply: String?,
    actions: PanelActions,
    modifier: Modifier = Modifier,
    /** The open chat's draft; null while no chat is open, so nothing can be typed for an agent that is not there. */
    input: TextFieldState? = null,
    /** Read while the orb draws. They change many times a second, so they are not part of [call] here. */
    levels: () -> PanelOrbLevels = { PanelOrbLevels() },
    /** Screen is offered only while this app is the assistant and the phone is unlocked. */
    screenCaptureAvailable: Boolean = false,
    /** The user chose to type. A real panel always opens on the call. */
    textMode: Boolean = false,
) {
    val displayPhase = displayPhase(state, chat, call)
    val status = panelStatus(state, chat, call.copy(phase = displayPhase))
    // A running call always shows its own controls, wherever it was started.
    val textOnly = textMode && !call.isActive
    var messageFocused by remember { mutableStateOf(false) }
    val transcript =
        panelTranscriptText(
            stage = state.stage,
            commandRefused = state.commandRefused,
            captionsWhenTyped = state.captionsWhenTyped,
            call = call,
            reply = reply,
            refusedText = stringResource(R.string.assistant_panel_no_commands),
            textOnly = textOnly,
        )
    var skillsOpen by rememberSaveable { mutableStateOf(false) }
    var pluginsOpen by rememberSaveable { mutableStateOf(false) }
    val statusLines: @Composable () -> Unit = { PanelStatusLines(state, call, status, actions) }
    Column(modifier = modifier.fillMaxWidth()) {
        // Reserve space for Close and the call controls before measuring anything above the dock.
        Column(Modifier.weight(1f, fill = false).clipToBounds()) {
            PanelHeader(state = state, textOnly = textOnly, actions = actions)
            if (pluginsOpen && state.stage == PanelStage.READY) {
                PanelPluginPicker(
                    agent = state.agent,
                    plugins = state.plugins,
                    onLoad = actions.onLoadPlugins,
                    onPick = {
                        pluginsOpen = false
                        actions.onPlugin(it)
                    },
                    onClose = { pluginsOpen = false },
                    modifier = Modifier.weight(1f, fill = false),
                    status = {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { statusLines() }
                    },
                )
            } else if (skillsOpen && state.stage == PanelStage.READY) {
                PanelSkillPicker(
                    agent = state.agent,
                    skills = state.skills,
                    onLoad = actions.onLoadSkills,
                    onPick = {
                        skillsOpen = false
                        actions.onSkill(it)
                    },
                    onClose = { skillsOpen = false },
                    modifier = Modifier.weight(1f, fill = false),
                    status = {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { statusLines() }
                    },
                )
            } else {
                Column(
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    statusLines()
                    transcript?.let { PanelTranscript(it) }
                    if (status.showOrb && !textOnly) {
                        val keyboard = messageFocused && WindowInsets.isImeVisible
                        val reducedMotion = isReduceMotionEnabled(LocalContext.current)
                        PanelOrb(
                            phase = displayPhase,
                            isMuted = call.isMuted,
                            levels = levels,
                            size =
                                animateDpAsState(
                                    targetValue = if (keyboard) OrbSizeWithKeyboard else OrbSize,
                                    animationSpec = if (reducedMotion) snap() else tween(220),
                                    label = "assistant_panel_orb_size",
                                ).value,
                        )
                    }
                }
            }
            val attachments = chat?.pendingAttachments.orEmpty()
            if (state.stage == PanelStage.READY && attachments.isNotEmpty()) {
                PanelAttachmentChips(
                    attachments = attachments,
                    onRemove = actions.onRemoveAttachment,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = RowTopPadding),
                )
            }
        }
        PanelControls(
            state = state,
            chat = chat,
            call = call,
            input = input,
            textOnly = textOnly,
            actions = actions,
            onSkills = {
                pluginsOpen = false
                skillsOpen = true
            },
            onPlugins = {
                skillsOpen = false
                pluginsOpen = true
            },
            screenCaptureAvailable = screenCaptureAvailable,
            messageFocused = messageFocused,
            onMessageFocusChange = { messageFocused = it },
        )
    }
}

private fun displayPhase(
    state: AssistantPanelState,
    chat: ChatUiState?,
    call: VoiceLiveUiState,
): VoiceLivePhase =
    if (state.stage == PanelStage.OPENING) {
        VoiceLivePhase.CONNECTING
    } else {
        panelCallPhase(
            turnBusy = chat?.isMainTurnBusy == true || chat?.isSending == true,
            callPhase = call.phase,
        )
    }

@Composable
private fun PanelStatusLines(
    state: AssistantPanelState,
    call: VoiceLiveUiState,
    status: PanelStatus,
    actions: PanelActions,
) {
    val commandRejection =
        call.inputNotice?.takeIf { state.stage == PanelStage.READY && call.isActive }?.let {
            PanelStatus(stringResource(it), isError = true)
        }
    val mutedName = mutedAgentName(state.agent?.name.orEmpty(), call)
    val muted = mutedName?.let { PanelStatus(stringResource(R.string.assistant_panel_muted, it)) }
    if (commandRejection != null && !status.isCallPhase) {
        PanelStatusLine(status = commandRejection, actions = actions)
    }
    val primary = if (status.isCallPhase) commandRejection ?: status else status
    panelStatusLines(primary, muted).forEach { PanelStatusLine(status = it, actions = actions) }
}

@Composable
private fun PanelHeader(
    state: AssistantPanelState,
    textOnly: Boolean,
    actions: PanelActions,
) {
    val click = rememberSoftClick()
    val textLabel =
        stringResource(if (textOnly) R.string.voice_live_start_call else R.string.assistant_panel_text_only)
    Box(
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = RowTopPadding),
        contentAlignment = Alignment.Center,
    ) {
        // Align the tooltip wrappers so the agent picker cannot cover either button.
        Box(Modifier.align(Alignment.CenterStart)) {
            HermesIconButton(
                imageVector = if (textOnly) Icons.Filled.PhoneInTalk else Icons.AutoMirrored.Filled.Chat,
                label = textLabel,
                onClick = {
                    click()
                    if (textOnly) actions.onStartCall() else actions.onChooseText()
                },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(HeaderActionSize).testTag("assistant_panel_text_mode"),
            )
        }
        state.agent?.let { agent -> AgentPicker(agent = agent, state = state, actions = actions) }
        Box(Modifier.align(Alignment.CenterEnd)) {
            HermesIconButton(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                label = stringResource(R.string.assistant_panel_open_app),
                onClick = actions.onOpenApp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(HeaderActionSize).testTag("assistant_panel_open_app"),
            )
        }
    }
}

@Composable
private fun AgentPicker(
    agent: PanelAgent,
    state: AssistantPanelState,
    actions: PanelActions,
) {
    var expanded by remember { mutableStateOf(false) }
    val switchLabel = stringResource(R.string.agent_switcher_label)
    // Room for the text switch and the open-app button keeps the name centred.
    Box(modifier = Modifier.padding(horizontal = 56.dp)) {
        Surface(
            onClick = {
                actions.onShowAgents()
                expanded = true
            },
            enabled = state.canSwitchAgent,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier
                    .heightIn(min = 48.dp)
                    .testTag("assistant_panel_agent")
                    .semantics {
                        role = Role.DropdownList
                        // Read together with the name inside.
                        if (state.canSwitchAgent) contentDescription = switchLabel
                    },
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotAvatar(
                    name = agent.name,
                    avatar = agent.avatar,
                    size = 28.dp,
                    showPresence = false,
                    contentDescription = null,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = agent.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (state.canSwitchAgent) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(280.dp),
        ) {
            val rows = state.agents.ifEmpty { listOf(agent) }
            rows.forEach { row ->
                AgentRow(
                    agent = row,
                    isActive = row.ref == agent.ref,
                    onClick = {
                        expanded = false
                        actions.onSelectAgent(row)
                    },
                )
            }
            if (state.agentsLoading) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.assistant_panel_loading_agents)) },
                    onClick = {},
                    enabled = false,
                    leadingIcon = {
                        ExpressiveCircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    },
                )
            }
        }
    }
}

@Composable
private fun AgentRow(
    agent: PanelAgent,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val detail =
        listOfNotNull(
            agent.gatewayName,
            stringResource(R.string.assistant_panel_not_signed_in).takeUnless { agent.signedIn },
        ).joinToString(" · ")
    DropdownMenuItem(
        text = {
            Column {
                Text(
                    text = agent.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail.isNotEmpty()) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        onClick = onClick,
        leadingIcon = {
            BotAvatar(
                name = agent.name,
                avatar = agent.avatar,
                size = 36.dp,
                showPresence = false,
                contentDescription = null,
            )
        },
        trailingIcon = {
            if (isActive) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        modifier =
            Modifier
                .testTag("assistant_panel_agent_${agent.ref.connectionProfileId}_${agent.ref.profileName}")
                .semantics { selected = isActive },
    )
}

internal enum class PanelAction { RETRY, OPEN_APP, OPEN_SETTINGS }

internal data class PanelStatus(
    val text: String,
    val isError: Boolean = false,
    val showOrb: Boolean = false,
    /** Says only what the call is doing, such as listening. */
    val isCallPhase: Boolean = false,
    val actions: List<PanelAction> = emptyList(),
)

/** [muted] is on screen for as long as the call is muted: first, or right below an error. */
internal fun panelStatusLines(
    status: PanelStatus,
    muted: PanelStatus?,
): List<PanelStatus> =
    when {
        muted == null -> listOf(status)
        status.isError -> listOf(status, muted)
        status.isCallPhase -> listOf(muted)
        else -> listOf(muted, status)
    }

/** The call without what ticks along by itself, so that the panel is composed only when something else changed. */
internal fun VoiceLiveUiState.withoutTicks() = copy(micLevel = 0f, assistantLevel = 0f, elapsedSeconds = 0L)

internal fun panelCallPhase(
    turnBusy: Boolean,
    callPhase: VoiceLivePhase,
): VoiceLivePhase =
    if (callPhase == VoiceLivePhase.LISTENING && turnBusy) {
        VoiceLivePhase.THINKING
    } else {
        callPhase
    }

@Composable
private fun panelStatus(
    state: AssistantPanelState,
    chat: ChatUiState?,
    call: VoiceLiveUiState,
): PanelStatus {
    val name = state.agent?.name.orEmpty()
    state.refused?.let { (agent, problem) ->
        return problemStatus(problem, agent.name).copy(showOrb = call.isActive)
    }
    state.pickProblem?.let { problem ->
        val text =
            when (problem) {
                PanelPickProblem.DROPPED -> R.string.assistant_panel_pick_dropped
                PanelPickProblem.FAILED -> R.string.assistant_panel_pick_failed
                PanelPickProblem.NOT_READY -> R.string.assistant_panel_pick_not_ready
                PanelPickProblem.SCREEN -> R.string.assistant_panel_screen_failed
            }
        return PanelStatus(stringResource(text), isError = true, showOrb = call.isActive)
    }
    return when (state.stage) {
        PanelStage.WAITING -> {
            PanelStatus(stringResource(R.string.voice_live_phase_connecting))
        }

        PanelStage.OPENING -> {
            PanelStatus(stringResource(R.string.assistant_panel_opening, name), showOrb = true)
        }

        PanelStage.BLOCKED -> {
            val problem = problemStatus(state.problem ?: PanelProblem.OFFLINE, name)
            problem.copy(actions = listOf(PanelAction.RETRY) + problem.actions)
        }

        PanelStage.READY -> {
            readyStatus(state, chat, call, name)
        }
    }
}

@Composable
private fun readyStatus(
    state: AssistantPanelState,
    chat: ChatUiState?,
    call: VoiceLiveUiState,
    name: String,
): PanelStatus {
    val chatError = chat?.errorMessage ?: chat?.replyFailure?.details
    return when {
        state.callProblem == PanelCallProblem.LIMIT -> {
            PanelStatus(
                text = stringResource(R.string.assistant_panel_call_limit),
                isError = true,
                actions = listOf(PanelAction.RETRY),
            )
        }

        call.phase == VoiceLivePhase.ERROR -> {
            callFailureStatus(call)
        }

        chat != null && chat.connectionStatus != ConnectionStatus.CONNECTED -> {
            when (chat.connectionStatus) {
                ConnectionStatus.AUTH_EXPIRED -> {
                    problemStatus(PanelProblem.SIGNED_OUT, name)
                }

                ConnectionStatus.NO_NETWORK -> {
                    PanelStatus(stringResource(R.string.chat_status_no_network), isError = true)
                }

                else -> {
                    PanelStatus(stringResource(R.string.chat_status_reconnecting), showOrb = call.isActive)
                }
            }
        }

        chat?.needsAnswerInApp() == true -> {
            PanelStatus(
                text = stringResource(R.string.assistant_panel_needs_answer, name),
                showOrb = call.isActive,
                actions = listOf(PanelAction.OPEN_APP),
            )
        }

        chatError != null -> {
            PanelStatus(
                stringResource(R.string.assistant_panel_message_failed),
                isError = true,
                showOrb = call.isActive,
            )
        }

        call.isActive -> {
            if (call.errorMessage != null) {
                callFailureStatus(call)
            } else {
                PanelStatus(callStatus(call, name), showOrb = true, isCallPhase = true)
            }
        }

        state.callProblem == PanelCallProblem.MIC_DENIED -> {
            PanelStatus(
                text = stringResource(R.string.assistant_panel_mic_denied),
                isError = true,
                actions = listOf(PanelAction.RETRY, PanelAction.OPEN_SETTINGS),
            )
        }

        state.callProblem == PanelCallProblem.NO_ENGINE -> {
            PanelStatus(
                text = stringResource(R.string.assistant_panel_no_engine, name),
                isError = true,
                actions = listOf(PanelAction.RETRY),
            )
        }

        chat?.isMainTurnBusy == true || chat?.isSending == true -> {
            PanelStatus(stringResource(R.string.assistant_panel_working, name))
        }

        state.isNewChat -> {
            PanelStatus(stringResource(R.string.assistant_panel_new_chat, name))
        }

        else -> {
            PanelStatus(stringResource(R.string.assistant_panel_idle))
        }
    }
}

@Composable
private fun callStatus(
    call: VoiceLiveUiState,
    name: String,
): String =
    when {
        call.phase == VoiceLivePhase.CONNECTING -> {
            stringResource(R.string.voice_live_phase_connecting)
        }

        call.phase == VoiceLivePhase.SPEAKING -> {
            stringResource(R.string.voice_live_phase_speaking)
        }

        call.phase == VoiceLivePhase.THINKING -> {
            call.activeToolStatusRes?.let { stringResource(it, *call.activeToolStatusArgs.toTypedArray()) }
                ?: call.activeToolStatus
                ?: stringResource(R.string.assistant_panel_working, name)
        }

        else -> {
            stringResource(R.string.voice_live_phase_listening)
        }
    }

@Composable
private fun problemStatus(
    problem: PanelProblem,
    name: String,
): PanelStatus {
    val openApp = listOf(PanelAction.OPEN_APP)
    return when (problem) {
        PanelProblem.SIGNED_OUT -> {
            val text =
                if (name.isEmpty()) {
                    stringResource(R.string.assistant_panel_signed_out_any)
                } else {
                    stringResource(R.string.assistant_panel_signed_out, name)
                }
            PanelStatus(text, isError = true, actions = openApp)
        }

        PanelProblem.PROFILE_LOCKED -> {
            PanelStatus(stringResource(R.string.assistant_panel_profile_locked), isError = true)
        }

        PanelProblem.AGENT_MISSING -> {
            PanelStatus(stringResource(R.string.assistant_panel_agent_missing, name), isError = true)
        }

        PanelProblem.LAN_PERMISSION -> {
            PanelStatus(
                stringResource(R.string.connect_error_lan_permission_denied),
                isError = true,
                actions = openApp,
            )
        }

        PanelProblem.STORAGE -> {
            PanelStatus(stringResource(R.string.db_unavailable_title), isError = true, actions = openApp)
        }

        PanelProblem.OFFLINE -> {
            PanelStatus(stringResource(R.string.assistant_panel_offline, name), isError = true)
        }

        PanelProblem.SWITCH_FAILED -> {
            PanelStatus(stringResource(R.string.assistant_panel_switch_failed, name), isError = true)
        }

        PanelProblem.BOT_CHAT_FAILED -> {
            PanelStatus(stringResource(R.string.assistant_panel_bot_chat_failed, name), isError = true)
        }
    }
}

@Composable
private fun PanelStatusLine(
    status: PanelStatus,
    actions: PanelActions,
) {
    Row(
        modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (status.isError) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = LocalHermesStatusColors.current.error,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = status.text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f, fill = false).testTag("assistant_panel_status"),
        )
    }
    if (status.actions.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            status.actions.forEach { action ->
                val (label, onClick) =
                    when (action) {
                        PanelAction.RETRY -> R.string.action_retry to actions.onRetry
                        PanelAction.OPEN_APP -> R.string.assistant_panel_open_app to actions.onOpenApp
                        PanelAction.OPEN_SETTINGS -> R.string.assistant_panel_open_settings to actions.onOpenSettings
                    }
                ExpressiveTextButton(onClick = onClick, modifier = Modifier.testTag("assistant_panel_$action")) {
                    Text(stringResource(label))
                }
            }
        }
    }
}

@Composable
private fun callFailureStatus(call: VoiceLiveUiState) =
    PanelStatus(
        text =
            stringResource(
                if (call.isLimitError) R.string.assistant_panel_call_limit else R.string.assistant_panel_call_failed,
            ),
        isError = true,
        showOrb = call.isActive,
        actions = if (call.isActive) emptyList() else listOf(PanelAction.RETRY),
    )

/** The agent named in the mute line, or null when this call is not muted. The phase does not matter. */
internal fun mutedAgentName(
    agentName: String,
    call: VoiceLiveUiState,
): String? = agentName.takeIf { call.isActive && call.isMuted }

/** The one line of conversation that matters now: a typed reply, or the newest live caption. */
internal fun panelTranscriptText(
    stage: PanelStage,
    commandRefused: Boolean,
    captionsWhenTyped: Int?,
    call: VoiceLiveUiState,
    reply: String?,
    refusedText: String,
    textOnly: Boolean = false,
): String? {
    if (stage != PanelStage.READY) return null
    if (commandRefused) return refusedText
    if (textOnly) return reply?.let(SpeechText::stripMarkdownForSpeech)?.takeIf { it.isNotBlank() }
    val typedLast = captionsWhenTyped == call.transcriptRevision
    if (typedLast) return reply?.let(SpeechText::stripMarkdownForSpeech)?.takeIf { it.isNotBlank() }
    return call.liveHearingText.takeIf { it.isNotBlank() } ?: call.captions.lastOrNull()?.text
}

@Composable
private fun PanelTranscript(text: String) {
    val scroll = rememberScrollState()
    LaunchedEffect(text, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier =
            Modifier
                .padding(top = 8.dp)
                .heightIn(max = ReplyMaxHeight)
                .verticalScroll(scroll)
                .testTag("assistant_panel_transcript"),
    )
}

/**
 * The open message box sits above the buttons only when they still fit in [maxHeight].
 * Otherwise they stay beside it, so Close is not pushed off a short screen.
 */
internal fun panelControlsStack(
    messageOpen: Boolean,
    maxHeight: Int,
    buttonsStack: Int,
    gap: Int,
    minField: Int,
): Boolean {
    if (!messageOpen || maxHeight == Constraints.Infinity) return messageOpen
    return maxHeight - gap - buttonsStack >= minField
}

@Composable
private fun PanelControls(
    state: AssistantPanelState,
    chat: ChatUiState?,
    call: VoiceLiveUiState,
    input: TextFieldState?,
    textOnly: Boolean,
    actions: PanelActions,
    onSkills: () -> Unit,
    onPlugins: () -> Unit,
    screenCaptureAvailable: Boolean,
    messageFocused: Boolean,
    onMessageFocusChange: (Boolean) -> Unit,
) {
    val resize = if (isReduceMotionEnabled(LocalContext.current)) snap<IntSize>() else PanelResize
    val draft = input?.text
    val hasAttachments = !chat?.pendingAttachments.isNullOrEmpty()
    // Tapped, typed, or holding an attachment: the box takes the whole row and the buttons stack.
    val messageOpen = messageFocused || draft?.isNotBlank() == true || hasAttachments
    val showMic = !textOnly
    // The panel has no text-mode speech player. This button controls live playout only.
    val showSpeaker = call.isActive
    val voiceOff = call.isVoiceSilenced
    val speakerLabel =
        stringResource(
            if (voiceOff) R.string.assistant_panel_voice_turn_on else R.string.assistant_panel_voice_turn_off,
        )
    val speakerIcon = if (voiceOff) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp
    Layout(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
                .animateContentSize(animationSpec = resize),
        content = {
            MessageField(
                agent = state.agent,
                input = input.takeIf { state.stage == PanelStage.READY },
                canSend = chat?.isConnected == true,
                hasAttachments = hasAttachments,
                expanded = messageOpen,
                onFocusChange = onMessageFocusChange,
                onSend = actions.onSend,
                onPick = actions.onPick,
                onSkills = onSkills,
                onPlugins = onPlugins,
                screenCaptureAvailable = screenCaptureAvailable,
                modifier = Modifier.testTag("assistant_panel_message_box"),
            )
            if (showMic) {
                if (call.isActive) {
                    RoundControl(
                        icon = if (call.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                        label =
                            stringResource(
                                if (call.isMuted) R.string.voice_live_unmute else R.string.voice_live_mute,
                            ),
                        onClick = actions.onToggleMute,
                        enabled = call.phase != VoiceLivePhase.CONNECTING,
                        highlighted = call.isMuted,
                        modifier = Modifier.testTag("assistant_panel_mute"),
                    )
                } else {
                    RoundControl(
                        icon = Icons.Filled.Mic,
                        label = stringResource(R.string.voice_live_start_call),
                        onClick = actions.onStartCall,
                        enabled = state.stage == PanelStage.READY,
                        modifier = Modifier.testTag("assistant_panel_start_call"),
                    )
                }
            }
            if (showSpeaker) {
                RoundControl(
                    icon = speakerIcon,
                    label = speakerLabel,
                    onClick = actions.onToggleSpeaker,
                    highlighted = voiceOff,
                    modifier = Modifier.testTag("assistant_panel_speaker"),
                )
            }
            RoundControl(
                icon = Icons.Filled.Close,
                label = stringResource(R.string.action_close),
                onClick = actions.onClose,
                modifier = Modifier.testTag("assistant_panel_close"),
            )
        },
    ) { measurables, constraints ->
        val available = controlConstraints(constraints, hasAttachments)
        measureControls(measurables, available, messageOpen, showMic, showSpeaker)
    }
}

/** Switch to side-by-side controls before the stack squeezes the header or attachment actions out of view. */
private fun MeasureScope.controlConstraints(
    constraints: Constraints,
    hasAttachments: Boolean,
): Constraints {
    if (!constraints.hasBoundedHeight) return constraints
    val header = HeaderActionSize.roundToPx() + RowTopPadding.roundToPx()
    val chips = if (hasAttachments) PanelThumbnailHeight.roundToPx() + RowTopPadding.roundToPx() else 0
    // Above a tall keyboard even the header may have to yield to the hang-up button.
    val available = maxOf(constraints.minHeight, ControlSize.roundToPx(), constraints.maxHeight - header - chips)
    return constraints.copy(maxHeight = minOf(available, constraints.maxHeight))
}

private fun MeasureScope.measureControls(
    measurables: List<Measurable>,
    constraints: Constraints,
    messageOpen: Boolean,
    showMic: Boolean,
    showSpeaker: Boolean,
): MeasureResult {
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val mic = if (showMic) measurables[1].measure(loose) else null
    val speaker = if (showSpeaker) measurables[if (showMic) 2 else 1].measure(loose) else null
    val close = measurables.last().measure(loose)
    return measureControlLayout(measurables.first(), constraints, messageOpen, ControlButtons(mic, speaker, close))
}

private data class ControlButtons(
    val mic: Placeable?,
    val speaker: Placeable?,
    val close: Placeable,
)

private fun MeasureScope.measureControlLayout(
    message: Measurable,
    constraints: Constraints,
    messageOpen: Boolean,
    buttons: ControlButtons,
): MeasureResult {
    val (mic, speaker, close) = buttons
    val gap = ControlGap.roundToPx()
    val compactMax = CompactFieldMax.roundToPx()
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val boundedW = constraints.hasBoundedWidth
    val parentWidth = constraints.maxWidth
    val speakerRow = speaker?.let { gap + it.height } ?: 0
    val buttonsStack = close.height + speakerRow + (mic?.let { gap + it.height } ?: 0)
    val oneRow = constraints.maxHeight < close.height + speakerRow
    val besideCluster =
        close.width + (mic?.let { it.width + gap } ?: 0) +
            (speaker?.takeIf { oneRow }?.let { it.width + gap } ?: 0)
    val useStack =
        panelControlsStack(
            messageOpen = messageOpen,
            maxHeight = constraints.maxHeight,
            buttonsStack = buttonsStack,
            gap = gap,
            minField = close.height,
        )
    val room = (parentWidth - besideCluster - gap).coerceAtLeast(0)
    val fieldMaxW =
        when {
            !boundedW -> constraints.maxWidth
            useStack -> parentWidth
            messageOpen -> room
            else -> minOf(compactMax, room)
        }
    val fieldMaxH =
        if (useStack && constraints.hasBoundedHeight) {
            constraints.maxHeight - gap - buttonsStack
        } else {
            constraints.maxHeight
        }
    val field = message.measure(loose.copy(maxWidth = fieldMaxW, maxHeight = fieldMaxH))
    val natural =
        if (useStack) {
            field.height + gap + buttonsStack
        } else {
            maxOf(field.height, close.height + if (oneRow) 0 else speakerRow)
        }
    val height =
        minOf(natural, constraints.maxHeight)
    val width =
        when {
            boundedW -> parentWidth
            useStack -> field.width
            else -> field.width + gap + besideCluster
        }
    return layout(width, height) {
        placeControls(buttons, field, IntSize(width, height), gap, useStack, oneRow)
    }
}

private fun Placeable.PlacementScope.placeControls(
    buttons: ControlButtons,
    field: Placeable,
    size: IntSize,
    gap: Int,
    useStack: Boolean,
    oneRow: Boolean,
) {
    val (mic, speaker, close) = buttons
    val width = size.width
    val height = size.height
    if (useStack) {
        field.placeRelative(0, 0)
        var y = height - close.height
        close.placeRelative(width - close.width, y)
        if (speaker != null) {
            y -= gap + speaker.height
            speaker.placeRelative(width - speaker.width, y)
        }
        if (mic != null) {
            y -= gap + mic.height
            mic.placeRelative(width - mic.width, y)
        }
    } else {
        val closeX = width - close.width
        val closeY = (height - close.height).coerceAtLeast(0)
        field.placeRelative(0, (height - field.height).coerceAtLeast(0))
        close.placeRelative(closeX, closeY)
        val micX = closeX - (mic?.let { gap + it.width } ?: 0)
        mic?.placeRelative(micX, height - mic.height)
        speaker?.let {
            if (oneRow) {
                it.placeRelative(micX - gap - it.width, height - it.height)
            } else {
                it.placeRelative(closeX, closeY - gap - it.height)
            }
        }
    }
}

@Composable
private fun MessageField(
    agent: PanelAgent?,
    input: TextFieldState?,
    canSend: Boolean,
    hasAttachments: Boolean,
    expanded: Boolean,
    onFocusChange: (Boolean) -> Unit,
    onSend: () -> Unit,
    onPick: (PanelPick) -> Unit,
    onSkills: () -> Unit,
    onPlugins: () -> Unit,
    screenCaptureAvailable: Boolean,
    modifier: Modifier = Modifier,
) {
    val placeholder = stringResource(R.string.assistant_panel_message_hint, agent?.name.orEmpty()).trim()
    val hint = if (expanded) placeholder else stringResource(R.string.assistant_panel_message_short)
    val submit = { if (canSend) onSend() }
    val field = input ?: remember { TextFieldState() }
    val showSend = expanded && (field.text.isNotBlank() || (input != null && hasAttachments))
    Surface(
        modifier = modifier.fillMaxWidth().heightIn(min = ControlSize),
        shape = RoundedCornerShape(ControlSize / 2),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PanelAddButton(
                enabled = input != null && canSend,
                onPick = onPick,
                onSkills = onSkills,
                onPlugins = onPlugins,
                screenCapture = screenCaptureAvailable,
            )
            BasicTextField(
                state = field,
                enabled = input != null,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                onKeyboardAction = { submit() },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(start = 4.dp, end = 8.dp, top = 14.dp, bottom = 14.dp)
                        .onFocusChanged { onFocusChange(it.isFocused) }
                        .semantics { contentDescription = placeholder }
                        .testTag("assistant_panel_message"),
                decorator = { innerField ->
                    Box {
                        if (field.text.isEmpty()) {
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerField()
                    }
                },
            )
            if (showSend) {
                HermesIconButton(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    label = stringResource(R.string.assistant_panel_send),
                    onClick = submit,
                    enabled = canSend,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp).testTag("assistant_panel_send"),
                )
            } else {
                Spacer(Modifier.width(12.dp).height(ControlSize))
            }
        }
    }
}

/** A 52dp outlined circle. [highlighted] fills the middle, so "off" stands out without colour alone. */
@Composable
private fun RoundControl(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    highlighted: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val click = rememberSoftClick()
    HermesTooltip(label) {
        Surface(
            modifier = modifier.size(ControlSize),
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            ExpressiveIconButton(
                onClick = {
                    click()
                    onClick()
                },
                enabled = enabled,
                shape = CircleShape,
                modifier = Modifier.fillMaxSize().semantics { contentDescription = label },
            ) {
                Box(
                    modifier =
                        if (highlighted) {
                            Modifier.size(36.dp).background(colors.inverseSurface, CircleShape)
                        } else {
                            Modifier.size(36.dp)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (highlighted) {
                        Icon(icon, contentDescription = null, tint = colors.inverseOnSurface)
                    } else {
                        Icon(icon, contentDescription = null)
                    }
                }
            }
        }
    }
}

/** A soft click and a light tick. Both follow the phone's own sound and haptic settings. */
@Composable
private fun rememberSoftClick(): () -> Unit {
    val view = LocalView.current
    return {
        view.playSoundEffect(SoundEffectConstants.CLICK)
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }
}
