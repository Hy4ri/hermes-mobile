package com.m57.hermescontrol.widget

import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.m57.hermescontrol.AuthLoginScreen
import com.m57.hermescontrol.BuildConfig
import com.m57.hermescontrol.NavigationController
import com.m57.hermescontrol.R
import com.m57.hermescontrol.SettingsSupporterPack
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.remote.NetworkError
import com.m57.hermescontrol.data.remote.NetworkResult
import com.m57.hermescontrol.data.session.ProfileSwitchCoordinator
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.ui.common.ExpressiveTextButton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal data class NewChatWidgetRequest(
    val id: Int,
    val choice: NewChatWidgetChoice?,
    val authGeneration: Long,
    val createdAt: Long = SystemClock.elapsedRealtime(),
)

internal object NewChatWidgetRequests {
    var pending by mutableStateOf<NewChatWidgetRequest?>(null)
        private set

    fun enqueue(
        id: Int,
        choice: NewChatWidgetChoice?,
    ) {
        pending = NewChatWidgetRequest(id, choice, AuthManager.authGenerationFlow.value)
    }

    fun isCurrent(request: NewChatWidgetRequest): Boolean = pending === request

    fun consume(request: NewChatWidgetRequest) {
        if (isCurrent(request)) pending = null
    }
}

internal enum class NewChatRecovery(
    @StringRes val message: Int,
    @StringRes val action: Int = android.R.string.ok,
) {
    Choose(R.string.widget_new_chat_rebind, R.string.widget_new_chat_choose),
    Connection(R.string.widget_new_chat_wrong_connection, R.string.widget_new_chat_choose),
    SignIn(R.string.widget_new_chat_sign_in_help, R.string.widget_new_chat_sign_in),
    Locked(R.string.widget_new_chat_locked_help),
    Supporter(R.string.widget_new_chat_supporter_help, R.string.widget_new_chat_supporter),
    Restore(R.string.widget_new_chat_restore_help, R.string.widget_new_chat_restore),
    Retry(R.string.widget_new_chat_try_again, R.string.widget_new_chat_retry),
}

internal fun NewChatWidgetAction.recovery(): NewChatRecovery? =
    when (this) {
        NewChatWidgetAction.Start -> null
        NewChatWidgetAction.ChooseProfile -> NewChatRecovery.Choose
        NewChatWidgetAction.UseOriginalConnection -> NewChatRecovery.Connection
        NewChatWidgetAction.SignIn -> NewChatRecovery.SignIn
        NewChatWidgetAction.Locked -> NewChatRecovery.Locked
        NewChatWidgetAction.SupporterRequired -> NewChatRecovery.Supporter
        NewChatWidgetAction.Restore -> NewChatRecovery.Restore
    }

@Composable
internal fun NewChatWidgetNavigation() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val request = NewChatWidgetRequests.pending
    var problem by remember { mutableStateOf<Pair<Int, NewChatRecovery>?>(null) }
    LaunchedEffect(request) {
        request ?: return@LaunchedEffect
        problem = null
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        val failure = route(context.applicationContext, request, lifecycle)
        if (NewChatWidgetRequests.isCurrent(request)) {
            problem = failure?.let { request.id to it }
            NewChatWidgetRequests.consume(request)
        }
    }
    problem?.let { (id, recovery) ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text(stringResource(R.string.widget_new_chat_title)) },
            text = { Text(stringResource(recovery.message)) },
            confirmButton = {
                ExpressiveTextButton(onClick = {
                    problem = null
                    when (recovery) {
                        NewChatRecovery.Choose, NewChatRecovery.Connection -> {
                            context.startActivity(NewChatWidgets.configure(context, id))
                        }

                        NewChatRecovery.SignIn -> {
                            NavigationController.navigateTo(AuthLoginScreen)
                        }

                        NewChatRecovery.Retry -> {
                            NewChatWidgetRequests.enqueue(id, NewChatWidgets.choice(context, id))
                        }

                        NewChatRecovery.Supporter, NewChatRecovery.Restore -> {
                            if (BuildConfig.PLAY_DISTRIBUTION) {
                                NavigationController.navigateTo(SettingsSupporterPack)
                            }
                        }

                        NewChatRecovery.Locked -> {}
                    }
                }) { Text(stringResource(recovery.action)) }
            },
            dismissButton =
                if (recovery.action != android.R.string.ok) {
                    {
                        ExpressiveTextButton(
                            onClick = { problem = null },
                        ) { Text(stringResource(android.R.string.cancel)) }
                    }
                } else {
                    null
                },
        )
    }
}

private suspend fun route(
    context: Context,
    request: NewChatWidgetRequest,
    lifecycle: Lifecycle,
): NewChatRecovery? {
    if (!NewChatWidgets.isBound(context, request.id)) return null
    val token = AuthManager.getToken()

    fun sameBinding() =
        NewChatWidgets.isBound(context, request.id) &&
            request.choice == NewChatWidgets.choice(context, request.id)

    fun canRoute(owner: DataScope): Boolean {
        val now = NewChatWidgets.environment(context)
        return lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            sameBinding() && now.owner == owner && AuthManager.getToken() == token &&
            now.action(request.choice) == NewChatWidgetAction.Start
    }

    val initial = NewChatWidgets.environment(context)
    initial.action(request.choice).recovery()?.let { return it }
    if (!sameBinding() || SystemClock.elapsedRealtime() - request.createdAt > 30_000L ||
        AuthManager.authGenerationFlow.value != request.authGeneration
    ) {
        return NewChatRecovery.Retry
    }
    val owner = requireNotNull(initial.owner)
    val choice = requireNotNull(request.choice)
    val roster = NewChatWidgets.loadProfiles(context, owner)
    if (!NewChatWidgetRequests.isCurrent(request)) return null
    val current = NewChatWidgets.environment(context)
    current.action(choice).recovery()?.let { return it }
    if (!canRoute(owner)) return NewChatRecovery.Retry
    if (roster is NetworkResult.Failure && roster.error is NetworkError.AuthExpired) return NewChatRecovery.SignIn
    val visible =
        (roster as? NetworkResult.Success)?.data?.mapTo(mutableSetOf()) { it.name } ?: return NewChatRecovery.Retry
    if (current.action(choice, visible) == NewChatWidgetAction.ChooseProfile) {
        NewChatWidgets.setChoice(context, request.id, null)
        NewChatWidgets.render(context, request.id)
        return NewChatRecovery.Choose
    }
    val target = owner.copy(activeProfileId = choice.profile)
    if (target != owner &&
        !ProfileSwitchCoordinator.switchProfileIf(choice.profile) {
            NewChatWidgetRequests.isCurrent(request) && canRoute(owner)
        }
    ) {
        return NewChatRecovery.Retry
    }
    val connected =
        withTimeoutOrNull(6_000) {
            HermesWsClient.connectionStatus.first {
                it == ConnectionStatus.CONNECTED || it == ConnectionStatus.AUTH_EXPIRED
            }
        }
    if (!NewChatWidgetRequests.isCurrent(request)) return null
    if (connected == ConnectionStatus.AUTH_EXPIRED) return NewChatRecovery.SignIn
    if (connected != ConnectionStatus.CONNECTED || !canRoute(target)) return NewChatRecovery.Retry
    NavigationController.openScopedNewChat(target) { canRoute(target) }
    return null
}
