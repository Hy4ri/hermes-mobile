package com.m57.hermescontrol.ui.navigation

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.m57.hermescontrol.AuthLoginScreen
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.HistoryScreen
import com.m57.hermescontrol.KanbanScreen
import com.m57.hermescontrol.KanbanTaskDetailKey
import com.m57.hermescontrol.LandingScreen
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.PluginSurfaceKey
import com.m57.hermescontrol.SessionNavigationState
import com.m57.hermescontrol.SettingsBehavior
import com.m57.hermescontrol.SettingsScreen
import com.m57.hermescontrol.SettingsVault
import com.m57.hermescontrol.data.config.DefaultStartScreen
import com.m57.hermescontrol.rememberSessionNavigationState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies [rememberSessionNavigationState] across simulated activity recreation / process death
 * (#2260), auth transitions (#424), and fresh launches.
 */
@RunWith(AndroidJUnit4::class)
class NavigationBackStackRestorationTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun cleanup() {
        NavigationController.backStack = null
    }

    @Test
    fun recreationRestoresDeepBackStackIncludingParameterizedKeys() {
        val restorationTester = StateRestorationTester(compose)
        lateinit var state: SessionNavigationState

        restorationTester.setContent {
            state =
                rememberSessionNavigationState(
                    hasToken = true,
                    defaultStartScreen = DefaultStartScreen.CHAT,
                )
        }

        val taskKey = KanbanTaskDetailKey(boardSlug = "eng", taskId = "t_42")
        val pluginKey = PluginSurfaceKey(surfaceKind = "desktop", surfaceId = "surf-1", title = "Board")
        compose.runOnIdle {
            state.backStack.add(KanbanScreen)
            state.backStack.add(taskKey)
            state.backStack.add(pluginKey)
        }

        restorationTester.emulateSavedInstanceStateRestore()

        compose.runOnIdle {
            assertEquals(ChatScreen, state.startScreen)
            assertEquals(listOf(ChatScreen, KanbanScreen, taskKey, pluginKey), state.backStack.toList())
        }
    }

    @Test
    fun changingDefaultStartScreenMidSessionAndRecreatingPreservesStackAndRoot() {
        val restorationTester = StateRestorationTester(compose)
        val defaultStart = mutableStateOf(DefaultStartScreen.CHAT)
        lateinit var state: SessionNavigationState

        restorationTester.setContent {
            state =
                rememberSessionNavigationState(
                    hasToken = true,
                    defaultStartScreen = defaultStart.value,
                )
        }

        compose.runOnIdle {
            state.backStack.add(SettingsScreen)
            state.backStack.add(SettingsBehavior)
            defaultStart.value = DefaultStartScreen.HISTORY
        }

        restorationTester.emulateSavedInstanceStateRestore()

        compose.runOnIdle {
            assertEquals(ChatScreen, state.startScreen)
            assertEquals(listOf(ChatScreen, SettingsScreen, SettingsBehavior), state.backStack.toList())
        }
    }

    @Test
    fun authFlipCreatesFreshBackStackWithoutMutatingPreviousInstance() {
        val hasToken = mutableStateOf(true)
        val defaultStart = mutableStateOf(DefaultStartScreen.CHAT)
        lateinit var state: SessionNavigationState

        compose.setContent {
            state =
                rememberSessionNavigationState(
                    hasToken = hasToken.value,
                    defaultStartScreen = defaultStart.value,
                )
        }

        lateinit var signedInStack: NavBackStack<NavKey>
        compose.runOnIdle {
            state.backStack.add(SettingsScreen)
            signedInStack = state.backStack
            hasToken.value = false
        }

        lateinit var loggedOutStack: NavBackStack<NavKey>
        compose.runOnIdle {
            assertEquals(LandingScreen, state.startScreen)
            assertEquals(listOf(LandingScreen), state.backStack.toList())
            assertNotSame(signedInStack, state.backStack)
            assertEquals(listOf(ChatScreen, SettingsScreen), signedInStack.toList())

            loggedOutStack = state.backStack
            defaultStart.value = DefaultStartScreen.HISTORY
            hasToken.value = true
        }

        compose.runOnIdle {
            assertEquals(HistoryScreen, state.startScreen)
            assertEquals(listOf(HistoryScreen), state.backStack.toList())
            assertNotSame(loggedOutStack, state.backStack)
            assertNotSame(signedInStack, state.backStack)
        }
    }

    @Test
    fun authLossAcrossProcessDeathDiscardsSavedStackEvenAfterLaterLogin() {
        val restorationTester = StateRestorationTester(compose)
        val loggedBackIn = mutableStateOf(false)
        var restoredAsLoggedOut = false
        lateinit var state: SessionNavigationState

        restorationTester.setContent {
            val effectiveHasToken = !restoredAsLoggedOut || loggedBackIn.value
            state =
                rememberSessionNavigationState(
                    hasToken = effectiveHasToken,
                    defaultStartScreen = DefaultStartScreen.CHAT,
                )
        }

        compose.runOnIdle {
            state.backStack.add(SettingsScreen)
            state.backStack.add(SettingsVault)
        }

        // Non-snapshot flag flips without recomposing before save(), so save() persists the
        // signed-in stack while the restored composition starts logged out.
        restoredAsLoggedOut = true
        restorationTester.emulateSavedInstanceStateRestore()

        compose.runOnIdle {
            assertEquals(LandingScreen, state.startScreen)
            assertEquals(listOf(LandingScreen), state.backStack.toList())
            // Later sign-in in the same activity must not resurrect the previous session's stack.
            loggedBackIn.value = true
        }

        compose.runOnIdle {
            assertEquals(ChatScreen, state.startScreen)
            assertEquals(listOf(ChatScreen), state.backStack.toList())
        }
    }

    @Test
    fun loggedOutRecreationPreservesAuthFlow() {
        val restorationTester = StateRestorationTester(compose)
        lateinit var state: SessionNavigationState

        restorationTester.setContent {
            state =
                rememberSessionNavigationState(
                    hasToken = false,
                    defaultStartScreen = DefaultStartScreen.CHAT,
                )
        }

        compose.runOnIdle {
            state.backStack.add(AuthLoginScreen)
        }

        restorationTester.emulateSavedInstanceStateRestore()

        compose.runOnIdle {
            assertEquals(LandingScreen, state.startScreen)
            assertEquals(listOf(LandingScreen, AuthLoginScreen), state.backStack.toList())
        }
    }

    @Test
    fun freshCompositionWithoutSavedStateDoesNotResurrectStaleControllerStack() {
        NavigationController.backStack = NavBackStack(ChatScreen, SettingsScreen, SettingsVault)
        lateinit var state: SessionNavigationState

        compose.setContent {
            state =
                rememberSessionNavigationState(
                    hasToken = true,
                    defaultStartScreen = DefaultStartScreen.CHAT,
                )
        }

        compose.runOnIdle {
            assertEquals(ChatScreen, state.startScreen)
            assertEquals(listOf(ChatScreen), state.backStack.toList())
        }
    }
}
