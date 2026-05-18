package com.voicecoach.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conversation")
data class Conversation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Unix epoch milliseconds (System.currentTimeMillis()) */
    val startedAt: Long,
    /** Null until the conversation reaches a terminal status. */
    val completedAt: Long?,
    /** The starter prompt that was shown for turn 0. */
    val starterPrompt: String,
    /** "in_progress" | "completed" | "abandoned" */
    val status: String,
    /** JSON-encoded FinalOverview (4 fields). Null until the final-overview Gemma call completes. */
    val overviewText: String? = null,
)
