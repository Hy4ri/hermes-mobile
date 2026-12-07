package com.m57.hermescontrol.shortcuts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconSelectionTest {
    private var enabled = setOf(LauncherIcon.Default)
    private val changes = mutableListOf<LauncherIcon>()

    private fun selection() =
        LauncherIconSelection({ enabled }) {
            changes += it
            enabled = setOf(it)
        }

    @Test
    fun alternateRequiresEntitlementButDefaultDoesNot() {
        val selection = selection()
        assertFalse(selection.apply(LauncherIcon.Dusk, entitled = false))
        assertTrue(changes.isEmpty())
        assertTrue(selection.apply(LauncherIcon.Dusk, entitled = true))
        assertEquals(LauncherIcon.Dusk, selection().active)
        assertTrue(selection.apply(LauncherIcon.Default, entitled = false))
        assertEquals(LauncherIcon.Default, selection().active)
        assertEquals(listOf(LauncherIcon.Dusk, LauncherIcon.Default), changes)
    }

    @Test
    fun applyingActiveChoiceDoesNotTouchLauncher() {
        assertTrue(selection().apply(LauncherIcon.Default, entitled = false))
        assertTrue(changes.isEmpty())
    }

    @Test
    fun missingOrDuplicateLauncherCanBeRepairedWithoutEntitlement() {
        val selection = selection()
        enabled = emptySet()
        assertNull(selection.active)
        enabled = setOf(LauncherIcon.Default, LauncherIcon.Ember)
        assertNull(selection.active)
        assertTrue(selection.apply(LauncherIcon.Default, entitled = false))
        assertEquals(LauncherIcon.Default, selection.active)
    }

    @Test
    fun rejectedOrUnconfirmedChangesNeverReportSuccess() {
        val rejected = LauncherIconSelection({ enabled }) { throw SecurityException() }
        val unchanged = LauncherIconSelection({ enabled }) { }
        for (selection in listOf(rejected, unchanged)) {
            assertFalse(selection.apply(LauncherIcon.Glacier, entitled = true))
            assertEquals(LauncherIcon.Default, selection.active)
        }
    }
}
