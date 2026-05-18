package com.voicecoach.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.voicecoach.data.db.entity.Recording
import com.voicecoach.data.db.entity.SyncStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface RecordingDao {

    @Insert
    suspend fun insert(recording: Recording): Long

    @Query("SELECT * FROM recordings WHERE syncStatus = :status ORDER BY createdAt ASC")
    fun getByStatus(status: SyncStatus): Flow<List<Recording>>

    @Query("UPDATE recordings SET syncStatus = :status, syncedAt = :syncedAt, laptopSessionId = :laptopSessionId WHERE id = :id")
    suspend fun markSynced(id: Long, syncedAt: Long, laptopSessionId: String, status: SyncStatus)

    @Query("UPDATE recordings SET syncStatus = :status, retryCount = retryCount + 1 WHERE id = :id")
    suspend fun markFailed(id: Long, status: SyncStatus)

    @Query("DELETE FROM recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
