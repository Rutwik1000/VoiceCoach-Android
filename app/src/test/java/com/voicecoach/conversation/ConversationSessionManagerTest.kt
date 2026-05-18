package com.voicecoach.conversation

import com.voicecoach.data.db.dao.ConversationDao
import com.voicecoach.data.db.dao.ConversationTurnDao
import com.voicecoach.data.db.dao.SpeechReportDao
import com.voicecoach.data.db.entity.Conversation
import com.voicecoach.data.db.entity.ConversationTurn
import com.voicecoach.data.db.entity.SpeechReport
import com.voicecoach.pipeline.AudioProcessingDiagnostics
import com.voicecoach.pipeline.CapturedAudio
import com.voicecoach.pipeline.CoachingReport
import com.voicecoach.pipeline.SentenceResult
import com.voicecoach.pipeline.TranscriptionOutput
import com.voicecoach.pipeline.VadOutput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Integration-level tests for [ConversationSessionManager]. All collaborators are replaced with
 * hand-written fakes. Uses [runBlocking] + [Dispatchers.IO] so that [withTimeoutOrNull] in the
 * production code uses real time — avoiding the virtual-time race that fires the 60s timeout
 * prematurely when running under a [TestCoroutineScheduler].
 */
class ConversationSessionManagerTest {

    private val silentAudio = CapturedAudio(FloatArray(1600), 16_000)
    private val fakeVad = VadOutput(
        asrSamples = FloatArray(1600),
        segments = emptyList(),
        chunks = emptyList(),
        nativeSamples = FloatArray(1600),
        nativeSampleRate = 16_000,
        inputSampleRate = 16_000,
        inputSamples = 1600,
    )
    private val fakeTx = TranscriptionOutput(
        sentences = listOf(
            SentenceResult(
                index = 0,
                text = "I handled it by staying calm.",
                startMs = 100L,
                endMs = 1400L,
                pitchMean = 0f,
                pitchIqr = 0f,
                voicedFrameCount = 0,
                pitchFrameCount = 0,
                voicedFramePct = 0f,
                rms = 0f,
                energyFade = 0f,
                wpm = 120f,
                pauseBeforeMs = 0L,
            )
        ),
        transcript = "I handled it by staying calm.",
        fillers = emptyMap(),
        totalWords = 6,
        overallWpm = 120f,
        avgPauseMs = 200L,
        longPauseCount = 0,
        voicedFramePct = 80f,
    )
    private val fakeAudioDiag = AudioProcessingDiagnostics(
        inputSampleRate = 16_000,
        inputSamples = 1600,
        analysisSampleRate = 16_000,
        analysisSamples = 1600,
        asrSampleRate = 16_000,
        signalToNoiseDb = 20f,
    )
    private fun fakeCoachReport() = CoachingReport(
        sentences = fakeTx.sentences,
        transcript = fakeTx.transcript,
        fillers = emptyMap(),
        overallWpm = 120f,
        speechSegments = 1,
        gemmaJson = "{}",
        scores = mapOf("fluency" to 4, "volume" to 3, "rate" to 4, "continuity" to 5, "voice_quality" to 4, "vocal_variety" to 3),
        scoreReasons = mapOf("fluency" to "Good flow"),
        scoreConfidences = mapOf("fluency" to "high"),
        priorityDimension = "volume",
        observations = "Steady delivery.",
        exercise = "Breathe low.",
        recommendation = "Focus on volume.",
        avgPauseMs = 200L,
        longPauseCount = 0,
        speechRatio = 0.8f,
        voicedFramePct = 80f,
        volumeVariation = 0.1f,
        audioProcessing = fakeAudioDiag,
        processingMs = 1000L,
    )
    private val fakeOverview = FinalOverview(
        overallTakeaway = "Strong session overall.",
        priorityFocus = "fluency",
        trendNote = "Scores held steady.",
        nextStep = "Pause instead of fillers.",
    )

    // --- Fakes ---

    private inner class FakeConversationDao : ConversationDao {
        private val idGen = AtomicLong(1L)
        private val conversations = ConcurrentHashMap<Long, Conversation>()
        var overviewSet: String? = null

        override suspend fun insert(conversation: Conversation): Long {
            val id = idGen.getAndIncrement()
            conversations[id] = conversation.copy(id = id)
            return id
        }

        override suspend fun updateStatus(id: Long, status: String, completedAt: Long?) {
            conversations[id]?.let { conversations[id] = it.copy(status = status, completedAt = completedAt) }
        }

        override suspend fun getById(id: Long): Conversation? = conversations[id]
        override suspend fun getInProgress(): List<Conversation> =
            conversations.values.filter { it.status == "in_progress" }

        override suspend fun getCompleted(): List<Conversation> =
            conversations.values
                .filter { it.status == "completed" }
                .sortedByDescending { it.completedAt ?: it.startedAt }

        override suspend fun getAll(): List<Conversation> =
            conversations.values.sortedByDescending { it.startedAt }

        override suspend fun setOverview(id: Long, overviewText: String, completedAt: Long) {
            overviewSet = overviewText
            conversations[id]?.let {
                conversations[id] = it.copy(
                    status = "completed",
                    overviewText = overviewText,
                    completedAt = completedAt,
                )
            }
        }

        override suspend fun promoteFinishedInProgress(): Int {
            val ids = conversations.values
                .filter { it.status == "in_progress" && it.overviewText != null && it.completedAt != null }
                .map { it.id }
            ids.forEach { id -> conversations[id]?.let { conversations[id] = it.copy(status = "completed") } }
            return ids.size
        }

        override suspend fun abandonInProgress(completedAt: Long): Int {
            val ids = conversations.values.filter { it.status == "in_progress" }.map { it.id }
            ids.forEach { id -> conversations[id]?.let { conversations[id] = it.copy(status = "abandoned", completedAt = completedAt) } }
            return ids.size
        }

        override suspend fun deleteById(id: Long) {
            conversations.remove(id)
        }

        override suspend fun deleteAllCompleted() {
            conversations.values.filter { it.status == "completed" }.map { it.id }.forEach { conversations.remove(it) }
        }
    }

    private inner class FakeConversationTurnDao : ConversationTurnDao {
        private val idGen = AtomicLong(10L)

        override suspend fun insert(turn: ConversationTurn): Long = idGen.getAndIncrement()
        override suspend fun attachReport(turnId: Long, reportId: Long) {}
        override suspend fun getById(id: Long): ConversationTurn? = null
        override suspend fun getForConversation(conversationId: Long): List<ConversationTurn> = emptyList()
    }

    private inner class FakeSpeechReportDao : SpeechReportDao {
        private val idGen = AtomicLong(100L)
        private val byTurnId = ConcurrentHashMap<Long, SpeechReport>()

        override suspend fun insert(report: SpeechReport): Long {
            val id = idGen.getAndIncrement()
            byTurnId[report.turnId] = report.copy(id = id)
            return id
        }

        override suspend fun getById(id: Long): SpeechReport? = byTurnId.values.firstOrNull { it.id == id }
        override suspend fun getByTurnId(turnId: Long): SpeechReport? = byTurnId[turnId]
        override suspend fun getForTurnIds(turnIds: List<Long>): List<SpeechReport> =
            turnIds.mapNotNull { byTurnId[it] }
    }

    private inner class FakeJobHandler : SerializedInferenceQueue.JobHandler {
        @Suppress("UNCHECKED_CAST")
        override suspend fun handle(job: InferenceJob<*>) {
            when (job) {
                is InferenceJob.Transcribe -> {
                    job.vad = fakeVad
                    (job.deferred as CompletableDeferred<Result<TranscriptionOutput>>)
                        .complete(Result.success(fakeTx))
                }
                is InferenceJob.CounterQuestion -> {
                    (job.deferred as CompletableDeferred<Result<String>>)
                        .complete(Result.success("Can you tell me more about the outcome?"))
                }
                is InferenceJob.CoachReport -> {
                    (job.deferred as CompletableDeferred<Result<CoachingReport>>)
                        .complete(Result.success(fakeCoachReport()))
                }
                is InferenceJob.FinalOverview -> {
                    (job.deferred as CompletableDeferred<Result<FinalOverview>>)
                        .complete(Result.success(fakeOverview))
                }
            }
        }
    }

    private fun buildManager(
        fakeHandler: FakeJobHandler = FakeJobHandler(),
        conversationDao: FakeConversationDao = FakeConversationDao(),
        turnDao: FakeConversationTurnDao = FakeConversationTurnDao(),
        reportDao: FakeSpeechReportDao = FakeSpeechReportDao(),
    ): ConversationSessionManager {
        val queue = SerializedInferenceQueue(fakeHandler)
        return ConversationSessionManager(
            queue = queue,
            conversationDao = conversationDao,
            turnDao = turnDao,
            reportDao = reportDao,
            ioDispatcher = Dispatchers.IO,
            clock = { 1_000_000L },
        )
    }

    // --- Tests ---

    @Test
    fun `start transitions to READY_TO_RECORD with starter prompt`() = runBlocking {
        val mgr = buildManager()
        mgr.start("Tell me about a challenge you overcame.")
        val state = mgr.state.value
        assertEquals(Phase.READY_TO_RECORD, state.phase)
        assertEquals("Tell me about a challenge you overcame.", state.starterPrompt)
        assertEquals(0, state.currentTurnIndex)
    }

    @Test
    fun `3 turns complete — COMPLETED with overviewNarrative set and 3 turnReports`() = runBlocking {
        val mgr = buildManager()
        mgr.start("Tell me about a challenge.")
        repeat(ConversationUiState.MAX_TURNS) { mgr.submitTurn(silentAudio) }
        // Give fire-and-forget scope.launch jobs a moment to drain.
        yield()

        val finalState = mgr.state.value
        assertEquals(Phase.COMPLETED, finalState.phase)
        assertNotNull("overviewNarrative must be populated at COMPLETED", finalState.overviewNarrative)
        assertEquals("Strong session overall.", finalState.overviewNarrative!!.overallTakeaway)
        assertEquals("fluency", finalState.overviewNarrative!!.priorityFocus)
        assertEquals(3, finalState.turnReports.size)
        assertEquals(100L, finalState.turnReports.first().sentences.first().startMs)
        assertEquals(1400L, finalState.turnReports.first().sentences.first().endMs)
        assertEquals("high", finalState.turnReports.first().scoreConfidences["fluency"])
        assertTrue(finalState.turnReports.first().createdAt > 0L)
    }

    @Test
    fun `GENERATING_OVERVIEW phase is emitted before COMPLETED`() = runBlocking {
        val mgr = buildManager()
        val phases: MutableList<Phase> = java.util.Collections.synchronizedList(mutableListOf())
        val collector = launch(Dispatchers.IO) {
            mgr.state.collect { phases.add(it.phase) }
        }
        // Give the collector time to subscribe before start() emits.
        delay(10)

        mgr.start("starter")
        repeat(ConversationUiState.MAX_TURNS) { mgr.submitTurn(silentAudio) }
        // Give collector a moment to capture the final transition.
        delay(50)
        collector.cancel()

        assertTrue(
            "GENERATING_OVERVIEW must appear before COMPLETED in: $phases",
            phases.contains(Phase.GENERATING_OVERVIEW) &&
                phases.indexOf(Phase.GENERATING_OVERVIEW) < phases.lastIndexOf(Phase.COMPLETED),
        )
    }

    @Test
    fun `overview JSON is persisted via conversationDao setOverview`() = runBlocking {
        val conversationDao = FakeConversationDao()
        val mgr = buildManager(conversationDao = conversationDao)

        mgr.start("starter")
        repeat(ConversationUiState.MAX_TURNS) { mgr.submitTurn(silentAudio) }
        yield()

        assertNotNull("setOverview must have been called", conversationDao.overviewSet)
        assertTrue(conversationDao.overviewSet!!.contains("Strong session overall."))
    }

    @Test
    fun `COMPLETED phase is history visible without calling end`() = runBlocking {
        val conversationDao = FakeConversationDao()
        val mgr = buildManager(conversationDao = conversationDao)

        val id = mgr.start("starter")
        repeat(ConversationUiState.MAX_TURNS) { mgr.submitTurn(silentAudio) }
        yield()

        assertEquals(Phase.COMPLETED, mgr.state.value.phase)
        val row = conversationDao.getById(id)
        assertEquals("completed", row?.status)
        assertEquals(1_000_000L, row?.completedAt)
        assertNotNull(row?.overviewText)
        assertEquals(listOf(id), conversationDao.getCompleted().map { it.id })
    }

    @Test
    fun `end after completion remains completed`() = runBlocking {
        val conversationDao = FakeConversationDao()
        val mgr = buildManager(conversationDao = conversationDao)

        val id = mgr.start("starter")
        repeat(ConversationUiState.MAX_TURNS) { mgr.submitTurn(silentAudio) }
        yield()
        mgr.end()

        assertEquals("completed", conversationDao.getById(id)?.status)
        assertEquals(1_000_000L, conversationDao.getById(id)?.completedAt)
        assertEquals(listOf(id), conversationDao.getCompleted().map { it.id })
    }

    @Test
    fun `turnReports are sorted by turn index`() = runBlocking {
        val mgr = buildManager()
        mgr.start("starter")
        repeat(ConversationUiState.MAX_TURNS) { mgr.submitTurn(silentAudio) }
        yield()

        val reports = mgr.state.value.turnReports
        assertEquals(3, reports.size)
        assertEquals(listOf(0, 1, 2), reports.map { it.index })
    }
}
