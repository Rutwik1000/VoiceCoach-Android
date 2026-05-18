package com.voicecoach.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.voicecoach.data.db.entity.Conversation

@Dao
interface ConversationDao {
    @Insert
    suspend fun insert(conversation: Conversation): Long

    @Query("UPDATE conversation SET status = :status, completedAt = :completedAt WHERE id = :id")
    suspend fun updateStatus(id: Long, status: String, completedAt: Long?)

    @Query("SELECT * FROM conversation WHERE id = :id")
    suspend fun getById(id: Long): Conversation?

    @Query("SELECT * FROM conversation WHERE status = 'in_progress'")
    suspend fun getInProgress(): List<Conversation>

    @Query("SELECT * FROM conversation WHERE status = 'completed' ORDER BY COALESCE(completedAt, startedAt) DESC")
    suspend fun getCompleted(): List<Conversation>

    @Query("SELECT * FROM conversation ORDER BY startedAt DESC")
    suspend fun getAll(): List<Conversation>

    @Query("UPDATE conversation SET status = 'completed', overviewText = :overviewText, completedAt = :completedAt WHERE id = :id")
    suspend fun setOverview(id: Long, overviewText: String, completedAt: Long)

    @Query("UPDATE conversation SET status = 'completed' WHERE status = 'in_progress' AND overviewText IS NOT NULL AND completedAt IS NOT NULL")
    suspend fun promoteFinishedInProgress(): Int

    @Query("UPDATE conversation SET status = 'abandoned', completedAt = :completedAt WHERE status = 'in_progress'")
    suspend fun abandonInProgress(completedAt: Long): Int

    @Query("DELETE FROM conversation WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM conversation WHERE status = 'completed'")
    suspend fun deleteAllCompleted()

    @Query("UPDATE conversation SET starterPrompt = :prompt WHERE id = :id")
    suspend fun updateStarterPrompt(id: Long, prompt: String)
}
