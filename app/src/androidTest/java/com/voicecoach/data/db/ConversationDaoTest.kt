package com.voicecoach.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.voicecoach.data.db.entity.Conversation
import com.voicecoach.data.db.entity.ConversationTurn
import com.voicecoach.data.db.entity.SpeechReport
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ConversationDaoTest {
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun teardown() { db.close() }

    @Test
    fun `insert conversation and three turns with cascading reports`() = runTest {
        val conv = Conversation(
            startedAt = 100L,
            completedAt = null,
            starterPrompt = "Tell me about a recent project.",
            status = "in_progress",
        )
        val convId = db.conversationDao().insert(conv)
        assertNotNull(db.conversationDao().getById(convId))

        val turnIds = (0..2).map { idx ->
            db.conversationTurnDao().insert(
                ConversationTurn(
                    conversationId = convId,
                    turnIndex = idx,
                    questionAsked = "Q$idx",
                    transcript = "A$idx",
                    createdAt = 200L + idx,
                    reportId = null,
                )
            )
        }
        val turns = db.conversationTurnDao().getForConversation(convId)
        assertEquals(3, turns.size)
        assertEquals(0, turns[0].turnIndex)
        assertEquals(2, turns[2].turnIndex)

        val reportId = db.speechReportDao().insert(
            SpeechReport(
                turnId = turnIds[0],
                scoresJson = "{}",
                scoreReasonsJson = "{}",
                scoreConfidencesJson = "{}",
                transcript = "A0",
                observations = "obs",
                recommendation = "rec",
                exercise = "ex",
                priorityDimension = "fluency",
                rawGemmaJson = "{}",
                processingMs = 1234L,
                createdAt = 500L,
            )
        )
        db.conversationTurnDao().attachReport(turnIds[0], reportId)
        val turn0 = db.conversationTurnDao().getById(turnIds[0])
        assertEquals(reportId, turn0?.reportId)
    }

    @Test
    fun `updateStatus marks in_progress sweep`() = runTest {
        val id = db.conversationDao().insert(
            Conversation(startedAt = 1L, completedAt = null, starterPrompt = "x", status = "in_progress"),
        )
        assertEquals(1, db.conversationDao().getInProgress().size)
        db.conversationDao().updateStatus(id, "abandoned", completedAt = 50L)
        assertEquals(0, db.conversationDao().getInProgress().size)
        assertEquals("abandoned", db.conversationDao().getById(id)?.status)
    }

    @Test
    fun `getCompleted returns only completed conversations newest first`() = runTest {
        db.conversationDao().insert(
            Conversation(startedAt = 1L, completedAt = 10L, starterPrompt = "old", status = "completed"),
        )
        val newest = db.conversationDao().insert(
            Conversation(startedAt = 2L, completedAt = 30L, starterPrompt = "new", status = "completed"),
        )
        db.conversationDao().insert(
            Conversation(startedAt = 3L, completedAt = null, starterPrompt = "active", status = "in_progress"),
        )

        val completed = db.conversationDao().getCompleted()

        assertEquals(2, completed.size)
        assertEquals(newest, completed.first().id)
        assertEquals("completed", completed.first().status)
    }

    @Test
    fun `setOverview marks conversation completed for history`() = runTest {
        val id = db.conversationDao().insert(
            Conversation(startedAt = 1L, completedAt = null, starterPrompt = "x", status = "in_progress"),
        )

        db.conversationDao().setOverview(id, """{"overall_takeaway":"done"}""", completedAt = 50L)

        val row = db.conversationDao().getById(id)
        assertEquals("completed", row?.status)
        assertEquals(50L, row?.completedAt)
        assertNotNull(row?.overviewText)
        assertEquals(id, db.conversationDao().getCompleted().single().id)
    }

    @Test
    fun `startup recovery promotes finished rows before abandoning unfinished rows`() = runTest {
        val finished = db.conversationDao().insert(
            Conversation(
                startedAt = 1L,
                completedAt = 10L,
                starterPrompt = "finished",
                status = "in_progress",
                overviewText = """{"overall_takeaway":"done"}""",
            ),
        )
        val unfinished = db.conversationDao().insert(
            Conversation(startedAt = 2L, completedAt = null, starterPrompt = "unfinished", status = "in_progress"),
        )

        assertEquals(1, db.conversationDao().promoteFinishedInProgress())
        assertEquals(1, db.conversationDao().abandonInProgress(completedAt = 99L))

        assertEquals("completed", db.conversationDao().getById(finished)?.status)
        assertEquals("abandoned", db.conversationDao().getById(unfinished)?.status)
        assertEquals(listOf(finished), db.conversationDao().getCompleted().map { it.id })
    }

    @Test
    fun `deleteAllCompleted removes completed conversations and cascades reports`() = runTest {
        val completedId = db.conversationDao().insert(
            Conversation(startedAt = 1L, completedAt = 10L, starterPrompt = "done", status = "completed"),
        )
        val activeId = db.conversationDao().insert(
            Conversation(startedAt = 2L, completedAt = null, starterPrompt = "active", status = "in_progress"),
        )
        val completedTurnId = db.conversationTurnDao().insert(
            ConversationTurn(
                conversationId = completedId,
                turnIndex = 0,
                questionAsked = "q",
                transcript = "a",
                createdAt = 2L,
                reportId = null,
            )
        )
        val activeTurnId = db.conversationTurnDao().insert(
            ConversationTurn(
                conversationId = activeId,
                turnIndex = 0,
                questionAsked = "q2",
                transcript = "a2",
                createdAt = 3L,
                reportId = null,
            )
        )
        val completedReportId = db.speechReportDao().insert(
            SpeechReport(
                turnId = completedTurnId,
                scoresJson = """{"fluency":4}""",
                scoreReasonsJson = "{}",
                scoreConfidencesJson = "{}",
                transcript = "a",
                observations = "",
                recommendation = "",
                exercise = "",
                priorityDimension = "fluency",
                rawGemmaJson = "{}",
                processingMs = 0L,
                createdAt = 4L,
            )
        )
        val activeReportId = db.speechReportDao().insert(
            SpeechReport(
                turnId = activeTurnId,
                scoresJson = """{"fluency":5}""",
                scoreReasonsJson = "{}",
                scoreConfidencesJson = "{}",
                transcript = "a2",
                observations = "",
                recommendation = "",
                exercise = "",
                priorityDimension = "fluency",
                rawGemmaJson = "{}",
                processingMs = 0L,
                createdAt = 5L,
            )
        )

        db.conversationDao().deleteAllCompleted()

        assertNull(db.conversationDao().getById(completedId))
        assertNull(db.conversationTurnDao().getById(completedTurnId))
        assertNull(db.speechReportDao().getById(completedReportId))
        assertNotNull(db.conversationDao().getById(activeId))
        assertNotNull(db.speechReportDao().getById(activeReportId))
    }

    @Test
    fun `deleting conversation cascades to turns and reports`() = runTest {
        val convId = db.conversationDao().insert(
            Conversation(startedAt = 1L, completedAt = null, starterPrompt = "x", status = "in_progress"),
        )
        val turnId = db.conversationTurnDao().insert(
            ConversationTurn(
                conversationId = convId,
                turnIndex = 0,
                questionAsked = "q",
                transcript = "a",
                createdAt = 2L,
                reportId = null,
            )
        )
        val reportId = db.speechReportDao().insert(
            SpeechReport(
                turnId = turnId,
                scoresJson = "{}",
                scoreReasonsJson = "{}",
                scoreConfidencesJson = "{}",
                transcript = "a",
                observations = "",
                recommendation = "",
                exercise = "",
                priorityDimension = "",
                rawGemmaJson = "{}",
                processingMs = 0L,
                createdAt = 3L,
            )
        )

        // Cascade test: deleting via raw query to verify FK CASCADE works.
        db.openHelper.writableDatabase.execSQL("DELETE FROM conversation WHERE id = $convId")

        assertNull(db.conversationTurnDao().getById(turnId))
        assertNull(db.speechReportDao().getById(reportId))
    }
}
