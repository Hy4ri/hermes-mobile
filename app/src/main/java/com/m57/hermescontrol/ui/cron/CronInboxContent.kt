package com.m57.hermescontrol.ui.cron

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.ws.contract.InboxItem
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.StatusBadge
import com.m57.hermescontrol.ui.common.StatusBadgeType
import com.m57.hermescontrol.ui.common.listContentPadding
import com.m57.hermescontrol.ui.common.listItemSpacing
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CronSectionTabs(
    activeSection: CronSection,
    unreadCount: Int,
    onSelectSection: (CronSection) -> Unit,
    modifier: Modifier = Modifier,
) {
    PrimaryTabRow(
        selectedTabIndex = activeSection.ordinal,
        modifier = modifier.fillMaxWidth().testTag("cron_section_tabs"),
    ) {
        Tab(
            selected = activeSection == CronSection.JOBS,
            onClick = { onSelectSection(CronSection.JOBS) },
            modifier = Modifier.testTag("cron_tab_jobs"),
            text = {
                Text(
                    text = stringResource(R.string.cron_tab_jobs),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            icon = { Icon(Icons.Filled.Schedule, contentDescription = null) },
        )
        Tab(
            selected = activeSection == CronSection.INBOX,
            onClick = { onSelectSection(CronSection.INBOX) },
            modifier = Modifier.testTag("cron_tab_inbox"),
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.cron_tab_inbox),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (unreadCount > 0) {
                        Badge(modifier = Modifier.testTag("cron_inbox_tab_badge")) {
                            Text(if (unreadCount > 99) "99+" else unreadCount.toString())
                        }
                    }
                }
            },
            icon = { Icon(Icons.Filled.Inbox, contentDescription = null) },
        )
    }
}

@Composable
internal fun CronInboxContent(
    items: List<InboxItem>,
    isLoading: Boolean,
    errorMessage: String?,
    pendingReadIds: Set<String>,
    onRetry: () -> Unit,
    onOpenItem: (InboxItem) -> Unit,
    onToggleRead: (InboxItem) -> Unit,
    modifier: Modifier = Modifier,
    nowEpochSeconds: Long = System.currentTimeMillis() / 1000L,
) {
    when {
        isLoading && items.isEmpty() -> {
            SkeletonListState()
        }

        errorMessage != null && items.isEmpty() -> {
            ErrorState(
                message = errorMessage,
                onRetry = onRetry,
            )
        }

        items.isEmpty() -> {
            EmptyState(
                icon = Icons.Filled.Inbox,
                title = stringResource(R.string.cron_inbox_empty_title),
                subtitle = stringResource(R.string.cron_inbox_empty_desc),
            )
        }

        else -> {
            LazyColumn(
                modifier = modifier.fillMaxSize().testTag("cron_inbox_list"),
                contentPadding = listContentPadding,
                verticalArrangement = listItemSpacing,
            ) {
                items(items, key = { it.sessionId }) { item ->
                    CronInboxCard(
                        item = item,
                        isTogglingRead = item.sessionId in pendingReadIds,
                        nowEpochSeconds = nowEpochSeconds,
                        onOpen = { onOpenItem(item) },
                        onToggleRead = { onToggleRead(item) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun CronInboxCard(
    item: InboxItem,
    isTogglingRead: Boolean,
    nowEpochSeconds: Long,
    onOpen: () -> Unit,
    onToggleRead: () -> Unit,
) {
    val spacing = LocalSpacing.current
    val unreadCd = stringResource(R.string.cron_inbox_unread_cd)
    val containerColor =
        if (item.unread) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("cron_inbox_item_${item.sessionId}")
                .clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.padding(spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                if (item.unread) {
                    Box(
                        modifier =
                            Modifier
                                .size(8.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape,
                                ).semantics { contentDescription = unreadCd },
                    )
                }
                Text(
                    text = item.jobName.ifBlank { item.jobId },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (item.unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = formatInboxRelativeTime(item.deliveredAt, nowEpochSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            if (item.running) {
                Spacer(modifier = Modifier.height(spacing.xs))
                StatusBadge(
                    text = stringResource(R.string.cron_inbox_running_hint),
                    status = StatusBadgeType.INFO,
                )
            }

            Spacer(modifier = Modifier.height(spacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = item.preview.ifBlank { stringResource(R.string.cron_inbox_no_preview) },
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (item.unread) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(spacing.xs))
                val toggleLabel =
                    if (item.unread) {
                        stringResource(R.string.cron_inbox_action_mark_read)
                    } else {
                        stringResource(R.string.cron_inbox_action_mark_unread)
                    }
                HermesTooltip(toggleLabel) {
                    IconButton(
                        onClick = onToggleRead,
                        enabled = !isTogglingRead,
                        modifier = Modifier.testTag("cron_inbox_toggle_read_${item.sessionId}"),
                    ) {
                        Icon(
                            imageVector =
                                if (item.unread) {
                                    Icons.Filled.MarkEmailRead
                                } else {
                                    Icons.Filled.MarkEmailUnread
                                },
                            contentDescription = toggleLabel,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun formatInboxRelativeTime(
    deliveredAtSeconds: Double,
    nowEpochSeconds: Long,
): String {
    val diffSec = (nowEpochSeconds - deliveredAtSeconds.toLong()).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> stringResource(R.string.cron_inbox_just_now)
        diffSec < 3600L -> stringResource(R.string.cron_inbox_minutes_ago, (diffSec / 60L).toInt())
        diffSec < 86400L -> stringResource(R.string.cron_inbox_hours_ago, (diffSec / 3600L).toInt())
        else -> stringResource(R.string.cron_inbox_days_ago, (diffSec / 86400L).toInt())
    }
}

private val previewInboxItems =
    listOf(
        InboxItem(
            sessionId = "cron_stretch_20261208_235000",
            jobId = "stretch",
            jobName = "Stretch reminder",
            deliveredAt = 1796763000.0,
            preview = "Time to stand up, roll your shoulders back, and drink a glass of water.",
            unread = true,
            running = false,
        ),
        InboxItem(
            sessionId = "cron_digest_20261208_234500",
            jobId = "digest",
            jobName = "Morning PR & CI Digest",
            deliveredAt = 1796762700.0,
            preview = "Collecting open PR checks across hermes-mobile and hermes-agent...",
            unread = true,
            running = true,
        ),
        InboxItem(
            sessionId = "cron_backup_20261208_120000",
            jobId = "backup",
            jobName = "Homelab Backup Check",
            deliveredAt = 1796720400.0,
            preview = "All snapshots verified cleanly. Free space: 142 GB on primary pool.",
            unread = false,
            running = false,
        ),
    )

@Preview(name = "CronInbox Light", showBackground = true, widthDp = 390)
@Preview(
    name = "CronInbox Dark",
    showBackground = true,
    widthDp = 390,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "CronInbox LargeFont", showBackground = true, widthDp = 320, fontScale = 1.5f)
@Preview(name = "CronInbox RTL", showBackground = true, widthDp = 390, locale = "ar")
@Composable
private fun CronInboxPreview() {
    HermesControlTheme {
        Surface {
            Column(modifier = Modifier.fillMaxSize()) {
                CronSectionTabs(
                    activeSection = CronSection.INBOX,
                    unreadCount = 2,
                    onSelectSection = {},
                )
                CronInboxContent(
                    items = previewInboxItems,
                    isLoading = false,
                    errorMessage = null,
                    pendingReadIds = emptySet(),
                    onRetry = {},
                    onOpenItem = {},
                    onToggleRead = {},
                    nowEpochSeconds = 1796763120L,
                )
            }
        }
    }
}
