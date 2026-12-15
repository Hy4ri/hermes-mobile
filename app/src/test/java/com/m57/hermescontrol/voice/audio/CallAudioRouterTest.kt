package com.m57.hermescontrol.voice.audio

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallAudioRouterTest {
    private class FakeCallAudioPlatform(
        var audioMode: Int = AudioManager.MODE_NORMAL,
        var routes: Set<CallAudioRoute> = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
        var active: CallAudioRoute = CallAudioRoute.EARPIECE,
    ) : CallAudioPlatform {
        val modeChanges = mutableListOf<Int>()
        val focusGains = mutableListOf<Int>()
        var abandonCount = 0
        var clearRouteCount = 0
        var focusResult: Int = AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        private var focusListener: ((Int) -> Unit)? = null

        override fun currentMode(): Int = audioMode

        override fun setMode(mode: Int) {
            audioMode = mode
            modeChanges += mode
        }

        override fun requestFocus(
            gain: Int,
            listener: (Int) -> Unit,
        ): Int {
            focusGains += gain
            focusListener = listener
            return focusResult
        }

        override fun abandonFocus() {
            abandonCount += 1
        }

        override fun availableRoutes(): Set<CallAudioRoute> = routes

        override fun activeRoute(): CallAudioRoute = active

        override fun selectRoute(route: CallAudioRoute): Boolean {
            if (route !in routes) return false
            active = route
            return true
        }

        override fun clearRoute() {
            clearRouteCount += 1
        }

        fun triggerFocusChange(change: Int) {
            focusListener?.invoke(change)
        }
    }

    @Test
    fun acquire_requestsExclusiveVoiceFocusInCommunicationMode() {
        val platform = FakeCallAudioPlatform(audioMode = AudioManager.MODE_NORMAL)
        val router = CallAudioRouter(platform)

        assertTrue(router.acquire())

        assertEquals(listOf(AudioManager.MODE_IN_COMMUNICATION), platform.modeChanges)
        assertEquals(listOf(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE), platform.focusGains)
        assertEquals(
            CallAudioRouteState(
                availableRoutes = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
                activeRoute = CallAudioRoute.EARPIECE,
            ),
            router.state.value,
        )
        assertTrue(router.isActive)
    }

    @Test
    fun acquire_isIdempotentWhileCallActive() {
        val platform = FakeCallAudioPlatform()
        val router = CallAudioRouter(platform)

        assertTrue(router.acquire())
        assertTrue(router.acquire())

        assertEquals(listOf(AudioManager.MODE_IN_COMMUNICATION), platform.modeChanges)
        assertEquals(1, platform.focusGains.size)
        assertEquals(AudioManager.MODE_IN_COMMUNICATION, platform.audioMode)
    }

    @Test
    fun acquire_focusDeniedRestoresPreviousModeAndDoesNotMarkActive() {
        val platform =
            FakeCallAudioPlatform(audioMode = AudioManager.MODE_NORMAL).apply {
                focusResult = AudioManager.AUDIOFOCUS_REQUEST_FAILED
            }
        val router = CallAudioRouter(platform)

        assertFalse(router.acquire())

        assertEquals(AudioManager.MODE_NORMAL, platform.audioMode)
        assertEquals(0, platform.abandonCount)
        assertFalse(router.isActive)
    }

    @Test
    fun selectRoute_switchesBetweenEarpieceSpeakerAndBluetooth() {
        val platform =
            FakeCallAudioPlatform(
                routes = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, CallAudioRoute.BLUETOOTH),
            )
        val router = CallAudioRouter(platform)
        assertTrue(router.acquire())

        assertTrue(router.selectRoute(CallAudioRoute.SPEAKER))
        assertEquals(CallAudioRoute.SPEAKER, router.state.value.activeRoute)

        assertTrue(router.selectRoute(CallAudioRoute.BLUETOOTH))
        assertEquals(CallAudioRoute.BLUETOOTH, router.state.value.activeRoute)
        assertEquals(CallAudioRoute.BLUETOOTH, platform.active)

        assertTrue(router.selectRoute(CallAudioRoute.EARPIECE))
        assertEquals(CallAudioRoute.EARPIECE, router.state.value.activeRoute)
    }

    @Test
    fun selectRoute_rejectsUnavailableRouteWithoutChangingState() {
        val platform = FakeCallAudioPlatform()
        val router = CallAudioRouter(platform)
        assertTrue(router.acquire())

        assertFalse(router.selectRoute(CallAudioRoute.BLUETOOTH))

        assertEquals(CallAudioRoute.EARPIECE, router.state.value.activeRoute)
        assertEquals(CallAudioRoute.EARPIECE, platform.active)
    }

    @Test
    fun focusLoss_transientIsIgnoredPermanentInvokesCallbackOnce() {
        val platform = FakeCallAudioPlatform()
        var permanentLosses = 0
        val router = CallAudioRouter(platform, onFocusLostPermanent = { permanentLosses += 1 })
        assertTrue(router.acquire())

        platform.triggerFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        platform.triggerFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
        assertEquals(0, permanentLosses)

        platform.triggerFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(1, permanentLosses)
    }

    @Test
    fun release_restoresPreviousModeAbandonsFocusAndIsIdempotent() {
        val platform =
            FakeCallAudioPlatform(audioMode = AudioManager.MODE_RINGTONE).apply {
                routes = setOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)
                active = CallAudioRoute.SPEAKER
            }
        val router = CallAudioRouter(platform)
        assertTrue(router.acquire())
        assertEquals(CallAudioRoute.SPEAKER, router.state.value.activeRoute)

        router.release()

        assertEquals(AudioManager.MODE_RINGTONE, platform.audioMode)
        assertEquals(1, platform.abandonCount)
        assertEquals(1, platform.clearRouteCount)
        assertFalse(router.isActive)

        router.release()
        assertEquals(1, platform.abandonCount)
        assertEquals(AudioManager.MODE_RINGTONE, platform.audioMode)
    }
}
