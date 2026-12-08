package com.m57.hermescontrol.ui.pet

import com.m57.hermescontrol.data.pet.PetUiInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class PetSheetLayoutTest {
    private val codexRows =
        listOf(
            "idle",
            "running-right",
            "running-left",
            "waving",
            "jumping",
            "failed",
            "waiting",
            "running",
            "review",
        )

    private val legacyRows =
        listOf("idle", "wave", "run", "failed", "review", "jump", "extra1", "extra2")

    @Test
    fun codexNineRowResolvesCanonicalAliases() {
        val info = PetUiInfo(enabled = true, stateRows = codexRows)
        assertEquals(0, PetSheetLayout.resolveRow(info, PetState.IDLE, sheetHeightPx = 1872).rowIndex)
        assertEquals(3, PetSheetLayout.resolveRow(info, PetState.WAVE, sheetHeightPx = 1872).rowIndex)
        assertEquals(4, PetSheetLayout.resolveRow(info, PetState.JUMP, sheetHeightPx = 1872).rowIndex)
        assertEquals(5, PetSheetLayout.resolveRow(info, PetState.FAILED, sheetHeightPx = 1872).rowIndex)
        assertEquals(6, PetSheetLayout.resolveRow(info, PetState.WAITING, sheetHeightPx = 1872).rowIndex)
        assertEquals(7, PetSheetLayout.resolveRow(info, PetState.RUN, sheetHeightPx = 1872).rowIndex)
        assertEquals(8, PetSheetLayout.resolveRow(info, PetState.REVIEW, sheetHeightPx = 1872).rowIndex)
    }

    @Test
    fun legacyEightRowResolvesDirectlyAndWaitingFallsBackToIdle() {
        val info = PetUiInfo(enabled = true, stateRows = legacyRows)
        assertEquals(1, PetSheetLayout.resolveRow(info, PetState.WAVE, sheetHeightPx = 1664).rowIndex)
        assertEquals(2, PetSheetLayout.resolveRow(info, PetState.RUN, sheetHeightPx = 1664).rowIndex)
        assertEquals(4, PetSheetLayout.resolveRow(info, PetState.REVIEW, sheetHeightPx = 1664).rowIndex)
        assertEquals(5, PetSheetLayout.resolveRow(info, PetState.JUMP, sheetHeightPx = 1664).rowIndex)
        // Legacy 8-row sheet has no waiting row -> falls back to idle (0).
        assertEquals(0, PetSheetLayout.resolveRow(info, PetState.WAITING, sheetHeightPx = 1664).rowIndex)
    }

    @Test
    fun framesByStateAndFramesByRowTrimRaggedSheets() {
        val info =
            PetUiInfo(
                enabled = true,
                framesPerState = 6,
                framesByState = mapOf("wave" to 4),
                framesByRow = mapOf("running-right" to 8, "waving" to 5),
                stateRows = codexRows,
            )
        // framesByState takes precedence for Hermes state resolution.
        assertEquals(4, PetSheetLayout.resolveRow(info, PetState.WAVE, sheetHeightPx = 1872).frameCount)
        // Concrete row name resolution uses framesByRow.
        val roamRight = PetSheetLayout.resolveRowName(info, "running-right", sheetHeightPx = 1872)
        assertEquals(1, roamRight.rowIndex)
        assertEquals(8, roamRight.frameCount)
        // Unspecified state defaults to framesPerState.
        assertEquals(6, PetSheetLayout.resolveRow(info, PetState.IDLE, sheetHeightPx = 1872).frameCount)
    }

    @Test
    fun missingStateRowsInfersTaxonomyFromSheetHeight() {
        val info = PetUiInfo(enabled = true, frameW = 192, frameH = 208, stateRows = null)
        // 8 * 208 = 1664 -> legacy 8-row sheet: wave is row 1
        assertEquals(1, PetSheetLayout.resolveRow(info, PetState.WAVE, sheetHeightPx = 1664).rowIndex)
        assertEquals(0, PetSheetLayout.resolveRow(info, PetState.WAITING, sheetHeightPx = 1664).rowIndex)
        // 9 * 208 = 1872 -> Codex 9-row sheet: waving is row 3, waiting is row 6
        assertEquals(3, PetSheetLayout.resolveRow(info, PetState.WAVE, sheetHeightPx = 1872).rowIndex)
        assertEquals(6, PetSheetLayout.resolveRow(info, PetState.WAITING, sheetHeightPx = 1872).rowIndex)
    }

    @Test
    fun displaySizeClampsToBounds() {
        assertEquals(40f, PetSheetLayout.displayWidthDp(frameW = 192, scale = 0.1f), 0.01f)
        assertEquals(63.36f, PetSheetLayout.displayWidthDp(frameW = 192, scale = 0.33f), 0.01f)
        assertEquals(160f, PetSheetLayout.displayWidthDp(frameW = 192, scale = 2.5f), 0.01f)
    }
}
