package com.yash.geminideck.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DjEventDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: DjEventEntity)

    @Query("SELECT * FROM dj_events ORDER BY timestampMs DESC LIMIT 25")
    fun observeRecentEvents(): Flow<List<DjEventEntity>>

    @Query("SELECT COUNT(*) FROM dj_events")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dj_events WHERE skippedEarly = 1")
    fun observeEarlySkipCount(): Flow<Int>

    @Query("SELECT AVG(ttsLatencyMs) FROM dj_events WHERE ttsLatencyMs > 0")
    fun observeAvgTtsLatency(): Flow<Double?>

    @Query("SELECT * FROM dj_events ORDER BY timestampMs DESC LIMIT 12")
    suspend fun getRecentSnapshot(): List<DjEventEntity>

    @Query("DELETE FROM dj_events")
    suspend fun clearAll()
}
