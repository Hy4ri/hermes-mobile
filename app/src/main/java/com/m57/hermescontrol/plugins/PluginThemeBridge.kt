package com.m57.hermescontrol.plugins

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.m57.hermescontrol.data.model.DashboardThemeEntry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Dynamic theme contributed either by a gateway YAML theme (`/api/dashboard/themes`) or a desktop
 * plugin (`THEMES_AREA`). Bridges color tokens into both native Custom Theme options and WebView
 * CSS variables.
 */
data class PluginThemeContribution(
    val id: String,
    val label: String,
    val source: String,
    val isDark: Boolean,
    val accentRgb: Int? = null,
    val backgroundRgb: Int? = null,
    val surfaceRgb: Int? = null,
    val foregroundRgb: Int? = null,
)

object PluginThemeRegistry {
    private val _themes = MutableStateFlow<List<PluginThemeContribution>>(emptyList())
    val themes: StateFlow<List<PluginThemeContribution>> = _themes.asStateFlow()

    private val _selectedThemeId = MutableStateFlow<String?>(null)
    val selectedThemeId: StateFlow<String?> = _selectedThemeId.asStateFlow()

    fun selectTheme(id: String?) {
        _selectedThemeId.value = id?.takeIf { it.isNotBlank() }
    }

    fun setDashboardThemes(entries: List<DashboardThemeEntry>) {
        val mapped = entries.mapNotNull(::fromDashboardEntry)
        val nonDashboard = _themes.value.filterNot { it.source == "dashboard" }
        _themes.value = (nonDashboard + mapped).distinctBy { it.id }
    }

    fun setPluginThemes(pluginThemes: List<PluginThemeContribution>) {
        val dashboardOnly = _themes.value.filter { it.source == "dashboard" }
        _themes.value = (dashboardOnly + pluginThemes).distinctBy { it.id }
    }

    fun clear() {
        _themes.value = emptyList()
    }

    fun fromDashboardEntry(entry: DashboardThemeEntry): PluginThemeContribution? {
        val name = entry.name.trim()
        if (name.isEmpty()) return null
        val isDark = entry.dark ?: !entry.mode.equals("light", ignoreCase = true)
        val merged = entry.colors + entry.palette
        val accent =
            extractHexRgb(merged["accent"])
                ?: extractHexRgb(merged["primary"])
                ?: extractHexRgb(merged["ui_accent"])
        val bg =
            extractHexRgb(merged["background"])
                ?: extractHexRgb(merged["bg"])
                ?: extractHexRgb(merged["canvas"])
        val surface = extractHexRgb(merged["surface"]) ?: extractHexRgb(merged["card"])
        val fg = extractHexRgb(merged["foreground"]) ?: extractHexRgb(merged["text"])
        return PluginThemeContribution(
            id = "dashboard:$name",
            label = entry.label?.takeIf { it.isNotBlank() } ?: name,
            source = "dashboard",
            isDark = isDark,
            accentRgb = accent,
            backgroundRgb = bg,
            surfaceRgb = surface,
            foregroundRgb = fg,
        )
    }

    /** Convert Android Material 3 [ColorScheme] into the exact CSS token map expected by both
     *  `@hermes/plugin-sdk` (`--ui-*` / `data-hermes-mode`) and legacy dashboard plugins. */
    fun toCssTokens(
        scheme: ColorScheme,
        isDark: Boolean,
    ): Map<String, String> {
        fun Color.hex(): String = String.format("#%06X", toArgb() and 0xFFFFFF)

        return mapOf(
            "--mode" to if (isDark) "dark" else "light",
            "--background" to scheme.background.hex(),
            "--foreground" to scheme.onBackground.hex(),
            "--card" to scheme.surfaceContainerLow.hex(),
            "--card-foreground" to scheme.onSurface.hex(),
            "--popover" to scheme.surfaceContainerHigh.hex(),
            "--popover-foreground" to scheme.onSurface.hex(),
            "--primary" to scheme.primary.hex(),
            "--primary-foreground" to scheme.onPrimary.hex(),
            "--secondary" to scheme.secondaryContainer.hex(),
            "--secondary-foreground" to scheme.onSecondaryContainer.hex(),
            "--muted" to scheme.surfaceContainerHighest.hex(),
            "--muted-foreground" to scheme.onSurfaceVariant.hex(),
            "--accent" to scheme.primary.hex(),
            "--accent-foreground" to scheme.onPrimary.hex(),
            "--destructive" to scheme.error.hex(),
            "--destructive-foreground" to scheme.onError.hex(),
            "--border" to scheme.outlineVariant.hex(),
            "--input" to scheme.outline.hex(),
            "--ring" to scheme.primary.hex(),
            // Desktop SDK `--ui-*` aliases used by genui / hermes-genui / hermes-next-steps
            "--ui-bg-canvas" to scheme.background.hex(),
            "--ui-bg-surface" to scheme.surface.hex(),
            "--ui-bg-editor" to scheme.surfaceContainerLow.hex(),
            "--ui-bg-elevated" to scheme.surfaceContainerHigh.hex(),
            "--ui-bg-subtle" to scheme.surfaceContainer.hex(),
            "--ui-text-primary" to scheme.onSurface.hex(),
            "--ui-text-secondary" to scheme.onSurfaceVariant.hex(),
            "--ui-text-tertiary" to scheme.onSurfaceVariant.hex(),
            "--ui-accent" to scheme.primary.hex(),
            "--ui-accent-foreground" to scheme.onPrimary.hex(),
            "--ui-stroke-primary" to scheme.outline.hex(),
            "--ui-stroke-secondary" to scheme.outlineVariant.hex(),
            "--ui-stroke-tertiary" to scheme.outlineVariant.hex(),
            "--ui-danger" to scheme.error.hex(),
            "--font-sans" to "system-ui, -apple-system, Roboto, sans-serif",
            "--font-mono" to "ui-monospace, SFMono-Regular, Menlo, monospace",
            "--host-mono" to "ui-monospace, SFMono-Regular, Menlo, monospace",
        )
    }

    internal fun extractHexRgb(element: JsonElement?): Int? {
        val raw =
            when (element) {
                is JsonPrimitive -> element.content
                is JsonObject -> (element["hex"] as? JsonPrimitive)?.content
                else -> null
            } ?: return null
        return parseHexRgb(raw)
    }

    internal fun parseHexRgb(raw: String): Int? {
        val cleaned = raw.trim().removePrefix("#")
        val expanded =
            when (cleaned.length) {
                3 -> cleaned.map { "$it$it" }.joinToString("")
                6 -> cleaned
                8 -> cleaned.substring(0, 6)
                else -> return null
            }
        return expanded.toIntOrNull(16)
    }
}
