package com.m57.hermescontrol.ui.settings.components

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.ui.common.AppLanguageMenu
import com.m57.hermescontrol.ui.common.languageLabel
import com.m57.hermescontrol.ui.settings.SectionCard
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
internal fun LanguageSection(
    appLanguage: String,
    onAppLanguageChange: (String) -> Unit,
) {
    val activity = LocalActivity.current
    SectionCard {
        Text(
            text = stringResource(R.string.settings_item_language),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(8.dp))
        AppLanguageMenu(
            appLanguage = appLanguage,
            onAppLanguageChange = { code ->
                onAppLanguageChange(code)
                activity?.recreate()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { openMenu ->
            OutlinedButton(onClick = openMenu, modifier = Modifier.fillMaxWidth()) {
                Text(languageLabel(appLanguage))
            }
        }
    }
}
