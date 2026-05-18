package com.voicecoach.conversation

import com.voicecoach.pipeline.CapturedAudio
import com.voicecoach.pipeline.CoachingReport
import com.voicecoach.pipeline.TranscriptionOutput
import com.voicecoach.pipeline.VadOutput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [ConversationJobHandler]. Drives the handler via the [ConversationJobHandler.Analyzer]
 * interface so no Android Context or real VoiceAnalyzer is needed.
 */
class ConversationJobHandlerTest {

    private val silentAudio = CapturedAudio(FloatArray(1600), 16_000)

    private fun fakeVad() = VadOutput(
        asrSamples = FloatArray(1600),
        segments = emptyList(),
        chunks = emptyList(),
        nativeSamples = FloatArray(1600),
        nativeSampleRate = 16_000,
        inputSampleRate = 16_000,
        inputSamples = 1600,
    )

    private fun fakeTx() = TranscriptionOutput(
        sentences = emptyList(),
        transcript = "hello",
        fillers = emptyMap(),
        totalWords = 1,
        overallWpm = 100f,
        avgPauseMs = 0L,
        longPauseCount = 0,
        voicedFramePct = 80f,
    )

    private fun noopAnalyzer() = object : ConversationJobHandler.Analyzer {
        override suspend fun decodeAndVad(audio: CapturedAudio, onProgress: suspend (String, Int) -> Unit): Result<VadOutput> =
            error("unexpected")
        override suspend fun transcribe(vad: VadOutput, onProgress: suspend (String, Int) -> Unit): Result<TranscriptionOutput> =
            error("unexpected")
        override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
            error("unexpected")
        override suspend fun scoreAndCoach(vad: VadOutput, tx: TranscriptionOutput, onProgress: suspend (String, Int) -> Unit): Result<CoachingReport> =
            error("unexpected")
    }

    // --- Transcribe ---

    @Test
    fun `transcribe success — deferred completes with success and vad is attached`() = runTest {
        val vad = fakeVad()
        val tx = fakeTx()
        val analyzer = object : ConversationJobHandler.Analyzer {
            override suspend fun decodeAndVad(audio: CapturedAudio, onProgress: suspend (String, Int) -> Unit): Result<VadOutput> =
                Result.success(vad)
            override suspend fun transcribe(v: VadOutput, onProgress: suspend (String, Int) -> Unit): Result<TranscriptionOutput> =
                Result.success(tx)
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                error("unexpected")
            override suspend fun scoreAndCoach(v: VadOutput, t: TranscriptionOutput, onProgress: suspend (String, Int) -> Unit): Result<CoachingReport> =
                error("unexpected")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.Transcribe(silentAudio)
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue(result.isSuccess)
        assertEquals(tx, result.getOrThrow())
        assertEquals(vad, job.vad)
    }

    @Test
    fun `transcribe — decodeAndVad failure completes deferred with failure, transcribe never called`() = runTest {
        var transcribeCalled = false
        val analyzer = object : ConversationJobHandler.Analyzer {
            override suspend fun decodeAndVad(audio: CapturedAudio, onProgress: suspend (String, Int) -> Unit): Result<VadOutput> =
                Result.failure(IllegalStateException("vad boom"))
            override suspend fun transcribe(v: VadOutput, onProgress: suspend (String, Int) -> Unit): Result<TranscriptionOutput> {
                transcribeCalled = true
                return Result.failure(UnsupportedOperationException())
            }
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                error("unexpected")
            override suspend fun scoreAndCoach(v: VadOutput, t: TranscriptionOutput, onProgress: suspend (String, Int) -> Unit): Result<CoachingReport> =
                error("unexpected")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.Transcribe(silentAudio)
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue(result.isFailure)
        assertEquals("vad boom", result.exceptionOrNull()?.message)
        assertFalse(transcribeCalled)
        assertNull(job.vad)
    }

    @Test
    fun `transcribe — transcribe throws — deferred completes with failure`() = runTest {
        val analyzer = object : ConversationJobHandler.Analyzer {
            override suspend fun decodeAndVad(audio: CapturedAudio, onProgress: suspend (String, Int) -> Unit): Result<VadOutput> =
                Result.success(fakeVad())
            override suspend fun transcribe(v: VadOutput, onProgress: suspend (String, Int) -> Unit): Result<TranscriptionOutput> =
                throw RuntimeException("asr crash")
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                error("unexpected")
            override suspend fun scoreAndCoach(v: VadOutput, t: TranscriptionOutput, onProgress: suspend (String, Int) -> Unit): Result<CoachingReport> =
                error("unexpected")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.Transcribe(silentAudio)
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue(result.isFailure)
        assertEquals("asr crash", result.exceptionOrNull()?.message)
    }

    @Test
    fun `transcribe — CancellationException rethrown after deferred is completed`() = runTest {
        val analyzer = object : ConversationJobHandler.Analyzer {
            override suspend fun decodeAndVad(audio: CapturedAudio, onProgress: suspend (String, Int) -> Unit): Result<VadOutput> =
                throw CancellationException("cancelled during vad")
            override suspend fun transcribe(v: VadOutput, onProgress: suspend (String, Int) -> Unit): Result<TranscriptionOutput> =
                error("unexpected")
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                error("unexpected")
            override suspend fun scoreAndCoach(v: VadOutput, t: TranscriptionOutput, onProgress: suspend (String, Int) -> Unit): Result<CoachingReport> =
                error("unexpected")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.Transcribe(silentAudio)
        var caughtCancellation = false
        try {
            handler.handle(job)
        } catch (e: CancellationException) {
            caughtCancellation = true
        }
        assertTrue("handler must rethrow CancellationException", caughtCancellation)
        val result = job.deferred.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CancellationException)
    }

    // --- FinalOverview ---

    private fun fakeFinalOverviewJob(runStructured: suspend (String, String) -> Result<String>): InferenceJob.FinalOverview {
        return InferenceJob.FinalOverview(
            turns = emptyList(),
            starterPrompt = "Tell me about a challenge you overcame.",
            aggregates = AggregatesSnapshot(
                averages = mapOf("fluency" to 3f, "volume" to 4f),
                trends = emptyMap(),
                wpmDelta = null,
                topFillers = emptyList(),
            ),
        )
    }

    private fun validOverviewJson() =
        """{"overall_takeaway":"Strong session overall.","priority_focus":"fluency","trend_note":"Scores held steady.","next_step":"Replace fillers with pauses."}"""

    @Test
    fun `final overview success — deferred completes with parsed FinalOverview`() = runTest {
        val analyzer = object : ConversationJobHandler.Analyzer by noopAnalyzer() {
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                Result.success(validOverviewJson())
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.FinalOverview(
            turns = emptyList(),
            starterPrompt = "starter",
            aggregates = AggregatesSnapshot(emptyMap(), emptyMap(), null, emptyList()),
        )
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue(result.isSuccess)
        val overview = result.getOrThrow()
        assertEquals("Strong session overall.", overview.overallTakeaway)
        assertEquals("fluency", overview.priorityFocus)
    }

    @Test
    fun `final overview — first parse fails, retry succeeds`() = runTest {
        var callCount = 0
        val analyzer = object : ConversationJobHandler.Analyzer by noopAnalyzer() {
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> {
                callCount++
                return if (callCount == 1) Result.success("not valid json at all")
                else Result.success(validOverviewJson())
            }
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.FinalOverview(
            turns = emptyList(),
            starterPrompt = "starter",
            aggregates = AggregatesSnapshot(emptyMap(), emptyMap(), null, emptyList()),
        )
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue(result.isSuccess)
        assertEquals(2, callCount)
        assertEquals("fluency", result.getOrThrow().priorityFocus)
    }

    @Test
    fun `final overview — both attempts fail, falls back to deterministic narrative`() = runTest {
        val analyzer = object : ConversationJobHandler.Analyzer by noopAnalyzer() {
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                Result.success("not json")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.FinalOverview(
            turns = emptyList(),
            starterPrompt = "starter",
            aggregates = AggregatesSnapshot(
                averages = mapOf("volume" to 2f, "fluency" to 3f),
                trends = emptyMap(),
                wpmDelta = null,
                topFillers = emptyList(),
            ),
        )
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue("fallback must succeed", result.isSuccess)
        val overview = result.getOrThrow()
        // Lowest average dimension is volume (2.0) — fallback should pick it.
        assertEquals("volume", overview.priorityFocus)
    }

    @Test
    fun `final overview — runStructured throws, falls back to deterministic narrative`() = runTest {
        val analyzer = object : ConversationJobHandler.Analyzer by noopAnalyzer() {
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                throw RuntimeException("engine crash")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.FinalOverview(
            turns = emptyList(),
            starterPrompt = "starter",
            aggregates = AggregatesSnapshot(emptyMap(), emptyMap(), null, emptyList()),
        )
        handler.handle(job)
        val result = job.deferred.await()
        assertTrue("thrown exception must not propagate — fallback returns success", result.isSuccess)
    }

    @Test
    fun `final overview — CancellationException rethrown`() = runTest {
        val analyzer = object : ConversationJobHandler.Analyzer by noopAnalyzer() {
            override suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
                throw CancellationException("overview cancelled")
        }
        val handler = ConversationJobHandler(analyzer)
        val job = InferenceJob.FinalOverview(
            turns = emptyList(),
            starterPrompt = "starter",
            aggregates = AggregatesSnapshot(emptyMap(), emptyMap(), null, emptyList()),
        )
        var caughtCancellation = false
        try {
            handler.handle(job)
        } catch (e: CancellationException) {
            caughtCancellation = true
        }
        assertTrue("CancellationException must be rethrown", caughtCancellation)
        val result = job.deferred.await()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is CancellationException)
    }
}
