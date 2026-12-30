package com.m57.hermescontrol.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.m57.hermescontrol.R
import com.m57.hermescontrol.data.config.ServerStoreState
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import com.m57.hermescontrol.data.local.HermesDatabase
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.data.ws.HermesWsClient
import com.m57.hermescontrol.data.ws.contract.PromptReceiptParams
import com.m57.hermescontrol.data.ws.contract.RpcMethods
import com.m57.hermescontrol.profilelock.ProfileLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

private const val RECEIPT_INTERVAL_MS = 15_000L
private const val MAX_RECEIPT_BACKOFF_MS = 60_000L

internal fun detachedReplyCandidates(
    settings: ServerStoreState,
    locked: Boolean,
    authGeneration: Long,
    admissions: List<ReplyAdmission>,
): List<ReplyAdmission> {
    if (!settings.notifySessionCompletions || locked || settings.selectedProfileId.isNullOrBlank()) return emptyList()
    return admissions.filter { admission ->
        val owner = admission.key.owner
        owner.activeProfileId == AuthManager.DEFAULT_PROFILE_ID &&
            owner.inMemoryAuthGeneration == authGeneration &&
            owner.connectionProfileId != settings.selectedProfileId &&
            settings.connectionProfiles.any {
                it.id == owner.connectionProfileId &&
                    it.baseUrl?.trimEnd('/') == owner.baseUrl.trimEnd('/')
            }
    }
}

internal fun startDetachedReplyAlerts(
    context: Context,
    scope: CoroutineScope,
) {
    scope.launch(Dispatchers.IO) {
        AuthManager.initializationState.first { it == AuthManager.InitializationState.Ready }
        val admissions = DetachedReplyAdmissions.process
        val permits = Semaphore(2)
        launch { persistPendingReplies(context, admissions) }
        val contextChanges =
            combine(
                AuthManager.dataScopeFlow,
                AuthManager.serverStore.stateFlow,
                ProfileLock.state,
            ) { selected, settings, lock -> Triple(selected, settings, lock.locked) }
        val readWakeups =
            merge(
                HermesWsClient.connectionStatus.map { Unit },
                ChatNotificationService.appForeground.map { Unit },
            )
        combine(contextChanges, admissions.pending, readWakeups) { (selected, settings, locked), pending, _ ->
            val generation = AuthManager.authGenerationFlow.value
            val detached = detachedReplyCandidates(settings, locked, generation, pending)
            val selectedPending =
                if (settings.notifySessionCompletions &&
                    !locked
                ) {
                    pending.filter { it.key.owner == selected }
                } else {
                    emptyList()
                }
            (selectedPending + detached).distinctBy { it.key }
        }.collectLatest { pending ->
            coroutineScope {
                pending.forEach { admission ->
                    launch { watchPendingReply(context, admissions, admission, permits) }
                }
            }
        }
    }
}

private suspend fun persistPendingReplies(
    context: Context,
    admissions: DetachedReplyAdmissions,
) {
    try {
        val store = PendingReplyStore(HermesDatabase.get(context).notificationDeliveryDao())
        val persisted = mutableMapOf<ReplyAdmissionKey, String>()
        val lock = Mutex()

        suspend fun restore(selected: DataScope?) {
            val generation = AuthManager.authGenerationFlow.value
            val saved =
                AuthManager.getConnectionProfiles().mapNotNull { profile ->
                    val url = profile.baseUrl?.trimEnd('/')?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    DataScope(profile.id, url, AuthManager.DEFAULT_PROFILE_ID, generation)
                }
            val owners = (listOfNotNull(selected) + saved).distinct()
            val loaded = ArrayList<ReplyAdmission>()
            for (owner in owners) {
                val epoch = AuthManager.notificationEnrollment(owner) ?: continue
                for (entry in store.load(owner, epoch)) {
                    if (entry.expiresAtMs - System.currentTimeMillis() > PendingReplyStore.DEFAULT_TTL_MS) continue
                    val key = ReplyAdmissionKey(owner, entry.sessionId, entry.admissionId)
                    loaded += ReplyAdmission(key, entry.expiresAtMs)
                    persisted[key] = epoch
                }
            }
            admissions.restore(loaded)
        }

        suspend fun reconcile() {
            val pending = admissions.pending.value
            val currentKeys = pending.mapTo(mutableSetOf()) { it.key }
            for (removed in persisted.keys.toList() - currentKeys) {
                val epoch = persisted[removed] ?: continue
                NotificationDeliveryCoordinator.process.recordIfCurrent(removed.owner, epoch, { true }) {
                    store.remove(
                        removed.owner,
                        epoch,
                        removed.sessionId,
                        removed.admissionId,
                        admissions.isSettled(removed),
                    )
                }
                persisted.remove(removed)
            }
            for ((key, expiry) in pending) {
                if (key in persisted ||
                    key.owner.inMemoryAuthGeneration != AuthManager.authGenerationFlow.value
                ) {
                    continue
                }
                val epoch = AuthManager.notificationEnrollment(key.owner) ?: continue
                NotificationDeliveryCoordinator.process.recordIfCurrent(
                    key.owner,
                    epoch,
                    { key.owner.inMemoryAuthGeneration == AuthManager.authGenerationFlow.value },
                ) {
                    if (store.upsert(key.owner, epoch, key.sessionId, key.admissionId, expiry)) persisted[key] = epoch
                }
            }
        }

        coroutineScope {
            launch {
                AuthManager.dataScopeFlow.collect {
                    lock.withLock {
                        restore(it)
                        reconcile()
                    }
                }
            }
            admissions.pending.collect { lock.withLock { reconcile() } }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        android.util.Log.w("ReplyRecovery", "Persistence unavailable: " + e.javaClass.simpleName)
    }
}

private suspend fun watchPendingReply(
    context: Context,
    admissions: DetachedReplyAdmissions,
    admission: ReplyAdmission,
    permits: Semaphore,
) {
    val key = admission.key
    val enrollment = AuthManager.notificationEnrollment(key.owner) ?: return
    var delayMs = RECEIPT_INTERVAL_MS

    fun isSelected() = key.owner == AuthManager.currentDataScope()

    fun eligible() =
        admission.deadlineMs > System.currentTimeMillis() &&
            AuthManager.isNotifySessionCompletions() &&
            !ProfileLock.isLocked &&
            admissions.pending.value.any { it.key == key } &&
            AuthManager.authGenerationFlow.value == key.owner.inMemoryAuthGeneration &&
            AuthManager.notificationEnrollment(key.owner) == enrollment &&
            (isSelected() || key.owner.activeProfileId == AuthManager.DEFAULT_PROFILE_ID) &&
            LiveNotificationPostingBoundary.isChannelEnabled(context, ChatNotificationService.CHAT_CHANNEL_ID)

    // Give a normal live frame and an already visible reply the first opportunity to settle it.
    delay(if (isSelected()) SELECTED_RECEIPT_GRACE_MS else 0L)
    while (eligible()) {
        if (ChatNotificationService.isAppInForeground() || ChatNotificationService.activeServiceInstance != null) {
            val receipt =
                permits.withPermit {
                    when {
                        !eligible() -> null
                        isSelected() -> readSelectedReceipt(key)
                        else -> readDetachedReceipt(key.owner, key.sessionId, key.admissionId)
                    }
                }
            if (!eligible()) return
            if (receipt == null) {
                delayMs = (delayMs * 2).coerceAtMost(MAX_RECEIPT_BACKOFF_MS)
            } else {
                delayMs = RECEIPT_INTERVAL_MS
                if (receipt.status == "terminal") {
                    val failure = receipt.outcome == "failed"
                    val willAlert = receipt.outcome == "completed" || failure
                    if (!willAlert) {
                        admissions.claimDetached(key, false)
                        return
                    }
                    val scopeId = replyNotificationScopeId(key.owner)
                    val messageText =
                        context.getString(
                            if (failure) R.string.chat_reply_failed_title else R.string.notif_new_message,
                        )
                    val result =
                        NotificationDeliveryCoordinator.process.deliver(
                            context,
                            NotificationEvent(
                                key.owner,
                                enrollment,
                                replyCompletionSourceKey(key.sessionId, key.admissionId),
                                "reply",
                                key.sessionId,
                            ),
                            isEligible = ::eligible,
                        ) {
                            val decision =
                                SessionReplyCoalescer.process.evaluate(
                                    scopeId = scopeId,
                                    sessionId = key.sessionId,
                                    body = messageText,
                                    transport = ReplyAlertTransport.DETACHED,
                                    genericPlaceholders = genericReplyTexts(context),
                                )
                            if (decision == ReplyCoalesceDecision.SUPPRESS) {
                                false
                            } else {
                                postDetachedReply(
                                    context,
                                    key,
                                    enrollment,
                                    failure,
                                    silent = decision == ReplyCoalesceDecision.UPDATE_SILENT,
                                )
                            }
                        }
                    if (result == DeliveryResult.POSTED || result == DeliveryResult.ALREADY_OBSERVED) {
                        admissions.claimDetached(key, true)
                        return
                    }
                }
            }
        }
        // Periodic retry is best effort, and only while the already running app or service can read.
        delay(minOf(delayMs, (admission.deadlineMs - System.currentTimeMillis()).coerceAtLeast(1)))
    }
    if (System.currentTimeMillis() >= admission.deadlineMs) admissions.drop(key)
}

private const val SELECTED_RECEIPT_GRACE_MS = 5_000L

private suspend fun readSelectedReceipt(
    key: ReplyAdmissionKey,
): com.m57.hermescontrol.data.ws.contract.PromptReceiptResult? {
    if (!HermesWsClient.sessionAuthority ||
        HermesWsClient.connectionStatus.value != ConnectionStatus.CONNECTED
    ) {
        return null
    }
    return try {
        HermesWsClient
            .callOnSocket(
                RpcMethods.PROMPT_RECEIPT,
                PromptReceiptParams(key.sessionId, key.admissionId, includeResult = false),
                key.owner,
                HermesWsClient.connectionGeneration,
                timeoutMs = RECEIPT_INTERVAL_MS,
                suppressErrorEvent = true,
            ).takeIf {
                it.admissionId == key.admissionId && it.ref?.sessionId == key.sessionId &&
                    (it.ref.profileId ?: AuthManager.DEFAULT_PROFILE_ID) == key.owner.activeProfileId
            }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private fun postDetachedReply(
    context: Context,
    key: ReplyAdmissionKey,
    enrollment: String,
    failure: Boolean,
    silent: Boolean = false,
): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    val owner = key.owner
    ensureChatNotificationChannel(context, manager)
    val label =
        AuthManager
            .getConnectionProfiles()
            .firstOrNull { it.id == owner.connectionProfileId }
            ?.name
            ?.lineSequence()
            ?.firstOrNull()
            ?.take(80) ?: return false
    val target =
        NotificationDestination.Chat(
            NotificationGatewayTarget(owner.connectionProfileId, owner.baseUrl, owner.activeProfileId, enrollment),
            key.sessionId,
        )
    val contentIntent =
        PendingIntent.getActivity(
            context,
            0,
            target.toIntent(context),
            PendingIntent.FLAG_IMMUTABLE,
        )
    val scopeId = replyNotificationScopeId(owner)
    val messageText = context.getString(if (failure) R.string.chat_reply_failed_title else R.string.notif_new_message)
    val notification =
        NotificationPresenter
            .baseBuilder(
                context = context,
                channelId = NotificationChannels.CHAT,
                title = messageText,
                body = messageText,
                enrollment = enrollment,
                silent = silent,
            ).setSubText(label)
            .setContentIntent(contentIntent)
            .apply {
                NotificationPresenter.attachReplyReadDismissalExtras(
                    builder = this,
                    scopeId = scopeId,
                    sessionId = key.sessionId,
                    body = messageText,
                )
            }.build()
    return NotificationPresenter.postSharedSessionReply(
        context = context,
        scopeId = scopeId,
        sessionId = key.sessionId,
        notification = notification,
    )
}

internal fun ensureChatNotificationChannel(
    context: Context,
    manager: NotificationManager,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        manager.createNotificationChannel(
            NotificationChannel(
                ChatNotificationService.CHAT_CHANNEL_ID,
                context.getString(R.string.notif_channel_chat_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.notif_channel_chat_desc)
            },
        )
    }
}
