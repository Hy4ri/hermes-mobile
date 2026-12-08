package com.m57.hermescontrol.data.ws

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fan-out hub for gateway change events ([WsEvent.ChangeEvent]).
 *
 * [HermesWsClient] forwards the change events it parses into this hub; screens
 * subscribe here instead of touching the [HermesWsClient] singleton directly.
 *
 * Why a separate hub: [HermesWsClient] is an Android-touching object whose real
 * static init must never run inside unit tests (it poisons every later
 * `mockkObject(HermesWsClient)` in the JVM). This hub is pure Kotlin — safe to
 * subscribe to from a ViewModel's `init` in any environment. When the client is
 * mocked in tests, nothing forwards into the hub and subscribers simply sit
 * idle, which is also the correct behavior for backends without
 * `change_events` (issue #784).
 */
object ChangeEventHub {
    private val _events =
        MutableSharedFlow<WsEvent.ChangeEvent>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /** Collect this from ViewModels to react to gateway change events. */
    val events: SharedFlow<WsEvent.ChangeEvent> = _events.asSharedFlow()

    private val _groupsChanged =
        MutableSharedFlow<WsEvent.GroupsChanged>(
            extraBufferCapacity = 16,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    /** Hosted-room pushes (`groups.changed`). */
    val groupsChanged: SharedFlow<WsEvent.GroupsChanged> = _groupsChanged.asSharedFlow()

    fun emit(event: WsEvent.GroupsChanged) {
        _groupsChanged.tryEmit(event)
    }

    private val _changeEventsAvailable = MutableStateFlow(false)

    /** True when the active gateway advertised `change_events: true` in `gateway.ready`. */
    val changeEventsAvailable: StateFlow<Boolean> = _changeEventsAvailable.asStateFlow()

    fun setChangeEventsAvailable(available: Boolean) {
        _changeEventsAvailable.value = available
    }

    /** Non-suspending emit — never blocks the WS event loop. */
    fun emit(event: WsEvent.ChangeEvent) {
        _events.tryEmit(event)
    }
}
