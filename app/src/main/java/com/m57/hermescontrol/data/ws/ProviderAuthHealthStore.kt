package com.m57.hermescontrol.data.ws

import com.m57.hermescontrol.data.ws.contract.ProviderAuthHealth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Holds live OAuth provider auth-health snapshots fed by `provider.auth.status`,
 * `provider.auth.refresh`, and `provider.auth.changed` WS events.
 */
object ProviderAuthHealthStore {
    private val _providers = MutableStateFlow<List<ProviderAuthHealth>>(emptyList())
    val providers: StateFlow<List<ProviderAuthHealth>> = _providers.asStateFlow()

    fun replaceAll(list: List<ProviderAuthHealth>) {
        _providers.value = list.sortedBy { it.providerLabel.lowercase() }
    }

    fun upsert(health: ProviderAuthHealth) {
        _providers.update { current ->
            val updated =
                current
                    .filterNot { it.provider == health.provider && it.profile == health.profile } +
                    health
            updated.sortedBy { it.providerLabel.lowercase() }
        }
    }

    fun clear() {
        _providers.value = emptyList()
    }
}
