package com.m57.hermescontrol.ui.pet

import com.m57.hermescontrol.data.pet.PetUiInfo

data class ResolvedSpriteRow(
    val rowIndex: Int,
    val rowName: String,
    val frameCount: Int,
    val frameW: Int,
    val frameH: Int,
)

/**
 * Resolves row index and frame count for a [PetState] or concrete row name against
 * either a legacy 8-row sheet or a Codex 9-row sheet.
 *
 * Mirrors `agent/pet/constants.py` taxonomy and alias mapping.
 */
object PetSheetLayout {
    const val MIN_DISPLAY_DP = 40f
    const val MAX_DISPLAY_DP = 160f

    val LEGACY_STATE_ROWS: List<String> =
        listOf("idle", "wave", "run", "failed", "review", "jump", "extra1", "extra2")

    val CODEX_STATE_ROWS: List<String> =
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

    private val STATE_ALIASES: Map<PetState, List<String>> =
        mapOf(
            PetState.IDLE to listOf("idle"),
            PetState.WAVE to listOf("wave", "waving"),
            PetState.JUMP to listOf("jump", "jumping"),
            PetState.RUN to listOf("run", "running"),
            PetState.FAILED to listOf("failed"),
            PetState.REVIEW to listOf("review"),
            PetState.WAITING to listOf("waiting"),
        )

    fun effectiveRows(
        info: PetUiInfo,
        sheetHeightPx: Int,
    ): List<String> {
        val explicit = info.stateRows
        if (!explicit.isNullOrEmpty()) return explicit
        val frameH = info.frameH.coerceAtLeast(1)
        val rowCount = if (sheetHeightPx > 0) sheetHeightPx / frameH else CODEX_STATE_ROWS.size
        return if (rowCount <= LEGACY_STATE_ROWS.size) LEGACY_STATE_ROWS else CODEX_STATE_ROWS
    }

    fun resolveRow(
        info: PetUiInfo,
        state: PetState,
        sheetHeightPx: Int,
    ): ResolvedSpriteRow {
        val rows = effectiveRows(info, sheetHeightPx)
        val aliases = STATE_ALIASES[state] ?: listOf(state.wireName)
        var rowIndex = -1
        var matchedName = "idle"
        for (alias in aliases) {
            val idx = rows.indexOf(alias)
            if (idx >= 0) {
                rowIndex = idx
                matchedName = alias
                break
            }
        }
        if (rowIndex < 0) {
            val idleIdx = rows.indexOf("idle").coerceAtLeast(0)
            rowIndex = idleIdx
            matchedName = rows.getOrElse(idleIdx) { "idle" }
        }

        val fallbackFrames = info.framesPerState.coerceAtLeast(1)
        val trimmed =
            info.framesByState[state.wireName]
                ?: info.framesByRow[matchedName]
                ?: fallbackFrames

        return ResolvedSpriteRow(
            rowIndex = rowIndex,
            rowName = matchedName,
            frameCount = trimmed.coerceAtLeast(1),
            frameW = info.frameW.coerceAtLeast(1),
            frameH = info.frameH.coerceAtLeast(1),
        )
    }

    fun resolveRowName(
        info: PetUiInfo,
        rowName: String,
        sheetHeightPx: Int,
    ): ResolvedSpriteRow {
        val rows = effectiveRows(info, sheetHeightPx)
        val idx = rows.indexOf(rowName)
        val rowIndex = if (idx >= 0) idx else rows.indexOf("idle").coerceAtLeast(0)
        val resolvedName = rows.getOrElse(rowIndex) { "idle" }
        val fallbackFrames = info.framesPerState.coerceAtLeast(1)
        val trimmed =
            info.framesByRow[resolvedName]
                ?: info.framesByState[resolvedName]
                ?: fallbackFrames

        return ResolvedSpriteRow(
            rowIndex = rowIndex,
            rowName = resolvedName,
            frameCount = trimmed.coerceAtLeast(1),
            frameW = info.frameW.coerceAtLeast(1),
            frameH = info.frameH.coerceAtLeast(1),
        )
    }

    fun displayWidthDp(
        frameW: Int,
        scale: Float,
    ): Float = (frameW.coerceAtLeast(1) * PetUiInfo.clampScale(scale)).coerceIn(MIN_DISPLAY_DP, MAX_DISPLAY_DP)

    fun displayHeightDp(
        frameW: Int,
        frameH: Int,
        scale: Float,
    ): Float {
        val w = displayWidthDp(frameW, scale)
        val aspect = frameH.coerceAtLeast(1).toFloat() / frameW.coerceAtLeast(1).toFloat()
        return w * aspect
    }
}
