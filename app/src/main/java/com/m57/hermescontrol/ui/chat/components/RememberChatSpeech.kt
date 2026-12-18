package com.m57.hermescontrol.ui.chat.components

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.TtsMode
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.session.ActiveSessionHolder
import kotlinx.coroutines.Dispatchers

/**
 * Creates and remembers a screen/list-level [SpeechController] scoped to the active
 * chat session, server endpoint, profile, auth state, and selected [ttsMode].
 *
 * Handles lifecycle events:
 * - Resets (stops playback and cleans cache) on [Lifecycle.Event.ON_STOP]
 * - Resets on composition disposal or when the server endpoint, profile, auth state, mode, or session changes
 */
@Composable
fun rememberChatSpeech(
    ttsMode: TtsMode = TtsMode.GATEWAY,
    synthesizer: SpeechSynthesizer? = null,
    player: SpeechPlayer? = null,
    onError: (() -> Unit)? = null,
): SpeechController {
    val context = LocalContext.current
    val scope = rememberCoroutineScope { Dispatchers.Main.immediate }
    val lifecycleOwner = LocalLifecycleOwner.current
    val errorSynthesisMessage =
        stringResource(
            when (ttsMode) {
                TtsMode.GATEWAY -> R.string.tts_error_synthesis
                TtsMode.ON_DEVICE -> R.string.tts_error_on_device_unavailable
            },
        )

    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()
    val activeSessionId by ActiveSessionHolder.activeSessionId.collectAsStateWithLifecycle()

    val capturedScope = dataScope
    val profile = capturedScope?.activeProfileId
    val scopeKey = dataScope?.inMemoryKey(localKey = activeSessionId ?: "none").orEmpty()

    val useOnDevice = ttsMode == TtsMode.ON_DEVICE && synthesizer == null && player == null
    val deviceEngine =
        remember(useOnDevice, context) {
            if (useOnDevice) DeviceSpeechEngine(context) else null
        }

    val resolvedSynthesizer =
        remember(synthesizer, deviceEngine, dataScope) {
            synthesizer
                ?: deviceEngine
                ?: AndroidSpeechSynthesizer(
                    context = context,
                    api = ApiClient.hermesApi,
                    profile = profile,
                    serviceProvider = { text ->
                        GatewaySpeechConnection
                            .capture(
                                checkNotNull(capturedScope),
                            ).service(speechRequestTimeoutMs(text))
                    },
                )
        }

    val resolvedPlayer =
        remember(player, deviceEngine, context) {
            player ?: deviceEngine ?: AndroidSpeechPlayer(context)
        }

    val controller =
        remember(scope, resolvedSynthesizer, resolvedPlayer, deviceEngine, errorSynthesisMessage) {
            SpeechController(
                scope = scope,
                synthesizer = resolvedSynthesizer,
                player = resolvedPlayer,
                streamingPlayer =
                    if (deviceEngine == null && synthesizer == null && player == null && capturedScope != null) {
                        StreamingSpeechPlayer(
                            frames = { request -> GatewaySpeechConnection.frames(capturedScope, request.text) },
                            cacheFactory = { rate ->
                                openSpeechResource {
                                    SpeechPcmCache(context.cacheDir, rate)
                                }
                            },
                            outputFactory = { rate ->
                                openSpeechResource { AndroidPcmOutput(context, rate) }
                            },
                        )
                    } else {
                        null
                    },
                onError = {
                    onError?.invoke() ?: Toast
                        .makeText(
                            context,
                            errorSynthesisMessage,
                            Toast.LENGTH_SHORT,
                        ).show()
                },
            )
        }

    // Reset when session scope changes (session/profile/server/auth switch)
    DisposableEffect(controller, scopeKey) {
        onDispose {
            controller.reset()
        }
    }

    // Shut down the on-device TTS engine when switching modes or leaving composition
    DisposableEffect(deviceEngine) {
        onDispose {
            deviceEngine?.shutdown()
        }
    }

    // Reset on ON_STOP lifecycle event (and shut down on-device TTS so system engine changes apply on return)
    DisposableEffect(lifecycleOwner, controller, deviceEngine) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    controller.reset()
                    deviceEngine?.shutdown()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            controller.reset()
        }
    }

    return controller
}
