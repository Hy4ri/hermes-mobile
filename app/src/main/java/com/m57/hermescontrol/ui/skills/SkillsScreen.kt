package com.m57.hermescontrol.ui.skills

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.skills.components.HubBrowseView
import com.m57.hermescontrol.ui.skills.components.InstalledSkillsView
import com.m57.hermescontrol.ui.skills.components.SkillEditorDialog
import com.m57.hermescontrol.ui.skills.components.SkillPreviewDialog

internal const val CATEGORY_ALL = "All"

@Composable
fun SkillsActions(viewModel: SkillsViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (state.viewMode == SkillsViewMode.INSTALLED) {
        HermesIconButton(
            imageVector = Icons.Filled.CloudDownload,
            label = stringResource(R.string.content_desc_update_skills_hub),
            onClick = { viewModel.updateSkillsFromHub() },
        )
    }
}

@Composable
fun SkillsBody(
    viewModel: SkillsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedStatus by rememberSaveable { mutableStateOf(SkillFilter.ALL_STATUSES) }
    var selectedCategory by rememberSaveable { mutableStateOf(CATEGORY_ALL) }

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        // ── View mode tabs ──────────────────────────────────────
        ExpressiveChoiceRow(
            options =
                listOf(
                    stringResource(R.string.skills_mode_installed),
                    stringResource(R.string.skills_mode_hub),
                ),
            selectedIndex = if (state.viewMode == SkillsViewMode.INSTALLED) 0 else 1,
            onSelect = { index ->
                viewModel.setViewMode(if (index == 0) SkillsViewMode.INSTALLED else SkillsViewMode.HUB)
            },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
        )

        when (state.viewMode) {
            SkillsViewMode.INSTALLED -> {
                InstalledSkillsView(
                    state = state,
                    query = query,
                    onQueryChange = { query = it },
                    selectedStatus = selectedStatus,
                    onStatusChange = { selectedStatus = it },
                    selectedCategory = selectedCategory,
                    onCategoryChange = { selectedCategory = it },
                    onToggle = viewModel::toggleSkill,
                    onEdit = viewModel::loadSkillContent,
                    onUninstall = viewModel::uninstallSkill,
                    onSetSourceFilter = viewModel::setSourceFilter,
                    sourceFilter = state.sourceFilter,
                    isUninstalling = state.isUninstalling,
                    uninstallingSkillName = state.uninstallingSkillName,
                    isLockSaving = state.isLocking,
                    lockingSkillName = state.lockingSkillName,
                    onToggleLock = viewModel::lockSkill,
                    onRefresh = viewModel::loadSkills,
                    onBrowseHub = { viewModel.setViewMode(SkillsViewMode.HUB) },
                )
            }

            SkillsViewMode.HUB -> {
                HubBrowseView(
                    state = state,
                    hubQuery = state.hubQuery,
                    onHubQueryChange = viewModel::setHubQuery,
                    onSearch = viewModel::searchHub,
                    onClearSearch = viewModel::clearHubSearch,
                    onInstall = viewModel::installSkill,
                    onPreviewHubSkill = viewModel::previewHubSkill,
                    onScanHubSkill = viewModel::scanHubSkill,
                    onClearHubScan = viewModel::clearHubScan,
                    onLoadHubSources = viewModel::loadHubSources,
                    isInstalling = state.isInstalling,
                    installingSkillName = state.installingSkillName,
                )
            }
        }
    }

    // ── Dialogs ────────────────────────────────────────────────────

    state.editingSkillName?.let { skillName ->
        SkillEditorDialog(
            skillName = skillName,
            isLoading = state.isLoadingContent,
            initialContent = state.skillContent,
            isSaving = state.isSavingContent,
            saveSuccess = state.saveContentSuccess,
            onSave = { content -> viewModel.saveSkillContent(skillName, content) },
            onDismiss = { viewModel.clearEditor() },
            onClearSaveSuccess = { viewModel.clearSaveSuccess() },
        )
    }

    state.previewSkillName?.let { skillName ->
        SkillPreviewDialog(
            skillName = skillName,
            isLoading = state.isLoadingPreview,
            content = state.previewSkillContent,
            onDismiss = { viewModel.clearPreview() },
        )
    }

    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = viewModel::clearToast,
    )
}
