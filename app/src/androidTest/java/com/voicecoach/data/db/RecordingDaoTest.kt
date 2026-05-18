package com.voicecoach.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicecoach.data.db.dao.RecordingDao
import com.voicecoach.data.db.entity.Recording
import com.voicecoach.data.db.entity.SyncStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecordingDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: RecordingDao

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = db.recordingDao()
    }

    @After
    fun teardown() { db.close() }

    @Test
    fun `insert stores recording and getByStatus returns it`() = runTest {
        val r = Recording(filepath = "/data/chunk-1.wav", durationMs = 5000L, createdAt = 1000L)
        dao.insert(r)
        val pending = dao.getByStatus(SyncStatus.PENDING).first()
        assertEquals(1, pending.size)
        assertEquals("/data/chunk-1.wav", pending[0].filepath)
    }

    @Test
    fun `markSynced sets status to SYNCED and stores laptopSessionId`() = runTest {
        val id = dao.insert(Recording(filepath = "/data/chunk-2.wav", durationMs = 3000L, createdAt = 2000L))
        dao.markSynced(id, syncedAt = 3000L, laptopSessionId = "sess-abc", status = SyncStatus.SYNCED)
        val synced = dao.getByStatus(SyncStatus.SYNCED).first()
        assertEquals(1, synced.size)
        assertEquals("sess-abc", synced[0].laptopSessionId)
    }

    @Test
    fun `markFailed increments retryCount`() = runTest {
        val id = dao.insert(Recording(filepath = "/data/chunk-3.wav", durationMs = 2000L, createdAt = 3000L))
        dao.markFailed(id, status = SyncStatus.FAILED)
        val failed = dao.getByStatus(SyncStatus.FAILED).first()
        assertEquals(1, failed.size)
        assertEquals(1, failed[0].retryCount)
    }

    @Test
    fun `deleteById removes the correct row and leaves others`() = runTest {
        val id1 = dao.insert(Recording(filepath = "/data/a.wav", durationMs = 1000L, createdAt = 1L))
        val id2 = dao.insert(Recording(filepath = "/data/b.wav", durationMs = 1000L, createdAt = 2L))
        dao.deleteById(id1)
        val remaining = dao.getByStatus(SyncStatus.PENDING).first()
        assertEquals(1, remaining.size)
        assertEquals(id2, remaining[0].id)
    }
}
