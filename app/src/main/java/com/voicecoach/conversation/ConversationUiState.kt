package com.voicecoach.conversation

import kotlinx.serialization.Serializable

/**
 * Single source of truth pushed to the WebView. The activity bridge serializes this to JSON
 * on every state change and JS renders from the snapshot. There is intentionally no
 * 8-state enum from the original brief; phase is derived from (recorder, queue) status.
 */
data class ConversationUiState(
    val phase: Phase,
    val conversationId: Long?,
    val starterPrompt: String?,
    val currentTurnIndex: Int,
    val totalTurns: Int = MAX_TURNS,
    val activeQuestion: String?,
    val turns: List<TurnView>,
    val pendingReports: Int,
    val errorMessage: String? = null,
    /** Populated only when phase == COMPLETED and the final-overview Gemma call succeeded (or fell back). */
    val overviewNarrative: FinalOverview? = null,
    /** Full per-turn report payloads, packed into state at COMPLETED so JSX can drill in without a JSI round-trip. */
    val turnReports: List<TurnReportView> = emptyList(),
    /** Monotonically increasing per conversation. JS uses this to drop replayed or out-of-order emissions. */
    val emissionSeq: Long = 0L,
) {
    companion object {
        const val MAX_TURNS = 3
        fun idle() = ConversationUiState(
            phase = Phase.IDLE,
            conversationId = null,
            starterPrompt = null,
            currentTurnIndex = 0,
            activeQuestion = null,
            turns = emptyList(),
            pendingReports = 0,
            overviewNarrative = null,
            turnReports = emptyList(),
            emissionSeq = 0L,
        )
    }
}

enum class Phase {
    IDLE,
    WARMING_UP,
    READY_TO_RECORD,
    TRANSCRIBING,
    AWAITING_QUESTION,
    READY_FOR_NEXT,
    /** Microphone is open; audio capture is in progress. Phase reverts to READY_TO_RECORD / READY_FOR_NEXT on discard. */
    RECORDING,
    FINISHING,
    GENERATING_OVERVIEW,
    COMPLETED,
    CANCELLED,
    ERROR,
}

data class TurnView(
    val index: Int,
    val question: String,
    val transcript: String,
    val createdAt: Long,
    val hasReport: Boolean,
    val scores: Map<String, Int>,
)

@Serializable
data class TranscriptSegmentView(
    val index: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

/** Four-field LLM-narrated summary of a completed 3-turn session. */
data class FinalOverview(
    val overallTakeaway: String,
    val priorityFocus: String,
    val trendNote: String,
    val nextStep: String,
)

/** Lean projection of SpeechReport packed into state at COMPLETED for per-turn drill-in. */
data class TurnReportView(
    val index: Int,
    val createdAt: Long,
    val processingMs: Long,
    val transcript: String,
    val sentences: List<TranscriptSegmentView>,
    val scores: Map<String, Int>,
    val scoreReasons: Map<String, String>,
    val scoreConfidences: Map<String, String>,
    val observations: String,
    val recommendation: String,
    val exercise: String,
    val priorityDimension: String,
)
