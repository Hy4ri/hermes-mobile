package com.m57.hermescontrol.data.model

import java.time.Instant
import java.time.OffsetDateTime

private const val LOW_QUOTA_PERCENT = 20
private const val CRITICAL_QUOTA_PERCENT = 10
private const val MODEL_SCOPE = "model"
private const val DISPLAY_PERSISTENT = "persistent"

/** What the provider header should surface: an active cooldown or a nearly spent subscription window. */
sealed interface ProviderUsageStatus {
    data class Limited(
        val resetsAt: Instant?,
    ) : ProviderUsageStatus

    data class LowQuota(
        val percentLeft: Int,
        val resetsAt: Instant?,
        val summaryLabel: String? = null,
        val persistent: Boolean = false,
        val criticalLeftPercent: Int = CRITICAL_QUOTA_PERCENT,
    ) : ProviderUsageStatus {
        val isCritical: Boolean get() = percentLeft <= criticalLeftPercent
    }

    /** Usage read failed or is not reported; shown only when the backend opts in via `show_unavailable`. */
    data class Unavailable(
        val summaryLabel: String? = null,
    ) : ProviderUsageStatus
}

/**
 * Provider-wide status for the header chip, or null when healthy.
 *
 * Model-scoped limits (`limit.scope == "models"`) and model-scoped windows are ignored here: they do not
 * make the whole provider unusable. A limit whose `resets_at` has already passed is stale and ignored.
 *
 * Thresholds and visibility follow the backend's declarative usage policy when present
 * (`warn_used_percent` / `danger_used_percent` are used-percent thresholds, `display_mode == "persistent"`
 * keeps the chip visible, `summary_label` replaces the computed text); the legacy 20%/10% left
 * thresholds remain the fallback for payloads without the policy fields.
 */
fun ModelProvider.usageStatus(now: Instant = Instant.now()): ProviderUsageStatus? {
    val activeLimit = limit?.takeIf { it.isProviderWide() }
    if (activeLimit != null) {
        val resetsAt = parseInstantOrNull(activeLimit.resets_at)
        if (resetsAt == null || resetsAt.isAfter(now)) return ProviderUsageStatus.Limited(resetsAt)
    }
    val usage = usage ?: return null
    if (usage.unavailable == true) {
        return if (usage.show_unavailable == true) {
            ProviderUsageStatus.Unavailable(usage.summary_label)
        } else {
            null
        }
    }
    val persistent = usage.display_mode == DISPLAY_PERSISTENT
    val tightest =
        usage
            .windows
            .orEmpty()
            .filter { it.used_percent != null && it.scope != MODEL_SCOPE }
            .filter { window -> parseInstantOrNull(window.resets_at)?.isAfter(now) != false }
            .minByOrNull { 100.0 - (it.used_percent ?: 0.0) }
    if (tightest == null) {
        return if (usage.summary_label != null) {
            ProviderUsageStatus.LowQuota(
                percentLeft = 100,
                resetsAt = null,
                summaryLabel = usage.summary_label,
                persistent = persistent,
                criticalLeftPercent = criticalLeftPercent(usage),
            )
        } else {
            null
        }
    }
    val left = (100.0 - (tightest.used_percent ?: 0.0)).coerceIn(0.0, 100.0)
    val percentLeft = Math.round(left).toInt()
    if (!persistent && percentLeft > warnLeftPercent(usage)) return null
    return ProviderUsageStatus.LowQuota(
        percentLeft = percentLeft,
        resetsAt = parseInstantOrNull(tightest.resets_at),
        summaryLabel = usage.summary_label,
        persistent = persistent,
        criticalLeftPercent = criticalLeftPercent(usage),
    )
}

private fun warnLeftPercent(usage: ProviderUsage): Int =
    usage.warn_used_percent?.let { Math.round(100.0 - it).toInt() } ?: LOW_QUOTA_PERCENT

private fun criticalLeftPercent(usage: ProviderUsage): Int =
    usage.danger_used_percent?.let { Math.round(100.0 - it).toInt() } ?: CRITICAL_QUOTA_PERCENT

private fun ProviderLimit.isProviderWide(): Boolean = scope != "models" || models.isNullOrEmpty()

internal fun parseInstantOrNull(value: String?): Instant? =
    value?.takeIf { it.isNotBlank() }?.let {
        runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull()
    }
