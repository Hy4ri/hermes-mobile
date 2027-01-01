package com.m57.hermescontrol.assistant

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantOpeningTest {
    private val waiting = ArrayDeque<Pair<Long, () -> Unit>>()
    private var launches = 0
    private var finished = 0

    private fun opening(opensPanel: Boolean = true) =
        AssistantOpening(
            { delay, action -> waiting += delay to action },
            { launches++ },
            { opensPanel },
            { finished++ },
        )

    private fun runAll() {
        while (waiting.isNotEmpty()) waiting.removeFirst().second()
    }

    @Test
    fun `nothing launches until the session window has had time to show`() {
        opening().start()
        assertEquals(0, launches)
        assertEquals(AssistantOpening.WINDOW_SHOWN_MS, waiting.single().first)
    }

    @Test
    fun `a panel that opened is not launched again and the session ends once`() {
        val opening = opening()
        opening.start()
        waiting.removeFirst().second()
        opening.finish()
        runAll()
        assertEquals(1, launches)
        assertEquals(1, finished)
    }

    @Test
    fun `a dropped launch is tried again, then given up`() {
        opening().start()
        runAll()
        assertEquals(AssistantOpening.MAX_TRIES, launches)
        assertEquals(1, finished)
    }

    @Test
    fun `the full app gets one try`() {
        opening(opensPanel = false).start()
        runAll()
        assertEquals(1, launches)
        assertEquals(1, finished)
    }

    @Test
    fun `a launch that throws does not take the app down and the session still ends once`() {
        // #2174: the attempts run on a bare main-thread handler. A refused startActivity (seen on some
        // builds) must count as a dropped try, not an uncaught crash with nothing in the log.
        val opening =
            AssistantOpening(
                { delay, action -> waiting += delay to action },
                {
                    launches++
                    throw IllegalStateException("startActivity refused")
                },
                { true },
                { finished++ },
            )
        opening.start()
        runAll()
        assertEquals(AssistantOpening.MAX_TRIES, launches)
        assertEquals(1, finished)
    }
}
