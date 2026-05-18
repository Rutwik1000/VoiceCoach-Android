package com.voicecoach.data.db.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "speech_report",
    foreignKeys = [
        ForeignKey(
            entity = ConversationTurn::class,
            parentColumns = ["id"],
            childColumns = ["turnId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("turnId")],
)
data class SpeechReport(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val turnId: Long,
    /** JSON-encoded Map<String, Int>. */
    val scoresJson: String,
    /** JSON-encoded Map<String, String>. */
    val scoreReasonsJson: String,
    /** JSON-encoded Map<String, String>. */
    val scoreConfidencesJson: String,
    /** JSON-encoded List of transcript segments with text/startMs/endMs. */
    val sentencesJson: String? = null,
    val transcript: String,
    val observations: String,
    val recommendation: String,
    val exercise: String,
    val priorityDimension: String,
    val rawGemmaJson: String,
    val processingMs: Long,
    val createdAt: Long,
)
