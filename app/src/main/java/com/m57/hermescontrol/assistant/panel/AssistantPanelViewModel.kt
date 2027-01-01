package com.m57.hermescontrol.assistant.panel

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.m57.hermescontrol.AppForegroundHosts
import com.m57.hermescontrol.assistant.ScreenCaptures
import com.m57.hermescontrol.assistant.deleteScreenCaptureFile
import com.m57.hermescontrol.assistant.screenCaptureFileFromUri
import com.m57.hermescontrol.data.config.resolveBaseUrl
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.DatabaseUnavailableException
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.requiresLocalNetworkPermission
import com.m57.hermescontrol.data.remote.safeApiCall
import com.m57.hermescontrol.data.tunnel.SshTunnelController
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.ui.chat.ChatAttachmentTarget
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.ChatViewModel
import com.m57.hermescontrol.ui.chat.ChatViewModelLease
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.voice.audio.CallAudioRoute
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** Keeps the panel's state across rotation. The chat itself lives in [ChatViewModelLease]. */
internal class AssistantPanelViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private var controller: AssistantPanelController? = null

    /** False after process death: nobody asked for a microphone call then. */
    var launchedByGesture = false

    /** True while the system's microphone dialog is open. */
    var isAskingForMic = false

    /** Where the camera app writes its photo. Lost with the process, and so is the pick it belongs to. */
    var cameraPhoto: Uri? = null

    fun controller(lease: ChatViewModelLease): AssistantPanelController =
        controller
            ?: AssistantPanelController(viewModelScope, AndroidPanelBackend(getApplication<Application>(), lease))
                .also { controller = it }

    override fun onCleared() {
        controller?.onCleared()
    }
}

/** The real chat, settings and gateways behind the panel. */
private class AndroidPanelBackend(
    private val app: Application,
    private val lease: ChatViewModelLease,
) : PanelBackend {
    override fun scope(): DataScope? = AuthManager.currentDataScope()

    override val scopeChanges: Flow<Any?> = AuthManager.dataScopeFlow

    override fun isHome(agent: PanelAgentRef): Boolean {
        val scope = scope()
        val chat = lease.openChat
        return scope?.agentRef() == agent &&
            HermesWsClient.isSocketOfCurrentScope &&
            (chat == null || chat.uiState.value.conversationScope == scope)
    }

    override fun initial(): PanelAgentRef? = initialPanelAgent()

    override fun remember(agent: PanelAgentRef) = AuthManager.setAssistantPanelAgent(agent)

    override fun describe(agent: PanelAgentRef): PanelAgent = describePanelAgent(agent)

    override fun canSwitchAgent(): Boolean = !ProfileLock.isLocked

    override fun refusal(agent: PanelAgentRef): PanelProblem? = panelAgentRefusal(agent)

    override suspend fun admissionProblem(agent: PanelAgentRef): PanelProblem? =
        withContext(Dispatchers.IO) {
            val store = AuthManager.serverStore.getLatestState()
            val url =
                store.connectionProfiles
                    .firstOrNull { it.id == agent.connectionProfileId }
                    ?.resolveBaseUrl(store.baseUrl)
            if (url != null &&
                requiresLocalNetworkPermission(Build.VERSION.SDK_INT, url, SshTunnelController.configFor(url)?.host) &&
                !hasPermission(Manifest.permission.ACCESS_LOCAL_NETWORK)
            ) {
                return@withContext PanelProblem.LAN_PERMISSION
            }
            try {
                HermesDatabase.verifyOpen(app)
                null
            } catch (_: DatabaseUnavailableException) {
                PanelProblem.STORAGE
            }
        }

    override suspend fun switchTo(
        agent: PanelAgentRef,
        mayDial: () -> Boolean,
    ): Boolean =
        // The full app keeps its own connection. If it came to the front meanwhile, it needs the one dialed here.
        switchToPanelAgent(agent) { mayDial() || AppForegroundHosts.isMainResumed }

    override suspend fun connectedChat(mayDial: () -> Boolean): PanelChat {
        val chat = lease.chat
        // An idle socket is closed while the app is in the background. connect() ignores a live one.
        withContext(Dispatchers.IO) { if (mayDial()) HermesWsClient.connect() }
        return SharedPanelChat(app, chat)
    }

    override fun chatInCall(): PanelChat? =
        lease.openChat?.takeIf { it.voiceLiveState.value.isActive }?.let {
            // This panel shows the call now, so a hand-over that still waits for the full app is over.
            ChatViewModelLease.handOver.onReceived()
            SharedPanelChat(app, it)
        }

    override suspend fun roster(): List<ProfileInfo> = withContext(Dispatchers.IO) { loadPanelRoster() }

    override fun rows(roster: List<ProfileInfo>): List<PanelAgent> =
        selected()?.let { panelRows(it.connectionProfileId, roster) }.orEmpty()

    override suspend fun otherGatewayAgents(): List<PanelAgent> =
        withContext(Dispatchers.IO) { loadOtherGatewayAgents() }

    override suspend fun skills(): List<Skill> =
        when (val result = withContext(Dispatchers.IO) { safeApiCall { ApiClient.hermesApi.getSkills() } }) {
            is NetworkResult.Success -> result.data.orEmpty()
            is NetworkResult.Failure -> throw IOException(result.error.message)
        }

    /**
     * The hub list for the profile that is selected now, on the gateway the app is connected to. The interceptor
     * adds that profile, the same way it does for skills. [PluginInfo.enabled] is the on/off switch (`runtime_status`
     * enabled, which is also installed). `plugins.manage` only has a free-text status, so it is not used. This never
     * installs, enables, disables or configures a plugin.
     */
    override suspend fun plugins(): List<PluginInfo> =
        when (val result = withContext(Dispatchers.IO) { safeApiCall { ApiClient.hermesApi.getPlugins() } }) {
            is NetworkResult.Success -> result.data.plugins.orEmpty()
            is NetworkResult.Failure -> throw IOException(result.error.message)
        }

    override fun hasMicPermission(): Boolean = hasPermission(Manifest.permission.RECORD_AUDIO)

    override fun isFullAppInFront(): Boolean = AppForegroundHosts.isMainResumed

    override fun isPhoneLocked(): Boolean =
        !app.getSystemService(PowerManager::class.java).isInteractive ||
            app.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun discardScreenCapture(uri: String) {
        screenCaptureFileFromUri(app.cacheDir, uri)?.let { deleteScreenCaptureFile(it) }
    }

    override fun finishScreenCapture(bringBack: Boolean) {
        ScreenCaptures.abandon(bringBack)
    }

    private fun hasPermission(name: String): Boolean =
        ContextCompat.checkSelfPermission(app, name) == PackageManager.PERMISSION_GRANTED
}

private class SharedPanelChat(
    private val app: Application,
    val viewModel: ChatViewModel,
) : PanelChat {
    override val uiState: StateFlow<ChatUiState> = viewModel.uiState
    override val streaming: StateFlow<StreamingState> = viewModel.streamingState
    override val call: StateFlow<VoiceLiveUiState> = viewModel.voiceLiveState
    override val liveEngineWasLimited: Boolean get() = viewModel.voiceLiveStatusWasLimited

    override fun openSession(sessionId: String) = viewModel.switchSession(sessionId)

    override fun openNewChat() = viewModel.startNewChat(null)

    override suspend fun hasLiveEngine(): Boolean {
        withTimeoutOrNull(STATUS_TIMEOUT_MS) { viewModel.voiceLiveStatusSettled.first { it } }
        if (viewModel.voiceLiveStatus.value?.activeLiveEngine == null) {
            // A failed status read also looks like "no engine", so ask once more before saying so.
            withTimeoutOrNull(STATUS_TIMEOUT_MS) { viewModel.refreshVoiceLiveStatus()?.join() }
        }
        return viewModel.voiceLiveStatus.value?.activeLiveEngine != null
    }

    override fun startCall() {
        viewModel.startLiveCallInOpenChat()
        // The phone is held in front of the user, not at the ear. Headphones and Bluetooth keep their route.
        if (viewModel.voiceLiveState.value.audioRoute == CallAudioRoute.EARPIECE && !hasWiredOutput()) {
            viewModel.selectLiveCallAudioRoute(CallAudioRoute.SPEAKER)
        }
    }

    override fun endCall() = viewModel.endLiveCall()

    override suspend fun finishSpokenAttachments() = viewModel.awaitSpokenAttachmentRelease()

    override fun toggleMute() = viewModel.toggleLiveCallMute()

    override fun toggleVoice() = viewModel.toggleLiveCallVoice()

    override fun send(text: String): Boolean = viewModel.sendMessage(text)

    override fun attachmentTarget(): ChatAttachmentTarget? = viewModel.captureAttachmentTarget()

    override fun attach(
        target: ChatAttachmentTarget,
        attachments: List<Attachment>,
    ): Boolean = viewModel.addPastedAttachments(target, attachments)

    override fun removeAttachment(index: Int) = viewModel.removeAttachment(index)

    override fun setVoiceCarriesAttachments(carries: Boolean) {
        viewModel.voiceCarriesAttachments = carries
    }

    override fun clearErrors() {
        viewModel.clearError()
        viewModel.dismissLiveCallError()
        viewModel.uiState.value.replyFailure
            ?.let { viewModel.dismissReplyFailure(it.id) }
    }

    private fun hasWiredOutput(): Boolean =
        app
            .getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type in WIRED_OUTPUTS }

    private companion object {
        const val STATUS_TIMEOUT_MS = 10_000L
        val WIRED_OUTPUTS =
            setOf(
                AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                AudioDeviceInfo.TYPE_USB_HEADSET,
            )
    }
}
