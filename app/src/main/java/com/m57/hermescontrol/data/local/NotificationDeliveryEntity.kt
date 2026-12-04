package com.m57.hermescontrol.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.Index

/**
 * Durable, payload-free ledger entry for mobile notification arbitration and replay.
 *
 * Partitioned by caller-provided immutable [scopeKey] and persisted per-connection
 * enrollment [epoch]. Uniquely identified by `(scopeKey, epoch, sourceKey)`.
 * Contains no notification previews, credentials, or approval payloads.
 */
@Entity(
    tableName = "notification_deliveries",
    primaryKeys = ["scope_key", "epoch", "source_key"],
    indices = [
        Index(value = ["scope_key", "epoch", "state", "observed_at"]),
    ],
)
data class NotificationDeliveryEntity(
    @ColumnInfo(name = "scope_key")
    val scopeKey: String,
    @ColumnInfo(name = "epoch")
    val epoch: String,
    @ColumnInfo(name = "source_key")
    val sourceKey: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "destination_key")
    val destinationKey: String,
    @ColumnInfo(name = "observed_at")
    val observedAt: Long,
    @ColumnInfo(name = "state")
    val state: String,
)

/**
 * Valid lifecycle states for [NotificationDeliveryEntity].
 *
 * Transitions: `PENDING -> CLAIMED -> POSTED` or deliberate `SUPPRESSED` / `AMBIGUOUS`.
 */
object NotificationDeliveryState {
    const val PENDING = "PENDING"
    const val CLAIMED = "CLAIMED"
    const val POSTED = "POSTED"
    const val SUPPRESSED = "SUPPRESSED"
    const val AMBIGUOUS = "AMBIGUOUS"
}

/**
 * Persisted replay/stream checkpoint partitioned by `(scopeKey, epoch, streamKey)`.
 *
 * Stores an opaque [cursor] and [updatedAt] timestamp without payload data.
 */
@Entity(
    tableName = "notification_checkpoints",
    primaryKeys = ["scope_key", "epoch", "stream_key"],
)
data class NotificationCheckpointEntity(
    @ColumnInfo(name = "scope_key")
    val scopeKey: String,
    @ColumnInfo(name = "epoch")
    val epoch: String,
    @ColumnInfo(name = "stream_key")
    val streamKey: String,
    @ColumnInfo(name = "cursor")
    val cursor: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
