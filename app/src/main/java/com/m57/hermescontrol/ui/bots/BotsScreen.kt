package com.m57.hermescontrol.ui.bots

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.HostedRoomsKey
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.ChangeEventHub
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.HostedCapabilities
import com.m57.hermescontrol.data.ws.HostedRoom
import com.m57.hermescontrol.data.ws.HostedRoomMember
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference
import com.m57.hermescontrol.ui.common.BotAvatar
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.HermesTooltip
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.SkeletonListState
import com.m57.hermescontrol.ui.common.ToastEffect
import com.m57.hermescontrol.ui.common.extractInitials
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveIconButton as IconButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotsScreen(
    modifier: Modifier = Modifier,
    onOpenDrawer: (() -> Unit)? = null,
    viewModel: BotsViewModel = viewModel { BotsViewModel() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val petPickerState by viewModel.petPickerState.collectAsStateWithLifecycle()
    val pagerState = rememberPagerState(initialPage = state.selectedTab.ordinal) { BotsTab.entries.size }
    var isSearchActive by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var editingBot by remember { mutableStateOf<ProfileInfo?>(null) }
    var disbandingGroup by remember { mutableStateOf<GroupInfo?>(null) }
    var disbandingHostedRoom by remember { mutableStateOf<HostedRoom?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(pagerState.currentPage) {
        val targetTab = BotsTab.entries.getOrNull(pagerState.currentPage) ?: BotsTab.BOTS
        if (state.selectedTab != targetTab) {
            viewModel.setSelectedTab(targetTab)
        }
    }

    LaunchedEffect(state.selectedTab) {
        if (pagerState.currentPage != state.selectedTab.ordinal) {
            pagerState.animateScrollToPage(state.selectedTab.ordinal)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.loadBots()
    }

    LaunchedEffect(viewModel) {
        ChangeEventHub.groupsChanged.collect {
            viewModel.refreshHostedRooms()
        }
    }

    LaunchedEffect(viewModel) {
        HermesWsClient.connectionStatus.collect { status ->
            if (status == ConnectionStatus.CONNECTED) {
                viewModel.refreshHostedRooms()
            }
        }
    }

    disbandingHostedRoom?.let { room ->
        AlertDialog(
            onDismissRequest = { disbandingHostedRoom = null },
            title = {
                Text(
                    text = stringResource(R.string.bots_group_disband_confirm_title, room.name),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(stringResource(R.string.bots_group_disband_confirm_msg))
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.disbandHostedRoom(room.roomId) {
                            disbandingHostedRoom = null
                        }
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text(stringResource(R.string.bots_group_disband))
                }
            },
            dismissButton = {
                TextButton(onClick = { disbandingHostedRoom = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    disbandingGroup?.let { group ->
        AlertDialog(
            onDismissRequest = { disbandingGroup = null },
            title = {
                Text(
                    text = stringResource(R.string.bots_group_disband_confirm_title, group.name),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(stringResource(R.string.bots_group_disband_confirm_msg))
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.disbandGroupChat(group.name) {
                            disbandingGroup = null
                        }
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text(stringResource(R.string.bots_group_disband))
                }
            },
            dismissButton = {
                TextButton(onClick = { disbandingGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    editingBot?.let { bot ->
        EditBotBottomSheet(
            bot = bot,
            onDismiss = { editingBot = null },
            onSave = { title, description, shape, color, imageUrl ->
                viewModel.updateBotMeta(bot.name, title, description, shape, color, imageUrl) {
                    editingBot = null
                }
            },
            onDelete = {
                viewModel.deleteBot(bot.name) {
                    editingBot = null
                }
            },
            petPickerState = petPickerState,
            onLoadPetOptions = viewModel::loadPetAvatarOptions,
            onRequestPetThumb = viewModel::loadPetAvatarThumb,
            onPickPet = { pet, onPicked ->
                viewModel.pickPetAvatar(pet.slug, pet.spritesheetUrl, onPicked)
            },
        )
    }

    if (showCreateDialog) {
        CreateBotDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, title, description, shape, color, imageUrl ->
                viewModel.createBot(name, title, description, shape, color, imageUrl) {
                    showCreateDialog = false
                }
            },
            petPickerState = petPickerState,
            onLoadPetOptions = viewModel::loadPetAvatarOptions,
            onRequestPetThumb = viewModel::loadPetAvatarThumb,
            onPickPet = { pet, onPicked ->
                viewModel.pickPetAvatar(pet.slug, pet.spritesheetUrl, onPicked)
            },
        )
    }

    if (showCreateGroupDialog) {
        CreateGroupChatDialog(
            availableBots = state.profiles,
            onDismiss = { showCreateGroupDialog = false },
            onCreateGroup = { groupName, botNames ->
                viewModel.createGroupChat(groupName, botNames) { createdHostedRoomId ->
                    showCreateGroupDialog = false
                    if (createdHostedRoomId != null) {
                        NavigationController.navigateTo(HostedRoomsKey(roomId = createdHostedRoomId))
                    }
                }
            },
        )
    }

    ToastEffect(
        toastMessage = state.toastMessage,
        onClearToast = { viewModel.clearToast() },
    )

    HermesScaffold(
        modifier = modifier,
        drawerGesturesEnabled = pagerState.currentPage == 0,
        title = {
            if (isSearchActive) {
                OutlinedTextField(
                    value = state.searchQuery,
                    onValueChange = { viewModel.setSearchQuery(it) },
                    placeholder = { Text(stringResource(R.string.bots_search_placeholder)) },
                    singleLine = true,
                    trailingIcon = {
                        HermesTooltip(stringResource(R.string.action_cancel)) {
                            IconButton(
                                onClick = {
                                    if (state.searchQuery.isNotEmpty()) {
                                        viewModel.setSearchQuery("")
                                    } else {
                                        isSearchActive = false
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.action_cancel),
                                )
                            }
                        }
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("bots_search_field"),
                )
            } else {
                Text(
                    text = stringResource(R.string.screen_bots),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        navigationIcon = onOpenDrawer?.let { NavIcon.Menu(it) },
        actions = {
            if (!isSearchActive) {
                HermesIconButton(
                    imageVector = Icons.Filled.GroupAdd,
                    label = stringResource(R.string.bots_action_create_group),
                    onClick = { showCreateGroupDialog = true },
                    modifier = Modifier.testTag("bots_action_create_group"),
                )
                HermesIconButton(
                    imageVector = Icons.Filled.Add,
                    label = stringResource(R.string.bots_action_create),
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("bots_action_create"),
                )
                HermesIconButton(
                    imageVector = Icons.Filled.Search,
                    label = stringResource(R.string.bots_search_placeholder),
                    onClick = { isSearchActive = true },
                    modifier = Modifier.testTag("bots_action_search"),
                )
            }
            if (state.hasHiddenBots) {
                HermesIconButton(
                    imageVector =
                        if (state.showHidden) {
                            Icons.Filled.VisibilityOff
                        } else {
                            Icons.Filled.Visibility
                        },
                    label =
                        stringResource(
                            if (state.showHidden) {
                                R.string.bots_hide_hidden
                            } else {
                                R.string.bots_show_hidden
                            },
                        ),
                    onClick = { viewModel.toggleShowHidden() },
                    modifier = Modifier.testTag("bots_action_toggle_hidden"),
                )
            }
        },
        isRefreshing = state.isRefreshing,
        onRefresh = { viewModel.loadBots(isRefresh = true) },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryTabRow(
                selectedTabIndex = pagerState.currentPage,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Tab(
                    selected = pagerState.currentPage == BotsTab.BOTS.ordinal,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(BotsTab.BOTS.ordinal)
                        }
                    },
                    text = { Text(stringResource(R.string.bots_tab_all)) },
                    icon = { Icon(Icons.Filled.SmartToy, contentDescription = null) },
                )
                Tab(
                    selected = pagerState.currentPage == BotsTab.GROUPS.ordinal,
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(BotsTab.GROUPS.ordinal)
                        }
                    },
                    text = {
                        Text(
                            if (state.totalGroupsCount > 0) {
                                "${stringResource(R.string.bots_tab_groups)} (${state.totalGroupsCount})"
                            } else {
                                stringResource(R.string.bots_tab_groups)
                            },
                        )
                    },
                    icon = { Icon(Icons.Filled.Group, contentDescription = null) },
                )
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                when (BotsTab.entries.getOrElse(page) { BotsTab.BOTS }) {
                    BotsTab.BOTS -> {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .pointerInput(pagerState.currentPage, onOpenDrawer) {
                                        if (pagerState.currentPage == 0) {
                                            awaitEachGesture {
                                                awaitFirstDown(pass = PointerEventPass.Initial)
                                                var totalDragX = 0f
                                                while (true) {
                                                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                                    val change = event.changes.firstOrNull() ?: break
                                                    if (!change.pressed) break
                                                    val dx = change.position.x - change.previousPosition.x
                                                    if (dx > 0) {
                                                        totalDragX += dx
                                                        if (totalDragX > 75f) {
                                                            onOpenDrawer?.invoke()
                                                            break
                                                        }
                                                    } else if (dx < -10f) {
                                                        break
                                                    }
                                                }
                                            }
                                        }
                                    },
                        ) {
                            when {
                                state.isLoading && state.profiles.isEmpty() -> {
                                    SkeletonListState()
                                }

                                state.errorMessage != null && state.profiles.isEmpty() -> {
                                    ErrorState(
                                        message = state.errorMessage ?: "",
                                        onRetry = { viewModel.loadBots() },
                                    )
                                }

                                state.displayProfiles.isEmpty() -> {
                                    EmptyState(
                                        title = stringResource(R.string.bots_empty_title),
                                        subtitle = stringResource(R.string.bots_empty_description),
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }

                                else -> {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding =
                                            PaddingValues(
                                                start = 16.dp,
                                                end = 16.dp,
                                                top = 8.dp,
                                                bottom = 24.dp,
                                            ),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        val activeNowNames = state.activeNowBots.mapTo(HashSet()) { it.name }

                                        items(
                                            items = state.displayProfiles,
                                            key = { it.name },
                                        ) { profile ->
                                            BotCard(
                                                profile = profile,
                                                isActiveProfile = profile.name == state.activeProfileName,
                                                isActiveNow = profile.name in activeNowNames,
                                                onClick = {
                                                    scope.launch {
                                                        viewModel.selectBot(profile)
                                                        val canonicalId =
                                                            profile.canonical_session?.resolved_id
                                                                ?: profile.canonical_session?.id
                                                        if (!canonicalId.isNullOrBlank()) {
                                                            NavigationController.openChatSession(canonicalId)
                                                        } else {
                                                            NavigationController.navigateTo(
                                                                com.m57.hermescontrol.ChatScreen,
                                                            )
                                                        }
                                                    }
                                                },
                                                onEditClick = {
                                                    editingBot = profile
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    BotsTab.GROUPS -> {
                        BotsGroupsContent(
                            state = state,
                            onHostedRoomClick = { room ->
                                NavigationController.navigateTo(HostedRoomsKey(roomId = room.roomId))
                            },
                            onHostedRoomDisbandClick = { room ->
                                disbandingHostedRoom = room
                            },
                            onLegacyGroupClick = { group ->
                                if (group.members.isNotEmpty()) {
                                    NavigationController.navigateTo(
                                        com.m57.hermescontrol.GroupChatKey(group.name),
                                    )
                                }
                            },
                            onLegacyGroupDisbandClick = { group ->
                                disbandingGroup = group
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BotCard(
    profile: ProfileInfo,
    isActiveProfile: Boolean,
    isActiveNow: Boolean,
    onClick: () -> Unit,
    onEditClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val botMeta = profile.botMeta()
    val isHidden = profile.isHidden

    Card(
        shape = RoundedCornerShape(12.dp),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isActiveProfile) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
            ),
        // An opaque container keeps the elevation shadow from showing through as a second frame.
        border = if (isActiveProfile) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .testTag("bot_card_${profile.name}"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BotAvatar(
                name = profile.name,
                avatar = botMeta?.avatar,
                size = 44.dp,
                isActive = isActiveProfile || isActiveNow,
                showPresence = true,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = profile.effectiveTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isHidden) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = stringResource(R.string.bots_hidden_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                if (profile.effectiveTitle != profile.name) {
                    Text(
                        text = "@${profile.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (profile.effectiveDescription.isNotBlank()) {
                    Text(
                        text = profile.effectiveDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val preview = profile.canonical_session?.preview ?: profile.last_session?.preview
                if (!preview.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HermesTooltip(stringResource(R.string.bots_edit_title)) {
                IconButton(
                    onClick = onEditClick,
                    modifier = Modifier.testTag("bot_edit_button_${profile.name}"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.bots_edit_title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupSectionHeader(
    title: String,
    count: Int,
    accent: Boolean,
    modifier: Modifier = Modifier,
    hint: String? = null,
) {
    Column(modifier = modifier.padding(top = 8.dp, bottom = 2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color =
                    if (accent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
            )
            Surface(
                shape = CircleShape,
                color =
                    if (accent) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color =
                        if (accent) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
                )
            }
        }
        if (hint != null) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun GroupLeadingIcon(
    hosted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color =
            if (hosted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        modifier = modifier.size(42.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Filled.Group,
                contentDescription = null,
                tint =
                    if (hosted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * A small member chip. The initials fallback is sized in dp rather than sp so it cannot
 * clip out of the circle at large font scales (the text is decorative identity, not content).
 */
@Composable
private fun MemberAvatar(
    name: String,
    avatar: BotAvatarMeta?,
    modifier: Modifier = Modifier,
) {
    val hasVisual = !avatar?.image_url.isNullOrBlank() || avatar?.icon != null
    if (hasVisual) {
        BotAvatar(
            name = name,
            avatar = avatar,
            size = 22.dp,
            showPresence = false,
            modifier = modifier,
        )
        return
    }
    val fontSize = with(LocalDensity.current) { 8.dp.toSp() }
    Box(
        modifier =
            modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = extractInitials(name),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun MemberAvatarRow(
    entries: List<Pair<String, BotAvatarMeta?>>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.take(4).forEach { (label, avatar) ->
            MemberAvatar(name = label, avatar = avatar)
        }
        if (entries.size > 4) {
            Text(
                text = "+${entries.size - 4}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun GroupCardMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onDisbandClick: () -> Unit,
    testTag: String,
) {
    Box {
        HermesIconButton(
            imageVector = Icons.Filled.MoreVert,
            label = stringResource(R.string.bots_group_disband),
            onClick = { onExpandedChange(true) },
            modifier = Modifier.testTag(testTag),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.bots_group_disband),
                        color = MaterialTheme.colorScheme.error,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                onClick = {
                    onExpandedChange(false)
                    onDisbandClick()
                },
            )
        }
    }
}

@Composable
private fun GroupCard(
    group: GroupInfo,
    onClick: () -> Unit,
    onDisbandClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onClick)
                .testTag("group_card_${group.name}"),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupLeadingIcon(hosted = false)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.bots_group_members_count, group.members.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (group.members.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    MemberAvatarRow(
                        entries = group.members.map { it.name to it.botMeta()?.avatar },
                    )
                }
            }
            GroupCardMenu(
                expanded = menuOpen,
                onExpandedChange = { menuOpen = it },
                onDisbandClick = onDisbandClick,
                testTag = "group_disband_button_${group.name}",
            )
        }
    }
}

@Composable
internal fun BotsGroupsContent(
    state: BotsUiState,
    onHostedRoomClick: (HostedRoom) -> Unit,
    onHostedRoomDisbandClick: (HostedRoom) -> Unit,
    onLegacyGroupClick: (GroupInfo) -> Unit,
    onLegacyGroupDisbandClick: (GroupInfo) -> Unit,
    modifier: Modifier = Modifier,
) {
    val hostedRooms = state.displayHostedRooms
    val legacyGroups = state.displayGroups
    val profilesByName = remember(state.profiles) { state.profiles.associateBy { it.name.lowercase() } }

    when {
        hostedRooms.isEmpty() && legacyGroups.isEmpty() && state.hostedRoomsLoading -> {
            SkeletonListState()
        }

        hostedRooms.isEmpty() && legacyGroups.isEmpty() -> {
            EmptyState(
                title = stringResource(R.string.bots_groups_empty_title),
                subtitle = stringResource(R.string.bots_groups_empty_desc),
                modifier = modifier.fillMaxSize(),
            )
        }

        else -> {
            LazyColumn(
                modifier = modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hostedRooms.isNotEmpty()) {
                    item(key = "section_hosted_rooms") {
                        GroupSectionHeader(
                            title = stringResource(R.string.hosted_rooms_title),
                            count = hostedRooms.size,
                            accent = true,
                        )
                    }
                    items(
                        items = hostedRooms,
                        key = { "hosted_${it.roomId}" },
                    ) { room ->
                        HostedRoomCard(
                            room = room,
                            profilesByName = profilesByName,
                            canDisband = state.canDisbandHostedRooms,
                            onClick = { onHostedRoomClick(room) },
                            onDisbandClick = { onHostedRoomDisbandClick(room) },
                        )
                    }
                }

                if (legacyGroups.isNotEmpty()) {
                    item(key = "section_legacy_groups") {
                        GroupSectionHeader(
                            title = stringResource(R.string.bots_groups_legacy_title),
                            count = legacyGroups.size,
                            accent = false,
                            modifier =
                                Modifier.padding(
                                    top = if (hostedRooms.isNotEmpty()) 12.dp else 0.dp,
                                ),
                            hint =
                                if (state.hostedCapabilities?.supported == true) {
                                    stringResource(R.string.bots_groups_legacy_hint)
                                } else {
                                    null
                                },
                        )
                    }
                    items(
                        items = legacyGroups,
                        key = { "legacy_${it.name}" },
                    ) { group ->
                        GroupCard(
                            group = group,
                            onClick = { onLegacyGroupClick(group) },
                            onDisbandClick = { onLegacyGroupDisbandClick(group) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HostedRoomCard(
    room: HostedRoom,
    profilesByName: Map<String, ProfileInfo>,
    canDisband: Boolean,
    onClick: () -> Unit,
    onDisbandClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onClick)
                .testTag("hosted_room_card_${room.roomId}"),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GroupLeadingIcon(hosted = true)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.bots_group_members_count, room.members.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (room.members.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    MemberAvatarRow(
                        entries =
                            room.members.map { member ->
                                val matched = member.profile?.lowercase()?.let { profilesByName[it] }
                                val label =
                                    matched?.name
                                        ?: member.profile
                                        ?: member.displayName
                                        ?: member.handle
                                        ?: "?"
                                label to matched?.botMeta()?.avatar
                            },
                    )
                }
            }
            if (canDisband) {
                GroupCardMenu(
                    expanded = menuOpen,
                    onExpandedChange = { menuOpen = it },
                    onDisbandClick = onDisbandClick,
                    testTag = "hosted_room_disband_button_${room.roomId}",
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp).size(20.dp),
                )
            }
        }
    }
}

private fun previewBotsGroupsState(): BotsUiState =
    BotsUiState(
        profiles =
            listOf(
                ProfileInfo(
                    name = "default",
                    is_default = true,
                    ui_meta =
                        buildJsonObject {
                            put(
                                "hermes-bots",
                                buildJsonObject {
                                    put("groups", JsonArray(listOf(JsonPrimitive("111"))))
                                },
                            )
                        },
                ),
                ProfileInfo(
                    name = "lead",
                    ui_meta =
                        buildJsonObject {
                            put(
                                "hermes-bots",
                                buildJsonObject {
                                    put("groups", JsonArray(listOf(JsonPrimitive("111"))))
                                },
                            )
                        },
                ),
            ),
        hostedCapabilities =
            HostedCapabilities(
                supported = true,
                driver = true,
                maxLogLimit = 100,
                createSupported = true,
                disbandSupported = true,
            ),
        hostedRooms =
            listOf(
                HostedRoom(
                    roomId = "bff4a659",
                    name = "Packaging Project",
                    members =
                        listOf(
                            HostedRoomMember(profile = "default", displayName = "Default"),
                            HostedRoomMember(profile = "lead", displayName = "Lead"),
                        ),
                ),
            ),
    )

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun BotsGroupsUnifiedPreview() {
    HermesControlTheme(themePreference = ThemePreference.LIGHT) {
        Surface {
            BotsGroupsContent(
                state = previewBotsGroupsState(),
                onHostedRoomClick = {},
                onHostedRoomDisbandClick = {},
                onLegacyGroupClick = {},
                onLegacyGroupDisbandClick = {},
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 320, heightDp = 640, fontScale = 1.5f)
@Composable
private fun BotsGroupsUnifiedDarkLargePreview() {
    HermesControlTheme(themePreference = ThemePreference.DARK) {
        Surface {
            BotsGroupsContent(
                state = previewBotsGroupsState(),
                onHostedRoomClick = {},
                onHostedRoomDisbandClick = {},
                onLegacyGroupClick = {},
                onLegacyGroupDisbandClick = {},
            )
        }
    }
}
