package com.voicecoach.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.voicecoach.data.db.dao.ConversationDao
import com.voicecoach.data.db.dao.ConversationTurnDao
import com.voicecoach.data.db.dao.RecordingDao
import com.voicecoach.data.db.dao.SessionDao
import com.voicecoach.data.db.dao.SpeechReportDao
import com.voicecoach.data.db.entity.Conversation
import com.voicecoach.data.db.entity.ConversationTurn
import com.voicecoach.data.db.entity.Recording
import com.voicecoach.data.db.entity.Session
import com.voicecoach.data.db.entity.SpeechReport
import com.voicecoach.data.db.entity.SyncStatus

// v4: added SpeechReport.sentencesJson for CoachTalk transcript timestamps.
@Database(
    entities = [
        Recording::class,
        Session::class,
        Conversation::class,
        ConversationTurn::class,
        SpeechReport::class,
    ],
    version = 4,
    exportSchema = false,
)
@TypeConverters(AppDatabase.Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun recordingDao(): RecordingDao
    abstract fun sessionDao(): SessionDao
    abstract fun conversationDao(): ConversationDao
    abstract fun conversationTurnDao(): ConversationTurnDao
    abstract fun speechReportDao(): SpeechReportDao

    class Converters {
        @TypeConverter
        fun fromSyncStatus(value: SyncStatus): String = value.name

        @TypeConverter
        fun toSyncStatus(value: String): SyncStatus = SyncStatus.valueOf(value)
    }

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE speech_report ADD COLUMN sentencesJson TEXT")
            }
        }

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "voicecoach.db"
                )
                    .addMigrations(MIGRATION_3_4)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
