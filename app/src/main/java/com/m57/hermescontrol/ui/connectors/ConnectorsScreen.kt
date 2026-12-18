package com.m57.hermescontrol.ui.connectors

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.mcp.McpServersBody
import com.m57.hermescontrol.ui.mcp.McpServersViewModel

enum class ConnectorsTab { HOSTED, MCP }

/** Combined body for hosted app connectors and local MCP servers. */
@Composable
fun ConnectorsBody(
    tab: ConnectorsTab,
    onSelectTab: (ConnectorsTab) -> Unit,
    accountsViewModel: AccountConnectorsViewModel,
    mcpViewModel: McpServersViewModel,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        ExpressiveChoiceRow(
            options =
                listOf(
                    stringResource(R.string.connectors_tab_hosted),
                    stringResource(R.string.connectors_tab_mcp),
                ),
            selectedIndex = if (tab == ConnectorsTab.HOSTED) 0 else 1,
            onSelect = { index ->
                onSelectTab(if (index == 0) ConnectorsTab.HOSTED else ConnectorsTab.MCP)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        when (tab) {
            ConnectorsTab.HOSTED -> {
                AccountConnectorsBody(accountsViewModel, Modifier.fillMaxSize())
            }

            ConnectorsTab.MCP -> {
                McpServersBody(mcpViewModel, Modifier.fillMaxSize())
            }
        }
    }
}
