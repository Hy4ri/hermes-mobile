package com.m57.hermescontrol.ui.settings.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.R
import com.m57.hermescontrol.shortcuts.LauncherIcon
import com.m57.hermescontrol.shortcuts.LauncherIconStore
import com.m57.hermescontrol.supporter.LocalSupporterPackEntitled
import com.m57.hermescontrol.theme.LocalSpacing
import com.m57.hermescontrol.ui.common.ExpressiveButton as Button
import com.m57.hermescontrol.ui.common.ExpressiveOutlinedButton as OutlinedButton

@Composable
internal fun LauncherIconSection() {
    val context = LocalContext.current
    val store = remember(context) { LauncherIconStore(context.applicationContext) }
    if (!store.available) return
    // No release builds register the aliases. Non-Play debug can exercise switching before #1052.
    val entitled = LocalSupporterPackEntitled.current || (BuildConfig.DEBUG && !BuildConfig.PLAY_DISTRIBUTION)
    var active by remember(store) { mutableStateOf(store.selection.active) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { active = store.selection.active }
    LauncherIconPicker(
        active = active,
        entitled = entitled,
        onApply = { icon ->
            store.selection.apply(icon, entitled).also { active = store.selection.active }
        },
    )
}

@Composable
internal fun LauncherIconPicker(
    active: LauncherIcon?,
    entitled: Boolean,
    onApply: (LauncherIcon) -> Boolean,
) {
    if (!entitled && active == LauncherIcon.Default) return
    var preview by rememberSaveable(entitled) { mutableStateOf<LauncherIcon?>(null) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val choice = preview ?: active ?: LauncherIcon.Default
    val spacing = LocalSpacing.current
    val apply: (LauncherIcon) -> Unit = { icon ->
        failed = !onApply(icon)
        if (!failed) preview = null
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsGroupHeader(title = stringResource(R.string.settings_launcher_icon_title))
        SettingsSegmentedCard(index = 0, count = 1) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
                Text(
                    text = stringResource(R.string.settings_launcher_icon_description),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (entitled) {
                    Column(modifier = Modifier.selectableGroup()) {
                        LauncherIcon.entries.forEach { icon ->
                            LauncherIconOption(
                                icon = icon,
                                selected = choice == icon,
                                active = active == icon,
                                onSelect = {
                                    preview = icon
                                    failed = false
                                },
                            )
                        }
                    }
                    Button(
                        onClick = { apply(choice) },
                        enabled = choice != active,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.settings_launcher_icon_apply))
                    }
                }
                if (active != LauncherIcon.Default) {
                    OutlinedButton(
                        onClick = { apply(LauncherIcon.Default) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.settings_launcher_icon_reset))
                    }
                }
                if (failed) {
                    Text(
                        text = stringResource(R.string.settings_launcher_icon_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

@Composable
private fun LauncherIconOption(
    icon: LauncherIcon,
    selected: Boolean,
    active: Boolean,
    onSelect: () -> Unit,
) {
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val image =
        remember(resources, configuration, icon) {
            resources.getDrawable(icon.image, null).toBitmap(96, 96).asImageBitmap()
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        horizontalArrangement = Arrangement.spacedBy(LocalSpacing.current.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(bitmap = image, contentDescription = null, modifier = Modifier.size(44.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(icon.label), style = MaterialTheme.typography.titleMedium)
            if (active) {
                Text(
                    stringResource(R.string.settings_launcher_icon_active),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        RadioButton(selected = selected, onClick = null)
    }
}
