package com.m57.hermescontrol.assistant.panel

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.data.model.Attachment
import com.m57.hermescontrol.data.model.PluginInfo
import com.m57.hermescontrol.data.model.Skill
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.chat.ChatUiState
import com.m57.hermescontrol.voice.live.LiveSpeaker
import com.m57.hermescontrol.voice.live.VoiceLiveCaption
import com.m57.hermescontrol.voice.live.VoiceLivePhase
import com.m57.hermescontrol.voice.live.VoiceLiveUiState

private val previewAgent = PanelAgent(ref = PanelAgentRef("pc", "default"), name = "Atlas", gatewayName = "PC")

@Composable
private fun PanelPreview(
    state: AssistantPanelState,
    call: VoiceLiveUiState = VoiceLiveUiState(),
    attachments: List<Attachment> = emptyList(),
    draft: String = "",
    reply: String? = null,
    textOnly: Boolean = false,
    readAloud: Boolean = false,
) {
    HermesControlTheme {
        PanelFrame(onClose = {}) {
            AssistantPanelContent(
                state = state.copy(agent = previewAgent),
                chat =
                    ChatUiState(
                        connectionStatus = ConnectionStatus.CONNECTED,
                        isSessionReady = true,
                        pendingAttachments = attachments,
                        autoSpeakReplies = readAloud,
                    ),
                input = remember { TextFieldState(draft) },
                call = call,
                levels = { PanelOrbLevels(call.micLevel, call.assistantLevel) },
                reply = reply,
                actions = PanelActions(),
                textMode = textOnly,
            )
        }
    }
}

@Preview(name = "Muted dark", widthDp = 411, heightDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelMutedPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING, isMuted = true),
    )
}

@Preview(name = "Speaking light", widthDp = 411, heightDp = 480)
@Preview(name = "Speaking narrow, large text", widthDp = 320, heightDp = 560, fontScale = 1.5f)
@Preview(name = "Speaking RTL", widthDp = 411, heightDp = 480, locale = "ar")
@Composable
private fun PanelSpeakingPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        call =
            VoiceLiveUiState(
                phase = VoiceLivePhase.SPEAKING,
                assistantLevel = 0.1f,
                captions = listOf(VoiceLiveCaption("1", LiveSpeaker.ASSISTANT, "It is sunny and 22 degrees.")),
            ),
    )
}

@Preview(name = "Opening", widthDp = 411, heightDp = 360)
@Composable
private fun PanelOpeningPreview() {
    PanelPreview(AssistantPanelState(stage = PanelStage.OPENING))
}

@Preview(name = "Connecting", widthDp = 411, heightDp = 360)
@Composable
private fun PanelConnectingPreview() {
    PanelPreview(AssistantPanelState(stage = PanelStage.READY), VoiceLiveUiState(phase = VoiceLivePhase.CONNECTING))
}

@Preview(name = "Listening", widthDp = 411, heightDp = 360)
@Composable
private fun PanelListeningPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING, micLevel = 0.08f),
    )
}

@Preview(name = "Voice off", widthDp = 411, heightDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Voice off light", widthDp = 411, heightDp = 480)
@Composable
private fun PanelVoiceOffPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        call =
            VoiceLiveUiState(
                phase = VoiceLivePhase.SPEAKING,
                isVoiceSilenced = true,
                assistantLevel = 0.4f,
                captions = listOf(VoiceLiveCaption("1", LiveSpeaker.ASSISTANT, "It is sunny and 22 degrees.")),
            ),
    )
}

@Preview(name = "Text only", widthDp = 411, heightDp = 480)
@Preview(name = "Text only RTL", widthDp = 411, heightDp = 480, locale = "ar")
@Composable
private fun PanelTextOnlyPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        reply = "It is sunny and 22 degrees.",
        textOnly = true,
    )
}

@Preview(name = "Box open", widthDp = 411, heightDp = 520)
@Preview(name = "Box open narrow, large text", widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun PanelBoxOpenPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING),
        draft = "Add oat milk to the list",
    )
}

@Preview(name = "Thinking", widthDp = 411, heightDp = 360)
@Composable
private fun PanelThinkingPreview() {
    PanelPreview(AssistantPanelState(stage = PanelStage.READY), VoiceLiveUiState(phase = VoiceLivePhase.THINKING))
}

@Preview(name = "Idle", widthDp = 411, heightDp = 360)
@Composable
private fun PanelIdlePreview() {
    PanelPreview(AssistantPanelState(stage = PanelStage.READY))
}

/**
 * Every phase, plus a muted mic while the agent thinks or replies.
 * The panel shows none of these while no call runs. The disc is 80dp; the halo draws wider.
 */
@Preview(name = "Orb phases light", widthDp = 480, heightDp = 460)
@Preview(name = "Orb phases dark", widthDp = 480, heightDp = 460, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelOrbPhasesPreview() {
    OrbPreviewRow(80.dp)
}

/**
 * The 36dp row is the disc used above the keyboard. The 56dp row is the same check one step larger.
 * The halo draws wider than the disc. Phases still have to be easy to tell apart, including right to left.
 */
@Preview(name = "Orb small light", widthDp = 360, heightDp = 520)
@Preview(name = "Orb small dark", widthDp = 360, heightDp = 520, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Orb small RTL", widthDp = 360, heightDp = 520, locale = "ar")
@Composable
private fun PanelOrbSmallPreview() {
    Column {
        OrbPreviewRow(36.dp)
        OrbPreviewRow(56.dp)
    }
}

@Composable
private fun OrbPreviewRow(size: Dp) {
    val phases = VoiceLivePhase.entries - VoiceLivePhase.ERROR
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            FlowRow(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                phases.forEach { PanelOrb(phase = it, isMuted = false, levels = { PanelOrbLevels() }, size = size) }
                PanelOrb(VoiceLivePhase.LISTENING, isMuted = true, levels = { PanelOrbLevels() }, size = size)
                PanelOrb(VoiceLivePhase.THINKING, isMuted = true, levels = { PanelOrbLevels() }, size = size)
                PanelOrb(
                    phase = VoiceLivePhase.SPEAKING,
                    isMuted = true,
                    levels = { PanelOrbLevels(assistant = 0.8f) },
                    size = size,
                )
            }
        }
    }
}

@Preview(name = "Attachments light", widthDp = 411, heightDp = 480)
@Preview(name = "Attachments narrow, large text", widthDp = 320, heightDp = 560, fontScale = 1.5f)
@Preview(name = "Attachments landscape", widthDp = 720, heightDp = 320, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelAttachmentsPreview() {
    PanelPreview(
        state = AssistantPanelState(stage = PanelStage.READY),
        call = VoiceLiveUiState(phase = VoiceLivePhase.LISTENING),
        attachments =
            listOf(
                Attachment("content://a", "photo_20261227_101500.jpg", "image/jpeg"),
                Attachment("content://b", "notes.pdf", "application/pdf"),
            ),
    )
}

@Preview(name = "Skills", widthDp = 411, heightDp = 560)
@Preview(name = "Skills landscape", widthDp = 720, heightDp = 320)
@Composable
private fun PanelSkillsPreview() {
    HermesControlTheme {
        PanelFrame(onClose = {}) {
            PanelSkillPicker(
                agent = previewAgent,
                skills =
                    PanelSkills(
                        listOf(
                            Skill("calendar", "Reads and plans your week.", enabled = true),
                            Skill("web-research", "Finds and compares sources.", enabled = true),
                        ),
                    ),
                onLoad = {},
                onPick = {},
                onClose = {},
            )
        }
    }
}

@Preview(name = "Plugins", widthDp = 411, heightDp = 560)
@Preview(name = "Plugins landscape", widthDp = 720, heightDp = 320)
@Composable
private fun PanelPluginsPreview() {
    HermesControlTheme {
        PanelFrame(onClose = {}) {
            PanelPluginPicker(
                agent = previewAgent,
                plugins =
                    PanelPlugins(
                        listOf(
                            PluginInfo(name = "browser", description = "Opens pages.", runtimeStatus = "enabled"),
                            PluginInfo(name = "memory", description = "Keeps notes.", runtimeStatus = "enabled"),
                        ),
                    ),
                onLoad = {},
                onPick = {},
                onClose = {},
            )
        }
    }
}

@Preview(name = "No engine", widthDp = 411, heightDp = 480, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PanelNoEnginePreview() {
    PanelPreview(AssistantPanelState(stage = PanelStage.READY, callProblem = PanelCallProblem.NO_ENGINE))
}

@Preview(name = "Signed out", widthDp = 411, heightDp = 480)
@Composable
private fun PanelSignedOutPreview() {
    PanelPreview(AssistantPanelState(stage = PanelStage.BLOCKED, problem = PanelProblem.SIGNED_OUT))
}
