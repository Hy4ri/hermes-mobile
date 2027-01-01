package com.m57.hermescontrol.assistant.panel

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.m57.hermescontrol.AppForegroundHosts
import com.m57.hermescontrol.ExternalActivityLifecycleGuard
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockAuthAction
import com.m57.hermescontrol.applock.AppLockController
import com.m57.hermescontrol.applock.AppLockGate
import com.m57.hermescontrol.assistant.AssistantGestures
import com.m57.hermescontrol.assistant.AssistantLauncher
import com.m57.hermescontrol.assistant.AssistantService
import com.m57.hermescontrol.assistant.EXTRA_GESTURE
import com.m57.hermescontrol.assistant.EXTRA_SCREEN_CAPTURE_RETURN
import com.m57.hermescontrol.assistant.GestureScreen
import com.m57.hermescontrol.assistant.ScreenCaptures
import com.m57.hermescontrol.assistant.bringAssistantPanelBack
import com.m57.hermescontrol.assistant.canOfferScreenCapture
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.launchExternalActivityWithLease
import com.m57.hermescontrol.notification.NotificationHelper
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.ChatViewModelLease
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.ui.chat.components.ChatSeenEffect
import com.m57.hermescontrol.ui.chat.components.ComposerDraftBinding
import com.m57.hermescontrol.ui.chat.components.createCameraPhotoUri
import com.m57.hermescontrol.ui.chat.components.rememberPersistentComposerDraft
import com.m57.hermescontrol.ui.chat.components.restoreRejectedComposerDraft
import com.m57.hermescontrol.util.LocaleContextWrapper
import com.m57.hermescontrol.voice.live.CallControlsOnLockScreen
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The assistant gesture's panel: a translucent activity in its own task over whatever app is on screen.
 *
 * It shows the app's one shared chat ([ChatViewModelLease]), so it adds no second chat, socket or call. Nothing of
 * the chat is composed, and nothing is dialed, before the app lock and the phone's lock screen are open.
 */
class AssistantPanelActivity : ComponentActivity() {
    private lateinit var appLock: AppLockController
    private lateinit var viewModel: AssistantPanelViewModel
    private lateinit var controller: AssistantPanelController
    private var baseContextLanguageCode: String = LocaleContextWrapper.SYSTEM_LANGUAGE
    private var isResumed = false
    private var isRejected = false
    private var wasStopped = false
    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            viewModel.isAskingForMic = false
            controller.onMicResult(results[Manifest.permission.RECORD_AUDIO] == true)
        }

    // Registered here and not in the content, so a result also arrives while the app lock covers it.
    private val filePicker =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            val context = applicationContext
            controller.onPickResult(if (uris.isEmpty()) null else suspend { readPanelPicks(context, uris) })
        }
    private val camera =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            val context = applicationContext
            val photo = viewModel.cameraPhoto
            viewModel.cameraPhoto = null
            controller.onPickResult(if (taken) suspend { readPanelPhoto(context, photo) } else null)
        }

    override fun attachBaseContext(base: Context) {
        val code =
            runCatching { AuthManager.getAppLanguage() }
                .getOrDefault(LocaleContextWrapper.SYSTEM_LANGUAGE)
        baseContextLanguageCode = code
        super.attachBaseContext(LocaleContextWrapper.wrapWithCode(base, code))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val provider = ViewModelProvider(this)
        viewModel = provider[AssistantPanelViewModel::class.java]
        controller = viewModel.controller(provider[ChatViewModelLease::class.java])
        appLock =
            AppLockController(this, onScreenOff = {
                // A gesture from before the screen went off must not start a call after unlock.
                AssistantGestures.cancelPending()
                viewModel.launchedByGesture = false
                controller.onScreenOff(
                    callControlsVisible = CallControlsOnLockScreen.areVisible(this),
                )
            })
        if (savedInstanceState == null) {
            if (isCaptureReturn(intent) || !isFreshGesture(intent)) {
                // A capture only returns an existing panel. A rejected gesture must not create one either.
                isRejected = true
                finishAndRemoveTask()
                return
            }
            viewModel.launchedByGesture = true
            AssistantLauncher.onPanelOpened?.invoke()
            askToUnlockPhone()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { askForMicWhenRequested() }
        }
        // Also while stopped: a panel that stayed away too long closes itself.
        lifecycleScope.launch {
            controller.exit.filterNotNull().collect { closePanel(handOver = it == PanelStopAction.HAND_OVER) }
        }
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        setContent { ThemedPanel() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (isFinishing || isRejected) return
        val captureReturn = isCaptureReturn(intent)
        if (!captureReturn && !isFreshGesture(intent)) {
            // Android may raise a task just to deliver the stale intent. Leave a visible panel alone.
            if (wasStopped) moveTaskToBack(true)
            return
        }
        setIntent(intent)
        if (captureReturn) return
        viewModel.launchedByGesture = true
        AssistantLauncher.onPanelOpened?.invoke()
        if (!AssistantLauncher.opensPanel()) {
            AssistantLauncher.launchFullApp(this)
            closePanel(handOver = true)
            return
        }
        askToUnlockPhone()
        controller.onGesture()
    }

    override fun onStart() {
        window.decorView.visibility = View.VISIBLE
        super.onStart()
        controller.onBack()
        AssistantPanelPresence.show(controller, owner = this)
    }

    override fun onResume() {
        super.onResume()
        wasStopped = false
        appLock.resume()
        isResumed = true
        AppForegroundHosts.onResumed(this, isMain = false)
        HermesWsClient.setCanAlert(NotificationManagerCompat.from(this).areNotificationsEnabled())
        NotificationHelper.setAppForeground(this, true)
        ExternalActivityLifecycleGuard.onHostResumed()
        NotificationHelper.stop(this)
        updateGate()
    }

    override fun onPause() {
        isResumed = false
        appLock.pause()
        ExternalActivityLifecycleGuard.onHostPaused()
        updateGate()
        // Keeps the connection for a reply that is still running, as in the full app.
        NotificationHelper.start(this)
        super.onPause()
    }

    override fun onStop() {
        wasStopped = true
        val isScreenOn = getSystemService(PowerManager::class.java).isInteractive
        if (isScreenOffOrLocked()) GestureScreen.clear()
        val capturing = controller.isCapturing
        val away =
            when {
                controller.isPicking -> PanelAway.PICKING
                !isScreenOn || isPhoneLocked() -> PanelAway.LOCKED
                else -> PanelAway.AUTHENTICATING
            }
        val stopAction =
            panelStopAction(
                isChangingConfigurations = isChangingConfigurations,
                isScreenOn = isScreenOn,
                isDeviceLocked = isPhoneLocked(),
                isAuthenticating =
                    viewModel.isAskingForMic || appLock.session.pendingAuth != null ||
                        appLock.session.credentialRequest != null,
                isMainResumed = AppForegroundHosts.isMainResumed,
                isPicking = controller.isPicking,
                isCapturing = capturing,
                callControlsVisible = CallControlsOnLockScreen.areVisible(this),
                hasLiveCall =
                    controller.chat.value
                        ?.call
                        ?.value
                        ?.isActive == true,
            )
        appLock.stop()
        val leftApp = AppForegroundHosts.onStopped(this)
        if (!isChangingConfigurations && leftApp) NotificationHelper.setAppForeground(this, false)
        AssistantPanelPresence.hide(this)
        when (stopAction) {
            // A capture keeps the call without the away timer: that timer would close the panel, and the picture
            // brings it back itself.
            PanelStopAction.KEEP -> if (!isChangingConfigurations && !capturing) controller.onAway(away)

            PanelStopAction.CLOSE -> closePanel(handOver = false)

            PanelStopAction.HAND_OVER -> closePanel(handOver = true)
        }
        if (capturing && !isChangingConfigurations && !isFinishing) launchScreenCapture()
        super.onStop()
    }

    override fun onDestroy() {
        appLock.destroy()
        if (isFinishing && !isRejected) GestureScreen.clear()
        super.onDestroy()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        HermesWsClient.noteUserInteraction()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The phone can unlock without another onResume.
        updateGate()
    }

    /** Asks once per request: a rotation behind the system dialog must not ask again and read that as a refusal. */
    private suspend fun askForMicWhenRequested() {
        controller.state.map { it.requestMic }.distinctUntilChanged().collect { requested ->
            if (!requested || viewModel.isAskingForMic) return@collect
            viewModel.isAskingForMic = true
            micPermission.launch(
                buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    // The call's notification carries Mute and Hang up.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }.toTypedArray(),
            )
        }
    }

    /** Opens the camera or a picker. The panel keeps its call until the result or [PanelAway.PICKING]'s limit. */
    private fun pick(kind: PanelPick) {
        if (kind == PanelPick.SCREEN) {
            captureScreen()
            return
        }
        if (!controller.beginPick()) return
        try {
            launchExternalActivityWithLease(this) {
                when (kind) {
                    PanelPick.CAMERA -> {
                        val photo = createCameraPhotoUri(this)
                        viewModel.cameraPhoto = photo
                        camera.launch(photo)
                    }

                    PanelPick.PHOTOS -> {
                        filePicker.launch("image/*")
                    }

                    PanelPick.FILES -> {
                        filePicker.launch("*/*")
                    }

                    PanelPick.SCREEN -> {
                        return@launchExternalActivityWithLease
                    }
                }
            }
        } catch (e: java.io.IOException) {
            Log.w("AssistantPanel", "Could not create a camera image", e)
            controller.onPickFailed()
        } catch (e: android.content.ActivityNotFoundException) {
            onPickerUnavailable(e)
        } catch (e: SecurityException) {
            onPickerUnavailable(e)
        } catch (e: IllegalArgumentException) {
            onPickerUnavailable(e)
        } catch (e: IllegalStateException) {
            onPickerUnavailable(e)
        }
    }

    private fun onPickerUnavailable(error: RuntimeException) {
        Log.w("AssistantPanel", "Could not open the camera or a picker", error)
        controller.onPickFailed()
    }

    /**
     * Adds the picture that came with the gesture as a chip. Without one, hides the panel, takes one screenshot of the
     * app underneath and comes back with it. The call is not touched.
     */
    private fun captureScreen(shortcut: GestureScreen.Picture? = null) {
        val screenAvailable = canOfferScreenCapture(AssistantService.isActive(this), !isScreenOffOrLocked())
        if (appLock.session.policy.blocked || !screenAvailable) {
            if (shortcut == null) controller.failScreenCapture()
            return
        }
        val expected = shortcut ?: GestureScreen.preview.value
        if (!controller.beginCapture(heldPicture = expected != null)) return
        val appContext = applicationContext
        if (expected != null) {
            deliverScreenCapture(appContext, GestureScreen.takePicture(SystemClock.elapsedRealtime(), expected))
            return
        }
        ScreenCaptures.arm(
            onBytes = { bytes -> deliverScreenCapture(appContext, bytes) },
            onDone = { bringAssistantPanelBack(appContext) },
        )
        window.decorView.visibility = View.INVISIBLE
        val hidden = moveTaskToBack(true)
        if (!hidden && controller.isCapturing) {
            window.decorView.visibility = View.VISIBLE
            controller.onCaptureResult(null)
            ScreenCaptures.abandon(bringBack = false)
        }
    }

    /** Asks for the picture once the panel is no longer the focused activity, so the shot is the app underneath. */
    private fun launchScreenCapture() {
        if (!ScreenCaptures.markLaunch()) return
        Handler(Looper.getMainLooper()).postDelayed(
            { requestScreenCapture() },
            SCREEN_CAPTURE_SETTLE_MS,
        )
    }

    private fun requestScreenCapture() {
        if (isFinishing || !controller.isCapturing) return
        if (isScreenOffOrLocked()) {
            controller.onCaptureResult(null)
            ScreenCaptures.abandon(bringBack = true)
            return
        }
        val token = ScreenCaptures.token()
        val started = token != null && AssistantService.requestScreenCapture(token)
        if (!started) {
            controller.onCaptureResult(null)
            ScreenCaptures.abandon(bringBack = true)
        }
    }

    private fun deliverScreenCapture(
        context: Context,
        bytes: ByteArray?,
    ) {
        val read =
            if (bytes == null || bytes.isEmpty()) {
                null
            } else {
                suspend {
                    readScreenCapture(context, bytes, context.getString(R.string.assistant_panel_screen_name))
                }
            }
        controller.onCaptureResult(read)
    }

    private fun isCaptureReturn(intent: Intent?): Boolean {
        if (intent?.hasExtra(EXTRA_GESTURE) == true) return false
        val flagged = ScreenCaptures.consumeReturn()
        val extra = intent?.getBooleanExtra(EXTRA_SCREEN_CAPTURE_RETURN, false) == true
        return flagged || extra
    }

    private fun isFreshGesture(intent: Intent?): Boolean =
        AssistantGestures.accept(intent?.getLongExtra(EXTRA_GESTURE, 0L) ?: 0L)

    private fun isScreenOffOrLocked(): Boolean =
        !getSystemService(PowerManager::class.java).isInteractive || isPhoneLocked()

    private fun isPhoneLocked(): Boolean = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun askToUnlockPhone() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(this, null)
    }

    private fun updateGate() {
        val locked = appLock.session.policy.blocked || isScreenOffOrLocked()
        if (isResumed && locked) GestureScreen.clear()
        controller.setGate(isResumed && !locked)
    }

    private fun closePanel(handOver: Boolean) {
        if (isFinishing) return
        AssistantGestures.cancelPending()
        GestureScreen.clear()
        // Holds the chat until the full app shows it, even if this activity is destroyed before that one exists.
        if (handOver) ChatViewModelLease.handOver.begin()
        // Nobody is left to take the result, so its hold on the connection ends too.
        if (controller.isPicking) ExternalActivityLifecycleGuard.externalActivityReturned()
        controller.close(handOver)
        AssistantPanelPresence.hide(this)
        finishAndRemoveTask()
    }

    /** Shows this chat, with its call, in the full app. The full app asks for its own unlock. */
    private fun openFullApp() {
        try {
            AssistantLauncher.bringAppToFront(this)
        } catch (_: RuntimeException) {
            // The panel keeps the chat and the call when the app cannot be started.
            Toast.makeText(this, R.string.assistant_panel_open_app_failed, Toast.LENGTH_LONG).show()
            return
        }
        val scope = AuthManager.currentDataScope()
        val sessionId =
            controller.chat.value
                ?.uiState
                ?.value
                ?.currentSessionId
        if (scope != null && sessionId != null) {
            NavigationController.openChatSessionFromShortcut(sessionId, scope)
        } else {
            NavigationController.openPanelDraft(scope)
        }
        closePanel(handOver = true)
    }

    private fun openAppSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        closePanel(handOver = false)
    }

    @Composable
    private fun ThemedPanel() {
        val themePreference by AuthManager.themePreferenceFlow.collectAsState()
        val useDynamicColors by AuthManager.useDynamicColorsFlow.collectAsState()
        val themePreset by AuthManager.themePresetFlow.collectAsState()
        val customTheme by AuthManager.customThemeFlow.collectAsState()
        val chatFontScale by AuthManager.chatFontScaleFlow.collectAsState()
        HermesControlTheme(
            themePreference = themePreference,
            useDynamicColors = useDynamicColors,
            themePreset = themePreset,
            chatFontScale = chatFontScale,
            customTheme = customTheme,
        ) {
            val close = remember { { closePanel(handOver = false) } }
            BackHandler(onBack = close)
            val initState by AuthManager.initializationState.collectAsStateWithLifecycle()
            val isReady = initState == AuthManager.InitializationState.Ready
            LaunchedEffect(isReady) {
                if (!isReady) return@LaunchedEffect
                when {
                    // A cold gesture opens the panel before the setting is readable.
                    !AssistantLauncher.panelEnabled() -> {
                        AssistantLauncher.launchFullApp(this@AssistantPanelActivity)
                        closePanel(handOver = true)
                    }

                    AuthManager.getAppLanguage() != baseContextLanguageCode -> {
                        recreate()
                    }
                }
            }
            val session = appLock.session
            val locked = session.policy.blocked
            val panelState by controller.state.collectAsStateWithLifecycle()
            val shot by GestureScreen.preview.collectAsStateWithLifecycle()
            SideEffect {
                appLock.updateSecureWindow()
                updateGate()
            }
            PanelFrame(
                onClose = close,
                abovePanel = {
                    val picture = shot
                    val panelReady = !locked && isReady && panelState.stage == PanelStage.READY
                    if (panelReady && picture != null &&
                        canOfferScreenCapture(AssistantService.isActive(this), !isScreenOffOrLocked())
                    ) {
                        PanelScreenShortcut(picture) { captureScreen(picture) }
                    }
                },
            ) {
                // Retains typed text behind a lock, but never composes the chat before the first unlock.
                AppLockGate(
                    blocked = locked,
                    retainContent = session.hasOpened,
                    fillScreen = false,
                    content = { UnlockedPanel(initState, close) },
                    lockContent = { LockedPanel(close) },
                )
            }
        }
    }

    @Composable
    private fun LockedPanel(onClose: () -> Unit) {
        val session = appLock.session
        PanelNotice(
            title = stringResource(R.string.app_lock_title),
            message =
                stringResource(
                    when {
                        !session.deviceSecure && isResumed -> R.string.app_lock_unavailable
                        else -> session.error ?: R.string.app_lock_locked
                    },
                ),
            onClose = onClose,
            action =
                stringResource(R.string.app_lock_unlock) to {
                    if (session.credentialRequest == null) appLock.authenticate(AppLockAuthAction.UNLOCK)
                },
        )
    }

    @Composable
    private fun UnlockedPanel(
        initState: AuthManager.InitializationState,
        onClose: () -> Unit,
    ) {
        when (initState) {
            AuthManager.InitializationState.Loading -> {
                PanelNotice(message = stringResource(R.string.voice_live_phase_connecting), onClose = onClose)
            }

            AuthManager.InitializationState.Failed -> {
                PanelNotice(
                    message = stringResource(R.string.auth_init_failed),
                    onClose = onClose,
                    action = stringResource(R.string.action_retry) to { AuthManager.init(applicationContext) },
                    secondaryAction = stringResource(R.string.assistant_panel_open_app) to ::openFullApp,
                )
            }

            AuthManager.InitializationState.Ready -> {
                ReadyPanel(onClose)
            }
        }
    }

    @Composable
    private fun ReadyPanel(onClose: () -> Unit) {
        LaunchedEffect(Unit) {
            if (AssistantLauncher.panelEnabled() && AuthManager.getAppLanguage() == baseContextLanguageCode) {
                controller.start(startCall = viewModel.launchedByGesture)
            }
        }
        val state by controller.state.collectAsStateWithLifecycle()
        val textMode by controller.textOnly.collectAsStateWithLifecycle()
        val chat by controller.chat.collectAsStateWithLifecycle()
        val chatState by (chat?.uiState ?: NO_CHAT).collectAsStateWithLifecycle()
        val streaming by (chat?.streaming ?: NO_STREAM).collectAsStateWithLifecycle()
        // Voice levels arrive many times a second. Only the orb reads them, while it draws.
        val liveCall = (chat?.call ?: NO_CALL).collectAsStateWithLifecycle()
        val call by remember(liveCall) { derivedStateOf { liveCall.value.withoutTicks() } }
        if (chat != null) ChatSeenEffect(chatState.currentSessionId)
        val draft = if (chat != null) chatDraft(chatState) else null

        AssistantPanelContent(
            state = state,
            textMode = textMode,
            input = draft?.input,
            chat = chatState.takeIf { chat != null },
            call = call,
            levels = remember(liveCall) { { liveCall.value.run { PanelOrbLevels(micLevel, assistantLevel) } } },
            reply =
                remember(chatState.messages, streaming.streamingMessage) {
                    latestReply(chatState.messages, streaming.streamingMessage)
                },
            screenCaptureAvailable =
                canOfferScreenCapture(AssistantService.isActive(this), !isScreenOffOrLocked()),
            actions =
                remember(onClose, draft) {
                    PanelActions(
                        onClose = onClose,
                        onOpenApp = ::openFullApp,
                        onOpenSettings = ::openAppSettings,
                        onShowAgents = controller::loadAgents,
                        onSelectAgent = controller::select,
                        onToggleMute = controller::toggleMute,
                        onToggleSpeaker = controller::toggleSpeaker,
                        onStartCall = controller::startCall,
                        onEndCall = controller::endCall,
                        onChooseText = controller::chooseText,
                        onRetry = controller::retry,
                        onSend = {
                            if (draft != null && controller.send(draft.input.text.toString())) draft.accepted()
                        },
                        onPick = ::pick,
                        onRemoveAttachment = controller::removeAttachment,
                        onLoadSkills = controller::loadSkills,
                        onSkill = { skill ->
                            draft?.input?.addSkillText(getString(R.string.assistant_panel_skill_text, skill.name))
                        },
                        onLoadPlugins = controller::loadPlugins,
                        onPlugin = { plugin ->
                            draft?.input?.addSkillText(getString(R.string.assistant_panel_plugin_text, plugin.name))
                        },
                    )
                },
        )
    }

    /**
     * The open chat's own draft, the same one the full app's composer shows. It is stored per agent, gateway and
     * session, so switching leaves it with its agent and coming back restores it.
     */
    @Composable
    private fun chatDraft(chat: ChatUiState): ComposerDraftBinding? {
        val owner = ViewModelProvider(this)[ChatViewModelLease::class.java].openChat ?: return null
        val draft =
            rememberPersistentComposerDraft(
                owner = owner,
                scope = chat.composerScope,
                generation = chat.composerGeneration,
                sessionId = chat.composerDraftSessionId,
                onFailure = owner::reportComposerDraftFailure,
            )
        // A message the gateway refused comes back into the field.
        LaunchedEffect(draft, chat.composerTextToRestore) {
            chat.composerTextToRestore?.let { text ->
                draft.input.restoreRejectedComposerDraft(text)
                owner.consumeComposerTextRestore()
            }
        }
        return draft
    }

    private companion object {
        val NO_CHAT = MutableStateFlow(ChatUiState())
        val NO_STREAM = MutableStateFlow(StreamingState())
        val NO_CALL = MutableStateFlow(VoiceLiveUiState())

        /** Long enough for the panel task to leave the screen before the screenshot is taken. */
        const val SCREEN_CAPTURE_SETTLE_MS = 200L
    }
}
