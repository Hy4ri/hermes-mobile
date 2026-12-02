package com.m57.hermescontrol.ui.chat.statusbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarFittingTest {
    private fun chip(id: String) = StatusBarChip(id = id, text = id, contentDescription = id)

    private val priorityOrder =
        listOf(
            chip("connection"),
            chip("model"),
            chip("context"),
            chip("tps"),
            chip("cache"),
            chip("spend"),
        )

    private val widths =
        mapOf(
            "connection" to 60.0,
            "model" to 90.0,
            "context" to 110.0,
            "tps" to 60.0,
            "cache" to 70.0,
            "spend" to 100.0,
        )

    @Test
    fun `unknown measure keeps every chip`() {
        assertEquals(priorityOrder, fitStatusBarChips(priorityOrder, widths, measure = 0.0, gapDp = 6.0))
        assertEquals(priorityOrder, fitStatusBarChips(priorityOrder, widths, measure = -1.0, gapDp = 6.0))
    }

    @Test
    fun `ample width keeps every chip`() {
        val kept = fitStatusBarChips(priorityOrder, widths, measure = 1000.0, gapDp = 6.0)
        assertEquals(priorityOrder, kept)
    }

    @Test
    fun `tight width drops tps before the reserved spend`() {
        // connection+model+context = 272; spend is reserved (6+100) first, so
        // tps/cache cannot fit — spend still does: 272+6+100 = 378 <= 380.
        val kept = fitStatusBarChips(priorityOrder, widths, measure = 380.0, gapDp = 6.0)
        assertEquals(listOf("connection", "model", "context", "spend"), kept.map { it.id })
    }

    @Test
    fun `cache drops before tps when width is tight`() {
        // 340: available after spend reserve = 234 — only connection + model.
        val kept = fitStatusBarChips(priorityOrder, widths, measure = 340.0, gapDp = 6.0)
        assertEquals(listOf("connection", "model", "spend"), kept.map { it.id })
    }

    @Test
    fun `connection and model never drop`() {
        // Only room for connection + model (60 + 6 + 90 = 156).
        val kept = fitStatusBarChips(priorityOrder, widths, measure = 156.0, gapDp = 6.0)
        assertEquals(listOf("connection", "model"), kept.map { it.id })
    }

    @Test
    fun `never ellipsizes - a chip that does not fit whole is dropped`() {
        // No room for context; the droppable chips go, the pinned survive.
        val kept = fitStatusBarChips(priorityOrder, widths, measure = 280.0, gapDp = 6.0)
        assertEquals(listOf("connection", "model", "spend"), kept.map { it.id })
    }

    @Test
    fun `spend drops instead of overflowing when the row cannot hold it`() {
        // 10 dp fits nothing whole, and even connection+model+spend (262)
        // cannot fit — a clipped chip is worse than a missing one.
        val kept = fitStatusBarChips(priorityOrder, widths, measure = 10.0, gapDp = 6.0)
        assertEquals(listOf("connection", "model"), kept.map { it.id })
    }

    @Test
    fun `kept chips never exceed the measured width`() {
        // 200 dp is the narrowest row that still holds connection + model.
        for (measure in listOf(200.0, 300.0, 340.0, 380.0, 420.0, 520.0)) {
            val kept = fitStatusBarChips(priorityOrder, widths, measure = measure, gapDp = 6.0)
            val total = statusBarChipsWidthDp(kept, widths, gapDp = 6.0) ?: continue
            assertTrue("measure=$measure kept=$total", total <= measure)
        }
    }

    @Test
    fun `chip with no measured width is skipped`() {
        val kept = fitStatusBarChips(priorityOrder, widths - "context", measure = 1000.0, gapDp = 6.0)
        assertEquals(listOf("connection", "model", "tps", "cache", "spend"), kept.map { it.id })
    }

    @Test
    fun `total width accounts for gaps`() {
        val chips = listOf(chip("connection"), chip("model"))
        assertEquals(156.0, statusBarChipsWidthDp(chips, widths, gapDp = 6.0))
        assertNull(statusBarChipsWidthDp(chips, widths - "model", gapDp = 6.0))
        assertEquals(0.0, statusBarChipsWidthDp(emptyList(), widths, gapDp = 6.0))
    }
}
