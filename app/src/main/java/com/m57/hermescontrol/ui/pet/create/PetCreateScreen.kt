package com.m57.hermescontrol.ui.pet.create

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Egg
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ImageNotSupported
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.m57.hermescontrol.ExternalActivityLifecycleGuard
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.PrivateExposedDropdownMenu
import com.m57.hermescontrol.data.ws.contract.PetDraft
import com.m57.hermescontrol.data.ws.contract.PetGenProvider
import com.m57.hermescontrol.launchExternalActivityWithLease
import com.m57.hermescontrol.notification.AndroidPetHatchNotifier
import com.m57.hermescontrol.ui.chat.ChatKeepScreenAwakeEffect
import com.m57.hermescontrol.ui.common.EmptyState
import com.m57.hermescontrol.ui.common.HermesIconButton
import com.m57.hermescontrol.ui.common.HermesScaffold
import com.m57.hermescontrol.ui.common.LoadingState
import com.m57.hermescontrol.ui.common.NavIcon
import kotlinx.coroutines.launch
import java.io.File
import java.util.Base64
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveLinearProgressIndicator as LinearProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
fun PetCreateScreen(
    onBack: () -> Unit,
    viewModel: PetCreateViewModel? = null,
) {
    val context = LocalContext.current
    val resolvedViewModel =
        viewModel ?: viewModel {
            PetCreateViewModel(notifier = AndroidPetHatchNotifier(context))
        }
    val state by resolvedViewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(resolvedViewModel) {
        NavigationController.consumePetCreatePrompt()?.let { prefilled ->
            if (resolvedViewModel.uiState.value.prompt
                    .isBlank()
            ) {
                resolvedViewModel.updatePrompt(prefilled)
            }
        }
    }

    ChatKeepScreenAwakeEffect(enabled = state.isKeepScreenAwakeActive)

    val completedAction = (state.phase as? PetCreatePhase.Hatched)?.completedAction
    LaunchedEffect(completedAction) {
        if (completedAction != null) {
            onBack()
        }
    }

    fun encodePickedUri(uri: Uri) {
        scope.launch {
            resolvedViewModel.setEncodingReference(true)
            runCatching { ReferenceImageEncoder.encodeUri(context, uri) }
                .onSuccess { resolvedViewModel.setReferenceImage(it) }
                .onFailure { err ->
                    resolvedViewModel.setReferenceError(err.message ?: "Could not load photo")
                }
        }
    }

    val photoPickerLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            if (uri != null) {
                encodePickedUri(uri)
            }
        }

    val cameraLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            ExternalActivityLifecycleGuard.externalActivityReturned()
            val uri = pendingCameraUri
            pendingCameraUri = null
            if (success && uri != null) {
                encodePickedUri(uri)
            }
        }

    PetCreateScreenContent(
        state = state,
        onBack = onBack,
        onPromptChange = resolvedViewModel::updatePrompt,
        onPetNameChange = resolvedViewModel::updatePetName,
        onPickPhoto = {
            launchExternalActivityWithLease(context) {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            }
        },
        onTakePhoto = {
            val file = File(context.cacheDir, "pet_ref_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCameraUri = uri
            launchExternalActivityWithLease(context) {
                cameraLauncher.launch(uri)
            }
        },
        onClearPhoto = resolvedViewModel::clearReferenceImage,
        onSelectStyle = resolvedViewModel::selectStyle,
        onSelectDraftCount = resolvedViewModel::selectDraftCount,
        onSelectProvider = resolvedViewModel::selectProvider,
        onGenerate = resolvedViewModel::generate,
        onCancelGenerate = resolvedViewModel::cancelGenerate,
        onSelectDraft = resolvedViewModel::selectDraft,
        onHatch = resolvedViewModel::hatch,
        onCancelHatch = resolvedViewModel::cancelHatch,
        onAdopt = resolvedViewModel::adoptHatchedPet,
        onDiscard = resolvedViewModel::discardHatchedPet,
    )
}

@Composable
internal fun PetCreateScreenContent(
    state: PetCreateUiState,
    onBack: () -> Unit,
    onPromptChange: (String) -> Unit,
    onPetNameChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onSelectStyle: (String) -> Unit,
    onSelectDraftCount: (Int) -> Unit,
    onSelectProvider: (String) -> Unit,
    onGenerate: () -> Unit,
    onCancelGenerate: () -> Unit,
    onSelectDraft: (Int) -> Unit,
    onHatch: () -> Unit,
    onCancelHatch: () -> Unit,
    onAdopt: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    reduceMotionOverride: Boolean? = null,
) {
    HermesScaffold(
        title = { Text(stringResource(R.string.pet_create_title)) },
        navigationIcon = NavIcon.Back(onBack),
        drawerGesturesEnabled = false,
        modifier = modifier,
    ) {
        when (state.availability) {
            PetGenerateAvailability.Loading -> {
                LoadingState()
            }

            PetGenerateAvailability.Unavailable -> {
                EmptyState(
                    title = stringResource(R.string.pet_create_unavailable_title),
                    subtitle = stringResource(R.string.pet_create_unavailable_subtitle),
                    icon = Icons.Filled.ImageNotSupported,
                )
            }

            PetGenerateAvailability.Available -> {
                when (val phase = state.phase) {
                    is PetCreatePhase.Hatching -> {
                        HatchingProgressContent(
                            phase = phase,
                            onCancel = onCancelHatch,
                        )
                    }

                    is PetCreatePhase.Hatched -> {
                        HatchedRevealContent(
                            phase = phase,
                            onAdopt = onAdopt,
                            onDiscard = onDiscard,
                            reduceMotionOverride = reduceMotionOverride,
                        )
                    }

                    else -> {
                        PetCreateFormContent(
                            state = state,
                            onPromptChange = onPromptChange,
                            onPetNameChange = onPetNameChange,
                            onPickPhoto = onPickPhoto,
                            onTakePhoto = onTakePhoto,
                            onClearPhoto = onClearPhoto,
                            onSelectStyle = onSelectStyle,
                            onSelectDraftCount = onSelectDraftCount,
                            onSelectProvider = onSelectProvider,
                            onGenerate = onGenerate,
                            onCancelGenerate = onCancelGenerate,
                            onSelectDraft = onSelectDraft,
                            onHatch = onHatch,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HatchingProgressContent(
    phase: PetCreatePhase.Hatching,
    onCancel: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Spacer(Modifier.height(16.dp))

        Box(
            modifier =
                Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (phase.reconnecting) Icons.Filled.Sync else Icons.Filled.Egg,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(48.dp),
            )
        }

        Text(
            text = stringResource(R.string.pet_hatch_in_progress_title, phase.petName),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )

        val statusText =
            when {
                phase.cancelling -> {
                    stringResource(R.string.pet_create_stopping)
                }

                phase.reconnecting -> {
                    stringResource(R.string.pet_hatch_reconnecting)
                }

                !phase.rowState.isNullOrBlank() && phase.total > 0 -> {
                    stringResource(R.string.pet_hatch_drawing_row, phase.rowState, phase.done, phase.total)
                }

                !phase.detail.isNullOrBlank() -> {
                    phase.detail
                }

                else -> {
                    stringResource(R.string.pet_hatch_preparing)
                }
            }

        Text(
            text = statusText,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
        )

        if (!phase.reconnecting && phase.total > 0 && phase.done > 0) {
            LinearProgressIndicator(
                progress = { (phase.done.toFloat() / phase.total.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Text(
            text = stringResource(R.string.pet_hatch_background_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(8.dp))

        OutlinedButton(
            onClick = onCancel,
            enabled = !phase.cancelling,
        ) {
            Icon(
                imageVector = Icons.Filled.Stop,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pet_create_stop_button))
        }
    }
}

@Composable
private fun HatchedRevealContent(
    phase: PetCreatePhase.Hatched,
    onAdopt: () -> Unit,
    onDiscard: () -> Unit,
    reduceMotionOverride: Boolean? = null,
) {
    val busy = phase.actionInFlight != null

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        PetHatchCelebration(
            petInfo = phase.petInfo,
            displayName = phase.displayName,
            reduceMotion = reduceMotionOverride,
        )

        Text(
            text = stringResource(R.string.pet_hatch_ready_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        if (phase.warnings.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.pet_hatch_warnings_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    phase.warnings.forEach { warning ->
                        Text(
                            text = "• $warning",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        if (!phase.actionError.isNullOrBlank()) {
            StatusNoticeCard(
                icon = Icons.Filled.ErrorOutline,
                title = phase.actionError,
                subtitle = "",
                isError = true,
            )
        }

        Spacer(Modifier.height(8.dp))

        Button(
            onClick = onAdopt,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (phase.actionInFlight == PetHatchAction.Adopt) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pet_hatch_adopt_button))
        }

        OutlinedButton(
            onClick = onDiscard,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (phase.actionInFlight == PetHatchAction.Discard) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pet_hatch_discard_button))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PetCreateFormContent(
    state: PetCreateUiState,
    onPromptChange: (String) -> Unit,
    onPetNameChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onClearPhoto: () -> Unit,
    onSelectStyle: (String) -> Unit,
    onSelectDraftCount: (Int) -> Unit,
    onSelectProvider: (String) -> Unit,
    onGenerate: () -> Unit,
    onCancelGenerate: () -> Unit,
    onSelectDraft: (Int) -> Unit,
    onHatch: () -> Unit,
) {
    val isGenerating = state.phase is PetCreatePhase.Generating

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedTextField(
            value = state.prompt,
            onValueChange = onPromptChange,
            enabled = !isGenerating,
            label = { Text(stringResource(R.string.pet_create_prompt_label)) },
            placeholder = { Text(stringResource(R.string.pet_create_prompt_placeholder)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )

        ReferencePhotoSection(
            referenceImage = state.referenceImage,
            isEncoding = state.isEncodingReference,
            error = state.referenceError,
            enabled = !isGenerating,
            onPickPhoto = onPickPhoto,
            onTakePhoto = onTakePhoto,
            onClearPhoto = onClearPhoto,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.pet_create_style_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PetCreateUiState.STYLE_OPTIONS.forEach { style ->
                    FilterChip(
                        selected = state.selectedStyle == style,
                        enabled = !isGenerating,
                        onClick = { onSelectStyle(style) },
                        label = { Text(styleLabel(style)) },
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = stringResource(R.string.pet_create_count_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (PetCreateUiState.MIN_DRAFT_COUNT..PetCreateUiState.MAX_DRAFT_COUNT).forEach { count ->
                    FilterChip(
                        selected = state.draftCount == count,
                        enabled = !isGenerating,
                        onClick = { onSelectDraftCount(count) },
                        label = { Text(count.toString()) },
                    )
                }
            }
        }

        if (state.providers.size > 1) {
            ProviderSelector(
                providers = state.providers,
                selectedProvider = state.selectedProvider,
                enabled = !isGenerating,
                onSelectProvider = onSelectProvider,
            )
        }

        when (val phase = state.phase) {
            is PetCreatePhase.Generating -> {
                GeneratingBanner(
                    receivedCount = phase.drafts.size,
                    expectedCount = phase.expectedCount,
                    cancelling = phase.cancelling,
                    onCancel = onCancelGenerate,
                )
            }

            is PetCreatePhase.Cancelled -> {
                StatusNoticeCard(
                    icon = Icons.Filled.Cancel,
                    title = stringResource(R.string.pet_create_cancelled_title),
                    subtitle = stringResource(R.string.pet_create_cancelled_subtitle),
                    isError = false,
                )
            }

            is PetCreatePhase.Failed -> {
                StatusNoticeCard(
                    icon = Icons.Filled.ErrorOutline,
                    title = stringResource(R.string.pet_create_failed_title),
                    subtitle = phase.message,
                    isError = true,
                )
            }

            PetCreatePhase.Idle,
            is PetCreatePhase.DraftsReady,
            is PetCreatePhase.Hatching,
            is PetCreatePhase.Hatched,
            -> {}
        }

        if (!isGenerating) {
            val isRegenerate = state.phase is PetCreatePhase.DraftsReady
            if (isRegenerate) {
                OutlinedButton(
                    onClick = onGenerate,
                    enabled = state.canGenerate,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.pet_create_regenerate_button))
                }
            } else {
                Button(
                    onClick = onGenerate,
                    enabled = state.canGenerate,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text =
                            if (state.phase is PetCreatePhase.Failed) {
                                stringResource(R.string.pet_create_retry)
                            } else {
                                stringResource(R.string.pet_create_generate_button)
                            },
                    )
                }
            }
        }

        val visibleDrafts =
            when (val phase = state.phase) {
                is PetCreatePhase.Generating -> phase.drafts

                is PetCreatePhase.DraftsReady -> phase.drafts

                is PetCreatePhase.Cancelled -> phase.drafts

                is PetCreatePhase.Failed -> phase.drafts

                PetCreatePhase.Idle,
                is PetCreatePhase.Hatching,
                is PetCreatePhase.Hatched,
                -> emptyList()
            }
        val totalSlots =
            when (val phase = state.phase) {
                is PetCreatePhase.Generating -> phase.expectedCount.coerceAtLeast(visibleDrafts.size)
                else -> visibleDrafts.size
            }
        val selectedIndex = (state.phase as? PetCreatePhase.DraftsReady)?.selectedIndex

        if (totalSlots > 0) {
            DraftGridSection(
                drafts = visibleDrafts,
                totalSlots = totalSlots,
                selectedIndex = selectedIndex,
                selectable = state.phase is PetCreatePhase.DraftsReady,
                onSelectDraft = onSelectDraft,
            )
        }

        if (state.phase is PetCreatePhase.DraftsReady) {
            OutlinedTextField(
                value = state.petName,
                onValueChange = onPetNameChange,
                singleLine = true,
                label = { Text(stringResource(R.string.pet_hatch_name_label)) },
                placeholder = { Text(stringResource(R.string.pet_hatch_name_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = onHatch,
                enabled = state.canHatch,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Filled.Egg,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.pet_hatch_button))
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReferencePhotoSection(
    referenceImage: EncodedReferenceImage?,
    isEncoding: Boolean,
    error: String?,
    enabled: Boolean,
    onPickPhoto: () -> Unit,
    onTakePhoto: () -> Unit,
    onClearPhoto: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(R.string.pet_create_reference_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (referenceImage != null) {
            val bitmap = rememberDecodedDataUri(referenceImage.dataUri)
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                        )
                    } else {
                        Box(
                            modifier =
                                Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddPhotoAlternate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${referenceImage.width}×${referenceImage.height}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "${(referenceImage.byteCount / 1024).coerceAtLeast(1)} KB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    HermesIconButton(
                        imageVector = Icons.Filled.Close,
                        label = stringResource(R.string.pet_create_remove_photo),
                        onClick = onClearPhoto,
                        enabled = enabled,
                    )
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onPickPhoto,
                    enabled = enabled && !isEncoding,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddPhotoAlternate,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.pet_create_pick_photo))
                }

                OutlinedButton(
                    onClick = onTakePhoto,
                    enabled = enabled && !isEncoding,
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.pet_create_take_photo))
                }
            }
        }

        if (isEncoding) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.pet_create_encoding_photo),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (!error.isNullOrBlank()) {
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderSelector(
    providers: List<PetGenProvider>,
    selectedProvider: String?,
    enabled: Boolean,
    onSelectProvider: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel =
        providers.firstOrNull { it.name == selectedProvider }?.label
            ?: selectedProvider
            ?: providers.first().label

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { if (enabled) expanded = it },
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(stringResource(R.string.pet_create_provider_label)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier =
                Modifier
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled)
                    .fillMaxWidth(),
        )
        PrivateExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            providers.forEach { provider ->
                DropdownMenuItem(
                    text = { Text(provider.label) },
                    onClick = {
                        onSelectProvider(provider.name)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun GeneratingBanner(
    receivedCount: Int,
    expectedCount: Int,
    cancelling: Boolean,
    onCancel: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text =
                        if (cancelling) {
                            stringResource(R.string.pet_create_stopping)
                        } else {
                            stringResource(R.string.pet_create_generating_progress, receivedCount, expectedCount)
                        },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !cancelling,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.pet_create_stop_button))
                }
            }

            if (expectedCount > 0 && receivedCount > 0) {
                LinearProgressIndicator(
                    progress = { (receivedCount.toFloat() / expectedCount.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun StatusNoticeCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isError: Boolean,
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
            MaterialTheme.colorScheme.onSurface
        }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun DraftGridSection(
    drafts: List<PetDraft>,
    totalSlots: Int,
    selectedIndex: Int?,
    selectable: Boolean,
    onSelectDraft: (Int) -> Unit,
) {
    val draftByIndex = remember(drafts) { drafts.associateBy { it.index } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.pet_create_drafts_title),
            style = MaterialTheme.typography.titleSmall,
        )

        val rows = (0 until totalSlots).chunked(2)
        rows.forEach { rowIndices ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowIndices.forEach { slotIndex ->
                    val draft = draftByIndex[slotIndex]
                    DraftGridCell(
                        slotIndex = slotIndex,
                        draft = draft,
                        isSelected = draft != null && selectedIndex == draft.index,
                        selectable = selectable && draft != null,
                        onSelect = { if (draft != null) onSelectDraft(draft.index) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowIndices.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun DraftGridCell(
    slotIndex: Int,
    draft: PetDraft?,
    isSelected: Boolean,
    selectable: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    val borderColor =
        if (isSelected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }
    val borderWidth = if (isSelected) 2.5.dp else 1.dp
    val cd =
        if (isSelected) {
            stringResource(R.string.pet_create_draft_selected_cd, slotIndex + 1)
        } else {
            stringResource(R.string.pet_create_draft_cd, slotIndex + 1)
        }

    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(borderWidth, borderColor),
        modifier =
            modifier
                .aspectRatio(1f)
                .clip(shape)
                .then(
                    if (selectable) {
                        Modifier
                            .semantics {
                                contentDescription = cd
                                selected = isSelected
                            }.clickable(role = Role.RadioButton, onClick = onSelect)
                    } else {
                        Modifier.semantics { contentDescription = cd }
                    },
                ),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            if (draft == null) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                )
            } else {
                val bitmap = rememberDecodedDataUri(draft.dataUri)
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.None,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(8.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                }

                if (isSelected) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun styleLabel(style: String): String =
    when (style) {
        "pixel" -> stringResource(R.string.pet_create_style_pixel)
        "cute" -> stringResource(R.string.pet_create_style_cute)
        "chibi" -> stringResource(R.string.pet_create_style_chibi)
        "retro" -> stringResource(R.string.pet_create_style_retro)
        "minimal" -> stringResource(R.string.pet_create_style_minimal)
        else -> style.replaceFirstChar { it.uppercase() }
    }

@Composable
internal fun rememberDecodedDataUri(dataUri: String?): ImageBitmap? =
    remember(dataUri) {
        decodeDataUriBitmap(dataUri)
    }

internal fun decodeDataUriBitmap(dataUri: String?): ImageBitmap? {
    if (dataUri.isNullOrBlank()) return null
    val commaIdx = dataUri.indexOf(',')
    val base64Part = if (commaIdx >= 0) dataUri.substring(commaIdx + 1) else dataUri
    return runCatching {
        val bytes = Base64.getDecoder().decode(base64Part.trim())
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}
