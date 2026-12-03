package com.m57.hermescontrol.ui.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.theme.HermesControlTheme

internal fun httpGatewayRequiringConfirmation(rawUrl: String): ServerEndpoint? =
    if (BuildConfig.PLAY_DISTRIBUTION) {
        runCatching { ServerEndpoint.parseForBuild(rawUrl) }.getOrNull()?.takeIf { it.isOffDeviceHttp }
    } else {
        null
    }

/** Approve only the displayed gateway. Changing the draft URL discards the pending action and approval. */
@Composable
internal fun rememberHttpGatewayConfirmation(rawUrl: String): (() -> Unit) -> Unit {
    val gateway = remember(rawUrl) { httpGatewayRequiringConfirmation(rawUrl) }
    var confirmed by remember(rawUrl) { mutableStateOf(false) }
    var pending by remember(rawUrl) { mutableStateOf<(() -> Unit)?>(null) }

    val action = pending
    if (gateway != null && action != null) {
        HttpGatewayConfirmationDialog(
            url = gateway.baseUrl.toString(),
            onConfirm = {
                confirmed = true
                pending = null
                action()
            },
            onDismiss = { pending = null },
        )
    }

    return { proceed ->
        if (gateway != null && !confirmed) {
            pending = proceed
        } else {
            proceed()
        }
    }
}

@Composable
private fun HttpGatewayConfirmationDialog(
    url: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.connect_http_confirm_title)) },
        text = { Text(stringResource(R.string.connect_http_confirm_body, url)) },
        confirmButton = {
            ExpressiveTextButton(onClick = onConfirm) {
                Text(stringResource(R.string.connect_http_confirm_action))
            }
        },
        dismissButton = {
            ExpressiveTextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Preview(widthDp = 360, heightDp = 640)
@Composable
private fun HttpGatewayConfirmationPreview() {
    HermesControlTheme {
        HttpGatewayConfirmationDialog(
            url = "http://192.168.1.10:9119/",
            onConfirm = {},
            onDismiss = {},
        )
    }
}
