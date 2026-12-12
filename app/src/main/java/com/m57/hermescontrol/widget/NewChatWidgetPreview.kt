package com.m57.hermescontrol.widget

import android.content.res.Configuration
import android.view.LayoutInflater
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.viewinterop.AndroidView
import com.m57.hermescontrol.R

@Preview(widthDp = 144, heightDp = 56)
@Preview(widthDp = 144, heightDp = 56, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NewChatReadyPreview() {
    NewChatWidgetLayoutPreview(R.string.widget_new_chat_title)
}

@Preview(widthDp = 110, heightDp = 56, fontScale = 1.5f, locale = "ar")
@Composable
private fun NewChatRecoveryPreview() {
    NewChatWidgetLayoutPreview(R.string.widget_new_chat_choose)
}

@Composable
private fun NewChatWidgetLayoutPreview(
    @StringRes label: Int,
) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.widget_new_chat, null) as TextView).apply { setText(label) }
        },
    )
}
