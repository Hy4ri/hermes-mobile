package com.m57.hermescontrol.ui.profiles

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.ChatScreen
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.AgentCatalogEntry
import com.m57.hermescontrol.data.model.InstalledCatalogAgent
import com.m57.hermescontrol.profilelock.ProfileLockSetDialog
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.ExpressiveChoiceRow
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.resolvedToastMessage
import com.m57.hermescontrol.ui.model.components.ModelPickerDialog
import com.m57.hermescontrol.ui.profiles.components.AgentCatalogDetailDialog
import com.m57.hermescontrol.ui.profiles.components.AgentCatalogInstallDialog
import com.m57.hermescontrol.ui.profiles.components.AgentsMarketplaceView
import com.m57.hermescontrol.ui.profiles.components.ProfileBuilderView
import com.m57.hermescontrol.ui.profiles.components.validateProfileName
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    viewModel: ProfilesViewModel = viewModel { ProfilesViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()

    var soulEditProfileName by remember { mutableStateOf<String?>(null) }
    var modelEditProfileName by remember { mutableStateOf<String?>(null) }

    var cloneProfileName by remember { mutableStateOf<String?>(null) }
    var newCloneName by remember { mutableStateOf("") }

    var descEditProfileName by remember { mutableStateOf<String?>(null) }
    var tempDescription by remember { mutableStateOf("") }

    var renameProfileName by remember { mutableStateOf<String?>(null) }
    var newRenameName by remember { mutableStateOf("") }

    var deleteProfileName by remember { mutableStateOf<String?>(null) }

    var setupCmdProfileName by remember { mutableStateOf<String?>(null) }
    var copiedSetupCmd by remember { mutableStateOf(false) }

    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    var isBuildingProfile by remember { mutableStateOf(false) }
    var lockProfileName by remember { mutableStateOf<String?>(null) }
    var agentNameProfile by remember { mutableStateOf<String?>(null) }
    var installCatalogEntry by remember { mutableStateOf<AgentCatalogEntry?>(null) }
    var detailCatalogTarget by remember { mutableStateOf<Pair<AgentCatalogEntry?, InstalledCatalogAgent?>?>(null) }
    val context = LocalContext.current

    LaunchedEffect(dataScope) {
        viewModel.clearScopeOwnedState()
        viewModel.loadProfiles()
        if (state.selectedTab == ProfilesTab.MARKETPLACE) {
            viewModel.catalog.loadCatalog(forceRefresh = true)
        }
    }

    ToastEffect(
        toastMessage = resolvedToastMessage(state.toastRes, state.toastArgs, state.toastMessage),
        onClearToast = viewModel::clearToast,
    )

    agentNameProfile?.let { name ->
        AgentNameDialog(
            connectionProfileId = dataScope?.connectionProfileId,
            profileName = name,
            onDismiss = { agentNameProfile = null },
        )
    }

    lockProfileName?.let { name ->
        val enabledToast = stringResource(R.string.profile_lock_enabled_toast, name)
        ProfileLockSetDialog(
            profileName = name,
            onDismiss = { lockProfileName = null },
            onDone = {
                lockProfileName = null
                Toast
                    .makeText(
                        context,
                        enabledToast,
                        Toast.LENGTH_SHORT,
                    ).show()
                // Profiles is protected now; return to the chat on the locked profile.
                NavigationController.resetTo(ChatScreen)
            },
        )
    }

    HermesScaffold(
        title = {
            Text(
                if (isBuildingProfile) {
                    "Create Profile"
                } else {
                    stringResource(R.string.screen_profiles)
                },
            )
        },
        navigationIcon =
            if (isBuildingProfile) {
                NavIcon.Back { isBuildingProfile = false }
            } else {
                onOpenDrawer?.let { NavIcon.Menu(it) }
            },
        isRefreshing =
            when {
                isBuildingProfile -> false
                state.selectedTab == ProfilesTab.MARKETPLACE -> state.isCatalogLoading
                else -> state.isLoading
            },
        onRefresh =
            when {
                isBuildingProfile -> {
                    null
                }

                state.selectedTab == ProfilesTab.MARKETPLACE -> {
                    { viewModel.catalog.loadCatalog(forceRefresh = true) }
                }

                else -> {
                    { viewModel.loadProfiles(forceRefresh = true) }
                }
            },
        actions = {
            if (!isBuildingProfile) {
                if (state.selectedTab == ProfilesTab.PROFILES && state.hasHiddenProfiles) {
                    HermesIconButton(
                        imageVector =
                            if (state.showHidden) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                        label =
                            stringResource(
                                if (state.showHidden) {
                                    R.string.profiles_hide_hidden
                                } else {
                                    R.string.profiles_show_hidden
                                },
                            ),
                        onClick = { viewModel.toggleShowHidden() },
                        modifier = Modifier.testTag("profiles_action_toggle_hidden"),
                    )
                }
                HermesIconButton(
                    imageVector = Icons.Default.Add,
                    label = stringResource(R.string.profiles_create),
                    onClick = {
                        isBuildingProfile = true
                        viewModel.loadBuilderData()
                    },
                )
            }
        },
    ) { paddingValues ->
        if (isBuildingProfile) {
            ProfileBuilderView(
                state = state,
                viewModel = viewModel,
                onCancel = { isBuildingProfile = false },
            )
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                ExpressiveChoiceRow(
                    options =
                        listOf(
                            stringResource(R.string.profiles_tab_mine),
                            stringResource(R.string.profiles_tab_marketplace),
                        ),
                    selectedIndex = if (state.selectedTab == ProfilesTab.PROFILES) 0 else 1,
                    onSelect = { index ->
                        viewModel.catalog.setTab(if (index == 0) ProfilesTab.PROFILES else ProfilesTab.MARKETPLACE)
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                )

                when {
                    state.selectedTab == ProfilesTab.MARKETPLACE -> {
                        AgentsMarketplaceView(
                            entries = state.filteredCatalogEntries,
                            installedByCatalogId = state.installedByCatalogId,
                            recalledAgents = state.recalledCatalogAgents,
                            query = state.catalogQuery,
                            tierFilter = state.catalogTierFilter,
                            isLoading = state.isCatalogLoading,
                            isUnsupported = state.catalogUnsupported,
                            errorMessage = state.catalogErrorMessage,
                            onQueryChange = viewModel.catalog::setQuery,
                            onTierFilterChange = viewModel.catalog::setTierFilter,
                            onInstall = { installCatalogEntry = it },
                            onOpenDetail = { entry, installedName ->
                                val copy =
                                    installedName?.let { name ->
                                        state.installedByCatalogId[entry.name]?.firstOrNull { it.name == name }
                                    }
                                detailCatalogTarget = entry to copy
                                viewModel.catalog.loadSetup(id = entry.name, installedName = copy?.name)
                            },
                            onOpenRecalled = { recalled ->
                                val matchingEntry = state.catalogEntries.firstOrNull { it.name == recalled.id }
                                detailCatalogTarget = matchingEntry to recalled
                                viewModel.catalog.loadSetup(id = recalled.id, installedName = recalled.name)
                            },
                            onRetry = { viewModel.catalog.loadCatalog(forceRefresh = true) },
                        )
                    }

                    state.isLoading && state.profiles.isEmpty() -> {
                        SkeletonListState()
                    }

                    state.errorMessage != null -> {
                        ErrorState(
                            message = state.errorMessage ?: "",
                            onRetry = { viewModel.loadProfiles() },
                        )
                    }

                    state.profiles.isEmpty() -> {
                        EmptyState(
                            title = stringResource(R.string.profiles_empty_title),
                            subtitle = stringResource(R.string.profiles_empty_desc),
                            onAction = { viewModel.loadProfiles() },
                            actionLabel = stringResource(R.string.content_desc_refresh),
                        )
                    }

                    state.displayProfiles.isEmpty() -> {
                        EmptyState(
                            title = stringResource(R.string.profiles_empty_title),
                            subtitle = stringResource(R.string.profiles_all_hidden_desc),
                            onAction = { viewModel.toggleShowHidden() },
                            actionLabel = stringResource(R.string.profiles_show_hidden),
                        )
                    }

                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (state.sharedGatewayProfiles.isNotEmpty()) {
                                item(key = "shared_gateway_summary") {
                                    SharedGatewaySummary(state.sharedGatewayProfiles)
                                }
                            }

                            items(state.displayProfiles, key = { it.name }) { profile ->
                                val isActive = profile.name == state.activeProfileName
                                val isProfileShared = profile.name in state.sharedGatewayProfiles
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors =
                                        CardDefaults.cardColors(
                                            containerColor =
                                                if (isActive) {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                },
                                        ),
                                    onClick = {
                                        if (!isActive) {
                                            viewModel.selectActiveProfile(profile.name)
                                        }
                                    },
                                ) {
                                    Column(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Text(
                                                        text =
                                                            profile.name.replaceFirstChar {
                                                                it
                                                                    .uppercase()
                                                            },
                                                        style = MaterialTheme.typography.titleLarge,
                                                        fontWeight = FontWeight.Bold,
                                                    )
                                                    val isProfileHidden =
                                                        profile.name in state.hiddenProfiles ||
                                                            profile.botMeta()?.hidden == true
                                                    if (isProfileHidden) {
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Box(
                                                            modifier =
                                                                Modifier
                                                                    .clip(RoundedCornerShape(4.dp))
                                                                    .background(
                                                                        MaterialTheme.colorScheme.surfaceVariant,
                                                                    ).padding(
                                                                        horizontal = 6.dp,
                                                                        vertical = 2.dp,
                                                                    ),
                                                        ) {
                                                            Text(
                                                                text =
                                                                    stringResource(
                                                                        R.string.profiles_hidden_badge,
                                                                    ),
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                            )
                                                        }
                                                    }
                                                    if (isProfileShared) {
                                                        val sharedGatewayContainer =
                                                            MaterialTheme.colorScheme.secondaryContainer
                                                        val onSharedGatewayContainer =
                                                            MaterialTheme.colorScheme.onSecondaryContainer
                                                        val sharedGatewayLabel =
                                                            stringResource(
                                                                R.string.profiles_shared_gateway_badge,
                                                            )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Box(
                                                            modifier =
                                                                Modifier
                                                                    .clip(RoundedCornerShape(4.dp))
                                                                    .background(sharedGatewayContainer)
                                                                    .padding(
                                                                        horizontal = 6.dp,
                                                                        vertical = 2.dp,
                                                                    ),
                                                        ) {
                                                            Text(
                                                                text = sharedGatewayLabel,
                                                                color = onSharedGatewayContainer,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                            )
                                                        }
                                                    }
                                                }
                                                val descriptionText =
                                                    if (!profile.description.isNullOrBlank()) {
                                                        profile.description
                                                    } else {
                                                        stringResource(
                                                            R.string.profiles_description_placeholder,
                                                        )
                                                    }
                                                val isPlaceholder = profile.description.isNullOrBlank()
                                                Spacer(modifier = Modifier.height(4.dp))
                                                Text(
                                                    text = descriptionText,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontStyle =
                                                        if (isPlaceholder) {
                                                            FontStyle.Italic
                                                        } else {
                                                            FontStyle.Normal
                                                        },
                                                    color =
                                                        if (isPlaceholder) {
                                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                                alpha = 0.6f,
                                                            )
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurfaceVariant
                                                        },
                                                )
                                                if (profile.description_auto == true) {
                                                    Spacer(modifier = Modifier.height(6.dp))
                                                    Box(
                                                        modifier =
                                                            Modifier
                                                                .clip(RoundedCornerShape(4.dp))
                                                                .background(
                                                                    MaterialTheme.colorScheme.errorContainer,
                                                                ).padding(
                                                                    horizontal = 6.dp,
                                                                    vertical = 2.dp,
                                                                ),
                                                    ) {
                                                        Text(
                                                            text =
                                                                stringResource(
                                                                    R.string.profiles_badge_auto_generated,
                                                                ),
                                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                        )
                                                    }
                                                }
                                            }
                                            if (isActive) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription =
                                                        stringResource(
                                                            R.string.profiles_content_desc_active,
                                                        ),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(start = 8.dp),
                                                )
                                            }

                                            var showMenu by remember { mutableStateOf(false) }

                                            Box {
                                                HermesTooltip(
                                                    label =
                                                        stringResource(
                                                            R.string.profiles_more_options,
                                                        ),
                                                ) {
                                                    IconButton(onClick = { showMenu = true }) {
                                                        Icon(
                                                            imageVector = Icons.Default.MoreVert,
                                                            contentDescription =
                                                                stringResource(
                                                                    R.string.profiles_more_options,
                                                                ),
                                                        )
                                                    }
                                                }

                                                DropdownMenu(
                                                    expanded = showMenu,
                                                    onDismissRequest = { showMenu = false },
                                                ) {
                                                    // #1643: lock this device to the active profile.
                                                    if (isActive) {
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    stringResource(
                                                                        R.string.profile_lock_menu_item,
                                                                    ),
                                                                )
                                                            },
                                                            leadingIcon = {
                                                                Icon(
                                                                    Icons.Default.Lock,
                                                                    contentDescription = null,
                                                                )
                                                            },
                                                            onClick = {
                                                                showMenu = false
                                                                lockProfileName = profile.name
                                                            },
                                                            modifier =
                                                                Modifier.testTag(
                                                                    "profiles_action_lock",
                                                                ),
                                                        )
                                                    }
                                                    // #1747: device-local agent name for this profile.
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    R.string.agent_name_menu_item,
                                                                ),
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            agentNameProfile = profile.name
                                                        },
                                                        modifier =
                                                            Modifier.testTag(
                                                                "profiles_action_agent_name",
                                                            ),
                                                    )
                                                    if (profile.is_default != true) {
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    stringResource(
                                                                        R.string.profiles_action_rename,
                                                                    ),
                                                                )
                                                            },
                                                            onClick = {
                                                                showMenu = false
                                                                renameProfileName = profile.name
                                                                newRenameName = profile.name
                                                            },
                                                        )
                                                    }
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    R.string.profiles_action_auto_describe,
                                                                ),
                                                            )
                                                        },
                                                        enabled = !state.isAutoDescribing,
                                                        onClick = {
                                                            showMenu = false
                                                            viewModel.autoDescribeProfile(profile.name)
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    R.string.profiles_action_edit_description,
                                                                ),
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            descEditProfileName = profile.name
                                                            tempDescription = profile.description ?: ""
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    R.string.profiles_action_clone,
                                                                ),
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            cloneProfileName = profile.name
                                                            newCloneName = ""
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    R.string.profiles_action_setup_command,
                                                                ),
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            setupCmdProfileName = profile.name
                                                        },
                                                    )
                                                    val isProfileHidden =
                                                        profile.name in state.hiddenProfiles ||
                                                            profile.botMeta()?.hidden == true
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                stringResource(
                                                                    if (isProfileHidden) {
                                                                        R.string.profiles_action_unhide
                                                                    } else {
                                                                        R.string.profiles_action_hide
                                                                    },
                                                                ),
                                                            )
                                                        },
                                                        onClick = {
                                                            showMenu = false
                                                            if (isProfileHidden) {
                                                                viewModel.unhideProfile(profile.name)
                                                            } else {
                                                                viewModel.hideProfile(profile.name)
                                                            }
                                                        },
                                                    )
                                                    if (profile.is_default != true) {
                                                        HorizontalDivider()
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    stringResource(R.string.action_delete),
                                                                    color = MaterialTheme.colorScheme.error,
                                                                )
                                                            },
                                                            onClick = {
                                                                showMenu = false
                                                                deleteProfileName = profile.name
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(12.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(
                                                    text =
                                                        stringResource(
                                                            R.string.profiles_label_model,
                                                            profile.model ?: "None",
                                                        ),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                Text(
                                                    text =
                                                        stringResource(
                                                            R.string.profiles_label_provider,
                                                            profile.provider ?: "None",
                                                        ),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text =
                                                        stringResource(
                                                            R.string.profiles_label_skills,
                                                            profile.skill_count ?: 0,
                                                        ),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                profile.path?.let {
                                                    Text(
                                                        text =
                                                            stringResource(
                                                                R.string.profiles_label_path,
                                                                it,
                                                            ),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color =
                                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                                                alpha = 0.8f,
                                                            ),
                                                    )
                                                }
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(16.dp))

                                        if (!isActive) {
                                            Button(
                                                onClick = { viewModel.selectActiveProfile(profile.name) },
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .padding(bottom = 8.dp),
                                            ) {
                                                Text(stringResource(R.string.profiles_action_activate))
                                            }
                                        }

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            OutlinedButton(
                                                onClick = {
                                                    soulEditProfileName = profile.name
                                                    viewModel.loadSoul(profile.name)
                                                },
                                                modifier = Modifier.padding(end = 8.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Edit,
                                                    contentDescription = null,
                                                    modifier = Modifier.width(16.dp),
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text(stringResource(R.string.profiles_action_edit_soul))
                                            }

                                            Button(
                                                onClick = {
                                                    modelEditProfileName = profile.name
                                                    viewModel.loadModelOptions()
                                                },
                                                modifier = Modifier.padding(end = 8.dp),
                                            ) {
                                                Text(stringResource(R.string.profiles_action_set_model))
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

    installCatalogEntry?.let { entry ->
        AgentCatalogInstallDialog(
            entry = entry,
            modelKey = state.catalogModelKey,
            isInstalling = state.isInstallingCatalogAgent,
            onDismiss = { installCatalogEntry = null },
            onConfirm = { profileName, displayName, copyModelKey ->
                viewModel.catalog.installAgent(
                    entry = entry,
                    profileName = profileName,
                    displayName = displayName,
                    copyModelKey = copyModelKey,
                    onSuccess = { installedName ->
                        installCatalogEntry = null
                        val copy =
                            InstalledCatalogAgent(
                                id = entry.name,
                                name = installedName,
                                displayName = displayName,
                                version = entry.version,
                            )
                        detailCatalogTarget = entry to copy
                        viewModel.catalog.loadSetup(id = entry.name, installedName = installedName)
                    },
                )
            },
        )
    }

    detailCatalogTarget?.let { (entry, installedCopy) ->
        val agentId = entry?.name ?: installedCopy?.id
        if (agentId != null) {
            AgentCatalogDetailDialog(
                entry = entry,
                installedAgent = installedCopy,
                setup = state.catalogSetup,
                isLoadingSetup = state.isLoadingCatalogSetup,
                setupError = state.catalogSetupError,
                busyPluginName = state.busyCatalogPluginName,
                isUpdating = state.isUpdatingCatalogAgent,
                onDismiss = {
                    detailCatalogTarget = null
                    viewModel.catalog.clearSetup()
                },
                onRetrySetup = {
                    viewModel.catalog.loadSetup(id = agentId, installedName = installedCopy?.name)
                },
                onInstall =
                    entry?.let { catalogEntry ->
                        {
                            detailCatalogTarget = null
                            viewModel.catalog.clearSetup()
                            installCatalogEntry = catalogEntry
                        }
                    },
                onApprovePlugin = { plugin, expectedToken ->
                    val name = installedCopy?.name ?: return@AgentCatalogDetailDialog
                    viewModel.catalog.approvePlugin(
                        id = agentId,
                        profileName = name,
                        plugin = plugin,
                        expectedToken = expectedToken,
                    )
                },
                onCheckPlugin = { plugin, phase, expectedToken ->
                    val name = installedCopy?.name ?: return@AgentCatalogDetailDialog
                    viewModel.catalog.checkPlugin(
                        id = agentId,
                        profileName = name,
                        plugin = plugin,
                        phase = phase,
                        expectedToken = expectedToken,
                    )
                },
                onApplyUpdate = { expectedToken, keepRunning, acceptSource ->
                    val name = installedCopy?.name ?: return@AgentCatalogDetailDialog
                    viewModel.catalog.applyUpdate(
                        id = agentId,
                        profileName = name,
                        expectedToken = expectedToken,
                        keepRunning = keepRunning,
                        acceptSource = acceptSource,
                    )
                },
            )
        }
    }

    if (soulEditProfileName != null) {
        val initialText = state.selectedSoulContent ?: ""
        val soulTextFieldState = rememberTextFieldState(initialText)

        LaunchedEffect(initialText) {
            if (soulTextFieldState.text.toString() != initialText) {
                soulTextFieldState.edit {
                    replace(0, length, initialText)
                }
            }
        }

        AlertDialog(
            onDismissRequest = {
                soulEditProfileName = null
                viewModel.closeSoulDialog()
            },
            title = {
                Text(
                    text =
                        stringResource(
                            R.string.profiles_title_edit_soul,
                            soulEditProfileName.orEmpty(),
                        ),
                )
            },
            text = {
                if (state.isLoadingSoul) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    OutlinedTextField(
                        state = soulTextFieldState,
                        modifier = Modifier.fillMaxWidth(),
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 10),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val profileName = soulEditProfileName
                        if (profileName != null) {
                            viewModel.saveSoul(profileName, soulTextFieldState.text.toString())
                        }
                        soulEditProfileName = null
                    },
                    enabled = !state.isLoadingSoul,
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        soulEditProfileName = null
                        viewModel.closeSoulDialog()
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (modelEditProfileName != null) {
        ModelPickerDialog(
            providers = state.modelProviders,
            title = stringResource(R.string.profiles_title_set_model, modelEditProfileName.orEmpty()),
            isLoading = state.isLoadingBuilderData && state.modelProviders.isEmpty(),
            pinnedModels = state.modelPickerPinned,
            onPinToggle = viewModel::togglePinModel,
            onSelect = { provider, model ->
                val profileName = modelEditProfileName
                if (profileName != null) {
                    viewModel.updateModel(profileName, provider, model)
                }
                modelEditProfileName = null
            },
            onDismiss = { modelEditProfileName = null },
        )
    }

    if (cloneProfileName != null) {
        AlertDialog(
            onDismissRequest = { cloneProfileName = null },
            title = {
                Text(
                    text =
                        stringResource(
                            R.string.profiles_title_clone,
                            cloneProfileName.orEmpty(),
                        ),
                )
            },
            text = {
                val errorMsg = if (newCloneName.isNotEmpty()) validateProfileName(newCloneName) else null
                OutlinedTextField(
                    value = newCloneName,
                    onValueChange = { newCloneName = it },
                    label = { Text(stringResource(R.string.profiles_label_new_name_input)) },
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val sourceName = cloneProfileName
                        if (sourceName != null && newCloneName.isNotBlank() &&
                            validateProfileName(newCloneName) == null
                        ) {
                            viewModel.cloneProfile(sourceName, newCloneName)
                        }
                        cloneProfileName = null
                    },
                    enabled = newCloneName.isNotBlank() && validateProfileName(newCloneName) == null,
                ) {
                    Text(stringResource(R.string.profiles_action_clone))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { cloneProfileName = null },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (descEditProfileName != null) {
        AlertDialog(
            onDismissRequest = { descEditProfileName = null },
            title = {
                Text(
                    text =
                        stringResource(
                            R.string.profiles_title_edit_description,
                            descEditProfileName.orEmpty(),
                        ),
                )
            },
            text = {
                OutlinedTextField(
                    value = tempDescription,
                    onValueChange = { tempDescription = it },
                    label = { Text(stringResource(R.string.profiles_label_description_input)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val profileName = descEditProfileName
                        if (profileName != null) {
                            viewModel.updateProfileDescription(profileName, tempDescription)
                        }
                        descEditProfileName = null
                    },
                ) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { descEditProfileName = null },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (renameProfileName != null) {
        AlertDialog(
            onDismissRequest = { renameProfileName = null },
            title = {
                Text(
                    text =
                        stringResource(
                            R.string.profiles_title_rename,
                            renameProfileName.orEmpty(),
                        ),
                )
            },
            text = {
                val errorMsg = if (newRenameName.isNotEmpty()) validateProfileName(newRenameName) else null
                OutlinedTextField(
                    value = newRenameName,
                    onValueChange = { newRenameName = it },
                    label = { Text(stringResource(R.string.profiles_label_new_name_input)) },
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val oldName = renameProfileName
                        if (oldName != null) {
                            viewModel.renameProfile(oldName, newRenameName.trim())
                        }
                        renameProfileName = null
                    },
                    enabled =
                        newRenameName.isNotBlank() &&
                            newRenameName != renameProfileName &&
                            validateProfileName(newRenameName) == null,
                ) {
                    Text(stringResource(R.string.profiles_action_rename))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { renameProfileName = null },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (deleteProfileName != null) {
        val profileToDelete = state.profiles.firstOrNull { it.name == deleteProfileName }
        AlertDialog(
            onDismissRequest = { deleteProfileName = null },
            title = {
                Text(
                    text =
                        stringResource(
                            R.string.profiles_title_delete,
                            deleteProfileName.orEmpty(),
                        ),
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text =
                            stringResource(
                                R.string.profiles_delete_warning,
                                deleteProfileName.orEmpty(),
                            ),
                    )
                    profileToDelete?.path?.let {
                        Text(
                            text = stringResource(R.string.profiles_delete_path, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (profileToDelete?.gateway_running == true) {
                        Text(
                            text = stringResource(R.string.profiles_delete_gateway_warning),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = deleteProfileName
                        if (name != null) {
                            viewModel.deleteProfile(name)
                        }
                        deleteProfileName = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteProfileName = null },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (setupCmdProfileName != null) {
        LaunchedEffect(setupCmdProfileName) {
            copiedSetupCmd = false
            setupCmdProfileName?.let { viewModel.fetchSetupCommand(it) }
        }
        AlertDialog(
            onDismissRequest = { setupCmdProfileName = null },
            title = {
                Text(
                    text =
                        stringResource(
                            R.string.profiles_title_setup_command,
                            setupCmdProfileName.orEmpty(),
                        ),
                )
            },
            text = {
                if (state.isLoadingSetupCommand) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(80.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = stringResource(R.string.profiles_setup_command_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(12.dp),
                        ) {
                            Text(
                                text = state.setupCommand.orEmpty(),
                                style =
                                    MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (!state.isLoadingSetupCommand && state.setupCommand != null) {
                    Button(
                        onClick = {
                            val text = AnnotatedString(state.setupCommand.orEmpty())
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, text))) }
                            copiedSetupCmd = true
                        },
                    ) {
                        Text(
                            text =
                                stringResource(
                                    if (copiedSetupCmd) {
                                        R.string.profiles_action_copied
                                    } else {
                                        R.string.profiles_action_copy
                                    },
                                ),
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { setupCmdProfileName = null },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SharedGatewaySummary(profiles: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.profiles_shared_gateway_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text =
                    pluralStringResource(
                        R.plurals.profiles_shared_gateway_count,
                        profiles.size,
                        profiles.size,
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = profiles.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

// ---------------------------------------------------------------------
// Profile Builder Wizard
// ---------------------------------------------------------------------
