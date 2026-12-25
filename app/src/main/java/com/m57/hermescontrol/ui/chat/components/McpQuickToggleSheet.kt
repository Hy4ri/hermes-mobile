package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.McpServer
import com.m57.hermescontrol.data.model.Toolset
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.ExpressiveSwitch

/**
 * Quick toolset/MCP toggle sheet opened from the chat overflow menu.
 * Toggles are profile-wide (not per-session) and optimistic with rollback.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun McpQuickToggleSheet(
    toolsets: List<Toolset>,
    mcpServers: List<McpServer>,
    isLoading: Boolean,
    errorMessage: String?,
    onToggleToolset: (Toolset) -> Unit,
    onToggleMcpServer: (McpServer) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        McpQuickToggleContent(
            toolsets = toolsets,
            mcpServers = mcpServers,
            isLoading = isLoading,
            errorMessage = errorMessage,
            onToggleToolset = onToggleToolset,
            onToggleMcpServer = onToggleMcpServer,
        )
    }
}

@Composable
internal fun McpQuickToggleContent(
    toolsets: List<Toolset>,
    mcpServers: List<McpServer>,
    isLoading: Boolean,
    errorMessage: String?,
    onToggleToolset: (Toolset) -> Unit,
    onToggleMcpServer: (McpServer) -> Unit,
) {
    val spacing = LocalSpacing.current
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = spacing.lg)
                .testTag("mcp_quick_toggle_sheet"),
    ) {
        Text(
            text = stringResource(R.string.chat_menu_mcp_toolsets),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
        )

        when {
            isLoading -> {
                Text(
                    text = stringResource(R.string.chat_mcp_toggle_loading),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
                )
            }

            else -> {
                errorMessage?.let { message ->
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
                    )
                }

                if (errorMessage == null && toolsets.isEmpty() && mcpServers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_mcp_toggle_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
                    )
                } else {
                    if (toolsets.isNotEmpty()) {
                        McpSectionHeader(stringResource(R.string.screen_toolsets))
                        toolsets.forEach { toolset ->
                            McpToggleRow(
                                title = toolset.label ?: toolset.name,
                                checked = toolset.enabled,
                                enabled = toolset.available != false,
                                testTag = "mcp_toggle_toolset_" + toolset.name,
                                onToggle = { onToggleToolset(toolset) },
                            )
                        }
                    }

                    if (mcpServers.isNotEmpty()) {
                        if (toolsets.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = spacing.xs))
                        }
                        McpSectionHeader(stringResource(R.string.screen_mcp_servers))
                        mcpServers.forEach { server ->
                            McpToggleRow(
                                title = server.name,
                                checked = server.enabled,
                                enabled = !server.isPluginOwned,
                                testTag = "mcp_toggle_server_" + server.name,
                                onToggle = { onToggleMcpServer(server) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpSectionHeader(title: String) {
    val spacing = LocalSpacing.current
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = spacing.md, vertical = spacing.sm),
    )
}

@Composable
private fun McpToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onToggle: () -> Unit,
) {
    ListItem(
        trailingContent = {
            ExpressiveSwitch(
                checked = checked,
                onCheckedChange = { onToggle() },
                enabled = enabled,
            )
        },
        modifier =
            Modifier
                .clickable(enabled = enabled, onClick = onToggle)
                .testTag(testTag),
    ) {
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun McpQuickTogglePreview() {
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            McpQuickToggleContent(
                toolsets =
                    listOf(
                        Toolset(name = "web", label = "Web", enabled = true),
                        Toolset(name = "filesystem", label = "Filesystem", enabled = false),
                    ),
                mcpServers =
                    listOf(
                        McpServer(name = "github", enabled = true),
                        McpServer(name = "notion", enabled = false),
                    ),
                isLoading = false,
                errorMessage = null,
                onToggleToolset = {},
                onToggleMcpServer = {},
            )
        }
    }
}
