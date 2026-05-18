package com.voicecoach.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val recordingId: Long,
    /** Unix epoch milliseconds (System.currentTimeMillis()) */
    val createdAt: Long,
    val fillerCount: Int?,
    val modulationScore: Float?,
    val wpm: Float?,
    val recommendations: String?,
    val rawJson: String?
)
