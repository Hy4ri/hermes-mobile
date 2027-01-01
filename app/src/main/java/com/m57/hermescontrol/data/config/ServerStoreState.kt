package com.m57.hermescontrol.data.config

import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.assistant.panel.PanelAgentRef
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.PinnedModel
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.theme.ChatBubbleStyle
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import kotlinx.serialization.Serializable

/** Screen the app opens on after sign-in (Settings → General → Start screen). */
@Serializable
enum class DefaultStartScreen {
    /** Chat is the start screen (default, upstream behavior). */
    CHAT,

    /** The History tab — the session list (`SessionsScreen`). */
    HISTORY,
}

/** Limit on a single voice-note recording (Settings → Chat → Voice note limit). */
@Serializable
enum class VoiceNoteMaxDuration(
    val seconds: Int,
) {
    TWO_MINUTES(120),
    FIVE_MINUTES(300),
    TEN_MINUTES(600),
    ;

    /** Same limit in milliseconds, the unit the recorder timer takes. */
    val durationMs: Long
        get() = seconds * 1_000L
}

@Serializable
data class ServerStoreState(
    /** Legacy host and port retained for one-time migration. */
    val host: String = "127.0.0.1",
    val port: Int = 9119,
    val baseUrl: String? = null,
    val autoReconnect: Boolean = true,
    val restoreLastSession: Boolean = false,
    val lastOpenedSessionIds: Map<String, String> = emptyMap(),
    // Which screen the app opens on once signed in. The History tab (the session
    // list, SessionsScreen) when HISTORY; Chat otherwise.
    val defaultStartScreen: DefaultStartScreen = DefaultStartScreen.CHAT,
    // Chat top bar: show the per-chat Artifacts button (the overflow menu still
    // carries its own Artifacts entry when this is off).
    val showChatArtifactsButton: Boolean = true,
    // Chat top bar: show the session-activity bell. It has no menu fallback, so
    // turning this off removes that entry point entirely.
    val showChatActivityBellButton: Boolean = true,
    // Sidebar entries hidden from the navigation drawer and the wide-window
    // rail. Values are ScreenDefinition.id (e.g. "kanban").
    val hiddenSidebarEntries: List<String> = emptyList(),
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val useDynamicColors: Boolean = false,
    val themePreset: ThemePreset = ThemePreset.DEFAULT,
    val connectionProfiles: List<ConnectionProfile> = emptyList(),
    val selectedProfileId: String? = null,
    val pinnedModels: List<PinnedModel> = emptyList(),
    // Show providers without configured credentials in the model catalog (model.options).
    val showUnconfiguredProviders: Boolean = false,
    val wsAuthParam: String = "token",
    val typingEffectEnabled: Boolean = true,
    val autoScrollEnabled: Boolean = false,
    val promptSuggestionsEnabled: Boolean = true,
    val promptHistorySuggestionsEnabled: Boolean = true,
    val busySendMode: BusySendMode = BusySendMode.CORRECT,
    val voiceInputMode: VoiceInputMode = VoiceInputMode.GATEWAY,
    // Longest a single voice-note recording may run before it auto-sends.
    val voiceNoteMaxDuration: VoiceNoteMaxDuration = VoiceNoteMaxDuration.TWO_MINUTES,
    // What the Android digital-assistant gesture opens: Live Voice (listening),
    // a mic-armed new chat, or opening the app without recording.
    val assistantLaunchMode: AssistantLaunchMode = AssistantLaunchMode.LIVE_VOICE,
    // Only Live voice uses the panel. The other assistant modes always open the full app.
    val assistantPanelEnabled: Boolean = true,
    val assistantPanelAgent: PanelAgentRef? = null,
    val ttsMode: TtsMode = TtsMode.GATEWAY,
    val autoSpeakReplies: Boolean = false,
    // Only calls started in the full app can opt into a new session. Panel calls stay in Bot Chat.
    val liveCallNewChatEnabled: Boolean = false,
    val spokenCallControlsEnabled: Boolean = false,
    val typingEffectDelayMs: Int = 30,
    val chatFontScale: Float = 1.0f,
    // Two-finger pinch on the transcript steps through the same text-size
    // presets as Settings → Chat. Opt-in: off by default.
    val chatPinchZoomEnabled: Boolean = false,
    val messageStatsEnabled: Boolean = false,
    val showUserMessageTokens: Boolean = true,
    val showAssistantMessageTokens: Boolean = true,
    val showTokensPerSecond: Boolean = true,
    val showModelProvider: Boolean = false,
    val groupConsecutiveTools: Boolean = false,
    val welcomeOrbEnabled: Boolean = false,
    val activityOrb: Boolean = false,
    val keepScreenAwake: Boolean = false,
    val keepConnectedInBackground: Boolean = false,
    // Notify when a non-cron session finishes while the app is backgrounded.
    // Needs a live background connection unless UnifiedPush-only mode is active
    // on a profile with a registered push endpoint.
    val notifySessionCompletions: Boolean = false,
    // Notify when a delegated subagent session completes while session completion
    // alerts are enabled. Default on to preserve existing behavior; turning it off
    // mutes subagent replies while keeping parent replies, questions, and approvals.
    val notifySubagentCompletions: Boolean = true,
    // When enabled alongside notifySessionCompletions, suppress the background
    // WebSocket lease whenever the active scope has a registered UnifiedPush
    // endpoint so replies arrive via push without holding an idle socket open.
    val notifySessionPushOnly: Boolean = false,
    // Notify when a scheduled cron job finishes while the app is backgrounded.
    // Independent opt-in (default off) so frequent sentinel jobs do not spam
    // session-completion alerts. Also implies the keep-connected lease.
    val notifyCronCompletions: Boolean = false,
    val cronNotificationRevision: String = "initial",
    val notifyCronAcrossConnections: Boolean = false,
    // Notify when Kanban tasks finish or need attention while the app is
    // backgrounded. Opt-in (default off) so fresh setups do not hold a live
    // background WebSocket open unexpectedly.
    val notifyKanbanAlerts: Boolean = false,
    // Opt-in update channel: when true the in-app update check also considers
    // pre-release release-candidate GitHub releases, not just stable ones.
    val checkReleaseCandidateUpdates: Boolean = false,
    // App display language. "system" = follow device locale; otherwise a BCP-47
    // language code such as "en" or "ko". Applied via ContextWrapper in MainActivity.
    val appLanguage: String = "system",
    // Local on-device hidden profile names (filtered out from list views unless revealed).
    val hiddenProfiles: List<String> = emptyList(),
    // App version the silent update check (issue #867) last completed for.
    // Null / mismatched with BuildConfig.VERSION_NAME → the About tab runs
    // its one-time check again (re-check on app version bump).
    val updateCheckDoneForVersion: String? = null,
    // Latest release tag the silent check (issue #890) last saw. Persisted so
    // a dismissed chat banner can return on a later launch without re-pinging
    // GitHub (the once-per-version guard skips the check by then).
    val lastKnownLatestTag: String? = null,
    // Timestamp (epoch millis) of the last successful background release check.
    val lastUpdateCheckTimestamp: Long = 0L,
    // Tag the user explicitly dismissed from the update banner / dialog (e.g. "v1.24.2").
    val dismissedUpdateTag: String? = null,
    // App version whose post-update "What's new" dialog was already handled.
    val lastSeenVersion: String? = null,
    // Whether the user dismissed or acted on the 2026 Wrapped year-end recap sheet.
    val yearEnd2026Seen: Boolean = false,
    // Whether the user dismissed the seasonal 2026 Wrapped banner in Chat.
    val yearEnd2026BannerDismissed: Boolean = false,
    // Whether the one-time post-login settings onboarding flow has been completed or skipped.
    // Defaults to false so both fresh installs and existing users updating to this build see it once.
    val settingsOnboardingCompleted: Boolean = false,
    val customAccentRgb: Int? = null,
    val chatBubbleStyle: ChatBubbleStyle = ChatBubbleStyle.SOLID,
    val customBackgroundRgb: Int? = null,
) {
    val customTheme: CustomThemeOptions get() =
        CustomThemeOptions(
            customAccentRgb,
            chatBubbleStyle,
            customBackgroundRgb,
        )
}
