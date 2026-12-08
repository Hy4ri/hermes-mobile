package com.m57.hermescontrol.ui.pet

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PetActivityControllerTest {
    @Test
    fun continuousSignalsMapToExpectedPetState() =
        runTest {
            val controller = PetActivityController(backgroundScope)

            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = true))
            assertEquals(PetState.RUN, controller.state.value)

            controller.onChatSnapshot(
                ChatPetSignals(sessionKey = "s1", isMainTurnBusy = true, isReasoning = true),
            )
            assertEquals(PetState.REVIEW, controller.state.value)

            controller.onChatSnapshot(
                ChatPetSignals(
                    sessionKey = "s1",
                    isMainTurnBusy = true,
                    isReasoning = true,
                    hasRunningTool = true,
                ),
            )
            assertEquals(PetState.RUN, controller.state.value)

            controller.onChatSnapshot(
                ChatPetSignals(
                    sessionKey = "s1",
                    isMainTurnBusy = true,
                    hasRunningTool = true,
                    awaitingInput = true,
                ),
            )
            assertEquals(PetState.WAITING, controller.state.value)
        }

    @Test
    fun toolFailureOrReplyFailureFlashesErrorFor1600Ms() =
        runTest {
            val controller = PetActivityController(backgroundScope)

            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = true))
            controller.onChatSnapshot(
                ChatPetSignals(
                    sessionKey = "s1",
                    isMainTurnBusy = true,
                    latestFailedToolId = "tool-1",
                ),
            )
            assertEquals(PetState.FAILED, controller.state.value)

            advanceTimeBy(1599)
            runCurrent()
            assertEquals(PetState.FAILED, controller.state.value)

            advanceTimeBy(1)
            runCurrent()
            assertEquals(PetState.RUN, controller.state.value)

            // A new replyFailure triggers a fresh error flash.
            controller.onChatSnapshot(
                ChatPetSignals(
                    sessionKey = "s1",
                    isMainTurnBusy = false,
                    latestFailedToolId = "tool-1",
                    replyFailureKey = "err-1",
                ),
            )
            assertEquals(PetState.FAILED, controller.state.value)

            advanceTimeBy(1600)
            runCurrent()
            assertEquals(PetState.IDLE, controller.state.value)
        }

    @Test
    fun turnCompletionFlashesWaveOrCelebrateWhenTodosAllDone() =
        runTest {
            val controller = PetActivityController(backgroundScope)

            // Regular completion -> WAVE for 1600 ms
            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = true))
            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = false))
            assertEquals(PetState.WAVE, controller.state.value)

            advanceTimeBy(1599)
            runCurrent()
            assertEquals(PetState.WAVE, controller.state.value)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(PetState.IDLE, controller.state.value)

            // Completion with all todos done -> JUMP (celebrate) for 2200 ms
            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = true))
            controller.onChatSnapshot(
                ChatPetSignals(sessionKey = "s1", isMainTurnBusy = false, todosAllDone = true),
            )
            assertEquals(PetState.JUMP, controller.state.value)

            advanceTimeBy(2199)
            runCurrent()
            assertEquals(PetState.JUMP, controller.state.value)
            advanceTimeBy(1)
            runCurrent()
            assertEquals(PetState.IDLE, controller.state.value)
        }

    @Test
    fun newFlashReplacesPendingFlashWithoutStaleTimerClearingIt() =
        runTest {
            val controller = PetActivityController(backgroundScope)

            controller.flashJustCompleted(1600)
            assertEquals(PetState.WAVE, controller.state.value)

            // After 1000 ms, replace with error flash (1600 ms).
            advanceTimeBy(1000)
            runCurrent()
            controller.flashError(1600)
            assertEquals(PetState.FAILED, controller.state.value)

            // At t=1600 (when the first flash would have expired), FAILED must still be active.
            advanceTimeBy(600)
            runCurrent()
            assertEquals(PetState.FAILED, controller.state.value)

            // At t=2600 (1600 ms after error flash), FAILED clears.
            advanceTimeBy(1000)
            runCurrent()
            assertEquals(PetState.IDLE, controller.state.value)
        }

    @Test
    fun completionWhileChatHiddenSetsUnreadAndClearsOnReturn() =
        runTest {
            val controller = PetActivityController(backgroundScope)
            controller.setChatVisible(false)

            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = true))
            assertFalse(controller.unread.value)

            controller.onChatSnapshot(ChatPetSignals(sessionKey = "s1", isMainTurnBusy = false))
            assertTrue(controller.unread.value)

            controller.setChatVisible(true)
            assertFalse(controller.unread.value)
        }

    @Test
    fun switchingSessionOrProfileResetsActivityAndCancelsFlash() =
        runTest {
            val controller = PetActivityController(backgroundScope)
            controller.setChatVisible(false)

            controller.onChatSnapshot(ChatPetSignals(sessionKey = "p1:s1", isMainTurnBusy = true))
            controller.onChatSnapshot(ChatPetSignals(sessionKey = "p1:s1", isMainTurnBusy = false))
            assertEquals(PetState.WAVE, controller.state.value)
            assertTrue(controller.unread.value)

            // Switching to another session/profile resets flash, activity, and unread.
            controller.onChatSnapshot(ChatPetSignals(sessionKey = "p2:s2", isMainTurnBusy = false))
            assertEquals(PetState.IDLE, controller.state.value)
            assertFalse(controller.unread.value)
        }
}
