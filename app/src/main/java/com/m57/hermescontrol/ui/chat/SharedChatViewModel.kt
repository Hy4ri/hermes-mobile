package com.m57.hermescontrol.ui.chat

import android.app.Application
import androidx.annotation.MainThread
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.reflect.KClass

/**
 * One view model shared by every activity that holds a lease. It is created on first use and cleared when the
 * last lease ends, so with a single activity it behaves like an activity-scoped view model.
 */
@MainThread
internal class SharedViewModelOwner<T : ViewModel>(
    private val type: KClass<T>,
) {
    private var store: ViewModelStore? = null
    private var leases = 0

    /** The live instance, or null when nothing created one yet. Never creates one. */
    var current: T? = null
        private set

    fun acquire() {
        leases++
    }

    fun release() {
        check(leases > 0) { "Released a lease that was not held" }
        if (--leases > 0) return
        val cleared = store
        store = null
        current = null
        cleared?.clear()
    }

    fun get(create: () -> T): T {
        current?.let { return it }
        check(leases > 0) { "A shared view model needs a lease" }
        val owner = store ?: ViewModelStore().also { store = it }
        val factory = viewModelFactory { addInitializer(type) { create() } }
        return ViewModelProvider.create(owner, factory)[type].also { current = it }
    }
}

/**
 * Holds the app's one [ChatViewModel] for an activity.
 *
 * The full app and the assistant panel can be alive together. Each chat view model reduces the shared socket's
 * events, saves them, drains the send queue and owns the Live Voice call, so two of them on one chat would do all
 * of that twice. Both activities take this lease instead and see the same chat and the same call.
 */
internal class ChatViewModelLease(
    application: Application,
) : AndroidViewModel(application) {
    init {
        owner.acquire()
    }

    /** Creates the chat on first use, which dials the gateway. Call it only after sign-in and unlock checks. */
    val chat: ChatViewModel
        get() = owner.get { ChatViewModel(getApplication<Application>()) }

    /** The chat, when some activity already opened it. */
    val openChat: ChatViewModel?
        get() = owner.current

    override fun onCleared() {
        owner.release()
    }

    companion object {
        private val owner = SharedViewModelOwner(ChatViewModel::class)

        /** Carries the chat and its call from a closing panel to the full app. */
        val handOver =
            ChatHandOver(
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
                acquire = owner::acquire,
                release = owner::release,
                endCall = { owner.current?.endLiveCall() },
            )
    }
}
