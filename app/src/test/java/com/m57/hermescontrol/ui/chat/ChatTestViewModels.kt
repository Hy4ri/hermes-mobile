package com.m57.hermescontrol.ui.chat

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestDispatcher

/** Test chat collectors must leave shared flows before another test publishes with Main reset. */
internal class ChatTestViewModels(
    private val dispatcher: TestDispatcher,
) {
    private val models = mutableListOf<ChatViewModel>()

    fun track(model: ChatViewModel) {
        models += model
    }

    fun cancel() {
        models.forEach { it.viewModelScope.cancel() }
        // StandardTestDispatcher schedules cancellation of the notification approval collector.
        dispatcher.scheduler.runCurrent()
        models.clear()
    }
}
