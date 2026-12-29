package com.m57.hermescontrol.data.session

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProfileInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks every stored session id (`id`, `resolved_id`, and `earlier_ids`) that
 * identifies a profile's canonical Bot Chat, scoped by connection + server + profile
 * so two servers or profiles with overlapping ids never cross-match.
 */
object CanonicalBotChatRegistry {
    private data class ScopeKey(
        val connectionProfileId: String,
        val baseUrl: String,
        val activeProfileId: String,
    )

    private val byScope = ConcurrentHashMap<ScopeKey, Set<String>>()

    fun updateFromProfiles(
        requestScope: DataScope?,
        profiles: List<ProfileInfo>,
    ) {
        if (requestScope == null || requestScope.connectionProfileId.isBlank()) return
        for (profile in profiles) {
            val key = ScopeKey(requestScope.connectionProfileId, requestScope.baseUrl, profile.name)
            val ids = profile.canonical_session?.allSessionIds().orEmpty()
            if (ids.isEmpty()) {
                byScope.remove(key)
            } else {
                byScope[key] = ids
            }
        }
    }

    fun isCanonicalBotChat(
        scope: DataScope?,
        vararg sessionIds: String?,
    ): Boolean {
        if (scope == null) return false
        val key = ScopeKey(scope.connectionProfileId, scope.baseUrl, scope.activeProfileId)
        val known = byScope[key] ?: return false
        return sessionIds.any { !it.isNullOrBlank() && it in known }
    }

    fun clear() {
        byScope.clear()
    }
}
