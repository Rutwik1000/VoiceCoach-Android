package com.voicecoach.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.voicecoach.data.db.entity.SpeechReport

@Dao
interface SpeechReportDao {
    @Insert
    suspend fun insert(report: SpeechReport): Long

    @Query("SELECT * FROM speech_report WHERE id = :id")
    suspend fun getById(id: Long): SpeechReport?

    @Query("SELECT * FROM speech_report WHERE turnId = :turnId")
    suspend fun getByTurnId(turnId: Long): SpeechReport?

    @Query("SELECT * FROM speech_report WHERE turnId IN (:turnIds)")
    suspend fun getForTurnIds(turnIds: List<Long>): List<SpeechReport>
}
