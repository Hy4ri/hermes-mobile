package com.m57.hermescontrol.ui.channels

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.EnvVarField
import com.m57.hermescontrol.data.model.MessagingCatalogPlatform
import com.m57.hermescontrol.data.model.MessagingPlatform
import com.m57.hermescontrol.data.model.MessagingPlatformUpdate
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.channels.components.PlatformCard
import com.m57.hermescontrol.ui.channels.components.TelegramOnboardingDialog
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.ManageableFilterRow
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatusFilter
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.common.maskedSecret
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.pairing.PairingBody
import com.m57.hermescontrol.ui.pairing.PairingViewModel
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

// ── Validation helpers ──────────────────────────────────────────────────

private val SLACK_MEMBER_ID_RE = Regex("^[UW][A-Z0-9]{2,}$")
private val SLACK_TOKEN_PREFIXES =
    mapOf(
        "SLACK_BOT_TOKEN" to "xoxb-",
        "SLACK_APP_TOKEN" to "xapp-",
    )

private fun validateEnvField(
    field: EnvVarField,
    value: String,
): String? {
    val trimmed = value.trim()
    if (!trimmed.isNotEmpty()) return null
    val expectedPrefix = SLACK_TOKEN_PREFIXES[field.key]
    if (expectedPrefix != null && !trimmed.startsWith(expectedPrefix)) {
        return "${field.prompt ?: field.key} must start with $expectedPrefix"
    }
    if (field.key == "SLACK_ALLOWED_USERS") {
        val parts = trimmed.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val invalid = parts.firstOrNull { it != "*" && !SLACK_MEMBER_ID_RE.matches(it) }
        if (invalid != null) {
            return "$invalid does not look like a Slack member ID. Use IDs like U01ABC2DEF3."
        }
    }
    return null
}

// ── State → badge colour / label  ──────────────────────────────────────

enum class ChannelsTab(
    @param:StringRes val labelRes: Int,
    val testTag: String,
) {
    CHANNELS(R.string.screen_channels, "channels_tab_channels"),
    PAIRING(R.string.screen_pairing, "channels_tab_pairing"),
}

// ── Main screen  ──────────────────────────────────────────────────────

@Composable
fun ChannelsScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    initialTab: ChannelsTab = ChannelsTab.CHANNELS,
    viewModel: ChannelsViewModel = viewModel { ChannelsViewModel() },
    pairingViewModel: PairingViewModel = viewModel { PairingViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pairingState by pairingViewModel.uiState.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableStateOf(initialTab) }
    val tabState = rememberSaveableStateHolder()
    var query by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf(StatusFilter.ALL) }

    var scopeInitialized by remember { mutableStateOf(false) }
    var activeScope by remember { mutableStateOf<DataScope?>(null) }
    var pairingLoaded by remember { mutableStateOf(false) }

    val filteredPlatforms =
        remember(query, statusFilter, state.platforms) {
            state.platforms.filter { platform ->
                statusFilter.matches(platform.enabled) &&
                    platform.name.contains(query, ignoreCase = true)
            }
        }

    LaunchedEffect(Unit) {
        viewModel.loadPlatforms()
    }

    LaunchedEffect(dataScope, selectedTab) {
        if (!scopeInitialized || activeScope != dataScope) {
            scopeInitialized = true
            activeScope = dataScope
            pairingLoaded = false
            pairingViewModel.clearScopeOwnedState()
        }
        if (selectedTab == ChannelsTab.PAIRING && !pairingLoaded) {
            pairingLoaded = true
            pairingViewModel.loadPairing()
        }
    }

    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = viewModel::clearToast,
    )

    // ── Telegram onboarding dialog ────────────────────────────────
    if (state.onboardingPhase != OnboardingPhase.IDLE) {
        TelegramOnboardingDialog(
            state = state,
            onDismiss = { viewModel.cancelTelegramOnboarding() },
            onAddAllowedId = { viewModel.addOnboardingAllowedId() },
            onRemoveAllowedId = { viewModel.removeOnboardingAllowedId(it) },
            onNewAllowedIdChange = { viewModel.setOnboardingNewAllowedId(it) },
            onApply = { viewModel.applyTelegramOnboarding() },
        )
    }

    val isRefreshing =
        when (selectedTab) {
            ChannelsTab.CHANNELS -> state.isLoading
            ChannelsTab.PAIRING -> pairingState.isLoading
        }

    val onRefresh: () -> Unit = {
        when (selectedTab) {
            ChannelsTab.CHANNELS -> viewModel.loadPlatforms()
            ChannelsTab.PAIRING -> pairingViewModel.loadPairing(forceRefresh = true)
        }
    }

    ChannelsChrome(
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        onOpenDrawer = onOpenDrawer,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier,
    ) {
        tabState.SaveableStateProvider(selectedTab.name) {
            when (selectedTab) {
                ChannelsTab.PAIRING -> {
                    PairingBody(
                        viewModel = pairingViewModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                ChannelsTab.CHANNELS -> {
                    when {
                        state.isLoading && state.platforms.isEmpty() -> {
                            SkeletonListState()
                        }

                        state.errorMessage != null && state.platforms.isEmpty() -> {
                            ErrorState(
                                message = state.errorMessage ?: "",
                                onRetry = { viewModel.loadPlatforms() },
                            )
                        }

                        state.platforms.isEmpty() && state.available.isEmpty() -> {
                            EmptyState(
                                title = stringResource(R.string.channels_empty_title),
                                subtitle = stringResource(R.string.channels_empty_desc),
                                actionLabel = stringResource(R.string.empty_action_connect_telegram),
                                onAction = { viewModel.startTelegramOnboarding() },
                            )
                        }

                        else -> {
                            val gatewayRunning = state.platforms.firstOrNull()?.gatewayRunning ?: false

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = listContentPadding,
                                verticalArrangement = listItemSpacing,
                            ) {
                                // ── Restart banner ──
                                if (state.restartNeeded) {
                                    item(key = "restart_banner") {
                                        RestartBanner(
                                            isRestarting = state.isRestarting,
                                            onRestart = viewModel::restartGateway,
                                        )
                                    }
                                }

                                // ── Gateway-not-running hint ──
                                if (state.platforms.isNotEmpty() && !gatewayRunning && !state.restartNeeded) {
                                    item(key = "gateway_offline") {
                                        GatewayOfflineBanner(gatewayCommand = state.gatewayStartCommand)
                                    }
                                }

                                // ── Search bar ──
                                item(key = "search") {
                                    ManageableFilterRow(
                                        query = query,
                                        onQueryChange = { query = it },
                                        placeholder = stringResource(R.string.channels_search_placeholder),
                                        status = statusFilter,
                                        onStatusChange = { statusFilter = it },
                                    )
                                }

                                // ── Channel cards ──
                                items(filteredPlatforms, key = { it.id }) { platform ->
                                    PlatformCard(
                                        platform = platform,
                                        isToggling = state.togglingId == platform.id,
                                        isTesting = state.testingId == platform.id,
                                        isRemoving = state.removingId == platform.id,
                                        onToggle = { enabled -> viewModel.togglePlatform(platform.id, enabled) },
                                        onTest = { viewModel.testPlatform(platform.id) },
                                        onSave = { env -> viewModel.configurePlatform(platform.id, env) },
                                        onRemove = { viewModel.removePlatform(platform.id) },
                                        onStartOnboarding = { viewModel.startTelegramOnboarding() },
                                        highlighted = state.highlightedPlatformId == platform.id,
                                    )
                                }

                                if (state.available.isNotEmpty()) {
                                    item(key = "available_header") {
                                        Text(
                                            text = stringResource(R.string.channels_available_title),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                    }
                                    items(state.available, key = { "available:${it.name}" }) { row ->
                                        AvailablePlatformRow(
                                            platform = row,
                                            installing = state.installingName == row.name,
                                            installLocked =
                                                state.installingName != null && state.installingName != row.name,
                                            onInstall = { viewModel.installCatalogPlatform(row.name) },
                                        )
                                    }
                                }

                                // ── Admin section ──
                                item(key = "admin_section") {
                                    AdminSection(
                                        envPath = state.envPath,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ChannelsChrome(
    selectedTab: ChannelsTab,
    onSelectTab: (ChannelsTab) -> Unit,
    onOpenDrawer: (() -> Unit)?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    HermesScaffold(
        modifier = modifier,
        title = { Text(stringResource(R.string.screen_channels)) },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
    ) {
        Column(Modifier.fillMaxSize()) {
            PrimaryTabRow(
                selectedTabIndex = selectedTab.ordinal,
                modifier = Modifier.fillMaxWidth().testTag("channels_tabs"),
            ) {
                ChannelsTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == selectedTab,
                        onClick = { onSelectTab(tab) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag(tab.testTag),
                        text = {
                            Text(
                                text = stringResource(tab.labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content()
            }
        }
    }
}

@Composable
private fun ChannelsPreviewSample(
    themePreference: ThemePreference,
    selectedTab: ChannelsTab = ChannelsTab.CHANNELS,
) {
    HermesControlTheme(themePreference = themePreference) {
        Surface {
            ChannelsChrome(
                selectedTab = selectedTab,
                onSelectTab = {},
                onOpenDrawer = {},
                isRefreshing = false,
                onRefresh = {},
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(8.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text =
                                    if (selectedTab == ChannelsTab.CHANNELS) {
                                        "Telegram"
                                    } else {
                                        "Pending approval"
                                    },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text =
                                    if (selectedTab == ChannelsTab.CHANNELS) {
                                        "Connected · Gateway running"
                                    } else {
                                        "1 device waiting for review"
                                    },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun ChannelsHubLightPreview() {
    ChannelsPreviewSample(ThemePreference.LIGHT)
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun ChannelsHubDarkPreview() {
    ChannelsPreviewSample(ThemePreference.DARK, selectedTab = ChannelsTab.PAIRING)
}

@Preview(widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun ChannelsHubCompactLargeFontPreview() {
    ChannelsPreviewSample(ThemePreference.DARK, selectedTab = ChannelsTab.PAIRING)
}

@Preview(widthDp = 360, heightDp = 640, locale = "ar")
@Composable
private fun ChannelsHubRtlPreview() {
    ChannelsPreviewSample(ThemePreference.DARK, selectedTab = ChannelsTab.CHANNELS)
}

@Composable
internal fun AvailablePlatformRow(
    platform: MessagingCatalogPlatform,
    installing: Boolean,
    installLocked: Boolean,
    onInstall: () -> Unit,
) {
    val blocked = platform.blocked.isNotBlank()
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = platform.title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (platform.badge.isNotBlank()) {
                    Text(
                        text =
                            when (platform.badge) {
                                "official" -> stringResource(R.string.channels_badge_official)
                                "verified" -> stringResource(R.string.channels_badge_verified)
                                else -> platform.badge
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (platform.summary.isNotBlank()) {
                Text(
                    text = platform.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (blocked && platform.blockedReason.isNotBlank()) {
                Text(
                    text = platform.blockedReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = onInstall,
                enabled = !blocked && !installing && !installLocked,
            ) {
                if (installing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text =
                        if (installing) {
                            stringResource(R.string.channels_installing)
                        } else {
                            stringResource(R.string.channels_available_install)
                        },
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

// ── Restart banner  ───────────────────────────────────────────────────

@Composable
private fun RestartBanner(
    isRestarting: Boolean,
    onRestart: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.channels_restart_banner),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Button(
                onClick = onRestart,
                enabled = !isRestarting,
            ) {
                if (isRestarting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Text(
                    text = stringResource(R.string.channels_action_restart_now),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

// ── Gateway offline banner  ───────────────────────────────────────────

@Composable
private fun GatewayOfflineBanner(gatewayCommand: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.channels_gateway_not_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                color = LocalHermesStatusColors.current.warningContainer,
                shape = RoundedCornerShape(4.dp),
            ) {
                Text(
                    text = "  $gatewayCommand",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

// ── Platform card  ────────────────────────────────────────────────────

// ── Configure form  ───────────────────────────────────────────────────

@Composable
internal fun ConfigureForm(
    platform: MessagingPlatform,
    onSave: (MessagingPlatformUpdate) -> Unit,
    onClose: () -> Unit,
) {
    val envFields = platform.envVars.orEmpty()
    val inputValues = remember { mutableStateMapOf<String, String>() }
    val fieldErrors = remember { mutableStateMapOf<String, String>() }

    Spacer(modifier = Modifier.height(16.dp))
    Text(
        text = stringResource(R.string.channels_sec_settings),
        style = MaterialTheme.typography.titleSmall,
    )
    Spacer(modifier = Modifier.height(8.dp))

    envFields.forEach { field ->
        // Masked/value-based TextField compatibility boundary; keep VisualTransformation.
        @Suppress("DEPRECATION")
        OutlinedTextField(
            value = inputValues[field.key].orEmpty(),
            onValueChange = {
                inputValues[field.key] = it
                fieldErrors.remove(field.key)
            },
            label = { Text(field.prompt ?: field.key) },
            placeholder = {
                maskedChannelField(field)?.let { Text(it) }
            },
            supportingText = {
                fieldErrors[field.key]?.let { error ->
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (field.help != null && !fieldErrors.containsKey(field.key)) {
                    Text(
                        text = field.help,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                field.expiresAt?.let { expiry ->
                    Text(
                        text = stringResource(R.string.channels_expiry_format, formatTimestamp(expiry)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            },
            singleLine = true,
            visualTransformation =
                if (field.isPassword) {
                    PasswordVisualTransformation()
                } else {
                    androidx.compose.ui.text.input.VisualTransformation.None
                },
            modifier = Modifier.fillMaxWidth(),
            isError = fieldErrors.containsKey(field.key),
        )
        Spacer(modifier = Modifier.height(8.dp))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onClose,
        ) {
            Text(
                text = stringResource(R.string.action_cancel),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
            onClick = {
                val errors = mutableMapOf<String, String>()
                envFields.forEach { field ->
                    val value = inputValues[field.key].orEmpty()
                    val error = validateEnvField(field, value)
                    if (error != null) errors[field.key] = error
                }
                if (errors.isNotEmpty()) {
                    fieldErrors.putAll(errors)
                    return@Button
                }
                val filledEnv = inputValues.filterValues { it.isNotBlank() }
                val update =
                    MessagingPlatformUpdate(
                        enabled = platform.enabled,
                        env = filledEnv,
                    )
                onSave(update)
                onClose()
            },
        ) {
            Text(
                text = stringResource(R.string.channels_action_save_settings),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

// ── Admin section  ────────────────────────────────────────────────────

@Composable
private fun AdminSection(envPath: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.channels_admin),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.channels_creds_path_format, envPath),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ── Telegram Onboarding Dialog ────────────────────────────────────────

private val isoTimestampParser =
    java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }

private val displayTimestampFormatter =
    java.text.SimpleDateFormat("MMM d, yyyy HH:mm", java.util.Locale.US)

private fun formatTimestamp(isoDate: String): String {
    return try {
        val parsed = isoTimestampParser.parse(isoDate) ?: return ""
        displayTimestampFormatter.format(parsed)
    } catch (_: Exception) {
        ""
    }
}

internal fun maskedChannelField(field: EnvVarField): String? = maskedSecret(field.isSet)
