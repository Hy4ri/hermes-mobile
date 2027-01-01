package com.m57.hermescontrol.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.shortcuts.LauncherIconStore
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

private val WideOnboardingBreakpoint = 600.dp
private val PinnedPreviewMinHeight = 460.dp
private val OnboardingMaxWidth = 960.dp

@Composable
internal fun SettingsOnboardingOverlay(
    onFinished: () -> Unit = {},
    viewModel: SettingsOnboardingViewModel = viewModel { SettingsOnboardingViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val launcherStore = remember(context) { LauncherIconStore(context.applicationContext) }

    LaunchedEffect(launcherStore) {
        viewModel.bindLauncherIconState(
            available = launcherStore.available,
            active = launcherStore.selection.active,
        )
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.bindLauncherIconState(
            available = launcherStore.available,
            active = launcherStore.selection.active,
        )
    }

    val currentStage = state.currentStage

    var pendingNotificationEnable by remember { mutableStateOf(false) }
    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val shouldEnable = pendingNotificationEnable
            pendingNotificationEnable = false
            if (granted && shouldEnable) {
                viewModel.onNotifySessionCompletionsChange(true)
            }
        }

    val onToggleNotifySessionCompletions: (Boolean) -> Unit = { enabled ->
        if (!enabled) {
            viewModel.onNotifySessionCompletionsChange(false)
        } else {
            val granted =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                viewModel.onNotifySessionCompletionsChange(true)
            } else {
                pendingNotificationEnable = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val onSkip: () -> Unit = {
        viewModel.skipOnboarding()
        onFinished()
    }

    val onBack: () -> Unit = {
        viewModel.goPrevious()
    }

    val onNextOrFinish: () -> Unit = {
        if (!viewModel.goNext()) {
            viewModel.finishOnboarding { icon ->
                launcherStore.selection.apply(icon)
            }
            onFinished()
        }
    }

    BackHandler(onBack = onBack)

    val callbacks =
        remember(viewModel, activity, onToggleNotifySessionCompletions) {
            SettingsOnboardingCallbacks(
                onThemePreferenceChange = viewModel::onThemePreferenceChange,
                onUseDynamicColorsChange = viewModel::onUseDynamicColorsChange,
                onThemePresetChange = viewModel::onThemePresetChange,
                onBubbleStyleChange = viewModel::onBubbleStyleChange,
                onChatFontScaleChange = viewModel::onChatFontScaleChange,
                onWelcomeOrbEnabledChange = viewModel::onWelcomeOrbEnabledChange,
                onActivityOrbChange = viewModel::onActivityOrbChange,
                onMessageStatsEnabledChange = viewModel::onMessageStatsEnabledChange,
                onGroupConsecutiveToolsChange = viewModel::onGroupConsecutiveToolsChange,
                onTypingEffectEnabledChange = viewModel::onTypingEffectEnabledChange,
                onAutoScrollEnabledChange = viewModel::onAutoScrollEnabledChange,
                onBusySendModeChange = viewModel::onBusySendModeChange,
                onDefaultStartScreenChange = viewModel::onDefaultStartScreenChange,
                onRestoreLastSessionChange = viewModel::onRestoreLastSessionChange,
                onNotifySessionCompletionsChange = onToggleNotifySessionCompletions,
                onKeepConnectedInBackgroundChange = viewModel::onKeepConnectedInBackgroundChange,
                onAppLanguageChange = { code ->
                    viewModel.onAppLanguageChange(code)
                    activity?.recreate()
                },
                onLauncherIconSelect = viewModel::onLauncherIconSelect,
                onVoiceInputModeChange = viewModel::onVoiceInputModeChange,
                onTtsModeChange = viewModel::onTtsModeChange,
                onAutoSpeakRepliesChange = viewModel::onAutoSpeakRepliesChange,
            )
        }

    SettingsOnboardingScreen(
        stage = currentStage,
        state = state,
        callbacks = callbacks,
        onSkip = onSkip,
        onBack = onBack,
        onNext = onNextOrFinish,
    )
}

@Composable
internal fun SettingsOnboardingScreen(
    stage: OnboardingStage,
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks = SettingsOnboardingCallbacks(),
    onSkip: () -> Unit = {},
    onBack: () -> Unit = {},
    onNext: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val stageTitle =
        stringResource(
            when (stage) {
                OnboardingStage.THEME -> R.string.onboarding_stage_theme_title
                OnboardingStage.CHAT -> R.string.onboarding_stage_chat_title
                OnboardingStage.NAVIGATION_AND_ALERTS -> R.string.onboarding_stage_navigation_title
                OnboardingStage.EXTRAS -> R.string.onboarding_stage_extras_title
            },
        )
    val stageSubtitle =
        stringResource(
            when (stage) {
                OnboardingStage.THEME -> R.string.onboarding_stage_theme_subtitle
                OnboardingStage.CHAT -> R.string.onboarding_stage_chat_subtitle
                OnboardingStage.NAVIGATION_AND_ALERTS -> R.string.onboarding_stage_navigation_subtitle
                OnboardingStage.EXTRAS -> R.string.onboarding_stage_extras_subtitle
            },
        )

    Scaffold(
        modifier = modifier.fillMaxSize().testTag("settings_onboarding_screen"),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            OnboardingBottomBar(
                stage = stage,
                onBack = onBack,
                onNext = onNext,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier =
                    Modifier
                        .widthIn(max = OnboardingMaxWidth)
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
            ) {
                OnboardingHeader(
                    stage = stage,
                    title = stageTitle,
                    subtitle = stageSubtitle,
                    onSkip = onSkip,
                )

                Spacer(modifier = Modifier.height(14.dp))

                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val isWide = maxWidth >= WideOnboardingBreakpoint
                    val densityFontScale = LocalDensity.current.fontScale
                    val pinPreview = !isWide && maxHeight >= PinnedPreviewMinHeight && densityFontScale <= 1.3f

                    when {
                        isWide -> {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier.weight(0.44f).fillMaxHeight().padding(bottom = 16.dp),
                                    contentAlignment = Alignment.TopCenter,
                                ) {
                                    OnboardingStageLivePreview(stage = stage, state = state)
                                }
                                StageControlsScrollColumn(
                                    stage = stage,
                                    state = state,
                                    callbacks = callbacks,
                                    modifier = Modifier.weight(0.56f).fillMaxHeight(),
                                )
                            }
                        }

                        pinPreview -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                OnboardingStageLivePreview(stage = stage, state = state)
                                StageControlsScrollColumn(
                                    stage = stage,
                                    state = state,
                                    callbacks = callbacks,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                            }
                        }

                        else -> {
                            val scrollState = rememberScrollState()
                            LaunchedEffect(stage) { scrollState.scrollTo(0) }
                            Column(
                                modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                OnboardingStageLivePreview(stage = stage, state = state)
                                StageControlsBody(stage = stage, state = state, callbacks = callbacks)
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingHeader(
    stage: OnboardingStage,
    title: String,
    subtitle: String,
    onSkip: () -> Unit,
) {
    val stepText =
        stringResource(
            R.string.onboarding_step_counter,
            stage.stepNumber,
            OnboardingStage.entries.size,
        )

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stepText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            TextButton(
                onClick = onSkip,
                modifier = Modifier.heightIn(min = 48.dp).testTag("onboarding_skip_button"),
            ) {
                Text(stringResource(R.string.onboarding_action_skip))
            }
        }

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .semantics { stateDescription = stepText },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OnboardingStage.entries.forEach { entry ->
                val activeOrDone = entry.ordinal <= stage.ordinal
                val segmentColor by animateColorAsState(
                    targetValue =
                        if (activeOrDone) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                    label = "onboarding_step_segment",
                )
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(segmentColor),
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StageControlsScrollColumn(
    stage: OnboardingStage,
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(stage) { scrollState.scrollTo(0) }
    Column(
        modifier = modifier.verticalScroll(scrollState),
    ) {
        StageControlsBody(stage = stage, state = state, callbacks = callbacks)
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun StageControlsBody(
    stage: OnboardingStage,
    state: SettingsOnboardingUiState,
    callbacks: SettingsOnboardingCallbacks,
) {
    AnimatedContent(
        targetState = stage,
        label = "onboarding_stage_controls",
    ) { activeStage ->
        when (activeStage) {
            OnboardingStage.THEME -> ThemeStageControls(state = state, callbacks = callbacks)
            OnboardingStage.CHAT -> ChatFeelStageControls(state = state, callbacks = callbacks)
            OnboardingStage.NAVIGATION_AND_ALERTS -> NavigationAlertsStageControls(state = state, callbacks = callbacks)
            OnboardingStage.EXTRAS -> ExtrasStageControls(state = state, callbacks = callbacks)
        }
    }
}

@Composable
private fun OnboardingBottomBar(
    stage: OnboardingStage,
    onBack: () -> Unit,
    onNext: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier =
                        Modifier
                            .widthIn(max = OnboardingMaxWidth)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!stage.isFirst) {
                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("onboarding_back_button"),
                        ) {
                            Text(stringResource(R.string.onboarding_action_back))
                        }
                    }
                    Button(
                        onClick = onNext,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("onboarding_next_button"),
                    ) {
                        Text(
                            stringResource(
                                if (stage.isLast) {
                                    R.string.onboarding_action_finish
                                } else {
                                    R.string.onboarding_action_next
                                },
                            ),
                        )
                    }
                }
            }
        }
    }
}
