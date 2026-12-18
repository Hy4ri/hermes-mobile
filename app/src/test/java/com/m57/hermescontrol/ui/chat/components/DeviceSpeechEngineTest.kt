package com.m57.hermescontrol.ui.chat.components

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSpeechEngineTest {
    private class FakePlatformTts(
        override val maxSpeechInputLength: Int = 20,
    ) : PlatformTextToSpeech {
        data class SpokenCall(
            val text: String,
            val queueAdd: Boolean,
            val utteranceId: String,
        )

        var onDone: ((String) -> Unit)? = null
        var onError: ((String) -> Unit)? = null
        var failSpeakOnCallIndex: Int? = null
        val spoken = mutableListOf<SpokenCall>()
        var stopCount = 0
        var shutdownCount = 0

        override fun setOnUtteranceProgressListener(
            onDone: (utteranceId: String) -> Unit,
            onError: (utteranceId: String) -> Unit,
        ) {
            this.onDone = onDone
            this.onError = onError
        }

        override fun speak(
            text: String,
            queueAdd: Boolean,
            utteranceId: String,
        ): Boolean {
            val idx = spoken.size
            spoken.add(SpokenCall(text, queueAdd, utteranceId))
            return failSpeakOnCallIndex != idx
        }

        override fun stop() {
            stopCount++
        }

        override fun shutdown() {
            shutdownCount++
        }
    }

    @Test
    fun `chunked playback flushes first chunk, queues rest, and ends only on final chunk`() =
        runTest {
            val fake = FakePlatformTts(maxSpeechInputLength = 15)
            val engine =
                DeviceSpeechEngine(
                    ttsFactory = { onInit ->
                        onInit(true)
                        fake
                    },
                    postToMain = { it() },
                )

            val audio =
                engine.synthesize(
                    SpeechRequest("s1", "m1", "First sentence. Second part. Third."),
                )
            var endedCount = 0
            var errorCount = 0

            engine.play(
                audio = audio,
                onEnded = { endedCount++ },
                onError = { errorCount++ },
            )

            assertEquals(3, fake.spoken.size)
            assertFalse(fake.spoken[0].queueAdd)
            assertTrue(fake.spoken[1].queueAdd)
            assertTrue(fake.spoken[2].queueAdd)

            // Intermediate chunk done must NOT finish playback.
            fake.onDone?.invoke(fake.spoken[0].utteranceId)
            fake.onDone?.invoke(fake.spoken[1].utteranceId)
            assertEquals(0, endedCount)

            // Final chunk done finishes playback once.
            fake.onDone?.invoke(fake.spoken[2].utteranceId)
            assertEquals(1, endedCount)
            assertEquals(0, errorCount)

            // Duplicate final callback is ignored.
            fake.onDone?.invoke(fake.spoken[2].utteranceId)
            assertEquals(1, endedCount)
        }

    @Test
    fun `stale utterance callbacks from stopped playback are ignored after restart`() =
        runTest {
            val fake = FakePlatformTts(maxSpeechInputLength = 100)
            val engine =
                DeviceSpeechEngine(
                    ttsFactory = { onInit ->
                        onInit(true)
                        fake
                    },
                    postToMain = { it() },
                )

            val firstAudio = engine.synthesize(SpeechRequest("s1", "m1", "First message"))
            val secondAudio = engine.synthesize(SpeechRequest("s1", "m2", "Second message"))

            var firstEnded = 0
            var secondEnded = 0
            var secondErrors = 0

            engine.play(firstAudio, onEnded = { firstEnded++ }, onError = {})
            val firstUtteranceId = fake.spoken[0].utteranceId

            engine.stop()
            engine.play(secondAudio, onEnded = { secondEnded++ }, onError = { secondErrors++ })
            val secondUtteranceId = fake.spoken[1].utteranceId

            // Late callbacks from first utterance must not affect second playback.
            fake.onDone?.invoke(firstUtteranceId)
            fake.onError?.invoke(firstUtteranceId)
            assertEquals(0, firstEnded)
            assertEquals(0, secondEnded)
            assertEquals(0, secondErrors)

            fake.onDone?.invoke(secondUtteranceId)
            assertEquals(1, secondEnded)
            assertEquals(0, secondErrors)
        }

    @Test
    fun `init failure shuts down failed instance and retries cleanly on next synthesize`() =
        runTest {
            val instances = mutableListOf<FakePlatformTts>()
            var attempt = 0
            val engine =
                DeviceSpeechEngine(
                    ttsFactory = { onInit ->
                        val instance = FakePlatformTts(maxSpeechInputLength = 100)
                        instances.add(instance)
                        attempt++
                        onInit(attempt > 1)
                        instance
                    },
                    postToMain = { it() },
                )

            try {
                engine.synthesize(SpeechRequest("s1", "m1", "Hello"))
                fail("Expected DeviceTtsUnavailableException on first failed init")
            } catch (_: DeviceTtsUnavailableException) {
                // expected
            }
            assertEquals(1, instances.size)
            assertEquals(1, instances[0].shutdownCount)

            val audio = engine.synthesize(SpeechRequest("s1", "m1", "Hello"))
            assertEquals(2, instances.size)
            assertEquals(0, instances[1].shutdownCount)
            assertTrue(audio is DeviceTextSpeechAudio)
        }

    @Test
    fun `init timeout shuts down stalled engine and late init callback shuts down safely`() =
        runTest {
            var capturedCallback: ((Boolean) -> Unit)? = null
            val fake = FakePlatformTts()
            val engine =
                DeviceSpeechEngine(
                    ttsFactory = { onInit ->
                        capturedCallback = onInit
                        fake
                    },
                    initTimeoutMs = 500L,
                    postToMain = { it() },
                )

            val deferred =
                async {
                    runCatching { engine.synthesize(SpeechRequest("s1", "m1", "Hello")) }
                }
            advanceTimeBy(600L)
            val result = deferred.await()
            assertTrue(result.exceptionOrNull() is DeviceTtsUnavailableException)
            assertEquals(1, fake.shutdownCount)

            // Late callback arriving after timeout must not resurrect the timed-out engine.
            capturedCallback?.invoke(true)
            assertTrue(fake.shutdownCount >= 1)
        }

    @Test
    fun `speak failure mid-queue stops playback and invokes onError`() =
        runTest {
            val fake = FakePlatformTts(maxSpeechInputLength = 10).apply { failSpeakOnCallIndex = 1 }
            val engine =
                DeviceSpeechEngine(
                    ttsFactory = { onInit ->
                        onInit(true)
                        fake
                    },
                    postToMain = { it() },
                )

            val audio = engine.synthesize(SpeechRequest("s1", "m1", "One two. Three four."))
            var errorCount = 0
            engine.play(audio, onEnded = {}, onError = { errorCount++ })

            assertEquals(1, errorCount)
            assertEquals(1, fake.stopCount)
        }

    @Test
    fun `shutdown disposes engine and next synthesize re-initializes fresh instance`() =
        runTest {
            val instances = mutableListOf<FakePlatformTts>()
            val engine =
                DeviceSpeechEngine(
                    ttsFactory = { onInit ->
                        val instance = FakePlatformTts(maxSpeechInputLength = 100)
                        instances.add(instance)
                        onInit(true)
                        instance
                    },
                    postToMain = { it() },
                )

            engine.synthesize(SpeechRequest("s1", "m1", "First"))
            engine.synthesize(SpeechRequest("s1", "m2", "Second"))
            assertEquals(1, instances.size)

            engine.shutdown()
            assertEquals(1, instances[0].shutdownCount)

            engine.synthesize(SpeechRequest("s1", "m3", "After system engine change"))
            assertEquals(2, instances.size)
        }
}
