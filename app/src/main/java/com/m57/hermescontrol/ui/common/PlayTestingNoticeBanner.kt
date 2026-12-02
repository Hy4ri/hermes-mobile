package com.m57.hermescontrol.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Dismissible chat-screen banner in non-Play builds inviting users to opt into
 * the Google Play closed testing track.
 */
@Composable
fun PlayTestingNoticeBanner(
    onJoin: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Science,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            text = stringResource(R.string.play_testing_notice_text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onJoin) {
            Text(
                text = stringResource(R.string.play_testing_notice_action),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        TextButton(onClick = onDismiss) {
            Text(
                text = stringResource(R.string.action_dismiss),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Preview(name = "Light", showBackground = true, widthDp = 360)
@Composable
private fun PlayTestingNoticeBannerLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            PlayTestingNoticeBanner(onJoin = {}, onDismiss = {})
        }
    }
}

@Preview(name = "Dark", showBackground = true, widthDp = 360)
@Composable
private fun PlayTestingNoticeBannerDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            PlayTestingNoticeBanner(onJoin = {}, onDismiss = {})
        }
    }
}
