package com.m57.hermescontrol.ui.chat.components

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.model.ProcessInfo
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.LocalHermesStatusColors
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.chat.SubagentControlState
import com.m57.hermescontrol.ui.chat.SubagentIndicator
import com.m57.hermescontrol.ui.chat.SubagentToolCall
import com.m57.hermescontrol.ui.chat.SubagentTranscriptUiState
import com.m57.hermescontrol.ui.chat.TodoItem
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveFilledTonalButton as FilledTonalButton
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Inspection sheet displaying active & completed subagent tasks and agent todos (issue #1030).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubagentInspectionSheet(
    indicators: List<SubagentIndicator> = emptyList(),
    todos: List<TodoItem> = emptyList(),
    processes: List<ProcessInfo> = emptyList(),
    killingProcessId: String? = null,
    onKillProcess: ((String) -> Unit)? = null,
    inspectingSubagentId: String? = null,
    subagentTranscript: SubagentTranscriptUiState? = null,
    onToggleTranscript: ((String) -> Unit)? = null,
    onRetryTranscript: (() -> Unit)? = null,
    onSteerSubagent: ((SubagentIndicator, String) -> Unit)? = null,
    onStopSubagent: ((SubagentIndicator) -> Unit)? = null,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    var killTarget by remember { mutableStateOf<ProcessInfo?>(null) }

    killTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { killTarget = null },
            title = { Text(stringResource(R.string.processes_kill_title)) },
            text = { Text(stringResource(R.string.processes_kill_desc, target.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onKillProcess?.invoke(target.sessionId)
                        killTarget = null
                    },
                    modifier = Modifier.testTag("process_kill_confirm"),
                ) { Text(stringResource(R.string.processes_kill_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { killTarget = null }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = modifier.testTag("subagent_inspection_sheet"),
    ) {
        SubagentInspectionContent(
            indicators = indicators,
            todos = todos,
            processes = processes,
            killingProcessId = killingProcessId,
            onKillProcess = if (onKillProcess != null) ({ killTarget = it }) else null,
            inspectingSubagentId = inspectingSubagentId,
            subagentTranscript = subagentTranscript,
            onToggleTranscript = onToggleTranscript,
            onRetryTranscript = onRetryTranscript,
            onSteerSubagent = onSteerSubagent,
            onStopSubagent = onStopSubagent,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun SubagentInspectionContent(
    indicators: List<SubagentIndicator> = emptyList(),
    todos: List<TodoItem> = emptyList(),
    processes: List<ProcessInfo> = emptyList(),
    killingProcessId: String? = null,
    onKillProcess: ((ProcessInfo) -> Unit)? = null,
    inspectingSubagentId: String? = null,
    subagentTranscript: SubagentTranscriptUiState? = null,
    onToggleTranscript: ((String) -> Unit)? = null,
    onRetryTranscript: (() -> Unit)? = null,
    onSteerSubagent: ((SubagentIndicator, String) -> Unit)? = null,
    onStopSubagent: ((SubagentIndicator) -> Unit)? = null,
    onDismiss: () -> Unit = {},
    initialExpandedTodoIds: Set<String> = emptySet(),
    initialExpandedSubagentKeys: Set<String> = emptySet(),
    initialCollapsedSections: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val todoTree = remember(todos) { buildTodoTree(todos) }
    val defaultCollapsedParents = remember(todoTree) { collectParentTodoIds(todoTree) }
    var collapsedParentIds by remember(todoTree) { mutableStateOf(defaultCollapsedParents) }
    var expandedTodoIds by remember { mutableStateOf(initialExpandedTodoIds) }
    var expandedSubagentKeys by remember { mutableStateOf(initialExpandedSubagentKeys) }
    var collapsedSections by remember { mutableStateOf(initialCollapsedSections) }
    val displayRows = remember(todoTree, collapsedParentIds) { flattenTodoTree(todoTree, collapsedParentIds) }
    val completedTodos = remember(todos) { todos.count { it.isCompleted } }
    val runningProcesses = remember(processes) { processes.count { it.isRunning } }
    val activeSubagents = remember(indicators) { indicators.count { it.isRunning || it.isSteered || it.isQueued } }
    val failedSubagents = remember(indicators) { indicators.count { it.isFailed } }

    fun toggleSection(sectionKey: String) {
        collapsedSections =
            if (sectionKey in collapsedSections) {
                collapsedSections - sectionKey
            } else {
                collapsedSections + sectionKey
            }
    }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.FormatListBulleted,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.subagent_task_plan_inspection),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            HermesTooltip(stringResource(R.string.action_close)) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (indicators.isEmpty() && todos.isEmpty() && processes.isEmpty()) {
            Text(
                text = stringResource(R.string.subagent_no_active),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (todos.isNotEmpty()) {
                    val isTodosExpanded = SECTION_TODOS !in collapsedSections
                    item(key = "todos_header") {
                        InspectionSectionHeader(
                            sectionKey = SECTION_TODOS,
                            icon = Icons.AutoMirrored.Filled.FormatListBulleted,
                            title = stringResource(R.string.subagent_agent_plan).uppercase(),
                            summary = "$completedTodos/${todos.size}",
                            summaryTone =
                                if (completedTodos == todos.size) {
                                    SectionTone.SUCCESS
                                } else {
                                    SectionTone.NEUTRAL
                                },
                            progress = completedTodos.toFloat() / todos.size.coerceAtLeast(1),
                            expanded = isTodosExpanded,
                            onClick = { toggleSection(SECTION_TODOS) },
                        )
                    }
                    if (isTodosExpanded) {
                        itemsIndexed(
                            items = displayRows,
                            key = { _, row -> "todo-${row.todo.id}_${row.depth}" },
                        ) { index, row ->
                            val isTextExpanded = row.todo.id in expandedTodoIds
                            TodoInspectionCard(
                                row = row,
                                shape = groupedItemShape(index, displayRows.size),
                                isTextExpanded = isTextExpanded,
                                onToggleExpand = {
                                    expandedTodoIds =
                                        if (isTextExpanded) {
                                            expandedTodoIds - row.todo.id
                                        } else {
                                            expandedTodoIds + row.todo.id
                                        }
                                    if (row.hasChildren) {
                                        collapsedParentIds =
                                            if (row.todo.id in collapsedParentIds) {
                                                collapsedParentIds - row.todo.id
                                            } else {
                                                collapsedParentIds + row.todo.id
                                            }
                                    }
                                },
                            )
                        }
                    }
                }

                if (processes.isNotEmpty()) {
                    val isProcessesExpanded = SECTION_PROCESSES !in collapsedSections
                    item(key = "processes_header") {
                        InspectionSectionHeader(
                            sectionKey = SECTION_PROCESSES,
                            icon = Icons.Filled.Terminal,
                            title = stringResource(R.string.subagent_processes_header).uppercase(),
                            summary =
                                if (runningProcesses > 0) {
                                    stringResource(R.string.subagent_processes_live, runningProcesses)
                                } else {
                                    "${processes.size}"
                                },
                            summaryTone = if (runningProcesses > 0) SectionTone.ACTIVE else SectionTone.NEUTRAL,
                            expanded = isProcessesExpanded,
                            onClick = { toggleSection(SECTION_PROCESSES) },
                            modifier = Modifier.padding(top = if (todos.isNotEmpty()) 14.dp else 0.dp),
                        )
                    }
                    if (isProcessesExpanded) {
                        itemsIndexed(
                            items = processes,
                            key = { _, process -> "process-${process.sessionId}" },
                        ) { index, process ->
                            ProcessInspectionCard(
                                process = process,
                                shape = groupedItemShape(index, processes.size),
                                isKilling = killingProcessId == process.sessionId,
                                onKill = if (onKillProcess != null) ({ onKillProcess(process) }) else null,
                            )
                        }
                    }
                }

                if (indicators.isNotEmpty()) {
                    val isSubagentsExpanded = SECTION_SUBAGENTS !in collapsedSections
                    val subagentSummary =
                        buildList {
                            if (activeSubagents > 0) add("$activeSubagents active")
                            if (failedSubagents > 0) add("$failedSubagents failed")
                            if (isEmpty()) add("${indicators.size}") else add("${indicators.size} total")
                        }.joinToString(" · ")
                    val subagentTone =
                        when {
                            failedSubagents > 0 -> SectionTone.ERROR
                            activeSubagents > 0 -> SectionTone.ACTIVE
                            else -> SectionTone.NEUTRAL
                        }
                    item(key = "subagents_header") {
                        InspectionSectionHeader(
                            sectionKey = SECTION_SUBAGENTS,
                            icon = Icons.Filled.Groups,
                            title = stringResource(R.string.subagent_subagents_header).uppercase(),
                            summary = subagentSummary,
                            summaryTone = subagentTone,
                            expanded = isSubagentsExpanded,
                            onClick = { toggleSection(SECTION_SUBAGENTS) },
                            modifier =
                                Modifier.padding(
                                    top = if (todos.isNotEmpty() || processes.isNotEmpty()) 14.dp else 0.dp,
                                ),
                        )
                    }
                    if (isSubagentsExpanded) {
                        itemsIndexed(
                            items = indicators,
                            key = { index, indicator ->
                                "subagent-${indicator.subagentId ?: indicator.goal ?: "${indicator.type}_$index"}"
                            },
                        ) { index, indicator ->
                            val itemKey =
                                "subagent-${indicator.subagentId ?: indicator.goal ?: "${indicator.type}_$index"}"
                            val isInspectingThis =
                                indicator.subagentId != null && indicator.subagentId == inspectingSubagentId
                            val isExpanded = itemKey in expandedSubagentKeys || isInspectingThis
                            InspectionItemCard(
                                indicator = indicator,
                                shape =
                                    if (isExpanded) {
                                        RoundedCornerShape(14.dp)
                                    } else {
                                        groupedItemShape(index, indicators.size)
                                    },
                                expanded = isExpanded,
                                onToggleExpand = {
                                    expandedSubagentKeys =
                                        if (itemKey in expandedSubagentKeys) {
                                            expandedSubagentKeys - itemKey
                                        } else {
                                            expandedSubagentKeys + itemKey
                                        }
                                },
                                isInspectingTranscript = isInspectingThis,
                                transcriptState = if (isInspectingThis) subagentTranscript else null,
                                onToggleTranscript = onToggleTranscript,
                                onRetryTranscript = onRetryTranscript,
                                onSteer =
                                    if (onSteerSubagent != null) {
                                        { message -> onSteerSubagent(indicator, message) }
                                    } else {
                                        null
                                    },
                                onStop =
                                    if (onStopSubagent != null) {
                                        { onStopSubagent(indicator) }
                                    } else {
                                        null
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

private const val SECTION_TODOS = "todos"
private const val SECTION_PROCESSES = "processes"
private const val SECTION_SUBAGENTS = "subagents"

private enum class SectionTone {
    NEUTRAL,
    ACTIVE,
    SUCCESS,
    ERROR,
}

private fun groupedItemShape(
    index: Int,
    count: Int,
): Shape {
    val outer = 16.dp
    val inner = 4.dp
    return when {
        count <= 1 -> {
            RoundedCornerShape(outer)
        }

        index == 0 -> {
            RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        }

        index == count - 1 -> {
            RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        }

        else -> {
            RoundedCornerShape(inner)
        }
    }
}

private fun collectParentTodoIds(nodes: List<TodoNode>): Set<String> {
    val result = mutableSetOf<String>()

    fun visit(node: TodoNode) {
        if (node.children.isNotEmpty()) {
            result.add(node.item.id)
            node.children.forEach(::visit)
        }
    }
    nodes.forEach(::visit)
    return result
}

@Composable
private fun InspectionSectionHeader(
    sectionKey: String,
    icon: ImageVector,
    title: String,
    summary: String,
    expanded: Boolean,
    onClick: () -> Unit,
    summaryTone: SectionTone = SectionTone.NEUTRAL,
    progress: Float? = null,
    modifier: Modifier = Modifier,
) {
    val statusColors = LocalHermesStatusColors.current
    val (pillContainer, pillContent) =
        when (summaryTone) {
            SectionTone.ACTIVE -> {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) to MaterialTheme.colorScheme.primary
            }

            SectionTone.SUCCESS -> {
                statusColors.success.copy(alpha = 0.14f) to statusColors.success
            }

            SectionTone.ERROR -> {
                statusColors.error.copy(alpha = 0.14f) to statusColors.error
            }

            SectionTone.NEUTRAL -> {
                MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
            }
        }

    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onClick)
                .testTag("section_toggle_$sectionKey")
                .padding(horizontal = 4.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = pillContainer,
            ) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = pillContent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription =
                    stringResource(
                        if (expanded) R.string.subagent_collapse else R.string.subagent_expand,
                    ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        if (progress != null) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp)),
                color = if (progress >= 1f) statusColors.success else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

/** Row for one running background process: command, pid/uptime/cwd subtitle, and a kill button. */
@Composable
private fun ProcessInspectionCard(
    process: ProcessInfo,
    isKilling: Boolean,
    onKill: (() -> Unit)?,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("process_row_${process.sessionId}"),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = process.title,
                    style =
                        MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                        ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = process.subtitle
                if (subtitle.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onKill != null) {
                Spacer(modifier = Modifier.width(8.dp))
                if (isKilling) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    HermesTooltip(stringResource(R.string.processes_kill_cd)) {
                        IconButton(
                            onClick = onKill,
                            modifier = Modifier.size(36.dp).testTag("process_kill_${process.sessionId}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Stop,
                                contentDescription = stringResource(R.string.processes_kill_cd),
                                tint = LocalHermesStatusColors.current.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "pid 42 · 1m 5s · /cwd" — only the parts the gateway reported. */
internal val ProcessInfo.subtitle: String
    get() =
        listOfNotNull(
            pid?.let { "pid $it" },
            uptimeSeconds?.let(::formatProcessUptime),
            cwd,
        ).joinToString(" · ")

internal fun formatProcessUptime(seconds: Int): String {
    val m = seconds / 60
    return when {
        m <= 0 -> "${seconds}s"
        m < 60 -> "${m}m ${seconds % 60}s"
        else -> "${m / 60}h ${m % 60}m"
    }
}

/**
 * Node in the hierarchical todo tree.
 */
data class TodoNode(
    val item: TodoItem,
    val children: List<TodoNode> = emptyList(),
    val depth: Int = 0,
)

/**
 * Flattened row representation ready for lazy column rendering with indentation and collapse state.
 */
data class TodoDisplayRow(
    val todo: TodoItem,
    val depth: Int,
    val hasChildren: Boolean,
    val isExpanded: Boolean,
    val completedSubtasksCount: Int,
    val totalSubtasksCount: Int,
)

/**
 * Constructs a hierarchical tree from a flat list of [TodoItem]s using the [TodoItem.parent] property.
 */
fun buildTodoTree(todos: List<TodoItem>): List<TodoNode> {
    val itemsById = todos.associateBy { it.id }
    val childrenByParent = mutableMapOf<String, MutableList<TodoItem>>()
    val rootItems = mutableListOf<TodoItem>()

    for (item in todos) {
        val p = item.parent
        if (p != null && itemsById.containsKey(p) && p != item.id) {
            childrenByParent.getOrPut(p) { mutableListOf() }.add(item)
        } else {
            rootItems.add(item)
        }
    }

    fun buildNode(
        item: TodoItem,
        depth: Int,
    ): TodoNode {
        val children = childrenByParent[item.id]?.map { buildNode(it, depth + 1) } ?: emptyList()
        return TodoNode(item = item, children = children, depth = depth)
    }

    return rootItems.map { buildNode(it, 0) }
}

fun getAllDescendantTodos(node: TodoNode): List<TodoItem> {
    val descendants = mutableListOf<TodoItem>()
    for (child in node.children) {
        descendants.add(child.item)
        descendants.addAll(getAllDescendantTodos(child))
    }
    return descendants
}

fun flattenTodoTree(
    nodes: List<TodoNode>,
    collapsedParentIds: Set<String>,
): List<TodoDisplayRow> {
    val result = mutableListOf<TodoDisplayRow>()

    fun traverse(node: TodoNode) {
        val isExpanded = node.item.id !in collapsedParentIds
        val descendants = getAllDescendantTodos(node)
        val completedCount = descendants.count { it.isCompleted }
        val totalCount = descendants.size

        result.add(
            TodoDisplayRow(
                todo = node.item,
                depth = node.depth,
                hasChildren = node.children.isNotEmpty(),
                isExpanded = isExpanded,
                completedSubtasksCount = completedCount,
                totalSubtasksCount = totalCount,
            ),
        )
        if (node.children.isNotEmpty() && isExpanded) {
            for (child in node.children) {
                traverse(child)
            }
        }
    }

    for (root in nodes) {
        traverse(root)
    }
    return result
}

@Composable
private fun TodoInspectionCard(
    row: TodoDisplayRow,
    shape: Shape = RoundedCornerShape(12.dp),
    isTextExpanded: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val todo = row.todo
    val depth = row.depth
    val startPadding = (depth * 20).coerceAtMost(60).dp

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = startPadding)
                .testTag("todo_row_${todo.id}")
                .then(
                    if (onToggleExpand != null) {
                        Modifier.clickable(onClick = onToggleExpand)
                    } else {
                        Modifier
                    },
                ),
        shape = shape,
        color =
            if (depth > 0) {
                MaterialTheme.colorScheme.surfaceContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = if (isTextExpanded) Alignment.Top else Alignment.CenterVertically,
        ) {
            val statusColors = LocalHermesStatusColors.current
            val (statusIcon, statusTint) =
                when {
                    todo.isCompleted -> {
                        Icons.Filled.CheckCircle to statusColors.success
                    }

                    todo.isInProgress -> {
                        Icons.Filled.Autorenew to MaterialTheme.colorScheme.primary
                    }

                    todo.isCancelled -> {
                        Icons.Filled.Cancel to statusColors.warning
                    }

                    else -> {
                        Icons.Filled.RadioButtonUnchecked to
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    }
                }

            if (depth > 0) {
                Text(
                    text = "↳",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(end = 6.dp),
                )
            }

            Icon(
                imageVector = statusIcon,
                contentDescription = null,
                tint = statusTint,
                modifier = Modifier.size(if (depth > 0) 16.dp else 18.dp),
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = todo.content,
                style =
                    if (depth > 0) {
                        MaterialTheme.typography.bodySmall.copy(
                            textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        )
                    } else {
                        MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else TextDecoration.None,
                        )
                    },
                fontWeight = if (todo.isInProgress) FontWeight.Bold else FontWeight.Normal,
                color =
                    if (todo.isCompleted) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                maxLines = if (isTextExpanded) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )

            if (row.hasChildren) {
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        text = "${row.completedSubtasksCount}/${row.totalSubtasksCount}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = if (row.isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription =
                        stringResource(
                            if (row.isExpanded) R.string.subagent_collapse else R.string.subagent_expand,
                        ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InspectionItemCard(
    indicator: SubagentIndicator,
    shape: Shape = RoundedCornerShape(12.dp),
    expanded: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
    isInspectingTranscript: Boolean = false,
    transcriptState: SubagentTranscriptUiState? = null,
    onToggleTranscript: ((String) -> Unit)? = null,
    onRetryTranscript: (() -> Unit)? = null,
    onSteer: ((String) -> Unit)? = null,
    onStop: (() -> Unit)? = null,
    initialThinkingExpanded: Boolean = false,
) {
    var showSteerInput by remember { mutableStateOf(false) }
    var steerText by remember { mutableStateOf("") }
    var showThinking by remember(indicator.subagentId ?: indicator.goal) {
        mutableStateOf(initialThinkingExpanded)
    }
    val statusColors = LocalHermesStatusColors.current
    val controlsEnabled =
        !indicator.subagentId.isNullOrBlank() && !indicator.isControlPending && !indicator.controlsUnavailable

    val (statusIcon, statusTint, statusLabel) =
        when {
            indicator.isComplete -> {
                Triple(
                    Icons.Filled.CheckCircle,
                    statusColors.success,
                    stringResource(R.string.subagent_status_completed),
                )
            }

            indicator.isFailed -> {
                Triple(
                    Icons.Filled.Cancel,
                    statusColors.error,
                    stringResource(R.string.subagent_status_failed),
                )
            }

            indicator.isCancelled -> {
                Triple(
                    Icons.Filled.Cancel,
                    statusColors.warning,
                    stringResource(R.string.subagent_status_cancelled),
                )
            }

            indicator.isSteered -> {
                Triple(
                    Icons.AutoMirrored.Filled.AltRoute,
                    MaterialTheme.colorScheme.primary,
                    stringResource(R.string.subagent_status_steered),
                )
            }

            indicator.isQueued -> {
                Triple(
                    Icons.Filled.HourglassEmpty,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    stringResource(R.string.subagent_status_running),
                )
            }

            else -> {
                Triple(
                    Icons.Filled.Autorenew,
                    MaterialTheme.colorScheme.primary,
                    stringResource(R.string.subagent_status_running),
                )
            }
        }

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = if (expanded) 4.dp else 0.dp),
        shape = shape,
        color =
            if (expanded) {
                MaterialTheme.colorScheme.surfaceContainerHighest
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
    ) {
        Column {
            // Header Row: Status Icon, Goal, Status Badge, and Expand Chevron
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("subagent_toggle_${indicator.subagentId ?: "active"}")
                        .then(
                            if (onToggleExpand != null) {
                                Modifier.clickable(onClick = onToggleExpand)
                            } else {
                                Modifier
                            },
                        ).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = null,
                    tint = statusTint,
                    modifier =
                        Modifier
                            .padding(top = if (expanded) 2.dp else 0.dp)
                            .size(18.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))

                indicator.taskIndex?.let { index ->
                    Text(
                        text = "#$index",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = if (expanded) 2.dp else 0.dp, end = 6.dp),
                    )
                }

                Text(
                    text = indicator.goal ?: stringResource(R.string.subagent_task_fallback),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (expanded) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusTint.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusTint,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                if (onToggleExpand != null) {
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription =
                            stringResource(
                                if (expanded) R.string.subagent_collapse else R.string.subagent_expand,
                            ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .padding(top = if (expanded) 1.dp else 0.dp)
                                .size(18.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                ) {
                    // Duration & Model info
                    if (indicator.durationSeconds != null || !indicator.model.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (indicator.durationSeconds != null) {
                                Text(
                                    text = stringResource(R.string.subagent_duration, indicator.durationSeconds),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!indicator.model.isNullOrBlank()) {
                                Text(
                                    text = indicator.model,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                )
                            }
                        }
                    }

                    if (!indicator.summary.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.subagent_summary, indicator.summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // Live Tool-Call Badges (#1248)
                    if (indicator.toolCalls.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val visibleTools = indicator.toolCalls.takeLast(MAX_VISIBLE_TOOL_BADGES)
                        val totalTools = maxOf(indicator.toolCount ?: 0, indicator.toolCalls.size)
                        val hiddenCount = (totalTools - visibleTools.size).coerceAtLeast(0)
                        FlowRow(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("subagent_tool_badges_${indicator.subagentId ?: "active"}"),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (hiddenCount > 0) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                ) {
                                    Text(
                                        text = stringResource(R.string.subagent_tools_more, hiddenCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            visibleTools.forEachIndexed { index, toolCall ->
                                val isLatestActive = indicator.isRunning && index == visibleTools.lastIndex
                                val badgeContainer =
                                    if (isLatestActive) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLowest
                                    }
                                val badgeContent =
                                    if (isLatestActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = badgeContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Build,
                                            contentDescription = null,
                                            tint = badgeContent,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text =
                                                if (!toolCall.preview.isNullOrBlank()) {
                                                    "${toolCall.toolName}: ${toolCall.preview}"
                                                } else {
                                                    toolCall.toolName
                                                },
                                            style =
                                                MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                ),
                                            color = badgeContent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Expandable Live Thinking Stream (#1248)
                    if (indicator.thinkingChunks.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { showThinking = !showThinking }
                                        .testTag("subagent_thinking_toggle_${indicator.subagentId ?: "active"}")
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Psychology,
                                    contentDescription = null,
                                    tint =
                                        if (indicator.isRunning) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text =
                                        stringResource(
                                            R.string.subagent_thinking_header,
                                            indicator.thinkingChunks.size,
                                        ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector =
                                        if (showThinking) {
                                            Icons.Filled.ExpandLess
                                        } else {
                                            Icons.Filled.ExpandMore
                                        },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            AnimatedVisibility(visible = showThinking) {
                                Column(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    indicator.thinkingChunks.forEach { chunk ->
                                        Text(
                                            text = chunk,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Live Transcript Logs
                    if (indicator.logs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                    .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.subagent_live_transcript),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.outline,
                                fontSize = 9.sp,
                            )
                            indicator.logs.forEach { logLine ->
                                Text(
                                    text = "› ${logLine.text}",
                                    style =
                                        MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                        ),
                                    color =
                                        if (logLine.isError) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                )
                            }
                        }
                    }

                    // Full Rolling Transcript Disclosure (issue #1089)
                    if (!indicator.subagentId.isNullOrBlank() && onToggleTranscript != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { onToggleTranscript(indicator.subagentId) },
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("subagent_transcript_toggle_${indicator.subagentId}"),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector =
                                    if (isInspectingTranscript) {
                                        Icons.Filled.ExpandLess
                                    } else {
                                        Icons.Filled.Terminal
                                    },
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text =
                                    if (isInspectingTranscript) {
                                        stringResource(R.string.subagent_hide_transcript)
                                    } else {
                                        stringResource(R.string.subagent_inspect_transcript)
                                    },
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }

                        AnimatedVisibility(visible = isInspectingTranscript) {
                            Column(modifier = Modifier.padding(top = 8.dp)) {
                                SubagentTranscriptView(
                                    state = transcriptState,
                                    onRetry = onRetryTranscript,
                                )
                            }
                        }
                    }

                    indicator.controlState?.let { control ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (indicator.isControlPending) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                            Text(
                                text = stringResource(control.messageResource()),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.testTag("subagent_control_${indicator.subagentId}"),
                            )
                        }
                    }

                    // Interactive Controls for active subagent (issue #1030)
                    if (indicator.isRunning || indicator.isSteered) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (onSteer != null) {
                                FilledTonalButton(
                                    onClick = { showSteerInput = !showSteerInput },
                                    enabled = controlsEnabled,
                                    modifier =
                                        Modifier
                                            .weight(
                                                1f,
                                            ).testTag("subagent_steer_${indicator.subagentId ?: indicator.goal}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.AltRoute,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.subagent_action_steer))
                                }
                            }

                            if (onStop != null) {
                                OutlinedButton(
                                    onClick = onStop,
                                    enabled = controlsEnabled,
                                    modifier =
                                        Modifier.testTag(
                                            "subagent_stop_${indicator.subagentId ?: indicator.goal}",
                                        ),
                                    colors =
                                        ButtonDefaults.outlinedButtonColors(
                                            contentColor = statusColors.error,
                                        ),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.subagent_action_stop))
                                }
                            }
                        }

                        // Inline Steering Input Field
                        AnimatedVisibility(visible = showSteerInput) {
                            Column(modifier = Modifier.padding(top = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedTextField(
                                        value = steerText,
                                        enabled = controlsEnabled,
                                        onValueChange = { steerText = it },
                                        placeholder = {
                                            Text(
                                                text = stringResource(R.string.subagent_steer_placeholder),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                        keyboardActions =
                                            KeyboardActions(
                                                onSend = {
                                                    if (controlsEnabled && steerText.isNotBlank()) {
                                                        onSteer?.invoke(steerText)
                                                        steerText = ""
                                                        showSteerInput = false
                                                    }
                                                },
                                            ),
                                        modifier = Modifier.weight(1f),
                                        textStyle = MaterialTheme.typography.bodySmall,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    HermesTooltip(stringResource(R.string.subagent_action_steer)) {
                                        IconButton(
                                            onClick = {
                                                if (controlsEnabled && steerText.isNotBlank()) {
                                                    onSteer?.invoke(steerText)
                                                    steerText = ""
                                                    showSteerInput = false
                                                }
                                            },
                                            enabled = controlsEnabled && steerText.isNotBlank(),
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.Send,
                                                contentDescription = stringResource(R.string.subagent_action_steer),
                                                tint =
                                                    if (controlsEnabled && steerText.isNotBlank()) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun SubagentControlState.messageResource(): Int =
    when (this) {
        SubagentControlState.STEERING -> R.string.subagent_control_steering
        SubagentControlState.STOPPING -> R.string.subagent_control_stopping
        SubagentControlState.STEER_QUEUED -> R.string.subagent_control_queued
        SubagentControlState.STEER_REJECTED -> R.string.subagent_control_rejected
        SubagentControlState.STOP_REQUESTED -> R.string.subagent_control_stop_requested
        SubagentControlState.NOT_FOUND -> R.string.subagent_control_not_found
        SubagentControlState.UNSUPPORTED -> R.string.subagent_control_unsupported
        SubagentControlState.ERROR -> R.string.subagent_control_error
    }

@Composable
private fun SubagentTranscriptView(
    state: SubagentTranscriptUiState?,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag("subagent_transcript_container"),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when {
                state == null || (state.isLoading && state.text.isEmpty()) -> {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.subagent_transcript_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                state.error != null && state.text.isEmpty() -> {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = state.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        if (onRetry != null) {
                            OutlinedButton(
                                onClick = onRetry,
                                modifier = Modifier.testTag("subagent_transcript_retry"),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.subagent_transcript_retry),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }

                state.isEmpty -> {
                    Text(
                        text = stringResource(R.string.subagent_transcript_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                                .testTag("subagent_transcript_empty"),
                    )
                }

                else -> {
                    // Header badges (truncation note & background loading indicator)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.subagent_live_transcript),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.outline,
                            fontSize = 9.sp,
                        )

                        if (state.isTruncated) {
                            Text(
                                text = stringResource(R.string.subagent_transcript_truncated),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                                fontSize = 8.sp,
                            )
                        }
                    }

                    if (state.isLoading) {
                        LinearProgressIndicator(
                            modifier =
                                Modifier
                                    .fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    val scrollState = rememberScrollState()
                    LaunchedEffect(state.text) {
                        scrollState.animateScrollTo(scrollState.maxValue)
                    }

                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 60.dp, max = 240.dp)
                                .verticalScroll(scrollState),
                    ) {
                        Text(
                            text = state.text,
                            style =
                                MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("subagent_transcript_text"),
                        )
                    }

                    if (state.error != null && onRetry != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.error,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            HermesTooltip(stringResource(R.string.subagent_transcript_retry)) {
                                IconButton(
                                    onClick = onRetry,
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Autorenew,
                                        contentDescription = stringResource(R.string.subagent_transcript_retry),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MAX_VISIBLE_TOOL_BADGES = 6

@Preview(name = "Live Subagent Light", widthDp = 360)
@Preview(name = "Live Subagent Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Live Subagent Narrow Large", widthDp = 320, fontScale = 1.5f)
@Composable
private fun InspectionItemCardLiveStreamPreview() {
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.padding(12.dp)) {
                InspectionItemCard(
                    indicator =
                        SubagentIndicator(
                            type = "subagent.tool",
                            goal = "Audit websocket event parser for reconnect gaps",
                            taskIndex = 1,
                            status = "running",
                            subagentId = "sub-42",
                            model = "gemini-2.5-pro",
                            durationSeconds = 14.2,
                            toolCount = 4,
                            toolCalls =
                                listOf(
                                    SubagentToolCall("read_file", "EventParser.kt"),
                                    SubagentToolCall("grep", "subagent.thinking"),
                                    SubagentToolCall("terminal", "./gradlew testDebugUnitTest"),
                                ),
                            thinkingChunks =
                                listOf(
                                    "Checking how child_session_id maps onto existing SubagentIndicator entries.",
                                    "Need to preserve streamed tool badges when subagent.list hydrates on reconnect.",
                                ),
                        ),
                    expanded = true,
                    initialThinkingExpanded = true,
                )
            }
        }
    }
}

@Preview(name = "Collapsed Overview Light", widthDp = 360, heightDp = 640)
@Composable
private fun SubagentInspectionCollapsedLightPreview() {
    SubagentInspectionCollapsedPreviewBody(ThemePreference.LIGHT)
}

@Preview(name = "Collapsed Overview Dark", widthDp = 360, heightDp = 640)
@Composable
private fun SubagentInspectionCollapsedDarkPreview() {
    SubagentInspectionCollapsedPreviewBody(ThemePreference.DARK)
}

@Composable
private fun SubagentInspectionCollapsedPreviewBody(themePreference: ThemePreference) {
    HermesControlTheme(themePreference = themePreference) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            SubagentInspectionContent(
                todos =
                    listOf(
                        TodoItem(
                            "1",
                            "Audit all websocket reconnect paths and replay buffers across profiles",
                            "completed",
                        ),
                        TodoItem(
                            "1a",
                            "Check EventParser sequence fencing on resume",
                            "completed",
                            parent = "1",
                        ),
                        TodoItem(
                            "1b",
                            "Verify stale profile frames are dropped",
                            "completed",
                            parent = "1",
                        ),
                        TodoItem(
                            "2",
                            "Refactor Task & Plan Inspection rows to collapse to one line with ellipsis by default",
                            "in_progress",
                        ),
                        TodoItem(
                            "3",
                            "Verify tap-to-expand state survives recomposition and transcript toggle opens card",
                            "pending",
                        ),
                        TodoItem(
                            "4",
                            "Update androidTest assertions for collapsed-by-default subagent rows",
                            "pending",
                        ),
                    ),
                processes =
                    listOf(
                        ProcessInfo(
                            sessionId = "proc-1",
                            command = "nix develop -c ./gradlew compileDebugKotlin",
                            pid = 4821,
                            uptimeSeconds = 73,
                            cwd = "/home/m57/Projects/hermes-mobile",
                            status = "running",
                        ),
                        ProcessInfo(
                            sessionId = "proc-2",
                            command = "python3 -m http.server 8080",
                            pid = 4902,
                            uptimeSeconds = 215,
                            cwd = "/home/m57/Projects/hermes-agent",
                            status = "running",
                        ),
                    ),
                indicators =
                    listOf(
                        SubagentIndicator(
                            type = "subagent.tool",
                            goal = "Audit websocket event parser for reconnect gaps and stale sequence handling",
                            taskIndex = 1,
                            status = "running",
                            subagentId = "sub-1",
                            model = "gemini-2.5-pro",
                            durationSeconds = 18.4,
                            toolCount = 5,
                            toolCalls = listOf(SubagentToolCall("read_file", "EventParser.kt")),
                        ),
                        SubagentIndicator(
                            type = "subagent.complete",
                            goal = "Check Kotlin Compose preview layout regressions in light and dark themes",
                            taskIndex = 2,
                            status = "completed",
                            subagentId = "sub-2",
                            durationSeconds = 42.1,
                        ),
                        SubagentIndicator(
                            type = "subagent.tool",
                            goal = "Inspect background process list decoding and kill confirmation state",
                            taskIndex = 3,
                            status = "failed",
                            subagentId = "sub-3",
                            durationSeconds = 9.0,
                        ),
                        SubagentIndicator(
                            type = "subagent.complete",
                            goal = "Summarize F-Droid reproducible build checks across recent PRs",
                            taskIndex = 4,
                            status = "completed",
                            subagentId = "sub-4",
                            durationSeconds = 12.7,
                        ),
                    ),
                initialExpandedSubagentKeys = setOf("subagent-sub-1"),
                initialCollapsedSections = setOf(SECTION_PROCESSES),
            )
        }
    }
}
