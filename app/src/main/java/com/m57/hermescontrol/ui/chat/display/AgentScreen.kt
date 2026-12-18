@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.m57.hermescontrol.ui.chat.display

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.Dialog
import com.m57.hermescontrol.data.display.AgentDisplay
import com.m57.hermescontrol.data.display.ScreenMode
import com.m57.hermescontrol.data.display.keyPress
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.common.HermesTooltip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

internal val LocalOpenScreen = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun AgentScreen(onDismiss: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var start by remember { mutableStateOf(false) }
    key(attempt) {
        val display = remember { AgentDisplay() }
        val context = LocalContext.current
        val view = remember { ScreenView(context, display::input) }
        val scope = rememberCoroutineScope()
        var mode by remember { mutableStateOf(ScreenMode.CONNECTING) }
        var busy by remember { mutableStateOf(false) }
        var loaded by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf(false) }
        val controlling = mode == ScreenMode.CONTROL
        val live = controlling || mode == ScreenMode.WATCHING || mode == ScreenMode.OTHER_VIEWER
        val close: () -> Unit = {
            when {
                busy -> Unit
                controlling -> confirm = true
                else -> onDismiss()
            }
        }

        fun lost() {
            view.control = false
            display.close()
            mode = ScreenMode.LOST
            confirm = false
        }

        fun change(take: Boolean) {
            if (busy) return
            busy = true
            view.control = false
            scope.launch {
                try {
                    mode = display.changeControl(take)
                    if (!take && mode == ScreenMode.WATCHING) onDismiss()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    lost()
                } finally {
                    busy = false
                }
            }
        }
        DisposableEffect(display) {
            onDispose {
                view.control = false
                display.close()
            }
        }
        LaunchedEffect(display) {
            try {
                mode = display.attach(start)
                if (mode != ScreenMode.STOPPED && mode != ScreenMode.UNAVAILABLE) {
                    display.stream { w, h, pixels ->
                        view.present(w, h, pixels)
                        loaded = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (mode == ScreenMode.CONNECTING) mode = ScreenMode.UNAVAILABLE else lost()
            }
        }
        LaunchedEffect(live) {
            if (!live) return@LaunchedEffect
            try {
                while (isActive) {
                    delay(2000)
                    if (!busy) mode = display.refresh()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                lost()
            }
        }
        LaunchedEffect(live, loaded) {
            if (live && !loaded) {
                delay(15_000)
                if (!loaded) lost()
            }
        }
        Dialog(
            onDismissRequest = close,
            properties =
                DialogProperties(
                    usePlatformDefaultWidth = false,
                    securePolicy = SecureFlagPolicy.SecureOn,
                    dismissOnClickOutside = false,
                    decorFitsSystemWindows = false,
                ),
        ) {
            Surface(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.systemBarsPadding().imePadding()) {
                    var expanded by remember { mutableStateOf(false) }
                    val compact = maxHeight < 480.dp
                    val ready = live && loaded && mode != ScreenMode.OTHER_VIEWER
                    val focus = expanded && ready
                    val colors = MaterialTheme.colorScheme
                    val motion = MaterialTheme.motionScheme
                    val inset by animateDpAsState(
                        if (focus) 4.dp else 16.dp,
                        motion.defaultSpatialSpec(),
                        label = "screenInset",
                    )
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = inset, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ScreenHeader(mode, ready, busy, focus, close) { expanded = !expanded }
                        Surface(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            shape = RoundedCornerShape(28.dp),
                            color = colors.surfaceContainer,
                            border = BorderStroke(1.dp, colors.outlineVariant),
                        ) {
                            Column {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .background(colors.surfaceContainerLow)
                                        .heightIn(min = 40.dp)
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                ) {
                                    Icon(
                                        Icons.Outlined.Lock,
                                        null,
                                        Modifier.size(14.dp),
                                        tint = colors.onSurfaceVariant,
                                    )
                                    Text(
                                        display.host.ifBlank { stringResource(R.string.phone_screen) },
                                        Modifier.weight(1f, fill = false),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.onSurfaceVariant,
                                    )
                                    if (controlling) {
                                        TextButton(
                                            onClick = { display.input(keyPress(0xff09)) },
                                            enabled = ready && !busy,
                                        ) {
                                            Text(stringResource(R.string.phone_tab))
                                        }
                                    }
                                }
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    ScreenContent(view, mode, live, loaded, busy)
                                }
                            }
                        }
                        when {
                            live -> {
                                AnimatedVisibility(
                                    visible = !focus && (!compact || !controlling),
                                    enter =
                                        fadeIn(motion.fastEffectsSpec()) + expandVertically(motion.fastSpatialSpec()),
                                    exit =
                                        fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.fastSpatialSpec()),
                                ) {
                                    ModePicker(controlling, loaded && !busy && !focus) { confirm = true }
                                }
                                AnimatedVisibility(
                                    visible = controlling && !focus,
                                    enter =
                                        fadeIn(motion.fastEffectsSpec()) + expandVertically(motion.fastSpatialSpec()),
                                    exit =
                                        fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.fastSpatialSpec()),
                                ) {
                                    Button(
                                        onClick = { change(false) },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                        shape = CircleShape,
                                        enabled = controlling && !busy && !focus,
                                    ) {
                                        Text(stringResource(R.string.phone_hand_back))
                                    }
                                }
                            }

                            !live && mode != ScreenMode.CONNECTING -> {
                                Button(onClick = {
                                    start = mode == ScreenMode.STOPPED
                                    attempt++
                                }) {
                                    val label =
                                        if (mode ==
                                            ScreenMode.STOPPED
                                        ) {
                                            R.string.phone_start
                                        } else {
                                            R.string.phone_retry
                                        }
                                    Text(stringResource(label))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (confirm && live) {
            AlertDialog(
                onDismissRequest = { confirm = false },
                title = {
                    Text(
                        stringResource(if (controlling) R.string.phone_hand_back else R.string.phone_take_over),
                    )
                },
                text = {
                    val message =
                        when (mode) {
                            ScreenMode.CONTROL -> R.string.phone_return_notice
                            ScreenMode.OTHER_VIEWER -> R.string.phone_reclaim_notice
                            else -> R.string.phone_take_notice
                        }
                    Text(stringResource(message))
                },
                confirmButton = {
                    Button(onClick = {
                        confirm = false
                        change(!controlling)
                    }) {
                        Text(stringResource(if (controlling) R.string.phone_hand_back else R.string.phone_take_over))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.phone_cancel)) }
                },
            )
        }
    }
}

@Composable
private fun ScreenHeader(
    mode: ScreenMode,
    ready: Boolean,
    busy: Boolean,
    expanded: Boolean,
    close: () -> Unit,
    toggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val buttons = IconButtonDefaults.iconButtonColors(containerColor = colors.surfaceContainerLow)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val closeLabel = stringResource(R.string.phone_close)
        HermesTooltip(closeLabel) {
            IconButton(onClick = close, enabled = !busy, colors = buttons, shape = CircleShape) {
                Icon(Icons.Outlined.KeyboardArrowDown, closeLabel)
            }
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.phone_display_title), style = MaterialTheme.typography.titleMedium)
            if (mode == ScreenMode.CONNECTING || mode == ScreenMode.WATCHING || mode == ScreenMode.CONTROL) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    val dot = if (ready) LocalHermesStatusColors.current.success else colors.outline
                    val pulse =
                        if (ready && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                            rememberInfiniteTransition(label = "live").animateFloat(
                                initialValue = 1f,
                                targetValue = 0.55f,
                                animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
                                label = "liveDot",
                            )
                        } else {
                            null
                        }
                    Box(Modifier.size(7.dp).graphicsLayer { alpha = pulse?.value ?: 1f }.background(dot, CircleShape))
                    val label =
                        when {
                            !ready -> R.string.phone_display_connecting
                            else -> R.string.phone_display_live
                        }
                    Text(
                        stringResource(label),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (ready) {
            val toggleLabel =
                stringResource(if (expanded) R.string.phone_display_restore else R.string.phone_display_expand)
            HermesTooltip(toggleLabel) {
                IconButton(onClick = toggle, colors = buttons, shape = CircleShape) {
                    Icon(if (expanded) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen, toggleLabel)
                }
            }
        } else {
            Box(Modifier.size(48.dp))
        }
    }
}

@Composable
private fun ScreenContent(
    view: ScreenView,
    mode: ScreenMode,
    live: Boolean,
    loaded: Boolean,
    busy: Boolean,
) {
    val controlling = mode == ScreenMode.CONTROL
    val motion = MaterialTheme.motionScheme
    val reveal by animateFloatAsState(if (loaded) 1f else 0f, motion.defaultEffectsSpec(), label = "screenStream")
    if (live && mode != ScreenMode.OTHER_VIEWER) {
        AndroidView(
            factory = { view },
            modifier =
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = reveal
                    scaleX = 0.98f + reveal * 0.02f
                    scaleY = scaleX
                },
        ) {
            it.control = controlling && !busy && loaded
        }
    }
    if (mode == ScreenMode.CONNECTING || (live && !loaded && mode != ScreenMode.OTHER_VIEWER)) {
        CircularProgressIndicator()
    }
    val hint =
        when (mode) {
            ScreenMode.STOPPED -> R.string.phone_stopped
            ScreenMode.UNAVAILABLE -> R.string.phone_unavailable
            ScreenMode.LOST -> R.string.phone_lost
            ScreenMode.OTHER_VIEWER -> R.string.phone_occupied
            else -> null
        }
    if (hint != null) {
        Text(stringResource(hint), Modifier.padding(16.dp), textAlign = TextAlign.Center)
    }
    val canType = controlling && loaded && !busy
    AnimatedVisibility(
        visible = canType,
        enter = fadeIn(motion.fastEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
    ) {
        Box(Modifier.fillMaxSize().padding(bottom = 8.dp), contentAlignment = Alignment.BottomCenter) {
            Surface(
                onClick = view::showKeyboard,
                enabled = canType,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Outlined.Keyboard, stringResource(R.string.phone_keyboard), Modifier.size(16.dp))
                    Text(stringResource(R.string.phone_display_typing), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ModePicker(
    controlling: Boolean,
    enabled: Boolean,
    onChange: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(
        if (controlling) 1f else 0f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "controlMode",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .selectableGroup()
            .background(colors.surfaceContainerLow, CircleShape)
            .padding(3.dp)
            .drawBehind {
                val fraction = if (layoutDirection == LayoutDirection.Rtl) 1f - position else position
                val width = size.width / 2
                drawRoundRect(
                    colors.surface,
                    topLeft = Offset(width * fraction.coerceIn(0f, 1f), 0f),
                    size = Size(width, size.height),
                    cornerRadius = CornerRadius(size.height / 2),
                )
            },
    ) {
        for (take in listOf(false, true)) {
            val selected = controlling == take
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .selectable(selected, enabled = enabled, role = Role.Tab, onClick = { if (!selected) onChange() }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(if (take) R.string.phone_take_over else R.string.phone_display_watch),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                )
            }
        }
    }
}
