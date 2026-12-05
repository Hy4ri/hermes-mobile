package com.m57.hermescontrol.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.DropdownMenu
import com.m57.hermescontrol.util.LocaleContextWrapper

/**
 * Supported languages as (code, display label) pairs. Add a new language
 * here (plus its label in the string resources) and both the picker and the summary
 * adapt automatically.
 */
@Composable
private fun supportedLanguages(): List<Pair<String, String>> =
    listOf(
        LocaleContextWrapper.SYSTEM_LANGUAGE to stringResource(R.string.language_system),
        "en" to stringResource(R.string.language_english),
        "ar" to stringResource(R.string.language_arabic),
        "zh" to stringResource(R.string.language_chinese),
        "zh-Hant" to stringResource(R.string.language_chinese_traditional),
        "ja" to stringResource(R.string.language_japanese),
        "ko" to stringResource(R.string.language_korean),
        "it" to stringResource(R.string.language_italian),
        "es" to stringResource(R.string.language_spanish),
        "de" to stringResource(R.string.language_german),
        "ru" to stringResource(R.string.language_russian),
        "pt-BR" to stringResource(R.string.language_portuguese_brazil),
        "fr" to stringResource(R.string.language_french),
        "id" to stringResource(R.string.language_indonesian),
    )

/** Display label for a language code, falling back to English for unknown codes. */
@Composable
internal fun languageLabel(code: String): String =
    supportedLanguages().firstOrNull { it.first == code }?.second
        ?: stringResource(R.string.language_english)

@Composable
internal fun AppLanguageMenu(
    appLanguage: String,
    onAppLanguageChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    trigger: @Composable (openMenu: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        trigger { expanded = true }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth(0.85f),
        ) {
            supportedLanguages().forEach { (code, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        if (code != appLanguage) onAppLanguageChange(code)
                    },
                )
            }
        }
    }
}
