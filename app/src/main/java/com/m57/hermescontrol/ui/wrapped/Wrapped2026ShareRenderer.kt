package com.m57.hermescontrol.ui.wrapped

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.PathParser
import androidx.core.graphics.createBitmap
import com.m57.hermescontrol.data.wrapped.Wrapped2026Summary
import com.m57.hermescontrol.data.wrapped.formatWrappedCount
import com.m57.hermescontrol.data.wrapped.formatWrappedMonthYear
import com.m57.hermescontrol.data.wrapped.formatWrappedShortDate
import com.m57.hermescontrol.data.wrapped.formatWrappedTokens
import com.m57.hermescontrol.data.wrapped.heatmapStartSunday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

internal const val WRAPPED_PNG_WIDTH = 1080
internal const val WRAPPED_PNG_HEIGHT = 1350

internal data class WrappedSharePalette(
    val background: Int,
    val surface: Int,
    val surfaceHigh: Int,
    val outline: Int,
    val onBackground: Int,
    val onSurfaceVariant: Int,
    val primary: Int,
    val heatEmpty: Int,
    val heatLevel1: Int,
    val heatLevel2: Int,
    val heatLevel3: Int,
    val heatLevel4: Int,
)

internal data class WrappedShareStrings(
    val eyebrow: String,
    val rangeLabel: String,
    val recordedTokensLabel: String,
    val tokensSubLine: String,
    val heatmapTitle: String,
    val activeDaysLabel: String,
    val activeDaysValue: String,
    val bestStreakLabel: String,
    val bestStreakValue: String,
    val sessionsLabel: String,
    val peakDayLabel: String,
    val auxiliaryNote: String,
    val topModelLabel: String,
    val topToolLabel: String,
    val topSkillLabel: String,
    val footer: String,
    val chooserTitle: String,
)

/**
 * Renders the 4:5 (1080x1350) PNG share card purely from resolved theme colors.
 * Never draws gateway URLs, profile names, or cost estimates.
 */
internal object Wrapped2026ShareRenderer {
    private val BRAND_PATHS =
        listOf(
            "M30,22 L46,22 Q48,22 48,24 L48,84 Q48,86 46,86 L30,86 Q28,86 28,84 L28,24 Q28,22 30,22 Z",
            "M66,30 L80,30 Q82,30 82,32 L82,84 Q82,86 80,86 L66,86 Q64,86 64,84 L64,32 Q64,30 66,30 Z",
            "M38,48 L72,48 Q74,48 74,50 L74,58 Q74,60 72,60 L38,60 Q36,60 36,58 L36,50 Q36,48 38,48 Z",
            "M70,30 Q82,12 96,8 Q101,7 99,13 Q94,26 82,30 Z",
            "M84,34 Q93,26 101,25 Q104,25 102,29 Q97,35 84,38 Z",
        )

    fun renderBitmap(
        summary: Wrapped2026Summary,
        palette: WrappedSharePalette,
        strings: WrappedShareStrings,
        hideNames: Boolean,
    ): Bitmap {
        val bitmap = createBitmap(WRAPPED_PNG_WIDTH, WRAPPED_PNG_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pad = 72f
        val contentWidth = WRAPPED_PNG_WIDTH - pad * 2f

        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
            }
        val text = Paint(Paint.ANTI_ALIAS_FLAG)

        // Outer background.
        fill.color = palette.background
        canvas.drawRect(0f, 0f, WRAPPED_PNG_WIDTH.toFloat(), WRAPPED_PNG_HEIGHT.toFloat(), fill)

        // Subtle inner card border.
        val cardRect = RectF(32f, 32f, WRAPPED_PNG_WIDTH - 32f, WRAPPED_PNG_HEIGHT - 32f)
        fill.color = palette.surface
        canvas.drawRoundRect(cardRect, 48f, 48f, fill)
        stroke.color = palette.outline
        stroke.strokeWidth = 2f
        canvas.drawRoundRect(cardRect, 48f, 48f, stroke)

        var y = 100f

        // Header: brand badge + eyebrow + range.
        val badgeRect = RectF(pad, y, pad + 64f, y + 64f)
        fill.color = palette.surfaceHigh
        canvas.drawRoundRect(badgeRect, 18f, 18f, fill)
        drawBrandGlyph(canvas, badgeRect, palette.primary, fill)

        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        text.textSize = 26f
        text.letterSpacing = 0.08f
        text.color = palette.primary
        canvas.drawText(strings.eyebrow, pad + 84f, y + 28f, text)

        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        text.textSize = 24f
        text.letterSpacing = 0f
        text.color = palette.onSurfaceVariant
        canvas.drawText(strings.rangeLabel, pad + 84f, y + 58f, text)

        y += 130f

        // Hero tokens.
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        text.textSize = 28f
        text.color = palette.onSurfaceVariant
        canvas.drawText(strings.recordedTokensLabel, pad, y, text)

        y += 108f
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        text.textSize = 112f
        text.letterSpacing = -0.02f
        text.color = palette.onBackground
        canvas.drawText(formatWrappedTokens(summary.recordedTokens), pad, y, text)

        y += 44f
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        text.textSize = 26f
        text.letterSpacing = 0f
        text.color = palette.onSurfaceVariant
        canvas.drawText(strings.tokensSubLine, pad, y, text)

        y += 58f

        // Heatmap card.
        val heatCardRect = RectF(pad, y, WRAPPED_PNG_WIDTH - pad, y + 266f)
        fill.color = palette.surfaceHigh
        canvas.drawRoundRect(heatCardRect, 28f, 28f, fill)

        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        text.textSize = 24f
        text.color = palette.onBackground
        canvas.drawText(strings.heatmapTitle, pad + 28f, y + 44f, text)

        if (summary.peakDay != null) {
            val peakText = "${strings.peakDayLabel}: ${formatWrappedShortDate(summary.peakDay)}"
            text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            text.textSize = 22f
            text.color = palette.primary
            val tw = text.measureText(peakText)
            canvas.drawText(peakText, WRAPPED_PNG_WIDTH - pad - 28f - tw, y + 44f, text)
        }

        drawHeatmap(
            canvas = canvas,
            summary = summary,
            left = pad + 28f,
            top = y + 66f,
            width = contentWidth - 56f,
            palette = palette,
            fill = fill,
            stroke = stroke,
            text = text,
        )

        y += 298f

        // Three KPI tiles.
        val tileGap = 18f
        val tileWidth = (contentWidth - tileGap * 2f) / 3f
        val tileHeight = 132f
        val tiles =
            listOf(
                strings.activeDaysLabel to strings.activeDaysValue,
                strings.bestStreakLabel to strings.bestStreakValue,
                strings.sessionsLabel to formatWrappedCount(summary.sessions.toLong()),
            )
        tiles.forEachIndexed { idx, (label, value) ->
            val left = pad + idx * (tileWidth + tileGap)
            val rect = RectF(left, y, left + tileWidth, y + tileHeight)
            fill.color = palette.surfaceHigh
            canvas.drawRoundRect(rect, 24f, 24f, fill)

            text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            text.textSize = 44f
            text.color = palette.onBackground
            canvas.drawText(value, left + 24f, y + 66f, text)

            text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            text.textSize = 22f
            text.color = palette.onSurfaceVariant
            canvas.drawText(label, left + 24f, y + 104f, text)
        }

        y += tileHeight + 28f

        // Auxiliary note (cache read + reasoning kept separate).
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        text.textSize = 22f
        text.color = palette.onSurfaceVariant
        canvas.drawText(strings.auxiliaryNote, pad, y + 18f, text)

        y += 58f

        // Top Model / Tool / Skill breakdown bars.
        val rows =
            buildList {
                summary.topModel?.let { add(Triple(strings.topModelLabel, it, true)) }
                summary.topTool?.let { add(Triple(strings.topToolLabel, it, false)) }
                summary.topSkill?.let { add(Triple(strings.topSkillLabel, it, false)) }
            }
        rows.forEach { (category, item, isTokens) ->
            val displayName = if (hideNames) category else item.name
            val valueStr =
                if (isTokens) {
                    "${formatWrappedTokens(item.value)} · ${item.percent}%"
                } else {
                    "${formatWrappedCount(item.value)} · ${item.percent}%"
                }
            text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            text.textSize = 21f
            text.color = palette.onSurfaceVariant
            canvas.drawText(category, pad, y + 18f, text)

            text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            text.textSize = 25f
            text.color = palette.onBackground
            val truncated = ellipsize(displayName, text, contentWidth * 0.66f)
            canvas.drawText(truncated, pad, y + 52f, text)

            text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            text.textSize = 23f
            text.color = palette.primary
            val vw = text.measureText(valueStr)
            canvas.drawText(valueStr, WRAPPED_PNG_WIDTH - pad - vw, y + 52f, text)

            val trackTop = y + 66f
            val trackRect = RectF(pad, trackTop, WRAPPED_PNG_WIDTH - pad, trackTop + 14f)
            fill.color = palette.surfaceHigh
            canvas.drawRoundRect(trackRect, 7f, 7f, fill)

            val fillWidth = (contentWidth * (item.percent.coerceIn(4, 100) / 100f))
            val barRect = RectF(pad, trackTop, pad + fillWidth, trackTop + 14f)
            fill.color = palette.primary
            canvas.drawRoundRect(barRect, 7f, 7f, fill)

            y += 108f
        }

        // Subtle footer (never URL / profile / cost).
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        text.textSize = 22f
        text.color = palette.onSurfaceVariant
        val footerY = WRAPPED_PNG_HEIGHT - 74f
        canvas.drawText(strings.footer, pad, footerY, text)
        val rangeEnd =
            if (summary.isPartialYear && summary.firstObservedDate != null) {
                formatWrappedMonthYear(summary.firstObservedDate)
            } else {
                formatWrappedMonthYear(summary.periodEnd)
            }
        val rw = text.measureText(rangeEnd)
        canvas.drawText(rangeEnd, WRAPPED_PNG_WIDTH - pad - rw, footerY, text)

        return bitmap
    }

    suspend fun sharePng(
        context: Context,
        summary: Wrapped2026Summary,
        palette: WrappedSharePalette,
        strings: WrappedShareStrings,
        hideNames: Boolean,
        fileUriProvider: (Context, File) -> Uri = { ctx, file ->
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        },
    ): Boolean =
        withContext(Dispatchers.IO) {
            try {
                val bitmap = renderBitmap(summary, palette, strings, hideNames)
                val outDir = File(context.cacheDir, "wrapped").also { it.mkdirs() }
                val outFile = File(outDir, "hermes-2026-wrapped.png")
                outFile.outputStream().use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
                bitmap.recycle()
                val uri = fileUriProvider(context, outFile)
                val sendIntent =
                    Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                val chooser =
                    Intent.createChooser(sendIntent, strings.chooserTitle).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                withContext(Dispatchers.Main) {
                    context.startActivity(chooser)
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }

    private fun drawBrandGlyph(
        canvas: Canvas,
        bounds: RectF,
        color: Int,
        paint: Paint,
    ) {
        val scale = (bounds.width() * 0.72f) / 80f
        val matrix =
            Matrix().apply {
                postTranslate(-64f, -48f)
                postScale(scale, scale)
                postTranslate(bounds.centerX(), bounds.centerY())
            }
        paint.color = color
        for (data in BRAND_PATHS) {
            val path = PathParser.createPathFromPathData(data)
            path.transform(matrix)
            canvas.drawPath(path, paint)
        }
    }

    private fun drawHeatmap(
        canvas: Canvas,
        summary: Wrapped2026Summary,
        left: Float,
        top: Float,
        width: Float,
        palette: WrappedSharePalette,
        fill: Paint,
        stroke: Paint,
        text: Paint,
    ) {
        val gridStart = heatmapStartSunday(summary.periodStart)
        val totalDays = ChronoUnit.DAYS.between(gridStart, summary.periodEnd).toInt() + 1
        val weeks = ((totalDays + 6) / 7).coerceAtLeast(1)
        val gap = 3.5f
        val cellSize = ((width - gap * (weeks - 1)) / weeks).coerceAtMost(14.5f)
        val byDate = summary.days.associateBy { it.date }
        val monthFormatter = DateTimeFormatter.ofPattern("MMM", Locale.US)

        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        text.textSize = 18f
        text.color = palette.onSurfaceVariant

        var lastMonth = -1
        for (week in 0 until weeks) {
            val x = left + week * (cellSize + gap)
            var weekContainsFirstOfMonth: LocalDate? = null
            for (row in 0 until 7) {
                val date = gridStart.plusDays((week * 7 + row).toLong())
                if (date.isBefore(summary.periodStart) || date.isAfter(summary.periodEnd)) continue
                if (date.dayOfMonth == 1 && date.monthValue != lastMonth) {
                    weekContainsFirstOfMonth = date
                }
                val cell = byDate[date]
                val y = top + row * (cellSize + gap)
                val rect = RectF(x, y, x + cellSize, y + cellSize)
                fill.color =
                    when (cell?.level ?: 0) {
                        1 -> palette.heatLevel1
                        2 -> palette.heatLevel2
                        3 -> palette.heatLevel3
                        4 -> palette.heatLevel4
                        else -> palette.heatEmpty
                    }
                canvas.drawRoundRect(rect, 3f, 3f, fill)
                if (summary.peakDay != null && date == summary.peakDay) {
                    stroke.color = palette.onBackground
                    stroke.strokeWidth = 2.5f
                    val ring = RectF(rect.left - 1.5f, rect.top - 1.5f, rect.right + 1.5f, rect.bottom + 1.5f)
                    canvas.drawRoundRect(ring, 4f, 4f, stroke)
                }
            }
            if (weekContainsFirstOfMonth != null) {
                lastMonth = weekContainsFirstOfMonth.monthValue
                if (week < weeks - 2) {
                    val labelY = top + 7f * (cellSize + gap) + 22f
                    canvas.drawText(weekContainsFirstOfMonth.format(monthFormatter), x, labelY, text)
                }
            }
        }
    }

    private fun ellipsize(
        value: String,
        paint: Paint,
        maxWidth: Float,
    ): String {
        if (paint.measureText(value) <= maxWidth) return value
        var end = value.length
        while (end > 1 && paint.measureText(value.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return value.substring(0, end) + "…"
    }
}
