package com.m57.hermescontrol.plugins

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference

/**
 * Renders a parsed Markdown plugin directive (`::name{key="value" ...}`) inside a chat message.
 *
 * - When a desktop SDK plugin claims `name` (via `TRANSCRIPT_DIRECTIVE_AREA`) and Safe Mode is
 *   off, mounts the plugin's real React surface inside [PluginSurfaceWebView] with auto-sizing.
 * - Otherwise renders a clean native Material 3 fallback so raw `::nextsteps{...}` or
 *   `::blocks{...}` syntax never leaks into the transcript:
 *   - For `nextsteps`, renders interactive suggestion chips (`q1`..`q9`) wired to composer submit.
 *   - For other unclaimed directives, renders a compact titled widget summary card.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PluginDirectiveBlock(
    name: String,
    attrs: Map<String, String>,
    isStreaming: Boolean = false,
    sessionId: String? = null,
    modifier: Modifier = Modifier,
) {
    val snapshot by PluginHostRuntime.snapshot.collectAsState()
    val claimed =
        remember(snapshot.directives, snapshot.safeMode, name) {
            if (snapshot.safeMode) {
                null
            } else {
                snapshot.directives.firstOrNull { it.name.equals(name, ignoreCase = true) }
            }
        }

    if (claimed != null) {
        val pluginId = claimed.source.removePrefix("plugin:").takeIf { it.isNotBlank() }
        PluginSurfaceWebView(
            spec =
                PluginSurfaceMountSpec.Directive(
                    directiveName = name,
                    attrs = attrs,
                    sessionId = sessionId,
                    streaming = isStreaming,
                    pluginId = pluginId,
                ),
            autoHeight = true,
            minHeight = 64.dp,
            maxAutoHeight = 560.dp,
            modifier = modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("plugin_directive_$name"),
        )
        return
    }

    // Native interactive fallback for ::nextsteps{q1="...", q2="...", rec="1"}
    if (name.equals("nextsteps", ignoreCase = true)) {
        val suggestions =
            remember(attrs) {
                attrs.entries
                    .filter { (k, v) -> k.matches(Regex("q\\d+", RegexOption.IGNORE_CASE)) && v.isNotBlank() }
                    .sortedBy { (k, _) -> k.drop(1).toIntOrNull() ?: Int.MAX_VALUE }
                    .map { (k, v) -> k.drop(1) to v.trim() }
            }
        val recommended = attrs["rec"]?.trim()
        if (suggestions.isNotEmpty()) {
            FlowRow(
                modifier =
                    modifier
                        .fillMaxWidth()
                        .padding(
                            vertical = 6.dp,
                        ).testTag("plugin_directive_nextsteps_fallback"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                suggestions.forEach { (idx, promptText) ->
                    val isRec = recommended != null && recommended == idx
                    if (isRec) {
                        AssistChip(
                            onClick = {
                                PluginHostRuntime.dispatchComposerAction(
                                    PluginComposerAction.Submit(sessionId = sessionId, text = promptText),
                                )
                            },
                            label = {
                                Text(
                                    text = promptText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            },
                        )
                    } else {
                        SuggestionChip(
                            onClick = {
                                PluginHostRuntime.dispatchComposerAction(
                                    PluginComposerAction.Submit(sessionId = sessionId, text = promptText),
                                )
                            },
                            label = {
                                Text(
                                    text = promptText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
            return
        }
    }

    // Clean neutral card for other unclaimed directives (e.g., ::blocks{id="..."} when plugin not loaded)
    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("plugin_directive_fallback_$name"),
        shape = RoundedCornerShape(10.dp),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text =
                        if (isStreaming) {
                            stringResource(R.string.plugins_directive_loading, name)
                        } else {
                            stringResource(R.string.plugins_directive_fallback_label, name)
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (attrs.isNotEmpty()) {
                val summary =
                    attrs.entries
                        .take(4)
                        .joinToString(" · ") { (k, v) -> "$k: $v" }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Preview(name = "Dark", widthDp = 360, heightDp = 240, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PluginDirectiveBlockDarkPreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginDirectiveBlock(
                    name = "nextsteps",
                    attrs =
                        mapOf(
                            "q1" to "Run the unit tests",
                            "q2" to "Compare the gateway diff",
                            "q3" to "Open a draft PR",
                            "rec" to "1",
                        ),
                )
                PluginDirectiveBlock(
                    name = "blocks",
                    attrs = mapOf("id" to "chart-01", "title" to "Latency Breakdown"),
                )
            }
        }
    }
}

@Preview(name = "Light", widthDp = 360, heightDp = 240)
@Composable
private fun PluginDirectiveBlockLightPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PluginDirectiveBlock(
                    name = "nextsteps",
                    attrs =
                        mapOf(
                            "q1" to "Run the unit tests",
                            "q2" to "Compare the gateway diff",
                            "rec" to "1",
                        ),
                )
                PluginDirectiveBlock(
                    name = "blocks",
                    attrs = mapOf("id" to "chart-01", "title" to "Latency Breakdown"),
                )
            }
        }
    }
}
