package com.m57.hermescontrol.assistant.panel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The translucent panel and full chat can both be started. The foreground panel owns their presentation policy. */
internal object AssistantPanelPresence {
    data class SpeechGate(
        val suppressed: Boolean = false,
        val generation: Long = 0,
    )

    private var owner: Any? by mutableStateOf(null)
    private var controller: AssistantPanelController? = null
    private val _speech = MutableStateFlow(SpeechGate())
    val speech = _speech.asStateFlow()

    val isShowing: Boolean get() = owner != null

    fun show(
        panel: AssistantPanelController,
        owner: Any = panel,
    ) {
        this.owner = owner
        controller = panel
        setTextMode(panel, panel.textOnly.value)
    }

    fun setTextMode(
        panel: AssistantPanelController,
        enabled: Boolean,
    ) {
        if (controller !== panel) return
        val current = _speech.value
        if (current.suppressed == enabled) return
        val generation = if (enabled) current.generation + 1 else current.generation
        _speech.value = SpeechGate(suppressed = enabled, generation = generation)
    }

    /** Ignored when a newer activity already took over. */
    fun hide(owner: Any) {
        if (this.owner !== owner) return
        controller?.let { setTextMode(it, false) }
        controller = null
        this.owner = null
    }
}
