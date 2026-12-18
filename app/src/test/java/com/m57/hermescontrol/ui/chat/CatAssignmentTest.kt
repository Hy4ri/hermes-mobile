package com.m57.hermescontrol.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CatAssignmentTest {
    /** Two names whose preferred cats collide, found rather than hard-coded so the test follows the hash. */
    private val clash: Pair<String, String> =
        (0..500)
            .map { "bot$it" }
            .groupBy { preferredCat(it, 0) }
            .values
            .first { it.size > 1 }
            .let { it[0] to it[1] }

    @Test
    fun botsDoNotShareACatWhileOneIsFree() {
        val cats = assignCats(mapOf(clash.first to 0, clash.second to 0, "default" to 0))
        assertNotEquals(cats.getValue(clash.first), cats.getValue(clash.second))
        assertEquals(HERMES_CAT, cats.getValue("default"))
    }

    @Test
    fun theCatShownWhenCreatingIsTheOneTheListGives() {
        val existing = assignCats(mapOf(clash.first to 0, "work" to 0, "default" to 0))
        val taken = existing.values.toSet()
        for (shuffles in 0..CAT_COUNT) {
            val (cat, variant) = newBotCat(clash.second, shuffles, taken)
            assert(cat !in taken)
            val after = assignCats(mapOf(clash.first to 0, "work" to 0, "default" to 0, clash.second to variant))
            assertEquals(cat, after.getValue(clash.second))
            // Adding the bot never changes anyone else's cat.
            existing.forEach { (profile, old) -> assertEquals(old, after.getValue(profile)) }
        }
    }

    @Test
    fun shuffleVisitsEveryFreeCat() {
        val taken = setOf(1, 2, 3)
        val seen = (0 until CAT_COUNT - taken.size).map { newBotCat("travel", it, taken).first }.toSet()
        assertEquals((1..CAT_COUNT).toSet() - taken, seen)
    }
}
