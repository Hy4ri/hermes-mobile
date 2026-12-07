package com.m57.hermescontrol.shortcuts

import android.content.Intent
import android.content.pm.ShortcutManager
import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherIconDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Alters the system launcher registration on a disposable emulator only. */
    @Test
    fun switchReopenAndRestoreKeepOneIconAndFreeActions() {
        assumeTrue(!BuildConfig.PLAY_DISTRIBUTION)
        assumeTrue(Build.HARDWARE.let { it.contains("ranchu") || it.contains("goldfish") })
        val store = LauncherIconStore(context)
        assertTrue(store.available)
        try {
            LauncherIcon.entries.forEach { icon ->
                assertTrue(store.selection.apply(icon, entitled = icon != LauncherIcon.Default))
                assertEquals(icon, LauncherIconStore(context).selection.active)
                val info = context.packageManager.getActivityInfo(icon.component(context), 0)
                assertEquals(icon.image, info.iconResource)
                assertEquals(MainActivity::class.java.name, info.targetActivity)
                assertStaticShortcuts(icon)
            }
        } finally {
            assertTrue(store.selection.apply(LauncherIcon.Default, entitled = false))
        }
        assertEquals(LauncherIcon.Default, LauncherIconStore(context).selection.active)
        assertStaticShortcuts(LauncherIcon.Default)
    }

    private fun assertStaticShortcuts(icon: LauncherIcon) {
        val manager = requireNotNull(context.getSystemService(ShortcutManager::class.java))
        // The shortcut service handles package changes asynchronously.
        val deadline = SystemClock.uptimeMillis() + 10_000
        val expected = setOf("new_chat", "history")
        val component = icon.component(context)
        while (SystemClock.uptimeMillis() < deadline) {
            val shortcuts = manager.manifestShortcuts.filter { it.activity == component && it.isEnabled }
            if (shortcuts.map { it.id }.toSet() == expected) {
                shortcuts.forEach {
                    val intent = requireNotNull(it.intent)
                    assertEquals(Intent(context, MainActivity::class.java).component, intent.component)
                    assertNotNull(context.packageManager.resolveActivity(intent, 0))
                }
                return
            }
            SystemClock.sleep(100)
        }
        throw AssertionError("Expected both enabled free actions on $component")
    }
}
