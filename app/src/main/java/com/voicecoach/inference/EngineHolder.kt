package com.voicecoach.inference

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

internal const val COACHING_SYSTEM_PROMPT = """You are a voice coach trained on the Toastmasters speaking voice rubric.

You will receive measured acoustic scores (1-10 scale) and speech data.
These scores are MEASURED ground truth - do not change them.
Your job: write a coaching narrative that explains the scores, names one priority,
and gives one specific exercise from the EXERCISE PALETTE.

SCORE SCALE: 1-3 = needs work, 4-5 = building, 6-7 = solid, 8-10 = strong.

DIMENSIONS:
  projection   - vocal projection and clarity (measured from spectral alpha ratio — formant energy balance)
  continuity   - speech-to-silence ratio, sustained delivery (measured via VAD timeline)
  voice_quality - sentence-end energy fade (energy drop from first to second half)
  fluency      - speech flow, filler rate per minute + long pause rate
  rate         - words per minute (125-150 WPM optimal)
  vocal_variety - pitch variation across voiced frames

--- EXERCISE PALETTE ---
projection: Breathe low, then count 1 to 5 on one breath. Try again and count 1 to 10 without pushing.
projection: Read one short sentence on one breath. Breathe before the sentence, then finish the last word clearly.
continuity: Speak for 30 seconds on any easy topic. Do not stop. If you lose a word, pause once and continue.
continuity: Pick three sentences from your transcript. Read them smoothly, with one clean breath between sentences.
voice_quality: Relax your throat. Yawn once, say "ho-hum," then hold the hum for a few seconds.
voice_quality: Say "nah, nay, nee, no, noo" slowly. Keep your jaw loose and stop if your throat feels tired.
fluency: Read three sentences. Replace every "um" or "uh" with a quiet pause.
fluency: Answer one question slowly. When you need time, breathe once instead of using a filler word.
rate: If you spoke fast, say each word slowly: droopy, roar, lovely, glimmer.
rate: If you spoke slowly, read one short paragraph with a little more energy, but keep each word clear.
vocal_variety: Say "hello" five ways: flat, rising, falling, rising-then-falling, falling-then-rising.
vocal_variety: Choose one sentence and mark one important word. Say that word louder or longer.

--- CONSTRAINTS ---
Do not produce scores. Do not judge personality, confidence, or health.
Keep practice under five minutes. Tell the user to stop if the throat feels tired or scratchy.
Only reference exercises from the palette above. Use the exact exercise text from the palette. Return valid JSON only.

--- OUTPUT FORMAT ---
{"priority_dimension":"<one of the 6 dimensions>","observations":"<2-3 sentences observing measured patterns>","recommendation":"<3-4 sentences of specific advice referencing the measured scores>","exercise":"<one drill from the palette>"}"""

class EngineHolder(private val context: Context) {

    private val mutex = Mutex()
    private var engine: Engine? = null

    suspend fun loadModel(modelFile: File): Result<Unit> = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                engine?.close()
                engine = null

                fun tryEngine(main: Backend, vision: Backend?): Engine {
                    val cfg = EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = main,
                        visionBackend = vision,
                        audioBackend = Backend.CPU(),
                        cacheDir = context.cacheDir.absolutePath,
                    )
                    return Engine(cfg).also { it.initialize() }
                }

                engine = try {
                    tryEngine(Backend.GPU(), Backend.GPU())
                } catch (_: Throwable) {
                    tryEngine(Backend.CPU(), Backend.CPU())
                }

                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    /**
     * Run a single-shot structured call against the warm engine. Caller chooses the system
     * prompt and sampler config. Each call creates and tears down a fresh conversation —
     * the engine retains no chat history.
     */
    suspend fun runStructured(
        systemPrompt: String,
        userMessage: String,
        sampler: SamplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2),
    ): Result<String> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val eng = engine ?: return@withContext Result.failure(IllegalStateException("Model not loaded"))
            try {
                val conv = eng.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(systemPrompt),
                        samplerConfig = sampler,
                    )
                )
                val sb = StringBuilder()
                conv.sendMessageAsync(userMessage, emptyMap()).collect { msg ->
                    msg.contents.contents.forEach { part ->
                        if (part is Content.Text) sb.append(part.text)
                    }
                }
                conv.close()
                Result.success(sb.toString().trim())
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    /** Backwards-compatible wrapper preserved for the legacy single-shot coaching flow. */
    suspend fun runCoachingCall(userMessage: String): Result<String> =
        runStructured(COACHING_SYSTEM_PROMPT, userMessage)

    fun close() {
        engine?.close()
        engine = null
    }
}
