package com.m57.hermescontrol.ui.pet.create

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import com.m57.hermescontrol.data.ws.contract.PetDraft
import com.m57.hermescontrol.data.ws.contract.PetGenProvider
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.theme.ThemePreference

private val sampleProviders =
    listOf(
        PetGenProvider(name = "gemini", label = "Gemini Imagen", default = true),
        PetGenProvider(name = "openai", label = "OpenAI gpt-image-1", default = false),
    )

private val sampleDrafts =
    listOf(
        PetDraft(index = 0, dataUri = ""),
        PetDraft(index = 1, dataUri = ""),
        PetDraft(index = 2, dataUri = ""),
        PetDraft(index = 3, dataUri = ""),
    )

@Composable
private fun PreviewScaffold(
    state: PetCreateUiState,
    theme: ThemePreference = ThemePreference.DARK,
    reduceMotionOverride: Boolean? = null,
    rtl: Boolean = false,
) {
    val direction = if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        HermesControlTheme(themePreference = theme) {
            Surface {
                PetCreateScreenContent(
                    state = state,
                    onBack = {},
                    onPromptChange = {},
                    onPetNameChange = {},
                    onPickPhoto = {},
                    onTakePhoto = {},
                    onClearPhoto = {},
                    onSelectStyle = {},
                    onSelectDraftCount = {},
                    onSelectProvider = {},
                    onGenerate = {},
                    onCancelGenerate = {},
                    onSelectDraft = {},
                    onHatch = {},
                    onCancelHatch = {},
                    onAdopt = {},
                    onDiscard = {},
                    reduceMotionOverride = reduceMotionOverride,
                )
            }
        }
    }
}

@Preview(widthDp = 360, heightDp = 720, name = "Empty - Dark")
@Composable
private fun PetCreateEmptyDarkPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                providers = sampleProviders,
                selectedProvider = "gemini",
            ),
        theme = ThemePreference.DARK,
    )
}

@Preview(widthDp = 360, heightDp = 720, name = "Empty - Light")
@Composable
private fun PetCreateEmptyLightPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                providers = sampleProviders,
                selectedProvider = "gemini",
                prompt = "A sleepy red panda wearing tiny round glasses",
            ),
        theme = ThemePreference.LIGHT,
    )
}

@Preview(widthDp = 320, heightDp = 720, fontScale = 1.5f, name = "Generating - 320dp 1.5x")
@Composable
private fun PetCreateGeneratingCompactPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                providers = sampleProviders,
                selectedProvider = "gemini",
                prompt = "A tiny pixel fox with a scarf",
                phase =
                    PetCreatePhase.Generating(
                        token = "tok-1",
                        expectedCount = 4,
                        drafts = sampleDrafts.take(2),
                    ),
            ),
        theme = ThemePreference.DARK,
    )
}

@Preview(widthDp = 360, heightDp = 720, name = "Drafts Ready")
@Composable
private fun PetCreateDraftsReadyPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                providers = sampleProviders,
                selectedProvider = "gemini",
                prompt = "A cozy owl holding a lantern",
                petName = "Cozy Owl",
                phase =
                    PetCreatePhase.DraftsReady(
                        token = "tok-2",
                        drafts = sampleDrafts,
                        selectedIndex = 1,
                    ),
            ),
        theme = ThemePreference.DARK,
    )
}

@Preview(widthDp = 360, heightDp = 640, name = "Unavailable")
@Composable
private fun PetCreateUnavailablePreview() {
    PreviewScaffold(
        state = PetCreateUiState(availability = PetGenerateAvailability.Unavailable),
        theme = ThemePreference.DARK,
    )
}

@Preview(widthDp = 360, heightDp = 640, name = "Hatching - Dark")
@Composable
private fun PetCreateHatchingDarkPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                petName = "Mochi",
                phase =
                    PetCreatePhase.Hatching(
                        draftToken = "tok-2",
                        draftIndex = 1,
                        cancelToken = "cancel-1",
                        petName = "Mochi",
                        drafts = sampleDrafts,
                        rowState = "waving",
                        done = 3,
                        total = 9,
                    ),
            ),
        theme = ThemePreference.DARK,
    )
}

@Preview(widthDp = 360, heightDp = 640, name = "Hatched Celebration - Light")
@Composable
private fun PetCreateHatchedLightPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                petName = "Mochi",
                phase =
                    PetCreatePhase.Hatched(
                        slug = "mochi",
                        displayName = "Mochi",
                        warnings = listOf("Row 'waiting' reused idle frames"),
                    ),
            ),
        theme = ThemePreference.LIGHT,
        reduceMotionOverride = true,
    )
}

@Preview(widthDp = 360, heightDp = 720, locale = "ar", name = "Drafts - RTL Arabic")
@Composable
private fun PetCreateRtlArabicPreview() {
    PreviewScaffold(
        state =
            PetCreateUiState(
                availability = PetGenerateAvailability.Available,
                providers = sampleProviders,
                selectedProvider = "gemini",
                prompt = "باندا حمراء نعسانة",
                petName = "موتشي",
                phase =
                    PetCreatePhase.DraftsReady(
                        token = "tok-ar",
                        drafts = sampleDrafts,
                        selectedIndex = 0,
                    ),
            ),
        theme = ThemePreference.LIGHT,
        rtl = true,
    )
}
