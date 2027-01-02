package com.m57.hermescontrol.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.AddGatewayScreen
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.ClientCertificatesScreen
import com.m57.hermescontrol.DrawerSection
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PetScreen
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ScreenRegistry
import com.m57.hermescontrol.SettingsSidebar
import com.m57.hermescontrol.applock.AppLockSettingsSection
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.notification.KanbanBoardPresenceCache
import com.m57.hermescontrol.notification.push.ConnectorPushManager
import com.m57.hermescontrol.notification.push.ConnectorPushUiStatus
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockCard
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SshTunnelButton
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.settings.components.AboutSection
import com.m57.hermescontrol.ui.settings.components.AppearanceSection
import com.m57.hermescontrol.ui.settings.components.AssistantLaunchSection
import com.m57.hermescontrol.ui.settings.components.BehaviorSection
import com.m57.hermescontrol.ui.settings.components.ChatSection
import com.m57.hermescontrol.ui.settings.components.ChatTopBarSection
import com.m57.hermescontrol.ui.settings.components.ConnectionSection
import com.m57.hermescontrol.ui.settings.components.ConnectorPushSection
import com.m57.hermescontrol.ui.settings.components.LanguageSection
import com.m57.hermescontrol.ui.settings.components.LauncherIconSection
import com.m57.hermescontrol.ui.settings.components.NotificationsSection
import com.m57.hermescontrol.ui.settings.components.ServerTrustSection
import com.m57.hermescontrol.ui.settings.components.SettingsGroupHeader
import com.m57.hermescontrol.ui.settings.components.SettingsSegmentedCard
import com.m57.hermescontrol.ui.settings.components.SettingsSegmentedSwitchItem
import com.m57.hermescontrol.ui.settings.components.StartScreenSection
import com.m57.hermescontrol.ui.settings.components.TestConnectionButton
import com.m57.hermescontrol.ui.settings.components.TestResultCard
import com.m57.hermescontrol.ui.settings.components.VaultEditDialog
import com.m57.hermescontrol.ui.settings.components.VaultItemsSection
import com.m57.hermescontrol.ui.settings.components.VaultSourcesSection
import com.m57.hermescontrol.ui.settings.components.VaultUnlockDialog
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
internal fun SettingsConnectionPage(
    onBack: () -> Unit,
    onLogout: () -> Unit,
    onOpenDrawer: (() -> Unit)? = null,
    showLogout: Boolean = true,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val providerAuthHealth by viewModel.providerAuthHealth.collectAsStateWithLifecycle()
    val profileLocked =
        ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.loadProviderAuthHealth()
    }
    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_connection)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) } ?: NavIcon.Back(onBack),
        // Global Connections enables drawer navigation; settings drill-down disables it (issue #619).
        drawerGesturesEnabled = onOpenDrawer != null,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroupHeader(title = stringResource(R.string.settings_connection_group_profiles))
                ConnectionSection(
                    state = state,
                    viewModel = viewModel,
                    onAddGateway = { NavigationController.navigateTo(AddGatewayScreen) },
                )
                TestResultCard(testResult = state.testResult)
                TestConnectionButton(
                    isTesting = state.isTesting,
                    onTest = viewModel::testConnection,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SettingsGroupHeader(title = stringResource(R.string.settings_connection_group_transport))
                SshTunnelButton(baseUrl = state.baseUrl, onSaved = {})
            }

            if (!profileLocked) {
                CertificatesAndTrustGroup()
            }

            if (providerAuthHealth.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsGroupHeader(title = stringResource(R.string.provider_auth_title))
                    SectionCard {
                        providerAuthHealth.forEach { entry ->
                            androidx.compose.foundation.layout.Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.providerLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    val statusLabel =
                                        when (entry.status) {
                                            "healthy" -> stringResource(R.string.provider_auth_status_healthy)
                                            "stale" -> stringResource(R.string.provider_auth_status_stale)
                                            else -> stringResource(R.string.provider_auth_status_absent)
                                        }
                                    val detailText =
                                        listOfNotNull(statusLabel, entry.reason, entry.detail).joinToString(" · ")
                                    Text(
                                        text = detailText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color =
                                            if (entry.isHealthy) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            },
                                    )
                                }
                                com.m57.hermescontrol.ui.common.ExpressiveTextButton(
                                    onClick = { viewModel.refreshProviderAuth(entry.provider) },
                                    enabled = state.refreshingProvider == null,
                                ) {
                                    Text(stringResource(R.string.provider_auth_refresh))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            if (showLogout) {
                Button(
                    onClick = {
                        viewModel.logout()
                        onLogout()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                        ),
                ) {
                    Text(stringResource(R.string.settings_logout))
                }
            }
        }
    }
}

@Composable
internal fun SettingsSecurityPage(onBack: () -> Unit) {
    val profileLocked =
        ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_security)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroupHeader(title = stringResource(R.string.settings_security_group_access))
                ProfileLockCard()
                AppLockSettingsSection()
            }

            if (!profileLocked) {
                CertificatesAndTrustGroup()
            }
        }
    }
}

@Composable
private fun CertificatesAndTrustGroup() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsGroupHeader(title = stringResource(R.string.settings_security_group_network))
        SettingsCategoryCard(
            items =
                listOf(
                    SettingsRow(
                        icon = Icons.Filled.VerifiedUser,
                        label = stringResource(R.string.tls_mtls_title),
                        summary = stringResource(R.string.settings_security_certs_summary),
                        onClick = { NavigationController.navigateTo(ClientCertificatesScreen) },
                    ),
                ),
        )
        ServerTrustSection()
    }
}

@Composable
internal fun SettingsAppearancePage(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val customTheme by AuthManager.customThemeFlow.collectAsStateWithLifecycle()

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_appearance)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AppearanceSection(
                themePreference = state.themePreference,
                onThemeChange = viewModel::onThemeChange,
                useDynamicColors = state.useDynamicColors,
                onUseDynamicColorsChange = viewModel::onUseDynamicColorsChange,
                themePreset = state.themePreset,
                onThemePresetChange = viewModel::onThemePresetChange,
                customTheme = customTheme,
                onCustomThemeChange = AuthManager::setCustomTheme,
                onOpenPet = { NavigationController.navigateTo(PetScreen) },
            )
            LauncherIconSection()
        }
    }
}

@Composable
internal fun SettingsLanguagePage(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_language)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LanguageSection(
                appLanguage = state.appLanguage,
                onAppLanguageChange = viewModel::onAppLanguageChange,
            )
        }
    }
}

@Composable
internal fun SettingsChatPage(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // The pinch gesture writes through AuthManager, not this ViewModel. Read the
    // live value so the slider always shows the size actually in effect, even
    // when this page's ViewModel was created before the pinch.
    val chatFontScale by AuthManager.chatFontScaleFlow.collectAsStateWithLifecycle()

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_chat)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ChatSection(
                busySendMode = state.busySendMode,
                onBusySendModeChange = viewModel::onBusySendModeChange,
                voiceInputMode = state.voiceInputMode,
                onVoiceInputModeChange = viewModel::onVoiceInputModeChange,
                voiceNoteMaxDuration = state.voiceNoteMaxDuration,
                onVoiceNoteMaxDurationChange = viewModel::onVoiceNoteMaxDurationChange,
                ttsMode = state.ttsMode,
                onTtsModeChange = viewModel::onTtsModeChange,
                autoSpeakReplies = state.autoSpeakReplies,
                onAutoSpeakRepliesChange = viewModel::onAutoSpeakRepliesChange,
                liveCallNewChatEnabled = state.liveCallNewChatEnabled,
                spokenCallControlsEnabled = state.spokenCallControlsEnabled,
                onSpokenCallControlsEnabledChange = viewModel::onSpokenCallControlsEnabledChange,
                onLiveCallNewChatEnabledChange = viewModel::onLiveCallNewChatEnabledChange,
                assistantPanelEnabled = state.assistantPanelEnabled,
                onAssistantPanelEnabledChange = viewModel::onAssistantPanelEnabledChange,
                typingEffectEnabled = state.typingEffectEnabled,
                onTypingEffectEnabledChange = viewModel::onTypingEffectEnabledChange,
                autoScrollEnabled = state.autoScrollEnabled,
                onAutoScrollEnabledChange = viewModel::onAutoScrollEnabledChange,
                promptSuggestionsEnabled = state.promptSuggestionsEnabled,
                onPromptSuggestionsEnabledChange = viewModel::onPromptSuggestionsEnabledChange,
                promptHistorySuggestionsEnabled = state.promptHistorySuggestionsEnabled,
                onPromptHistorySuggestionsEnabledChange = viewModel::onPromptHistorySuggestionsEnabledChange,
                typingEffectDelayMs = state.typingEffectDelayMs,
                onTypingEffectDelayMsChange = viewModel::onTypingEffectDelayMsChange,
                chatFontScale = chatFontScale,
                onChatFontScaleChange = viewModel::onChatFontScaleChange,
                chatPinchZoomEnabled = state.chatPinchZoomEnabled,
                onChatPinchZoomEnabledChange = viewModel::onChatPinchZoomEnabledChange,
                messageStatsEnabled = state.messageStatsEnabled,
                onMessageStatsEnabledChange = viewModel::onMessageStatsEnabledChange,
                showUserMessageTokens = state.showUserMessageTokens,
                onUserMessageTokensChange = viewModel::onUserMessageTokensChange,
                showAssistantMessageTokens = state.showAssistantMessageTokens,
                onAssistantMessageTokensChange = viewModel::onAssistantMessageTokensChange,
                showTokensPerSecond = state.showTokensPerSecond,
                onTokensPerSecondChange = viewModel::onTokensPerSecondChange,
                showModelProvider = state.showModelProvider,
                onShowModelProviderChange = viewModel::onShowModelProviderChange,
                groupConsecutiveTools = state.groupConsecutiveTools,
                welcomeOrbEnabled = state.welcomeOrbEnabled,
                activityOrb = state.activityOrb,
                onGroupConsecutiveToolsChange = viewModel::onGroupConsecutiveToolsChange,
                onWelcomeOrbEnabledChange = viewModel::onWelcomeOrbEnabledChange,
                onActivityOrbChange = viewModel::onActivityOrbChange,
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_top_bar))
                ChatTopBarSection(
                    showArtifactsButton = state.showChatArtifactsButton,
                    onShowArtifactsButtonChange = viewModel::onShowChatArtifactsButtonChange,
                    showActivityBell = state.showChatActivityBellButton,
                    onShowActivityBellChange = viewModel::onShowChatActivityBellChange,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsNotificationsPage(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val statusTick by ConnectorPushManager.statusChanges.collectAsStateWithLifecycle()
    val registeredEndpoints by ConnectorPushManager.registeredEndpoints.collectAsStateWithLifecycle()
    val dataScope = AuthManager.currentDataScope()
    val pushEndpointRegistered =
        remember(dataScope, registeredEndpoints) {
            dataScope != null && ConnectorPushManager.hasRegisteredEndpoint(dataScope)
        }
    val profileName = dataScope?.activeProfileId ?: AuthManager.DEFAULT_PROFILE_ID
    var connectorStatus by remember { mutableStateOf(ConnectorPushUiStatus()) }
    var relayUrlInput by remember { mutableStateOf("") }
    val testAlertSentMsg = stringResource(R.string.settings_notifications_test_alert_sent)
    val testAlertBlockedMsg = stringResource(R.string.settings_notifications_test_alert_blocked)

    fun refreshConnector(retryUnifiedPush: Boolean = false) {
        val currentOwner = AuthManager.currentDataScope() ?: return
        scope.launch {
            connectorStatus = connectorStatus.copy(isBusy = true, errorMessage = null)
            val inspected =
                ConnectorPushManager.inspectStatus(
                    context = context,
                    owner = currentOwner,
                    retryUnifiedPush = retryUnifiedPush,
                    forceRetryUnifiedPush = retryUnifiedPush,
                )
            connectorStatus = inspected
            if (relayUrlInput.isBlank() && !inspected.relayUrl.isNullOrBlank()) {
                relayUrlInput = inspected.relayUrl
            }
        }
    }

    androidx.lifecycle.compose.LifecycleResumeEffect(dataScope) {
        val currentOwner = dataScope
        if (currentOwner != null) {
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                ConnectorPushManager.ensureUnifiedPushRegistered(context, currentOwner)
            }
        }
        onPauseOrDispose { }
    }

    LaunchedEffect(dataScope, statusTick) {
        val currentOwner = dataScope ?: return@LaunchedEffect
        val inspected = ConnectorPushManager.inspectStatus(context, currentOwner)
        connectorStatus = inspected
        if (relayUrlInput.isBlank() && !inspected.relayUrl.isNullOrBlank()) {
            relayUrlInput = inspected.relayUrl
        }
    }

    val kanbanHasActiveBoards = KanbanBoardPresenceCache.hasActiveBoards(dataScope)
    val liveSocketReasons =
        activeLiveSocketReasons(
            keepConnectedInBackground = state.keepConnectedInBackground,
            notifySessionCompletions = state.notifySessionCompletions,
            notifySessionPushOnly = state.notifySessionPushOnly,
            pushEndpointRegistered = pushEndpointRegistered,
            notifyCronCompletions = state.notifyCronCompletions,
            notifyKanbanAlerts = state.notifyKanbanAlerts,
            kanbanHasActiveBoards = kanbanHasActiveBoards,
        )

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_notifications)) },
        navigationIcon = NavIcon.Back(onBack),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
        ) {
            SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_delivery))
            NotificationDeliverySummaryCard(
                pushEndpointRegistered = pushEndpointRegistered,
                distributorName = connectorStatus.distributorName,
                liveSocketReasons = liveSocketReasons,
                onTestAlert = {
                    val posted = ConnectorPushManager.sendLocalTestAlert(context)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (posted) testAlertSentMsg else testAlertBlockedMsg,
                        )
                    }
                },
                onOpenChannels = {
                    val intent =
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    context.startActivity(intent)
                },
            )

            Spacer(modifier = Modifier.height(16.dp))
            SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_alerts))
            NotificationsSection(
                notifySessionCompletions = state.notifySessionCompletions,
                onNotifySessionCompletionsChange = viewModel::onNotifySessionCompletionsChange,
                notifyCronCompletions = state.notifyCronCompletions,
                onNotifyCronCompletionsChange = viewModel::onNotifyCronCompletionsChange,
                notifyCronAcrossConnections = state.notifyCronAcrossConnections,
                onNotifyCronAcrossConnectionsChange = viewModel::onNotifyCronAcrossConnectionsChange,
                notifyKanbanAlerts = state.notifyKanbanAlerts,
                onNotifyKanbanAlertsChange = viewModel::onNotifyKanbanAlertsChange,
                kanbanHasActiveBoards = kanbanHasActiveBoards,
                keepConnectedInBackground = state.keepConnectedInBackground,
                notifySubagentCompletions = state.notifySubagentCompletions,
                onNotifySubagentCompletionsChange = viewModel::onNotifySubagentCompletionsChange,
                notifySessionPushOnly = state.notifySessionPushOnly,
                onNotifySessionPushOnlyChange = viewModel::onNotifySessionPushOnlyChange,
                pushEndpointRegistered = pushEndpointRegistered,
            )

            Spacer(modifier = Modifier.height(16.dp))
            SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_push_connector))
            ConnectorPushSection(
                profileName = profileName,
                status = connectorStatus,
                relayUrlInput = relayUrlInput,
                onRelayUrlInputChange = { relayUrlInput = it },
                onPair = {
                    val currentOwner = AuthManager.currentDataScope() ?: return@ConnectorPushSection
                    scope.launch {
                        connectorStatus = connectorStatus.copy(isBusy = true, errorMessage = null)
                        val result = ConnectorPushManager.pair(context, currentOwner, relayUrlInput)
                        val refreshed = ConnectorPushManager.inspectStatus(context, currentOwner)
                        connectorStatus =
                            result.fold(
                                onSuccess = { refreshed },
                                onFailure = { err ->
                                    refreshed.copy(errorMessage = err.message ?: err.javaClass.simpleName)
                                },
                            )
                    }
                },
                onUnpair = {
                    val currentOwner = AuthManager.currentDataScope() ?: return@ConnectorPushSection
                    scope.launch {
                        connectorStatus = connectorStatus.copy(isBusy = true, errorMessage = null)
                        val result = ConnectorPushManager.unpair(context, currentOwner)
                        val refreshed = ConnectorPushManager.inspectStatus(context, currentOwner)
                        connectorStatus =
                            result.fold(
                                onSuccess = { refreshed },
                                onFailure = { err ->
                                    refreshed.copy(errorMessage = err.message ?: err.javaClass.simpleName)
                                },
                            )
                    }
                },
                onRefresh = { refreshConnector(retryUnifiedPush = true) },
                onSelectDistributor = { pkg ->
                    ConnectorPushManager.selectDistributor(context, AuthManager.currentDataScope(), pkg)
                    refreshConnector(retryUnifiedPush = false)
                },
            )
        }
    }
}

@Composable
internal fun SettingsBehaviorPage(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val liveHiddenSidebarEntries by AuthManager.hiddenSidebarEntriesFlow.collectAsStateWithLifecycle()
    val profileLocked =
        ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked
    androidx.lifecycle.compose.LifecycleResumeEffect(viewModel) {
        viewModel.refreshKeepScreenAwake()
        onPauseOrDispose { }
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_general)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_language))
                LanguageSection(
                    appLanguage = state.appLanguage,
                    onAppLanguageChange = viewModel::onAppLanguageChange,
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_session))
                BehaviorSection(
                    keepScreenAwake = state.keepScreenAwake,
                    onKeepScreenAwakeChange = viewModel::onKeepScreenAwakeChange,
                    autoReconnect = state.autoReconnect,
                    onAutoReconnectChange = viewModel::onAutoReconnectChange,
                    keepConnectedInBackground = state.keepConnectedInBackground,
                    onKeepConnectedInBackgroundChange = viewModel::onKeepConnectedInBackgroundChange,
                    restoreLastSession = state.restoreLastSession,
                    onRestoreLastSessionChange = viewModel::onRestoreLastSessionChange,
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_start_screen))
                StartScreenSection(
                    defaultStartScreen = state.defaultStartScreen,
                    onDefaultStartScreenChange = viewModel::onDefaultStartScreenChange,
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = stringResource(R.string.settings_sidebar_title))
                SettingsSidebarRow(
                    hiddenSidebarEntries = liveHiddenSidebarEntries,
                    profileLocked = profileLocked,
                    onClick = { NavigationController.navigateTo(SettingsSidebar) },
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_assistant))
                AssistantLaunchSection(
                    assistantLaunchMode = state.assistantLaunchMode,
                    onAssistantLaunchModeChange = viewModel::onAssistantLaunchModeChange,
                )
            }
        }
    }
}

@Composable
internal fun SettingsAboutPage(onBack: () -> Unit) {
    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_about)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (BuildConfig.PLAY_DISTRIBUTION) {
                AboutSection()
            } else {
                UpdatableAboutSection()
            }
        }
    }
}

@Composable
private fun UpdatableAboutSection(
    viewModel: AppUpdateViewModel =
        viewModel {
            val app =
                this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    ?: error("Application not available")
            // Explicit factory lambda: the default AndroidViewModelFactory
            // resolves ctors via reflection, which cannot see Kotlin
            // default-arg synthetic constructors — opening About crashed with
            // NoSuchMethodException AppUpdateViewModel.<init>(Application).
            AppUpdateViewModel(app)
        },
) {
    val updateState by viewModel.state.collectAsStateWithLifecycle()
    val currentUpdateState by androidx.compose.runtime.rememberUpdatedState(updateState)
    val checkReleaseCandidateUpdates by viewModel.checkReleaseCandidateUpdates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer =
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    if (currentUpdateState is
                            com.m57.hermescontrol.data.update.AppUpdateState.NeedsUnknownSourcesPermission
                    ) {
                        viewModel.resumeInstallAfterPermission()
                    } else {
                        viewModel.reconcileInstallerReturn()
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    AboutSection(
        updateState = updateState,
        checkReleaseCandidateUpdates = checkReleaseCandidateUpdates,
        onCheckUpdate = viewModel::checkForUpdate,
        onStartUpdate = viewModel::startUpdate,
        onCheckReleaseCandidateUpdatesChange = viewModel::setCheckReleaseCandidateUpdates,
        onOpenInstallSettings = {
            val intent =
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        },
    )
}

@Composable
internal fun SettingsVaultPage(
    onBack: () -> Unit,
    viewModel: SettingsVaultViewModel = viewModel { SettingsVaultViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val savedMessage = stringResource(R.string.vault_edit_saved)
    val readOnlyMessage = stringResource(R.string.vault_edit_readonly)

    val resolvedToast = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage)
    LaunchedEffect(resolvedToast) {
        resolvedToast?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearToast()
        }
    }
    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        val message =
            when (notice) {
                VaultNotice.Saved -> savedMessage
                VaultNotice.ReadOnly -> readOnlyMessage
            }
        snackbarHostState.showSnackbar(message)
        viewModel.clearNotice()
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sec_vault)) },
        navigationIcon = NavIcon.Back(onBack),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        drawerGesturesEnabled = false,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            VaultSourcesSection(
                sources = state.sources,
                isActionInProgress = state.isActionInProgress,
                onToggleSource = viewModel::toggleSource,
                onUnlockClick = viewModel::showUnlockDialog,
                onLockClick = { source -> viewModel.lockSource(source.name) },
                onLockAllClick = { viewModel.lockSource(null) },
            )

            VaultItemsSection(
                items = state.items,
                updateSupported = state.updateSupported,
                onEdit = viewModel::beginEdit,
            )
        }

        state.editDraft?.let { draft ->
            VaultEditDialog(
                draft = draft,
                saving = state.isActionInProgress,
                onDraftChange = viewModel::updateEditDraft,
                onSave = viewModel::saveEdit,
                onDismiss = viewModel::dismissEdit,
            )
        }

        state.unlockDialogSource?.let { source ->
            VaultUnlockDialog(
                source = source,
                onConfirm = { password -> viewModel.unlockSource(source.name, password) },
                onDismiss = viewModel::dismissUnlockDialog,
            )
        }
    }
}

internal enum class LiveSocketReason {
    KEEP_CONNECTED,
    SESSION_COMPLETIONS,
    CRON_COMPLETIONS,
    KANBAN_ALERTS,
}

internal fun activeLiveSocketReasons(
    keepConnectedInBackground: Boolean,
    notifySessionCompletions: Boolean,
    notifySessionPushOnly: Boolean,
    pushEndpointRegistered: Boolean,
    notifyCronCompletions: Boolean,
    notifyKanbanAlerts: Boolean,
    kanbanHasActiveBoards: Boolean,
): List<LiveSocketReason> =
    buildList {
        if (keepConnectedInBackground) add(LiveSocketReason.KEEP_CONNECTED)
        if (notifySessionCompletions && !(notifySessionPushOnly && pushEndpointRegistered)) {
            add(LiveSocketReason.SESSION_COMPLETIONS)
        }
        if (notifyCronCompletions) add(LiveSocketReason.CRON_COMPLETIONS)
        if (notifyKanbanAlerts && kanbanHasActiveBoards) add(LiveSocketReason.KANBAN_ALERTS)
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NotificationDeliverySummaryCard(
    pushEndpointRegistered: Boolean,
    distributorName: String?,
    liveSocketReasons: List<LiveSocketReason>,
    onTestAlert: () -> Unit,
    onOpenChannels: () -> Unit,
) {
    val usesLiveSocket = liveSocketReasons.isNotEmpty()
    val reasonLabels =
        liveSocketReasons.map { reason ->
            when (reason) {
                LiveSocketReason.KEEP_CONNECTED -> {
                    stringResource(R.string.settings_keep_connected_in_background_title)
                }

                LiveSocketReason.SESSION_COMPLETIONS -> {
                    stringResource(
                        R.string.settings_notify_session_completions_title,
                    )
                }

                LiveSocketReason.CRON_COMPLETIONS -> {
                    stringResource(R.string.settings_notify_cron_completions_title)
                }

                LiveSocketReason.KANBAN_ALERTS -> {
                    stringResource(R.string.settings_notify_kanban_alerts_title)
                }
            }
        }
    val reasonsJoined = reasonLabels.joinToString(", ")

    val deliveryTitle =
        when {
            pushEndpointRegistered && usesLiveSocket && !distributorName.isNullOrBlank() -> {
                stringResource(R.string.settings_notifications_delivery_push_and_socket, distributorName)
            }

            pushEndpointRegistered && usesLiveSocket -> {
                stringResource(R.string.settings_notifications_delivery_push_and_socket_generic)
            }

            pushEndpointRegistered && !distributorName.isNullOrBlank() -> {
                stringResource(R.string.settings_notifications_delivery_push, distributorName)
            }

            pushEndpointRegistered -> {
                stringResource(R.string.settings_notifications_delivery_push_generic)
            }

            usesLiveSocket -> {
                stringResource(R.string.settings_notifications_delivery_socket)
            }

            else -> {
                stringResource(R.string.settings_notifications_delivery_replies_only)
            }
        }
    val deliveryDesc =
        when {
            pushEndpointRegistered && usesLiveSocket -> {
                stringResource(R.string.settings_notifications_delivery_push_and_socket_desc, reasonsJoined)
            }

            pushEndpointRegistered -> {
                stringResource(R.string.settings_notifications_delivery_push_desc)
            }

            usesLiveSocket -> {
                stringResource(R.string.settings_notifications_delivery_socket_reasons_desc, reasonsJoined)
            }

            else -> {
                stringResource(R.string.settings_notifications_delivery_replies_only_desc)
            }
        }

    SettingsSegmentedCard(index = 0, count = 1) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = deliveryTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = deliveryDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onTestAlert) {
                    Text(stringResource(R.string.settings_notifications_test_alert))
                }
                OutlinedButton(onClick = onOpenChannels) {
                    Text(stringResource(R.string.settings_notifications_channels))
                }
            }
        }
    }
}

@Composable
internal fun sidebarSummary(
    hiddenSidebarEntries: List<String>,
    profileLocked: Boolean = false,
): String {
    val hideable = ScreenRegistry.hideableSidebarIds(locked = profileLocked).toSet()
    val hiddenCount = hiddenSidebarEntries.count { it in hideable }
    return if (hiddenCount == 0) {
        stringResource(R.string.settings_summary_sidebar_all_shown)
    } else {
        stringResource(R.string.settings_summary_sidebar_hidden_count, hiddenCount)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsSidebarRow(
    hiddenSidebarEntries: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    profileLocked: Boolean = false,
) {
    ListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = ListItemDefaults.segmentedColors(),
        leadingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ViewSidebar,
                contentDescription = null,
            )
        },
        content = {
            Text(
                text = stringResource(R.string.settings_sidebar_title),
                style = MaterialTheme.typography.bodyLarge,
            )
        },
        supportingContent = {
            Text(
                text = sidebarSummary(hiddenSidebarEntries, profileLocked),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
            )
        },
        modifier = modifier.testTag("settings_general_sidebar_row"),
    )
}

@Composable
internal fun SettingsSidebarPage(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = viewModel { SettingsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val profileLocked =
        ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked

    HermesScaffold(
        title = { Text(stringResource(R.string.settings_sidebar_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        SettingsSidebarContent(
            hidden = state.hiddenSidebarEntries.toSet(),
            onHiddenChange = { id, hidden -> viewModel.onSidebarEntryHiddenChange(id, hidden) },
            profileLocked = profileLocked,
        )
    }
}

/** Stateless sidebar-entry list; [SettingsSidebarPage] owns the preference writes. */
@Composable
internal fun SettingsSidebarContent(
    hidden: Set<String>,
    onHiddenChange: (id: String, hidden: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    profileLocked: Boolean = false,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
    ) {
        Text(
            text = stringResource(R.string.settings_sidebar_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        for (section in DrawerSection.entries) {
            // Chat stays pinned and locked-out screens stay hidden while ProfileLock is active.
            val entries = ScreenRegistry.hideableSidebarScreens(section, locked = profileLocked)
            if (entries.isEmpty()) continue
            SettingsGroupHeader(title = stringResource(section.titleRes))
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                entries.forEachIndexed { index, entry ->
                    val label = stringResource(entry.labelRes)
                    SettingsSegmentedSwitchItem(
                        title = label,
                        subtitle = null,
                        checked = entry.id !in hidden,
                        onCheckedChange = { visible -> onHiddenChange(entry.id, !visible) },
                        index = index,
                        count = entries.size,
                        modifier = Modifier.testTag("settings_sidebar_entry_${entry.id}"),
                        switchContentDescription = label,
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
        if (!profileLocked) {
            val pluginsLabel = stringResource(R.string.settings_sidebar_plugins_title)
            SettingsGroupHeader(title = stringResource(R.string.screen_plugins))
            SettingsSegmentedSwitchItem(
                title = pluginsLabel,
                subtitle = null,
                checked = ScreenRegistry.PLUGINS_SECTION_ID !in hidden,
                onCheckedChange = { visible ->
                    onHiddenChange(ScreenRegistry.PLUGINS_SECTION_ID, !visible)
                },
                index = 0,
                count = 1,
                modifier = Modifier.testTag("settings_sidebar_entry_${ScreenRegistry.PLUGINS_SECTION_ID}"),
                switchContentDescription = pluginsLabel,
            )
        }
    }
}
