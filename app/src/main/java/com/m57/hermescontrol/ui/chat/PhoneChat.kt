@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat

import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.SettingsConnection
import com.m57.hermescontrol.SettingsSecurity
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.MessengerTheme
import com.m57.hermescontrol.ui.chat.fullbleed.FullBleedToolRow
import com.m57.hermescontrol.ui.chat.fullbleed.isHiddenTool
import com.m57.hermescontrol.ui.chat.fullbleed.toolStatusLabelRes
import com.m57.hermescontrol.ui.common.HermesTooltip
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

@Composable
internal fun PhoneHeader(
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onVoice: (() -> Unit)? = null,
    bot: PhoneBot,
    onBack: (() -> Unit)?,
    mascotState: MascotState = MascotState.Still,
) {
    Row(
        Modifier.fillMaxWidth().padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            HeaderButton(
                Icons.AutoMirrored.Outlined.ArrowBack,
                stringResource(R.string.phone_bots_back),
                onBack,
                Modifier.testTag("phone_back"),
            )
        }
        BotPortrait(bot, 34.dp, mascotState)
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        ) {
            Text(
                bot.name,
                Modifier
                    .clearAndSetSemantics {}
                    .testTag("phone_bot_name_header"),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            HeaderStatusLine(mascotState)
        }
        HeaderButton(
            Icons.Outlined.Search,
            stringResource(R.string.chat_action_search),
            onSearch,
            Modifier.testTag("phone_search"),
        )
        if (onVoice != null) {
            HeaderButton(
                Icons.Outlined.Mic,
                stringResource(R.string.voice_live_start_call),
                onVoice,
                Modifier.testTag("phone_voice"),
            )
        }
        SettingsMarkButton(
            label = stringResource(R.string.screen_settings),
            onClick = onSettings,
        )
    }
}

/**
 * A quiet status line under the bot's name while it works, listens or is offline. It stays hidden
 * while the bot idles so the header reads as a clean name row, and it fades and grows in when a
 * state arrives. The text lingers through the exit so the animation never shows an empty gap.
 */
@Composable
private fun HeaderStatusLine(mascotState: MascotState) {
    val label =
        when (mascotState) {
            MascotState.Working -> stringResource(R.string.phone_chat_status_working)
            MascotState.Listening -> stringResource(R.string.phone_chat_status_listening)
            MascotState.Offline -> stringResource(R.string.phone_chat_status_offline)
            else -> null
        }
    if (!ValueAnimator.areAnimatorsEnabled()) {
        label?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        return
    }
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = label,
        transitionSpec = { (fadeIn(effects) togetherWith fadeOut(effects)).using(SizeTransform(clip = false)) },
        label = "header_status",
    ) { current ->
        current?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The settings affordance: the dotted Hermes mark inside the same soft circle as the other header
 * buttons, so it reads as one more control rather than a stray logo. Tapping it still opens
 * settings, matching "tap the Hermes mark".
 */
@Composable
private fun SettingsMarkButton(
    label: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .testTag("phone_settings"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            HermesMark(Modifier.size(24.dp), label)
        }
    }
}

/** A 40dp soft circle inside a 48dp touch target, as in the design study's header. */
@Composable
private fun HeaderButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The Hermes mark: a dotted sphere, drawn rather than shipped as an image so it follows the ink
 * colour in light and dark. Geometry matches the `grain` mark in design/src/art.js (48 unit grid).
 */
@Composable
internal fun HermesMark(
    modifier: Modifier,
    label: String? = null,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val described = if (label == null) Modifier else Modifier.semantics { contentDescription = label }
    Canvas(modifier.then(described)) {
        val unit = size.minDimension / MARK_GRID
        MARK_RINGS.forEach { (radius, count) ->
            // Alternate rings are rotated so the dots interlock instead of lining up in spokes.
            val turn = if (radius == 6f || radius == 17f) 0.3f else 0f
            repeat(count) { k ->
                val angle = k.toFloat() / count * 2f * PI.toFloat() + turn
                drawCircle(
                    color = ink,
                    radius = (2.6f - radius / 11f) * unit,
                    center = Offset(center.x + radius * unit * cos(angle), center.y + radius * unit * sin(angle)),
                )
            }
        }
    }
}

internal const val MARK_GRID = 48f * 0.86f
internal val MARK_RINGS = listOf(0f to 1, 6f to 6, 12f to 12, 17f to 18)

@Composable
private fun OptionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun Modifier.phoneEntrance(step: Int = 0): Modifier {
    // Previews capture one frame, so they show the settled layout instead of the first faded frame.
    if (!ValueAnimator.areAnimatorsEnabled() || LocalInspectionMode.current) return this
    val progress = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    LaunchedEffect(progress) {
        delay(step * 35L)
        progress.animateTo(1f, spec)
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = 10.dp.toPx() * (1f - progress.value)
    }
}

@Composable
private fun SettingsGroup(
    step: Int,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.phoneEntrance(step),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())) { content() }
    }
}

@Composable
private fun SettingsIdentity(
    status: ConnectionStatus,
    botName: String,
    cat: Int,
) {
    val label =
        when (status) {
            ConnectionStatus.CONNECTED -> R.string.phone_connected
            ConnectionStatus.CONNECTING -> R.string.chat_status_connecting
            ConnectionStatus.RECONNECTING -> R.string.chat_status_reconnecting
            ConnectionStatus.DISCONNECTED -> R.string.chat_status_disconnected
            ConnectionStatus.NO_NETWORK -> R.string.chat_status_no_network
            ConnectionStatus.AUTH_EXPIRED -> R.string.chat_status_auth_expired
        }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val dot = if (status == ConnectionStatus.CONNECTED) LocalHermesStatusColors.current.success else quiet
    val mascotState = if (status == ConnectionStatus.CONNECTED) MascotState.Idle else MascotState.Offline
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PhoneMascot(cat, botName, mascotState, Modifier.size(52.dp))
        Column {
            Text(botName, style = MaterialTheme.typography.titleLarge)
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spacer(Modifier.size(8.dp).background(dot, CircleShape))
                Text(stringResource(label), color = quiet, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhoneSettings(
    locked: Boolean,
    connectionStatus: ConnectionStatus,
    onDismiss: () -> Unit,
    onScreen: () -> Unit,
    onDraftInstructions: (String) -> Unit,
    botName: String = stringResource(R.string.phone_hermes),
    botCat: Int = HERMES_CAT,
) {
    val context = LocalContext.current
    var showHelp by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.screen_settings),
                        modifier = Modifier.padding(horizontal = 52.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val closeLabel = stringResource(R.string.phone_close)
                    Box(Modifier.align(Alignment.CenterEnd)) {
                        HermesTooltip(closeLabel) {
                            IconButton(
                                onClick = onDismiss,
                                modifier =
                                    Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow, CircleShape),
                            ) {
                                Icon(Icons.Outlined.Close, closeLabel)
                            }
                        }
                    }
                }
            }
            item { SettingsIdentity(connectionStatus, botName, botCat) }
            item {
                SettingsGroup(step = 1) {
                    if (!locked) {
                        OptionRow(Icons.Outlined.CloudQueue, stringResource(R.string.phone_server)) {
                            onDismiss()
                            NavigationController.navigateTo(SettingsConnection)
                        }
                        HorizontalDivider(Modifier.padding(start = 54.dp), thickness = Dp.Hairline)
                    }
                    OptionRow(Icons.Outlined.Lock, stringResource(R.string.settings_sec_security)) {
                        onDismiss()
                        NavigationController.navigateTo(SettingsSecurity)
                    }
                }
            }
            item {
                SettingsGroup(step = 2) {
                    OptionRow(Icons.Outlined.Notifications, stringResource(R.string.phone_alerts)) {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }
                }
            }
            item {
                SettingsGroup(step = 3) {
                    OptionRow(Icons.Outlined.DesktopWindows, stringResource(R.string.phone_screen), onScreen)
                    HorizontalDivider(Modifier.padding(start = 54.dp), thickness = Dp.Hairline)
                    OptionRow(Icons.Outlined.AutoAwesome, stringResource(R.string.phone_card_instructions)) {
                        showHelp = !showHelp
                    }
                    if (showHelp) {
                        Text(
                            stringResource(R.string.phone_card_help),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 18.dp),
                        )
                        Button(
                            onClick = {
                                val instructions =
                                    context.resources
                                        .openRawResource(R.raw.phone_ui)
                                        .bufferedReader()
                                        .use { it.readText() }
                                onDraftInstructions(instructions)
                            },
                            modifier = Modifier.padding(16.dp).fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.phone_card_add)) }
                    }
                }
            }
            item {
                Text(
                    stringResource(R.string.phone_version, BuildConfig.VERSION_NAME),
                    modifier = Modifier.padding(bottom = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhoneActivity(
    bot: PhoneBot,
    mascotState: MascotState,
    messages: List<ChatMessage>,
    writing: Boolean,
    onClick: () -> Unit,
    expanded: Boolean,
    working: Boolean = true,
    onScreen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tools =
        remember(messages) {
            messages.takeLastWhile { !it.isUserTurnBoundary() }.filter {
                it.role == MessageRole.TOOL &&
                    !it.isHiddenTool()
            }
        }
    val running = tools.lastOrNull { it.isToolRunning }
    val label =
        stringResource(
            when {
                running != null -> toolStatusLabelRes(running.toolName)
                writing -> R.string.phone_writing
                else -> R.string.phone_working
            },
        )
    if (working) {
        Row(
            Modifier
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = 48.dp)
                .padding(horizontal = 20.dp)
                .testTag("phone_activity"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotPortrait(bot, 24.dp, mascotState)
            Spacer(Modifier.width(8.dp))
            Crossfade(label, animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "activity") {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                stringResource(R.string.phone_activity),
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (expanded) {
        ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background) {
            LazyColumn(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                item {
                    Text(
                        stringResource(R.string.phone_activity),
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                item { OptionRow(Icons.Outlined.DesktopWindows, stringResource(R.string.phone_screen), onScreen) }
                items(tools, key = { it.id }) { FullBleedToolRow(it) }
                if (working && running == null) item { Text(label, Modifier.padding(16.dp)) }
            }
        }
    }
}

@Preview(name = "Header light", widthDp = 400, heightDp = 200)
@Preview(name = "Header dark", widthDp = 400, heightDp = 200, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(
    name = "Header large text",
    widthDp = 320,
    heightDp = 200,
    fontScale = 1.6f,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PhoneHeaderPreview() {
    MessengerTheme {
        Surface {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                val bot = PhoneBot(ProfileInfo("default"), "Hermes")
                PhoneHeader({}, {}, {}, bot, {}, MascotState.Idle)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = Dp.Hairline)
                PhoneHeader({}, {}, {}, bot, {}, MascotState.Working)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = Dp.Hairline)
                PhoneHeader({}, {}, {}, bot, {}, MascotState.Offline)
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = Dp.Hairline)
                PhoneHeader({}, {}, null, bot, null, MascotState.Listening)
            }
        }
    }
}
