package com.voicecoach.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicecoach.data.db.dao.SessionDao
import com.voicecoach.data.db.entity.Session
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: SessionDao

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = db.sessionDao()
    }

    @After
    fun teardown() { db.close() }

    @Test
    fun `insert stores session and getAll returns it`() = runTest {
        val s = Session(recordingId = 1L, createdAt = 1000L, fillerCount = 3,
            modulationScore = 0.7f, wpm = 120f, recommendations = null, rawJson = null)
        dao.insert(s)
        val all = dao.getAll().first()
        assertEquals(1, all.size)
        assertEquals(3, all[0].fillerCount)
    }

    @Test
    fun `getAllSince returns only sessions after threshold`() = runTest {
        dao.insert(Session(recordingId = 1L, createdAt = 1000L, fillerCount = 1,
            modulationScore = null, wpm = null, recommendations = null, rawJson = null))
        dao.insert(Session(recordingId = 2L, createdAt = 5000L, fillerCount = 2,
            modulationScore = null, wpm = null, recommendations = null, rawJson = null))
        val recent = dao.getAllSince(2000L).first()
        assertEquals(1, recent.size)
        assertEquals(2L, recent[0].recordingId)
    }
}
