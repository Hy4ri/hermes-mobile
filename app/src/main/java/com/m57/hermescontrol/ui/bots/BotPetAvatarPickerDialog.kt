package com.m57.hermescontrol.ui.bots

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.ws.contract.PetGalleryEntry
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.decodeDataUriBitmap
import com.m57.hermescontrol.ui.common.ExpressiveCircularProgressIndicator as CircularProgressIndicator
import com.m57.hermescontrol.ui.common.ExpressiveTextButton as TextButton

/**
 * Dialog for choosing a Petdex companion's frame-0 thumbnail as a bot's avatar.
 *
 * Self-contained against `pet.gallery` + `pet.thumb` so PR D works independently;
 * on rebase with PR B this can delegate directly to `PetGalleryScreen` picker mode.
 */
@Composable
fun BotPetAvatarPickerDialog(
    state: PetAvatarPickerState,
    onLoadPets: () -> Unit,
    onRequestThumb: (slug: String, url: String?) -> Unit,
    onSelectPet: (PetGalleryEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) {
        if (state.pets.isEmpty() && !state.isLoading) {
            onLoadPets()
        }
    }

    var query by remember { mutableStateOf("") }
    val filtered =
        remember(state.pets, query) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) {
                state.pets
            } else {
                state.pets.filter { pet ->
                    pet.displayName.lowercase().contains(q) || pet.slug.lowercase().contains(q)
                }
            }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.bots_avatar_pet_picker_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            BotPetAvatarPickerContent(
                state = state,
                query = query,
                onQueryChange = { query = it },
                filtered = filtered,
                onRetry = onLoadPets,
                onRequestThumb = onRequestThumb,
                onSelectPet = onSelectPet,
            )
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
internal fun BotPetAvatarPickerContent(
    state: PetAvatarPickerState,
    query: String,
    onQueryChange: (String) -> Unit,
    filtered: List<PetGalleryEntry>,
    onRetry: () -> Unit,
    onRequestThumb: (slug: String, url: String?) -> Unit,
    onSelectPet: (PetGalleryEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text(stringResource(R.string.bots_avatar_pet_search_placeholder)) },
            singleLine = true,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag("bot_pet_picker_search"),
        )

        Spacer(modifier = Modifier.height(10.dp))

        if (state.error != null) {
            Text(
                text = state.error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        when {
            state.isLoading && state.pets.isEmpty() -> {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                }
            }

            filtered.isEmpty() -> {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.bots_avatar_pet_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.error != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 80.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                ) {
                    items(filtered, key = { it.slug }) { pet ->
                        val dataUri = state.thumbs[pet.slug]
                        val isPicking = state.pickingSlug == pet.slug
                        LaunchedEffect(pet.slug, pet.spritesheetUrl) {
                            if (dataUri == null) {
                                onRequestThumb(pet.slug, pet.spritesheetUrl)
                            }
                        }
                        PetPickerTile(
                            pet = pet,
                            dataUri = dataUri,
                            isPicking = isPicking,
                            onClick = { onSelectPet(pet) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PetPickerTile(
    pet: PetGalleryEntry,
    dataUri: String?,
    isPicking: Boolean,
    onClick: () -> Unit,
) {
    val bitmap = remember(dataUri) { dataUri?.let(::decodeDataUriBitmap) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier =
            Modifier
                .clip(shape)
                .border(
                    width = 1.dp,
                    color =
                        if (pet.installed) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    shape = shape,
                ).background(MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable(enabled = !isPicking, onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 8.dp)
                .testTag("bot_pet_tile_${pet.slug}"),
    ) {
        Box(
            modifier =
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            when {
                isPicking -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }

                bitmap != null -> {
                    Image(
                        bitmap = bitmap,
                        contentDescription = pet.displayName,
                        contentScale = ContentScale.Crop,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.size(44.dp),
                    )
                }

                else -> {
                    Text(
                        text = pet.displayName.take(2).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = pet.displayName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Preview(name = "Pet Picker Light", showBackground = true, widthDp = 360)
@Preview(
    name = "Pet Picker Dark",
    showBackground = true,
    widthDp = 360,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Preview(name = "Pet Picker Narrow 320dp", showBackground = true, widthDp = 320)
@Preview(name = "Pet Picker Large Font", showBackground = true, widthDp = 360, fontScale = 1.5f)
@Preview(name = "Pet Picker RTL Arabic", showBackground = true, widthDp = 360, locale = "ar")
@Composable
private fun BotPetAvatarPickerPreview() {
    val samplePets =
        listOf(
            PetGalleryEntry(slug = "boba", displayName = "Boba", installed = true, curated = true),
            PetGalleryEntry(slug = "fox", displayName = "Red Fox", installed = true, generated = true),
            PetGalleryEntry(slug = "owl", displayName = "Sleepy Owl", curated = true),
            PetGalleryEntry(slug = "cat", displayName = "Pixel Cat"),
        )
    HermesControlTheme {
        Surface(color = MaterialTheme.colorScheme.surface) {
            BotPetAvatarPickerContent(
                state = PetAvatarPickerState(pets = samplePets),
                query = "",
                onQueryChange = {},
                filtered = samplePets,
                onRetry = {},
                onRequestThumb = { _, _ -> },
                onSelectPet = {},
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}
