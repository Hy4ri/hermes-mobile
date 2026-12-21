package com.m57.hermescontrol.ui.navigation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.m57.hermescontrol.AdaptiveNavigationShell
import com.m57.hermescontrol.theme.HermesControlTheme
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Issues #1639 / #1640: the closed modal drawer must not draw over the wide-window sidebar. */
@RunWith(AndroidJUnit4::class)
class AdaptiveNavigationShellTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun wideWindowShowsOnlyTheSidebarCopyFullyOnScreen() {
        compose.setContent {
            HermesControlTheme {
                AdaptiveNavigationShell(
                    wideWindow = true,
                    sidebarVisible = true,
                    drawerState = rememberDrawerState(DrawerValue.Closed),
                    gesturesEnabled = true,
                    drawerBody = {
                        // fillMaxWidth like NavigationDrawerItem: the modal sheet grows to its max width.
                        Text(
                            text = "Chat",
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp).testTag(ITEM),
                        )
                    },
                    onModalItemClick = {},
                    content = {},
                )
            }
        }

        // boundsInRoot is clipped: a node hidden by a parent clip has an empty rect.
        val visible =
            compose
                .onAllNodesWithTag(ITEM)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.width > 0f && it.height > 0f }
        assertEquals("only the sidebar copy may be visible: $visible", 1, visible.size)
        assertTrue("sidebar item starts off-screen: ${visible.single()}", visible.single().left >= 0f)
    }

    @Test
    fun openingModalDrawerHidesKeyboardAndClearsFocus() {
        val keyboard = FakeKeyboardController()
        lateinit var openDrawer: () -> Unit
        compose.setContent {
            HermesControlTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    val drawerState = rememberDrawerState(DrawerValue.Closed)
                    val scope = rememberCoroutineScope()
                    openDrawer = { scope.launch { drawerState.open() } }
                    AdaptiveNavigationShell(
                        wideWindow = false,
                        sidebarVisible = true,
                        drawerState = drawerState,
                        gesturesEnabled = true,
                        drawerBody = {
                            Text(text = "Chat", modifier = Modifier.fillMaxWidth().testTag(ITEM))
                        },
                        onModalItemClick = {},
                        content = {
                            BasicTextField(
                                state = rememberTextFieldState(),
                                modifier = Modifier.testTag(INPUT),
                            )
                        },
                    )
                }
            }
        }

        compose.onNodeWithTag(INPUT).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(INPUT).assertIsFocused()

        compose.runOnIdle { openDrawer() }
        compose.waitForIdle()

        compose.onNodeWithTag(INPUT).assertIsNotFocused()
        assertTrue("opening the drawer must hide the keyboard", keyboard.hideCount > 0)
    }

    @Test
    fun wideSidebarItemClickHidesKeyboardAndClearsFocus() {
        val keyboard = FakeKeyboardController()
        compose.setContent {
            HermesControlTheme {
                CompositionLocalProvider(LocalSoftwareKeyboardController provides keyboard) {
                    AdaptiveNavigationShell(
                        wideWindow = true,
                        sidebarVisible = true,
                        drawerState = rememberDrawerState(DrawerValue.Closed),
                        gesturesEnabled = true,
                        drawerBody = { onItemClick ->
                            Text(
                                text = "Chat",
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp)
                                        .testTag(ITEM)
                                        .clickable(onClick = onItemClick),
                            )
                        },
                        onModalItemClick = {},
                        content = {
                            BasicTextField(
                                state = rememberTextFieldState(),
                                modifier = Modifier.testTag(INPUT),
                            )
                        },
                    )
                }
            }
        }

        compose.onNodeWithTag(INPUT).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(INPUT).assertIsFocused()

        // The permanent sidebar copy is composed before the closed modal drawer's copy.
        compose.onAllNodesWithTag(ITEM).onFirst().performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(INPUT).assertIsNotFocused()
        assertTrue("tapping a sidebar item must hide the keyboard", keyboard.hideCount > 0)
    }

    @Test
    fun collapsedWideWindowShowsRailInsteadOfExpandedDrawer() {
        compose.setContent {
            HermesControlTheme {
                AdaptiveNavigationShell(
                    wideWindow = true,
                    sidebarVisible = true,
                    sidebarCollapsed = true,
                    drawerState = rememberDrawerState(DrawerValue.Closed),
                    gesturesEnabled = true,
                    drawerBody = {
                        Text(
                            text = "Expanded",
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp).testTag(ITEM),
                        )
                    },
                    railBody = {
                        Text(
                            text = "Rail",
                            modifier = Modifier.padding(8.dp).testTag(RAIL),
                        )
                    },
                    onModalItemClick = {},
                    content = {},
                )
            }
        }

        val visibleDrawer =
            compose
                .onAllNodesWithTag(ITEM)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.width > 0f && it.height > 0f }
        assertTrue("expanded drawer copy must be hidden when collapsed: $visibleDrawer", visibleDrawer.isEmpty())

        val visibleRail =
            compose
                .onAllNodesWithTag(RAIL)
                .fetchSemanticsNodes()
                .map { it.boundsInRoot }
                .filter { it.width > 0f && it.height > 0f }
        assertEquals("collapsed rail copy must be visible: $visibleRail", 1, visibleRail.size)
    }

    private class FakeKeyboardController : SoftwareKeyboardController {
        var hideCount = 0
            private set

        override fun show() = Unit

        override fun hide() {
            hideCount++
        }
    }

    private companion object {
        const val ITEM = "drawer-item"
        const val RAIL = "rail-item"
        const val INPUT = "chat_input"
    }
}
