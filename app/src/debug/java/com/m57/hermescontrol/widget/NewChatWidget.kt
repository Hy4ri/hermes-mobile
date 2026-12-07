package com.m57.hermescontrol.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import com.m57.hermescontrol.MainActivity
import com.m57.hermescontrol.R
import com.m57.hermescontrol.applock.AppLockStore
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.model.ProfileInfo
import com.m57.hermescontrol.data.remote.ApiClient
import com.m57.hermescontrol.data.remote.CookieManager
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.remote.ServerEndpoint
import com.m57.hermescontrol.data.remote.safeApiRead
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.profilelock.ProfileLock
import com.m57.hermescontrol.shortcuts.LauncherShortcuts
import com.m57.hermescontrol.supporter.SupporterAccess
import com.m57.hermescontrol.supporter.SupporterPackAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class NewChatWidget : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        ids.forEach { NewChatWidgets.render(context, it) }
    }

    override fun onDeleted(
        context: Context,
        ids: IntArray,
    ) {
        ids.forEach { NewChatWidgets.setChoice(context, it, null) }
    }

    override fun onRestored(
        context: Context,
        oldWidgetIds: IntArray,
        newWidgetIds: IntArray,
    ) {
        // A restored slot must never inherit another device's selected profile.
        (oldWidgetIds + newWidgetIds).forEach { NewChatWidgets.setChoice(context, it, null) }
    }
}

/** Non-exported entry point. An external intent to MainActivity cannot impersonate a widget tap. */
class NewChatWidgetTapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = NewChatWidgets.widgetId(intent)
        if (savedInstanceState == null && NewChatWidgets.isBound(this, id)) {
            NewChatWidgetRequests.enqueue(id, NewChatWidgets.choice(this, id))
            openHermes(this)
        }
        finish()
    }
}

internal fun openHermes(context: Context) {
    context.startActivity(
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    )
}

internal object NewChatWidgets {
    private fun manager(context: Context) = AppWidgetManager.getInstance(context)

    private fun provider(context: Context) = ComponentName(context, NewChatWidget::class.java)

    fun widgetId(intent: Intent): Int =
        intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)

    fun isBound(
        context: Context,
        id: Int,
    ): Boolean = manager(context).getAppWidgetInfo(id)?.provider == provider(context)

    fun configure(
        context: Context,
        id: Int,
    ): Intent =
        Intent(context, NewChatWidgetSettingsActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)

    private fun prefs(context: Context) = context.getSharedPreferences("new_chat_widgets", Context.MODE_PRIVATE)

    fun choice(
        context: Context,
        id: Int,
    ): NewChatWidgetChoice? {
        val prefs = prefs(context)
        val connection = prefs.getString("$id.connection", null) ?: return null
        val profile = prefs.getString("$id.profile", null) ?: return null
        return NewChatWidgetChoice(connection, profile)
    }

    fun setChoice(
        context: Context,
        id: Int,
        choice: NewChatWidgetChoice?,
    ) {
        prefs(context)
            .edit()
            .putString("$id.connection", choice?.connectionKey)
            .putString("$id.profile", choice?.profile)
            .apply()
    }

    fun environment(context: Context): NewChatWidgetEnvironment {
        val owner =
            LauncherShortcuts.authenticatedScope()?.takeUnless {
                HermesWsClient.connectionStatus.value == ConnectionStatus.AUTH_EXPIRED
            }
        return NewChatWidgetEnvironment(
            // This file is debug-only; drop the preview grant when real billing is required.
            access = SupporterPackAccess.state.value ?: SupporterAccess.Granted,
            locked = ProfileLock.isLocked || AppLockStore.blocksNotificationReplies(context),
            owner = owner,
            hidden = if (owner == null) emptyList() else AuthManager.getHiddenProfiles(),
        )
    }

    fun changes(context: Context): Flow<NewChatWidgetEnvironment> =
        flow {
            emit(environment(context))
            AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
            emitAll(
                combine(
                    AuthManager.dataScopeFlow,
                    AuthManager.tokenFlow,
                    AuthManager.serverStore.stateFlow,
                    HermesWsClient.connectionStatus,
                    ProfileLock.state,
                    AppLockStore.enabledChanges(context),
                    SupporterPackAccess.state,
                ) { environment(context) },
            )
        }.distinctUntilChanged()

    fun initialize(
        context: Context,
        scope: CoroutineScope,
    ) {
        scope.launch(Dispatchers.Main.immediate) {
            changes(context).collect {
                manager(context).getAppWidgetIds(provider(context)).forEach { render(context, it) }
            }
        }
    }

    fun render(
        context: Context,
        id: Int,
    ) {
        val tap =
            PendingIntent.getActivity(
                context,
                id,
                // Each tap must run the trampoline, not bring an earlier tap's MainActivity task forward.
                Intent(context, NewChatWidgetTapActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val action = environment(context).action(choice(context, id))
        val label =
            when (action) {
                NewChatWidgetAction.Start -> R.string.widget_new_chat_title
                NewChatWidgetAction.ChooseProfile -> R.string.widget_new_chat_choose
                NewChatWidgetAction.UseOriginalConnection, NewChatWidgetAction.Locked -> R.string.widget_new_chat_open
                NewChatWidgetAction.SignIn -> R.string.widget_new_chat_sign_in
                NewChatWidgetAction.SupporterRequired -> R.string.widget_new_chat_supporter
                NewChatWidgetAction.Restore -> R.string.widget_new_chat_restore
            }
        manager(context).updateAppWidget(
            id,
            RemoteViews(context.packageName, R.layout.widget_new_chat).apply {
                setTextViewText(R.id.widget_new_chat_label, context.getText(label))
                setOnClickPendingIntent(R.id.widget_new_chat_label, tap)
            },
        )
    }

    suspend fun loadProfiles(
        context: Context,
        owner: DataScope,
    ): NetworkResult<List<ProfileInfo>>? =
        withTimeoutOrNull(5_000) {
            val endpoint = ServerEndpoint.parseForBuild(owner.baseUrl).baseUrl
            val cookies =
                if (CookieManager.isInitialized()) {
                    CookieManager.cookieJar.loadForRequest(requireNotNull(endpoint.resolve("api/profiles")))
                } else {
                    emptyList()
                }
            val token = if (AuthManager.isGatedMode()) null else AuthManager.getToken()
            val current = environment(context)
            if (current.owner != owner || current.locked || current.access != SupporterAccess.Granted) {
                return@withTimeoutOrNull null
            }
            val service = ApiClient.createScopedService(owner, token, cookies)
            when (val result = safeApiRead(retries = 0) { service.getProfiles() }) {
                is NetworkResult.Success -> {
                    NetworkResult.Success(
                        result.data.profiles.filterNot {
                            it.isHidden || it.name.isBlank() || it.name in current.hidden
                        },
                    )
                }

                is NetworkResult.Failure -> {
                    result
                }
            }
        }
}
