package com.voicecoach.conversation

import com.voicecoach.pipeline.CoachingReport

/**
 * In-memory representation of one conversation turn. Mirrored to the `conversation_turn` Room
 * row plus optional `speech_report` row for crash recovery. This is the only "memory" the MVP
 * keeps; per the senior review there is no MemoryItem store.
 */
data class Turn(
    /** 0-based index within the conversation. MVP caps at 0..2 (3 turns). */
    val index: Int,
    /** Persisted Room row id. Null until the turn is inserted. */
    val rowId: Long? = null,
    val createdAt: Long,
    /** Turn 0: starter from the question bank. Turn N>0: Gemma counter-question. */
    val question: String,
    val transcript: String,
    val scores: Map<String, Int>,
    val fillers: Map<String, Int>,
    val overallWpm: Float,
    /** The full coaching report if it has completed; null while still queued. */
    val report: CoachingReport? = null,
)
