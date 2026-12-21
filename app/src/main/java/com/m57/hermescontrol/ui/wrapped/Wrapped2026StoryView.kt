package com.m57.hermescontrol.ui.wrapped

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.wrapped.Wrapped2026Summary
import com.m57.hermescontrol.data.wrapped.WrappedBreakdown
import com.m57.hermescontrol.data.wrapped.WrappedPersona
import com.m57.hermescontrol.data.wrapped.formatWrappedCount
import com.m57.hermescontrol.data.wrapped.formatWrappedHour
import com.m57.hermescontrol.data.wrapped.formatWrappedMonthFull
import com.m57.hermescontrol.data.wrapped.formatWrappedMonthShort
import com.m57.hermescontrol.data.wrapped.formatWrappedShortDate
import com.m57.hermescontrol.data.wrapped.formatWrappedTokens
import com.m57.hermescontrol.data.wrapped.formatWrappedWeekday
import com.m57.hermescontrol.data.wrapped.heatmapStartSunday
import com.m57.hermescontrol.ui.common.HermesTooltip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

private const val SLIDE_DURATION_MS = 6_500L
private const val TICK_MS = 40L

internal enum class WrappedStorySlide {
    INTRO,
    VOLUME,
    RHYTHM,
    PEAK,
    MODELS,
    TOOLS_SKILLS,
    INSIGHTS,
    SHARE,
}

internal fun buildWrappedStorySlides(summary: Wrapped2026Summary): List<WrappedStorySlide> =
    buildList {
        add(WrappedStorySlide.INTRO)
        add(WrappedStorySlide.VOLUME)
        add(WrappedStorySlide.RHYTHM)
        if (summary.monthlyActivity.any { it.tokens > 0L || it.apiCalls > 0 }) {
            add(WrappedStorySlide.PEAK)
        }
        if (summary.topModels.isNotEmpty()) {
            add(WrappedStorySlide.MODELS)
        }
        if (summary.topTools.isNotEmpty() || summary.topSkills.isNotEmpty()) {
            add(WrappedStorySlide.TOOLS_SKILLS)
        }
        if (
            summary.distinctModels > 0 ||
            summary.distinctTools > 0 ||
            summary.distinctSkills > 0 ||
            summary.topTasks.isNotEmpty() ||
            summary.topProviders.isNotEmpty() ||
            summary.topSources.isNotEmpty()
        ) {
            add(WrappedStorySlide.INSIGHTS)
        }
        add(WrappedStorySlide.SHARE)
    }

@Composable
internal fun Wrapped2026StoryView(
    summary: Wrapped2026Summary?,
    loading: Boolean,
    isOfflineFallback: Boolean,
    hideNames: Boolean,
    exporting: Boolean,
    shareError: Boolean,
    onDismiss: () -> Unit,
    onHideNamesChange: (Boolean) -> Unit,
    onSharePng: () -> Unit,
    onTipClick: () -> Unit,
    initialPage: Int = 0,
    modifier: Modifier = Modifier,
) {
    val canShowStory = summary != null && summary.hasEnoughHistory && !isOfflineFallback && !loading
    val slides =
        remember(summary, canShowStory) {
            if (canShowStory) buildWrappedStorySlides(summary) else emptyList()
        }

    val safeInitialPage = initialPage.coerceIn(0, max(0, slides.size - 1))
    val pagerState = rememberPagerState(initialPage = safeInitialPage, pageCount = { max(1, slides.size) })
    val scope = rememberCoroutineScope()

    var autoPlay by remember { mutableStateOf(true) }
    var isHolding by remember { mutableStateOf(false) }
    var slideProgress by remember { mutableFloatStateOf(0f) }

    val currentSlide = slides.getOrNull(pagerState.currentPage)
    val shouldAutoAdvance =
        canShowStory &&
            autoPlay &&
            !isHolding &&
            !pagerState.isScrollInProgress &&
            currentSlide != null &&
            currentSlide != WrappedStorySlide.SHARE

    LaunchedEffect(pagerState.currentPage, canShowStory) {
        slideProgress = 0f
    }

    LaunchedEffect(pagerState.currentPage, shouldAutoAdvance, slides.size) {
        if (!shouldAutoAdvance) return@LaunchedEffect
        while (slideProgress < 1f) {
            delay(TICK_MS)
            slideProgress = (slideProgress + TICK_MS.toFloat() / SLIDE_DURATION_MS).coerceAtMost(1f)
        }
        val next = pagerState.currentPage + 1
        if (next < slides.size) {
            pagerState.animateScrollToPage(
                page = next,
                animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
            )
        }
    }

    val chromeAlpha by animateFloatAsState(
        targetValue = if (isHolding) 0.45f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "chromeAlpha",
    )

    Box(modifier = modifier.fillMaxSize()) {
        AuroraBackdrop(slideIndex = if (canShowStory) pagerState.currentPage else 0)

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
        ) {
            if (canShowStory && slides.isNotEmpty()) {
                StoryTopChrome(
                    slideCount = slides.size,
                    currentIndex = pagerState.currentPage,
                    currentProgress = if (currentSlide == WrappedStorySlide.SHARE) 1f else slideProgress,
                    autoPlay = autoPlay,
                    showPauseButton = currentSlide != WrappedStorySlide.SHARE,
                    onToggleAutoPlay = { autoPlay = !autoPlay },
                    onDismiss = onDismiss,
                    modifier = Modifier.alpha(chromeAlpha),
                )

                HorizontalPager(
                    state = pagerState,
                    modifier =
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .then(
                                if (currentSlide != WrappedStorySlide.SHARE) {
                                    Modifier.pointerInput(pagerState.currentPage, slides.size) {
                                        detectTapGestures(
                                            onPress = {
                                                isHolding = true
                                                try {
                                                    tryAwaitRelease()
                                                } finally {
                                                    isHolding = false
                                                }
                                            },
                                            onTap = { offset ->
                                                val goBack = offset.x < size.width * 0.30f
                                                val target =
                                                    if (goBack) {
                                                        (pagerState.currentPage - 1).coerceAtLeast(0)
                                                    } else {
                                                        (pagerState.currentPage + 1).coerceAtMost(slides.size - 1)
                                                    }
                                                if (target != pagerState.currentPage) {
                                                    scope.launch {
                                                        pagerState.animateScrollToPage(
                                                            page = target,
                                                            animationSpec =
                                                                tween(
                                                                    durationMillis = 420,
                                                                    easing = FastOutSlowInEasing,
                                                                ),
                                                        )
                                                    }
                                                }
                                            },
                                        )
                                    }
                                } else {
                                    Modifier
                                },
                            ),
                ) { page ->
                    val pageOffset =
                        (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                    val absOffset = abs(pageOffset).coerceIn(0f, 1f)
                    val isSettled = page == pagerState.currentPage
                    val slide = slides[page]

                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val scale = 1f - absOffset * 0.08f
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = 1f - absOffset * 0.45f
                                    translationX = pageOffset * -42f
                                },
                    ) {
                        when (slide) {
                            WrappedStorySlide.INTRO -> {
                                IntroSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                    rangeLabel = wrappedRangeLabel(summary),
                                )
                            }

                            WrappedStorySlide.VOLUME -> {
                                VolumeSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                )
                            }

                            WrappedStorySlide.RHYTHM -> {
                                RhythmSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                )
                            }

                            WrappedStorySlide.PEAK -> {
                                PeakMomentSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                )
                            }

                            WrappedStorySlide.MODELS -> {
                                TopModelsSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                )
                            }

                            WrappedStorySlide.TOOLS_SKILLS -> {
                                ToolsAndSkillsSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                )
                            }

                            WrappedStorySlide.INSIGHTS -> {
                                InsightsSlide(
                                    summary = summary,
                                    isActive = isSettled,
                                )
                            }

                            WrappedStorySlide.SHARE -> {
                                ShareSlide(
                                    summary = summary,
                                    hideNames = hideNames,
                                    exporting = exporting,
                                    shareError = shareError,
                                    onHideNamesChange = onHideNamesChange,
                                    onSharePng = onSharePng,
                                    onTipClick = onTipClick,
                                    onDismiss = onDismiss,
                                )
                            }
                        }
                    }
                }
            } else if (loading) {
                StoryCloseOnlyHeader(onDismiss = onDismiss)
                StoryLoadingState(modifier = Modifier.weight(1f))
            } else {
                StoryCloseOnlyHeader(onDismiss = onDismiss)
                StoryFallbackState(
                    onTipClick = onTipClick,
                    onDismiss = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AuroraBackdrop(slideIndex: Int) {
    val scheme = MaterialTheme.colorScheme
    val palettePairs =
        listOf(
            Triple(scheme.primary, scheme.tertiary, scheme.secondaryContainer),
            Triple(scheme.tertiary, scheme.primary, scheme.primaryContainer),
            Triple(scheme.secondary, scheme.primary, scheme.tertiaryContainer),
            Triple(scheme.primary, scheme.secondary, scheme.tertiaryContainer),
            Triple(scheme.tertiary, scheme.secondary, scheme.primaryContainer),
            Triple(scheme.secondary, scheme.tertiary, scheme.primaryContainer),
            Triple(scheme.primary, scheme.tertiary, scheme.secondaryContainer),
        )
    val chosen = palettePairs[slideIndex % palettePairs.size]
    val blob1Color by animateColorAsState(chosen.first, tween(900), label = "blob1")
    val blob2Color by animateColorAsState(chosen.second, tween(900), label = "blob2")
    val blob3Color by animateColorAsState(chosen.third, tween(900), label = "blob3")

    val infinite = rememberInfiniteTransition(label = "aurora")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Restart),
        label = "auroraPhase",
    )

    val baseBg = scheme.surface
    Canvas(
        modifier =
            Modifier
                .fillMaxSize()
                .background(baseBg),
    ) {
        val w = size.width
        val h = size.height
        val radiusLarge = max(w, h) * 0.62f
        val radiusMid = max(w, h) * 0.50f

        val c1 = Offset(w * (0.22f + 0.16f * sin(phase)), h * (0.18f + 0.10f * cos(phase)))
        val c2 = Offset(w * (0.82f + 0.12f * cos(phase * 1.1f)), h * (0.48f + 0.16f * sin(phase * 0.8f)))
        val c3 = Offset(w * (0.35f + 0.20f * sin(phase * 0.7f + 1.4f)), h * (0.86f + 0.08f * cos(phase)))

        drawCircle(
            brush = Brush.radialGradient(listOf(blob1Color.copy(alpha = 0.34f), Color.Transparent), c1, radiusLarge),
            radius = radiusLarge,
            center = c1,
        )
        drawCircle(
            brush = Brush.radialGradient(listOf(blob2Color.copy(alpha = 0.28f), Color.Transparent), c2, radiusMid),
            radius = radiusMid,
            center = c2,
        )
        drawCircle(
            brush = Brush.radialGradient(listOf(blob3Color.copy(alpha = 0.26f), Color.Transparent), c3, radiusLarge),
            radius = radiusLarge,
            center = c3,
        )
    }
}

@Composable
private fun StoryTopChrome(
    slideCount: Int,
    currentIndex: Int,
    currentProgress: Float,
    autoPlay: Boolean,
    showPauseButton: Boolean,
    onToggleAutoPlay: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            for (i in 0 until slideCount) {
                val fillFraction =
                    when {
                        i < currentIndex -> 1f
                        i == currentIndex -> currentProgress.coerceIn(0f, 1f)
                        else -> 0f
                    }
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.20f)),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(fillFraction)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
            ) {
                Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_monochrome),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showPauseButton) {
                val cd =
                    if (autoPlay) {
                        stringResource(R.string.wrapped_2026_story_pause)
                    } else {
                        stringResource(R.string.wrapped_2026_story_resume)
                    }
                HermesTooltip(cd) {
                    IconButton(onClick = onToggleAutoPlay, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = if (autoPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = cd,
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            HermesTooltip(stringResource(R.string.action_dismiss)) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_dismiss),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryCloseOnlyHeader(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        HermesTooltip(stringResource(R.string.action_dismiss)) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.action_dismiss),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun IntroSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
    rangeLabel: String,
) {
    val entrance = rememberSlideEntrance(isActive)
    val infinite = rememberInfiniteTransition(label = "introPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(2_200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse",
    )

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(168.dp)) {
            Box(
                modifier =
                    Modifier
                        .size(168.dp)
                        .graphicsLayer {
                            scaleX = pulse * entrance
                            scaleY = pulse * entrance
                        }.clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            )
            Box(
                modifier =
                    Modifier
                        .size(126.dp)
                        .graphicsLayer {
                            scaleX = (2f - pulse) * entrance
                            scaleY = (2f - pulse) * entrance
                        }.clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)),
            )
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 8.dp,
                modifier =
                    Modifier
                        .size(92.dp)
                        .graphicsLayer {
                            scaleX = entrance
                            scaleY = entrance
                        },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_monochrome),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onPrimaryContainer),
                        modifier = Modifier.size(62.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(28.dp))
        StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_intro_eyebrow))
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_title),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.staggerModifier(entrance, 0.1f),
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_story_intro_subtitle),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.staggerModifier(entrance, 0.25f),
        )
        Spacer(modifier = Modifier.height(18.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.staggerModifier(entrance, 0.35f),
        ) {
            Text(
                text = rangeLabel,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        Spacer(modifier = Modifier.height(36.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_story_tap_hint),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.alpha((entrance * 0.85f).coerceIn(0f, 1f)),
        )
    }
}

@Composable
private fun VolumeSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
) {
    val entrance = rememberSlideEntrance(isActive)
    val countAnim = rememberCountUp(isActive, durationMs = 1_100)
    val displayedTokens = (summary.recordedTokens * countAnim).toLong()
    val displayedSessions = (summary.sessions * countAnim).toInt()
    val displayedCalls = (summary.apiCalls * countAnim).toInt()
    val displayedAvg = (summary.avgTokensPerSession * countAnim).toLong()

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_volume_eyebrow))
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = formatWrappedTokens(displayedTokens),
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            modifier =
                Modifier.graphicsLayer {
                    val s = 0.84f + 0.16f * entrance
                    scaleX = s
                    scaleY = s
                    alpha = entrance
                },
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_story_volume_headline),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.staggerModifier(entrance, 0.15f),
        )
        Spacer(modifier = Modifier.height(28.dp))
        Row(
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.25f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassStatCard(
                value = formatWrappedCount(displayedSessions.toLong()),
                label = stringResource(R.string.wrapped_2026_sessions_label),
                modifier = Modifier.weight(1f),
            )
            GlassStatCard(
                value = formatWrappedCount(displayedCalls.toLong()),
                label = stringResource(R.string.wrapped_2026_story_calls_label),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (summary.totalMessages > 0) {
            Row(
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.35f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassStatCard(
                    value = formatWrappedCount((summary.totalMessages * countAnim).toLong()),
                    label = stringResource(R.string.wrapped_2026_story_messages_label),
                    modifier = Modifier.weight(1f),
                )
                GlassStatCard(
                    value = formatWrappedTokens(displayedAvg),
                    label = stringResource(R.string.wrapped_2026_story_avg_session_label),
                    modifier = Modifier.weight(1f),
                )
            }
            if (summary.avgMessagesPerSession > 0) {
                Spacer(modifier = Modifier.height(10.dp))
                StoryTagChip(
                    text =
                        stringResource(
                            R.string.wrapped_2026_story_avg_messages_chip,
                            summary.avgMessagesPerSession,
                        ),
                    modifier = Modifier.staggerModifier(entrance, 0.38f),
                )
            }
        } else {
            GlassStatCard(
                value = formatWrappedTokens(displayedAvg),
                label = stringResource(R.string.wrapped_2026_story_avg_session_label),
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.35f),
            )
        }
        if (summary.recordedTokens > 0L && (summary.inputTokens > 0L || summary.outputTokens > 0L)) {
            Spacer(modifier = Modifier.height(14.dp))
            InputOutputSplitCard(
                summary = summary,
                fillProgress = countAnim,
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.40f),
            )
        }
        if (summary.cacheReadTokens > 0L || summary.reasoningTokens > 0L || summary.cacheHitPercent > 0) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.45f),
            ) {
                if (summary.cacheHitPercent > 0) {
                    StoryTagChip(
                        text =
                            stringResource(
                                R.string.wrapped_2026_story_cache_hit_chip,
                                summary.cacheHitPercent,
                            ),
                    )
                } else if (summary.cacheReadTokens > 0L) {
                    StoryTagChip(
                        text =
                            stringResource(
                                R.string.wrapped_2026_story_cache_chip,
                                formatWrappedTokens(summary.cacheReadTokens),
                            ),
                    )
                }
                if (summary.reasoningTokens > 0L) {
                    StoryTagChip(
                        text =
                            stringResource(
                                R.string.wrapped_2026_story_reasoning_chip,
                                formatWrappedTokens(summary.reasoningTokens),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun InputOutputSplitCard(
    summary: Wrapped2026Summary,
    fillProgress: Float,
    modifier: Modifier = Modifier,
) {
    val inputFrac = (summary.inputSharePercent / 100f).coerceIn(0.04f, 0.96f)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text =
                        stringResource(
                            R.string.wrapped_2026_story_input_label,
                            formatWrappedTokens(summary.inputTokens),
                            summary.inputSharePercent,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text =
                        stringResource(
                            R.string.wrapped_2026_story_output_label,
                            formatWrappedTokens(summary.outputTokens),
                            summary.outputSharePercent,
                        ),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth((inputFrac * fillProgress).coerceIn(0f, 1f))
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.primary),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxHeight()
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(
                                MaterialTheme.colorScheme.tertiary.copy(
                                    alpha = fillProgress.coerceIn(0f, 1f),
                                ),
                            ),
                )
            }
        }
    }
}

@Composable
private fun RhythmSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
) {
    val entrance = rememberSlideEntrance(isActive)
    val waveProgress = rememberCountUp(isActive, durationMs = 1_000)
    val displayedActive = (summary.activeDays * waveProgress).toInt()
    val displayedStreak = (summary.bestStreakDays * waveProgress).toInt()

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_rhythm_eyebrow))
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = displayedActive.toString(),
            style = MaterialTheme.typography.displayLarge,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.staggerModifier(entrance, 0.05f),
        )
        Text(
            text = stringResource(R.string.wrapped_2026_story_rhythm_headline),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.staggerModifier(entrance, 0.15f),
        )
        Spacer(modifier = Modifier.height(22.dp))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.22f),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.wrapped_2026_heatmap_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                AnimatedHeatmapCanvas(
                    summary = summary,
                    revealProgress = waveProgress,
                    modifier = Modifier.fillMaxWidth().height(92.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.35f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GlassStatCard(
                value = stringResource(R.string.wrapped_2026_best_streak_value, displayedStreak),
                label = stringResource(R.string.wrapped_2026_best_streak_label),
                modifier = Modifier.weight(1f),
            )
            summary.peakDay?.let { peak ->
                val metric =
                    if (summary.peakDayTokens > 0L) {
                        formatWrappedTokens(summary.peakDayTokens)
                    } else {
                        formatWrappedCount(summary.peakDayCalls.toLong())
                    }
                GlassStatCard(
                    value = formatWrappedShortDate(peak),
                    label = "${stringResource(R.string.wrapped_2026_peak_day_label)} · $metric",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (summary.avgTokensPerActiveDay > 0L || summary.longestBreakDays > 0) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.42f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (summary.avgTokensPerActiveDay > 0L) {
                    GlassStatCard(
                        value = formatWrappedTokens((summary.avgTokensPerActiveDay * waveProgress).toLong()),
                        label = stringResource(R.string.wrapped_2026_story_avg_day_label),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (summary.longestBreakDays > 0) {
                    GlassStatCard(
                        value =
                            stringResource(
                                R.string.wrapped_2026_best_streak_value,
                                (summary.longestBreakDays * waveProgress).toInt(),
                            ),
                        label = stringResource(R.string.wrapped_2026_story_longest_break_label),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun PeakMomentSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
) {
    val entrance = rememberSlideEntrance(isActive)
    val barGrowth = rememberCountUp(isActive, durationMs = 950)
    val peakMonth = summary.busiestMonth
    val useTokens = summary.monthlyActivity.any { it.tokens > 0L }
    val maxVal =
        summary.monthlyActivity
            .maxOfOrNull { if (useTokens) it.tokens else it.apiCalls.toLong() }
            ?.coerceAtLeast(1L) ?: 1L

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_peak_eyebrow))
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_story_peak_headline),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.staggerModifier(entrance, 0.1f),
        )
        Spacer(modifier = Modifier.height(6.dp))
        if (peakMonth != null) {
            Text(
                text = formatWrappedMonthFull(peakMonth),
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.staggerModifier(entrance, 0.18f),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    stringResource(
                        R.string.wrapped_2026_story_peak_month_sub,
                        formatWrappedTokens(summary.busiestMonthTokens),
                        formatWrappedCount(summary.busiestMonthCalls.toLong()),
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.staggerModifier(entrance, 0.25f),
            )
        }
        Spacer(modifier = Modifier.height(26.dp))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.30f),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                summary.monthlyActivity.forEachIndexed { idx, bucket ->
                    val raw = if (useTokens) bucket.tokens else bucket.apiCalls.toLong()
                    val ratio = (raw.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                    val stagger = ((barGrowth - idx * 0.03f) / 0.65f).coerceIn(0f, 1f)
                    val isPeak = bucket.month == peakMonth
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth(0.76f)
                                    .weight(1f),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight((ratio * stagger).coerceAtLeast(if (raw > 0L) 0.05f else 0.02f))
                                        .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                        .background(
                                            if (isPeak) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)
                                            },
                                        ),
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = formatWrappedMonthShort(bucket.month).take(1),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Normal,
                            color =
                                if (isPeak) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
        }
        if (summary.weekdayActivity.any { it.value > 0L }) {
            Spacer(modifier = Modifier.height(14.dp))
            WeekdayMiniBarCard(
                summary = summary,
                barGrowth = barGrowth,
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.38f),
            )
        }
        if (summary.hourlyActivity.any { it.count > 0 }) {
            Spacer(modifier = Modifier.height(12.dp))
            HourMiniBarCard(
                summary = summary,
                barGrowth = barGrowth,
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.42f),
            )
        }
        if (summary.favoriteWeekday != null || summary.peakHour != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.46f),
            ) {
                summary.favoriteWeekday?.let { day ->
                    StoryTagChip(
                        text =
                            stringResource(
                                R.string.wrapped_2026_story_fav_weekday,
                                formatWrappedWeekday(day),
                            ),
                    )
                }
                summary.peakHour?.let { hour ->
                    StoryTagChip(
                        text =
                            stringResource(
                                R.string.wrapped_2026_story_peak_hour_chip,
                                formatWrappedHour(hour),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun HourMiniBarCard(
    summary: Wrapped2026Summary,
    barGrowth: Float,
    modifier: Modifier = Modifier,
) {
    val maxHour = summary.hourlyActivity.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.wrapped_2026_story_hours_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth().height(40.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                summary.hourlyActivity.forEach { bucket ->
                    val ratio = (bucket.count.toFloat() / maxHour.toFloat()).coerceIn(0f, 1f)
                    val isPeak = bucket.hour == summary.peakHour
                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight(
                                    (ratio * barGrowth).coerceAtLeast(if (bucket.count > 0) 0.12f else 0.04f),
                                ).clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                .background(
                                    if (isPeak) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                                    },
                                ),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatWrappedHour(0),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatWrappedHour(12),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatWrappedHour(23),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun WeekdayMiniBarCard(
    summary: Wrapped2026Summary,
    barGrowth: Float,
    modifier: Modifier = Modifier,
) {
    val maxDay = summary.weekdayActivity.maxOfOrNull { it.value }?.coerceAtLeast(1L) ?: 1L
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.wrapped_2026_story_weekday_title),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                summary.weekdayActivity.forEach { bucket ->
                    val ratio = (bucket.value.toFloat() / maxDay.toFloat()).coerceIn(0f, 1f)
                    val isFav = bucket.dayOfWeek == summary.favoriteWeekday
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(0.7f).weight(1f),
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .fillMaxHeight(
                                            (ratio * barGrowth).coerceAtLeast(if (bucket.value > 0L) 0.08f else 0.03f),
                                        ).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                        .background(
                                            if (isFav) {
                                                MaterialTheme.colorScheme.tertiary
                                            } else {
                                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
                                            },
                                        ),
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formatWrappedWeekday(bucket.dayOfWeek).take(1),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isFav) FontWeight.Bold else FontWeight.Normal,
                            color =
                                if (isFav) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopModelsSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
) {
    val entrance = rememberSlideEntrance(isActive)
    val fillAnim = rememberCountUp(isActive, durationMs = 950)
    val leader = summary.topModels.first()

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_models_eyebrow))
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_story_models_headline),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.staggerModifier(entrance, 0.08f),
            )
        }
        Spacer(modifier = Modifier.height(18.dp))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.16f),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "#1",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = leader.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text =
                        stringResource(
                            R.string.wrapped_2026_metric_tokens_pct,
                            formatWrappedTokens(leader.value),
                            leader.percent,
                        ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        RankedBreakdownList(
            items = summary.topModels,
            entrance = entrance,
            fillProgress = fillAnim,
        )
    }
}

@Composable
private fun ToolsAndSkillsSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
) {
    val entrance = rememberSlideEntrance(isActive)
    val fillAnim = rememberCountUp(isActive, durationMs = 950)

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_tools_eyebrow))
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_story_tools_headline),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.staggerModifier(entrance, 0.08f),
            )
        }
        if (summary.topTools.isNotEmpty()) {
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).staggerModifier(entrance, 0.14f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.wrapped_2026_story_top_tools),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (summary.totalToolCalls > 0L) {
                    StoryTagChip(
                        text =
                            stringResource(
                                R.string.wrapped_2026_story_tool_calls_chip,
                                formatWrappedCount(summary.totalToolCalls),
                            ),
                    )
                }
            }
            RankedBreakdownList(
                items = summary.topTools,
                entrance = entrance,
                fillProgress = fillAnim,
            )
        }
        if (summary.topSkills.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).staggerModifier(entrance, 0.28f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.wrapped_2026_story_top_skills),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                if (summary.totalSkillLoads > 0 || summary.totalSkillEdits > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (summary.totalSkillLoads > 0) {
                            StoryTagChip(
                                text =
                                    stringResource(
                                        R.string.wrapped_2026_story_skill_loads_chip,
                                        formatWrappedCount(summary.totalSkillLoads.toLong()),
                                    ),
                            )
                        }
                        if (summary.totalSkillEdits > 0) {
                            StoryTagChip(
                                text =
                                    stringResource(
                                        R.string.wrapped_2026_story_skill_edits_chip,
                                        formatWrappedCount(summary.totalSkillEdits.toLong()),
                                    ),
                            )
                        }
                    }
                }
            }
            RankedBreakdownList(
                items = summary.topSkills,
                entrance = entrance,
                fillProgress = fillAnim,
            )
        }
    }
}

@Composable
private fun InsightsSlide(
    summary: Wrapped2026Summary,
    isActive: Boolean,
) {
    val entrance = rememberSlideEntrance(isActive)
    val fillAnim = rememberCountUp(isActive, durationMs = 950)

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_insights_eyebrow))
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_story_insights_headline),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.staggerModifier(entrance, 0.08f),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        PersonaSpotlightCard(
            persona = summary.persona,
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.12f),
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.16f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassStatCard(
                value = (summary.distinctModels * fillAnim).toInt().toString(),
                label = stringResource(R.string.wrapped_2026_story_models_count_label),
                modifier = Modifier.weight(1f),
            )
            GlassStatCard(
                value = (summary.distinctTools * fillAnim).toInt().toString(),
                label = stringResource(R.string.wrapped_2026_story_tools_count_label),
                modifier = Modifier.weight(1f),
            )
            GlassStatCard(
                value = (summary.distinctSkills * fillAnim).toInt().toString(),
                label = stringResource(R.string.wrapped_2026_story_skills_count_label),
                modifier = Modifier.weight(1f),
            )
        }
        if (summary.avgCallsPerSession > 0 || summary.avgTokensPerActiveDay > 0L) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.24f),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (summary.avgCallsPerSession > 0) {
                    GlassStatCard(
                        value = formatWrappedCount((summary.avgCallsPerSession * fillAnim).toLong()),
                        label = stringResource(R.string.wrapped_2026_story_avg_calls_label),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (summary.avgTokensPerActiveDay > 0L) {
                    GlassStatCard(
                        value = formatWrappedTokens((summary.avgTokensPerActiveDay * fillAnim).toLong()),
                        label = stringResource(R.string.wrapped_2026_story_avg_day_label),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (summary.topProviders.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_story_top_providers),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp).staggerModifier(entrance, 0.26f),
            )
            RankedBreakdownList(
                items = summary.topProviders,
                entrance = entrance,
                fillProgress = fillAnim,
            )
        }
        if (summary.topSources.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_story_top_sources),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(bottom = 8.dp).staggerModifier(entrance, 0.28f),
            )
            RankedBreakdownList(
                items = summary.topSources,
                entrance = entrance,
                fillProgress = fillAnim,
            )
        }
        if (summary.topTasks.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_story_top_tasks),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 8.dp).staggerModifier(entrance, 0.30f),
            )
            RankedBreakdownList(
                items = summary.topTasks,
                entrance = entrance,
                fillProgress = fillAnim,
            )
        }
    }
}

@Composable
private fun PersonaSpotlightCard(
    persona: WrappedPersona,
    modifier: Modifier = Modifier,
) {
    val (titleRes, descRes) =
        when (persona) {
            WrappedPersona.NIGHT_OWL -> {
                R.string.wrapped_2026_persona_night_owl to R.string.wrapped_2026_persona_night_owl_desc
            }

            WrappedPersona.EARLY_BIRD -> {
                R.string.wrapped_2026_persona_early_bird to R.string.wrapped_2026_persona_early_bird_desc
            }

            WrappedPersona.STREAK_MACHINE -> {
                R.string.wrapped_2026_persona_streak_machine to R.string.wrapped_2026_persona_streak_machine_desc
            }

            WrappedPersona.TOOL_SMITH -> {
                R.string.wrapped_2026_persona_tool_smith to R.string.wrapped_2026_persona_tool_smith_desc
            }

            WrappedPersona.WEEKEND_WARRIOR -> {
                R.string.wrapped_2026_persona_weekend_warrior to R.string.wrapped_2026_persona_weekend_warrior_desc
            }

            WrappedPersona.DAYTIME_BUILDER -> {
                R.string.wrapped_2026_persona_daytime_builder to R.string.wrapped_2026_persona_daytime_builder_desc
            }
        }
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.88f),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.wrapped_2026_persona_eyebrow),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = stringResource(descRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
            )
        }
    }
}

@Composable
private fun RankedBreakdownList(
    items: List<WrappedBreakdown>,
    entrance: Float,
    fillProgress: Float,
) {
    val maxVal = items.maxOfOrNull { it.value }?.coerceAtLeast(1L) ?: 1L
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { index, item ->
            val ratio = (item.value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
            val delayStart = (index * 0.08f).coerceAtMost(0.45f)
            val barFill = ((fillProgress - delayStart) / (1f - delayStart)).coerceIn(0f, 1f) * ratio
            val metricLabel =
                if (item.isTokenMetric) {
                    stringResource(
                        R.string.wrapped_2026_metric_tokens_pct,
                        formatWrappedTokens(item.value),
                        item.percent,
                    )
                } else {
                    stringResource(
                        R.string.wrapped_2026_metric_calls_pct,
                        formatWrappedCount(item.value),
                        item.percent,
                    )
                }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
                modifier = Modifier.fillMaxWidth().staggerModifier(entrance, 0.16f + index * 0.07f),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Black,
                            color =
                                if (index == 0) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = metricLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(barFill.coerceAtLeast(0.02f))
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (index == 0) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        },
                                    ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareSlide(
    summary: Wrapped2026Summary,
    hideNames: Boolean,
    exporting: Boolean,
    shareError: Boolean,
    onHideNamesChange: (Boolean) -> Unit,
    onSharePng: () -> Unit,
    onTipClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_share_eyebrow))
        Text(
            text = stringResource(R.string.wrapped_2026_story_share_headline),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface,
        )
        WrappedShareCardPreview(
            summary = summary,
            hideNames = hideNames,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        role = Role.Checkbox,
                        onClick = { onHideNamesChange(!hideNames) },
                    ).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = hideNames, onCheckedChange = null)
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.wrapped_2026_hide_names),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = stringResource(R.string.wrapped_2026_privacy_caption),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
        if (shareError) {
            Text(
                text = stringResource(R.string.wrapped_2026_share_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            onClick = onSharePng,
            enabled = !exporting,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        ) {
            if (exporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.wrapped_2026_share_png))
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.wrapped_2026_support_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onTipClick,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Favorite,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.wrapped_2026_tip_action))
                }
            }
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.wrapped_2026_done))
        }
    }
}

@Composable
private fun StoryLoadingState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_story_loading),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun StoryFallbackState(
    onTipClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StoryEyebrowPill(text = stringResource(R.string.wrapped_2026_story_intro_eyebrow))
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_fallback_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassStatCard(
                value = stringResource(R.string.wrapped_2026_fallback_updates_value),
                label = stringResource(R.string.wrapped_2026_fallback_updates_label),
                modifier = Modifier.weight(1f),
            )
            GlassStatCard(
                value = stringResource(R.string.wrapped_2026_fallback_langs_value),
                label = stringResource(R.string.wrapped_2026_fallback_langs_label),
                modifier = Modifier.weight(1f),
            )
            GlassStatCard(
                value = stringResource(R.string.wrapped_2026_fallback_ads_value),
                label = stringResource(R.string.wrapped_2026_fallback_ads_label),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.wrapped_2026_fallback_body),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onTipClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(imageVector = Icons.Default.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.wrapped_2026_tip_action))
        }
        Spacer(modifier = Modifier.height(8.dp))
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.wrapped_2026_done))
        }
    }
}

@Composable
private fun StoryEyebrowPill(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun StoryTagChip(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = modifier,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun GlassStatCard(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AnimatedHeatmapCanvas(
    summary: Wrapped2026Summary,
    revealProgress: Float,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val heatEmpty = scheme.surfaceContainerHighest.copy(alpha = 0.65f)
    val heat1 = scheme.primary.copy(alpha = 0.25f).compositeOver(scheme.surface)
    val heat2 = scheme.primary.copy(alpha = 0.48f).compositeOver(scheme.surface)
    val heat3 = scheme.primary.copy(alpha = 0.74f).compositeOver(scheme.surface)
    val heat4 = scheme.primary
    val peakRingColor = scheme.onSurface
    val cd = stringResource(R.string.wrapped_2026_heatmap_cd, summary.activeDays, summary.bestStreakDays)

    Canvas(modifier = modifier.semantics { contentDescription = cd }) {
        val gridStart = heatmapStartSunday(summary.periodStart)
        val totalDays = ChronoUnit.DAYS.between(gridStart, summary.periodEnd).toInt() + 1
        val weeks = ((totalDays + 6) / 7).coerceAtLeast(1)
        val gap = 2.dp.toPx()
        val cellW = (size.width - gap * (weeks - 1)) / weeks
        val cellH = (size.height - gap * 6) / 7f
        val cellSize = min(cellW, cellH).coerceAtLeast(2f)
        val gridW = weeks * cellSize + (weeks - 1) * gap
        val startX = ((size.width - gridW) / 2f).coerceAtLeast(0f)
        val byDate = summary.days.associateBy { it.date }
        val maxVisibleWeek = (revealProgress * weeks).toInt().coerceIn(0, weeks)

        for (week in 0 until maxVisibleWeek) {
            val x = startX + week * (cellSize + gap)
            val weekAge = ((revealProgress * weeks) - week).coerceIn(0f, 1f)
            for (row in 0 until 7) {
                val date = gridStart.plusDays((week * 7 + row).toLong())
                if (date.isBefore(summary.periodStart) || date.isAfter(summary.periodEnd)) continue
                val cell = byDate[date]
                val y = row * (cellSize + gap)
                val color =
                    when (cell?.level ?: 0) {
                        1 -> heat1
                        2 -> heat2
                        3 -> heat3
                        4 -> heat4
                        else -> heatEmpty
                    }
                drawRoundRect(
                    color = color.copy(alpha = color.alpha * weekAge),
                    topLeft = Offset(x, y),
                    size = Size(cellSize, cellSize),
                    cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
                )
                if (summary.peakDay != null && date == summary.peakDay && weekAge > 0.7f) {
                    drawRoundRect(
                        color = peakRingColor,
                        topLeft = Offset(x - 1f, y - 1f),
                        size = Size(cellSize + 2f, cellSize + 2f),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberSlideEntrance(isActive: Boolean): Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(isActive) {
        if (isActive) {
            anim.snapTo(0f)
            anim.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow),
            )
        } else {
            anim.snapTo(1f)
        }
    }
    return anim.value
}

@Composable
private fun rememberCountUp(
    isActive: Boolean,
    durationMs: Int,
): Float {
    val anim = remember { Animatable(0f) }
    LaunchedEffect(isActive) {
        if (isActive) {
            anim.snapTo(0f)
            anim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = durationMs, easing = FastOutSlowInEasing),
            )
        } else {
            anim.snapTo(1f)
        }
    }
    return anim.value
}

private fun Modifier.staggerModifier(
    entrance: Float,
    delayOffset: Float,
): Modifier =
    graphicsLayer {
        val local = ((entrance - delayOffset) / (1f - delayOffset).coerceAtLeast(0.01f)).coerceIn(0f, 1f)
        alpha = local
        translationY = (1f - local) * 26f
    }
