package com.voicecoach.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.voicecoach.data.db.entity.Session
import kotlinx.coroutines.flow.Flow

@Dao
interface SessionDao {
    @Insert
    suspend fun insert(session: Session): Long

    @Query("SELECT * FROM sessions ORDER BY createdAt DESC")
    fun getAll(): Flow<List<Session>>

    @Query("SELECT * FROM sessions WHERE createdAt >= :sinceMs ORDER BY createdAt DESC")
    fun getAllSince(sinceMs: Long): Flow<List<Session>>
}
