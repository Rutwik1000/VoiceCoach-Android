package com.voicecoach.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.voicecoach.data.db.entity.ConversationTurn

@Dao
interface ConversationTurnDao {
    @Insert
    suspend fun insert(turn: ConversationTurn): Long

    @Query("UPDATE conversation_turn SET reportId = :reportId WHERE id = :turnId")
    suspend fun attachReport(turnId: Long, reportId: Long)

    @Query("SELECT * FROM conversation_turn WHERE id = :id")
    suspend fun getById(id: Long): ConversationTurn?

    @Query("SELECT * FROM conversation_turn WHERE conversationId = :conversationId ORDER BY turnIndex ASC")
    suspend fun getForConversation(conversationId: Long): List<ConversationTurn>
}
