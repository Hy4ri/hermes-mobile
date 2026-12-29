package com.m57.hermescontrol.ui.config

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.m57.hermescontrol.data.model.ConfigIssue
import com.m57.hermescontrol.data.model.ConfigSchemaResponse
import com.m57.hermescontrol.data.model.SchemaField
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import kotlinx.serialization.json.JsonPrimitive

private fun samplePreviewState(
    yamlMode: Boolean = false,
    withSchema: Boolean = true,
): ConfigUiState {
    val schema =
        if (withSchema) {
            ConfigSchemaResponse(
                fields =
                    mapOf(
                        "agent.max_turns" to
                            SchemaField(
                                type = "number",
                                description = "Maximum tool-calling turns per user message before pausing.",
                                category = "agent",
                            ),
                        "agent.streaming" to
                            SchemaField(
                                type = "boolean",
                                description = "Stream assistant tokens incrementally to connected clients.",
                                category = "agent",
                            ),
                        "agent.timezone" to
                            SchemaField(
                                type = "select",
                                description = "IANA timezone used for cron schedules and daily timestamps.",
                                category = "agent",
                                options = listOf("UTC", "Asia/Amman", "America/New_York", "Europe/London"),
                                searchable = true,
                                clearable = true,
                            ),
                        "gateway.host" to
                            SchemaField(
                                type = "string",
                                description = "Bind address for the HTTP/WebSocket gateway.",
                                category = "gateway",
                            ),
                    ),
                category_order = listOf("agent"),
            )
        } else {
            null
        }

    return ConfigUiState(
        values =
            mapOf(
                "agent.max_turns" to JsonPrimitive(40),
                "agent.streaming" to JsonPrimitive(true),
                "agent.timezone" to JsonPrimitive("Asia/Amman"),
                "gateway.host" to JsonPrimitive("0.0.0.0"),
                "custom.flag" to JsonPrimitive("enabled"),
            ),
        schema = schema,
        defaults =
            mapOf(
                "agent.max_turns" to JsonPrimitive(25),
                "agent.streaming" to JsonPrimitive(true),
                "agent.timezone" to JsonPrimitive("UTC"),
            ),
        uncoveredPaths = listOf("custom.flag"),
        issues =
            listOf(
                ConfigIssue(
                    severity = "warning",
                    message = "Custom provider 'local-vllm' is missing base_url.",
                    hint = "Set providers.local-vllm.base_url or remove the unused entry.",
                ),
            ),
        path = "/home/m57/.hermes/config.yaml",
        yamlText = "agent:\n  max_turns: 40\n  streaming: true\n  timezone: Asia/Amman\n",
        yamlOriginalText = "agent:\n  max_turns: 25\n  streaming: true\n  timezone: Asia/Amman\n",
        modifiedKeys = if (withSchema) setOf("agent.max_turns") else emptySet(),
        activeCategory = "agent",
        yamlMode = yamlMode,
    )
}

@Composable
private fun PreviewHost(
    themePreference: ThemePreference,
    state: ConfigUiState,
) {
    HermesControlTheme(themePreference = themePreference) {
        Surface {
            ConfigContent(
                state = state,
                onModeToggle = {},
                onSearchQueryChange = {},
                onCategoryChange = {},
                onFieldChange = { _, _ -> },
                onResetField = {},
                onClearField = {},
                onSave = {},
                onDiscard = {},
                onYamlTextChange = {},
                onYamlSave = {},
                onYamlDiscard = {},
                onResetCategory = {},
            )
        }
    }
}

@Preview(name = "Config Form Light", widthDp = 360, heightDp = 720)
@Composable
private fun ConfigFormLightPreview() {
    PreviewHost(ThemePreference.LIGHT, samplePreviewState())
}

@Preview(name = "Config Form Dark", widthDp = 360, heightDp = 720)
@Composable
private fun ConfigFormDarkPreview() {
    PreviewHost(ThemePreference.DARK, samplePreviewState())
}

@Preview(name = "Config Form Narrow Large Font", widthDp = 320, heightDp = 720, fontScale = 1.5f)
@Composable
private fun ConfigFormNarrowLargeFontPreview() {
    PreviewHost(ThemePreference.LIGHT, samplePreviewState())
}

@Preview(name = "Config Form RTL", widthDp = 360, heightDp = 720, locale = "ar")
@Composable
private fun ConfigFormRtlPreview() {
    PreviewHost(ThemePreference.DARK, samplePreviewState())
}

@Preview(name = "Config YAML Dirty", widthDp = 360, heightDp = 720)
@Composable
private fun ConfigYamlDirtyPreview() {
    PreviewHost(ThemePreference.DARK, samplePreviewState(yamlMode = true))
}

@Preview(name = "Config Schema Fallback", widthDp = 360, heightDp = 720)
@Composable
private fun ConfigSchemaFallbackPreview() {
    PreviewHost(ThemePreference.LIGHT, samplePreviewState(withSchema = false))
}
