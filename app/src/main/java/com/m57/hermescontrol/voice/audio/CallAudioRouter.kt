package com.m57.hermescontrol.voice.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class CallAudioRoute(
    val badge: String,
) {
    EARPIECE("Earpiece"),
    SPEAKER("Speaker"),
    BLUETOOTH("Bluetooth"),
}

data class CallAudioRouteState(
    val availableRoutes: Set<CallAudioRoute> = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
    val activeRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
)

/**
 * Thin seam over the platform audio manager so focus and routing transitions stay unit-testable.
 */
interface CallAudioPlatform {
    fun currentMode(): Int

    fun setMode(mode: Int)

    fun requestFocus(
        gain: Int,
        listener: (Int) -> Unit,
    ): Int

    fun abandonFocus()

    fun playCommandRejected() {}

    fun availableRoutes(): Set<CallAudioRoute>

    fun activeRoute(): CallAudioRoute

    fun selectRoute(route: CallAudioRoute): Boolean

    fun clearRoute()
}

/**
 * Owns call-mode audio focus and communication-device routing for one live voice call.
 *
 * Acquires `MODE_IN_COMMUNICATION` plus `AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE`, exposes the
 * available/active routes through [state], reports permanent focus loss (for example an incoming
 * phone call), and restores the previous audio mode on [release].
 */
class CallAudioRouter(
    private val platform: CallAudioPlatform,
    private val onFocusLostPermanent: () -> Unit = {},
) {
    private val _state = MutableStateFlow(CallAudioRouteState())
    val state: StateFlow<CallAudioRouteState> = _state.asStateFlow()

    @Volatile
    var isActive: Boolean = false
        private set

    private var previousMode: Int? = null
    private var focusHeld: Boolean = false

    fun acquire(): Boolean {
        if (isActive) return true
        val previous = platform.currentMode()
        platform.setMode(AudioManager.MODE_IN_COMMUNICATION)
        val granted =
            platform.requestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE) { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS) onFocusLostPermanent()
            } == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (!granted) {
            platform.setMode(previous)
            return false
        }
        previousMode = previous
        focusHeld = true
        isActive = true
        val routes = platform.availableRoutes()
        val current = platform.activeRoute()
        val initial =
            when {
                current in routes -> current
                CallAudioRoute.BLUETOOTH in routes -> CallAudioRoute.BLUETOOTH
                CallAudioRoute.EARPIECE in routes -> CallAudioRoute.EARPIECE
                else -> routes.firstOrNull() ?: CallAudioRoute.EARPIECE
            }
        if (initial != current) {
            platform.selectRoute(initial)
        }
        _state.value =
            CallAudioRouteState(
                availableRoutes = routes,
                activeRoute = initial,
            )
        return true
    }

    fun selectRoute(route: CallAudioRoute): Boolean {
        if (!isActive) return false
        val routes = platform.availableRoutes()
        if (route !in routes || !platform.selectRoute(route)) {
            _state.value = _state.value.copy(availableRoutes = routes)
            return false
        }
        _state.value = CallAudioRouteState(availableRoutes = routes, activeRoute = route)
        return true
    }

    fun refreshRoutes(): CallAudioRouteState {
        if (!isActive) return _state.value
        val routes = platform.availableRoutes()
        val current = platform.activeRoute()
        val active =
            when {
                current in routes -> current
                CallAudioRoute.BLUETOOTH in routes -> CallAudioRoute.BLUETOOTH
                CallAudioRoute.EARPIECE in routes -> CallAudioRoute.EARPIECE
                else -> routes.firstOrNull() ?: CallAudioRoute.EARPIECE
            }
        if (active != current) platform.selectRoute(active)
        val updated = CallAudioRouteState(availableRoutes = routes, activeRoute = active)
        _state.value = updated
        return updated
    }

    fun playCommandRejected() {
        if (isActive) platform.playCommandRejected()
    }

    fun release() {
        if (!isActive && !focusHeld) return
        val restore = previousMode ?: AudioManager.MODE_NORMAL
        isActive = false
        if (focusHeld) {
            focusHeld = false
            runCatching { platform.abandonFocus() }
        }
        runCatching { platform.clearRoute() }
        previousMode = null
        runCatching { platform.setMode(restore) }
        _state.value = CallAudioRouteState()
    }
}

/** Android [CallAudioPlatform] using `setCommunicationDevice` on API 31+ and legacy SCO on 26-30. */
@Suppress("DEPRECATION")
class AndroidCallAudioPlatform(
    context: Context,
) : CallAudioPlatform {
    private val audioManager = context.applicationContext.getSystemService(AudioManager::class.java)
    private val audioAttributes =
        AudioAttributes
            .Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    private var focusRequest: AudioFocusRequest? = null
    private var focusListener: ((Int) -> Unit)? = null
    private var commandTone: ToneGenerator? = null

    override fun currentMode(): Int = audioManager.mode

    override fun setMode(mode: Int) {
        audioManager.mode = mode
    }

    override fun requestFocus(
        gain: Int,
        listener: (Int) -> Unit,
    ): Int {
        focusListener = listener
        val request =
            AudioFocusRequest
                .Builder(gain)
                .setAudioAttributes(audioAttributes)
                .setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(
                    { change -> focusListener?.invoke(change) },
                    Handler(Looper.getMainLooper()),
                ).build()
        focusRequest = request
        return audioManager.requestAudioFocus(request)
    }

    @Synchronized
    override fun abandonFocus() {
        runCatching { commandTone?.release() }
        commandTone = null
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        focusListener = null
    }

    @Synchronized
    override fun playCommandRejected() {
        if (focusRequest == null) return
        // Local, non-verbal feedback: never ask the provider to speak a retry into the open mic.
        runCatching {
            val tone = commandTone ?: ToneGenerator(AudioManager.STREAM_VOICE_CALL, 75).also { commandTone = it }
            tone.startTone(ToneGenerator.TONE_PROP_NACK)
        }
    }

    override fun availableRoutes(): Set<CallAudioRoute> {
        val routes = linkedSetOf<CallAudioRoute>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            for (device in audioManager.availableCommunicationDevices) {
                device.toCallRoute()?.let { routes += it }
            }
        } else {
            for (device in audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                device.toCallRoute()?.let { routes += it }
            }
        }
        if (routes.isEmpty()) {
            routes += CallAudioRoute.EARPIECE
            routes += CallAudioRoute.SPEAKER
        }
        return routes
    }

    override fun activeRoute(): CallAudioRoute {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return audioManager.communicationDevice?.toCallRoute() ?: CallAudioRoute.EARPIECE
        }
        if (audioManager.isBluetoothScoOn) return CallAudioRoute.BLUETOOTH
        return if (audioManager.isSpeakerphoneOn) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE
    }

    override fun selectRoute(route: CallAudioRoute): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val target =
                audioManager.availableCommunicationDevices.firstOrNull { it.toCallRoute() == route }
                    ?: return false
            return audioManager.setCommunicationDevice(target)
        }
        return when (route) {
            CallAudioRoute.BLUETOOTH -> {
                runCatching { audioManager.startBluetoothSco() }
                audioManager.isBluetoothScoOn = true
                true
            }

            CallAudioRoute.SPEAKER -> {
                runCatching { audioManager.stopBluetoothSco() }
                audioManager.isBluetoothScoOn = false
                audioManager.isSpeakerphoneOn = true
                true
            }

            CallAudioRoute.EARPIECE -> {
                runCatching { audioManager.stopBluetoothSco() }
                audioManager.isBluetoothScoOn = false
                audioManager.isSpeakerphoneOn = false
                true
            }
        }
    }

    override fun clearRoute() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice()
        } else {
            runCatching { audioManager.stopBluetoothSco() }
            audioManager.isBluetoothScoOn = false
            audioManager.isSpeakerphoneOn = false
        }
    }

    private fun AudioDeviceInfo.toCallRoute(): CallAudioRoute? =
        when (type) {
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> CallAudioRoute.EARPIECE
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> CallAudioRoute.SPEAKER
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> CallAudioRoute.BLUETOOTH
            else -> null
        }
}
