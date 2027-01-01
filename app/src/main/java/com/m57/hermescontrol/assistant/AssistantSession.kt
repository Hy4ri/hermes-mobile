package com.m57.hermescontrol.assistant

import android.app.KeyguardManager
import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.voice.VoiceInteractionSession
import android.util.Log
import androidx.annotation.RequiresApi
import com.m57.hermescontrol.assistant.panel.AssistantPanelPresence
import com.m57.hermescontrol.assistant.panel.bitmapToJpeg
import kotlin.concurrent.thread

private const val TAG = "AssistantSession"

/**
 * Handles one assistant invocation.
 *
 * Assist data (the current app's structure and text) is never collected. The picture Android sends with a gesture is
 * kept by [GestureScreen], in memory only, for the panel's Screen action. It is dropped here when the phone is locked,
 * when the panel is already open, or when the gesture opens the full app instead.
 *
 * A show with the one-time token is the older way to take a picture, which newer Android versions refuse. It does not
 * open the panel or start a call; the panel that asked for the picture is brought back when the attempt ends.
 *
 * [onShow] fires for every invocation; [onHandleAssist] additionally receives the assist data. Both route to the
 * same guarded launch so a gesture opens the app exactly once per session. The deprecated 3-arg [onHandleAssist] is
 * kept so the launch works on every supported API level (the framework's [AssistState] default forwards to it below
 * API 29).
 */
class AssistantSession(
    context: Context,
) : VoiceInteractionSession(context) {
    private val handler = Handler(Looper.getMainLooper())
    private var opening: AssistantOpening? = null
    private var gesture = 0L
    private var captureShow = false
    private var registeredCapture = false
    private var captureFinished = false
    private var pictureTicket: Int? = null
    private var waitingForPicture = false
    private var encodingPicture = false
    private var openingDone = false
    private var left = false
    private var destroyed = false

    override fun onCreate() {
        super.onCreate()
        restoreShowContext()
    }

    override fun onPrepareShow(
        args: Bundle?,
        showFlags: Int,
    ) {
        super.onPrepareShow(args, showFlags)
        captureShow = ScreenCaptures.claim(args?.getString(SCREEN_CAPTURE_TOKEN))
        restoreShowContext()
        if (captureShow) {
            setUiEnabled(false)
        } else if (!left && opening == null && mayKeepPicture()) {
            pictureTicket = GestureScreen.expect(GestureScreenWatch(context))
            waitingForPicture = true
        }
    }

    override fun onShow(
        args: Bundle?,
        showFlags: Int,
    ) {
        super.onShow(args, showFlags)
        if (captureShow) {
            registeredCapture = true
            ScreenCaptures.attachSession(::finishCapture)
            return
        }
        // A gesture during a capture must not open a second panel or start another call.
        if (ScreenCaptures.blocksGesture()) {
            if (!registeredCapture) {
                setUiEnabled(false)
                finish()
            }
            return
        }
        launchHermesAndFinish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onHandleAssist(
        data: Bundle?,
        structure: AssistStructure?,
        content: AssistContent?,
    ) {
        if (captureShow || ScreenCaptures.blocksGesture()) return
        launchHermesAndFinish()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun onHandleAssist(state: AssistState) {
        if (captureShow || ScreenCaptures.blocksGesture()) return
        launchHermesAndFinish()
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        if (captureShow) {
            captureShow = false
            // Whether Android gave a picture at all, and nothing about it.
            Log.i(TAG, "Screen picture: ${if (screenshot == null) "none from Android" else "received"}")
            if (screenshot == null) {
                ScreenCaptures.deliver(null)
                return
            }
            // Off the main thread: copying a hardware bitmap and JPEG passes can stall the UI.
            thread(name = "capture-picture") {
                val bytes = runCatching { bitmapToJpeg(screenshot) }.getOrNull()
                handler.post { if (!destroyed) ScreenCaptures.deliver(bytes) }
            }
            return
        }
        val ticket = pictureTicket?.takeIf { waitingForPicture } ?: return
        waitingForPicture = false
        Log.i(TAG, "Gesture picture: ${if (screenshot == null) "none from Android" else "received"}")
        if (screenshot != null && !isPhoneLocked()) {
            // Off the main thread, so the panel opens smoothly. Keep the session alive until the bitmap is copied.
            encodingPicture = true
            thread(name = "gesture-picture") {
                val bytes = runCatching { bitmapToJpeg(screenshot) }.getOrNull()
                handler.post {
                    // Broadcast receiver registration/cleanup belongs to the session's main thread.
                    if (bytes == null || isPhoneLocked()) {
                        GestureScreen.clear(ticket)
                    } else {
                        GestureScreen.hold(ticket, bytes, SystemClock.elapsedRealtime())
                    }
                    encodingPicture = false
                    if (openingDone && !destroyed) finish()
                }
            }
        } else {
            GestureScreen.clear(ticket)
            if (openingDone && !destroyed) finish()
        }
    }

    override fun onBackPressed() {
        leaveBeforeThePanel()
        super.onBackPressed()
    }

    /** Home and Recents. */
    override fun onCloseSystemDialogs() {
        leaveBeforeThePanel()
        super.onCloseSystemDialogs()
    }

    override fun onHide() {
        leaveBeforeThePanel()
        super.onHide()
    }

    /** The user went away while the panel was still opening, so it must not come up later and start a call. */
    private fun leaveBeforeThePanel() {
        if (captureShow || registeredCapture) return
        if (openingDone || left) return
        left = true
        AssistantGestures.cancel(gesture)
        pictureTicket?.let(GestureScreen::clear)
        pictureTicket = null
        opening?.finish() ?: finish()
    }

    override fun onDestroy() {
        destroyed = true
        // Does nothing once the panel is up. If every attempt was dropped, a late one no longer counts.
        AssistantGestures.cancel(gesture)
        handler.removeCallbacksAndMessages(null)
        if (opening == null || waitingForPicture) pictureTicket?.let(GestureScreen::clear)
        opening?.let { if (AssistantLauncher.onPanelOpened == it::finish) AssistantLauncher.onPanelOpened = null }
        if (registeredCapture) {
            registeredCapture = false
            // The picture never arrived. Fail the attempt and bring the panel back.
            ScreenCaptures.abandon(bringBack = true)
        }
        super.onDestroy()
    }

    private fun finishCapture(bringBack: Boolean) {
        if (captureFinished) return
        captureFinished = true
        captureShow = false
        registeredCapture = false
        if (bringBack) {
            // Not startAssistantActivity: it opens a task of another type, so a second panel without this call.
            runCatching { bringAssistantPanelBack(context) }
        }
        finish()
    }

    private fun launchHermesAndFinish() {
        if (left || opening != null) return
        val ticket = pictureTicket
        gesture =
            AssistantGestures.begin {
                ticket?.let(GestureScreen::clear)
                pictureTicket = null
                waitingForPicture = false
                handler.post { opening?.finish() }
            }
        val started =
            AssistantOpening(
                later = { delayMs, action -> handler.postDelayed(action, delayMs) },
                launch = {
                    if (AssistantGestures.isPending(gesture)) {
                        // #2174: a refused startActivity must not kill the session or the app. Log it with the
                        // stack trace, so a report from an affected device carries the cause instead of only
                        // "Hermes Agent crashed".
                        runCatching { AssistantLauncher.launch(context, gesture) }
                            .onFailure { Log.e(TAG, "assistant launch failed", it) }
                    }
                },
                opensPanel = AssistantLauncher::opensPanel,
                done = {
                    AssistantGestures.cancel(gesture)
                    if (AssistantLauncher.onPanelOpened == opening?.let { it::finish }) {
                        AssistantLauncher.onPanelOpened = null
                    }
                    finishAfterPicture()
                },
            )
        opening = started
        AssistantLauncher.onPanelOpened = started::finish
        started.start()
    }

    /** Ending the session also ends Android's delivery, so a picture still on its way gets a moment. */
    private fun finishAfterPicture() {
        openingDone = true
        if (!waitingForPicture && !encodingPicture) {
            finish()
            return
        }
        // The panel is up. This session's own window must not sit over it.
        setUiEnabled(false)
        if (waitingForPicture && !encodingPicture) {
            handler.postDelayed({ if (!encodingPicture && !destroyed) finish() }, PICTURE_WAIT_MS)
        }
    }

    private fun mayKeepPicture(): Boolean =
        !ScreenCaptures.blocksGesture() && AssistantLauncher.opensPanel() && canPreviewScreen()

    private fun canPreviewScreen(): Boolean = !AssistantPanelPresence.isShowing && !isPhoneLocked()

    private fun isPhoneLocked(): Boolean = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Android reads this before it calls any session, so it is left as the next gesture needs it. */
    private fun restoreShowContext() =
        setDisabledShowContext(
            disabledShowContext(
                allowScreenshot = captureShow || AssistantLauncher.opensPanel(),
                assistFlag = SHOW_WITH_ASSIST,
                screenshotFlag = SHOW_WITH_SCREENSHOT,
            ),
        )

    private companion object {
        const val PICTURE_WAIT_MS = 800L
    }
}
