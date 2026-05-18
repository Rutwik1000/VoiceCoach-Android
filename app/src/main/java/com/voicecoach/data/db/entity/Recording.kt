package com.voicecoach.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "recordings")
data class Recording(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val filepath: String,
    val durationMs: Long,
    /** Unix epoch milliseconds (System.currentTimeMillis()) */
    val createdAt: Long,
    /** Unix epoch milliseconds; null until successfully synced */
    val syncedAt: Long? = null,
    val syncStatus: SyncStatus = SyncStatus.PENDING,
    val retryCount: Int = 0,
    val laptopSessionId: String? = null
)
