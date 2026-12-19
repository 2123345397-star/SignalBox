package com.signalbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingMergeDao {
    @Query("SELECT * FROM pending_merges ORDER BY createdAtIso DESC")
    fun observeAll(): Flow<List<PendingMergeEntity>>

    @Query("SELECT * FROM pending_merges WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PendingMergeEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingMergeEntity)

    @Query("DELETE FROM pending_merges WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM pending_merges WHERE existingSignalId = :signalId OR incomingSignalId = :signalId")
    suspend fun deleteByAnySignalId(signalId: String)

    @Query("DELETE FROM pending_merges WHERE existingSignalId = :existingSignalId AND decision = :decision")
    suspend fun deleteByExistingAndDecision(existingSignalId: String, decision: String)

    @Query("DELETE FROM pending_merges WHERE existingSignalId = :existingSignalId AND decision = :decision AND incomingFingerprint = :incomingFingerprint")
    suspend fun deleteByExistingAndFingerprint(
        existingSignalId: String,
        decision: String,
        incomingFingerprint: String
    )
}
