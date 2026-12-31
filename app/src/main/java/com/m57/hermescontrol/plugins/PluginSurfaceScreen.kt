package com.m57.hermescontrol.plugins

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.ExpressiveIconButton

/**
 * Full-screen destination hosting a desktop plugin route/pane/settings page (`ROUTES_AREA`,
 * `PANES_AREA`, `SETTINGS_PLUGINS_AREA`) or a legacy dashboard plugin tab.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginSurfaceScreen(
    surfaceKind: String,
    surfaceId: String,
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snapshot by PluginHostRuntime.snapshot.collectAsState()
    val spec =
        if (surfaceKind == "legacy") {
            val tab =
                snapshot.legacyDashboardTabs.firstOrNull { it.pluginName == surfaceId }
                    ?: LegacyDashboardTab(pluginName = surfaceId, label = title)
            PluginSurfaceMountSpec.LegacyDashboard(tab = tab)
        } else {
            val pluginId = surfaceId.substringBefore(':').takeIf { it.isNotBlank() && surfaceId.contains(':') }
            val matchedRoute = snapshot.routes.firstOrNull { it.id == surfaceId || it.path == surfaceId }
            PluginSurfaceMountSpec.ContributionSurface(
                contributionId = matchedRoute?.id ?: surfaceId,
                path = matchedRoute?.path,
                pluginId = pluginId,
            )
        }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title.ifBlank { surfaceId },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    ExpressiveIconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.content_desc_back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            PluginSurfaceWebView(
                spec = spec,
                autoHeight = false,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
