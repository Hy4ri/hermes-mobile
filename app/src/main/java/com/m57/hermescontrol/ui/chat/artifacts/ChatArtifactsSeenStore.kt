package com.m57.hermescontrol.ui.chat.artifacts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Tracks which artifact IDs the user has already opened in each chat session so the
 * overflow menu badge surfaces newly produced artifacts and clears once viewed.
 */
object ChatArtifactsSeenStore {
    private val _seenBySession = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
    val seenBySession: StateFlow<Map<String, Set<String>>> = _seenBySession.asStateFlow()

    fun sessionKey(
        scopeKey: String?,
        sessionId: String?,
    ): String = "${scopeKey.orEmpty()}:${sessionId ?: "draft"}"

    fun unseenCount(
        seen: Map<String, Set<String>>,
        sessionKey: String,
        artifacts: List<SessionArtifact>,
    ): Int {
        if (artifacts.isEmpty()) return 0
        val viewed = seen[sessionKey].orEmpty()
        return artifacts.count { it.id !in viewed }
    }

    fun markSeen(
        sessionKey: String,
        artifacts: List<SessionArtifact>,
    ) {
        if (artifacts.isEmpty()) return
        val ids = artifacts.mapTo(LinkedHashSet(artifacts.size)) { it.id }
        _seenBySession.update { current ->
            val existing = current[sessionKey]
            if (existing != null && existing.containsAll(ids)) {
                current
            } else {
                current + (sessionKey to (existing.orEmpty() + ids))
            }
        }
    }

    internal fun clearForTests() {
        _seenBySession.value = emptyMap()
    }
}
