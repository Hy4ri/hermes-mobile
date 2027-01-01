package com.m57.hermescontrol.ui.kanban.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.ui.common.ExpressiveSwitch as Switch
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KanbanFilterSheet(
    assignees: List<String>,
    tenants: List<String>,
    selectedAssignee: String?,
    selectedTenant: String?,
    workflowTemplateIds: List<String>,
    currentStepKeys: List<String>,
    selectedWorkflowTemplateId: String?,
    selectedCurrentStepKey: String?,
    includeArchived: Boolean,
    groupRunning: Boolean,
    onSelectAssignee: (String?) -> Unit,
    onSelectTenant: (String?) -> Unit,
    onSelectWorkflowFilters: (String?, String?) -> Unit,
    onToggleIncludeArchived: (Boolean) -> Unit,
    onToggleGroupRunning: (Boolean) -> Unit,
    onClearFilters: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.kanban_filter_view_options),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = onClearFilters) {
                    Text(stringResource(R.string.kanban_clear_all))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Show Archived Switch
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
            ) {
                Text(stringResource(R.string.kanban_show_archived), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = includeArchived,
                    onCheckedChange = onToggleIncludeArchived,
                    modifier = Modifier.testTag("kanban_show_archived"),
                )
            }

            // Group Running Switch
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
            ) {
                Text(stringResource(R.string.kanban_group_running), style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = groupRunning,
                    onCheckedChange = onToggleGroupRunning,
                    modifier = Modifier.testTag("kanban_group_running"),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text(
                "Workflow template",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            FilterChoiceRow("All templates", selectedWorkflowTemplateId == null) {
                onSelectWorkflowFilters(null, selectedCurrentStepKey)
            }
            workflowTemplateIds.forEach { value ->
                FilterChoiceRow(value, selectedWorkflowTemplateId == value) {
                    onSelectWorkflowFilters(value, selectedCurrentStepKey)
                }
            }
            Text(
                stringResource(R.string.kanban_current_step),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            FilterChoiceRow(stringResource(R.string.kanban_all_steps), selectedCurrentStepKey == null) {
                onSelectWorkflowFilters(selectedWorkflowTemplateId, null)
            }
            currentStepKeys.forEach { value ->
                FilterChoiceRow(value, selectedCurrentStepKey == value) {
                    onSelectWorkflowFilters(selectedWorkflowTemplateId, value)
                }
            }

            // Assignee Filter
            Text(
                text = stringResource(R.string.kanban_assignee),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(vertical = 4.dp),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelectAssignee(null) }
                        .padding(vertical = 4.dp),
            ) {
                RadioButton(
                    selected = selectedAssignee == null,
                    onClick = { onSelectAssignee(null) },
                )
                Text(stringResource(R.string.kanban_all_assignees), style = MaterialTheme.typography.bodyMedium)
            }

            assignees.forEach { assignee ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelectAssignee(assignee) }
                            .padding(vertical = 4.dp),
                ) {
                    RadioButton(
                        selected = selectedAssignee == assignee,
                        onClick = { onSelectAssignee(assignee) },
                    )
                    Text(assignee, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (tenants.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                Text(
                    text = stringResource(R.string.kanban_tenant),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(vertical = 4.dp),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTenant(null) }
                            .padding(vertical = 4.dp),
                ) {
                    RadioButton(
                        selected = selectedTenant == null,
                        onClick = { onSelectTenant(null) },
                    )
                    Text(stringResource(R.string.kanban_all_tenants), style = MaterialTheme.typography.bodyMedium)
                }

                tenants.forEach { tenant ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTenant(tenant) }
                                .padding(vertical = 4.dp),
                    ) {
                        RadioButton(
                            selected = selectedTenant == tenant,
                            onClick = { onSelectTenant(tenant) },
                        )
                        Text(tenant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun FilterChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp),
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
