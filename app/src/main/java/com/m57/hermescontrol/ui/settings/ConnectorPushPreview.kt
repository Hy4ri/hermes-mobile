package com.m57.hermescontrol.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.notification.push.ConnectorAvailability
import com.m57.hermescontrol.notification.push.ConnectorPushUiStatus
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.settings.components.ConnectorPushSection
import com.m57.hermescontrol.ui.settings.components.SettingsGroupHeader

@Preview(name = "Light Paired", widthDp = 360, heightDp = 520)
@Preview(name = "Dark Paired", widthDp = 360, heightDp = 520, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow Large Text", widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Preview(name = "RTL Paired", widthDp = 360, heightDp = 520, locale = "ar")
@Composable
private fun ConnectorPushPairedPreview() {
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_push_connector))
                ConnectorPushSection(
                    profileName = "default",
                    status =
                        ConnectorPushUiStatus(
                            availability = ConnectorAvailability.AVAILABLE,
                            pluginVersion = "2.0.2",
                            serverPaired = true,
                            localPaired = true,
                            relayUrl = "https://push.example.com",
                            distributorInstalled = true,
                            distributorName = "io.heckel.ntfy",
                            endpointRegistered = true,
                        ),
                    relayUrlInput = "https://push.example.com",
                    onRelayUrlInputChange = {},
                    onPair = {},
                    onUnpair = {},
                    onRefresh = {},
                )
            }
        }
    }
}

@Preview(name = "Not Installed", widthDp = 360, heightDp = 300)
@Composable
private fun ConnectorPushNotInstalledPreview() {
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroupHeader(title = stringResource(R.string.settings_notifications_group_push_connector))
                ConnectorPushSection(
                    profileName = "work",
                    status = ConnectorPushUiStatus(availability = ConnectorAvailability.NOT_INSTALLED),
                    relayUrlInput = "",
                    onRelayUrlInputChange = {},
                    onPair = {},
                    onUnpair = {},
                    onRefresh = {},
                )
            }
        }
    }
}
