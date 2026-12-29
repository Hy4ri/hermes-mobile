package com.m57.hermescontrol.ui.sessions

import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.SessionListCacheStore
import com.m57.hermescontrol.data.model.SessionInfo

/** The History list's cached sessions for [scope], every section, archived excluded. */
internal fun loadCachedSessions(scope: DataScope): List<SessionInfo> =
    HistorySection.entries.flatMap { section ->
        SessionListCacheStore
            .get(scope.persistentKey(sessionListCacheKey(section, showArchived = false)))
            ?.sessions
            .orEmpty()
    }

/** The title a row would show: the session title, else its display name, else the start of its preview. */
internal fun SessionInfo.bestTitle(): String? =
    title?.trim()?.takeIf { it.isNotEmpty() }
        ?: display_name?.trim()?.takeIf { it.isNotEmpty() }
        ?: preview
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.take(80)
