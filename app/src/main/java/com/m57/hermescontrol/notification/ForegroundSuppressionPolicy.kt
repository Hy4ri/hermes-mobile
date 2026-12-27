package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.session.ActiveSessionHolder

/**
 * Target screen/session for foreground notification suppression checks.
 */
internal sealed interface ForegroundTarget {
    data class ChatSession(
        val sessionId: String?,
    ) : ForegroundTarget

    data class Request(
        val sessionId: String?,
    ) : ForegroundTarget

    data object CronJobs : ForegroundTarget

    data class Kanban(
        val boardName: String? = null,
    ) : ForegroundTarget
}

/**
 * Unified foreground suppression policy shared across WebSocket, UnifiedPush,
 * and Detached reply sources.
 *
 * Suppresses an alert only when the app is actively in the foreground AND the
 * user is viewing the same `(connectionProfileId, baseUrl, activeProfileId)` scope
 * and matching session (for chat/request alerts).
 */
internal class ForegroundSuppressionPolicy(
    private val isAppInForeground: () -> Boolean = ChatNotificationService::isAppInForeground,
    private val currentDataScope: () -> DataScope? = AuthManager::currentDataScope,
    private val activeStoredSessionId: () -> String? = {
        ActiveSessionHolder.resolveStoredSessionId(ActiveSessionHolder.activeSessionId.value)
            ?: ActiveSessionHolder.activeSessionId.value
    },
) {
    fun shouldSuppress(
        owner: DataScope,
        target: ForegroundTarget,
    ): Boolean {
        if (!isAppInForeground()) return false
        val current = currentDataScope() ?: return false
        if (!sameScope(current, owner)) return false
        return when (target) {
            is ForegroundTarget.ChatSession -> {
                if (target.sessionId.isNullOrBlank()) {
                    true
                } else {
                    val active = activeStoredSessionId()
                    active != null && active == target.sessionId
                }
            }

            is ForegroundTarget.Request -> {
                // Requests show inline in chat while foregrounded on the matching scope.
                target.sessionId.isNullOrBlank() || activeStoredSessionId() == target.sessionId
            }

            ForegroundTarget.CronJobs -> {
                false
            }

            is ForegroundTarget.Kanban -> {
                false
            }
        }
    }

    private fun sameScope(
        a: DataScope,
        b: DataScope,
    ): Boolean =
        a.connectionProfileId == b.connectionProfileId &&
            a.baseUrl.trimEnd('/') == b.baseUrl.trimEnd('/') &&
            a.activeProfileId == b.activeProfileId

    companion object {
        val process = ForegroundSuppressionPolicy()
    }
}
