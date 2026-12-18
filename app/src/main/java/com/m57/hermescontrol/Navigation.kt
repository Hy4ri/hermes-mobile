package com.m57.hermescontrol

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.profilelock.ProfileLockEnforcer
import com.m57.hermescontrol.ui.common.DisableDrawerGestures
import com.m57.hermescontrol.ui.common.SidebarWidth
import com.m57.hermescontrol.ui.settings.ClientCertificatesPage
import com.m57.hermescontrol.ui.settings.SettingsConnectionPage
import com.m57.hermescontrol.ui.settings.SettingsSecurityPage
import com.m57.hermescontrol.ui.settings.SettingsViewModel
import com.m57.hermescontrol.ui.authlogin.AuthLoginScreen as AuthLoginScreenContent
import com.m57.hermescontrol.ui.landing.LandingScreen as LandingScreenContent

private fun appEntryProvider() =
    entryProvider {
        entry<LandingScreen> {
            val activity = LocalActivity.current
            LandingScreenContent(
                appLanguage = AuthManager.getAppLanguage(),
                onAppLanguageChange = { code ->
                    AuthManager.setAppLanguage(code)
                    // MainActivity applies the stored locale when it attaches its base context.
                    activity?.recreate()
                },
                locked =
                    ProfileLock.state
                        .collectAsState()
                        .value.locked,
                onConnections = { NavigationController.navigateTo(ConnectionsScreen) },
                onAuthLogin = {
                    NavigationController.navigateTo(AuthLoginScreen)
                },
            )
            // Landing doesn't use HermesScaffold — opt out of drawer gestures explicitly (issue #619).
            DisableDrawerGestures()
        }

        entry<AuthLoginScreen> {
            AuthLoginScreenContent(
                onConnected = {
                    NavigationController.resetTo(ChatScreen)
                },
                onBack = {
                    NavigationController.goBack()
                },
            )
            DisableDrawerGestures()
        }

        entry<AddGatewayScreen> {
            AuthLoginScreenContent(
                onConnected = { NavigationController.resetTo(ChatScreen) },
                onBack = { NavigationController.goBack() },
                addGateway = true,
            )
            DisableDrawerGestures()
        }

        entry<PhoneBotsScreen> {
            com.m57.hermescontrol.ui.chat
                .PhoneBotList()
        }
        entry<ChatScreen> {
            com.m57.hermescontrol.ui.chat
                .ChatScreen()
        }
        entry<ConnectionsScreen> {
            com.m57.hermescontrol.ui.settings
                .ConnectionsPage()
        }

        entry<ClientCertificatesScreen> {
            ClientCertificatesPage(onBack = { NavigationController.goBack() })
        }
        entry<SettingsConnection> {
            SettingsConnectionPage(
                onBack = { NavigationController.goBack() },
                onLogout = { /* handled by caller via goBack fallback */ },
                viewModel = viewModel { SettingsViewModel() },
            )
        }
        entry<SettingsSecurity> {
            SettingsSecurityPage(
                onBack = { NavigationController.goBack() },
            )
        }
    }

@Composable
fun MainNavigation() {
    val token by AuthManager.tokenFlow.collectAsState()
    val hasToken = !token.isNullOrBlank()
    val startScreen: NavKey = if (hasToken) ChatScreen else LandingScreen
    val locked by ProfileLock.state.collectAsState()
    val backStack =
        remember(startScreen, locked.locked) {
            if (hasToken && !locked.locked) {
                NavBackStack<NavKey>(PhoneBotsScreen, ChatScreen)
            } else {
                NavBackStack(startScreen)
            }
        }
    NavigationController.backStack = backStack
    ProfileLockEnforcer(hasToken)
    NavDisplay(
        backStack = backStack,
        onBack = { NavigationController.goBack() },
        entryProvider = appEntryProvider(),
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * Wide windows show [drawerBody] in a permanent sidebar; narrow windows show it in a modal
 * drawer. The modal drawer stays composed in both modes so resizing never recreates [content].
 */
@Composable
internal fun AdaptiveNavigationShell(
    wideWindow: Boolean,
    sidebarVisible: Boolean,
    drawerState: DrawerState,
    gesturesEnabled: Boolean,
    drawerBody: @Composable (onItemClick: () -> Unit) -> Unit,
    onModalItemClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val softwareKeyboard = LocalSoftwareKeyboardController.current
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus(force = true)
        softwareKeyboard?.hide()
    }
    // #2079: opening the modal drawer must not leave the IME covering the sheet.
    LaunchedEffect(drawerState.targetValue, drawerState.isOpen) {
        if (drawerState.targetValue == DrawerValue.Open || drawerState.isOpen) {
            dismissKeyboard()
        }
    }
    Row(modifier = Modifier.fillMaxSize()) {
        if (wideWindow && sidebarVisible) {
            PermanentDrawerSheet(
                modifier = Modifier.width(SidebarWidth).fillMaxHeight().verticalScroll(rememberScrollState()),
            ) {
                drawerBody { dismissKeyboard() }
            }
        }
        // A closed modal sheet sits at -sheetWidth inside this Box. Without the clip it draws
        // over the permanent sidebar and pushes its labels off-screen (issues #1639, #1640).
        Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = gesturesEnabled && !wideWindow,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        drawerBody {
                            dismissKeyboard()
                            onModalItemClick()
                        }
                    }
                },
                content = content,
            )
        }
    }
}
