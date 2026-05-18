package com.voicecoach.data.repository

import com.voicecoach.data.db.dao.RecordingDao
import com.voicecoach.data.db.entity.Recording
import com.voicecoach.data.db.entity.SyncStatus
import kotlinx.coroutines.flow.Flow

class RecordingRepository(private val dao: RecordingDao) {

    suspend fun insert(recording: Recording): Long = dao.insert(recording)

    fun getByStatus(status: SyncStatus): Flow<List<Recording>> = dao.getByStatus(status)

    suspend fun markSynced(id: Long, syncedAt: Long, laptopSessionId: String) =
        dao.markSynced(id, syncedAt, laptopSessionId, SyncStatus.SYNCED)

    suspend fun markFailed(id: Long) = dao.markFailed(id, SyncStatus.FAILED)

    suspend fun deleteById(id: Long) = dao.deleteById(id)
}
