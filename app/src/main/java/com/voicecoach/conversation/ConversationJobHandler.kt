package com.voicecoach.conversation

import android.util.Log
import com.voicecoach.conversation.json.CounterQuestionParser
import com.voicecoach.conversation.json.FinalOverviewParser
import com.voicecoach.pipeline.CapturedAudio
import com.voicecoach.pipeline.CoachingReport
import com.voicecoach.pipeline.TranscriptionOutput
import com.voicecoach.pipeline.VadOutput
import com.voicecoach.pipeline.VoiceAnalyzer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/**
 * Wires [InferenceJob] types to inference calls against a warm engine. The [Analyzer] interface
 * keeps the handler testable without a mocking framework — unit tests pass a hand-written fake;
 * production code passes a [VoiceAnalyzerAdapter] wrapping the real [VoiceAnalyzer].
 *
 * Every handler follows the same shape:
 *  1. Compute result inside a try/catch that handles CancellationException specially.
 *  2. Complete the deferred exactly once via the `isCompleted` guard.
 * This ensures the deferred is always completed even if a future code path is added that forgets.
 */
internal class ConversationJobHandler internal constructor(
    private val analyzer: Analyzer,
) : SerializedInferenceQueue.JobHandler {

    constructor(voiceAnalyzer: VoiceAnalyzer) : this(VoiceAnalyzerAdapter(voiceAnalyzer))

    internal interface Analyzer {
        suspend fun decodeAndVad(
            audio: CapturedAudio,
            onProgress: suspend (String, Int) -> Unit,
        ): Result<VadOutput>

        suspend fun transcribe(
            vad: VadOutput,
            onProgress: suspend (String, Int) -> Unit,
        ): Result<TranscriptionOutput>

        suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String>

        suspend fun scoreAndCoach(
            vad: VadOutput,
            tx: TranscriptionOutput,
            onProgress: suspend (String, Int) -> Unit,
        ): Result<CoachingReport>
    }

    private class VoiceAnalyzerAdapter(private val v: VoiceAnalyzer) : Analyzer {
        override suspend fun decodeAndVad(audio: CapturedAudio, onProgress: suspend (String, Int) -> Unit) =
            v.decodeAndVad(audio, onProgress)
        override suspend fun transcribe(vad: VadOutput, onProgress: suspend (String, Int) -> Unit) =
            v.transcribe(vad, onProgress)
        override suspend fun runStructured(systemPrompt: String, userMessage: String) =
            v.runStructured(systemPrompt, userMessage)
        override suspend fun scoreAndCoach(vad: VadOutput, tx: TranscriptionOutput, onProgress: suspend (String, Int) -> Unit) =
            v.scoreAndCoach(vad, tx, onProgress)
    }

    private val swallowProgress: suspend (String, Int) -> Unit = { _, _ -> }

    override suspend fun handle(job: InferenceJob<*>) {
        when (job) {
            is InferenceJob.Transcribe -> handleTranscribe(job)
            is InferenceJob.CounterQuestion -> handleCounterQuestion(job)
            is InferenceJob.CoachReport -> handleCoachReport(job)
            is InferenceJob.FinalOverview -> handleFinalOverview(job)
            is InferenceJob.TopicGeneration -> handleTopicGeneration(job)
        }
    }

    private suspend fun handleTranscribe(job: InferenceJob.Transcribe) {
        Log.d(TAG, "Transcribe IN: samples=${job.audio.samples.size}")
        val result: Result<TranscriptionOutput> = try {
            analyzer.decodeAndVad(job.audio, swallowProgress).fold(
                onSuccess = { vad ->
                    Log.d(TAG, "Transcribe: vad ok, segments=${vad.segments.size}, chunks=${vad.chunks.size}")
                    val tx = analyzer.transcribe(vad, swallowProgress)
                    tx.onSuccess { job.vad = vad }
                    tx
                },
                onFailure = { err -> Result.failure(err) },
            )
        } catch (e: CancellationException) {
            if (!job.deferred.isCompleted) job.deferred.complete(Result.failure(e))
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
        Log.d(TAG, "Transcribe OUT: success=${result.isSuccess}")
        if (!job.deferred.isCompleted) job.deferred.complete(result)
    }

    private suspend fun handleCounterQuestion(job: InferenceJob.CounterQuestion) {
        val result: Result<String> = try {
            val userMessage = CounterQuestionPromptBuilder.build(job.turns, job.starterPrompt)
            val first = analyzer.runStructured(COUNTER_QUESTION_SYSTEM_PROMPT, userMessage)
            val firstParse = first.getOrNull()?.let { CounterQuestionParser.parseOrNull(it) }
            if (firstParse != null) {
                Result.success(firstParse.counterQuestion)
            } else {
                Log.w(TAG, "Counter-question first attempt failed to parse; retrying once")
                val retry = analyzer.runStructured(
                    COUNTER_QUESTION_SYSTEM_PROMPT,
                    CounterQuestionPromptBuilder.retryPrompt(userMessage),
                )
                val retryParse = retry.getOrNull()?.let { CounterQuestionParser.parseOrNull(it) }
                if (retryParse != null) {
                    Result.success(retryParse.counterQuestion)
                } else {
                    Log.w(TAG, "Counter-question retry also failed; using fallback")
                    Result.success(CounterQuestionPromptBuilder.FALLBACK_QUESTION)
                }
            }
        } catch (e: CancellationException) {
            if (!job.deferred.isCompleted) job.deferred.complete(Result.failure(e))
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
        if (!job.deferred.isCompleted) job.deferred.complete(result)
    }

    private suspend fun handleCoachReport(job: InferenceJob.CoachReport) {
        val result: Result<CoachingReport> = try {
            analyzer.scoreAndCoach(job.vad, job.transcription, swallowProgress)
        } catch (e: CancellationException) {
            if (!job.deferred.isCompleted) job.deferred.complete(Result.failure(e))
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
        if (!job.deferred.isCompleted) job.deferred.complete(result)
    }

    private suspend fun handleFinalOverview(job: InferenceJob.FinalOverview) {
        val result: Result<FinalOverview> = try {
            val userMessage = FinalOverviewPromptBuilder.buildUserMessage(
                job.starterPrompt, job.turns, job.aggregates,
            )
            val first = analyzer.runStructured(FINAL_OVERVIEW_SYSTEM_PROMPT, userMessage)
            val firstParse = first.getOrNull()?.let { FinalOverviewParser.parseOrNull(it) }
            if (firstParse != null) {
                Result.success(firstParse)
            } else {
                Log.w(TAG, "Final-overview first attempt failed to parse; retrying once")
                val retry = analyzer.runStructured(
                    FINAL_OVERVIEW_SYSTEM_PROMPT,
                    FinalOverviewPromptBuilder.retryPrompt(userMessage),
                )
                val retryParse = retry.getOrNull()?.let { FinalOverviewParser.parseOrNull(it) }
                if (retryParse != null) {
                    Result.success(retryParse)
                } else {
                    Log.w(TAG, "Final-overview retry also failed; using deterministic fallback")
                    Result.success(FinalOverviewPromptBuilder.fallbackOverview(job.aggregates, job.turns))
                }
            }
        } catch (e: CancellationException) {
            if (!job.deferred.isCompleted) job.deferred.complete(Result.failure(e))
            throw e
        } catch (t: Throwable) {
            Log.w(TAG, "Final-overview threw; using deterministic fallback", t)
            Result.success(FinalOverviewPromptBuilder.fallbackOverview(job.aggregates, job.turns))
        }
        if (!job.deferred.isCompleted) job.deferred.complete(result)
    }

    private suspend fun handleTopicGeneration(job: InferenceJob.TopicGeneration) {
        val result: Result<String> = try {
            val userMessage = TopicGenerationPromptBuilder.buildUserMessage(job.turns)
            analyzer.runStructured(TOPIC_GENERATION_SYSTEM_PROMPT, userMessage)
                .map { it.trim().ifBlank { "Personal Topic" } }
        } catch (e: CancellationException) {
            if (!job.deferred.isCompleted) job.deferred.complete(Result.failure(e))
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }
        if (!job.deferred.isCompleted) job.deferred.complete(result)
    }

    companion object { private const val TAG = "ConvHandler" }
}

@Suppress("UNCHECKED_CAST")
private fun <T> InferenceJob<T>.completeFailure(t: Throwable) {
    (deferred as CompletableDeferred<Result<T>>).complete(Result.failure(t))
}
