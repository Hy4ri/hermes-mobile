package com.m57.hermescontrol.data.local

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Upsert

@Dao
interface NotificationDeliveryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(event: NotificationDeliveryEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(events: List<NotificationDeliveryEntity>): List<Long>

    @Query(
        "SELECT * FROM notification_deliveries " +
            "WHERE scope_key = :scopeKey AND epoch = :epoch AND source_key = :sourceKey",
    )
    suspend fun getDelivery(
        scopeKey: String,
        epoch: String,
        sourceKey: String,
    ): NotificationDeliveryEntity?

    @Query(
        "SELECT * FROM notification_deliveries " +
            "WHERE scope_key = :scopeKey AND epoch = :epoch AND state = :state " +
            "ORDER BY observed_at ASC, source_key ASC",
    )
    suspend fun getDeliveriesByState(
        scopeKey: String,
        epoch: String,
        state: String,
    ): List<NotificationDeliveryEntity>

    @Query(
        "UPDATE notification_deliveries SET state = :newState " +
            "WHERE scope_key = :scopeKey AND epoch = :epoch AND source_key = :sourceKey " +
            "AND state = :expectedPreviousState",
    )
    suspend fun transitionState(
        scopeKey: String,
        epoch: String,
        sourceKey: String,
        expectedPreviousState: String,
        newState: String,
    ): Int

    @Query(
        "SELECT * FROM notification_checkpoints " +
            "WHERE scope_key = :scopeKey AND epoch = :epoch AND stream_key = :streamKey",
    )
    suspend fun getCheckpoint(
        scopeKey: String,
        epoch: String,
        streamKey: String,
    ): NotificationCheckpointEntity?

    @Upsert
    suspend fun upsertCheckpoint(checkpoint: NotificationCheckpointEntity)

    @Transaction
    suspend fun recordEventAndCheckpoint(
        event: NotificationDeliveryEntity,
        checkpoint: NotificationCheckpointEntity,
    ): Long = recordEventsAndCheckpoint(listOf(event), checkpoint).single()

    @Transaction
    suspend fun recordEventsAndCheckpoint(
        events: List<NotificationDeliveryEntity>,
        checkpoint: NotificationCheckpointEntity,
    ): List<Long> {
        require(events.all { it.scopeKey == checkpoint.scopeKey && it.epoch == checkpoint.epoch })
        val inserted = if (events.isEmpty()) emptyList() else insertAllIgnore(events)
        upsertCheckpoint(checkpoint)
        return inserted
    }

    @Query("DELETE FROM notification_deliveries WHERE scope_key = :scopeKey")
    suspend fun purgeDeliveriesForScope(scopeKey: String): Int

    @Query("DELETE FROM notification_checkpoints WHERE scope_key = :scopeKey")
    suspend fun purgeCheckpointsForScope(scopeKey: String): Int

    @Transaction
    suspend fun purgeScope(scopeKey: String): Int =
        purgeDeliveriesForScope(scopeKey) + purgeCheckpointsForScope(scopeKey)

    @Query("DELETE FROM notification_deliveries WHERE scope_key = :scopeKey AND epoch = :epoch")
    suspend fun purgeDeliveriesForEpoch(
        scopeKey: String,
        epoch: String,
    ): Int

    @Query("DELETE FROM notification_checkpoints WHERE scope_key = :scopeKey AND epoch = :epoch")
    suspend fun purgeCheckpointsForEpoch(
        scopeKey: String,
        epoch: String,
    ): Int

    @Transaction
    suspend fun purgeEpoch(
        scopeKey: String,
        epoch: String,
    ): Int = purgeDeliveriesForEpoch(scopeKey, epoch) + purgeCheckpointsForEpoch(scopeKey, epoch)

    @Query("DELETE FROM notification_deliveries WHERE epoch = :epoch")
    suspend fun purgeDeliveriesForEnrollment(epoch: String): Int

    @Query("DELETE FROM notification_checkpoints WHERE epoch = :epoch")
    suspend fun purgeCheckpointsForEnrollment(epoch: String): Int

    @Transaction
    suspend fun purgeEnrollment(epoch: String) {
        purgeDeliveriesForEnrollment(epoch)
        purgeCheckpointsForEnrollment(epoch)
    }

    @Query(
        "DELETE FROM notification_deliveries " +
            "WHERE scope_key = :scopeKey AND epoch = :epoch " +
            "AND state IN (:terminalStates) AND observed_at < :olderThanObservedAt",
    )
    suspend fun pruneTerminalDeliveriesBefore(
        scopeKey: String,
        epoch: String,
        terminalStates: List<String>,
        olderThanObservedAt: Long,
    ): Int

    @Query(
        "DELETE FROM notification_deliveries " +
            "WHERE state IN (:terminalStates) AND observed_at < :olderThanObservedAt",
    )
    suspend fun pruneAllTerminalDeliveriesBefore(
        terminalStates: List<String>,
        olderThanObservedAt: Long,
    ): Int
}
