package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.local.AgentDisplayName
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.AutoScrollingTitleText
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.sessions.SessionActivityItem
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

/**
 * Top-bar title slot for the chat screen: auto-scrolling session title with long-press
 * management sheet, offline dot, and non-local terminal backend badge.
 */
@Composable
internal fun ChatTopBarTitle(
    chatTitle: String,
    isConnected: Boolean,
    terminalBackend: String?,
    dataScope: DataScope?,
    savedSessionId: String?,
    showTitleActions: Boolean,
    onShowTitleActionsChange: (Boolean) -> Unit,
    canCloseSession: Boolean,
    snackbarHostState: SnackbarHostState,
    projects: List<ProjectInfo>,
    onRenamed: (DataScope, String, String) -> Unit,
    onArchived: (DataScope, String) -> Unit,
    onProjectChanged: (DataScope, String, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // #1747: an untitled chat shows the active profile's agent name.
        val agentName by AgentDisplayName.current.collectAsStateWithLifecycle()
        Box(modifier = Modifier.weight(1f)) {
            AutoScrollingTitleText(
                text = chatTitle.ifBlank { agentName },
                modifier = Modifier.testTag("chat_session_title"),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                onLongClickLabel = stringResource(R.string.chat_session_actions_open),
                onLongClick = if (savedSessionId == null) null else ({ onShowTitleActionsChange(true) }),
            )
            ChatSessionActions(
                owner = dataScope,
                sessionId = savedSessionId,
                expanded = showTitleActions,
                onDismiss = { onShowTitleActionsChange(false) },
                canCloseSession = canCloseSession,
                snackbar = snackbarHostState,
                projects = projects,
                onRenamed = onRenamed,
                onArchived = onArchived,
                onProjectChanged = onProjectChanged,
            )
        }
        // Connection status dot: red when offline, hidden when connected.
        if (!isConnected) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(LocalHermesStatusColors.current.error),
            )
        }
        // Terminal backend chip (issue #860): ssh/docker/... next to the title; hidden when local.
        if (!terminalBackend.isNullOrBlank() && terminalBackend != "local") {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    text = terminalBackend,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Top-bar action cluster for the chat screen: auto-hiding session activity bell (shown only
 * when another session is active or has unread updates), New Chat button, and overflow menu
 * with a self-clearing unseen artifacts count badge.
 */
@Composable
internal fun ChatTopBarActions(
    showActivityBell: Boolean,
    activityBadgeItems: List<SessionActivityItem>,
    onOpenActivitySheet: () -> Unit,
    onCreateNewSession: () -> Unit,
    activeConnectionName: String?,
    profileLocked: Boolean,
    hasCurrentSession: Boolean,
    isSearchActive: Boolean,
    isHistoricalTimeline: Boolean,
    canManageSession: Boolean,
    unseenArtifactsCount: Int,
    hasArtifacts: Boolean,
    keepScreenAwake: Boolean,
    keepConnectedInBackground: Boolean,
    onPrepareOverflowMenu: () -> Unit,
    onOpenConnectionSwitcher: () -> Unit,
    onOpenArtifacts: () -> Unit,
    onOpenMcpToggle: () -> Unit,
    onOpenTimeline: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenIntegrations: () -> Unit,
    onExportChat: () -> Unit,
    onManageSession: () -> Unit,
    onKeepScreenAwakeChange: (Boolean) -> Unit,
    onKeepConnectedInBackgroundChange: (Boolean) -> Unit,
) {
    if (showActivityBell && activityBadgeItems.isNotEmpty()) {
        ChatActivityBellButton(
            badgeItems = activityBadgeItems,
            onClick = onOpenActivitySheet,
        )
    }

    HermesIconButton(
        imageVector = Icons.Filled.Add,
        label = stringResource(R.string.content_desc_new_chat),
        onClick = onCreateNewSession,
    )

    // Session actions overflow menu (issue #1091, #1886)
    var showSessionMenu by remember { mutableStateOf(false) }
    val menuDescription =
        if (unseenArtifactsCount > 0) {
            pluralStringResource(
                R.plurals.content_desc_session_options_artifacts_badge,
                unseenArtifactsCount,
                unseenArtifactsCount,
            )
        } else {
            stringResource(R.string.content_desc_session_options)
        }

    Box {
        HermesTooltip(menuDescription) {
            Box(contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        onPrepareOverflowMenu()
                        showSessionMenu = true
                    },
                    modifier = Modifier.testTag("chat_session_menu_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = menuDescription,
                    )
                }
                if (unseenArtifactsCount > 0) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 6.dp, end = 4.dp)
                                .testTag("chat_menu_artifacts_badge"),
                    ) {
                        Text(if (unseenArtifactsCount > 99) "99+" else unseenArtifactsCount.toString())
                    }
                }
            }
        }
        DropdownMenu(
            expanded = showSessionMenu,
            onDismissRequest = { showSessionMenu = false },
        ) {
            ChatOverflowMenuContent(
                activeConnectionName = activeConnectionName,
                profileLocked = profileLocked,
                hasCurrentSession = hasCurrentSession,
                isSearchActive = isSearchActive,
                isHistoricalTimeline = isHistoricalTimeline,
                canManageSession = canManageSession,
                unseenArtifactsCount = unseenArtifactsCount,
                hasArtifacts = hasArtifacts,
                keepScreenAwake = keepScreenAwake,
                keepConnectedInBackground = keepConnectedInBackground,
                onOpenConnectionSwitcher = {
                    showSessionMenu = false
                    onOpenConnectionSwitcher()
                },
                onOpenArtifacts = {
                    showSessionMenu = false
                    onOpenArtifacts()
                },
                onOpenMcpToggle = {
                    showSessionMenu = false
                    onOpenMcpToggle()
                },
                onOpenTimeline = {
                    showSessionMenu = false
                    onOpenTimeline()
                },
                onToggleSearch = {
                    showSessionMenu = false
                    onToggleSearch()
                },
                onOpenIntegrations = {
                    showSessionMenu = false
                    onOpenIntegrations()
                },
                onExportChat = {
                    showSessionMenu = false
                    onExportChat()
                },
                onManageSession = {
                    showSessionMenu = false
                    onManageSession()
                },
                onKeepScreenAwakeChange = onKeepScreenAwakeChange,
                onKeepConnectedInBackgroundChange = onKeepConnectedInBackgroundChange,
            )
        }
    }
}

@Preview(name = "Light clean bar", widthDp = 360, heightDp = 96)
@Preview(name = "Dark clean bar", widthDp = 360, heightDp = 96, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large font", widthDp = 320, heightDp = 96, fontScale = 1.5f)
@Preview(name = "Arabic RTL", widthDp = 360, heightDp = 96, locale = "ar")
@Composable
private fun ChatTopBarCleanPreview() {
    val rtl = LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        HermesControlTheme {
            HermesScaffold(
                showConnectionBanner = false,
                pinTopBar = true,
                title = {
                    ChatTopBarTitle(
                        chatTitle = "Architecture review",
                        isConnected = true,
                        terminalBackend = null,
                        dataScope = null,
                        savedSessionId = "s1",
                        showTitleActions = false,
                        onShowTitleActionsChange = {},
                        canCloseSession = true,
                        snackbarHostState = remember { SnackbarHostState() },
                        projects = emptyList(),
                        onRenamed = { _, _, _ -> },
                        onArchived = { _, _ -> },
                        onProjectChanged = { _, _, _ -> },
                    )
                },
                navigationIcon = NavIcon.Menu {},
                actions = {
                    ChatTopBarActions(
                        showActivityBell = true,
                        activityBadgeItems = emptyList(),
                        onOpenActivitySheet = {},
                        onCreateNewSession = {},
                        activeConnectionName = "Flip3",
                        profileLocked = false,
                        hasCurrentSession = true,
                        isSearchActive = false,
                        isHistoricalTimeline = false,
                        canManageSession = true,
                        unseenArtifactsCount = 3,
                        hasArtifacts = true,
                        keepScreenAwake = false,
                        keepConnectedInBackground = false,
                        onPrepareOverflowMenu = {},
                        onOpenConnectionSwitcher = {},
                        onOpenArtifacts = {},
                        onOpenMcpToggle = {},
                        onOpenTimeline = {},
                        onToggleSearch = {},
                        onOpenIntegrations = {},
                        onExportChat = {},
                        onManageSession = {},
                        onKeepScreenAwakeChange = {},
                        onKeepConnectedInBackgroundChange = {},
                    )
                },
            ) {
                Spacer(modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Preview(name = "Dark active bell + badge", widthDp = 360, heightDp = 96, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ChatTopBarWithActivityPreview() {
    HermesControlTheme {
        HermesScaffold(
            showConnectionBanner = false,
            pinTopBar = true,
            title = {
                ChatTopBarTitle(
                    chatTitle = "Deploy check",
                    isConnected = false,
                    terminalBackend = "ssh",
                    dataScope = null,
                    savedSessionId = "s1",
                    showTitleActions = false,
                    onShowTitleActionsChange = {},
                    canCloseSession = true,
                    snackbarHostState = remember { SnackbarHostState() },
                    projects = emptyList(),
                    onRenamed = { _, _, _ -> },
                    onArchived = { _, _ -> },
                    onProjectChanged = { _, _, _ -> },
                )
            },
            navigationIcon = NavIcon.Menu {},
            actions = {
                ChatTopBarActions(
                    showActivityBell = true,
                    activityBadgeItems =
                        listOf(
                            SessionActivityItem(
                                sessionId = "s2",
                                title = "Nightly sync",
                                status = SessionLiveStatus.WORKING,
                            ),
                        ),
                    onOpenActivitySheet = {},
                    onCreateNewSession = {},
                    activeConnectionName = "Flip3",
                    profileLocked = false,
                    hasCurrentSession = true,
                    isSearchActive = false,
                    isHistoricalTimeline = false,
                    canManageSession = true,
                    unseenArtifactsCount = 2,
                    hasArtifacts = true,
                    keepScreenAwake = false,
                    keepConnectedInBackground = false,
                    onPrepareOverflowMenu = {},
                    onOpenConnectionSwitcher = {},
                    onOpenArtifacts = {},
                    onOpenMcpToggle = {},
                    onOpenTimeline = {},
                    onToggleSearch = {},
                    onOpenIntegrations = {},
                    onExportChat = {},
                    onManageSession = {},
                    onKeepScreenAwakeChange = {},
                    onKeepConnectedInBackgroundChange = {},
                )
            },
        ) {
            Spacer(modifier = Modifier.fillMaxSize())
        }
    }
}
