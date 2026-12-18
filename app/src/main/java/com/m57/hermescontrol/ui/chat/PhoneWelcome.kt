package com.m57.hermescontrol.ui.chat

import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.theme.MessengerTheme

/**
 * The empty conversation for a bot with no messages yet: a large idle cat, a "Hi, I'm <name>"
 * greeting, and a few suggestions that only draft text — nothing reaches Hermes until the user
 * presses send. Fills the screen when it fits and scrolls at large font sizes; suggestions stay
 * grouped under the greeting rather than pinned to the bottom.
 */
@Composable
internal fun PhoneWelcome(
    bot: PhoneBot,
    onSuggestion: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            PhoneMascot(
                cat = bot.cat,
                name = bot.name,
                state = MascotState.Idle,
                modifier = Modifier.size(112.dp).phoneEntrance(),
            )
            Spacer(Modifier.height(22.dp))
            Text(
                stringResource(R.string.phone_chat_welcome_greeting, bot.name),
                Modifier.phoneEntrance(1),
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            WelcomeSuggestions(onSuggestion)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WelcomeSuggestions(onSuggestion: (String) -> Unit) {
    val suggestions = stringArrayResource(R.array.phone_suggestions)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        suggestions.forEachIndexed { index, suggestion ->
            Text(
                suggestion,
                style = MaterialTheme.typography.bodyMedium,
                modifier =
                    Modifier
                        .phoneEntrance(step = index + 2)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .clickable(role = Role.Button) { onSuggestion(suggestion) }
                        .heightIn(min = 48.dp)
                        .wrapContentHeight()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Preview(name = "Welcome light", widthDp = 360, heightDp = 720)
@Preview(name = "Welcome dark", widthDp = 360, heightDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Welcome large text", widthDp = 320, heightDp = 640, fontScale = 1.6f)
@Composable
private fun PhoneWelcomePreview() {
    MessengerTheme {
        Surface {
            PhoneWelcome(
                bot = PhoneBot(ProfileInfo("default"), "Hermes"),
                onSuggestion = {},
            )
        }
    }
}
