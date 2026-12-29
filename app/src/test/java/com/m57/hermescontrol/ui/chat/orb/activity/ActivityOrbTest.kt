package com.m57.hermescontrol.ui.chat.orb.activity

import com.m57.hermescontrol.ui.chat.orb.Orb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityOrbTest {
    @Test
    fun `each pattern holds then morphs halfway to its successor including wraparound`() {
        Orb.entries.forEachIndexed { index, orb ->
            val start = index * 4200L
            val next = Orb.entries[(index + 1) % Orb.entries.size]
            val held = activityFrame(start + 3400L).dots
            val expected = orb.frame((start + 3400L) / 1000.0 * orb.speed).dots
            assertEquals(expected.map { it.x }, held.map { it.x })
            val seconds = (start + 3800L) / 1000.0
            val from = orb.frame(seconds * orb.speed).dots
            val to = next.frame(seconds * next.speed).dots
            val middle = activityFrame(start + 3800L).dots
            assertTrue(middle.isNotEmpty())
            assertEquals(maxOf(from.size, to.size), middle.size)
            from.zip(to).forEachIndexed { i, (a, b) ->
                assertEquals((a.x + b.x) / 2, middle[i].x, 1e-8)
                assertEquals((a.y + b.y) / 2, middle[i].y, 1e-8)
            }
        }
    }
}
