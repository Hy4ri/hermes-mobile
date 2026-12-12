package com.m57.hermescontrol.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import kotlinx.coroutines.launch

class TokenWidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.provider != ComponentName(this, TokenUsageWidget::class.java)) {
            finish()
            return
        }
        val initial = AnalyticsWidgetSettings.range(this, id)
        setContent {
            HermesControlTheme {
                var range by rememberSaveable { mutableStateOf(initial) }
                var checking by remember { mutableStateOf(false) }
                var unsupported by rememberSaveable { mutableStateOf(false) }

                fun save() {
                    AnalyticsWidgetSettings.set(this, id, range)
                    AnalyticsWidgetLifecycle.update(applicationContext)
                    setResult(RESULT_OK, result)
                    finish()
                }
                AlertDialog(
                    onDismissRequest = { finish() },
                    title = { Text(stringResource(R.string.widget_settings_title)) },
                    text = {
                        Column(
                            Modifier.selectableGroup().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TokenWidgetRange.entries.forEach { choice ->
                                val enabled = !checking && !(unsupported && choice == TokenWidgetRange.LIFETIME)
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                        selected = range == choice,
                                        enabled = enabled,
                                        role = Role.RadioButton,
                                        onClick = { range = choice },
                                    ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RadioButton(selected = range == choice, onClick = null, enabled = enabled)
                                    Text(stringResource(choice.label))
                                }
                            }
                            if (unsupported || checking) {
                                Text(
                                    stringResource(
                                        if (checking) R.string.widget_loading else R.string.widget_gateway_upgrade,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    },
                    confirmButton = {
                        ExpressiveTextButton(
                            enabled = !checking && !(unsupported && range == TokenWidgetRange.LIFETIME),
                            onClick = {
                                if (range != TokenWidgetRange.LIFETIME) {
                                    save()
                                } else {
                                    checking = true
                                    lifecycleScope.launch {
                                        unsupported =
                                            AnalyticsWidgetLifecycle.supportsLifetime(applicationContext) == false
                                        checking = false
                                        if (!unsupported) save()
                                    }
                                }
                            },
                        ) { Text(stringResource(R.string.widget_save)) }
                    },
                    dismissButton = {
                        ExpressiveTextButton(onClick = { finish() }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    },
                )
            }
        }
    }
}
