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
import androidx.compose.runtime.LaunchedEffect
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
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AlertDialog
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.theme.HermesControlTheme
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

class SessionActivityWidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val manager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, SessionActivityWidget::class.java)
        if (manager.getAppWidgetInfo(id)?.provider != provider) {
            finish()
            return
        }
        setContent {
            HermesControlTheme {
                var profiles by remember { mutableStateOf<List<ProfileInfo>>(emptyList()) }
                var owner by remember { mutableStateOf<DataScope?>(null) }
                var status by remember { mutableStateOf(R.string.widget_loading) }
                var selected by rememberSaveable { mutableStateOf<String?>(null) }
                LaunchedEffect(Unit) {
                    withTimeoutOrNull(1_500) {
                        AuthManager.initializationState.first { it != AuthManager.InitializationState.Loading }
                    }
                    val current = SessionActivityWidgets.currentOwner(applicationContext)
                    if (current == null) {
                        status =
                            if (SessionActivityWidgets.privateOnLauncher(applicationContext)) {
                                R.string.widget_sessions_locked
                            } else {
                                R.string.widget_no_connection
                            }
                        return@LaunchedEffect
                    }
                    val resultProfiles = withTimeoutOrNull(5_000) { loadProfiles(current) }
                    if (SessionActivityWidgets.currentOwner(applicationContext) != current) {
                        finish()
                        return@LaunchedEffect
                    }
                    val hidden = AuthManager.getHiddenProfiles()
                    profiles =
                        resultProfiles
                            .orEmpty()
                            .filterNot {
                                it.isHidden || it.name in hidden
                            }.sortedBy { it.effectiveTitle }
                    status =
                        if (resultProfiles ==
                            null
                        ) {
                            R.string.widget_unavailable
                        } else {
                            R.string.widget_sessions_no_profiles
                        }
                    owner = current
                    if (selected == null) {
                        val saved = SessionActivityWidgetSettings.get(applicationContext, id)
                        selected = saved?.takeIf { it.matches(current, hidden) }?.profile ?: current.activeProfileId
                    }
                }
                // Never keep the roster on screen after profile/app lock or owner changes.
                LaunchedEffect(owner) {
                    val current = owner ?: return@LaunchedEffect
                    combine(
                        AuthManager.dataScopeFlow,
                        AuthManager.tokenFlow,
                        ProfileLock.state,
                        AppLockStore.enabledChanges(applicationContext),
                        HermesWsClient.connectionStatus,
                    ) { _, _, _, _, _ ->
                        SessionActivityWidgets.currentOwner(
                            applicationContext,
                        )
                    }.first { it != current }
                    finish()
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
                                    stringResource(R.string.widget_sessions_profile_privacy),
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
                                            if (profile.effectiveTitle !=
                                                profile.name
                                            ) {
                                                Text(profile.name, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = {
                        ExpressiveTextButton(enabled = profiles.any { it.name == selected }, onClick = {
                            val profile = selected ?: return@ExpressiveTextButton
                            val current =
                                SessionActivityWidgets.currentOwner(
                                    applicationContext,
                                )
                            if (current != null &&
                                current == owner &&
                                manager.getAppWidgetInfo(id)?.provider == provider &&
                                !AuthManager.isProfileHidden(profile) &&
                                profiles.any { it.name == profile }
                            ) {
                                SessionActivityWidgetSettings.set(
                                    applicationContext,
                                    id,
                                    SessionActivityChoice.forProfile(current, profile),
                                )
                                SessionActivityWidgets.update(applicationContext)
                                setResult(RESULT_OK, result)
                            }
                            finish()
                        }) { Text(stringResource(R.string.widget_save)) }
                    },
                    dismissButton = {
                        ExpressiveTextButton(onClick = ::finish) { Text(stringResource(android.R.string.cancel)) }
                    },
                )
            }
        }
    }

    private suspend fun loadProfiles(current: DataScope): List<ProfileInfo>? {
        val endpoint = ServerEndpoint.parseForBuild(current.baseUrl).baseUrl
        val url = requireNotNull(endpoint.resolve("api/profiles"))
        val cookies =
            if (CookieManager.isInitialized()) {
                CookieManager.cookieJar.snapshotForRequest(current.connectionProfileId, url)
            } else {
                emptyList()
            }
        val token = if (AuthManager.isGatedMode()) null else AuthManager.getToken()
        if (SessionActivityWidgets.currentOwner(this) != current) return null
        val service = ApiClient.createScopedService(current, token, cookies)
        return (safeApiRead(retries = 0) { service.getProfiles() } as? NetworkResult.Success)?.data?.profiles
    }
}
