@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.m57.hermescontrol.assistant.panel

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.CanonicalSessionInfo
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.ui.chat.ChatAttachmentTarget
import com.m57.hermescontrol.ui.chat.ChatMessage
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.ui.chat.MessageRole
import com.m57.hermescontrol.ui.chat.StreamingState
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantPanelControllerTest {
    @Test
    fun `typed turn display phase clears at completion and does not retain stale speaking`() {
        assertEquals(
            VoiceLivePhase.THINKING,
            panelCallPhase(turnBusy = true, callPhase = VoiceLivePhase.LISTENING),
        )
        assertEquals(
            VoiceLivePhase.SPEAKING,
            panelCallPhase(turnBusy = true, callPhase = VoiceLivePhase.SPEAKING),
        )
        assertEquals(
            VoiceLivePhase.SPEAKING,
            panelCallPhase(turnBusy = false, callPhase = VoiceLivePhase.SPEAKING),
        )
        assertEquals(
            VoiceLivePhase.ERROR,
            panelCallPhase(turnBusy = true, callPhase = VoiceLivePhase.ERROR),
        )
        assertEquals(
            VoiceLivePhase.LISTENING,
            panelCallPhase(turnBusy = false, callPhase = VoiceLivePhase.LISTENING),
        )
        assertEquals(
            VoiceLivePhase.IDLE,
            panelCallPhase(turnBusy = true, callPhase = VoiceLivePhase.IDLE),
        )
    }

    @Test
    fun `gesture opens the agent's Bot Chat and calls it there`() =
        runTest {
            val world = FakeWorld(atlas)
            openPanel(world)

            assertEquals(listOf(Call(atlas, "bot-pc-default")), world.chat.calls)
            assertNull("The default agent is not a pick", world.remembered)
        }

    @Test
    fun `switching ends the call before the switch and calls the other agent in its own Bot Chat`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)

            panel.select(world.describe(nova))
            runCurrent()

            assertEquals(listOf("call pc", "end", "switch laptop", "call laptop"), world.log)
            assertEquals(Call(nova, "bot-laptop-default"), world.chat.calls.last())
            assertEquals(nova, world.remembered)
        }

    @Test
    fun `a switch waits until the spoken upload can detach on the session it is leaving`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            val release = CompletableDeferred<Unit>()
            world.chat.noteRelease = true
            world.chat.pendingRelease = release

            panel.select(world.describe(nova))
            runCurrent()
            assertEquals(listOf("call pc", "end"), world.log)

            release.complete(Unit)
            runCurrent()
            assertEquals(listOf("call pc", "end", "release", "switch laptop", "call laptop"), world.log)
        }

    @Test
    fun `rapid switching only ever calls the last agent picked`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            val slowSwitch = CompletableDeferred<Unit>()
            world.switchDelay = slowSwitch

            // The first switch is under way when the user changes their mind twice.
            panel.select(world.describe(nova))
            runCurrent()
            panel.select(world.describe(coder))
            runCurrent()
            panel.select(world.describe(atlas))
            runCurrent()
            assertEquals("No call may run during a switch", 1, world.chat.calls.size)

            slowSwitch.complete(Unit)
            runCurrent()

            assertEquals(atlas, world.selected)
            assertEquals(
                atlas,
                panel.state.value.agent
                    ?.ref,
            )
            assertEquals(listOf(atlas, atlas), world.chat.calls.map { it.agent })
            assertEquals(atlas, world.remembered)
        }

    @Test
    fun `a late roster of the previous agent cannot choose the chat of the next one`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            val lateRoster = CompletableDeferred<Unit>()
            world.rosterDelay = lateRoster

            panel.select(world.describe(nova))
            runCurrent()
            world.rosterDelay = null
            panel.select(world.describe(coder))
            runCurrent()
            lateRoster.complete(Unit)
            runCurrent()

            assertEquals(Call(coder, "bot-pc-coder"), world.chat.calls.last())
            assertFalse(world.chat.opened.contains("bot-laptop-default"))
        }

    @Test
    fun `a failed switch starts no call and sends nothing to the agent that stayed selected`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            world.refuseSwitch = true

            panel.select(world.describe(nova))
            runCurrent()

            assertEquals(PanelStage.BLOCKED, panel.state.value.stage)
            assertEquals(PanelProblem.SWITCH_FAILED, panel.state.value.problem)
            assertEquals(
                nova,
                panel.state.value.agent
                    ?.ref,
            )
            assertFalse(panel.send("for nova only"))
            assertEquals(1, world.chat.calls.size)
            assertTrue(world.chat.sent.isEmpty())
            assertNull(world.remembered)

            world.refuseSwitch = false
            panel.retry()
            runCurrent()
            assertEquals(
                nova,
                world.chat.calls
                    .last()
                    .agent,
            )
        }

    @Test
    fun `an unreachable gateway is reported and never called`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            world.offlineGateways += "laptop"

            panel.select(world.describe(nova))
            advanceUntilIdle()
            runCurrent()
            testScheduler.advanceTimeBy(AssistantPanelController.CONNECT_TIMEOUT_MS + 1)
            runCurrent()

            assertEquals(PanelProblem.OFFLINE, panel.state.value.problem)
            assertEquals(1, world.chat.calls.size)
        }

    @Test
    fun `picking a signed-out gateway keeps the current agent and its call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            world.signedOut += "laptop"

            panel.select(world.describe(nova))
            runCurrent()

            assertEquals(
                PanelProblem.SIGNED_OUT,
                panel.state.value.refused
                    ?.second,
            )
            assertEquals(atlas, world.selected)
            assertEquals(PanelStage.READY, panel.state.value.stage)
            assertTrue(world.chat.call.value.isActive)
            assertEquals(listOf("call pc"), world.log)
        }

    @Test
    fun `after choosing to type, only the user can start a call again`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)

            panel.chooseText()
            panel.select(world.describe(nova))
            runCurrent()
            panel.onGesture()
            panel.retry()
            runCurrent()
            assertEquals("Another agent, a gesture and a retry stay in text mode", 1, world.chat.calls.size)
            assertTrue(panel.textOnly.value)
            assertEquals(nova, world.remembered)

            panel.startCall()
            runCurrent()
            assertFalse(panel.textOnly.value)
            assertEquals(Call(nova, "bot-laptop-default"), world.chat.calls.last())
        }

    @Test
    fun `choosing to type while the panel still opens starts no call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = controllerFor(world, unlocked = false)
            panel.start(startCall = true)
            panel.chooseText()
            panel.onGesture()
            panel.setGate(true)
            runCurrent()

            assertEquals(PanelStage.READY, panel.state.value.stage)
            assertTrue(world.chat.calls.isEmpty())
        }

    @Test
    fun `a missing roster never falls back to another chat`() =
        runTest {
            val world = FakeWorld(atlas)
            world.rosterFails = true
            val panel = controllerFor(world)
            panel.start(startCall = true)
            runCurrent()

            assertEquals(PanelProblem.BOT_CHAT_FAILED, panel.state.value.problem)
            assertTrue(world.chat.calls.isEmpty())
            assertFalse(panel.send("hello"))
        }

    @Test
    fun `nothing is dialed, shown or called while locked`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = controllerFor(world, unlocked = false)
            panel.start(startCall = true)
            panel.onGesture()
            runCurrent()

            assertEquals(0, world.chatsCreated)
            assertNull(panel.chat.value)
            assertNull(panel.state.value.agent)

            panel.setGate(true)
            runCurrent()
            assertEquals(1, world.chat.calls.size)
        }

    @Test
    fun `locking while the chat opens holds the call back until unlock`() =
        runTest {
            val world = FakeWorld(atlas)
            val roster = CompletableDeferred<Unit>()
            world.rosterDelay = roster
            val panel = controllerFor(world)
            panel.start(startCall = true)
            runCurrent()

            panel.setGate(false)
            roster.complete(Unit)
            runCurrent()
            assertTrue(world.chat.calls.isEmpty())
            assertNull(panel.chat.value)

            panel.setGate(true)
            runCurrent()
            assertEquals(1, world.chat.calls.size)
        }

    @Test
    fun `a call that runs in the full app is shown, not doubled or moved`() =
        runTest {
            val world = FakeWorld(atlas)
            world.initial = nova
            world.chat.startCall()
            val panel = openPanel(world)
            panel.onGesture()
            panel.startCall()
            runCurrent()

            assertEquals(1, world.chat.calls.size)
            assertEquals(
                atlas,
                panel.state.value.agent
                    ?.ref,
            )
            assertEquals(listOf("call pc"), world.log)
        }

    @Test
    fun `a repeated gesture keeps the running call and restarts an ended one`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            panel.onGesture()
            runCurrent()
            assertEquals(1, world.chat.calls.size)

            world.chat.endCall()
            panel.onGesture()
            runCurrent()
            assertEquals(2, world.chat.calls.size)
        }

    @Test
    fun `closing ends the call but handing over to the full app keeps it`() =
        runTest {
            val closed = FakeWorld(atlas)
            openPanel(closed).close(handOver = false)
            assertFalse(closed.chat.call.value.isActive)

            val handedOver = FakeWorld(atlas)
            openPanel(handedOver).close(handOver = true)
            assertTrue(handedOver.chat.call.value.isActive)
        }

    @Test
    fun `closing the panel during an active call ends it`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertTrue(world.chat.call.value.isActive)

            panel.close(handOver = false)

            assertFalse(world.chat.call.value.isActive)
            assertEquals(listOf("call pc", "end"), world.log)
        }

    @Test
    fun `muting an active call keeps it and the can't-hear line stays`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertTrue(world.chat.call.value.isActive)
            assertFalse(world.chat.call.value.isMuted)
            panel.toggleMute()
            assertTrue(world.chat.call.value.isActive)
            assertTrue(world.chat.call.value.isMuted)

            val name = "Atlas"
            val phrase = "Muted. $name can't hear you."
            listOf(VoiceLivePhase.LISTENING, VoiceLivePhase.THINKING, VoiceLivePhase.SPEAKING).forEach { phase ->
                world.chat.call.value =
                    world.chat.call.value
                        .copy(phase = phase)
                assertEquals(name, mutedAgentName(name, world.chat.call.value))
                val line = PanelStatus(phrase)
                assertEquals(listOf(line), panelStatusLines(PanelStatus(phase.name, isCallPhase = true), line))
            }
            val failed = PanelStatus("failed", isError = true)
            assertEquals(listOf(failed, PanelStatus(phrase)), panelStatusLines(failed, PanelStatus(phrase)))

            panel.toggleMute()
            assertTrue(world.chat.call.value.isActive)
            assertFalse(world.chat.call.value.isMuted)
            assertNull(mutedAgentName(name, world.chat.call.value))
            assertNull(mutedAgentName(name, VoiceLiveUiState(phase = VoiceLivePhase.IDLE, isMuted = true)))
        }

    @Test
    fun `typing during an active call sends, keeps the call and shows the answer`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertTrue(world.chat.call.value.isActive)
            assertEquals(VoiceLivePhase.LISTENING, world.chat.call.value.phase)

            assertTrue(panel.send("what is two plus two"))
            assertEquals(listOf("what is two plus two"), world.chat.sent)
            assertTrue(world.chat.call.value.isActive)
            assertEquals(VoiceLivePhase.LISTENING, world.chat.call.value.phase)

            val answer = "It is four."
            world.chat.uiState.value =
                world.chat.uiState.value.copy(
                    messages =
                        listOf(
                            ChatMessage(role = MessageRole.USER, content = "what is two plus two"),
                            ChatMessage(role = MessageRole.ASSISTANT, content = answer),
                        ),
                )
            val shown =
                panelTranscriptText(
                    stage = panel.state.value.stage,
                    commandRefused = panel.state.value.commandRefused,
                    captionsWhenTyped = panel.state.value.captionsWhenTyped,
                    call = world.chat.call.value,
                    reply = latestReply(world.chat.uiState.value.messages, streaming = null),
                    refusedText = "no",
                )
            assertEquals(answer, shown)
            assertTrue(world.chat.call.value.isActive)
        }

    @Test
    fun `a panel that is cleared late does not end the next panel's call`() =
        runTest {
            val world = FakeWorld(atlas)
            val old = openPanel(world)
            old.close(handOver = false)
            openPanel(world)

            // The system destroys the first activity only now.
            old.close(handOver = false)

            assertTrue(world.chat.call.value.isActive)
        }

    @Test
    fun `closing during the opening starts no call afterwards`() =
        runTest {
            val world = FakeWorld(atlas)
            val roster = CompletableDeferred<Unit>()
            world.rosterDelay = roster
            val panel = controllerFor(world)
            panel.start(startCall = true)
            runCurrent()

            panel.close(handOver = false)
            roster.complete(Unit)
            runCurrent()

            assertTrue(world.chat.calls.isEmpty())
        }

    @Test
    fun `without a live engine or microphone the chat still takes typed messages`() =
        runTest {
            val world = FakeWorld(atlas)
            world.chat.liveEngine = false
            val panel = openPanel(world)
            assertEquals(PanelCallProblem.NO_ENGINE, panel.state.value.callProblem)
            assertTrue(panel.send("typed"))

            world.chat.liveEngine = true
            world.micAllowed = false
            panel.retry()
            runCurrent()
            assertTrue(panel.state.value.requestMic)
            panel.onMicResult(granted = false)
            assertEquals(PanelCallProblem.MIC_DENIED, panel.state.value.callProblem)
            assertTrue(panel.send("typed again"))
            assertTrue(world.chat.calls.isEmpty())

            world.micAllowed = true
            panel.onMicResult(granted = true)
            runCurrent()
            assertEquals(1, world.chat.calls.size)
        }

    @Test
    fun `text goes only to the agent shown and commands cannot leave the Bot Chat`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertFalse(panel.send("/new"))
            assertTrue(panel.state.value.commandRefused)

            // Something else in the app moved to another agent behind the panel.
            world.selected = nova
            assertFalse(panel.send("for atlas"))

            assertTrue(world.chat.sent.isEmpty())
            assertEquals(PanelStage.BLOCKED, panel.state.value.stage)
        }

    @Test
    fun `ending the call while it is still starting does not turn the microphone on`() =
        runTest {
            val opening = FakeWorld(atlas)
            val roster = CompletableDeferred<Unit>()
            opening.rosterDelay = roster
            val whileOpening = controllerFor(opening)
            whileOpening.start(startCall = true)
            runCurrent()
            assertEquals(PanelStage.OPENING, whileOpening.state.value.stage)

            whileOpening.endCall()
            roster.complete(Unit)
            runCurrent()

            assertEquals(PanelStage.READY, whileOpening.state.value.stage)
            assertTrue(opening.chat.calls.isEmpty())

            val waitingEngine = FakeWorld(atlas)
            val engine = CompletableDeferred<Unit>()
            waitingEngine.chat.engineDelay = engine
            val whileChecking = controllerFor(waitingEngine)
            whileChecking.start(startCall = true)
            runCurrent()
            assertEquals(PanelStage.READY, whileChecking.state.value.stage)
            assertTrue(waitingEngine.chat.calls.isEmpty())

            whileChecking.endCall()
            engine.complete(Unit)
            runCurrent()

            assertTrue(waitingEngine.chat.calls.isEmpty())
            assertFalse(waitingEngine.chat.call.value.isActive)
        }

    @Test
    fun `a microphone grant after ending the call does not start it, a later tap does`() =
        runTest {
            val world = FakeWorld(atlas)
            world.micAllowed = false
            val panel = controllerFor(world)
            panel.start(startCall = true)
            runCurrent()
            assertTrue(panel.state.value.requestMic)

            panel.endCall()
            world.micAllowed = true
            panel.onMicResult(granted = true)
            runCurrent()

            assertTrue(world.chat.calls.isEmpty())
            assertFalse(panel.state.value.requestMic)

            panel.startCall()
            runCurrent()
            assertEquals(1, world.chat.calls.size)
            assertTrue(world.chat.call.value.isActive)

            panel.endCall()
            assertFalse(world.chat.call.value.isActive)
        }

    @Test
    fun `a restored panel opens the chat without calling`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = controllerFor(world)
            panel.start(startCall = false)
            runCurrent()

            assertEquals(PanelStage.READY, panel.state.value.stage)
            assertTrue(world.chat.calls.isEmpty())
        }
}

class AssistantPanelLifecycleTest {
    /** Each place where opening another agent can be waiting, and how the wait ends. */
    private enum class Wait(
        val hold: (FakeWorld, CompletableDeferred<Unit>) -> Unit,
    ) {
        ADMISSION({ world, delay -> world.admissionDelay = delay }),
        SWITCH({ world, delay -> world.switchDelay = delay }),
        CONNECT({ world, delay -> world.connectDelay = delay }),
        ROSTER({ world, delay -> world.rosterDelay = delay }),
        SESSION({ world, _ -> world.chat.sessionsOpenAtOnce = false }),
        ENGINE({ world, delay -> world.chat.engineDelay = delay }),
        ;

        fun finish(
            world: FakeWorld,
            delay: CompletableDeferred<Unit>,
        ) {
            delay.complete(Unit)
            if (this == SESSION) {
                world.chat.sessionsOpenAtOnce = true
                world.chat.uiState.value =
                    world.chat.uiState.value
                        .copy(isSessionReady = true)
            }
        }
    }

    @Test
    fun `closing at any point of a switch dials, opens and calls nothing afterwards`() =
        runTest {
            for (wait in Wait.entries) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                val delay = CompletableDeferred<Unit>()
                wait.hold(world, delay)
                panel.select(world.describe(nova))
                runCurrent()

                panel.close(handOver = false)
                val dials = world.dials
                val opened = world.chat.opened.toList()
                val shown = panel.state.value
                wait.finish(world, delay)
                runCurrent()

                assertEquals("$wait dialed", dials, world.dials)
                assertEquals("$wait opened a chat", opened, world.chat.opened)
                assertEquals("$wait called", 1, world.chat.calls.size)
                assertEquals("$wait changed the panel", shown, panel.state.value)
                assertNull("$wait published a chat", panel.chat.value)
                assertNull("$wait remembered a pick that never opened", world.remembered.takeIf { wait != Wait.ENGINE })
            }
        }

    @Test
    fun `locking at any point of a switch dials, opens and calls nothing until unlock`() =
        runTest {
            for (wait in Wait.entries) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                val delay = CompletableDeferred<Unit>()
                wait.hold(world, delay)
                panel.select(world.describe(nova))
                runCurrent()

                panel.setGate(false)
                val dials = world.dials
                val opened = world.chat.opened.toList()
                val shown = panel.state.value
                wait.finish(world, delay)
                runCurrent()
                testScheduler.advanceTimeBy(120_000)
                runCurrent()

                assertEquals("$wait dialed", dials, world.dials)
                assertEquals("$wait opened a chat", opened, world.chat.opened)
                assertEquals("$wait called", 1, world.chat.calls.size)
                assertEquals("$wait changed the panel", shown, panel.state.value)

                panel.setGate(true)
                runCurrent()
                assertEquals("$wait did not resume", PanelStage.READY, panel.state.value.stage)
                assertEquals(Call(nova, "bot-laptop-default"), world.chat.calls.last())
                assertEquals("$wait called twice", 2, world.chat.calls.size)
            }
        }

    @Test
    fun `a new login or server address drops the open chat, its call and its messages`() =
        runTest {
            val changes =
                mapOf<String, (FakeWorld) -> Unit>(
                    "login" to { it.login++ },
                    "endpoint" to { it.endpoint = "https://moved.test" },
                )
            for ((name, change) in changes) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                val firstChat = world.chat.uiState.value.conversationScope

                change(world)
                assertFalse("$name: a message reached the old chat", panel.send("written before the change"))
                runCurrent()

                assertFalse("$name: the call survived", world.chat.call.value.isActive)
                assertEquals("$name: no call may start by itself", 1, world.chat.calls.size)
                assertEquals("$name: not re-homed", listOf("call pc", "end", "switch pc"), world.log)
                assertEquals(PanelStage.READY, panel.state.value.stage)
                assertFalse(firstChat == world.chat.uiState.value.conversationScope)
                assertTrue(world.chat.sent.isEmpty())
            }
        }

    @Test
    fun `a chat kept through a login in the full app is not reused`() =
        runTest {
            val world = FakeWorld(atlas)
            world.chat.openSession("bot-pc-default")
            world.login++
            world.chat.reconnectAfterLogin()

            openPanel(world)

            assertEquals(listOf("switch pc", "call pc"), world.log)
        }

    @Test
    fun `a call goes on while the phone is locked and is on the panel after unlock`() =
        runTest {
            for (phase in listOf(VoiceLivePhase.LISTENING, VoiceLivePhase.CONNECTING)) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                val call = VoiceLiveUiState(phase = phase, isMuted = true)
                world.chat.call.value = call

                lock(world, panel)
                world.chat.dropConnection()
                testScheduler.advanceTimeBy(3_600_000)
                runCurrent()
                assertEquals("The lock changed the call", call, world.chat.call.value)
                assertEquals("Nothing is dialed by the panel behind the lock", 0, world.dials)
                assertNull(panel.exit.value)

                unlock(world, panel)
                testScheduler.advanceTimeBy(60_000)
                runCurrent()
                assertEquals(call, world.chat.call.value)
                assertEquals(1, world.dials)
                assertEquals(1, world.chat.calls.size)
                assertEquals(PanelStage.READY, panel.state.value.stage)
                assertNull(panel.exit.value)
            }
        }

    @Test
    fun `hanging up on the lock screen leaves the chat, and only a tap calls again`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            lock(world, panel)
            // The notification acts on the call itself, not on the panel.
            world.chat.endCall()

            unlock(world, panel)
            runCurrent()
            assertEquals(PanelStage.READY, panel.state.value.stage)
            assertEquals(world.chat, panel.chat.value)
            assertEquals("Unlocking must not call", 1, world.chat.calls.size)

            panel.startCall()
            runCurrent()
            assertEquals(2, world.chat.calls.size)
        }

    @Test
    fun `no call or agent switch starts behind the lock`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            world.chat.endCall()
            lock(world, panel)
            world.log.clear()

            panel.startCall()
            panel.select(world.describe(nova))
            runCurrent()

            assertTrue("${world.log}", world.log.isEmpty())
            assertEquals(1, world.chat.calls.size)
        }

    @Test
    fun `an unlocked phone without the panel in front ends the call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            lock(world, panel)
            testScheduler.advanceTimeBy(60_000)

            world.phoneLocked = false
            testScheduler.advanceTimeBy(8_000)
            runCurrent()
            assertTrue(world.chat.call.value.isActive)
            assertNull(panel.exit.value)

            // Locked again in time: the count starts over.
            world.phoneLocked = true
            testScheduler.advanceTimeBy(60_000)
            world.phoneLocked = false
            testScheduler.advanceTimeBy(8_000)
            runCurrent()
            assertTrue(world.chat.call.value.isActive)

            testScheduler.advanceTimeBy(3_000)
            runCurrent()
            assertFalse(world.chat.call.value.isActive)
            assertEquals(PanelStopAction.CLOSE, panel.exit.value)
        }

    @Test
    fun `an app lock that stays up after the phone unlocks still ends the call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            lock(world, panel)

            // The activity starts, but the app lock keeps the gate shut.
            world.phoneLocked = false
            panel.onBack()
            testScheduler.advanceTimeBy(8_000)
            runCurrent()
            assertTrue(world.chat.call.value.isActive)
            assertNull(panel.exit.value)

            testScheduler.advanceTimeBy(3_000)
            runCurrent()
            assertFalse(world.chat.call.value.isActive)
            assertEquals(PanelStopAction.CLOSE, panel.exit.value)
        }

    @Test
    fun `opening the gate after unlock keeps the call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            lock(world, panel)
            world.phoneLocked = false
            panel.onBack()
            testScheduler.advanceTimeBy(8_000)
            panel.setGate(true)
            testScheduler.advanceTimeBy(30_000)
            runCurrent()

            assertTrue(world.chat.call.value.isActive)
            assertNull(panel.exit.value)
        }

    @Test
    fun `the full app in front after unlock takes the call over`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            lock(world, panel)
            world.phoneLocked = false
            world.fullAppInFront = true
            testScheduler.advanceTimeBy(2_000)
            runCurrent()

            assertEquals(PanelStopAction.HAND_OVER, panel.exit.value)
            panel.close(handOver = true)
            assertTrue(world.chat.call.value.isActive)
        }

    @Test
    fun `a call that did not start before the lock does not start by itself after it`() =
        runTest {
            for (wait in Wait.entries) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                val delay = CompletableDeferred<Unit>()
                wait.hold(world, delay)
                panel.select(world.describe(nova))
                runCurrent()

                panel.setGate(false)
                panel.onScreenOff()
                wait.finish(world, delay)
                panel.setGate(true)
                runCurrent()

                assertEquals("$wait", PanelStage.READY, panel.state.value.stage)
                assertEquals("$wait opened the microphone after the lock", 1, world.chat.calls.size)
            }
        }

    @Test
    fun `a panel opened from the lock screen still calls after the unlock it waits for`() =
        runTest {
            val world = FakeWorld(atlas)
            world.phoneLocked = true
            val panel = controllerFor(world, unlocked = false)
            panel.start(startCall = true)
            // The lock screen covers and stops the panel before the user entered the code.
            panel.onAway(PanelAway.LOCKED)
            testScheduler.advanceTimeBy(60_000)
            assertNull(panel.exit.value)

            unlock(world, panel)
            runCurrent()
            assertEquals(1, world.chat.calls.size)

            // The same for a gesture on the lock screen while an older panel waits behind it.
            world.chat.endCall()
            lock(world, panel)
            panel.onGesture()
            panel.onAway(PanelAway.LOCKED)
            unlock(world, panel)
            runCurrent()
            assertEquals(2, world.chat.calls.size)
        }

    @Test
    fun `unlocking reconnects the chat that is shown`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            panel.setGate(false)
            panel.onScreenOff()
            world.chat.dropConnection()
            runCurrent()
            assertEquals("Nothing is dialed behind the lock", 0, world.dials)

            panel.setGate(true)
            runCurrent()
            assertEquals(1, world.dials)
        }

    @Test
    fun `a reconnect that the lock interrupts does not dial`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            panel.setGate(false)
            world.chat.dropConnection()
            val delay = CompletableDeferred<Unit>()
            world.connectDelay = delay
            panel.setGate(true)
            runCurrent()

            panel.setGate(false)
            delay.complete(Unit)
            runCurrent()
            assertEquals(0, world.dials)
        }

    @Test
    fun `adopting a running call connects its chat`() =
        runTest {
            val world = FakeWorld(atlas)
            world.chat.startCall()
            world.chat.dropConnection()

            openPanel(world)
            runCurrent()

            assertEquals(1, world.dials)
            assertEquals(1, world.chat.calls.size)
        }

    @Test
    fun `a leftover panel that is cleared late leaves the full app's call alone`() =
        runTest {
            val inFront = FakeWorld(atlas)
            val covered = openPanel(inFront)
            inFront.fullAppInFront = true
            covered.onCleared()
            assertTrue(inFront.chat.call.value.isActive)

            // The full app started its own call while this panel was away without one, and went to the background.
            val later = FakeWorld(atlas)
            val leftover = openPanel(later)
            later.chat.endCall()
            lock(later, leftover)
            later.chat.startCall()
            leftover.onCleared()
            assertTrue(later.chat.call.value.isActive)

            // The panel's own call still ends with it.
            val own = FakeWorld(atlas)
            openPanel(own).onCleared()
            assertFalse(own.chat.call.value.isActive)
        }
}

class AssistantPanelAttachmentTest {
    private val photo = PanelPicked(listOf(Attachment("file:///photo", "photo.jpg", "image/jpeg")))

    /** The camera or a picker covers the panel. */
    private fun leaveForPicker(panel: AssistantPanelController) {
        assertTrue(panel.beginPick())
        panel.setGate(false)
        panel.onAway(PanelAway.PICKING)
    }

    @Test
    fun `locking during a picker ends the call when its controls cannot be shown`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForPicker(panel)
            assertTrue(world.chat.call.value.isActive)
            panel.onScreenOff(callControlsVisible = false)
            assertFalse(world.chat.call.value.isActive)
        }

    @Test
    fun `locking an idle panel without call controls keeps its unsent screen picture and starts no call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            world.chat.endCall()
            world.chat.uiState.value =
                world.chat.uiState.value
                    .copy(pendingAttachments = listOf(screenShot))
            panel.setGate(false)
            panel.onGesture()
            panel.onScreenOff(callControlsVisible = false)
            unlock(world, panel)
            runCurrent()

            assertNull(panel.exit.value)
            assertEquals(listOf(screenShot), world.chat.uiState.value.pendingAttachments)
            assertTrue(world.discarded.isEmpty())
            assertEquals("The gesture from before the lock called", 1, world.chat.calls.size)
            assertTrue("Voice no longer takes the picture along", world.chat.carries)
        }

    @Test
    fun `a picked file comes back into the chat it was picked for while the call goes on`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForPicker(panel)
            assertFalse("Two pickers at once", panel.beginPick())
            testScheduler.advanceTimeBy(60_000)

            panel.onBack()
            panel.onPickResult { photo }
            panel.setGate(true)
            runCurrent()

            assertEquals(photo.attachments, world.chat.uiState.value.pendingAttachments)
            assertTrue(world.chat.call.value.isActive)
            assertNull(panel.state.value.pickProblem)
            assertNull(panel.exit.value)

            leaveForPicker(panel)
            panel.onBack()
            panel.onPickResult(null)
            panel.setGate(true)
            runCurrent()
            assertEquals("Cancelling changed something", 1, world.chat.uiState.value.pendingAttachments.size)
            assertNull(panel.state.value.pickProblem)
        }

    @Test
    fun `a result for another login, agent or session is dropped and said so`() =
        runTest {
            val changes =
                mapOf<String, (FakeWorld) -> Unit>(
                    "login" to { it.login++ },
                    "agent" to { it.selected = coder },
                    "session" to { it.chat.openSession("another-session") },
                )
            for ((name, change) in changes) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                leaveForPicker(panel)
                change(world)
                runCurrent()

                panel.onBack()
                panel.onPickResult { photo }
                panel.setGate(true)
                runCurrent()

                assertTrue(
                    "$name: attached",
                    world.chat.uiState.value.pendingAttachments
                        .isEmpty(),
                )
                assertEquals(name, PanelPickProblem.DROPPED, panel.state.value.pickProblem)
            }
        }

    @Test
    fun `a result after the process died is dropped without a crash`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = controllerFor(world)
            panel.start(startCall = false)
            panel.onPickResult { photo }
            runCurrent()

            assertTrue(
                world.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )
            assertEquals(PanelPickProblem.DROPPED, panel.state.value.pickProblem)
        }

    @Test
    fun `a picker result that throws reports failure instead of crashing`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForPicker(panel)
            panel.onBack()
            panel.onPickResult { throw IllegalStateException("provider died") }
            panel.setGate(true)
            runCurrent()

            assertEquals(PanelPickProblem.FAILED, panel.state.value.pickProblem)
            assertTrue(
                world.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )
        }

    @Test
    fun `without a result the picker holds the call for two minutes of unlocked phone`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForPicker(panel)
            testScheduler.advanceTimeBy(60_000)

            // The time behind the lock does not count, and the call goes on there.
            world.phoneLocked = true
            panel.onScreenOff()
            testScheduler.advanceTimeBy(600_000)
            world.phoneLocked = false
            testScheduler.advanceTimeBy(50_000)
            runCurrent()
            assertTrue(world.chat.call.value.isActive)
            assertNull(panel.exit.value)

            testScheduler.advanceTimeBy(15_000)
            runCurrent()
            assertFalse(world.chat.call.value.isActive)
            assertEquals(PanelStopAction.CLOSE, panel.exit.value)
        }

    @Test
    fun `no picker opens behind a lock or before the chat is ready`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            panel.setGate(false)
            assertFalse(panel.beginPick())

            panel.setGate(true)
            world.chat.dropConnection()
            assertFalse(panel.beginPick())
            assertEquals(PanelPickProblem.NOT_READY, panel.state.value.pickProblem)
        }

    private val screenShot =
        Attachment(
            uri = "content://app/camera/screen_captures/550e8400-e29b-41d4-a716-446655440000.jpg",
            name = "Screen.jpg",
            mimeType = "image/jpeg",
        )

    private fun leaveForCapture(panel: AssistantPanelController) {
        assertTrue(panel.beginCapture())
        panel.setGate(false)
    }

    @Test
    fun `a screen picture comes back to the chat it was taken for and the call goes on`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForCapture(panel)
            assertFalse("A second capture", panel.beginCapture())
            assertFalse("A picker during a capture", panel.beginPick())

            panel.onCaptureResult { PanelPicked(listOf(screenShot)) }
            panel.onBack()
            panel.setGate(true)
            runCurrent()

            assertEquals(listOf(screenShot), world.chat.uiState.value.pendingAttachments)
            assertTrue(world.chat.call.value.isActive)
            assertNull(panel.state.value.pickProblem)
            assertNull(panel.exit.value)
            assertTrue(world.captureReturns.isEmpty())
        }

    @Test
    fun `an empty or late screen picture is not attached and the call goes on`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForCapture(panel)
            testScheduler.advanceTimeBy(AssistantPanelController.CAPTURE_TIMEOUT_MS)
            runCurrent()

            assertEquals(PanelPickProblem.SCREEN, panel.state.value.pickProblem)
            assertTrue(
                world.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )
            assertTrue(world.chat.call.value.isActive)
            assertEquals(listOf(true), world.captureReturns)
            assertNull(panel.exit.value)

            panel.onCaptureResult { PanelPicked(listOf(screenShot)) }
            panel.setGate(true)
            runCurrent()
            assertTrue(
                world.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )
            assertEquals(listOf(screenShot.uri), world.discarded)
        }

    @Test
    fun `a screen picture for another login, agent or session is dropped and its file deleted`() =
        runTest {
            val changes =
                mapOf<String, (FakeWorld) -> Unit>(
                    "login" to { it.login++ },
                    "agent" to { it.selected = coder },
                    "session" to { it.chat.openSession("another-session") },
                )
            for ((name, change) in changes) {
                val world = FakeWorld(atlas)
                val panel = openPanel(world)
                leaveForCapture(panel)
                change(world)
                runCurrent()

                panel.onBack()
                panel.onCaptureResult { PanelPicked(listOf(screenShot)) }
                panel.setGate(true)
                runCurrent()

                assertTrue(
                    "$name: attached",
                    world.chat.uiState.value.pendingAttachments
                        .isEmpty(),
                )
                assertEquals(name, PanelPickProblem.DROPPED, panel.state.value.pickProblem)
                assertEquals(name, listOf(screenShot.uri), world.discarded)
            }
        }

    @Test
    fun `a screen picture the panel never shows again ends the call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForCapture(panel)
            testScheduler.advanceTimeBy(AssistantPanelController.CAPTURE_TIMEOUT_MS)
            runCurrent()
            assertTrue(world.chat.call.value.isActive)

            world.phoneLocked = true
            testScheduler.advanceTimeBy(PanelAway.RETURNING.limitMs + AssistantPanelController.AWAY_CHECK_MS)
            runCurrent()
            assertTrue("Locked time counted", world.chat.call.value.isActive)

            world.phoneLocked = false
            testScheduler.advanceTimeBy(PanelAway.RETURNING.limitMs + AssistantPanelController.AWAY_CHECK_MS)
            runCurrent()
            assertFalse(world.chat.call.value.isActive)
            assertEquals(PanelStopAction.CLOSE, panel.exit.value)
        }

    @Test
    fun `closing the panel deletes an unsent screen picture and handing it over does not`() =
        runTest {
            val closed = FakeWorld(atlas)
            val panel = openPanel(closed)
            closed.chat.uiState.value =
                closed.chat.uiState.value
                    .copy(pendingAttachments = listOf(screenShot))
            panel.close(handOver = false)
            assertEquals(listOf(screenShot.uri), closed.discarded)
            assertTrue(
                closed.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )

            val handed = FakeWorld(atlas)
            val staying = openPanel(handed)
            handed.chat.uiState.value =
                handed.chat.uiState.value
                    .copy(pendingAttachments = listOf(screenShot))
            staying.close(handOver = true)
            assertTrue(handed.discarded.isEmpty())
        }

    @Test
    fun `closing while a screen picture is still attaching deletes the file`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            leaveForCapture(panel)
            panel.onCaptureResult { PanelPicked(listOf(screenShot)) }
            runCurrent()
            panel.close(handOver = false)
            runCurrent()
            assertEquals(listOf(screenShot.uri), world.discarded)
            assertTrue(
                world.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )
        }

    @Test
    fun `locking during a held screen attachment drops it instead of attaching after unlock`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertTrue(panel.beginCapture(heldPicture = true))
            world.chat.dropConnection()
            panel.onCaptureResult { PanelPicked(listOf(screenShot)) }
            runCurrent()
            panel.setGate(false)
            runCurrent()
            assertEquals(listOf(screenShot.uri), world.discarded)
            assertTrue(
                world.chat.uiState.value.pendingAttachments
                    .isEmpty(),
            )
        }

    @Test
    fun `removing a screen picture deletes its file and removing another file does not`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            world.chat.uiState.value =
                world.chat.uiState.value
                    .copy(pendingAttachments = photo.attachments + screenShot)
            panel.removeAttachment(0)
            assertTrue(world.discarded.isEmpty())
            panel.removeAttachment(0)
            assertEquals(listOf(screenShot.uri), world.discarded)
        }

    @Test
    fun `no screen picture starts behind a lock, during a picker, or before the chat is ready`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            panel.setGate(false)
            assertFalse(panel.beginCapture())

            panel.setGate(true)
            assertTrue(panel.beginPick())
            assertFalse(panel.beginCapture())

            panel.onPickResult(null)
            world.chat.dropConnection()
            assertFalse(panel.beginCapture())
            assertEquals(PanelPickProblem.NOT_READY, panel.state.value.pickProblem)
        }

    @Test
    fun `attachments go with typed text or alone, but nothing goes empty`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertFalse(panel.send(" "))

            // Staged in the full app before the panel opened.
            world.chat.uiState.value =
                world.chat.uiState.value
                    .copy(pendingAttachments = photo.attachments)
            assertTrue(panel.send(""))
            assertEquals(listOf(""), world.chat.sent)
        }

    @Test
    fun `spoken requests carry attachments only while the panel has the call`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            assertTrue(world.chat.carries)
            lock(world, panel)
            assertTrue("The locked call lost them", world.chat.carries)

            panel.close(handOver = true)
            assertFalse(world.chat.carries)
        }

    @Test
    fun `skills are those of the open agent, and a late list of another one is dropped`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            val slow = CompletableDeferred<Unit>()
            world.skillsDelay = slow
            panel.loadSkills()
            runCurrent()
            assertNull(panel.state.value.skills.items)

            panel.select(world.describe(coder))
            runCurrent()
            slow.complete(Unit)
            runCurrent()
            assertNull("The previous agent's skills", panel.state.value.skills.items)

            panel.loadSkills()
            runCurrent()
            assertEquals(
                listOf("skill of coder"),
                panel.state.value.skills.items
                    ?.map { it.name },
            )

            world.skillsFail = true
            panel.loadSkills()
            runCurrent()
            assertTrue(panel.state.value.skills.hasFailed)
        }

    @Test
    fun `plugins are those of the open agent, and a late list of another one is dropped`() =
        runTest {
            val world = FakeWorld(atlas)
            val panel = openPanel(world)
            val slow = CompletableDeferred<Unit>()
            world.pluginsDelay = slow
            panel.loadPlugins()
            runCurrent()
            assertNull(panel.state.value.plugins.items)

            panel.select(world.describe(coder))
            runCurrent()
            slow.complete(Unit)
            runCurrent()
            assertNull("The previous agent's plugins", panel.state.value.plugins.items)

            panel.loadPlugins()
            runCurrent()
            assertEquals(
                listOf("plugin of coder"),
                panel.state.value.plugins.items
                    ?.enabledMatching("")
                    ?.map { it.name },
            )

            world.pluginsFail = true
            panel.loadPlugins()
            runCurrent()
            assertTrue(panel.state.value.plugins.hasFailed)
        }
}

private val atlas = PanelAgentRef("pc", "default")
private val nova = PanelAgentRef("laptop", "default")
private val coder = PanelAgentRef("pc", "coder")

private fun TestScope.controllerFor(
    world: FakeWorld,
    unlocked: Boolean = true,
) = AssistantPanelController(backgroundScope, world).apply { setGate(unlocked) }

private suspend fun TestScope.openPanel(world: FakeWorld): AssistantPanelController =
    controllerFor(world).also {
        it.start(startCall = true)
        runCurrent()
        assertEquals(PanelStage.READY, it.state.value.stage)
    }

/** The screen turns off with the panel in front. */
private fun lock(
    world: FakeWorld,
    panel: AssistantPanelController,
) {
    world.phoneLocked = true
    panel.setGate(false)
    panel.onAway(PanelAway.LOCKED)
    panel.onScreenOff()
}

private fun unlock(
    world: FakeWorld,
    panel: AssistantPanelController,
) {
    world.phoneLocked = false
    panel.onBack()
    panel.setGate(true)
}

private data class Call(
    val agent: PanelAgentRef?,
    val sessionId: String?,
)

/** Behaves like the app: a switch wipes the open chat, and the new gateway answers with an empty draft. */
private class FakeWorld(
    start: PanelAgentRef,
) : PanelBackend {
    var selected: PanelAgentRef = start
        set(value) {
            field = value
            scopeChanges.value++
        }

    /** Bumped by a login; the endpoint by an edit of the saved server address. */
    var login = 0L
        set(value) {
            field = value
            scopeChanges.value++
        }
    var endpoint = "https://gw.test"
        set(value) {
            field = value
            scopeChanges.value++
        }
    override val scopeChanges = MutableStateFlow(0)
    var dials = 0
    var admissionDelay: CompletableDeferred<Unit>? = null
    var connectDelay: CompletableDeferred<Unit>? = null
    var initial: PanelAgentRef = start
    var remembered: PanelAgentRef? = null
    var refuseSwitch = false
    var rosterFails = false
    var micAllowed = true
    var fullAppInFront = false
    var phoneLocked = false
    var switchDelay: CompletableDeferred<Unit>? = null
    var rosterDelay: CompletableDeferred<Unit>? = null
    val signedOut = mutableSetOf<String>()
    val offlineGateways = mutableSetOf<String>()
    val log = mutableListOf<String>()
    var chatsCreated = 0
    val chat = FakeChat(this)

    override fun scope() =
        DataScope(selected.connectionProfileId, endpoint, selected.profileName, inMemoryAuthGeneration = login)

    override fun isHome(agent: PanelAgentRef) = selected == agent && chat.uiState.value.conversationScope == scope()

    override fun initial() = initial

    override fun remember(agent: PanelAgentRef) {
        remembered = agent
    }

    override fun describe(agent: PanelAgentRef) = PanelAgent(agent, agent.toString())

    override fun canSwitchAgent() = true

    override fun refusal(agent: PanelAgentRef) =
        PanelProblem.SIGNED_OUT.takeIf { agent.connectionProfileId in signedOut }

    override suspend fun admissionProblem(agent: PanelAgentRef): PanelProblem? {
        admissionDelay?.await()
        return null
    }

    override suspend fun switchTo(
        agent: PanelAgentRef,
        mayDial: () -> Boolean,
    ): Boolean {
        switchDelay?.await()
        if (refuseSwitch) return false
        log += "switch ${agent.connectionProfileId}"
        selected = agent
        chat.onAgentChanged(connected = false)
        if (mayDial()) dial()
        return true
    }

    override suspend fun connectedChat(mayDial: () -> Boolean): PanelChat {
        chatsCreated++
        connectDelay?.await()
        // The real backend always samples this, including when the socket is already up. Skipping it makes
        // connect() treat the chat as a refused dial and retry without ever suspending.
        val allowed = mayDial()
        if (allowed && !chat.uiState.value.isConnected) dial()
        return chat
    }

    private fun dial() {
        dials++
        chat.onAgentChanged(connected = selected.connectionProfileId !in offlineGateways)
    }

    override fun chatInCall() = chat.takeIf { it.call.value.isActive }

    override suspend fun roster(): List<ProfileInfo> {
        val gateway = selected.connectionProfileId
        rosterDelay?.await()
        if (rosterFails) error("roster unavailable")
        return listOf("default", "coder").map {
            ProfileInfo(name = it, canonical_session = CanonicalSessionInfo(id = "bot-$gateway-$it"))
        }
    }

    override fun rows(roster: List<ProfileInfo>) =
        roster.map { describe(PanelAgentRef(selected.connectionProfileId, it.name)) }

    override suspend fun otherGatewayAgents(): List<PanelAgent> = emptyList()

    var skillsDelay: CompletableDeferred<Unit>? = null
    var skillsFail = false
    var pluginsDelay: CompletableDeferred<Unit>? = null
    var pluginsFail = false

    override suspend fun skills(): List<Skill> {
        val agent = selected.profileName
        skillsDelay?.await()
        if (skillsFail) error("skills unavailable")
        return listOf(Skill("skill of $agent", enabled = true))
    }

    override suspend fun plugins(): List<PluginInfo> {
        val agent = selected.profileName
        pluginsDelay?.await()
        if (pluginsFail) error("plugins unavailable")
        return listOf(
            PluginInfo(name = "plugin of $agent", runtimeStatus = "enabled"),
            PluginInfo(name = "off of $agent", runtimeStatus = "disabled"),
        )
    }

    override fun hasMicPermission() = micAllowed

    override fun isFullAppInFront() = fullAppInFront

    override fun isPhoneLocked() = phoneLocked

    val discarded = mutableListOf<String>()
    val captureReturns = mutableListOf<Boolean>()

    override fun discardScreenCapture(uri: String) {
        discarded += uri
    }

    override fun finishScreenCapture(bringBack: Boolean) {
        captureReturns += bringBack
    }
}

private class FakeChat(
    private val world: FakeWorld,
) : PanelChat {
    override val uiState = MutableStateFlow(ChatUiState())
    override val streaming = MutableStateFlow(StreamingState())
    override val call = MutableStateFlow(VoiceLiveUiState())
    val calls = mutableListOf<Call>()
    val opened = mutableListOf<String>()
    val sent = mutableListOf<String>()
    var liveEngine = true

    init {
        onAgentChanged(connected = true)
    }

    var engineDelay: CompletableDeferred<Unit>? = null

    /** False leaves an opened session loading until the test marks it ready. */
    var sessionsOpenAtOnce = true

    /** The socket signs in again under a new login, while the open chat stays, as in the full app. */
    fun reconnectAfterLogin() {
        uiState.value = uiState.value.copy(composerScope = world.scope())
    }

    /** The idle socket was closed in the background. The open session stays. */
    fun dropConnection() {
        uiState.value = uiState.value.copy(connectionStatus = ConnectionStatus.DISCONNECTED)
    }

    fun onAgentChanged(connected: Boolean) {
        uiState.value =
            ChatUiState(
                composerScope = world.scope(),
                conversationScope = world.scope(),
                connectionStatus = if (connected) ConnectionStatus.CONNECTED else ConnectionStatus.RECONNECTING,
                isDraftSession = connected,
            )
    }

    override fun openSession(sessionId: String) {
        opened += sessionId
        uiState.value =
            uiState.value.copy(
                currentSessionId = sessionId,
                isDraftSession = false,
                isSessionReady = sessionsOpenAtOnce,
            )
    }

    override fun openNewChat() = Unit

    override suspend fun hasLiveEngine(): Boolean {
        engineDelay?.await()
        return liveEngine
    }

    override fun startCall() {
        world.log += "call ${world.selected.connectionProfileId}"
        calls += Call(world.selected, uiState.value.currentSessionId)
        call.value = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING)
    }

    override fun endCall() {
        if (call.value.isActive) world.log += "end"
        call.value = VoiceLiveUiState()
    }

    /** Set by a test that needs the switch to wait for a spoken upload to detach. */
    var pendingRelease: CompletableDeferred<Unit>? = null
    var noteRelease = false

    override suspend fun finishSpokenAttachments() {
        pendingRelease?.await()
        if (noteRelease) world.log += "release"
    }

    override fun toggleMute() {
        val current = call.value
        if (!current.isActive) return
        call.value = current.copy(isMuted = !current.isMuted)
    }

    override fun toggleVoice() = Unit

    override fun send(text: String): Boolean {
        sent += text
        return true
    }

    override fun clearErrors() = Unit

    var carries = false

    override fun attachmentTarget(): ChatAttachmentTarget? {
        val state = uiState.value
        if (!state.isConnected) return null
        return ChatAttachmentTarget(state.currentSessionId, 0, world.endpoint, null, world.selected.profileName)
    }

    override fun attach(
        target: ChatAttachmentTarget,
        attachments: List<Attachment>,
    ): Boolean {
        if (attachmentTarget() != target) return false
        uiState.value = uiState.value.run { copy(pendingAttachments = pendingAttachments + attachments) }
        return true
    }

    override fun removeAttachment(index: Int) {
        uiState.value =
            uiState.value.run { copy(pendingAttachments = pendingAttachments.filterIndexed { i, _ -> i != index }) }
    }

    override fun setVoiceCarriesAttachments(carries: Boolean) {
        this.carries = carries
    }
}
