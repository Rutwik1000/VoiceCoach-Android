package com.voicecoach.data.repository

import com.voicecoach.data.db.dao.SessionDao
import com.voicecoach.data.db.entity.Session
import kotlinx.coroutines.flow.Flow

class SessionRepository(private val dao: SessionDao) {

    suspend fun insert(session: Session): Long = dao.insert(session)

    fun getAll(): Flow<List<Session>> = dao.getAll()

    fun getAllSince(sinceMs: Long): Flow<List<Session>> = dao.getAllSince(sinceMs)
}
