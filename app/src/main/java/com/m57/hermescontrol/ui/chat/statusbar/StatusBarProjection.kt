package com.m57.hermescontrol.ui.chat.statusbar

import com.m57.hermescontrol.data.model.AccountUsageResponse
import com.m57.hermescontrol.data.model.UsageSnapshotResponse
import com.m57.hermescontrol.data.ws.ConnectionStatus
import com.m57.hermescontrol.ui.chat.components.accountBalanceUsd
import com.m57.hermescontrol.ui.chat.components.formatTokens
import com.m57.hermescontrol.ui.chat.components.providerUsageChipText
import java.util.Locale
import kotlin.math.roundToInt

/** Remaining credits below this make the spend chip render as a warning. */
private const val LOW_BALANCE_USD = 1.0

/**
 * Pure projection from chat state to the status-bar chip set — no Compose,
 * no Android types, fully unit-testable.
 *
 * Rules (status-bar brief):
 *  - Chips are emitted in [StatusBarChipKind] priority order; the renderer
 *    drops from the END of the list as width runs out, so connection and
 *    model never drop before context, and spend drops last.
 *  - A chip with no data is omitted, and the reason is reported through
 *    [StatusBarProjection.diagnostics] so the caller can `Log.d` it — the
 *    bar must never render silence without a trace.
 *  - The wire-shaped case (provider present, `costUsd == null`) is a
 *    supported degraded readout, not a failure: the gateway's `session.usage`
 *    frames carry no `cost_usd`, so spend arrives only via the session-detail
 *    REST call and can legitimately stay null.
 */
data class StatusBarProjection(
    val chips: List<StatusBarChip>,
    /** Chip id → why it was omitted. Empty when every chip has data. */
    val diagnostics: Map<String, String>,
) {
    /** True when the bar is on but nothing could be rendered — distinguishable from "off". */
    val isEmpty: Boolean get() = chips.isEmpty()
}

@Suppress("LongParameterList")
fun projectStatusBarChips(
    connectionStatus: ConnectionStatus,
    currentSessionModel: String?,
    sessionUsage: UsageSnapshotResponse?,
    accountUsage: AccountUsageResponse?,
    usedContextTokens: Long?,
    fullContextTokens: Long?,
    latestTps: Double?,
    onModelTap: (() -> Unit)? = null,
    /**
     * Chips this bar renders. Defaults to all of them; the chat screen shows
     * only throughput, cache and spend while the composer keeps the model
     * pill and the context meter (the pre-bar layout).
     */
    enabledChipIds: Set<String> = StatusBarChipKind.entries.map { it.id }.toSet(),
): StatusBarProjection {
    val chips = mutableListOf<StatusBarChip>()
    val diagnostics = mutableMapOf<String, String>()

    // ── Connection (never drops) ─────────────────────────────────────────
    // Online renders as a bare dot (the renderer draws it); only non-online
    // states carry a word so a red dot is never ambiguous.
    run {
        val label = if (connectionStatus == ConnectionStatus.CONNECTED) "" else connectionLabel(connectionStatus)
        chips +=
            StatusBarChip(
                id = StatusBarChipKind.CONNECTION.id,
                text = label,
                contentDescription = "Connection: ${connectionLabel(connectionStatus)}",
            )
    }

    // ── Model (never drops; degrades to a placeholder, never silence) ───
    // The model chip is the bar's one tappable chip: it replaces the
    // composer's model pill, so it inherits that pill's open-model-picker.
    run {
        val model = currentSessionModel?.trim()?.takeIf { it.isNotEmpty() }
        if (model == null) {
            diagnostics[StatusBarChipKind.MODEL.id] = "no model reported yet"
            chips +=
                StatusBarChip(
                    id = StatusBarChipKind.MODEL.id,
                    text = "—",
                    contentDescription = "Model: unknown",
                    onClick = onModelTap,
                )
        } else {
            val short = model.substringAfterLast('/')
            chips +=
                StatusBarChip(
                    id = StatusBarChipKind.MODEL.id,
                    text = short,
                    contentDescription = "Model: $model",
                    onClick = onModelTap,
                )
        }
    }

    // ── Context ───────────────────────────────────────────────────────────
    run {
        val full = fullContextTokens?.takeIf { it > 0L }
        val used = usedContextTokens?.takeIf { it >= 0L }
        if (full == null) {
            diagnostics[StatusBarChipKind.CONTEXT.id] = "context window unknown (no context_breakdown yet)"
        } else if (used == null) {
            // Half the readout is still a readout: show the window we know.
            chips +=
                StatusBarChip(
                    id = StatusBarChipKind.CONTEXT.id,
                    text = "—/${formatTokens(full)}",
                    contentDescription = "Context: unknown of ${formatTokens(full)}",
                )
        } else {
            val pct = ((used.toDouble() / full.toDouble()) * 100).roundToInt().coerceIn(0, 100)
            chips +=
                StatusBarChip(
                    id = StatusBarChipKind.CONTEXT.id,
                    text = "${formatTokens(used)}/${formatTokens(full)} · $pct%",
                    contentDescription = "Context: ${formatTokens(used)} of ${formatTokens(full)} tokens, $pct percent",
                )
        }
    }

    // ── Throughput ────────────────────────────────────────────────────────
    run {
        val tps = latestTps?.takeIf { it.isFinite() && it > 0.0 }
        if (tps == null) {
            diagnostics[StatusBarChipKind.TPS.id] = "no throughput sample yet"
        } else {
            val rounded = tps.roundToInt()
            chips +=
                StatusBarChip(
                    id = StatusBarChipKind.TPS.id,
                    text = "$rounded tok/s",
                    contentDescription = "Throughput: $rounded tokens per second",
                )
        }
    }

    // ── Cache hit ─────────────────────────────────────────────────────────
    run {
        val hit = sessionUsage?.cacheHitPercent?.takeIf { it in 0..100 }
        if (hit == null) {
            diagnostics[StatusBarChipKind.CACHE.id] = "no cache hit ratio yet"
        } else {
            chips +=
                StatusBarChip(
                    id = StatusBarChipKind.CACHE.id,
                    text = "cache $hit%",
                    contentDescription = "Cache hit: $hit percent",
                )
        }
    }

    // ── Spend / credits (drops first) ────────────────────────────────────
    run {
        val providerText = providerUsageChipText(accountUsage, sessionUsage, showLabel = false)
        val sessionCost =
            sessionUsage?.costUsd?.takeIf {
                it.isFinite() && it >= 0.0 && !sessionUsage.costStatus.equals("unknown", ignoreCase = true)
            }
        val balanceUsd = accountBalanceUsd(accountUsage)
        val balanceText = balanceUsd?.let { formatBalanceDollars(it) }
        when {
            // A known balance is always shown: a new chat reads $0 / $6.12
            // (Dipesh's rule — 0 means nothing spent yet, and the balance
            // delta becomes the usage as turns complete). Zero is rendered
            // bare so the chip stays as short as possible.
            balanceText != null -> {
                val costText =
                    when {
                        sessionCost != null -> {
                            formatSpendCost(sessionCost)
                        }

                        sessionUsage?.costUsd == null -> {
                            // New chat: no cost has been reported, so zero spent.
                            "$0"
                        }

                        else -> {
                            // A cost exists but its status is unknown — do not
                            // claim a number we cannot vouch for.
                            null
                        }
                    }
                val text = if (costText != null) "$costText / $balanceText" else balanceText
                val describedCost = costText ?: "unknown"
                chips +=
                    StatusBarChip(
                        id = StatusBarChipKind.SPEND.id,
                        text = text,
                        contentDescription = "Session spend: $describedCost of $balanceText credits remaining",
                        warning = balanceUsd != null && balanceUsd < LOW_BALANCE_USD,
                    )
            }

            providerText != null -> {
                chips +=
                    StatusBarChip(
                        id = StatusBarChipKind.SPEND.id,
                        text = providerText,
                        contentDescription = providerText,
                    )
            }

            sessionCost != null -> {
                // Degraded readout: we know what this session cost but the
                // provider route reports no account block (custom/self-hosted).
                val dollars = formatSessionDollars(sessionCost)
                chips +=
                    StatusBarChip(
                        id = StatusBarChipKind.SPEND.id,
                        text = dollars,
                        contentDescription = "Session spend: $dollars",
                    )
            }

            else -> {
                diagnostics[StatusBarChipKind.SPEND.id] =
                    "no provider account block and no session cost (custom route or fetch pending)"
            }
        }
    }

    return StatusBarProjection(
        chips = chips.filter { it.id in enabledChipIds },
        diagnostics = diagnostics.filterKeys { it in enabledChipIds },
    )
}

/** `0` → `$0` (a new chat), else `$0.0031` / `$0.25` — stripped for the bar. */
private fun formatSpendCost(amount: Double): String =
    if (amount == 0.0) {
        "$0"
    } else {
        formatSessionDollars(amount)
    }

private fun formatSessionDollars(amount: Double): String =
    if (amount < 1.0) {
        String.format(Locale.US, "$%.4f", amount)
    } else {
        String.format(Locale.US, "$%.2f", amount)
    }

private fun formatBalanceDollars(amount: Double): String = String.format(Locale.US, "$%.2f", amount)

private fun connectionLabel(status: ConnectionStatus): String =
    when (status) {
        ConnectionStatus.CONNECTED -> "online"
        ConnectionStatus.CONNECTING -> "connecting"
        ConnectionStatus.RECONNECTING -> "reconnecting"
        ConnectionStatus.DISCONNECTED -> "offline"
        ConnectionStatus.NO_NETWORK -> "no network"
        ConnectionStatus.AUTH_EXPIRED -> "auth expired"
    }
