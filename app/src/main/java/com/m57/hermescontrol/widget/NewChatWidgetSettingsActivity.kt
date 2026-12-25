package com.m57.hermescontrol.widget

import android.appwidget.AppWidgetManager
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class NewChatWidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = NewChatWidgets.widgetId(intent)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        if (!NewChatWidgets.isBound(this, id)) {
            finish()
            return
        }
        setContent {
            HermesControlTheme {
                var environment by remember { mutableStateOf<NewChatWidgetEnvironment?>(null) }
                var retry by remember { mutableIntStateOf(0) }
                var profiles by remember(environment, retry) { mutableStateOf(emptyList<ProfileInfo>()) }
                var selected by remember(environment, retry) { mutableStateOf<String?>(null) }
                var status by remember(environment, retry) { mutableIntStateOf(R.string.widget_loading) }
                val current = environment
                LaunchedEffect(Unit) {
                    withTimeoutOrNull(2_000) {
                        AuthManager.initializationState.first { it != AuthManager.InitializationState.Loading }
                    }
                    NewChatWidgets.changes(applicationContext).collect { environment = it }
                }
                LaunchedEffect(current, retry) {
                    if (current == null) return@LaunchedEffect
                    val recovery = current.action(null).recovery()
                    val owner = current.owner
                    status =
                        when {
                            recovery == NewChatRecovery.SignIn -> {
                                R.string.widget_new_chat_setup_sign_in
                            }

                            recovery != NewChatRecovery.Choose -> {
                                requireNotNull(recovery).message
                            }

                            owner != null -> {
                                val response = NewChatWidgets.loadProfiles(applicationContext, owner)
                                if (NewChatWidgets.environment(applicationContext) != current) return@LaunchedEffect
                                when (response) {
                                    is NetworkResult.Success -> {
                                        profiles = response.data.sortedBy { it.effectiveTitle }
                                        val saved = NewChatWidgets.choice(applicationContext, id)
                                        selected =
                                            saved?.takeIf { it.belongsTo(owner) }?.profile ?: owner.activeProfileId
                                        R.string.widget_sessions_no_profiles
                                    }

                                    is NetworkResult.Failure -> {
                                        if (response.error is NetworkError.AuthExpired) {
                                            R.string.widget_new_chat_setup_sign_in
                                        } else {
                                            R.string.widget_new_chat_try_again
                                        }
                                    }

                                    null -> {
                                        R.string.widget_new_chat_try_again
                                    }
                                }
                            }

                            else -> {
                                R.string.widget_new_chat_setup_sign_in
                            }
                        }
                }
                AlertDialog(
                    onDismissRequest = ::finish,
                    title = { Text(stringResource(R.string.widget_sessions_choose_profile)) },
                    text = {
                        Column(
                            Modifier.selectableGroup().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (profiles.isEmpty()) {
                                Text(stringResource(status))
                            } else {
                                Text(
                                    stringResource(R.string.widget_new_chat_privacy),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                profiles.forEach { profile ->
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                                            selected = selected == profile.name,
                                            role = Role.RadioButton,
                                            onClick = { selected = profile.name },
                                        ),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        RadioButton(selected = selected == profile.name, onClick = null)
                                        Column {
                                            Text(profile.effectiveTitle)
                                            if (profile.name != profile.effectiveTitle) {
                                                Text(profile.name, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        when (status) {
                            R.string.widget_new_chat_setup_sign_in -> {
                                ExpressiveTextButton(onClick = {
                                    openHermes(this)
                                    finish()
                                }) {
                                    Text(stringResource(R.string.widget_new_chat_open))
                                }
                            }

                            R.string.widget_new_chat_try_again -> {
                                ExpressiveTextButton(
                                    onClick = { retry++ },
                                ) { Text(stringResource(R.string.widget_new_chat_retry)) }
                            }

                            else -> {
                                if (profiles.isNotEmpty()) {
                                    ExpressiveTextButton(
                                        enabled = profiles.any { it.name == selected },
                                        onClick = save@{
                                            val profile = selected ?: return@save
                                            val owner = current?.owner ?: return@save
                                            val now = NewChatWidgets.environment(applicationContext)
                                            val choice = NewChatWidgetChoice.forProfile(owner, profile)
                                            if (now == current &&
                                                now.action(choice) == NewChatWidgetAction.Start &&
                                                NewChatWidgets.isBound(this, id)
                                            ) {
                                                NewChatWidgets.setChoice(this, id, choice)
                                                NewChatWidgets.render(this, id)
                                                setResult(RESULT_OK, result)
                                                finish()
                                            }
                                        },
                                    ) { Text(stringResource(R.string.widget_save)) }
                                }
                            }
                        }
                    },
                    dismissButton = {
                        ExpressiveTextButton(onClick = ::finish) { Text(stringResource(android.R.string.cancel)) }
                    },
                )
            }
        }
    }
}
