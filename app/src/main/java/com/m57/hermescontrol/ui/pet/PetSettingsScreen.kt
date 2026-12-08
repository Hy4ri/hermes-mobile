package com.m57.hermescontrol.ui.pet

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.pet.PetUiInfo
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.ErrorState
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.LoadingState
import com.m57.hermescontrol.ui.common.NavIcon
import com.m57.hermescontrol.ui.common.rememberControlledSliderState
import com.m57.hermescontrol.ui.settings.components.SettingsGroupHeader
import com.m57.hermescontrol.ui.settings.components.SettingsSegmentedCard
import com.m57.hermescontrol.ui.settings.components.SettingsSegmentedSwitchItem

@Composable
fun PetSettingsScreen(
    onBack: () -> Unit,
    onBrowsePets: () -> Unit = {},
    onCreatePet: (() -> Unit)? = null,
    viewModel: PetViewModel =
        viewModel(
            factory =
                LocalContext.current.let { ctx ->
                    remember(ctx) { PetViewModel.factory(ctx) }
                },
        ),
) {
    val petInfo by viewModel.petInfo.collectAsStateWithLifecycle()
    val pendingScale by viewModel.pendingScale.collectAsStateWithLifecycle()
    val showOnDevice by viewModel.showOnDevice.collectAsStateWithLifecycle()
    val showBubble by viewModel.showBubble.collectAsStateWithLifecycle()
    val roamEnabled by viewModel.roamEnabled.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val loadError by viewModel.loadError.collectAsStateWithLifecycle()
    val isMutating by viewModel.isMutating.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    val connectionStatus by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val dataScope by AuthManager.dataScopeFlow.collectAsStateWithLifecycle()

    LaunchedEffect(dataScope) {
        viewModel.onScopeChanged(dataScope)
    }

    LaunchedEffect(viewModel) {
        viewModel.openGalleryEvents.collect {
            onBrowsePets()
        }
    }

    HermesScaffold(
        title = { Text(stringResource(R.string.pet_settings_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
    ) {
        PetSettingsContent(
            petInfo = petInfo,
            effectiveScale = pendingScale ?: petInfo.scale,
            showOnDevice = showOnDevice,
            showBubble = showBubble,
            roamEnabled = roamEnabled,
            isLoading = isLoading,
            loadError = loadError,
            isConnected = connectionStatus == ConnectionStatus.CONNECTED,
            isMutating = isMutating,
            actionError = actionError,
            onRetry = viewModel::retryRefresh,
            onDismissActionError = viewModel::clearActionError,
            onPetEnabledChange = viewModel::setPetEnabled,
            onScaleChange = viewModel::onScalePreviewChanged,
            onShowOnDeviceChange = viewModel::setShowOnDevice,
            onShowBubbleChange = viewModel::setShowBubble,
            onRoamEnabledChange = viewModel::setRoamEnabled,
            onBrowsePets = onBrowsePets,
            onCreatePet = onCreatePet,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PetSettingsContent(
    petInfo: PetUiInfo,
    effectiveScale: Float,
    showOnDevice: Boolean,
    showBubble: Boolean,
    roamEnabled: Boolean = false,
    isLoading: Boolean,
    loadError: String?,
    isConnected: Boolean,
    isMutating: Boolean,
    actionError: String?,
    onRetry: () -> Unit,
    onDismissActionError: () -> Unit,
    onPetEnabledChange: (Boolean) -> Unit,
    onScaleChange: (Float) -> Unit,
    onShowOnDeviceChange: (Boolean) -> Unit,
    onShowBubbleChange: (Boolean) -> Unit,
    onRoamEnabledChange: (Boolean) -> Unit = {},
    onBrowsePets: () -> Unit,
    onCreatePet: (() -> Unit)? = null,
    reduceMotion: Boolean? = null,
) {
    val hasCachedPet = petInfo.enabled || petInfo.slug != null
    when {
        isLoading && !hasCachedPet -> {
            LoadingState(modifier = Modifier.fillMaxSize())
        }

        loadError != null && !hasCachedPet -> {
            ErrorState(
                message = loadError,
                onRetry = onRetry,
                modifier = Modifier.fillMaxSize(),
            )
        }

        else -> {
            val previewInfo =
                remember(petInfo, effectiveScale) {
                    petInfo.copy(scale = PetUiInfo.clampScale(effectiveScale))
                }
            val gatewayControlsEnabled = isConnected && !isMutating

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!isConnected) {
                    PetStatusBanner(
                        icon = Icons.Filled.CloudOff,
                        message = stringResource(R.string.pet_settings_offline_banner),
                        isError = false,
                        modifier = Modifier.testTag("pet_settings_offline_banner"),
                    )
                }

                if (actionError != null) {
                    PetStatusBanner(
                        icon = Icons.Filled.ErrorOutline,
                        message = actionError,
                        isError = true,
                        onDismiss = onDismissActionError,
                        modifier = Modifier.testTag("pet_settings_action_error"),
                    )
                }

                // Current pet preview card
                SettingsSegmentedCard(index = 0, count = 1) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (previewInfo.isRenderable) {
                                PetSprite(
                                    info = previewInfo,
                                    state = PetState.IDLE,
                                    reduceMotion = reduceMotion,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Pets,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(48.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text =
                                if (petInfo.enabled) {
                                    petInfo.displayName?.takeIf { it.isNotBlank() }
                                        ?: petInfo.slug?.takeIf { it.isNotBlank() }
                                        ?: stringResource(R.string.pet_default_name)
                                } else {
                                    stringResource(R.string.pet_settings_no_pet)
                                },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (petInfo.enabled && !petInfo.slug.isNullOrBlank()) {
                            Text(
                                text = petInfo.slug,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // Gateway-synced settings
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.pet_settings_group_gateway))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        SettingsSegmentedSwitchItem(
                            title = stringResource(R.string.pet_settings_enable_title),
                            subtitle = stringResource(R.string.pet_settings_enable_desc),
                            checked = petInfo.enabled,
                            onCheckedChange = onPetEnabledChange,
                            enabled = gatewayControlsEnabled,
                            index = 0,
                            count = 2,
                            modifier = Modifier.testTag("pet_settings_enable_switch"),
                        )

                        SettingsSegmentedCard(index = 1, count = 2) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.pet_settings_scale_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.pet_settings_scale_value, effectiveScale),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            val sliderState =
                                rememberControlledSliderState(
                                    value = PetUiInfo.clampScale(effectiveScale),
                                    valueRange = PetUiInfo.MIN_SCALE..PetUiInfo.MAX_SCALE,
                                )
                            Slider(
                                state = sliderState,
                                enabled = gatewayControlsEnabled && petInfo.enabled,
                                onValueChange = onScaleChange,
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .testTag("pet_settings_scale_slider"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.pet_settings_scale_min),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = stringResource(R.string.pet_settings_scale_max),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Device-local settings
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.pet_settings_group_device))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        SettingsSegmentedSwitchItem(
                            title = stringResource(R.string.pet_settings_show_device_title),
                            subtitle = stringResource(R.string.pet_settings_show_device_desc),
                            checked = showOnDevice,
                            onCheckedChange = onShowOnDeviceChange,
                            index = 0,
                            count = 3,
                            modifier = Modifier.testTag("pet_settings_show_device_switch"),
                        )
                        SettingsSegmentedSwitchItem(
                            title = stringResource(R.string.pet_settings_show_bubble_title),
                            subtitle = stringResource(R.string.pet_settings_show_bubble_desc),
                            checked = showBubble,
                            onCheckedChange = onShowBubbleChange,
                            enabled = showOnDevice,
                            index = 1,
                            count = 3,
                            modifier = Modifier.testTag("pet_settings_show_bubble_switch"),
                        )
                        SettingsSegmentedSwitchItem(
                            title = stringResource(R.string.pet_roam_toggle_title),
                            subtitle = stringResource(R.string.pet_roam_toggle_subtitle),
                            checked = roamEnabled,
                            onCheckedChange = onRoamEnabledChange,
                            enabled = showOnDevice,
                            index = 2,
                            count = 3,
                            modifier = Modifier.testTag("pet_settings_roam_switch"),
                        )
                    }
                }

                // Collection navigation rows
                Column(modifier = Modifier.fillMaxWidth()) {
                    SettingsGroupHeader(title = stringResource(R.string.pet_settings_group_collection))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    ) {
                        ListItem(
                            onClick = onBrowsePets,
                            enabled = isConnected,
                            shapes = ListItemDefaults.segmentedShapes(index = 0, count = 2),
                            colors = ListItemDefaults.segmentedColors(),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.Storefront,
                                    contentDescription = null,
                                )
                            },
                            content = {
                                Text(
                                    text = stringResource(R.string.pet_settings_browse_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text = stringResource(R.string.pet_settings_browse_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                )
                            },
                            modifier = Modifier.testTag("pet_settings_browse_row"),
                        )

                        ListItem(
                            onClick = { onCreatePet?.invoke() },
                            enabled = isConnected && onCreatePet != null,
                            shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
                            colors = ListItemDefaults.segmentedColors(),
                            leadingContent = {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                )
                            },
                            content = {
                                Text(
                                    text = stringResource(R.string.pet_settings_create_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            },
                            supportingContent = {
                                Text(
                                    text =
                                        if (onCreatePet != null) {
                                            stringResource(R.string.pet_settings_create_desc)
                                        } else {
                                            stringResource(R.string.pet_settings_coming_soon)
                                        },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingContent = {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                )
                            },
                            modifier = Modifier.testTag("pet_settings_create_row"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PetStatusBanner(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    message: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
) {
    val containerColor =
        if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                ExpressiveTextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.pet_settings_dismiss))
                }
            }
        }
    }
}

@Composable
private fun PetSettingsPreviewHarness(
    isConnected: Boolean = true,
    actionError: String? = null,
) {
    HermesControlTheme {
        val info = remember { previewPetInfo() }
        HermesScaffold(
            title = { Text(stringResource(R.string.pet_settings_title)) },
            navigationIcon = NavIcon.Back {},
            drawerGesturesEnabled = false,
        ) {
            PetSettingsContent(
                petInfo = info,
                effectiveScale = 0.5f,
                showOnDevice = true,
                showBubble = true,
                isLoading = false,
                loadError = null,
                isConnected = isConnected,
                isMutating = false,
                actionError = actionError,
                onRetry = {},
                onDismissActionError = {},
                onPetEnabledChange = {},
                onScaleChange = {},
                onShowOnDeviceChange = {},
                onShowBubbleChange = {},
                onBrowsePets = {},
                onCreatePet = null,
                reduceMotion = true,
            )
        }
    }
}

@Preview(name = "PetSettings Light", showBackground = true, widthDp = 390, heightDp = 840)
@Preview(
    name = "PetSettings Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 840,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "PetSettings Narrow 320dp", showBackground = true, widthDp = 320, heightDp = 840)
@Preview(name = "PetSettings Large Font", showBackground = true, widthDp = 390, heightDp = 960, fontScale = 1.5f)
@Preview(name = "PetSettings RTL Arabic", showBackground = true, widthDp = 390, heightDp = 840, locale = "ar")
@Composable
private fun PetSettingsPreview() {
    PetSettingsPreviewHarness()
}

@Preview(
    name = "PetSettings Offline",
    showBackground = true,
    widthDp = 390,
    heightDp = 840,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun PetSettingsOfflinePreview() {
    PetSettingsPreviewHarness(
        isConnected = false,
        actionError = "Profile lock is on: global settings need the owner PIN",
    )
}
