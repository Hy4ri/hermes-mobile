package com.m57.hermescontrol.data.session

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class SessionMetaCacheTest {
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private val prefStorage = mutableMapOf<String, String>()
    private var prefReads = 0

    @Before
    fun setUp() {
        prefStorage.clear()
        prefReads = 0
        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)

        every { mockPrefs.edit() } returns mockEditor
        every { mockEditor.putString(any(), any()) } answers {
            prefStorage[firstArg()] = secondArg()
            mockEditor
        }
        every { mockPrefs.getString(any(), any()) } answers {
            prefReads++
            prefStorage[firstArg()] ?: secondArg()
        }
        every { mockEditor.clear() } answers {
            prefStorage.clear()
            mockEditor
        }
        every { mockEditor.apply() } returns Unit

        SessionMetaCache.resetForTesting(mockPrefs)
    }

    @After
    fun tearDown() {
        SessionMetaCache.resetForTesting(null)
    }

    @Test
    fun `resolved meta is kept per scope and session`() {
        SessionMetaCache.put("scope-a", "local-1", SessionMeta("Inbox opruimen", lastActive = 1_700_000_000.0))
        SessionMetaCache.put("scope-b", "local-1", SessionMeta("Other profile", lastActive = null))

        assertEquals("Inbox opruimen", SessionMetaCache.get("scope-a", "local-1")?.title)
        assertEquals(1_700_000_000.0, SessionMetaCache.get("scope-a", "local-1")?.lastActive ?: 0.0, 0.0)
        assertEquals("Other profile", SessionMetaCache.get("scope-b", "local-1")?.title)
        assertNull(SessionMetaCache.get("scope-a", "local-missing"))
        assertNull(SessionMetaCache.get("unknown-scope", "local-1"))
    }

    @Test
    fun `corrupted entry is ignored instead of crashing the activity list`() {
        prefStorage["scope-a"] = "{ not valid json }"
        assertNull(SessionMetaCache.get("scope-a", "local-1"))
    }

    @Test
    fun `clearAll drops every scope`() {
        SessionMetaCache.put("scope-a", "local-1", SessionMeta("One"))
        SessionMetaCache.put("scope-b", "local-2", SessionMeta("Two"))

        SessionMetaCache.clearAll()

        assertNull(SessionMetaCache.get("scope-a", "local-1"))
        assertNull(SessionMetaCache.get("scope-b", "local-2"))
    }

    @Test
    fun `scope is decoded once from prefs and cold-start put preserves persisted entries`() {
        SessionMetaCache.put("scope-a", "local-1", SessionMeta("First", lastActive = 100.0))
        // Simulate process restart with the same backing SharedPreferences.
        SessionMetaCache.resetForTesting(mockPrefs)
        prefReads = 0

        assertEquals("First", SessionMetaCache.get("scope-a", "local-1")?.title)
        assertEquals("First", SessionMetaCache.get("scope-a", "local-1")?.title)
        assertEquals(1, prefReads)

        SessionMetaCache.resetForTesting(mockPrefs)
        SessionMetaCache.put("scope-a", "local-2", SessionMeta("Second", lastActive = 200.0))
        assertEquals("First", SessionMetaCache.get("scope-a", "local-1")?.title)
        assertEquals("Second", SessionMetaCache.get("scope-a", "local-2")?.title)
    }

    @Test
    fun `scope cache caps entries and drops oldest items first`() {
        repeat(205) { i ->
            SessionMetaCache.put("scope-a", "sess-$i", SessionMeta("Title $i"))
        }
        val scope = SessionMetaCache.forScope("scope-a")
        assertEquals(200, scope.size)
        assertNull(scope["sess-0"])
        assertNull(scope["sess-4"])
        assertEquals("Title 5", scope["sess-5"]?.title)
        assertEquals("Title 204", scope["sess-204"]?.title)
    }
}
