package com.signalbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SignalDao {
    @Query("SELECT * FROM signals ORDER BY CASE WHEN deadlineIso IS NULL THEN 1 ELSE 0 END, deadlineIso ASC")
    fun observeAll(): Flow<List<SignalEntity>>

    @Query("SELECT * FROM signals")
    suspend fun getAllOnce(): List<SignalEntity>

    @Query("SELECT * FROM signals WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SignalEntity?

    @Query("SELECT COUNT(*) FROM signals")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SignalEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<SignalEntity>)

    @Query("DELETE FROM signals WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM signals WHERE id LIKE 'demo-%'")
    suspend fun deleteDemoSignals(): Int

    @Query("SELECT id FROM signals WHERE id LIKE 'demo-%'")
    suspend fun getDemoSignalIds(): List<String>
}
