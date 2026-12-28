package com.m57.hermescontrol.data.local

import android.content.SharedPreferences
import com.m57.hermescontrol.data.model.BotAvatarMeta
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Tests device-local bot avatar storage isolation, cleanup, stale-entry pruning,
 * and display precedence over server/ui_meta avatars (#2176).
 */
class BotLocalAvatarStoreTest {
    private lateinit var tempDir: File
    private lateinit var prefs: InMemorySharedPreferences

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("bot-local-avatars-test").toFile()
        prefs = InMemorySharedPreferences()
        BotLocalAvatarStore.initForTest(prefs, tempDir)
    }

    @After
    fun tearDown() {
        BotLocalAvatarStore.resetForTest()
        tempDir.deleteRecursively()
    }

    @Test
    fun setReplaceAndRemoveManageOwnedFilesAndScopeIsolation() {
        val first = File(tempDir, "assistance_1.png").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val second = File(tempDir, "assistance_2.png").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val otherConn = File(tempDir, "other_1.png").apply { writeBytes(byteArrayOf(7, 8, 9)) }

        val firstUri = BotLocalAvatarStore.setFile("conn-a", "assistance", first)
        assertEquals(firstUri, BotLocalAvatarStore.get("conn-a", "assistance"))
        assertNull(BotLocalAvatarStore.get("conn-b", "assistance"))

        val secondUri = BotLocalAvatarStore.setFile("conn-a", "assistance", second)
        assertEquals(secondUri, BotLocalAvatarStore.get("conn-a", "assistance"))
        assertFalse("Replaced file should be deleted", first.exists())
        assertTrue("New file should remain", second.exists())

        BotLocalAvatarStore.setFile("conn-b", "assistance", otherConn)
        BotLocalAvatarStore.remove("conn-a", "assistance")
        assertNull(BotLocalAvatarStore.get("conn-a", "assistance"))
        assertFalse("Removed file should be deleted", second.exists())
        assertNotNull("Other connection scope must be untouched", BotLocalAvatarStore.get("conn-b", "assistance"))
        assertTrue(otherConn.exists())
    }

    @Test
    fun keySeparatesIdsContainingPipeSeparator() {
        val keyA = BotLocalAvatarStore.key("a|b", "c")
        val keyB = BotLocalAvatarStore.key("a", "b|c")
        assertTrue(keyA != keyB)
    }

    @Test
    fun initPrunesMissingAndOutOfDirectoryEntries() {
        val validFile = File(tempDir, "valid.png").apply { writeBytes(byteArrayOf(1)) }
        val outsideDir = Files.createTempDirectory("bot-local-avatars-outside").toFile()
        try {
            val outsideFile = File(outsideDir, "escape.png").apply { writeBytes(byteArrayOf(2)) }
            prefs
                .edit()
                .putString(BotLocalAvatarStore.key("c1", "valid"), validFile.toURI().toString())
                .putString(BotLocalAvatarStore.key("c1", "missing"), File(tempDir, "missing.png").toURI().toString())
                .putString(BotLocalAvatarStore.key("c1", "escape"), outsideFile.toURI().toString())
                .apply()

            BotLocalAvatarStore.initForTest(prefs, tempDir)

            assertEquals(validFile.toURI().toString(), BotLocalAvatarStore.get("c1", "valid"))
            assertNull(BotLocalAvatarStore.get("c1", "missing"))
            assertNull(BotLocalAvatarStore.get("c1", "escape"))
            assertTrue("Init must never delete files outside storageDir", outsideFile.exists())
        } finally {
            outsideDir.deleteRecursively()
        }
    }

    @Test
    fun renameMovesEntryAndDeletesOverwrittenTarget() {
        val oldFile = File(tempDir, "old.png").apply { writeBytes(byteArrayOf(1)) }
        val existingTarget = File(tempDir, "target.png").apply { writeBytes(byteArrayOf(2)) }

        BotLocalAvatarStore.setFile("conn", "oldBot", oldFile)
        BotLocalAvatarStore.setFile("conn", "newBot", existingTarget)

        BotLocalAvatarStore.rename("conn", "oldBot", "newBot")

        assertNull(BotLocalAvatarStore.get("conn", "oldBot"))
        assertEquals(oldFile.toURI().toString(), BotLocalAvatarStore.get("conn", "newBot"))
        assertFalse("Overwritten target file should be deleted", existingTarget.exists())
        assertTrue(oldFile.exists())
    }

    @Test
    fun withLocalAvatarOverridesImageWhilePreservingShapeColorAndIcon() {
        val base =
            BotAvatarMeta(
                shape = "hexagon",
                color = "#E91E63",
                icon = "robot",
                image_url = "https://example.com/server.png",
            )
        val merged = BotLocalAvatarStore.withLocalAvatar(base, "file:///data/user/0/app/files/bot_avatars/a.png")
        assertEquals("file:///data/user/0/app/files/bot_avatars/a.png", merged?.image_url)
        assertEquals("hexagon", merged?.shape)
        assertEquals("#E91E63", merged?.color)
        assertEquals("robot", merged?.icon)

        val fallback = BotLocalAvatarStore.withLocalAvatar(base, null)
        assertEquals(base, fallback)
    }

    @Test
    fun computeSampleSizeHalvesUntilWithinTwiceMaxEdge() {
        assertEquals(1, BotLocalAvatarStore.computeSampleSize(400, 300, 512))
        assertEquals(1, BotLocalAvatarStore.computeSampleSize(1024, 512, 512))
        assertEquals(2, BotLocalAvatarStore.computeSampleSize(2048, 1024, 512))
        assertEquals(4, BotLocalAvatarStore.computeSampleSize(4096, 3072, 512))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()

        override fun getString(
            key: String?,
            defValue: String?,
        ): String? = data[key] as? String ?: defValue

        override fun getStringSet(
            key: String?,
            defValues: MutableSet<String>?,
        ): MutableSet<String>? = defValues

        override fun getInt(
            key: String?,
            defValue: Int,
        ): Int = defValue

        override fun getLong(
            key: String?,
            defValue: Long,
        ): Long = defValue

        override fun getFloat(
            key: String?,
            defValue: Float,
        ): Float = defValue

        override fun getBoolean(
            key: String?,
            defValue: Boolean,
        ): Boolean = defValue

        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor =
            object : SharedPreferences.Editor {
                private val pending = linkedMapOf<String, Any?>()
                private val removals = mutableListOf<String>()
                private var clear = false

                override fun putString(
                    key: String?,
                    value: String?,
                ): SharedPreferences.Editor {
                    if (key != null) pending[key] = value
                    return this
                }

                override fun putStringSet(
                    key: String?,
                    values: MutableSet<String>?,
                ): SharedPreferences.Editor = this

                override fun putInt(
                    key: String?,
                    value: Int,
                ): SharedPreferences.Editor = this

                override fun putLong(
                    key: String?,
                    value: Long,
                ): SharedPreferences.Editor = this

                override fun putFloat(
                    key: String?,
                    value: Float,
                ): SharedPreferences.Editor = this

                override fun putBoolean(
                    key: String?,
                    value: Boolean,
                ): SharedPreferences.Editor = this

                override fun remove(key: String?): SharedPreferences.Editor {
                    if (key != null) removals.add(key)
                    return this
                }

                override fun clear(): SharedPreferences.Editor {
                    clear = true
                    return this
                }

                override fun commit(): Boolean {
                    apply()
                    return true
                }

                override fun apply() {
                    if (clear) data.clear()
                    removals.forEach { data.remove(it) }
                    pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
                }
            }

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) {}

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) {}
    }
}
