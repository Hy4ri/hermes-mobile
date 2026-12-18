package com.m57.hermescontrol.ui.chat.components

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.m57.hermescontrol.ExternalActivityLifecycleGuard
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.VoiceInputMode
import com.m57.hermescontrol.ui.chat.SpeechInputHelper
import com.m57.hermescontrol.ui.chat.VoiceNoteRecorder
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt

class ChatMediaLaunchers(
    val isListening: Boolean = false,
    val isRecordingVoice: Boolean,
    val isVoiceNoteLocked: Boolean,
    val onMicTap: () -> Unit,
    val onCameraTap: () -> Unit,
    val onImageTap: () -> Unit,
    val onFileTap: () -> Unit,
    val onMicHoldStart: () -> Unit = {},
    val onMicHoldEnd: () -> Unit = {},
    val onMicHoldCancel: () -> Unit = {},
    val onMicLock: () -> Unit = {},
    /** Normalized 0–1 mic level while recording; read fresh at draw time. */
    val amplitudeProvider: () -> Float = { 0f },
)

@Composable
fun rememberChatMediaLaunchers(
    inputState: TextFieldState,
    voiceInputMode: VoiceInputMode = VoiceInputMode.GATEWAY,
    onAddAttachment: (uri: String, name: String, mimeType: String, size: Long) -> Unit,
    onAddAttachments: (List<Attachment>) -> Unit,
    onVoiceNoteRecorded: (file: File) -> Unit,
    onShowMessage: (String) -> Unit,
    launchExternalActivity: (() -> Unit) -> Unit,
    isTranscribingVoiceNote: Boolean,
    context: Context = LocalContext.current,
): ChatMediaLaunchers {
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val currentInputState by rememberUpdatedState(inputState)
    val currentVoiceInputMode by rememberUpdatedState(voiceInputMode)
    val currentOnAddAttachment by rememberUpdatedState(onAddAttachment)
    val currentOnAddAttachments by rememberUpdatedState(onAddAttachments)
    val currentOnVoiceNoteRecorded by rememberUpdatedState(onVoiceNoteRecorded)
    val currentOnShowMessage by rememberUpdatedState(onShowMessage)
    val currentLaunchExternalActivity by rememberUpdatedState(launchExternalActivity)

    val sttPermissionDeniedMsg = stringResource(R.string.stt_permission_denied)
    val sttNotAvailableMsg = stringResource(R.string.stt_not_available)
    val micListeningPrompt = stringResource(R.string.chat_mic_listening)
    val cameraErrorMsg = stringResource(R.string.chat_camera_error)
    val voiceRecordFailedMsg = stringResource(R.string.chat_voice_record_failed)

    // Voice-note recorder: in Gateway mode, tap starts a locked recording and
    // press-and-hold starts an unlocked one; both upload the clip to the
    // gateway for server-side transcription via /api/audio/transcribe.
    val voiceNoteRecorder = remember { VoiceNoteRecorder(context) }
    var isListening by remember { mutableStateOf(false) }
    var isRecordingVoice by remember { mutableStateOf(false) }

    // Locked = the recording continues after the finger lifts (tap, or slide
    // up during a hold); the action button then submits it.
    var isVoiceNoteLocked by remember { mutableStateOf(false) }

    // Tracks which tap-initiated flow was waiting on RECORD_AUDIO permission.
    // A prompt opened by a hold stays NONE because the finger has already
    // lifted by the time the dialog finishes.
    var pendingMicAction by remember { mutableStateOf(PendingMicAction.NONE) }

    val haptic = LocalHapticFeedback.current

    fun recordingStarted() {
        isRecordingVoice = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun finishVoiceRecording() {
        val recordedFile = voiceNoteRecorder.stop()
        isRecordingVoice = false
        isVoiceNoteLocked = false
        if (recordedFile != null) {
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            currentOnVoiceNoteRecorded(recordedFile)
        }
    }

    // App-owned max-duration cap: the timer drives the same
    // finishVoiceRecording() path as the hold release, so exactly one code
    // path ever calls stop() — MediaRecorder's own auto-stop used to race
    // the release and discard a valid max-length clip (review, PR #1250).
    LaunchedEffect(isRecordingVoice) {
        if (isRecordingVoice) {
            delay(VoiceNoteRecorder.MAX_DURATION_MS.toLong())
            if (voiceNoteRecorder.isActive) {
                finishVoiceRecording()
            }
        }
    }

    DisposableEffect(voiceNoteRecorder) {
        onDispose {
            voiceNoteRecorder.cancel()
        }
    }

    // On-device speech-to-text launcher (issues #194, #2088)
    val speechLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            isListening = false
            if (result.resultCode == Activity.RESULT_OK) {
                val spokenText =
                    result.data
                        ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                        ?.firstOrNull()
                        .orEmpty()
                if (spokenText.isNotBlank()) {
                    currentInputState.appendSpeechComposerDraft(spokenText)
                }
            }
        }

    fun launchOnDeviceSpeech() {
        if (SpeechInputHelper.isSpeechInputAvailable(context)) {
            val intent = SpeechInputHelper.createSpeechIntent(micListeningPrompt)
            isListening = true
            currentLaunchExternalActivity {
                try {
                    speechLauncher.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    isListening = false
                    currentOnShowMessage(sttNotAvailableMsg)
                }
            }
        } else {
            currentOnShowMessage(sttNotAvailableMsg)
        }
    }

    // Shared RECORD_AUDIO permission launcher for the tap and hold paths.
    val voiceNotePermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            val action = pendingMicAction
            pendingMicAction = PendingMicAction.NONE
            if (!granted) {
                currentOnShowMessage(sttPermissionDeniedMsg)
            } else {
                when (action) {
                    PendingMicAction.TAP_VOICE_NOTE -> {
                        if (voiceNoteRecorder.start()) {
                            recordingStarted()
                            isVoiceNoteLocked = true
                        } else {
                            currentOnShowMessage(voiceRecordFailedMsg)
                        }
                    }

                    PendingMicAction.TAP_ON_DEVICE_STT -> {
                        launchOnDeviceSpeech()
                    }

                    PendingMicAction.NONE -> {}
                }
            }
        }

    // Multi-file picker for attachments (issue #195)
    val filePickerLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.GetMultipleContents(),
        ) { uris: List<Uri> ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            val attachments =
                uris.mapNotNull { uri ->
                    runCatching {
                        var name = uri.lastPathSegment ?: "file"
                        var size = 0L
                        context.contentResolver
                            .query(
                                uri,
                                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                                null,
                                null,
                                null,
                            )?.use { cursor ->
                                if (cursor.moveToFirst()) {
                                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                                }
                            }
                        Attachment(
                            uri = uri.toString(),
                            name = name,
                            mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream",
                            size = size,
                        )
                    }.onFailure { error ->
                        Log.w("ChatScreen", "Skipping unreadable picked attachment", error)
                    }.getOrNull()
                }
            currentOnAddAttachments(attachments)
        }

    // Camera photo launcher (issue #195)
    val cameraLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.TakePicture(),
        ) { success ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            val uri = pendingCameraUri
            pendingCameraUri = null
            if (success && uri != null) {
                try {
                    val fileName =
                        "photo_${
                            SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(
                                Date(),
                            )
                        }.jpg"
                    val inputStream = context.contentResolver.openInputStream(uri)
                    val size = inputStream?.use { it.available().toLong() } ?: 0L
                    currentOnAddAttachment(uri.toString(), fileName, "image/jpeg", size)
                } catch (e: Exception) {
                    Log.e("ChatScreen", "Camera capture failed", e)
                    currentOnShowMessage(cameraErrorMsg)
                }
            }
        }

    val onMicTap: () -> Unit = {
        if (isTranscribingVoiceNote || isListening) {
            // Single-flight: a server transcription or on-device speech dialog
            // already owns the voice pipeline.
        } else if (isVoiceNoteLocked) {
            // The locked recording's action button submits the note.
            finishVoiceRecording()
        } else if (isRecordingVoice) {
            // A tap while recording discards the in-flight voice note.
            voiceNoteRecorder.cancel()
            isRecordingVoice = false
            isVoiceNoteLocked = false
        } else if (currentVoiceInputMode == VoiceInputMode.ON_DEVICE) {
            if (
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            ) {
                launchOnDeviceSpeech()
            } else {
                pendingMicAction = PendingMicAction.TAP_ON_DEVICE_STT
                currentLaunchExternalActivity {
                    voiceNotePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        } else if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            // Tap starts a locked voice note directly: no on-device speech
            // recognizer is involved, so the button works on de-Googled
            // devices and the recording panel exposes Cancel and Send.
            if (voiceNoteRecorder.start()) {
                recordingStarted()
                isVoiceNoteLocked = true
            } else {
                currentOnShowMessage(voiceRecordFailedMsg)
            }
        } else {
            pendingMicAction = PendingMicAction.TAP_VOICE_NOTE
            currentLaunchExternalActivity {
                voiceNotePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val onMicHoldStart: () -> Unit = {
        if (currentVoiceInputMode != VoiceInputMode.GATEWAY) {
            // Hold-to-record is only active in Gateway mode.
        } else if (isTranscribingVoiceNote || isListening) {
            // Single-flight: no new recording while a transcription or dictation runs.
        } else if (voiceNoteRecorder.isActive || isRecordingVoice) {
            // A voice note is already running.
        } else if (
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            if (voiceNoteRecorder.start()) {
                recordingStarted()
            } else {
                currentOnShowMessage(voiceRecordFailedMsg)
            }
        } else {
            // The denial message comes from voiceNotePermissionLauncher's
            // result callback only — showing it here fired it before the
            // dialog even opened (review, PR #1250).
            pendingMicAction = PendingMicAction.NONE
            currentLaunchExternalActivity {
                voiceNotePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    val onMicHoldEnd: () -> Unit = {
        if (voiceNoteRecorder.isActive) {
            finishVoiceRecording()
        }
    }

    val onMicHoldCancel: () -> Unit = {
        if (voiceNoteRecorder.isActive) {
            voiceNoteRecorder.cancel()
        }
        isRecordingVoice = false
        isVoiceNoteLocked = false
    }

    // Locking keeps the recorder running once the finger lifts; only the
    // panel's delete action or the action button can end it then.
    val onMicLock: () -> Unit = {
        if (voiceNoteRecorder.isActive) {
            isVoiceNoteLocked = true
        }
    }

    // Mic-level feed for the recording blob (VoiceMicBlob). MediaRecorder's
    // maxAmplitude is the PEAK since the last read, so this poller must stay
    // the ONLY caller while recording. sqrt compression spreads speech
    // dynamics the way Telegram's RMS/1800 normalization does.
    val recordingAmplitude = remember { mutableStateOf(0f) }
    LaunchedEffect(isRecordingVoice) {
        if (isRecordingVoice) {
            while (isRecordingVoice) {
                recordingAmplitude.value =
                    sqrt(voiceNoteRecorder.currentAmplitude().coerceAtLeast(0) / 32767f)
                delay(AMPLITUDE_POLL_MS)
            }
        } else {
            recordingAmplitude.value = 0f
        }
    }

    val onCameraTap: () -> Unit = {
        try {
            val timeStamp =
                SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val photoFile =
                File.createTempFile("camera_${timeStamp}_", ".jpg", context.cacheDir)
            val uri =
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    photoFile,
                )
            pendingCameraUri = uri
            currentLaunchExternalActivity {
                cameraLauncher.launch(uri)
            }
        } catch (e: Exception) {
            Log.e("ChatScreen", "Camera launch failed", e)
        }
    }

    val onImageTap: () -> Unit = {
        currentLaunchExternalActivity {
            filePickerLauncher.launch("image/*")
        }
    }

    val onFileTap: () -> Unit = {
        currentLaunchExternalActivity {
            filePickerLauncher.launch("*/*")
        }
    }

    return remember(isListening, isRecordingVoice, isVoiceNoteLocked, isTranscribingVoiceNote, voiceInputMode) {
        ChatMediaLaunchers(
            isListening = isListening,
            isRecordingVoice = isRecordingVoice,
            isVoiceNoteLocked = isVoiceNoteLocked,
            onMicTap = onMicTap,
            onCameraTap = onCameraTap,
            onImageTap = onImageTap,
            onFileTap = onFileTap,
            onMicHoldStart = onMicHoldStart,
            onMicHoldEnd = onMicHoldEnd,
            onMicHoldCancel = onMicHoldCancel,
            onMicLock = onMicLock,
            amplitudeProvider = { recordingAmplitude.value },
        )
    }
}

private enum class PendingMicAction {
    NONE,
    TAP_VOICE_NOTE,
    TAP_ON_DEVICE_STT,
}

/** Telegram samples their amplitude pipeline roughly this fast. */
private const val AMPLITUDE_POLL_MS = 60L
