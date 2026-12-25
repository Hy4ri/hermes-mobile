package com.m57.hermescontrol.ui.chat.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.SessionLiveStatus
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.statusBadgeColors
import com.m57.hermescontrol.ui.sessions.SessionActivityItem
import com.m57.hermescontrol.ui.sessions.SessionActivityRanker
import com.m57.hermescontrol.ui.sessions.SessionActivityUiState
import com.m57.hermescontrol.ui.sessions.components.SessionLiveStatusIndicator
import com.m57.hermescontrol.ui.sessions.components.badgeType
import com.m57.hermescontrol.ui.sessions.components.sessionAgeDescription
import com.m57.hermescontrol.ui.sessions.components.sessionAgeLabel
import com.m57.hermescontrol.ui.sessions.sessionAge
import java.time.Instant
import java.time.ZoneId
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Top-bar bell action in Chat showing background session activity (issue #2142).
 *
 * Quiet outlined bell when idle; filled/active bell with an urgency-colored count badge when
 * other sessions are waiting, running, or have unread replies.
 */
@Composable
fun ChatActivityBellButton(
    badgeItems: List<SessionActivityItem>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = badgeItems.size
    val mostUrgent = SessionActivityRanker.mostUrgentStatus(badgeItems)
    val statusColors = LocalHermesStatusColors.current
    val badgeColors = mostUrgent?.let { statusBadgeColors(it.badgeType(), statusColors) }
    val description =
        if (count > 0) {
            pluralStringResource(R.plurals.chat_activity_button_badge_desc, count, count)
        } else {
            stringResource(R.string.chat_activity_button_desc)
        }
    val icon =
        when {
            count == 0 -> Icons.Outlined.Notifications
            mostUrgent?.isWaiting == true -> Icons.Filled.NotificationsActive
            else -> Icons.Filled.Notifications
        }

    HermesTooltip(description) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier,
        ) {
            IconButton(
                onClick = onClick,
                modifier = Modifier.testTag("chat_activity_bell_button"),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = description,
                )
            }
            if (count > 0 && badgeColors != null) {
                Badge(
                    containerColor = badgeColors.first,
                    contentColor = badgeColors.second,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 4.dp)
                            .testTag("chat_activity_bell_badge"),
                ) {
                    Text(if (count > 99) "99+" else count.toString())
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatActivitySheet(
    state: SessionActivityUiState,
    currentSessionId: String?,
    showOpenInbox: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSession: (String) -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenInbox: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("chat_activity_sheet"),
    ) {
        ChatActivitySheetContent(
            state = state,
            currentSessionId = currentSessionId,
            showOpenInbox = showOpenInbox,
            onRefresh = onRefresh,
            onOpenSession = onOpenSession,
            onMarkRead = onMarkRead,
            onMarkAllRead = onMarkAllRead,
            onOpenHistory = onOpenHistory,
            onOpenInbox = onOpenInbox,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatActivitySheetContent(
    state: SessionActivityUiState,
    currentSessionId: String?,
    showOpenInbox: Boolean,
    onRefresh: () -> Unit,
    onOpenSession: (String) -> Unit,
    onMarkRead: (String) -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenInbox: () -> Unit,
    modifier: Modifier = Modifier,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val spacing = LocalSpacing.current
    val isConnected = state.connectionStatus == ConnectionStatus.CONNECTED
    val waitingItems = state.items.filter { it.status.isWaiting }
    val runningItems = state.items.filter { it.status == SessionLiveStatus.WORKING }
    val unreadItems =
        state.items.filter {
            it.status == SessionLiveStatus.DONE || it.status == SessionLiveStatus.FAILED
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
    ) {
        // Pinned header: title + count pill + Refresh
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = spacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(R.string.chat_activity_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (state.items.isNotEmpty()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = state.items.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            HermesTooltip(stringResource(R.string.content_desc_refresh)) {
                IconButton(
                    onClick = onRefresh,
                    enabled = isConnected && !state.isRefreshing,
                    modifier = Modifier.testTag("chat_activity_refresh_button"),
                ) {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.content_desc_refresh),
                        )
                    }
                }
            }
        }

        if (!isConnected) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("chat_activity_offline_banner"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = stringResource(R.string.chat_activity_disconnected_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (state.items.isEmpty()) {
            ActivityEmptyState(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 460.dp),
            ) {
                var renderedGroup = false
                if (waitingItems.isNotEmpty()) {
                    renderedGroup = true
                    item(key = "group_waiting") {
                        ActivityGroupHeader(
                            title = stringResource(R.string.chat_activity_section_needs_input),
                            count = waitingItems.size,
                            topSpacing = false,
                        )
                    }
                    items(waitingItems, key = { it.sessionId }) { item ->
                        ActivitySessionRow(
                            item = item,
                            isCurrentSession = item.sessionId == currentSessionId,
                            now = now,
                            zone = zone,
                            onOpen = { onOpenSession(item.sessionId) },
                            onMarkRead = null,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (runningItems.isNotEmpty()) {
                    val addTop = renderedGroup
                    renderedGroup = true
                    item(key = "group_running") {
                        ActivityGroupHeader(
                            title = stringResource(R.string.chat_activity_section_running),
                            count = runningItems.size,
                            topSpacing = addTop,
                        )
                    }
                    items(runningItems, key = { it.sessionId }) { item ->
                        ActivitySessionRow(
                            item = item,
                            isCurrentSession = item.sessionId == currentSessionId,
                            now = now,
                            zone = zone,
                            onOpen = { onOpenSession(item.sessionId) },
                            onMarkRead = null,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (unreadItems.isNotEmpty()) {
                    val addTop = renderedGroup
                    item(key = "group_unread") {
                        ActivityGroupHeader(
                            title = stringResource(R.string.chat_activity_section_unread),
                            count = unreadItems.size,
                            topSpacing = addTop,
                            trailingAction =
                                if (state.unreadFinishedCount > 0) {
                                    {
                                        TextButton(
                                            onClick = onMarkAllRead,
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            modifier =
                                                Modifier
                                                    .heightIn(min = 32.dp)
                                                    .testTag("chat_activity_mark_all_read"),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.chat_activity_mark_all_read),
                                                style = MaterialTheme.typography.labelMedium,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                        )
                    }
                    items(unreadItems, key = { it.sessionId }) { item ->
                        ActivitySessionRow(
                            item = item,
                            isCurrentSession = item.sessionId == currentSessionId,
                            now = now,
                            zone = zone,
                            onOpen = { onOpenSession(item.sessionId) },
                            onMarkRead = { onMarkRead(item.sessionId) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        FlowRow(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.Center,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            TextButton(
                onClick = onOpenHistory,
                modifier = Modifier.testTag("chat_activity_open_history"),
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.screen_history),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showOpenInbox) {
                TextButton(
                    onClick = onOpenInbox,
                    modifier = Modifier.testTag("chat_activity_open_inbox"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Inbox,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.screen_inbox),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityGroupHeader(
    title: String,
    count: Int,
    topSpacing: Boolean,
    trailingAction: (@Composable () -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = if (topSpacing) 6.dp else 0.dp, bottom = 2.dp, start = 2.dp),
    ) {
        Text(
            text = "$title · $count",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailingAction?.invoke()
    }
}

@Composable
private fun ActivitySessionRow(
    item: SessionActivityItem,
    isCurrentSession: Boolean,
    now: Instant,
    zone: ZoneId,
    onOpen: () -> Unit,
    onMarkRead: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalHermesStatusColors.current
    val title = item.title ?: stringResource(R.string.history_untitled)
    val age = sessionAge(item.lastActive, now, zone)
    val ageLabel = age?.let { sessionAgeLabel(it) }
    val ageDesc = age?.let { sessionAgeDescription(it) }
    val emphasize = item.status.isWaiting || item.status == SessionLiveStatus.FAILED
    val containerColor =
        if (emphasize) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }
    val border =
        when {
            item.status.isWaiting -> BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.45f))
            item.status == SessionLiveStatus.FAILED -> BorderStroke(1.dp, statusColors.error.copy(alpha = 0.4f))
            else -> null
        }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = border,
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpen)
                .testTag("chat_activity_row_${item.sessionId}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (emphasize) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isCurrentSession) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.chat_activity_current_session),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SessionLiveStatusIndicator(
                        liveStatus = item.status,
                        sessionId = item.sessionId,
                    )
                    if (ageLabel != null) {
                        Text(
                            text = "· $ageLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier =
                                if (ageDesc != null) {
                                    Modifier.semantics { contentDescription = ageDesc }
                                } else {
                                    Modifier
                                },
                        )
                    }
                }
            }

            if (onMarkRead != null) {
                HermesTooltip(stringResource(R.string.chat_activity_mark_read)) {
                    IconButton(
                        onClick = onMarkRead,
                        modifier = Modifier.testTag("chat_activity_mark_read_${item.sessionId}"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Done,
                            contentDescription = stringResource(R.string.chat_activity_mark_read),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else if (!isCurrentSession) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp).size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ActivityEmptyState(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.testTag("chat_activity_empty_state"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(48.dp)
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = CircleShape,
                    ),
        ) {
            Icon(
                imageVector = Icons.Outlined.NotificationsNone,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.chat_activity_empty_title),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.chat_activity_empty_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private val previewActivityNow = Instant.ofEpochSecond(1_760_000_000L)
private val previewActivityZone = ZoneId.of("UTC")

private val previewActivityItems =
    listOf(
        SessionActivityItem(
            sessionId = "s-approve",
            title = "Deploy production gateway rollout",
            status = SessionLiveStatus.WAITING_APPROVAL,
            lastActive = 1_759_999_940.0,
        ),
        SessionActivityItem(
            sessionId = "s-clarify",
            title = "Refactor navigation bar actions",
            status = SessionLiveStatus.WAITING_CLARIFY,
            lastActive = 1_759_999_700.0,
        ),
        SessionActivityItem(
            sessionId = "s-work-current",
            title = "Run full unit test suite across modules",
            status = SessionLiveStatus.WORKING,
            lastActive = 1_759_999_985.0,
        ),
        SessionActivityItem(
            sessionId = "s-fail",
            title = "Nightly backup verification",
            status = SessionLiveStatus.FAILED,
            lastActive = 1_759_996_400.0,
        ),
        SessionActivityItem(
            sessionId = "s-done",
            title = null,
            status = SessionLiveStatus.DONE,
            lastActive = 1_759_992_000.0,
        ),
    )

@OptIn(ExperimentalMaterial3Api::class)
@Preview(name = "Chat TopBar Bell Dark", widthDp = 360)
@Composable
private fun ChatTopBarBellDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            TopAppBar(
                navigationIcon = {
                    HermesIconButton(
                        imageVector = Icons.Filled.Menu,
                        label = "Menu",
                        onClick = {},
                    )
                },
                title = {
                    Text(
                        text = "Run full unit test suite",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    ChatActivityBellButton(
                        badgeItems = previewActivityItems.filter { it.sessionId != "s-work-current" },
                        onClick = {},
                    )
                    HermesIconButton(
                        imageVector = Icons.Filled.Add,
                        label = "New chat",
                        onClick = {},
                    )
                    HermesIconButton(
                        imageVector = Icons.Filled.MoreVert,
                        label = "Options",
                        onClick = {},
                    )
                },
            )
        }
    }
}

@Preview(name = "Activity Sheet Dark", widthDp = 360)
@Composable
private fun ChatActivitySheetDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ChatActivitySheetContent(
                state =
                    SessionActivityUiState(
                        items = previewActivityItems,
                        connectionStatus = ConnectionStatus.CONNECTED,
                    ),
                currentSessionId = "s-work-current",
                showOpenInbox = true,
                onRefresh = {},
                onOpenSession = {},
                onMarkRead = {},
                onMarkAllRead = {},
                onOpenHistory = {},
                onOpenInbox = {},
                now = previewActivityNow,
                zone = previewActivityZone,
            )
        }
    }
}

@Preview(name = "Activity Sheet Light", widthDp = 360)
@Composable
private fun ChatActivitySheetLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ChatActivitySheetContent(
                state =
                    SessionActivityUiState(
                        items = previewActivityItems,
                        connectionStatus = ConnectionStatus.CONNECTED,
                    ),
                currentSessionId = "s-work-current",
                showOpenInbox = true,
                onRefresh = {},
                onOpenSession = {},
                onMarkRead = {},
                onMarkAllRead = {},
                onOpenHistory = {},
                onOpenInbox = {},
                now = previewActivityNow,
                zone = previewActivityZone,
            )
        }
    }
}

@Preview(name = "Activity Sheet Empty Offline", widthDp = 360)
@Composable
private fun ChatActivitySheetEmptyOfflinePreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ChatActivitySheetContent(
                state =
                    SessionActivityUiState(
                        items = emptyList(),
                        connectionStatus = ConnectionStatus.DISCONNECTED,
                    ),
                currentSessionId = null,
                showOpenInbox = true,
                onRefresh = {},
                onOpenSession = {},
                onMarkRead = {},
                onMarkAllRead = {},
                onOpenHistory = {},
                onOpenInbox = {},
                now = previewActivityNow,
                zone = previewActivityZone,
            )
        }
    }
}

@Preview(name = "Activity Sheet Large Font", widthDp = 320, fontScale = 1.5f)
@Composable
private fun ChatActivitySheetLargeFontPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            ChatActivitySheetContent(
                state =
                    SessionActivityUiState(
                        items = previewActivityItems,
                        connectionStatus = ConnectionStatus.CONNECTED,
                    ),
                currentSessionId = "s-work-current",
                showOpenInbox = true,
                onRefresh = {},
                onOpenSession = {},
                onMarkRead = {},
                onMarkAllRead = {},
                onOpenHistory = {},
                onOpenInbox = {},
                now = previewActivityNow,
                zone = previewActivityZone,
            )
        }
    }
}

@Preview(name = "Activity Sheet Arabic RTL", widthDp = 360, locale = "ar")
@Composable
private fun ChatActivitySheetRtlPreview() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        HermesControlTheme(themePreference = ThemePreference.DARK) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                ChatActivitySheetContent(
                    state =
                        SessionActivityUiState(
                            items = previewActivityItems,
                            connectionStatus = ConnectionStatus.CONNECTED,
                        ),
                    currentSessionId = "s-work-current",
                    showOpenInbox = true,
                    onRefresh = {},
                    onOpenSession = {},
                    onMarkRead = {},
                    onMarkAllRead = {},
                    onOpenHistory = {},
                    onOpenInbox = {},
                    now = previewActivityNow,
                    zone = previewActivityZone,
                )
            }
        }
    }
}
