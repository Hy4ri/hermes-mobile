package com.m57.hermescontrol.assistant.panel

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.MessageRole
import kotlinx.serialization.Serializable

/**
 * One agent to pick: a server-side Hermes profile on one saved gateway. It is stored as the last pick, so it names
 * the agent only. What the panel opened is bound to the full [DataScope], with its endpoint and login.
 */
@Serializable
data class PanelAgentRef(
    val connectionProfileId: String,
    val profileName: String,
)

internal fun DataScope.agentRef() = PanelAgentRef(connectionProfileId, activeProfileId)

internal data class PanelAgent(
    val ref: PanelAgentRef,
    val name: String,
    /** Set when more than one gateway is saved, because agents on different gateways can share a name. */
    val gatewayName: String? = null,
    val avatar: BotAvatarMeta? = null,
    val signedIn: Boolean = true,
)

/** Why an agent cannot be opened, or why a pick was refused. */
internal enum class PanelProblem {
    SIGNED_OUT,
    PROFILE_LOCKED,
    AGENT_MISSING,
    LAN_PERMISSION,
    STORAGE,
    OFFLINE,
    SWITCH_FAILED,
    BOT_CHAT_FAILED,
}

/** Why no call is running although the chat is open. Engine errors come from the call itself. */
internal enum class PanelCallProblem {
    NO_ENGINE,
    LIMIT,
    MIC_DENIED,
}

internal enum class PanelStage {
    /** Nothing opened yet: loading settings, or locked. */
    WAITING,
    OPENING,

    /** The agent's Bot Chat is bound, so typing and calling work. */
    READY,
    BLOCKED,
}

internal data class AssistantPanelState(
    val stage: PanelStage = PanelStage.WAITING,
    val agent: PanelAgent? = null,
    val agents: List<PanelAgent> = emptyList(),
    val agentsLoading: Boolean = false,
    val canSwitchAgent: Boolean = true,
    val problem: PanelProblem? = null,
    val callProblem: PanelCallProblem? = null,
    /** A pick that was refused. The agent above is still open and its call still runs. */
    val refused: Pair<PanelAgent, PanelProblem>? = null,
    val commandRefused: Boolean = false,
    /** The agent has no Bot Chat yet, so this opened a new chat. */
    val isNewChat: Boolean = false,
    val requestMic: Boolean = false,
    /** Transcript revision when the user last typed; null until they type. Newer captions take over. */
    val captionsWhenTyped: Int? = null,
    val pickProblem: PanelPickProblem? = null,
    val skills: PanelSkills = PanelSkills(),
    val plugins: PanelPlugins = PanelPlugins(),
)

/** What the roster says about one agent's Bot Chat. */
internal sealed interface PanelBotChat {
    data class Found(
        val sessionId: String,
    ) : PanelBotChat

    data object None : PanelBotChat

    data object AgentMissing : PanelBotChat
}

/** The same session the Bots screen opens: the registry row's live tip, else the row itself. */
internal fun List<ProfileInfo>.botChatOf(profileName: String): PanelBotChat {
    val profile = firstOrNull { it.name == profileName } ?: return PanelBotChat.AgentMissing
    val sessionId = profile.canonical_session?.run { resolved_id?.takeIf { it.isNotBlank() } ?: id }
    return if (sessionId.isNullOrBlank()) PanelBotChat.None else PanelBotChat.Found(sessionId)
}

/** True once the chat was opened under [scope], login and endpoint included, and the gateway is connected. */
internal fun ChatUiState.isSettledOn(scope: DataScope): Boolean =
    isConnected && composerScope == scope && conversationScope == scope && (isDraftSession || currentSessionId != null)

/** The reply to the last message, as it streams. Null until the agent answers. */
internal fun latestReply(
    messages: List<ChatMessage>,
    streaming: ChatMessage?,
): String? {
    streaming?.content?.takeIf { it.isNotBlank() }?.let { return it }
    return messages
        .takeLastWhile { it.role != MessageRole.USER }
        .lastOrNull { it.role == MessageRole.ASSISTANT && it.content.isNotBlank() }
        ?.content
}

/** True when the agent waits for an answer that only the full app can take. */
internal fun ChatUiState.needsAnswerInApp(): Boolean =
    clarifyRequest != null || sudoPrompt != null || secretPrompt != null || vaultUnlockPrompt != null ||
        vaultSaveLoginPrompt != null || vaultCodePrompt != null ||
        messages.any { it.approvalInfo?.expired == false }

internal enum class PanelStopAction {
    /** The panel and its call stay for when the user is back, within the limits of [PanelAway]. */
    KEEP,
    CLOSE,
    HAND_OVER,
}

/** Why a panel that stays open is not on screen, and how long it may be away while the phone is unlocked. */
internal enum class PanelAway(
    val limitMs: Long,
) {
    /** The lock screen shows the call's notification. Counted from the unlock, which should bring the panel back. */
    LOCKED(10_000L),

    /** Our own unlock screen or a system question covers the panel. */
    AUTHENTICATING(30_000L),

    /** The camera or a picker that the panel opened. */
    PICKING(120_000L),

    /** The screen picture has been taken or given up. The panel should already be on its way back. */
    RETURNING(10_000L),
}

/**
 * What to do when the panel leaves the screen. It is not in recents, so a call must not go on behind a panel the
 * user cannot return to. The screen turning off, the lock screen and our own unlock screen do bring it back.
 */
internal fun panelStopAction(
    isChangingConfigurations: Boolean,
    isScreenOn: Boolean,
    isDeviceLocked: Boolean,
    isAuthenticating: Boolean,
    isMainResumed: Boolean,
    isPicking: Boolean = false,
    isCapturing: Boolean = false,
    callControlsVisible: Boolean = true,
    hasLiveCall: Boolean = false,
): PanelStopAction =
    when {
        isChangingConfigurations -> PanelStopAction.KEEP

        // Hiding for a screenshot uncovers whatever is behind the panel, including the full app.
        // That is not the user opening it: take the shot and bring this panel back.
        isCapturing -> PanelStopAction.KEEP

        // The user opened the full app, which shows the same chat and call.
        isMainResumed -> PanelStopAction.HAND_OVER

        // Locked or screen off, the only Mute and Hang up are on the call notification.
        // If that cannot be shown, end a live call instead of leaving the microphone on.
        // An idle panel stays, so an unsent picture is not thrown away.
        (!isScreenOn || isDeviceLocked) && !callControlsVisible && hasLiveCall -> PanelStopAction.CLOSE

        !isScreenOn || isDeviceLocked || isAuthenticating || isPicking -> PanelStopAction.KEEP

        else -> PanelStopAction.CLOSE
    }
