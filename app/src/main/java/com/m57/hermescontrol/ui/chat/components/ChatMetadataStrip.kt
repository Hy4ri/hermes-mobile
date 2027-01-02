package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.ProjectInfo
import com.m57.hermescontrol.data.model.PromptCacheMiss
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.theme.HermesControlTheme

/**
 * Compact above-composer metadata strip pairing the single-row workspace + provider usage
 * footer with the context-window meter.
 */
@Composable
internal fun ChatMetadataStrip(
    hasConversation: Boolean,
    isHistoricalTimeline: Boolean,
    startableProjects: List<ProjectInfo>,
    allProjects: List<ProjectInfo>,
    stagedProject: ProjectInfo?,
    explicitProjectId: String?,
    sessionProjectId: String?,
    accountUsage: AccountUsageResponse?,
    sessionUsage: UsageSnapshotResponse?,
    usedContextTokens: Long?,
    fullContextTokens: Long?,
    compressionCount: Int?,
    onSelectStagedProject: (ProjectInfo?) -> Unit,
    onMoveSessionToProject: (ProjectInfo) -> Unit,
    onOpenProviderUsage: () -> Unit,
    onOpenContextDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        ChatFooterRow(
            workspace = {
                if (!hasConversation && !isHistoricalTimeline) {
                    ProjectPickerChip(
                        projects = startableProjects,
                        selected = stagedProject,
                        onSelect = onSelectStagedProject,
                    )
                } else {
                    val sessionProject =
                        remember(explicitProjectId, sessionProjectId, stagedProject, allProjects) {
                            resolveSessionProject(
                                explicitProjectId = explicitProjectId,
                                sessionProjectId = sessionProjectId,
                                stagedProject = stagedProject,
                                allProjects = allProjects,
                            )
                        }
                    var showMoveSheet by remember { mutableStateOf(false) }
                    if (startableProjects.isNotEmpty() && !isHistoricalTimeline) {
                        ProjectBadge(
                            project = sessionProject,
                            onLongClick = { showMoveSheet = true },
                        )
                    } else {
                        sessionProject?.let { ProjectBadge(it) }
                    }
                    if (showMoveSheet) {
                        ProjectPickerSheet(
                            title = stringResource(R.string.chat_project_move_title),
                            projects = startableProjects,
                            selected = sessionProject,
                            allowDefault = false,
                            onSelect = { it?.let(onMoveSessionToProject) },
                            onDismiss = { showMoveSheet = false },
                        )
                    }
                }
            },
            providerUsage = {
                ProviderUsageChip(
                    accountUsage = accountUsage,
                    sessionUsage = sessionUsage,
                    onClick = onOpenProviderUsage,
                )
            },
        )

        ContextUsageChip(
            usedTokens = usedContextTokens,
            fullTokens = fullContextTokens,
            compressionCount = compressionCount,
            promptCacheMiss = sessionUsage?.promptCacheMiss,
            promptCacheWarmUntil = sessionUsage?.promptCacheWarmUntil,
            onClick = onOpenContextDetails,
        )
    }
}

internal fun resolveSessionProject(
    explicitProjectId: String?,
    sessionProjectId: String?,
    stagedProject: ProjectInfo?,
    allProjects: List<ProjectInfo>,
): ProjectInfo? =
    when (val explicit = explicitProjectId?.trim()) {
        "" -> {
            null
        }

        null -> {
            allProjects.firstOrNull { it.id == sessionProjectId } ?: stagedProject
        }

        else -> {
            allProjects.firstOrNull { it.id == explicit }
                ?: allProjects.firstOrNull { it.id == sessionProjectId }
                ?: stagedProject
        }
    }

@Preview(name = "Light warm cache", widthDp = 360)
@Preview(name = "Dark warm cache", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow large font", widthDp = 320, fontScale = 1.5f)
@Preview(name = "Arabic RTL", widthDp = 360, locale = "ar")
@Composable
private fun ChatMetadataStripPreview() {
    val liveWarmUntil = remember { System.currentTimeMillis() / 1000.0 + 270.0 }
    val sampleProject = ProjectInfo(id = "hm", name = "hermes-mobile", color = "#3B82F6")
    val sampleUsage =
        AccountUsageResponse(
            lines =
                listOf(
                    "Provider: anthropic",
                    "5-hour window: 82% remaining",
                    "Weekly: 70% remaining",
                ),
        )
    HermesControlTheme {
        Surface {
            Column {
                // Active session with warm cache (inline cache indicator hidden).
                ChatMetadataStrip(
                    hasConversation = true,
                    isHistoricalTimeline = false,
                    startableProjects = listOf(sampleProject),
                    allProjects = listOf(sampleProject),
                    stagedProject = null,
                    explicitProjectId = "hm",
                    sessionProjectId = "hm",
                    accountUsage = sampleUsage,
                    sessionUsage = UsageSnapshotResponse(promptCacheWarmUntil = liveWarmUntil),
                    usedContextTokens = 48_000L,
                    fullContextTokens = 200_000L,
                    compressionCount = 0,
                    onSelectStagedProject = {},
                    onMoveSessionToProject = {},
                    onOpenProviderUsage = {},
                    onOpenContextDetails = {},
                )
                // Draft session with picker + cold cache and 2 misses inline.
                ChatMetadataStrip(
                    hasConversation = false,
                    isHistoricalTimeline = false,
                    startableProjects = listOf(sampleProject),
                    allProjects = listOf(sampleProject),
                    stagedProject = sampleProject,
                    explicitProjectId = null,
                    sessionProjectId = null,
                    accountUsage = sampleUsage,
                    sessionUsage =
                        UsageSnapshotResponse(
                            promptCacheWarmUntil = 1_700_000_000.0,
                            promptCacheMiss =
                                PromptCacheMiss(
                                    scope = "main",
                                    observed = "miss",
                                    requests = 5,
                                    expected = 1,
                                    surprises = 2,
                                    recachedTokens = 0,
                                ),
                        ),
                    usedContextTokens = 148_000L,
                    fullContextTokens = 200_000L,
                    compressionCount = 1,
                    onSelectStagedProject = {},
                    onMoveSessionToProject = {},
                    onOpenProviderUsage = {},
                    onOpenContextDetails = {},
                )
            }
        }
    }
}
