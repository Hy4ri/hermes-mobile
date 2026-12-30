package com.m57.hermescontrol.notification

import com.m57.hermescontrol.data.model.CronJob
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * Pure, IO-free reducer for durable cron snapshot completion tracking.
 *
 * Caller responsibilities:
 * - Scope state per owner/profile/gateway (owner is omitted from reducer keys).
 * - Enforce notification permissions and user scope before displaying alerts.
 * - Persist and load [CronSnapshotState] via [CronSnapshotStateCodec] in a Room checkpoint.
 *
 * Bounded tracking tradeoff:
 * - State retains at most [DEFAULT_MAX_TRACKED_JOBS] (or caller-specified `maxTrackedJobs`)
 *   entries, evicting the oldest `lastRunAt` entries first. This prevents unbounded checkpoint
 *   growth and surprise alert floods from stale history, at the cost that an evicted job
 *   reappearing later with a new or unrecorded timestamp will be treated as newly observed.
 */
internal object CronSnapshotReducer {
    const val DEFAULT_MAX_TRACKED_JOBS: Int = 256

    /**
     * Reduces [priorState] with a successful [jobs] snapshot.
     *
     * - When [priorState] is `null`, all valid jobs are baselined silently (`alerts` is empty)
     *   and marked as already alerted so first-enable baselined runs never re-alert later.
     * - Out-of-order (`stamp < seen.lastRunAt`) and duplicate (`stamp == seen.lastRunAt` when
     *   already alerted) runs are ignored.
     * - A newly observed run (`priorState != null` and `stamp > seen.lastRunAt` or unseen job)
     *   whose outcome is initially pending/unknown can transition to a terminal outcome on a
     *   later snapshot with the same `stamp`, emitting at most one alert.
     * - Absent jobs are neither inferred nor alerted.
     */
    fun reduce(
        priorState: CronSnapshotState?,
        jobs: List<CronJob>,
        maxTrackedJobs: Int = DEFAULT_MAX_TRACKED_JOBS,
    ): CronSnapshotReduction {
        require(maxTrackedJobs > 0) { "maxTrackedJobs must be positive" }

        val isBaseline = priorState == null
        val watermark = priorState?.evictedAtOrBefore
        val nextJobs = priorState?.jobs?.toMutableMap() ?: mutableMapOf()
        val alerts = mutableListOf<CronRunAlert>()

        for (job in jobs) {
            val jobId = job.id.trim()
            if (jobId.isEmpty() || jobId == "unknown") continue

            val stamp = parseUtcInstant(job.last_run_at) ?: continue
            val outcome = classifyOutcome(job.lastRunStatus)
            val prior = nextJobs[jobId]

            if (prior == null && watermark != null && stamp <= watermark) {
                continue
            }

            if (prior != null && stamp < prior.lastRunAt) {
                continue
            }

            if (prior != null && stamp == prior.lastRunAt) {
                if (!prior.alerted && outcome is ParsedOutcome.Terminal) {
                    nextJobs[jobId] = prior.copy(outcome = outcome.value, alerted = true)
                    alerts +=
                        CronRunAlert(
                            jobId = jobId,
                            name = job.name.ifBlank { jobId },
                            outcome = outcome.value,
                            lastRunAt = stamp,
                        )
                }
                continue
            }

            // New run (either first-time job or stamp > prior.lastRunAt).
            if (isBaseline) {
                val terminal = (outcome as? ParsedOutcome.Terminal)?.value
                nextJobs[jobId] =
                    CronTrackedJob(
                        lastRunAt = stamp,
                        outcome = terminal,
                        alerted = true,
                    )
            } else {
                when (outcome) {
                    is ParsedOutcome.Terminal -> {
                        nextJobs[jobId] =
                            CronTrackedJob(
                                lastRunAt = stamp,
                                outcome = outcome.value,
                                alerted = true,
                            )
                        alerts +=
                            CronRunAlert(
                                jobId = jobId,
                                name = job.name.ifBlank { jobId },
                                outcome = outcome.value,
                                lastRunAt = stamp,
                            )
                    }

                    ParsedOutcome.Skipped -> {
                        nextJobs[jobId] =
                            CronTrackedJob(
                                lastRunAt = stamp,
                                outcome = null,
                                alerted = true,
                            )
                    }

                    ParsedOutcome.PendingOrUnknown -> {
                        nextJobs[jobId] =
                            CronTrackedJob(
                                lastRunAt = stamp,
                                outcome = null,
                                alerted = false,
                            )
                    }
                }
            }
        }

        val (bounded, nextWatermark) = enforceBound(nextJobs, maxTrackedJobs, watermark)
        return CronSnapshotReduction(
            state = CronSnapshotState(jobs = bounded, evictedAtOrBefore = nextWatermark),
            alerts = alerts,
        )
    }

    private fun enforceBound(
        jobs: Map<String, CronTrackedJob>,
        maxTrackedJobs: Int,
        priorWatermark: Instant?,
    ): Pair<Map<String, CronTrackedJob>, Instant?> {
        if (jobs.size <= maxTrackedJobs) return jobs.toMap() to priorWatermark
        val sorted =
            jobs.entries.sortedWith(
                compareByDescending<Map.Entry<String, CronTrackedJob>> { it.value.lastRunAt }
                    .thenBy { it.key },
            )
        val retained = sorted.take(maxTrackedJobs).associate { it.key to it.value }
        val maxEvicted = sorted.drop(maxTrackedJobs).maxOfOrNull { it.value.lastRunAt }
        val nextWatermark = listOfNotNull(priorWatermark, maxEvicted).maxOrNull()
        return retained to nextWatermark
    }

    private fun parseUtcInstant(value: String?): Instant? {
        val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            // The gateway stamps runs with a UTC offset. Instant.parse rejects those on older Android versions.
            OffsetDateTime.parse(raw).toInstant()
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun classifyOutcome(rawStatus: String?): ParsedOutcome =
        when (rawStatus?.trim()?.lowercase()) {
            "ok" -> ParsedOutcome.Terminal(CronRunOutcome.Completed)
            "error" -> ParsedOutcome.Terminal(CronRunOutcome.Failed)
            "delivery_failed" -> ParsedOutcome.Terminal(CronRunOutcome.DeliveryFailed)
            "no_change" -> ParsedOutcome.Skipped
            else -> ParsedOutcome.PendingOrUnknown
        }

    private sealed interface ParsedOutcome {
        data class Terminal(
            val value: CronRunOutcome,
        ) : ParsedOutcome

        data object Skipped : ParsedOutcome

        data object PendingOrUnknown : ParsedOutcome
    }
}

internal data class CronSnapshotState(
    val jobs: Map<String, CronTrackedJob> = emptyMap(),
    val evictedAtOrBefore: Instant? = null,
)

internal data class CronTrackedJob(
    val lastRunAt: Instant,
    val outcome: CronRunOutcome? = null,
    val alerted: Boolean = true,
)

internal data class CronSnapshotReduction(
    val state: CronSnapshotState,
    val alerts: List<CronRunAlert>,
)

/**
 * Compact, versioned JSON codec for persisting [CronSnapshotState] in a Room checkpoint.
 */
internal object CronSnapshotStateCodec {
    // Version 1 may lack runs skipped for their offset. Discarding it takes a new silent baseline instead of
    // announcing all of them at once, at the cost of runs finished since the last refresh.
    private const val CURRENT_VERSION = 2

    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun encode(state: CronSnapshotState): String {
        val dto =
            CronSnapshotCheckpointDto(
                v = CURRENT_VERSION,
                jobs =
                    state.jobs.mapValues { (_, entry) ->
                        CronTrackedJobDto(
                            at = entry.lastRunAt.toString(),
                            out = entry.outcome?.toWire(),
                            ack = entry.alerted,
                        )
                    },
                wm = state.evictedAtOrBefore?.toString(),
            )
        return json.encodeToString(dto)
    }

    fun decode(raw: String?): CronSnapshotState? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val dto =
            try {
                json.decodeFromString<CronSnapshotCheckpointDto>(text)
            } catch (_: Exception) {
                return null
            }
        if (dto.v != CURRENT_VERSION) return null
        val jobs =
            buildMap {
                for ((jobId, entry) in dto.jobs) {
                    val id = jobId.trim()
                    if (id.isEmpty() || id == "unknown") continue
                    val instant =
                        try {
                            Instant.parse(entry.at)
                        } catch (_: DateTimeParseException) {
                            continue
                        }
                    put(
                        id,
                        CronTrackedJob(
                            lastRunAt = instant,
                            outcome = entry.out?.toOutcome(),
                            alerted = entry.ack,
                        ),
                    )
                }
            }
        val watermark =
            dto.wm?.let {
                try {
                    Instant.parse(it)
                } catch (_: DateTimeParseException) {
                    null
                }
            }
        return CronSnapshotState(jobs = jobs, evictedAtOrBefore = watermark)
    }

    private fun CronRunOutcome.toWire(): String =
        when (this) {
            CronRunOutcome.Completed -> "ok"
            CronRunOutcome.Failed -> "err"
            CronRunOutcome.DeliveryFailed -> "deliv"
        }

    private fun String.toOutcome(): CronRunOutcome? =
        when (this) {
            "ok" -> CronRunOutcome.Completed
            "err" -> CronRunOutcome.Failed
            "deliv" -> CronRunOutcome.DeliveryFailed
            else -> null
        }
}

@Serializable
internal data class CronSnapshotCheckpointDto(
    val v: Int = 1,
    val jobs: Map<String, CronTrackedJobDto> = emptyMap(),
    val wm: String? = null,
)

@Serializable
internal data class CronTrackedJobDto(
    val at: String,
    val out: String? = null,
    val ack: Boolean = true,
)
