package com.m57.hermescontrol.ui.pet

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.local.InMemoryPetPreferencesStore
import com.m57.hermescontrol.theme.HermesControlTheme

@Composable
private fun ChatPetCompanionPreviewHarness(
    state: PetState = PetState.RUN,
    unread: Boolean = true,
) {
    HermesControlTheme {
        val info = remember { previewPetInfo() }
        val prefs = remember { InMemoryPetPreferencesStore() }
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                ) {
                    Text(
                        text = "Chat transcript area",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    ChatPetCompanion(
                        info = info,
                        state = state,
                        preferences = prefs,
                        unread = unread,
                        reduceMotion = true,
                        bubbleContent = { PetBubble(state = state) },
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = "Message composer",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Preview(name = "Companion Light", showBackground = true, widthDp = 390, heightDp = 640)
@Preview(
    name = "Companion Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "Companion Narrow 320dp", showBackground = true, widthDp = 320, heightDp = 560)
@Preview(name = "Companion Large Font", showBackground = true, widthDp = 390, heightDp = 640, fontScale = 1.5f)
@Preview(name = "Companion RTL Arabic", showBackground = true, widthDp = 390, heightDp = 640, locale = "ar")
@Composable
private fun ChatPetCompanionPreview() {
    ChatPetCompanionPreviewHarness()
}

@Preview(name = "PetBubble States Light", showBackground = true)
@Preview(name = "PetBubble States Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "PetBubble States Large Font", showBackground = true, fontScale = 1.5f)
@Preview(name = "PetBubble States Arabic", showBackground = true, locale = "ar")
@Composable
private fun PetBubblePreview() {
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.padding(12.dp)) {
                listOf(PetState.RUN, PetState.REVIEW, PetState.WAITING, PetState.WAVE, PetState.FAILED).forEach { st ->
                    Box(modifier = Modifier.padding(vertical = 4.dp)) {
                        PetBubble(state = st)
                    }
                }
            }
        }
    }
}
