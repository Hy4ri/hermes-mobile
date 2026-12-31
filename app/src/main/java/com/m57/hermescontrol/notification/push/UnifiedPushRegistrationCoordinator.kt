package com.m57.hermescontrol.notification.push

import android.content.Context
import com.m57.hermescontrol.data.local.AuthManager
import com.m57.hermescontrol.data.local.DataScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.unifiedpush.android.connector.FailedReason
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks UnifiedPush registration attempts, bounded post-pair follow-up retries,
 * cooldowns, and distributor-reported [FailedReason] states per UnifiedPush instance.
 */
internal class UnifiedPushRegistrationCoordinator(
    internal var retryScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    internal var retryDelaysMs: List<Long> = DEFAULT_RETRY_DELAYS_MS,
) {
    private val pendingRegisterRetries = ConcurrentHashMap<String, Job>()
    private val lastRegisterAttemptMs = ConcurrentHashMap<String, Long>()
    private val failedRegistrationReasons = ConcurrentHashMap<String, FailedReason>()

    fun recordAttempt(
        instance: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        failedRegistrationReasons.remove(instance)
        lastRegisterAttemptMs[instance] = nowMs
    }

    fun recordFailure(
        instance: String,
        reason: FailedReason,
    ) {
        failedRegistrationReasons[instance] = reason
        if (isTerminalFailure(reason)) {
            cancelPendingRetry(instance)
            lastRegisterAttemptMs.remove(instance)
        }
    }

    fun clearFailure(instance: String) {
        failedRegistrationReasons.remove(instance)
    }

    fun cancelPendingRetry(instance: String) {
        pendingRegisterRetries.remove(instance)?.cancel()
    }

    fun clear(instance: String) {
        cancelPendingRetry(instance)
        lastRegisterAttemptMs.remove(instance)
        failedRegistrationReasons.remove(instance)
    }

    fun reset() {
        pendingRegisterRetries.values.forEach { it.cancel() }
        pendingRegisterRetries.clear()
        lastRegisterAttemptMs.clear()
        failedRegistrationReasons.clear()
    }

    fun lastFailureReason(instance: String): FailedReason? = failedRegistrationReasons[instance]

    fun failureMessageFor(
        instance: String,
        distributorName: String?,
    ): String? =
        when (failedRegistrationReasons[instance]) {
            FailedReason.ACTION_REQUIRED -> {
                val label = distributorName?.takeIf { it.isNotBlank() } ?: "your UnifiedPush distributor"
                "UnifiedPush registration requires action in $label (ensure UnifiedPush is enabled)."
            }

            FailedReason.VAPID_REQUIRED -> {
                "UnifiedPush distributor requires VAPID, which is not supported by this relay."
            }

            FailedReason.NETWORK -> {
                "UnifiedPush distributor reported a network error while registering. Tap Refresh to retry."
            }

            FailedReason.INTERNAL_ERROR -> {
                "UnifiedPush distributor reported an internal registration error. Tap Refresh to retry."
            }

            null -> {
                null
            }
        }

    fun retryMissing(
        context: Context,
        store: ConnectorPushStore,
        currentEnrollment: (DataScope) -> String? = AuthManager::notificationEnrollment,
        nowMs: () -> Long = System::currentTimeMillis,
        force: Boolean = false,
        allowTerminalRetry: Boolean = force,
        targetOwner: DataScope? = null,
        registerAction: (Context, String, String) -> Boolean,
    ): Int {
        val candidates =
            if (targetOwner != null) {
                listOfNotNull(store.get(targetOwner))
            } else {
                store.all()
            }
        val now = nowMs()
        val eligible =
            candidates.filter { enrollment ->
                isEligibleForMissingRetry(
                    enrollment = enrollment,
                    currentEnrollment = currentEnrollment,
                    now = now,
                    force = force,
                    allowTerminalRetry = allowTerminalRetry,
                )
            }
        var triggered = 0
        for (enrollment in eligible) {
            val instance = enrollment.unifiedPushInstance
            failedRegistrationReasons.remove(instance)
            if (registerAction(context, instance, enrollment.activeProfileId)) {
                lastRegisterAttemptMs[instance] = now
                triggered++
            }
        }
        return triggered
    }

    fun scheduleFollowUpRetry(
        context: Context,
        instance: String,
        profileName: String,
        storeOverride: ConnectorPushStore? = null,
        currentEnrollment: (DataScope) -> String? = AuthManager::notificationEnrollment,
        nowMs: () -> Long = System::currentTimeMillis,
        registerAction: (Context, String, String) -> Boolean,
    ): Job? {
        cancelPendingRetry(instance)
        val delays = retryDelaysMs
        if (delays.isEmpty()) return null
        val appContext = context.applicationContext ?: context
        lateinit var job: Job
        job =
            retryScope.launch(start = CoroutineStart.LAZY) {
                try {
                    runFollowUpRetryLoop(
                        appContext = appContext,
                        instance = instance,
                        profileName = profileName,
                        delays = delays,
                        storeOverride = storeOverride,
                        currentEnrollment = currentEnrollment,
                        nowMs = nowMs,
                        registerAction = registerAction,
                    )
                } finally {
                    pendingRegisterRetries.remove(instance, job)
                }
            }
        pendingRegisterRetries[instance] = job
        job.start()
        return job
    }

    private suspend fun runFollowUpRetryLoop(
        appContext: Context,
        instance: String,
        profileName: String,
        delays: List<Long>,
        storeOverride: ConnectorPushStore?,
        currentEnrollment: (DataScope) -> String?,
        nowMs: () -> Long,
        registerAction: (Context, String, String) -> Boolean,
    ) {
        for (delayMs in delays) {
            if (delayMs > 0L) delay(delayMs)
            val store = storeOverride ?: ConnectorPushStore.getInstance(appContext) ?: return
            val current = store.findByUnifiedPushInstance(instance) ?: return
            if (!shouldContinueFollowUp(current, currentEnrollment)) return
            failedRegistrationReasons.remove(instance)
            if (registerAction(appContext, instance, profileName)) {
                lastRegisterAttemptMs[instance] = nowMs()
            }
        }
    }

    private fun shouldContinueFollowUp(
        current: ConnectorPushEnrollment,
        currentEnrollment: (DataScope) -> String?,
    ): Boolean =
        current.unifiedPushEndpoint.isNullOrBlank() &&
            currentEnrollment(scopeOf(current)) == current.notificationEnrollment &&
            !isTerminalFailure(failedRegistrationReasons[current.unifiedPushInstance])

    private fun isEligibleForMissingRetry(
        enrollment: ConnectorPushEnrollment,
        currentEnrollment: (DataScope) -> String?,
        now: Long,
        force: Boolean,
        allowTerminalRetry: Boolean,
    ): Boolean {
        if (!enrollment.unifiedPushEndpoint.isNullOrBlank()) return false
        if (currentEnrollment(scopeOf(enrollment)) != enrollment.notificationEnrollment) return false
        val instance = enrollment.unifiedPushInstance
        if (!allowTerminalRetry && isTerminalFailure(failedRegistrationReasons[instance])) return false
        val lastAttempt = lastRegisterAttemptMs[instance]
        return force || lastAttempt == null || (now - lastAttempt) >= MIN_REREGISTER_COOLDOWN_MS
    }

    private fun isTerminalFailure(reason: FailedReason?): Boolean =
        reason == FailedReason.ACTION_REQUIRED || reason == FailedReason.VAPID_REQUIRED

    private fun scopeOf(enrollment: ConnectorPushEnrollment): DataScope =
        DataScope(
            connectionProfileId = enrollment.connectionProfileId,
            baseUrl = enrollment.baseUrl,
            activeProfileId = enrollment.activeProfileId,
        )

    companion object {
        internal const val MIN_REREGISTER_COOLDOWN_MS = 10_000L
        internal val DEFAULT_RETRY_DELAYS_MS: List<Long> = listOf(2_500L, 6_000L)
    }
}
