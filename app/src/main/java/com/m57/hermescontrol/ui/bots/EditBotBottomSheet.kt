package com.m57.hermescontrol.ui.bots

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.ModalBottomSheet
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.BotLocalAvatarStore
import com.m57.hermescontrol.data.model.BotAvatarMeta
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.theme.parseHexColor
import com.m57.hermescontrol.ui.common.BotAvatar
import kotlinx.coroutines.launch
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

private val AVAILABLE_SHAPES = listOf("circle", "square", "rounded", "hexagon")
private val PALETTE_COLORS =
    listOf(
        "#4F46E5", // Indigo
        "#2563EB", // Blue
        "#0D9488", // Teal
        "#16A34A", // Green
        "#D97706", // Amber
        "#EA580C", // Orange
        "#DC2626", // Red
        "#DB2777", // Pink
        "#9333EA", // Purple
        "#4B5563", // Gray
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditBotBottomSheet(
    bot: ProfileInfo,
    onDismiss: () -> Unit,
    onSave: (title: String, description: String, shape: String, color: String, imageUrl: String?) -> Unit,
    onDelete: () -> Unit,
    petPickerState: PetAvatarPickerState = PetAvatarPickerState(),
    onLoadPetOptions: () -> Unit = {},
    onRequestPetThumb: (slug: String, url: String?) -> Unit = { _, _ -> },
    onPickPet: (PetGalleryEntry, (String) -> Unit) -> Unit = { _, _ -> },
) {
    val meta = bot.botMeta()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dataScope by AuthManager.dataScopeFlow.collectAsState()
    val localAvatars by BotLocalAvatarStore.avatars.collectAsState()
    val connectionProfileId = dataScope?.connectionProfileId
    val localAvatarUri = BotLocalAvatarStore.resolve(connectionProfileId, bot.name, localAvatars)
    val photoSaveFailedMessage = stringResource(R.string.bots_avatar_photo_load_failed)
    val pickPhotoLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) {
                scope.launch {
                    BotLocalAvatarStore
                        .saveFromUri(context, connectionProfileId, bot.name, uri)
                        .onFailure {
                            Toast.makeText(context, photoSaveFailedMessage, Toast.LENGTH_SHORT).show()
                        }
                }
            }
        }
    var title by remember { mutableStateOf(meta?.title ?: bot.effectiveTitle) }
    var description by remember { mutableStateOf(meta?.description ?: bot.effectiveDescription) }
    var selectedShape by remember { mutableStateOf(meta?.avatar?.shape ?: "circle") }
    var selectedColor by remember { mutableStateOf(meta?.avatar?.color ?: PALETTE_COLORS[0]) }
    var selectedImageUrl by remember { mutableStateOf(meta?.avatar?.image_url?.takeIf { it.isNotBlank() }) }
    // #2040: preview the gateway-stored avatar when ui_meta has no image, until the user opts back to a shape.
    var hideServerAvatar by remember { mutableStateOf(false) }
    var showPetPicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showPetPicker) {
        BotPetAvatarPickerDialog(
            state = petPickerState,
            onLoadPets = onLoadPetOptions,
            onRequestThumb = onRequestPetThumb,
            onSelectPet = { pet ->
                onPickPet(pet) { dataUri ->
                    selectedImageUrl = dataUri
                    showPetPicker = false
                }
            },
            onDismiss = { showPetPicker = false },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = {
                Text(
                    text = stringResource(R.string.bots_edit_delete_confirm_title, bot.effectiveTitle),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(stringResource(R.string.bots_edit_delete_confirm_msg))
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text(stringResource(R.string.bots_edit_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = stringResource(R.string.bots_edit_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            // Live Avatar Preview Header
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BotAvatar(
                        name = bot.name,
                        avatar =
                            BotLocalAvatarStore.withLocalAvatar(
                                BotAvatarMeta(
                                    shape = selectedShape,
                                    color = selectedColor,
                                    image_url =
                                        selectedImageUrl
                                            ?: if (hideServerAvatar) null else bot.displayAvatarMeta?.image_url,
                                ),
                                localAvatarUri,
                            ),
                        size = 64.dp,
                        showPresence = false,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                pickPhotoLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.bots_avatar_pick_photo))
                        }
                        if (localAvatarUri != null) {
                            TextButton(
                                onClick = {
                                    BotLocalAvatarStore.remove(connectionProfileId, bot.name)
                                },
                            ) {
                                Text(stringResource(R.string.bots_avatar_remove_photo))
                            }
                        }
                    }
                    Text(
                        text = stringResource(R.string.bots_avatar_photo_device_only),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showPetPicker = true }) {
                            Text(stringResource(R.string.bots_avatar_pick_pet))
                        }
                        if (selectedImageUrl != null) {
                            TextButton(
                                onClick = {
                                    selectedImageUrl = null
                                    hideServerAvatar = true
                                },
                            ) {
                                Text(stringResource(R.string.bots_avatar_back_to_shape))
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.bots_create_title_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(stringResource(R.string.bots_create_desc_label)) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.bots_create_avatar_shape),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AVAILABLE_SHAPES.forEach { shape ->
                    FilterChip(
                        selected = selectedShape == shape,
                        onClick = { selectedShape = shape },
                        label = { Text(shape.replaceFirstChar { it.uppercase() }) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.bots_create_avatar_color),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PALETTE_COLORS.take(5).forEach { hex ->
                    val color = parseHexColor(hex, Color.Unspecified)
                    Box(
                        modifier =
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(color)
                                .clickable { selectedColor = hex }
                                .then(
                                    if (selectedColor == hex) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PALETTE_COLORS.drop(5).forEach { hex ->
                    val color = parseHexColor(hex, Color.Unspecified)
                    Box(
                        modifier =
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(color)
                                .clickable { selectedColor = hex }
                                .then(
                                    if (selectedColor == hex) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    },
                                ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    onSave(title.trim(), description.trim(), selectedShape, selectedColor, selectedImageUrl)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.bots_edit_save))
            }

            if (bot.name != "default") {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    colors =
                        ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.bots_edit_delete))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
