@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat

import android.animation.ValueAnimator
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.SettingsConnection
import com.m57.hermescontrol.SettingsSecurity
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.LocalHermesStatusColors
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
) {
    Box(Modifier.fillMaxWidth().padding(end = 12.dp), contentAlignment = Alignment.Center) {
        HeaderButton(
            icon = Icons.Outlined.Search,
            label = stringResource(R.string.chat_action_search),
            onClick = onSearch,
            modifier = Modifier.align(Alignment.CenterStart).testTag("phone_search"),
        )
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onSettings)
                .testTag("phone_settings"),
            contentAlignment = Alignment.Center,
        ) {
            HermesMark(Modifier.size(34.dp), stringResource(R.string.screen_settings))
        }
        if (onVoice != null) {
            HeaderButton(
                icon = Icons.Outlined.Mic,
                label = stringResource(R.string.voice_live_start_call),
                onClick = onVoice,
                modifier = Modifier.align(Alignment.CenterEnd).testTag("phone_voice"),
            )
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

private const val MARK_GRID = 48f * 0.86f
private val MARK_RINGS = listOf(0f to 1, 6f to 6, 12f to 12, 17f to 18)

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
    if (!ValueAnimator.areAnimatorsEnabled()) return this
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
private fun SettingsIdentity(status: ConnectionStatus) {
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
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HermesMark(Modifier.size(48.dp))
        Column {
            Text(stringResource(R.string.phone_hermes), style = MaterialTheme.typography.titleLarge)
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
            item { SettingsIdentity(connectionStatus) }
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
    messages: List<ChatMessage>,
    writing: Boolean,
    onClick: () -> Unit,
    expanded: Boolean,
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
    Row(
        Modifier
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp)
            .testTag("phone_activity"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PulseDot()
        Spacer(Modifier.width(8.dp))
        Crossfade(label, animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "activity") {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            stringResource(R.string.phone_activity),
            Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                items(tools) { FullBleedToolRow(it) }
                if (running == null) item { Text(label, Modifier.padding(16.dp)) }
            }
        }
    }
}

/** The live dot on the status line. It fades rather than moves, and stays still with animations off. */
@Composable
private fun PulseDot() {
    if (!ValueAnimator.areAnimatorsEnabled()) {
        Spacer(Modifier.size(8.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
        return
    }
    val pulse = rememberInfiniteTransition(label = "phone_activity_pulse")
    val alpha by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 600), RepeatMode.Reverse),
        label = "phone_activity_alpha",
    )
    Box(
        Modifier
            .size(8.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(MaterialTheme.colorScheme.onSurface, CircleShape),
    )
}
