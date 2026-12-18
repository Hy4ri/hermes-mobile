package com.m57.hermescontrol.ui.landing

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.profilelock.ProfileLockCard
import com.m57.hermescontrol.ui.chat.HermesMark
import com.m57.hermescontrol.ui.chat.phoneEntrance
import com.m57.hermescontrol.ui.common.AppLanguageMenu
import java.time.LocalTime
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@Composable
internal fun WelcomeArt(
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier.phoneEntrance(), horizontalAlignment = Alignment.CenterHorizontally) {
        HermesMark(Modifier.size(64.dp))
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
    }
}

/**
 * The empty thread: mark, greeting and a few starting points. A suggestion only drafts the text,
 * so nothing reaches Hermes until you press send.
 */
@Composable
internal fun ConversationGreeting(onSuggestion: ((String) -> Unit)? = null) {
    val greeting =
        when (LocalTime.now().hour) {
            in 5..11 -> R.string.phone_morning
            in 12..16 -> R.string.phone_afternoon
            else -> R.string.phone_evening
        }
    // Fills the screen when it fits and scrolls at large font sizes; chips stay at the bottom.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(Modifier.height(0.dp))
            WelcomeArt(stringResource(greeting))
            if (onSuggestion != null) {
                SuggestionChips(onSuggestion)
            } else {
                Spacer(Modifier.height(0.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SuggestionChips(onSuggestion: (String) -> Unit) {
    val suggestions = stringArrayResource(R.array.phone_suggestions)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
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
                        .heightIn(min = 40.dp)
                        .wrapContentHeight()
                        .padding(horizontal = 14.dp),
            )
        }
    }
}

@Composable
fun LandingScreen(
    onAuthLogin: () -> Unit,
    appLanguage: String,
    onAppLanguageChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onConnections: () -> Unit = {},
    locked: Boolean = false,
) {
    Box(modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!locked) {
                Box(Modifier.align(Alignment.End)) {
                    AppLanguageMenu(appLanguage = appLanguage, onAppLanguageChange = onAppLanguageChange) { open ->
                        TextButton(onClick = open) { Text(stringResource(R.string.settings_item_language)) }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            WelcomeArt(stringResource(R.string.phone_hermes))
            if (locked) {
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.profile_lock_landing_body),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(32.dp))
            if (locked) {
                ProfileLockCard(modifier = Modifier.fillMaxWidth())
            } else {
                Button(onClick = onAuthLogin, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.phone_sign_in), style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = onConnections, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text(stringResource(R.string.screen_connections))
                }
            }
        }
    }
}
