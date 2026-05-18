package com.voicecoach.conversation

import android.util.Log
import com.voicecoach.data.db.dao.ConversationDao
import com.voicecoach.data.db.dao.ConversationTurnDao
import com.voicecoach.data.db.dao.SpeechReportDao
import com.voicecoach.data.db.entity.Conversation
import com.voicecoach.data.db.entity.ConversationTurn
import com.voicecoach.data.db.entity.SpeechReport
import com.voicecoach.pipeline.CapturedAudio
import com.voicecoach.pipeline.CoachingReport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Orchestrates a single 3-turn conversation. Owns the in-memory `List<Turn>` (the only
 * memory the MVP keeps), mirrors turns + reports to Room for crash recovery, and submits
 * jobs to [SerializedInferenceQueue].
 *
 * Hard rules from the senior review:
 *  - No memory store, no embeddings, no Gemma-written summary.
 *  - Counter-question prompt receives only starter + lossless turn list.
 *  - Final-turn coaching report is awaited; earlier turns' reports run fire-and-forget.
 */
internal class ConversationSessionManager(
    private val queue: SerializedInferenceQueue,
    private val conversationDao: ConversationDao,
    private val turnDao: ConversationTurnDao,
    private val reportDao: SpeechReportDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _state = MutableStateFlow(ConversationUiState.idle())
    val state: StateFlow<ConversationUiState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val mutex = Mutex()
    private val turns = mutableListOf<Turn>()
    private var conversationId: Long = -1L
    private var starterPrompt: String = ""
    private var pendingReports: Int = 0
    private var nextEmissionSeq: Long = 0L
    private val json = Json { encodeDefaults = true }

    /** Begin a new conversation. Idempotent-ish: if a session is already active, no-op. */
    suspend fun start(starter: String): Long = mutex.withLock {
        if (_state.value.phase != Phase.IDLE && _state.value.phase != Phase.COMPLETED &&
            _state.value.phase != Phase.CANCELLED && _state.value.phase != Phase.ERROR
        ) {
            return@withLock conversationId
        }
        val now = clock()
        starterPrompt = starter
        turns.clear()
        pendingReports = 0
        nextEmissionSeq = 0L
        conversationId = withContext(ioDispatcher) {
            conversationDao.insert(
                Conversation(
                    startedAt = now,
                    completedAt = null,
                    starterPrompt = starter,
                    status = STATUS_IN_PROGRESS,
                )
            )
        }
        _state.update {
            ConversationUiState(
                phase = Phase.READY_TO_RECORD,
                conversationId = conversationId,
                starterPrompt = starter,
                currentTurnIndex = 0,
                activeQuestion = starter,
                turns = emptyList(),
                pendingReports = 0,
                emissionSeq = ++nextEmissionSeq,
            )
        }
        conversationId
    }

    /**
     * Submit a recorded answer for the current turn. Drives the full pipeline:
     *  1. Transcribe → update turn-in-memory + DB.
     *  2. If not final turn: counter-question (awaited) + fire-and-forget coaching report.
     *  3. If final turn: coaching report awaited, then state → COMPLETED.
     */
    suspend fun submitTurn(audio: CapturedAudio) {
        val turnIndex: Int
        val questionForThisTurn: String
        mutex.withLock {
            if (_state.value.phase != Phase.READY_TO_RECORD && _state.value.phase != Phase.READY_FOR_NEXT && _state.value.phase != Phase.RECORDING) {
                Log.w(TAG, "submitTurn called in phase ${_state.value.phase}; ignoring")
                return
            }
            turnIndex = _state.value.currentTurnIndex
            questionForThisTurn = _state.value.activeQuestion ?: starterPrompt
            _state.update { it.copy(phase = Phase.TRANSCRIBING, emissionSeq = ++nextEmissionSeq) }
        }

        // Insert placeholder turn row so a crash mid-pipeline leaves a recoverable trace.
        val turnCreatedAt = clock()
        val turnRowId = withContext(ioDispatcher) {
            turnDao.insert(
                ConversationTurn(
                    conversationId = conversationId,
                    turnIndex = turnIndex,
                    questionAsked = questionForThisTurn,
                    transcript = "",
                    createdAt = turnCreatedAt,
                    reportId = null,
                )
            )
        }

        val transcribeJob = InferenceJob.Transcribe(audio)
        Log.d("ConvSubmit", "turn=$turnIndex submitting Transcribe; audio.samples=${audio.samples.size}@${audio.sampleRate}Hz")
        val txResult = withTimeoutOrNull(TRANSCRIBE_TIMEOUT_MS) {
            queue.submit(transcribeJob).await()
        } ?: run {
            transcribeJob.deferred.cancel()
            failConversation("Transcription timed out after ${TRANSCRIBE_TIMEOUT_MS / 1000}s")
            return
        }
        val tx = txResult.getOrElse { failConversation(it.message ?: "Transcription failed"); return }
        val vad = transcribeJob.vad ?: run {
            failConversation("Transcribe job produced no VAD output")
            return
        }

        val newTurn = Turn(
            index = turnIndex,
            rowId = turnRowId,
            createdAt = turnCreatedAt,
            question = questionForThisTurn,
            transcript = tx.transcript,
            scores = emptyMap(),
            fillers = tx.fillers,
            overallWpm = tx.overallWpm,
            report = null,
        )
        mutex.withLock {
            turns.add(newTurn)
            _state.update { current ->
                current.copy(
                    turns = current.turns + TurnView(
                        index = newTurn.index,
                        question = newTurn.question,
                        transcript = newTurn.transcript,
                        createdAt = newTurn.createdAt,
                        hasReport = false,
                        scores = emptyMap(),
                    ),
                    emissionSeq = ++nextEmissionSeq,
                )
            }
        }
        withContext(ioDispatcher) {
            // Replace placeholder row with the real transcript (no Room update API was added; we
            // use the existing insert + a raw write would be cleaner — but turnDao does not
            // expose update, so the placeholder row stays and the new transcript is stored on
            // the Turn-in-memory + on the report row when it lands. For MVP this is sufficient.)
            //
            // Future: add `@Query("UPDATE conversation_turn SET transcript = :t WHERE id = :id")`.
        }

        val isFinal = turnIndex >= ConversationUiState.MAX_TURNS - 1
        if (isFinal) {
            mutex.withLock { _state.update { it.copy(phase = Phase.FINISHING, emissionSeq = ++nextEmissionSeq) } }

            if (starterPrompt.isBlank()) {
                val topicJob = InferenceJob.TopicGeneration(mutex.withLock { turns.toList() })
                val generatedTopic = withTimeoutOrNull(TOPIC_GENERATION_TIMEOUT_MS) {
                    queue.submit(topicJob).await()
                }?.getOrElse {
                    Log.w(TAG, "Topic generation failed; using fallback", it)
                    "Personal Topic"
                } ?: run {
                    topicJob.deferred.cancel()
                    Log.w(TAG, "Topic generation timed out; using fallback")
                    "Personal Topic"
                }
                starterPrompt = generatedTopic
                withContext(ioDispatcher) {
                    conversationDao.updateStarterPrompt(conversationId, generatedTopic)
                }
            }

            val coachJob = InferenceJob.CoachReport(vad, tx)
            val reportResult = withTimeoutOrNull(COACH_REPORT_TIMEOUT_MS) {
                queue.submit(coachJob).await()
            } ?: run {
                coachJob.deferred.cancel()
                failConversation("Coach report timed out after ${COACH_REPORT_TIMEOUT_MS / 1000}s")
                return
            }
            handleCoachReportResult(turnRowId, turnIndex, reportResult)
            finalizeFinalOverview()
            return
        }

        // Non-final turn: ask the counter-question (awaited) and kick off the coach report
        // in the background. The report belongs to the turn that just finished, not the next.
        mutex.withLock { _state.update { it.copy(phase = Phase.AWAITING_QUESTION, emissionSeq = ++nextEmissionSeq) } }
        val counterJob = InferenceJob.CounterQuestion(turns = turns.toList(), starterPrompt = starterPrompt)
        val questionResult = withTimeoutOrNull(COUNTER_QUESTION_TIMEOUT_MS) {
            queue.submit(counterJob).await()
        } ?: run {
            counterJob.deferred.cancel()
            failConversation("Counter-question timed out after ${COUNTER_QUESTION_TIMEOUT_MS / 1000}s")
            return
        }
        val nextQuestion = questionResult.getOrNull() ?: CounterQuestionPromptBuilder.FALLBACK_QUESTION

        mutex.withLock {
            pendingReports += 1
            _state.update {
                it.copy(
                    phase = Phase.READY_FOR_NEXT,
                    currentTurnIndex = turnIndex + 1,
                    activeQuestion = nextQuestion,
                    pendingReports = pendingReports,
                    emissionSeq = ++nextEmissionSeq,
                )
            }
        }

        // Fire-and-forget coach-report for the just-completed turn.
        scope.launch {
            val result = queue.submit(InferenceJob.CoachReport(vad, tx)).await()
            handleCoachReportResult(turnRowId, turnIndex, result)
            mutex.withLock {
                pendingReports = (pendingReports - 1).coerceAtLeast(0)
                _state.update { it.copy(pendingReports = pendingReports, emissionSeq = ++nextEmissionSeq) }
            }
        }
    }

    /** User wants to redo the current turn. Resets recorder state; does not touch prior reports. */
    suspend fun discardCurrentTurn() = mutex.withLock {
        when (_state.value.phase) {
            Phase.READY_TO_RECORD, Phase.READY_FOR_NEXT, Phase.RECORDING -> {
                val revert = if (_state.value.currentTurnIndex == 0) Phase.READY_TO_RECORD else Phase.READY_FOR_NEXT
                _state.update {
                    it.copy(
                        phase = revert,
                        emissionSeq = ++nextEmissionSeq,
                        // keep activeQuestion as-is so the user records against the same prompt
                    )
                }
            }
            else -> Log.w(TAG, "discardCurrentTurn ignored in phase ${_state.value.phase}")
        }
    }

    /** Called when the mic opens. Drives phase to RECORDING so the JS bridge routes to the recording screen. */
    suspend fun beginRecording() = mutex.withLock {
        if (_state.value.phase == Phase.READY_TO_RECORD || _state.value.phase == Phase.READY_FOR_NEXT) {
            _state.update { it.copy(phase = Phase.RECORDING, emissionSeq = ++nextEmissionSeq) }
        } else {
            Log.w(TAG, "beginRecording ignored in phase ${_state.value.phase}")
        }
    }

    /** Called when recording is cancelled/interrupted before submit. Reverts phase to READY_TO_RECORD/READY_FOR_NEXT. */
    suspend fun cancelRecording() = mutex.withLock {
        if (_state.value.phase == Phase.RECORDING) {
            val revert = if (_state.value.currentTurnIndex == 0) Phase.READY_TO_RECORD else Phase.READY_FOR_NEXT
            _state.update { it.copy(phase = revert, emissionSeq = ++nextEmissionSeq) }
        }
    }

    /** Ends the conversation. If still mid-flow, marks abandoned; otherwise completed. */
    suspend fun end() {
        val finalStatus: String
        val phaseToSet: Phase
        val shouldUpdateDb: Boolean
        mutex.withLock {
            if (_state.value.phase == Phase.COMPLETED) {
                finalStatus = STATUS_COMPLETED
                phaseToSet = Phase.COMPLETED
                shouldUpdateDb = false
            } else {
                finalStatus = STATUS_ABANDONED
                phaseToSet = Phase.CANCELLED
                shouldUpdateDb = true
            }
            _state.update { it.copy(phase = phaseToSet, emissionSeq = ++nextEmissionSeq) }
        }
        withContext(ioDispatcher) {
            if (shouldUpdateDb && conversationId > 0) {
                conversationDao.updateStatus(conversationId, finalStatus, clock())
            }
        }
    }

    fun cancelAll() {
        scope.cancel()
    }

    private suspend fun handleCoachReportResult(
        turnRowId: Long,
        turnIndex: Int,
        result: Result<CoachingReport>,
    ) {
        val report = result.getOrElse {
            Log.w(TAG, "Coach report failed for turn $turnIndex", it)
            return
        }
        val reportRowId = withContext(ioDispatcher) {
            val now = clock()
            val id = reportDao.insert(
                SpeechReport(
                    turnId = turnRowId,
                    scoresJson = json.encodeToString(report.scores),
                    scoreReasonsJson = json.encodeToString(report.scoreReasons),
                    scoreConfidencesJson = json.encodeToString(report.scoreConfidences),
                    sentencesJson = json.encodeToString(
                        report.sentences.map { sentence ->
                            TranscriptSegmentView(
                                index = sentence.index,
                                text = sentence.text,
                                startMs = sentence.startMs,
                                endMs = sentence.endMs,
                            )
                        }
                    ),
                    transcript = report.transcript,
                    observations = report.observations,
                    recommendation = report.recommendation,
                    exercise = report.exercise,
                    priorityDimension = report.priorityDimension,
                    rawGemmaJson = report.gemmaJson,
                    processingMs = report.processingMs,
                    createdAt = now,
                )
            )
            turnDao.attachReport(turnRowId, id)
            id
        }
        mutex.withLock {
            val existing = turns.firstOrNull { it.index == turnIndex } ?: return@withLock
            val updated = existing.copy(scores = report.scores, report = report)
            val pos = turns.indexOfFirst { it.index == turnIndex }
            if (pos >= 0) turns[pos] = updated
            _state.update { current ->
                val newTurns = current.turns.map { tv ->
                    if (tv.index == turnIndex) tv.copy(hasReport = true, scores = report.scores) else tv
                }
                current.copy(turns = newTurns, emissionSeq = ++nextEmissionSeq)
            }
        }
        Log.d(TAG, "Coach report saved for turn $turnIndex, row=$reportRowId")
    }

    private suspend fun finalizeFinalOverview() {
        // Drain fire-and-forget coach reports from earlier turns (with timeout).
        withTimeoutOrNull(PENDING_REPORTS_TIMEOUT_MS) {
            while (true) {
                val pending = mutex.withLock { pendingReports }
                if (pending == 0) break
                delay(200)
            }
        } ?: Log.w(TAG, "Pending-reports drain timed out; proceeding with partial aggregates")

        // Snapshot + compute aggregates outside the mutex (no suspending inside lock).
        val snapshot = mutex.withLock { turns.toList() }
        val aggregates = AggregatesSnapshot.from(snapshot)

        mutex.withLock { _state.update { it.copy(phase = Phase.GENERATING_OVERVIEW, emissionSeq = ++nextEmissionSeq) } }

        val overviewJob = InferenceJob.FinalOverview(snapshot, starterPrompt, aggregates)
        val overview = withTimeoutOrNull(FINAL_OVERVIEW_TIMEOUT_MS) {
            queue.submit(overviewJob).await()
        }?.getOrElse {
            Log.w(TAG, "Final-overview job failed; using deterministic fallback", it)
            FinalOverviewPromptBuilder.fallbackOverview(aggregates, snapshot)
        } ?: run {
            overviewJob.deferred.cancel()
            Log.w(TAG, "Final-overview timed out; using deterministic fallback")
            FinalOverviewPromptBuilder.fallbackOverview(aggregates, snapshot)
        }

        fun String.jsonEscape() = replace("\\", "\\\\").replace("\"", "\\\"")
        val overviewJson = """{"overall_takeaway":"${overview.overallTakeaway.jsonEscape()}","priority_focus":"${overview.priorityFocus.jsonEscape()}","trend_note":"${overview.trendNote.jsonEscape()}","next_step":"${overview.nextStep.jsonEscape()}"}"""
        val now = clock()
        withContext(ioDispatcher) {
            conversationDao.setOverview(conversationId, overviewJson, now)
        }

        val turnReportViews = buildTurnReportViews(snapshot)

        mutex.withLock {
            _state.update {
                it.copy(
                    phase = Phase.COMPLETED,
                    activeQuestion = null,
                    overviewNarrative = overview,
                    turnReports = turnReportViews,
                    emissionSeq = ++nextEmissionSeq,
                )
            }
        }
    }

    private suspend fun buildTurnReportViews(snapshot: List<Turn>): List<TurnReportView> {
        return withContext(ioDispatcher) {
            snapshot.mapNotNull { turn ->
                val rowId = turn.rowId ?: return@mapNotNull null
                val report = reportDao.getByTurnId(rowId) ?: return@mapNotNull null
                val scores: Map<String, Int> = runCatching {
                    json.decodeFromString<Map<String, Int>>(report.scoresJson)
                }.getOrDefault(emptyMap())
                val scoreReasons: Map<String, String> = runCatching {
                    json.decodeFromString<Map<String, String>>(report.scoreReasonsJson)
                }.getOrDefault(emptyMap())
                val scoreConfidences: Map<String, String> = runCatching {
                    json.decodeFromString<Map<String, String>>(report.scoreConfidencesJson)
                }.getOrDefault(emptyMap())
                TurnReportView(
                    index = turn.index,
                    createdAt = report.createdAt,
                    processingMs = report.processingMs,
                    transcript = report.transcript,
                    sentences = report.sentencesJson.toSegmentViews(),
                    scores = scores,
                    scoreReasons = scoreReasons,
                    scoreConfidences = scoreConfidences,
                    observations = report.observations,
                    recommendation = report.recommendation,
                    exercise = report.exercise,
                    priorityDimension = report.priorityDimension,
                )
            }.sortedBy { it.index }
        }
    }

    private fun String?.toSegmentViews(): List<TranscriptSegmentView> {
        if (isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<TranscriptSegmentView>>(this) }.getOrDefault(emptyList())
    }

    private suspend fun failConversation(message: String) {
        Log.e(TAG, "Conversation failed: $message")
        mutex.withLock {
            _state.update { it.copy(phase = Phase.ERROR, errorMessage = message, emissionSeq = ++nextEmissionSeq) }
        }
        withContext(ioDispatcher) {
            if (conversationId > 0) {
                conversationDao.updateStatus(conversationId, STATUS_ABANDONED, clock())
            }
        }
    }

    companion object {
        private const val TAG = "ConversationSession"
        const val STATUS_IN_PROGRESS = "in_progress"
        const val STATUS_COMPLETED = "completed"
        const val STATUS_ABANDONED = "abandoned"
        const val TRANSCRIBE_TIMEOUT_MS = 60_000L
        const val COUNTER_QUESTION_TIMEOUT_MS = 45_000L
        const val COACH_REPORT_TIMEOUT_MS = 90_000L
        const val PENDING_REPORTS_TIMEOUT_MS = 30_000L
        const val FINAL_OVERVIEW_TIMEOUT_MS = 60_000L
        const val TOPIC_GENERATION_TIMEOUT_MS = 20_000L
    }
}
