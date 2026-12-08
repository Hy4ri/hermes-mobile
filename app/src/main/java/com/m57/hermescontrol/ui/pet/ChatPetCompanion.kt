package com.m57.hermescontrol.ui.pet

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.PetPreferencesStore
import com.m57.hermescontrol.data.pet.PetUiInfo
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun petStateLabel(state: PetState): String =
    when (state) {
        PetState.IDLE -> stringResource(R.string.pet_state_idle)
        PetState.RUN -> stringResource(R.string.pet_state_run)
        PetState.REVIEW -> stringResource(R.string.pet_state_review)
        PetState.WAITING -> stringResource(R.string.pet_state_waiting)
        PetState.WAVE -> stringResource(R.string.pet_state_wave)
        PetState.JUMP -> stringResource(R.string.pet_state_jump)
        PetState.FAILED -> stringResource(R.string.pet_state_failed)
    }

/**
 * Draggable in-chat Petdex companion layered inside the chat transcript container
 * (strictly above the composer so it never covers input or the IME).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatPetCompanion(
    info: PetUiInfo,
    state: PetState,
    preferences: PetPreferencesStore,
    modifier: Modifier = Modifier,
    unread: Boolean = false,
    visible: Boolean = true,
    roamEnabled: Boolean = false,
    onTap: () -> Unit = {},
    onLongPress: () -> Unit = {},
    onScaleCommit: ((Float) -> Unit)? = null,
    reduceMotion: Boolean? = null,
    bubbleContent: (@Composable () -> Unit)? = null,
) {
    if (!visible || !info.isRenderable) return

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val effectiveReduceMotion = reduceMotion ?: remember(context) { isReduceMotionEnabled(context) }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val isRtl = layoutDirection == LayoutDirection.Rtl
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isImeVisible = imeBottomPx > 0

    val petName = info.displayName?.takeIf { it.isNotBlank() } ?: stringResource(R.string.pet_default_name)
    val currentStateLabel = petStateLabel(state)
    val liveContentDescription = stringResource(R.string.pet_a11y_label, petName, currentStateLabel)

    // Rate-limit TalkBack live-region announcements to at most once every 10 s.
    var announcedDescription by remember(petName) { mutableStateOf(liveContentDescription) }
    var lastAnnouncedAtMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(liveContentDescription) {
        val now = System.currentTimeMillis()
        if (lastAnnouncedAtMs == 0L || now - lastAnnouncedAtMs >= ANNOUNCE_COOLDOWN_MS) {
            announcedDescription = liveContentDescription
            lastAnnouncedAtMs = now
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        if (maxWidth < MIN_WIDTH_WITH_IME_DP && isImeVisible) return@BoxWithConstraints

        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()
        if (containerW <= 0f || containerH <= 0f) return@BoxWithConstraints

        var pinchScale by remember { mutableStateOf<Float?>(null) }
        val effectiveScale = pinchScale ?: info.scale
        val currentScaleState = rememberUpdatedState(effectiveScale)
        val spriteWidthDp = PetSheetLayout.displayWidthDp(info.frameW, effectiveScale).dp
        val spriteHeightDp = PetSheetLayout.displayHeightDp(info.frameW, info.frameH, effectiveScale).dp
        val touchWidthDp = spriteWidthDp.coerceAtLeast(MIN_TOUCH_TARGET_DP)
        val touchHeightDp = spriteHeightDp.coerceAtLeast(MIN_TOUCH_TARGET_DP)

        val basePetWPx = with(density) { touchWidthDp.toPx() }
        val basePetHPx = with(density) { touchHeightDp.toPx() }
        val marginPx = with(density) { EDGE_MARGIN_DP.toPx() }

        var measuredGroupSize by remember { mutableStateOf(IntSize.Zero) }
        val petWPx = maxOf(basePetWPx, measuredGroupSize.width.toFloat())
        val petHPx = maxOf(basePetHPx, measuredGroupSize.height.toFloat())

        var savedFraction by remember(isLandscape, isRtl) {
            mutableStateOf(
                preferences.getPosition(isLandscape) ?: PetPositionMath.defaultPosition(isRtl),
            )
        }
        var isDragging by remember { mutableStateOf(false) }
        var dragX by remember { mutableFloatStateOf(0f) }
        var dragY by remember { mutableFloatStateOf(0f) }

        val minX = marginPx
        val maxX = (containerW - petWPx - marginPx).coerceAtLeast(minX)
        val minY = marginPx
        val maxY = (containerH - petHPx - marginPx).coerceAtLeast(minY)
        val walkSpeedPxPerSec = with(density) { PetRoamEngine.WALK_SPEED_DP_PER_SEC.dp.toPx() }

        var roamState by remember(isLandscape, isRtl) { mutableStateOf<PetRoamState?>(null) }

        LaunchedEffect(
            roamEnabled,
            effectiveReduceMotion,
            state,
            isDragging,
            containerW,
            containerH,
            petWPx,
            petHPx,
            marginPx,
            lifecycleOwner,
        ) {
            if (!roamEnabled || effectiveReduceMotion) {
                roamState = null
                return@LaunchedEffect
            }
            val currentRoam =
                roamState ?: run {
                    val start =
                        PetPositionMath.toPixels(
                            savedFraction,
                            containerW,
                            containerH,
                            petWPx,
                            petHPx,
                            marginPx,
                        )
                    PetRoamEngine.initial(start.x, start.y, minX, maxX, minY, maxY).also {
                        roamState = it
                    }
                }
            if (isDragging || state != PetState.IDLE) {
                if (currentRoam.isWalking) {
                    roamState =
                        PetRoamEngine.step(
                            current = currentRoam,
                            dtMs = 0L,
                            petState = state,
                            roamEnabled = roamEnabled,
                            reduceMotion = effectiveReduceMotion,
                            isDragging = isDragging,
                            minX = minX,
                            maxX = maxX,
                            minY = minY,
                            maxY = maxY,
                            speedPxPerSec = walkSpeedPxPerSec,
                        )
                }
                return@LaunchedEffect
            }
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(PetRoamEngine.TICK_MS)
                    val base = roamState ?: continue
                    roamState =
                        PetRoamEngine.step(
                            current = base,
                            dtMs = PetRoamEngine.TICK_MS,
                            petState = state,
                            roamEnabled = roamEnabled,
                            reduceMotion = effectiveReduceMotion,
                            isDragging = isDragging,
                            minX = minX,
                            maxX = maxX,
                            minY = minY,
                            maxY = maxY,
                            speedPxPerSec = walkSpeedPxPerSec,
                        )
                }
            }
        }

        val activeRoam = if (roamEnabled && !effectiveReduceMotion) roamState else null

        val resolvedOffset =
            when {
                isDragging -> {
                    PetPositionMath.clamp(dragX, dragY, containerW, containerH, petWPx, petHPx, marginPx)
                }

                activeRoam != null -> {
                    PetPositionMath.clamp(
                        activeRoam.xPx,
                        activeRoam.yPx,
                        containerW,
                        containerH,
                        petWPx,
                        petHPx,
                        marginPx,
                    )
                }

                else -> {
                    PetPositionMath.toPixels(savedFraction, containerW, containerH, petWPx, petHPx, marginPx)
                }
            }

        val walkSpriteChoice =
            if (activeRoam?.isWalking == true && state == PetState.IDLE && !isDragging) {
                PetRoamEngine.resolveWalkSprite(
                    info = info,
                    sheetHeightPx = info.bitmap?.height ?: 0,
                    direction = activeRoam.direction,
                )
            } else {
                null
            }
        val mirrored = walkSpriteChoice?.mirrored ?: PetPositionMath.shouldMirror(resolvedOffset.x, petWPx, containerW)
        val bubbleAlign =
            if (PetPositionMath.shouldMirror(
                    resolvedOffset.x,
                    petWPx,
                    containerW,
                )
            ) {
                AbsoluteAlignment.Left
            } else {
                AbsoluteAlignment.Right
            }

        Column(
            horizontalAlignment = bubbleAlign,
            modifier =
                Modifier.layout { measurable, childConstraints ->
                    val placeable =
                        measurable.measure(childConstraints.copy(minWidth = 0, minHeight = 0))
                    val measuredW = maxOf(basePetWPx, placeable.width.toFloat())
                    val measuredH = maxOf(basePetHPx, placeable.height.toFloat())
                    if (measuredGroupSize.width != placeable.width || measuredGroupSize.height != placeable.height) {
                        measuredGroupSize = IntSize(placeable.width, placeable.height)
                    }
                    val pos =
                        when {
                            isDragging -> {
                                PetPositionMath.clamp(
                                    dragX,
                                    dragY,
                                    containerW,
                                    containerH,
                                    measuredW,
                                    measuredH,
                                    marginPx,
                                )
                            }

                            activeRoam != null -> {
                                PetPositionMath.clamp(
                                    activeRoam.xPx,
                                    activeRoam.yPx,
                                    containerW,
                                    containerH,
                                    measuredW,
                                    measuredH,
                                    marginPx,
                                )
                            }

                            else -> {
                                PetPositionMath.toPixels(
                                    savedFraction,
                                    containerW,
                                    containerH,
                                    measuredW,
                                    measuredH,
                                    marginPx,
                                )
                            }
                        }
                    layout(childConstraints.maxWidth, childConstraints.maxHeight) {
                        placeable.place(x = pos.x.roundToInt(), y = pos.y.roundToInt())
                    }
                },
        ) {
            if (bubbleContent != null) {
                Box(modifier = Modifier.padding(bottom = 4.dp)) {
                    bubbleContent()
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .sizeIn(minWidth = MIN_TOUCH_TARGET_DP, minHeight = MIN_TOUCH_TARGET_DP)
                        .testTag(TEST_TAG_COMPANION)
                        .semantics(mergeDescendants = true) {
                            contentDescription = announcedDescription
                            liveRegion = LiveRegionMode.Polite
                        }.pointerInput(containerW, containerH, petWPx, petHPx, isLandscape) {
                            detectDragGestures(
                                onDragStart = {
                                    val start =
                                        if (activeRoam != null) {
                                            PetPositionMath.clamp(
                                                activeRoam.xPx,
                                                activeRoam.yPx,
                                                containerW,
                                                containerH,
                                                petWPx,
                                                petHPx,
                                                marginPx,
                                            )
                                        } else {
                                            PetPositionMath.toPixels(
                                                savedFraction,
                                                containerW,
                                                containerH,
                                                petWPx,
                                                petHPx,
                                                marginPx,
                                            )
                                        }
                                    dragX = start.x
                                    dragY = start.y
                                    if (roamState != null) {
                                        roamState =
                                            PetRoamEngine.cancelWalk(
                                                start.x,
                                                start.y,
                                                minX,
                                                maxX,
                                                minY,
                                                maxY,
                                            )
                                    }
                                    isDragging = true
                                },
                                onDragEnd = {
                                    val snapped =
                                        PetPositionMath.snapToSide(
                                            dragX,
                                            dragY,
                                            containerW,
                                            containerH,
                                            petWPx,
                                            petHPx,
                                            marginPx,
                                        )
                                    savedFraction = snapped
                                    preferences.setPosition(isLandscape, snapped)
                                    if (roamEnabled && !effectiveReduceMotion) {
                                        val snappedPx =
                                            PetPositionMath.toPixels(
                                                snapped,
                                                containerW,
                                                containerH,
                                                petWPx,
                                                petHPx,
                                                marginPx,
                                            )
                                        roamState =
                                            PetRoamEngine.cancelWalk(
                                                snappedPx.x,
                                                snappedPx.y,
                                                minX,
                                                maxX,
                                                minY,
                                                maxY,
                                            )
                                    }
                                    isDragging = false
                                },
                                onDragCancel = {
                                    isDragging = false
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val next =
                                        PetPositionMath.clamp(
                                            dragX + dragAmount.x,
                                            dragY + dragAmount.y,
                                            containerW,
                                            containerH,
                                            petWPx,
                                            petHPx,
                                            marginPx,
                                        )
                                    dragX = next.x
                                    dragY = next.y
                                },
                            )
                        }.pointerInput(onScaleCommit) {
                            if (onScaleCommit == null) return@pointerInput
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var pinching = false
                                var activeScale = currentScaleState.value
                                do {
                                    val event = awaitPointerEvent()
                                    if (event.changes.count { it.pressed } >= 2) {
                                        val zoom = event.calculateZoom()
                                        if (!pinching) {
                                            pinching = true
                                            activeScale = currentScaleState.value
                                        }
                                        if (zoom != 1f) {
                                            activeScale = PetUiInfo.clampScale(activeScale * zoom)
                                            pinchScale = activeScale
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    }
                                } while (event.changes.any { it.pressed })
                                if (pinching) {
                                    pinchScale = null
                                    onScaleCommit(activeScale)
                                }
                            }
                        }.combinedClickable(
                            onClick = onTap,
                            onLongClick = onLongPress,
                        ),
            ) {
                PetSprite(
                    info = if (pinchScale != null) info.copy(scale = effectiveScale) else info,
                    state = state,
                    rowNameOverride = walkSpriteChoice?.rowNameOverride,
                    mirrored = mirrored,
                    widthDp = spriteWidthDp,
                    reduceMotion = reduceMotion,
                )
                if (unread) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(2.dp)
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .testTag(TEST_TAG_UNREAD_DOT),
                    )
                }
            }
        }
    }
}

internal const val TEST_TAG_COMPANION = "chat_pet_companion"
internal const val TEST_TAG_UNREAD_DOT = "chat_pet_unread_dot"
private val EDGE_MARGIN_DP = 8.dp
private val MIN_TOUCH_TARGET_DP = 48.dp
private val MIN_WIDTH_WITH_IME_DP = 320.dp
private const val ANNOUNCE_COOLDOWN_MS = 10_000L
