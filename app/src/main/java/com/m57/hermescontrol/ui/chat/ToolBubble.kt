package com.m57.hermescontrol.ui.chat

import android.content.ClipData
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.model.DelegationOutcome
import com.m57.hermescontrol.plugins.PluginHostRuntime
import com.m57.hermescontrol.plugins.PluginSurfaceMountSpec
import com.m57.hermescontrol.plugins.PluginSurfaceWebView
import com.m57.hermescontrol.theme.HermesStatusColors
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.ui.chat.tool.ToolView
import com.m57.hermescontrol.ui.chat.tool.ToolViewBuilder
import com.m57.hermescontrol.ui.chat.tool.ToolViewCache
import com.m57.hermescontrol.ui.chat.tool.render.DelegateTaskRenderer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton

/**
 * Composes the collapsed summary lines for a tool card.
 *
 * The header row already shows the tool name, so when the engine's title is
 * just the generic humanized name ("Fact Store" for fact_store) it is
 * dropped and the subtitle merges into the emoji line instead, one
 * identity per bubble. Descriptive titles ("Searched \"cats\"", "Ran ls")
 * stay on line one with the subtitle on line two.
 *
 * Returns null when there is nothing to show (lone emoji, no subtitle).
 */
internal fun composeToolSummaryLines(
    view: ToolView,
    toolName: String?,
): Pair<String, String?>? {
    val titleIsGeneric = view.title.equals(ToolViewBuilder.genericTitleFor(toolName), ignoreCase = true)
    val subtitle = view.subtitle.takeIf { it.isNotBlank() && it != view.title }
    val statsSuffix = view.diffStats?.let { " (+${it.added}/-${it.removed})" } ?: ""

    val firstLine: String
    val secondLine: String?
    if (titleIsGeneric) {
        firstLine =
            buildString {
                if (subtitle != null) {
                    append(subtitle)
                }
                append(statsSuffix)
                view.countLabel?.let { append(" ($it)") }
            }
        secondLine = null
    } else {
        firstLine =
            buildString {
                append(view.title)
                append(statsSuffix)
                view.countLabel?.let { append(" ($it)") }
            }
        secondLine = subtitle
    }

    return firstLine.takeIf { it.isNotBlank() }?.let { it to secondLine }
}

/**
 * Single-line variant of [composeToolSummaryLines] for the collapsed tool row.
 *
 * The subtitle is joined to the first line with a middle dot instead of being
 * dropped, so it stays available before the line is ellipsized.
 */
internal fun composeToolSummaryLine(
    view: ToolView,
    toolName: String?,
): String? =
    composeToolSummaryLines(view, toolName)?.let { (firstLine, secondLine) ->
        if (secondLine.isNullOrBlank()) firstLine else "$firstLine · $secondLine"
    }

/**
 * One tool call in the transcript.
 *
 * Collapsed, it is a single flat line (execution state icon, tool name, one
 * merged summary line) with no card chrome. Tapping it expands into the full
 * card: structured payload, Show Raw JSON toggle, risk chip and timestamp.
 * The expanded header (not the payload) is the collapse control, so text
 * selection inside the payload keeps working.
 */
@Composable
internal fun ToolBubble(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    searchQuery: String = "",
    isCurrentMatch: Boolean = false,
    delegationOutcomes: List<DelegationOutcome> = emptyList(),
    onImageClick: ((ImageViewerModel) -> Unit)? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showRawJson by rememberSaveable { mutableStateOf(false) }
    val baseView =
        remember(message.content, message.toolName, message.isToolRunning) {
            ToolViewCache.getOrParse(message.content, message.toolName, message.isToolRunning)
        }
    val view =
        remember(baseView, message.content, message.toolName, delegationOutcomes) {
            val isDelegateTask =
                message.toolName == "delegate_task" ||
                    (message.toolName == null && message.content.contains("delegation_id"))
            if (baseView != null && isDelegateTask && delegationOutcomes.isNotEmpty()) {
                DelegateTaskRenderer.applyOutcomes(message.content, baseView, delegationOutcomes)
            } else {
                baseView
            }
        }
    val disclosure =
        stringResource(
            if (expanded) R.string.chat_tool_group_collapse else R.string.chat_tool_group_expand,
        )

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 1.dp)
                .animateContentSize(),
    ) {
        if (expanded) {
            ToolExpandedCard(
                message = message,
                view = view,
                disclosure = disclosure,
                showRawJson = showRawJson,
                onShowRawJsonChange = { showRawJson = it },
                searchQuery = searchQuery,
                isCurrentMatch = isCurrentMatch,
                onImageClick = onImageClick,
                onCollapse = {
                    expanded = false
                    showRawJson = false
                },
            )
        } else {
            ToolCollapsedRow(
                message = message,
                view = view,
                disclosure = disclosure,
                searchQuery = searchQuery,
                isCurrentMatch = isCurrentMatch,
                onExpand = { expanded = true },
            )
        }
    }
}

/** Flat one-line disclosure row: state icon, tool name, merged summary. */
@Composable
private fun ToolCollapsedRow(
    message: ChatMessage,
    view: ToolView?,
    disclosure: String,
    searchQuery: String,
    isCurrentMatch: Boolean,
    onExpand: () -> Unit,
) {
    val statusColors = LocalHermesStatusColors.current
    val contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    val progress = message.progressPreview?.takeIf { message.isToolRunning && it.isNotBlank() }
    val summary = progress ?: view?.let { composeToolSummaryLine(it, message.toolName) }
    val riskData = message.toolOutputRiskData
    val showRisk =
        riskData != null &&
            (riskData.risk == "medium" || riskData.risk == "high" || riskData.redacted)

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("tool_row_collapsed")
                .semantics { stateDescription = disclosure }
                .clickable(role = Role.Button, onClickLabel = disclosure, onClick = onExpand)
                .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ToolStatusIndicator(
            message = message,
            contentColor = contentColor,
            statusColors = statusColors,
        )
        Text(
            text =
                buildHighlightedString(
                    view?.serverDisplayName ?: message.toolName ?: stringResource(R.string.chat_tool_fallback),
                    searchQuery,
                    isCurrentMatch,
                    statusColors,
                ),
            style =
                MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontFamily.Monospace,
                ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (summary != null) {
            Text(
                text = buildHighlightedString(summary, searchQuery, isCurrentMatch, statusColors),
                style =
                    MaterialTheme.typography.bodySmall.copy(
                        color = contentColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        if (showRisk) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = stringResource(R.string.chat_tool_output_risk),
                tint = statusColors.warning,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** The full tool card, shown only after the collapsed line is tapped. */
@Composable
private fun ToolExpandedCard(
    message: ChatMessage,
    view: ToolView?,
    disclosure: String,
    showRawJson: Boolean,
    onShowRawJsonChange: (Boolean) -> Unit,
    searchQuery: String,
    isCurrentMatch: Boolean,
    onImageClick: ((ImageViewerModel) -> Unit)?,
    onCollapse: () -> Unit,
) {
    val contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    val statusColors = LocalHermesStatusColors.current

    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showCopyButton by remember { mutableStateOf(false) }

    // Auto-dismiss copy button after 4 seconds
    LaunchedEffect(showCopyButton) {
        if (showCopyButton) {
            delay(4000)
            showCopyButton = false
        }
    }

    Card(
        modifier = Modifier.testTag("tool_row_expanded"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = RoundedCornerShape(8.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .animateContentSize()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            // Header doubles as the collapse control; the payload below keeps
            // its own selection gestures.
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics { stateDescription = disclosure }
                        .clickable(role = Role.Button, onClickLabel = disclosure, onClick = onCollapse),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ToolBubbleHeader(
                        message = message,
                        contentColor = contentColor,
                        statusColors = statusColors,
                        displayName = view?.serverDisplayName,
                        searchQuery = searchQuery,
                        isCurrentMatch = isCurrentMatch,
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ExpandLess,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }

            // ── Tool progress preview (tool.progress) ──
            if (message.isToolRunning && !message.progressPreview.isNullOrEmpty()) {
                Text(
                    text =
                        buildHighlightedString(
                            message.progressPreview,
                            searchQuery,
                            isCurrentMatch,
                            statusColors,
                        ),
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            color = contentColor,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp, start = 22.dp),
                )
            }

            // ── Security risk chip (tool.output_risk) ──
            val riskData = message.toolOutputRiskData
            if (riskData != null && (riskData.risk == "medium" || riskData.risk == "high" || riskData.redacted)) {
                SecurityRiskChip(riskData, contentColor)
            }

            Spacer(modifier = Modifier.height(6.dp))

            val hostSnapshot by PluginHostRuntime.snapshot.collectAsState()
            val authorizedToolMedia =
                remember(hostSnapshot, message.toolName) {
                    val tool = message.toolName.orEmpty()
                    if (!hostSnapshot.safeMode && tool.isNotBlank()) {
                        hostSnapshot.findAuthorizedToolMediaRenderer(tool)
                    } else {
                        null
                    }
                }
            if (!showRawJson && authorizedToolMedia != null && !message.isToolRunning) {
                val parsedResultJson =
                    remember(message.content) {
                        runCatching {
                            Json.parseToJsonElement(message.content) as? JsonObject
                        }.getOrNull() ?: buildJsonObject { put("raw", message.content) }
                    }
                PluginSurfaceWebView(
                    spec =
                        PluginSurfaceMountSpec.ToolMedia(
                            toolName = message.toolName.orEmpty(),
                            resultJson = parsedResultJson,
                            pluginId = authorizedToolMedia.source.removePrefix("plugin:").takeIf { it.isNotBlank() },
                        ),
                    autoHeight = true,
                    minHeight = 72.dp,
                    maxAutoHeight = 480.dp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }

            if (showRawJson) {
                ToolRawJsonView(rawContent = message.content)

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.chat_tool_show_parsed),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary,
                            textDecoration = TextDecoration.Underline,
                        ),
                    modifier =
                        Modifier
                            .testTag("chat_tool_show_parsed")
                            .clickable(role = Role.Button) { onShowRawJsonChange(false) },
                )
            } else if (view != null) {
                // Clean structured expanded view
                Box {
                    SelectionContainer {
                        ExpandedToolContent(view, contentColor, statusColors, onImageClick = onImageClick)
                    }
                    CopyButton(
                        visible = showCopyButton,
                        textToCopy = message.content,
                        onCopy = { showCopyButton = false },
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 8.dp, y = (-8).dp),
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.chat_tool_show_raw),
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            color = MaterialTheme.colorScheme.primary,
                            textDecoration = TextDecoration.Underline,
                        ),
                    modifier =
                        Modifier
                            .testTag("chat_tool_show_raw")
                            .clickable(role = Role.Button) { onShowRawJsonChange(true) },
                )
            } else {
                // Unparseable content, show raw JSON
                ToolRawJsonView(rawContent = message.content)
            }

            // ── Timestamp ──
            Text(
                text = formatTimestamp(message.timestamp, DateFormat.is24HourFormat(LocalContext.current)),
                color = contentColor,
                style = MaterialTheme.typography.labelSmall,
                modifier =
                    Modifier
                        .align(Alignment.End)
                        .padding(top = 4.dp)
                        .testTag("tool_timestamp"),
            )
        }
    }
}

@Composable
private fun CopyButton(
    visible: Boolean,
    textToCopy: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(),
        exit = fadeOut() + scaleOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
            shadowElevation = 6.dp,
        ) {
            IconButton(
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, textToCopy)))
                    }
                    onCopy()
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.content_desc_copy),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
