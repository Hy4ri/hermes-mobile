package com.m57.hermescontrol.ui.authlogin

import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun AddGatewayUrlPreview() {
    AddGatewayPreview(AuthLoginUiState(baseUrl = "https://hermes.example.com"))
}

@Preview(widthDp = 320, heightDp = 640, fontScale = 1.5f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AddGatewayCredentialsPreview() {
    AddGatewayPreview(
        AuthLoginUiState(
            baseUrl = "https://hermes.lan",
            authMode = DashboardAuthMode.BASIC_AUTH,
            providers =
                listOf(
                    AuthProviderOption(name = "basic", displayName = "Password", supportsPassword = true),
                    AuthProviderOption(name = "oidc", displayName = "Nous Portal", supportsPassword = false),
                ),
            selectedProvider = "basic",
            username = "admin",
            password = "sample",
        ),
    )
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun AddGatewayBrowserPreview() {
    AddGatewayPreview(browserState())
}

@Preview(widthDp = 320, heightDp = 640, locale = "ar", fontScale = 1.5f)
@Composable
private fun AddGatewayBrowserWaitingRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        AddGatewayPreview(browserState().copy(isLoading = true, browserWaiting = true))
    }
}

@Composable
private fun AddGatewayPreview(state: AuthLoginUiState) {
    HermesControlTheme {
        AddGatewayPage(onBack = {}) { modifier ->
            AuthLoginContent(
                state = state,
                savedCertificateOrigin = null,
                addGateway = true,
                onBaseUrlChange = {},
                onTokenChange = {},
                onUsernameChange = {},
                onPasswordChange = {},
                onProviderSelected = {},
                onExistingProfileClick = {},
                onConnectionOptionsSaved = {},
                onPrimaryAction = {},
                onCancelBrowser = {},
                modifier = modifier,
            )
        }
    }
}

@Preview(name = "AuthLogin Cert Error Dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "AuthLogin Cert Error Light Large", widthDp = 320, heightDp = 700, fontScale = 1.5f)
@Composable
private fun AuthLoginServerCertErrorPreview() {
    HermesControlTheme {
        Surface {
            AuthLoginContent(
                state =
                    AuthLoginUiState(
                        baseUrl = "https://hermes.home.arpa:9119",
                        errorMessage = stringResource(R.string.auth_login_error_certificate_untrusted),
                        serverCertificateError = true,
                    ),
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
                onOpenConnections = {},
            )
        }
    }
}

private fun browserState(): AuthLoginUiState =
    AuthLoginUiState(
        baseUrl = "https://hermes.example.com",
        authMode = DashboardAuthMode.BROWSER,
        providers = listOf(AuthProviderOption(name = "oidc", displayName = "Nous Portal", supportsPassword = false)),
        selectedProvider = "oidc",
    )
