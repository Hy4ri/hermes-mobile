package com.m57.hermescontrol.ui.authlogin

import android.app.Application
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.remote.ClientCertificates
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.profilelock.LockedLandingContent
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.theme.MessengerTheme
import com.m57.hermescontrol.ui.chat.HERMES_CAT
import com.m57.hermescontrol.ui.chat.MascotState
import com.m57.hermescontrol.ui.chat.PhoneMascot
import com.m57.hermescontrol.ui.common.CustomHeadersButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SshTunnelButton
import com.m57.hermescontrol.ui.common.httpGatewayRequiringConfirmation
import com.m57.hermescontrol.ui.common.rememberHttpGatewayConfirmation
import okhttp3.HttpUrl
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
fun AuthLoginScreen(
    onConnected: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    addGateway: Boolean = false,
    viewModel: AuthLoginViewModel =
        viewModel(
            key = if (addGateway) "add_gateway" else null,
            factory =
                run {
                    val app = LocalContext.current.applicationContext as Application
                    AuthLoginViewModelFactory(app, addGateway)
                },
        ),
) {
    // #1643: sign-in can change the server URL and credentials; it needs the owner while locked.
    if (ProfileLock.state
            .collectAsStateWithLifecycle()
            .value.locked
    ) {
        LockedLandingContent(onBack = onBack, modifier = modifier)
        return
    }
    val cancelAddGateway: () -> Unit = {
        viewModel.clearConnectionState()
        onBack()
    }
    BackHandler(enabled = addGateway, onBack = cancelAddGateway)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val confirmHttp = rememberHttpGatewayConfirmation(state.baseUrl)
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val reprobeAfterConnectionOptionsChange = {
        if (addGateway) {
            // Require explicit Continue (and HTTP consent) after changing transport options.
            viewModel.resetGatewayDiscovery()
        } else if (httpGatewayRequiringConfirmation(viewModel.uiState.value.baseUrl) == null) {
            viewModel.requestProbe(context)
        }
    }
    val lanPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onLanPermissionResult(granted)
        }
    LaunchedEffect(state.lanPermissionNeeded) {
        if (state.lanPermissionNeeded) {
            lanPermissionLauncher.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }
    val certificateState by viewModel.certificatePrompt.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    if (certificateState.origin != null) {
        CertificatePromptDialog(
            state = certificateState,
            onSelect = {
                val host = activity
                val origin = certificateState.origin
                if (host != null && origin != null) {
                    val attempt = viewModel.certificatePrompt.beginSelection()
                    if (attempt != null) {
                        ClientCertificates.select(host, origin, certificateState.alias) { alias, valid ->
                            viewModel.certificatePrompt.selected(attempt, alias, valid)
                        }
                    }
                }
            },
            onSave = viewModel::saveCertificate,
            onDismiss = { viewModel.certificatePrompt.reset() },
        )
    }

    LaunchedEffect(Unit) {
        viewModel.refreshForSelectedConnection()
    }

    LaunchedEffect(state.connectionSuccess) {
        if (state.connectionSuccess) {
            onConnected()
        }
    }

    // Clear ephemeral connection state when screen leaves composition
    // (ViewModel is Activity-scoped so it survives navigation — without
    // this, stale connectionSuccess would auto-bounce the user on re-entry)
    DisposableEffect(Unit) {
        onDispose { viewModel.clearConnectionState() }
    }

    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        AuthLoginContent(
            state = state,
            savedCertificateOrigin = certificateState.savedOrigin,
            addGateway = addGateway,
            onBaseUrlChange = viewModel::onBaseUrlChange,
            onTokenChange = viewModel::onTokenChange,
            onUsernameChange = viewModel::onUsernameChange,
            onPasswordChange = viewModel::onPasswordChange,
            onProviderSelected = viewModel::onProviderSelected,
            onExistingProfileClick = { profileId -> viewModel.requestExistingProfile(context, profileId) },
            onConnectionOptionsSaved = reprobeAfterConnectionOptionsChange,
            onPrimaryAction = {
                if (addGateway) keyboard?.hide()
                confirmHttp {
                    when (state.authMode) {
                        null -> {
                            viewModel.requestProbe(context)
                        }

                        DashboardAuthMode.BROWSER -> {
                            viewModel.requestBrowserLogin(context) { url ->
                                CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
                            }
                        }

                        else -> {
                            viewModel.requestConnect(context)
                        }
                    }
                }
            },
            onCancelBrowser = viewModel::cancelBrowserLogin,
            sshTunnelButton = { enabled ->
                if (addGateway) {
                    SshTunnelButton(
                        baseUrl = state.baseUrl,
                        enabled = enabled,
                        onSaved = reprobeAfterConnectionOptionsChange,
                        candidateTunnel = viewModel.addGatewayTunnel,
                    )
                } else {
                    SshTunnelButton(
                        baseUrl = state.baseUrl,
                        enabled = enabled,
                        onSaved = reprobeAfterConnectionOptionsChange,
                    )
                }
            },
            modifier = contentModifier,
        )
    }

    if (addGateway) {
        AddGatewayPage(cancelAddGateway, modifier, content)
    } else {
        Box(
            modifier =
                modifier
                    .fillMaxSize()
                    .imePadding(),
            contentAlignment = Alignment.Center,
        ) {
            content(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun AddGatewayPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    HermesScaffold(
        title = { Text(stringResource(R.string.add_gateway_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
        showConnectionBanner = false,
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
            content(Modifier.widthIn(max = 520.dp).fillMaxSize())
        }
    }
}

@Composable
internal fun AuthLoginContent(
    state: AuthLoginUiState,
    savedCertificateOrigin: HttpUrl?,
    addGateway: Boolean,
    onBaseUrlChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onProviderSelected: (String) -> Unit,
    onExistingProfileClick: (String) -> Unit,
    onConnectionOptionsSaved: () -> Unit,
    onPrimaryAction: () -> Unit,
    onCancelBrowser: () -> Unit,
    modifier: Modifier = Modifier,
    sshTunnelButton: @Composable (enabled: Boolean) -> Unit = { enabled ->
        SshTunnelButton(
            baseUrl = state.baseUrl,
            enabled = enabled,
            onSaved = onConnectionOptionsSaved,
        )
    },
) {
    var tokenVisible by remember(state.baseUrl) { mutableStateOf(false) }
    var passwordVisible by remember(state.baseUrl, state.selectedProvider) { mutableStateOf(false) }
    var showConnectionOptions by rememberSaveable { mutableStateOf(false) }
    val busy = state.isLoading || state.preparing || state.probing || state.lanPermissionNeeded || state.browserWaiting
    val canSubmit =
        !busy && (!addGateway || state.canSubmitGatewayForm()) &&
            (state.authMode != DashboardAuthMode.BROWSER || state.browserSupported)
    val submitFromKeyboard = { if (canSubmit) onPrimaryAction() }
    val validUrl = remember(state.baseUrl) { runCatching { ServerEndpoint.parseForBuild(state.baseUrl) }.isSuccess }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = if (addGateway) 12.dp else 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!addGateway) {
            // The winged Hermes cat from the welcome screen, a little smaller, so sign-in feels like the next step.
            PhoneMascot(
                cat = HERMES_CAT,
                name = stringResource(R.string.phone_hermes),
                state = MascotState.Idle,
                modifier = Modifier.size(88.dp),
            )
            Text(
                text = stringResource(R.string.phone_sign_in),
                style = MaterialTheme.typography.headlineMedium,
            )
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.phone_network),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.loggedInProfiles.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.auth_login_existing_profiles_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
                state.loggedInProfiles.forEach { profile ->
                    androidx.compose.material3.OutlinedButton(
                        onClick = { onExistingProfileClick(profile.id) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.auth_login_use_profile, profile.name))
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        // Server URL field
        OutlinedTextField(
            value = state.baseUrl,
            onValueChange = onBaseUrlChange,
            label = {
                Text(
                    stringResource(
                        if (addGateway) R.string.auth_add_gateway_url_label else R.string.auth_login_base_url_label,
                    ),
                )
            },
            supportingText =
                if (addGateway && state.authMode == null && state.errorMessage == null) {
                    { Text(stringResource(R.string.auth_add_gateway_url_hint)) }
                } else {
                    null
                },
            // Keep a long address legible while the keyboard is dismissed for a connection attempt.
            singleLine = !addGateway || !busy,
            readOnly = addGateway && busy,
            maxLines = if (addGateway && busy) 3 else 1,
            textStyle =
                if (addGateway) {
                    LocalTextStyle.current.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)
                } else {
                    LocalTextStyle.current
                },
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = if (addGateway && state.authMode == null) ImeAction.Go else ImeAction.Default,
                ),
            keyboardActions =
                if (addGateway) {
                    KeyboardActions(
                        onGo = { submitFromKeyboard() },
                    )
                } else {
                    KeyboardActions.Default
                },
            enabled = addGateway || (!busy && state.authMode == null),
        )

        if (!addGateway) {
            TextButton(onClick = { showConnectionOptions = !showConnectionOptions }) {
                Text(stringResource(R.string.auth_add_gateway_connection_options))
            }
            if (showConnectionOptions) {
                CustomHeadersButton(
                    baseUrl = state.baseUrl,
                    enabled = !state.probing && !state.isLoading && !state.lanPermissionNeeded,
                    onSaved = onConnectionOptionsSaved,
                )
                sshTunnelButton(!state.probing && !state.isLoading && !state.lanPermissionNeeded)
                DashboardSetupGuideButton()
            }
        }

        // Cleartext transport warning
        AnimatedVisibility(
            visible = state.transportWarning != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            state.transportWarning?.let { warning ->
                Text(
                    text = warning,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.error,
                        ),
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Probe / probing indicator
        if (state.probing && !addGateway) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(
                        text = stringResource(R.string.auth_login_probing_dashboard),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // ── Dynamic fields based on auth mode ──

        // Provider chooser — only when the dashboard offers more than one way to sign in.
        AnimatedVisibility(
            visible =
                state.providers.size > 1 &&
                    state.authMode != null &&
                    state.authMode != DashboardAuthMode.TOKEN_ONLY,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val choices: @Composable () -> Unit = {
                state.providers.forEach { option ->
                    FilterChip(
                        selected = option.name == state.selectedProvider,
                        onClick = { onProviderSelected(option.name) },
                        enabled = !busy,
                        label = { Text(option.displayName) },
                    )
                }
            }
            if (addGateway) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { choices() }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { choices() }
            }
        }

        // Token field — shown for TOKEN_ONLY and ALL
        AnimatedVisibility(
            visible =
                state.authMode == DashboardAuthMode.TOKEN_ONLY ||
                    state.authMode == DashboardAuthMode.ALL,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            // Masked/value-based TextField compatibility boundary; keep VisualTransformation.
            @Suppress("DEPRECATION")
            OutlinedTextField(
                value = state.token,
                onValueChange = onTokenChange,
                label = { Text(stringResource(R.string.auth_login_token_label)) },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = if (addGateway) KeyboardType.Password else KeyboardType.Text,
                        imeAction =
                            if (addGateway &&
                                state.authMode == DashboardAuthMode.TOKEN_ONLY
                            ) {
                                ImeAction.Go
                            } else {
                                ImeAction.Default
                            },
                    ),
                keyboardActions =
                    if (addGateway) {
                        KeyboardActions(
                            onGo = { submitFromKeyboard() },
                        )
                    } else {
                        KeyboardActions.Default
                    },
                visualTransformation =
                    if (tokenVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                trailingIcon = {
                    GatewaySecretToggle(
                        visible = tokenVisible,
                        enabled = !busy,
                        onToggle = { tokenVisible = !tokenVisible },
                        showLabel = R.string.content_desc_show_token,
                        hideLabel = R.string.content_desc_hide_token,
                    )
                },
            )
        }

        // Username field — shown for BASIC_AUTH and ALL
        AnimatedVisibility(
            visible =
                state.authMode == DashboardAuthMode.BASIC_AUTH ||
                    state.authMode == DashboardAuthMode.ALL,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            OutlinedTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                label = { Text(stringResource(R.string.auth_login_username_label)) },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions =
                    if (addGateway) {
                        KeyboardOptions(
                            imeAction = ImeAction.Next,
                        )
                    } else {
                        KeyboardOptions.Default
                    },
            )
        }

        // Password field — shown for BASIC_AUTH and ALL
        AnimatedVisibility(
            visible =
                state.authMode == DashboardAuthMode.BASIC_AUTH ||
                    state.authMode == DashboardAuthMode.ALL,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            // Masked/value-based TextField compatibility boundary; keep VisualTransformation.
            @Suppress("DEPRECATION")
            OutlinedTextField(
                value = state.password,
                onValueChange = onPasswordChange,
                label = { Text(stringResource(R.string.auth_login_password_label)) },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                visualTransformation =
                    if (addGateway && passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions =
                    KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = if (addGateway) ImeAction.Go else ImeAction.Default,
                    ),
                keyboardActions =
                    if (addGateway) {
                        KeyboardActions(
                            onGo = { submitFromKeyboard() },
                        )
                    } else {
                        KeyboardActions.Default
                    },
                trailingIcon =
                    if (addGateway) {
                        {
                            GatewaySecretToggle(
                                visible = passwordVisible,
                                enabled = !busy,
                                onToggle = { passwordVisible = !passwordVisible },
                                showLabel = R.string.auth_add_gateway_show_password,
                                hideLabel = R.string.auth_add_gateway_hide_password,
                            )
                        }
                    } else {
                        null
                    },
            )
        }

        // Browser sign-in (OIDC, Nous Portal, ...) — the system browser does the credential entry.
        AnimatedVisibility(
            visible = state.authMode == DashboardAuthMode.BROWSER && !addGateway,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val provider = state.providers.firstOrNull { it.name == state.selectedProvider }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text =
                        if (state.browserWaiting) {
                            stringResource(R.string.auth_login_browser_waiting)
                        } else {
                            stringResource(
                                R.string.auth_login_browser_desc,
                                provider?.displayName ?: state.selectedProvider.orEmpty(),
                            )
                        },
                    style =
                        MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    textAlign = TextAlign.Start,
                )
                if (!state.browserSupported) {
                    Text(
                        text = stringResource(R.string.auth_login_error_browser_unsupported),
                        style =
                            MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.error,
                            ),
                    )
                }
            }
        }

        CertificateSavedNotice(savedCertificateOrigin)

        if (addGateway) {
            AddGatewayActions(
                state = state,
                canSubmit = canSubmit,
                onPrimaryAction = onPrimaryAction,
                onCancelBrowser = onCancelBrowser,
            )
            GatewayConnectionOptions(
                expanded = showConnectionOptions,
                onToggle = { showConnectionOptions = !showConnectionOptions },
                validUrl = validUrl,
                canEdit = state.canEditTransportOptions,
                enabled = !busy,
                baseUrl = state.baseUrl,
                onConnectionOptionsSaved = onConnectionOptionsSaved,
                sshTunnelButton = sshTunnelButton,
            )
        } else {
            // Error message
            AnimatedVisibility(
                visible = state.errorMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                state.errorMessage?.let { msg ->
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .semantics { liveRegion = LiveRegionMode.Polite },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(text = msg, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Connect / Probe button
            Button(
                onClick = onPrimaryAction,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                enabled = canSubmit,
            ) {
                if (state.isLoading || state.preparing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text =
                            when (state.authMode) {
                                null -> {
                                    stringResource(R.string.auth_login_action_probing)
                                }

                                DashboardAuthMode.BROWSER -> {
                                    stringResource(
                                        R.string.auth_login_action_browser,
                                        state.providers.firstOrNull { it.name == state.selectedProvider }?.displayName
                                            ?: state.selectedProvider.orEmpty(),
                                    )
                                }

                                else -> {
                                    stringResource(R.string.auth_login_action_connect)
                                }
                            },
                    )
                }
            }

            if (state.browserWaiting) {
                OutlinedButton(
                    onClick = onCancelBrowser,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}

@Composable
private fun SignInPreview(state: AuthLoginUiState) {
    MessengerTheme {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.Center) {
                AuthLoginContent(
                    state = state,
                    savedCertificateOrigin = null,
                    addGateway = false,
                    onBaseUrlChange = {},
                    onTokenChange = {},
                    onUsernameChange = {},
                    onPasswordChange = {},
                    onProviderSelected = {},
                    onExistingProfileClick = {},
                    onConnectionOptionsSaved = {},
                    onPrimaryAction = {},
                    onCancelBrowser = {},
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Preview(name = "Sign-in Light", widthDp = 360, heightDp = 780)
@Composable
private fun SignInLightPreview() {
    SignInPreview(AuthLoginUiState(baseUrl = "https://hermes.lan"))
}

@Preview(name = "Sign-in Dark", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SignInDarkPreview() {
    SignInPreview(AuthLoginUiState(baseUrl = "https://hermes.lan"))
}

@Preview(name = "Sign-in Credentials", widthDp = 360, heightDp = 780)
@Composable
private fun SignInCredentialsPreview() {
    SignInPreview(
        AuthLoginUiState(
            baseUrl = "http://192.168.1.10:9120",
            authMode = DashboardAuthMode.BASIC_AUTH,
            providers =
                listOf(
                    AuthProviderOption(name = "basic", displayName = "Username & Password", supportsPassword = true),
                ),
            selectedProvider = "basic",
            username = "admin",
        ),
    )
}

@Preview(name = "Sign-in Probing", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SignInProbingPreview() {
    SignInPreview(AuthLoginUiState(baseUrl = "http://192.168.1.10:9120", probing = true))
}

@Preview(name = "Sign-in Error", widthDp = 360, heightDp = 780)
@Composable
private fun SignInErrorPreview() {
    SignInPreview(
        AuthLoginUiState(
            baseUrl = "http://192.168.1.10:9120",
            authMode = DashboardAuthMode.BASIC_AUTH,
            providers =
                listOf(
                    AuthProviderOption(name = "basic", displayName = "Username & Password", supportsPassword = true),
                ),
            selectedProvider = "basic",
            username = "admin",
            errorMessage = "Dashboard unreachable. Check the address and that your VPN is on.",
        ),
    )
}

@Preview(
    name = "Sign-in Large Text",
    widthDp = 320,
    heightDp = 720,
    fontScale = 1.6f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SignInLargeTextPreview() {
    SignInPreview(AuthLoginUiState(baseUrl = "https://hermes.lan", authMode = DashboardAuthMode.BASIC_AUTH))
}
