package com.m57.hermescontrol.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.assistant.AssistantLaunchMode
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.data.model.BusySendMode
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.model.VaultItem
import com.m57.hermescontrol.data.model.VaultSource
import com.m57.hermescontrol.data.update.AppUpdateState
import com.m57.hermescontrol.theme.CustomThemeOptions
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.theme.ThemePreset
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.settings.components.AboutSection
import com.m57.hermescontrol.ui.settings.components.AppearanceSection
import com.m57.hermescontrol.ui.settings.components.AssistantLaunchSection
import com.m57.hermescontrol.ui.settings.components.BehaviorSection
import com.m57.hermescontrol.ui.settings.components.ChatSection
import com.m57.hermescontrol.ui.settings.components.ChatTopBarSection
import com.m57.hermescontrol.ui.settings.components.LanguageSection
import com.m57.hermescontrol.ui.settings.components.NotificationsSection
import com.m57.hermescontrol.ui.settings.components.SavedProfileRow
import com.m57.hermescontrol.ui.settings.components.ServerTrustContent
import com.m57.hermescontrol.ui.settings.components.SettingsGroupHeader
import com.m57.hermescontrol.ui.settings.components.StartScreenSection
import com.m57.hermescontrol.ui.settings.components.TestConnectionButton
import com.m57.hermescontrol.ui.settings.components.VaultItemsSection
import com.m57.hermescontrol.ui.settings.components.VaultSourcesSection
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch

@Preview(name = "Connection Dark", widthDp = 360, heightDp = 1040, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsConnectionSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_connection)) },
            navigationIcon = NavIcon.Back {},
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
                    SettingsGroupHeader(title = stringResource(R.string.settings_connection_group_profiles))
                    SectionCard {
                        Text(
                            text = stringResource(R.string.settings_saved_profiles, 2),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SavedProfileRow(
                            name = "Home",
                            url = "http://192.168.1.57:9119/",
                            isActive = true,
                            onSelect = {},
                            onEdit = {},
                            onDelete = {},
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SavedProfileRow(
                            name = "Office",
                            url = "https://hermes.office.internal:9119/",
                            isActive = false,
                            onSelect = {},
                            onEdit = {},
                            onDelete = {},
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.add_gateway_title))
                        }
                    }
                    TestConnectionButton(isTesting = false, onTest = {})
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsGroupHeader(title = stringResource(R.string.settings_connection_group_transport))
                    OutlinedButton(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.ssh_tunnel_title))
                    }
                }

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
                                    onClick = {},
                                ),
                            ),
                    )
                    ServerTrustContent(
                        enabled = false,
                        saving = false,
                        restartRequired = false,
                        saveFailed = false,
                        onToggle = {},
                    )
                }

                Button(
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.settings_logout))
                }
            }
        }
    }
}

@Preview(name = "Security Dark", widthDp = 360, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsSecuritySubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_security)) },
            navigationIcon = NavIcon.Back {},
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
                    SectionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.app_lock_title), modifier = Modifier.weight(1f))
                            Switch(checked = true, onCheckedChange = null)
                        }
                        Text(
                            stringResource(R.string.app_lock_description),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(onClick = {}) {
                            Text(
                                stringResource(
                                    R.string.app_lock_timeout,
                                    stringResource(R.string.app_lock_1_minute),
                                ),
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.app_lock_notifications),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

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
                                    onClick = {},
                                ),
                            ),
                    )
                    ServerTrustContent(
                        enabled = false,
                        saving = false,
                        restartRequired = false,
                        saveFailed = false,
                        onToggle = {},
                    )
                }
            }
        }
    }
}

@Preview(name = "Vault Dark", widthDp = 360, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsVaultSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_vault)) },
            navigationIcon = NavIcon.Back {},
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
                    sources =
                        listOf(
                            VaultSource(
                                name = "bitwarden",
                                displayName = "Bitwarden",
                                enabled = true,
                                needsUnlock = true,
                                unlocked = true,
                                installed = true,
                            ),
                            VaultSource(
                                name = "1password",
                                displayName = "1Password",
                                enabled = false,
                                installed = false,
                            ),
                        ),
                    isActionInProgress = false,
                    onToggleSource = { _, _ -> },
                    onUnlockClick = {},
                    onLockClick = {},
                    onLockAllClick = {},
                )
                VaultItemsSection(
                    items =
                        listOf(
                            VaultItem(
                                id = "1",
                                backend = "local",
                                label = "GitHub",
                                origin = "https://github.com",
                                identifier = "m57@example.com",
                                hasOtp = true,
                            ),
                            VaultItem(
                                id = "2",
                                backend = "bitwarden",
                                label = "Work email",
                                origin = "https://mail.example",
                                identifier = "m57@example.com",
                            ),
                        ),
                )
            }
        }
    }
}

@Preview(name = "Appearance Dark", widthDp = 360, heightDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsAppearanceSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_appearance)) },
            navigationIcon = NavIcon.Back {},
            drawerGesturesEnabled = false,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            ) {
                AppearanceSection(
                    themePreference = ThemePreference.DARK,
                    onThemeChange = {},
                    useDynamicColors = false,
                    onUseDynamicColorsChange = {},
                    themePreset = ThemePreset.CATPPUCCIN,
                    onThemePresetChange = {},
                )
            }
        }
    }
}

@Preview(name = "Appearance Custom Dark", widthDp = 360, heightDp = 1280, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsAppearanceCustomSubPagePreview() {
    HermesControlTheme(
        themePreference = ThemePreference.DARK,
        themePreset = ThemePreset.CUSTOM,
        customTheme = CustomThemeOptions(accentRgb = 0x2868BC),
    ) {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_appearance)) },
            navigationIcon = NavIcon.Back {},
            drawerGesturesEnabled = false,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            ) {
                AppearanceSection(
                    themePreference = ThemePreference.DARK,
                    onThemeChange = {},
                    useDynamicColors = false,
                    onUseDynamicColorsChange = {},
                    themePreset = ThemePreset.CUSTOM,
                    onThemePresetChange = {},
                    customTheme = CustomThemeOptions(accentRgb = 0x2868BC),
                )
            }
        }
    }
}

@Preview(name = "Chat Dark", widthDp = 360, heightDp = 1600, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsChatSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_chat)) },
            navigationIcon = NavIcon.Back {},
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
                    busySendMode = BusySendMode.QUEUE,
                    onBusySendModeChange = {},
                    ttsMode = TtsMode.ON_DEVICE,
                    onTtsModeChange = {},
                    autoSpeakReplies = true,
                    onAutoSpeakRepliesChange = {},
                    typingEffectEnabled = true,
                    onTypingEffectEnabledChange = {},
                    promptSuggestionsEnabled = true,
                    onPromptSuggestionsEnabledChange = {},
                    promptHistorySuggestionsEnabled = true,
                    onPromptHistorySuggestionsEnabledChange = {},
                    typingEffectDelayMs = 30,
                    onTypingEffectDelayMsChange = {},
                    chatFontScale = 1.0f,
                    onChatFontScaleChange = {},
                    chatPinchZoomEnabled = true,
                    onChatPinchZoomEnabledChange = {},
                    messageStatsEnabled = true,
                    onMessageStatsEnabledChange = {},
                    showUserMessageTokens = true,
                    onUserMessageTokensChange = {},
                    showAssistantMessageTokens = true,
                    onAssistantMessageTokensChange = {},
                    showTokensPerSecond = true,
                    onTokensPerSecondChange = {},
                    showModelProvider = true,
                    onShowModelProviderChange = {},
                    groupConsecutiveTools = true,
                    onGroupConsecutiveToolsChange = {},
                )
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_top_bar))
                    ChatTopBarSection(
                        showArtifactsButton = true,
                        onShowArtifactsButtonChange = {},
                        showActivityBell = false,
                        onShowActivityBellChange = {},
                    )
                }
            }
        }
    }
}

@Preview(name = "Notifications Dark", widthDp = 360, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsNotificationsSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_notifications)) },
            navigationIcon = NavIcon.Back {},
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
                    pushEndpointRegistered = true,
                    distributorName = "ntfy",
                    liveSocketReasons = listOf(LiveSocketReason.KANBAN_ALERTS),
                    onTestAlert = {},
                    onOpenChannels = {},
                )
                SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_alerts))
                NotificationsSection(
                    notifySessionCompletions = true,
                    onNotifySessionCompletionsChange = {},
                    notifyCronCompletions = true,
                    onNotifyCronCompletionsChange = {},
                    notifyCronAcrossConnections = false,
                    onNotifyCronAcrossConnectionsChange = {},
                    notifyKanbanAlerts = true,
                    onNotifyKanbanAlertsChange = {},
                    kanbanHasActiveBoards = true,
                    notifySubagentCompletions = true,
                    onNotifySubagentCompletionsChange = {},
                )
            }
        }
    }
}

@Preview(name = "General & Behavior Dark", widthDp = 360, heightDp = 760, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsGeneralSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_general)) },
            navigationIcon = NavIcon.Back {},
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
                    LanguageSection(appLanguage = "system", onAppLanguageChange = {})
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_session))
                    BehaviorSection(
                        keepScreenAwake = false,
                        onKeepScreenAwakeChange = {},
                        autoReconnect = true,
                        onAutoReconnectChange = {},
                        keepConnectedInBackground = true,
                        onKeepConnectedInBackgroundChange = {},
                        restoreLastSession = false,
                        onRestoreLastSessionChange = {},
                    )
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_start_screen))
                    StartScreenSection(
                        defaultStartScreen = DefaultStartScreen.HISTORY,
                        onDefaultStartScreenChange = {},
                    )
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.settings_sidebar_title))
                    SettingsSidebarRow(
                        hiddenSidebarEntries = listOf("kanban"),
                        onClick = {},
                    )
                }
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.settings_behavior_group_assistant))
                    AssistantLaunchSection(
                        assistantLaunchMode = AssistantLaunchMode.LIVE_VOICE,
                        onAssistantLaunchModeChange = {},
                    )
                }
            }
        }
    }
}

@Preview(name = "Sidebar Dark", widthDp = 360, heightDp = 1600, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsSidebarSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sidebar_title)) },
            navigationIcon = NavIcon.Back {},
            drawerGesturesEnabled = false,
        ) {
            SettingsSidebarContent(hidden = setOf("kanban"), onHiddenChange = { _, _ -> })
        }
    }
}

@Preview(name = "About Dark", widthDp = 360, heightDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsAboutSubPagePreview() {
    HermesControlTheme {
        HermesScaffold(
            title = { Text(stringResource(R.string.settings_sec_about)) },
            navigationIcon = NavIcon.Back {},
            drawerGesturesEnabled = false,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
            ) {
                AboutSection(
                    updateState = AppUpdateState.UpToDate(latestTag = "v1.24.0"),
                    checkReleaseCandidateUpdates = false,
                )
            }
        }
    }
}
