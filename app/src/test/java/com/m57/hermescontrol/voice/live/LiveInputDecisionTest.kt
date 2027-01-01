package com.m57.hermescontrol.voice.live

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveInputDecisionTest {
    @Test
    fun anEarlyToolCannotSendTheUtteranceThatBecomesALocalCommand() =
        runTest {
            val input = LiveInputDecision()
            val tool = async { input.allowsDelegation() }
            runCurrent()
            advanceTimeBy(10_000)
            assertFalse(tool.isCompleted)

            assertTrue(input.finish { true })
            assertFalse(tool.await())
            assertFalse(input.allowsDelegation())
        }

    @Test
    fun anOrdinaryRequestWaitsForItsFinalTranscript() =
        runTest {
            val input = LiveInputDecision()
            val tool = async { input.allowsDelegation() }
            advanceTimeBy(10_000)
            assertFalse(tool.isCompleted)
            assertFalse(input.finish { false })
            assertTrue(tool.await())
            assertFalse(input.finish { error("A duplicate final event must not execute a command") })
        }

    @Test
    fun aMissingFinalCannotLeaveAToolWaitingOrReviveItLater() =
        runTest {
            val input = LiveInputDecision()
            val tool = async { input.allowsDelegation() }
            runCurrent()
            advanceTimeBy(15_000)
            runCurrent()
            assertTrue("A missing final must release the wait", tool.isCompleted)
            assertFalse(tool.await())
            assertFalse(input.finish { error("An expired turn must not execute a late voice command") })
        }

    @Test
    fun aSupersededInputDropsItsToolAndCannotRunALateCommand() =
        runTest {
            val input = LiveInputDecision()
            val tool = async { input.allowsDelegation() }
            runCurrent()
            input.abandon()
            assertFalse(tool.await())
            assertFalse(input.finish { error("A superseded input must not execute a command") })
        }
}
