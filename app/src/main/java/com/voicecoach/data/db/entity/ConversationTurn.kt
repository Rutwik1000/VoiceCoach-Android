package com.voicecoach.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversation_turn",
    foreignKeys = [
        ForeignKey(
            entity = Conversation::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("conversationId")],
)
data class ConversationTurn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    /** 0-based turn index within the conversation. MVP caps at 2 (3 turns). */
    val turnIndex: Int,
    /** Turn 0: starter from question bank. Turn N>0: Gemma counter-question. */
    val questionAsked: String,
    val transcript: String,
    /** Unix epoch milliseconds. */
    val createdAt: Long,
    /** FK into speech_report — null until the coaching report completes. */
    val reportId: Long?,
)
