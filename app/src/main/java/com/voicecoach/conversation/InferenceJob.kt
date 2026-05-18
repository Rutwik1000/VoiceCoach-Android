package com.voicecoach.conversation

import com.voicecoach.pipeline.CapturedAudio
import com.voicecoach.pipeline.CoachingReport
import com.voicecoach.pipeline.TranscriptionOutput
import com.voicecoach.pipeline.VadOutput
import kotlinx.coroutines.CompletableDeferred

/**
 * Unit of work submitted to [SerializedInferenceQueue]. Each job carries its own
 * [CompletableDeferred] result; the actor runs jobs strictly in submission order, one at
 * a time, against the warm engine.
 */
internal sealed interface InferenceJob<T> {
    val deferred: CompletableDeferred<Result<T>>

    /** Decode + VAD + ASR. CPU-heavy; serialized with Gemma to keep cycles from competing. */
    data class Transcribe(
        val audio: CapturedAudio,
        override val deferred: CompletableDeferred<Result<TranscriptionOutput>> = CompletableDeferred(),
    ) : InferenceJob<TranscriptionOutput> {
        /** Out-param populated by the queue handler so downstream CoachReport jobs can reuse VAD. */
        @Volatile var vad: VadOutput? = null
    }

    /** Build counter-question prompt, call Gemma with a parse-retry, return the question text. */
    data class CounterQuestion(
        val turns: List<Turn>,
        val starterPrompt: String,
        override val deferred: CompletableDeferred<Result<String>> = CompletableDeferred(),
    ) : InferenceJob<String>

    /** Score delivery + Gemma coaching narrative for one turn. */
    data class CoachReport(
        val vad: VadOutput,
        val transcription: TranscriptionOutput,
        override val deferred: CompletableDeferred<Result<CoachingReport>> = CompletableDeferred(),
    ) : InferenceJob<CoachingReport>

    /** Gemma final-overview call after all 3 turns complete. */
    data class FinalOverview(
        val turns: List<Turn>,
        val starterPrompt: String,
        val aggregates: AggregatesSnapshot,
        override val deferred: CompletableDeferred<Result<com.voicecoach.conversation.FinalOverview>> = CompletableDeferred(),
    ) : InferenceJob<com.voicecoach.conversation.FinalOverview>

    /** Gemma call to generate a short topic label when the user left the starter blank. */
    data class TopicGeneration(
        val turns: List<Turn>,
        override val deferred: CompletableDeferred<Result<String>> = CompletableDeferred(),
    ) : InferenceJob<String>
}

/** Helper so external (test) code can still construct minimal jobs without exposing the sealed type. */
internal fun newTranscribeJob(audio: CapturedAudio) = InferenceJob.Transcribe(audio)
