package com.voicecoach.pipeline

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Process
import android.util.Log
import be.tarsos.dsp.pitch.Yin
import be.tarsos.dsp.util.fft.FFT
import be.tarsos.dsp.util.fft.HannWindow
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineStream
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.voicecoach.inference.AsrModelManager
import com.voicecoach.inference.EngineHolder
import com.voicecoach.inference.ModelManager
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.log2
import kotlin.math.sqrt

private const val TAG = "VoiceAnalyzer"
private const val ASR_SAMPLE_RATE = 16000
private val PREFERRED_CAPTURE_RATES = listOf(48000, 44100, ASR_SAMPLE_RATE)
private const val RECORD_SECONDS = 60
private const val MAX_IMPORT_SECONDS = 300
private const val MAX_ZERO_READS = 250
private const val VAD_WINDOW = 512
private const val MERGE_GAP_MS = 800L  // merge VAD segments separated by less than this
private const val MAX_CHUNK_SEC = 60
private const val LOW_VOICED_FRAME_PCT = 20f

private val HIGH_CONFIDENCE_FILLERS = listOf(
    "um", "uh", "you know", "sort of",
)

data class SentenceResult(
    val index: Int,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val pitchMean: Float,
    val pitchIqr: Float,
    val voicedFrameCount: Int,
    val pitchFrameCount: Int,
    val voicedFramePct: Float,
    val rms: Float,
    val energyFade: Float,
    val wpm: Float,
    val pauseBeforeMs: Long,
    val alphaRatioDb: Float = 0f,
)

data class CoachingReport(
    val sentences: List<SentenceResult>,
    val transcript: String,
    val fillers: Map<String, Int>,
    val overallWpm: Float,
    val speechSegments: Int,
    val gemmaJson: String,
    val scores: Map<String, Int>,
    val scoreReasons: Map<String, String>,
    val scoreConfidences: Map<String, String>,
    val priorityDimension: String,
    val observations: String,
    val exercise: String,
    val recommendation: String,
    val avgPauseMs: Long,
    val longPauseCount: Int,
    val speechRatio: Float,
    val voicedFramePct: Float,
    val volumeVariation: Float,
    val audioProcessing: AudioProcessingDiagnostics,
    val processingMs: Long,
)

data class CapturedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
)

data class AudioProcessingDiagnostics(
    val inputSampleRate: Int,
    val inputSamples: Int,
    val analysisSampleRate: Int,
    val analysisSamples: Int,
    val asrSampleRate: Int,
    val signalToNoiseDb: Float,
)

private data class PitchStats(
    val medianHz: Float,
    val iqrSemitones: Float,
    val voicedFrameCount: Int,
    val totalFrameCount: Int,
) {
    val voicedFramePct: Float =
        if (totalFrameCount > 0) voicedFrameCount * 100f / totalFrameCount else 0f
}

private data class ScoreDeliveryResult(
    val scores: Map<String, Int>,
    val reasons: Map<String, String>,
    val confidences: Map<String, String>,
)

private data class AcousticSummary(
    val signalRms: Float,
    val adjustedRms: Float,
    val volumeVariation: Float,
    val pitchIqr: Float,
    val voicedFramePct: Float,
    val energyFade: Float,
    val noiseFloor: Float,
) {
    val signalToNoiseDb: Float = computeSignalToNoiseDb(signalRms, noiseFloor)
}

internal data class ParsedReport(
    val priority: String,
    val observations: String,
    val exercise: String,
    val recommendation: String,
)

internal data class TimestampedWord(
    val text: String,
    val timestampSec: Float,
    val durationSec: Float = 0f,
) {
    val endSec: Float get() = timestampSec + durationSec
}

private data class TranscriptionResult(
    val text: String,
    val tokens: List<String>,
    val timestamps: List<Float>,
    val durations: List<Float> = emptyList(),
)

internal data class SentenceSpan(
    val words: List<TimestampedWord>,
    val startSec: Float,
    val endSec: Float,
) {
    val text: String get() = words.joinToString(" ") { it.text }
    val wordCount: Int get() = words.size
    val durationSec: Float get() = endSec - startSec
}

private data class AudioRecordHandle(
    val recorder: AudioRecord,
    val sampleRate: Int,
    val minBufferSize: Int,
)

internal fun mergeTokensToWords(
    tokens: List<String>,
    timestamps: List<Float>,
    durations: List<Float> = emptyList(),
): List<TimestampedWord> {
    val words = mutableListOf<TimestampedWord>()
    val hasDurations = durations.isNotEmpty()
    var currentText = ""
    var currentTimestamp = 0f
    var currentEndSec = 0f
    val count = minOf(tokens.size, timestamps.size)

    fun flushCurrent() {
        if (currentText.isNotBlank()) {
            val wordDuration = if (hasDurations) (currentEndSec - currentTimestamp).coerceAtLeast(0f) else 0f
            words.add(TimestampedWord(currentText, currentTimestamp, wordDuration))
        }
        currentText = ""
    }

    for (i in 0 until count) {
        val raw = tokens[i]
        val startsWord = raw.startsWith(" ") || raw.startsWith("\u2581")
        val cleaned = raw.replace('\u2581', ' ').trim()
        if (cleaned.isBlank()) continue

        if (startsWord || currentText.isBlank()) {
            flushCurrent()
            currentText = cleaned
            currentTimestamp = timestamps[i]
            if (hasDurations) currentEndSec = timestamps[i] + durations.getOrElse(i) { 0f }
        } else {
            currentText += cleaned
            if (hasDurations) currentEndSec = timestamps[i] + durations.getOrElse(i) { 0f }
        }
    }
    flushCurrent()
    return words
}

internal fun assignWordsToSegments(
    segments: List<VadSegment>,
    words: List<TimestampedWord>,
): List<List<TimestampedWord>> {
    if (segments.isEmpty()) return emptyList()
    val assigned = List(segments.size) { mutableListOf<TimestampedWord>() }
    val ranges = mutableListOf<Pair<Float, Float>>()
    var cursorSec = 0f

    segments.forEach { segment ->
        val start = cursorSec
        val end = start + segment.samples.size.toFloat() / ASR_SAMPLE_RATE
        ranges.add(start to end)
        cursorSec = end
    }

    words.forEach { word ->
        val segmentIndex = ranges.indexOfFirst { (start, end) ->
            word.timestampSec >= start && word.timestampSec < end
        }.let { found ->
            when {
                found >= 0 -> found
                word.timestampSec < ranges.first().first -> 0
                else -> ranges.lastIndex
            }
        }
        assigned[segmentIndex].add(word)
    }
    return assigned
}

internal fun distributeTextProportionally(
    text: String,
    segments: List<VadSegment>,
): List<List<String>> {
    val words = text.trim().split("\\s+".toRegex()).filter { it.isNotEmpty() }
    if (segments.isEmpty()) return emptyList()
    if (words.isEmpty()) return List(segments.size) { emptyList() }

    val totalSamples = segments.sumOf { it.samples.size }.toFloat()
    val assigned = mutableListOf<List<String>>()
    var wordOffset = 0

    segments.forEachIndexed { index, segment ->
        val isLast = index == segments.lastIndex
        val wordCount = if (isLast) {
            words.size - wordOffset
        } else {
            (words.size * (segment.samples.size / totalSamples)).toInt().coerceAtLeast(0)
        }
        assigned.add(words.drop(wordOffset).take(wordCount))
        wordOffset += wordCount
    }
    return assigned
}

internal fun splitWordsIntoSentences(words: List<TimestampedWord>): List<SentenceSpan> {
    if (words.isEmpty()) return emptyList()
    val result = mutableListOf<SentenceSpan>()
    val buffer = mutableListOf<TimestampedWord>()

    for (word in words) {
        buffer.add(word)
        if (word.text.endsWith('.') || word.text.endsWith('?') || word.text.endsWith('!')) {
            val startSec = buffer.first().timestampSec
            val last = buffer.last()
            val endSec = if (last.durationSec > 0f) last.endSec else last.timestampSec + 0.3f
            result.add(SentenceSpan(buffer.toList(), startSec, endSec))
            buffer.clear()
        }
    }
    if (buffer.isNotEmpty()) {
        val startSec = buffer.first().timestampSec
        val last = buffer.last()
        val endSec = if (last.durationSec > 0f) last.endSec else last.timestampSec + 0.3f
        result.add(SentenceSpan(buffer.toList(), startSec, endSec))
    }
    return result
}

internal fun applySentenceSafeguards(
    sentences: List<SentenceSpan>,
    minWords: Int = 3,
    minDurationSec: Float = 1.5f,
    maxDurationSec: Float = 12f,
): List<SentenceSpan> {
    if (sentences.isEmpty()) return emptyList()

    // Pass 1: merge short sentences forward (or backward if last)
    val merged = mutableListOf<SentenceSpan>()
    var pending: SentenceSpan? = null

    for (span in sentences) {
        pending = if (pending == null) {
            span
        } else {
            // Merge pending into current
            val combined = SentenceSpan(pending.words + span.words, pending.startSec, span.endSec)
            combined
        }
        // Keep pending if it's still too short, flush otherwise
        if (pending.wordCount >= minWords || pending.durationSec >= minDurationSec) {
            merged.add(pending)
            pending = null
        }
    }
    if (pending != null) {
        if (merged.isNotEmpty()) {
            // Merge backward into previous
            val prev = merged.removeAt(merged.size - 1)
            merged.add(SentenceSpan(prev.words + pending.words, prev.startSec, pending.endSec))
        } else {
            merged.add(pending)
        }
    }

    // Pass 2: split sentences that are too long, at the largest inter-word gap
    val result = mutableListOf<SentenceSpan>()
    for (span in merged) {
        if (span.durationSec <= maxDurationSec || span.words.size < 2) {
            result.add(span)
            continue
        }
        // Find the largest gap between consecutive word starts
        var maxGap = -1f
        var splitAfterIndex = span.words.size / 2 - 1
        for (i in 0 until span.words.size - 1) {
            val gap = span.words[i + 1].timestampSec - span.words[i].timestampSec
            if (gap > maxGap) {
                maxGap = gap
                splitAfterIndex = i
            }
        }
        val firstWords = span.words.subList(0, splitAfterIndex + 1)
        val secondWords = span.words.subList(splitAfterIndex + 1, span.words.size)
        val firstLast = firstWords.last()
        val firstEnd = if (firstLast.durationSec > 0f) firstLast.endSec else firstLast.timestampSec + 0.3f
        result.add(SentenceSpan(firstWords, span.startSec, firstEnd))
        result.add(SentenceSpan(secondWords, secondWords.first().timestampSec, span.endSec))
    }
    return result
}

internal fun mapChunkLocalSecToAbsoluteSample(
    chunkLocalSec: Float,
    segments: List<VadSegment>,
): Int {
    if (segments.isEmpty()) return 0
    var localCursor = 0f
    for (seg in segments) {
        val segDurationSec = seg.samples.size.toFloat() / ASR_SAMPLE_RATE
        val localEnd = localCursor + segDurationSec
        if (chunkLocalSec < localEnd || seg === segments.last()) {
            val offsetSamples = ((chunkLocalSec - localCursor) * ASR_SAMPLE_RATE)
                .roundToInt()
                .coerceIn(0, seg.samples.size)
            return seg.startSample + offsetSamples
        }
        localCursor = localEnd
    }
    val last = segments.last()
    return last.startSample + last.samples.size
}

internal fun extractSentenceAudio(
    sentence: SentenceSpan,
    chunkSegments: List<VadSegment>,
    nativeSamples: FloatArray,
    nativeSampleRate: Int,
): FloatArray {
    val absStartAsr = mapChunkLocalSecToAbsoluteSample(sentence.startSec, chunkSegments)
    val absEndAsr = mapChunkLocalSecToAbsoluteSample(sentence.endSec, chunkSegments)
    val nativeStart = (absStartAsr.toDouble() * nativeSampleRate / ASR_SAMPLE_RATE)
        .roundToInt()
        .coerceIn(0, nativeSamples.size)
    val nativeEnd = (absEndAsr.toDouble() * nativeSampleRate / ASR_SAMPLE_RATE)
        .roundToInt()
        .coerceIn(nativeStart, nativeSamples.size)
    return nativeSamples.copyOfRange(nativeStart, nativeEnd)
}

internal fun computeScoreConfidences(
    segmentCount: Int,
    totalVoicedFrames: Int,
    voicedFramePct: Float,
    signalToNoiseDb: Float = 30f,
): Map<String, String> {
    val segmentConfidence = when {
        segmentCount >= 5 -> "High"
        segmentCount >= 2 -> "Medium"
        else -> "Low"
    }
    val voicedConfidence = when {
        totalVoicedFrames >= 30 && voicedFramePct >= 20f -> "High"
        totalVoicedFrames >= 10 && voicedFramePct >= 10f -> "Medium"
        else -> "Low"
    }
    val snrConfidence = when {
        signalToNoiseDb >= 15f -> "High"
        signalToNoiseDb >= 8f -> "Medium"
        else -> "Low"
    }
    val pitchSensitiveConfidence = lowerConfidence(segmentConfidence, voicedConfidence)
    return mapOf(
        "projection" to lowerConfidence(segmentConfidence, snrConfidence),
        "continuity" to segmentConfidence,
        "voice_quality" to lowerConfidence(segmentConfidence, snrConfidence),
        "fluency" to segmentConfidence,
        "rate" to segmentConfidence,
        "vocal_variety" to pitchSensitiveConfidence,
    )
}

internal fun computeSignalToNoiseDb(signalRms: Float, noiseFloor: Float): Float {
    if (noiseFloor <= 0f) return 30f
    if (signalRms <= 0f) return 0f
    return 20f * log10(signalRms / noiseFloor)
}

private fun lowerConfidence(first: String, second: String): String {
    val rank = mapOf("Low" to 0, "Medium" to 1, "High" to 2)
    return if (rank.getValue(first) <= rank.getValue(second)) first else second
}

internal fun computeWpmVariation(sentences: List<SentenceResult>): Float {
    val wpms = sentences.map { it.wpm }.filter { it > 0f }
    if (wpms.size < 3) return 0f  // not enough data to judge consistency
    val mean = wpms.average().toFloat()
    if (mean <= 0f) return 0f
    val stddev = sqrt(wpms.map { (it - mean) * (it - mean) }.average().toFloat())
    return stddev / mean
}

internal fun scoreRate(overallWpm: Float, wpmVariation: Float = 0f): Int {
    val baseScore = when {
        overallWpm < 80 || overallWpm > 220  -> 1
        overallWpm < 90 || overallWpm > 200  -> 2
        overallWpm < 100 || overallWpm > 185 -> 3
        overallWpm < 108 || overallWpm > 172 -> 4
        overallWpm < 115 || overallWpm > 160 -> 5
        overallWpm < 120 || overallWpm > 155 -> 6
        overallWpm < 125 || overallWpm > 150 -> 7
        overallWpm < 128 || overallWpm > 147 -> 8
        overallWpm < 132 || overallWpm > 142 -> 9
        else -> 10  // 132-142 WPM sweet spot
    }
    // Rate variation gate: 9-10 requires consistent pacing (low CV across sentences)
    if (baseScore >= 9 && wpmVariation > 0.25f) return 8  // inconsistent pace caps at 8
    return baseScore
}

internal fun computeSpeechRatio(segments: List<VadSegment>): Float {
    if (segments.isEmpty()) return 0f
    val firstStart = segments.first().startSample
    val lastEnd = segments.last().let { it.startSample + it.samples.size }
    val span = lastEnd - firstStart
    if (span <= 0) return 0f
    return (segments.sumOf { it.samples.size }.toFloat() / span).coerceIn(0f, 1f)
}

internal fun scoreContinuity(speechRatio: Float): Int = when {
    speechRatio < 0.15f -> 1
    speechRatio < 0.25f -> 2
    speechRatio < 0.35f -> 3
    speechRatio < 0.45f -> 4
    speechRatio < 0.55f -> 5
    speechRatio < 0.62f -> 6
    speechRatio < 0.70f -> 7
    speechRatio < 0.78f -> 8
    speechRatio > 0.97f -> 7   // no pauses at all — rushed delivery
    speechRatio > 0.93f -> 8   // minimal pauses
    speechRatio > 0.88f -> 9   // slightly too continuous
    else -> 10                  // 78-88% speech = optimal pause balance
}

internal fun scoreProjection(alphaRatioDb: Float): Int = when {
    alphaRatioDb < -24f -> 1
    alphaRatioDb < -21f -> 2
    alphaRatioDb < -18f -> 3
    alphaRatioDb < -15f -> 4   // whisper/far from phone
    alphaRatioDb < -12f -> 5   // normal conversation
    alphaRatioDb < -9f  -> 6   // engaged conversational
    alphaRatioDb < -7f  -> 7   // deliberate projection
    alphaRatioDb < -5f  -> 8   // strong projection
    alphaRatioDb < -3f  -> 9   // commanding
    else -> 10                  // maximal projection
}

internal fun scoreVoiceQuality(avgEnergyFade: Float): Int = when {
    avgEnergyFade > 0.75f -> 1
    avgEnergyFade > 0.62f -> 2
    avgEnergyFade > 0.50f -> 3
    avgEnergyFade > 0.40f -> 4
    avgEnergyFade > 0.32f -> 5
    avgEnergyFade > 0.25f -> 6
    avgEnergyFade > 0.18f -> 7
    avgEnergyFade > 0.12f -> 8
    avgEnergyFade > 0.06f -> 9
    else -> 10
}

internal fun scoreVocalVariety(avgPitchIqr: Float): Int {
    val effectiveIqr = avgPitchIqr.coerceAtMost(12f)
    return when {
        effectiveIqr < 0.5f -> 1
        effectiveIqr < 1.0f -> 2
        effectiveIqr < 1.5f -> 3
        effectiveIqr < 2.0f -> 4   // monotone conversation
        effectiveIqr < 3.0f -> 5   // normal untrained
        effectiveIqr < 4.0f -> 6
        effectiveIqr < 5.0f -> 7   // deliberate variation
        effectiveIqr < 6.5f -> 8   // trained speaker
        effectiveIqr < 8.0f -> 9
        else -> 10                  // professional storyteller
    }
}

internal data class FluencyScore(
    val score: Int,
    val fillersPerMin: Float,
    val longPauses: Int,
    val longPausesPerMin: Float,
)

internal fun scoreFluency(
    totalFillers: Int,
    totalSpeechSec: Float,
    longPauses: Int,
): FluencyScore {
    val fillersPerMin = if (totalSpeechSec > 0) totalFillers * 60f / totalSpeechSec else 0f
    val longPausesPerMin = if (totalSpeechSec > 0) longPauses * 60f / totalSpeechSec else 0f
    val fillerScore = when {
        fillersPerMin > 18f  -> 1
        fillersPerMin > 12f  -> 2
        fillersPerMin > 8f   -> 3
        fillersPerMin > 6f   -> 4
        fillersPerMin > 4f   -> 5   // normal untrained
        fillersPerMin > 2.5f -> 6
        fillersPerMin > 1.5f -> 7
        fillersPerMin > 0.8f -> 8   // trained
        fillersPerMin > 0.3f -> 9
        else -> 10                   // essentially filler-free
    }
    val pauseScore = when {
        longPausesPerMin > 25f -> 1
        longPausesPerMin > 18f -> 2
        longPausesPerMin > 12f -> 3
        longPausesPerMin > 8f  -> 4
        longPausesPerMin > 5f  -> 5
        longPausesPerMin > 3f  -> 6
        longPausesPerMin > 1.5f -> 7
        longPausesPerMin > 0.8f -> 8
        longPausesPerMin > 0.3f -> 9
        else -> 10
    }
    return FluencyScore(
        score = (fillerScore + pauseScore + 1) / 2,
        fillersPerMin = fillersPerMin,
        longPauses = longPauses,
        longPausesPerMin = longPausesPerMin,
    )
}

internal fun detectHighConfidenceFillers(transcript: String): Map<String, Int> {
    val lower = transcript.lowercase()
    return HIGH_CONFIDENCE_FILLERS
        .mapNotNull { filler ->
            val count = "\\b${Regex.escape(filler)}\\b".toRegex().findAll(lower).count()
            if (count > 0) filler to count else null
        }
        .sortedByDescending { it.second }
        .toMap()
}

internal fun estimateNoiseFloorPercentileFallback(
    samples: FloatArray,
    frameSize: Int = 1024,
): Float {
    val energies = mutableListOf<Float>()
    var offset = 0
    while (offset + frameSize <= samples.size) {
        energies.add(computeRms(samples.copyOfRange(offset, offset + frameSize)))
        offset += frameSize
    }
    if (energies.size < 10) return 0f
    energies.sort()
    return energies[energies.size / 10]
}

internal fun estimateNoiseFloorVadAware(
    samples: FloatArray,
    segments: List<VadSegment>,
    sampleRate: Int,
    frameSize: Int = 1024,
): Float {
    // Build sorted list of [start, end) speech regions for binary-search membership test
    val speechRegions = segments.map { it.startSample to (it.startSample + it.samples.size) }
        .sortedBy { it.first }

    fun isSpeech(midpoint: Int): Boolean {
        var lo = 0; var hi = speechRegions.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val (start, end) = speechRegions[mid]
            when {
                midpoint < start -> hi = mid - 1
                midpoint >= end  -> lo = mid + 1
                else             -> return true
            }
        }
        return false
    }

    val silenceEnergies = mutableListOf<Float>()
    var offset = 0
    while (offset + frameSize <= samples.size) {
        if (!isSpeech(offset + frameSize / 2)) {
            silenceEnergies.add(computeRms(samples.copyOfRange(offset, offset + frameSize)))
        }
        offset += frameSize
    }

    if (silenceEnergies.size >= 5) {
        silenceEnergies.sort()
        return silenceEnergies[silenceEnergies.size / 2] // median of silence frames
    }

    // Fallback: use quietest edges (first/last 50ms) of each VAD segment
    val edgeSamples = maxOf(1, sampleRate * 50 / 1000)
    val edgeEnergies = mutableListOf<Float>()
    for (seg in segments) {
        val segSamples = seg.samples
        if (segSamples.size >= edgeSamples * 2) {
            edgeEnergies.add(computeRms(segSamples.copyOfRange(0, edgeSamples)))
            edgeEnergies.add(computeRms(segSamples.copyOfRange(segSamples.size - edgeSamples, segSamples.size)))
        }
    }
    if (edgeEnergies.isNotEmpty()) return edgeEnergies.min()

    return estimateNoiseFloorPercentileFallback(samples)
}

internal fun computeRms(samples: FloatArray): Float {
    if (samples.isEmpty()) return 0f
    return sqrt(samples.map { it * it }.average()).toFloat()
}

internal fun computeAlphaRatio(samples: FloatArray, sampleRate: Int): Float {
    val frameSize = if (sampleRate >= 44100) 2048 else 512
    if (samples.size < frameSize) return 0f

    val fft = FFT(frameSize)
    val window = HannWindow()
    val hopSize = frameSize / 2
    val hzPerBin = sampleRate.toFloat() / frameSize

    val lowBandStart = (50f / hzPerBin).toInt().coerceAtLeast(1)
    val lowBandEnd = (1000f / hzPerBin).toInt()
    val highBandStart = (1000f / hzPerBin).toInt()
    val highBandEnd = minOf((5000f / hzPerBin).toInt(), frameSize / 2 - 1)

    var totalLowPower = 0.0
    var totalHighPower = 0.0
    var frameCount = 0
    var offset = 0

    while (offset + frameSize <= samples.size) {
        val frame = samples.copyOfRange(offset, offset + frameSize)
        window.apply(frame)
        fft.forwardTransform(frame)
        // TarsosDSP FFT output: interleaved [re0, im0, re1, im1, ...]
        var lowPower = 0f
        for (bin in lowBandStart..lowBandEnd) {
            val re = frame[2 * bin]
            val im = frame[2 * bin + 1]
            lowPower += re * re + im * im
        }
        var highPower = 0f
        for (bin in highBandStart..highBandEnd) {
            val re = frame[2 * bin]
            val im = frame[2 * bin + 1]
            highPower += re * re + im * im
        }
        totalLowPower += lowPower
        totalHighPower += highPower
        frameCount++
        offset += hopSize
    }

    if (frameCount == 0 || totalLowPower <= 0.0) return 0f
    return (10.0 * log10(totalHighPower / totalLowPower)).toFloat()
}

internal fun preferredAudioSources(supportsUnprocessed: Boolean): List<Int> =
    if (supportsUnprocessed) {
        listOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
    } else {
        listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
    }

internal fun normalizeAmplitudeForAsr(samples: FloatArray, targetRms: Float = 0.08f): FloatArray {
    val rms = computeRms(samples)
    if (rms < 0.001f) return samples  // silence - don't amplify noise
    val gain = (targetRms / rms).coerceAtMost(4f)  // cap at 4x to prevent clipping
    return FloatArray(samples.size) { i -> (samples[i] * gain).coerceIn(-1f, 1f) }
}

internal fun preferredCaptureRates(): List<Int> = PREFERRED_CAPTURE_RATES

internal fun resampleAudio(samples: FloatArray, sourceRate: Int, targetRate: Int): FloatArray {
    require(sourceRate > 0) { "sourceRate must be positive" }
    require(targetRate > 0) { "targetRate must be positive" }
    if (sourceRate == targetRate || samples.isEmpty()) return samples.copyOf()

    val outputLength = ((samples.size.toLong() * targetRate) / sourceRate).toInt().coerceAtLeast(1)
    val ratio = sourceRate.toDouble() / targetRate.toDouble()
    val cutoff = 0.5 * minOf(1.0, targetRate.toDouble() / sourceRate.toDouble())
    val radius = 16
    val output = FloatArray(outputLength)

    for (i in output.indices) {
        val center = i * ratio
        val base = center.roundToInt()
        var sum = 0.0
        var weightSum = 0.0
        for (tap in -radius..radius) {
            val sourceIndex = base + tap
            if (sourceIndex !in samples.indices) continue
            val x = sourceIndex - center
            val sincArg = 2.0 * cutoff * x
            val sinc = if (kotlin.math.abs(sincArg) < 1e-9) {
                1.0
            } else {
                sin(PI * sincArg) / (PI * sincArg)
            }
            val window = 0.5 + 0.5 * cos(PI * x / (radius + 1))
            val weight = 2.0 * cutoff * sinc * window
            sum += samples[sourceIndex] * weight
            weightSum += weight
        }
        output[i] = if (weightSum != 0.0) (sum / weightSum).toFloat().coerceIn(-1f, 1f) else 0f
    }

    return output
}

internal fun mapAsrSegmentToNative(
    segment: VadSegment,
    nativeSamples: FloatArray,
    nativeSampleRate: Int,
): VadSegment {
    val nativeStart = (segment.startSample.toDouble() * nativeSampleRate / ASR_SAMPLE_RATE)
        .roundToInt()
        .coerceIn(0, nativeSamples.size)
    val nativeEnd = ((segment.startSample + segment.samples.size).toDouble() * nativeSampleRate / ASR_SAMPLE_RATE)
        .roundToInt()
        .coerceIn(nativeStart, nativeSamples.size)
    return VadSegment(nativeStart, nativeSamples.copyOfRange(nativeStart, nativeEnd))
}

class VoiceAnalyzer(private val context: Context) {

    private val engine = EngineHolder(context)

    /**
     * Load the Gemma model into the analyzer's engine. Used by the conversation flow to keep
     * the engine warm across multiple turns. The single-shot `analyze()` wrapper still does
     * its own cold load/close internally.
     */
    suspend fun loadGemma(): Result<Unit> = withContext(Dispatchers.IO) {
        val modelFile = ModelManager.findModel(context)
            ?: return@withContext Result.failure(IllegalStateException("Gemma model not found"))
        engine.loadModel(modelFile)
    }

    /** Close the warm Gemma engine. No-op if already closed. */
    fun closeGemma() = engine.close()

    /** Run a single-shot structured call with a custom system prompt against the warm engine. */
    suspend fun runStructured(systemPrompt: String, userMessage: String): Result<String> =
        engine.runStructured(systemPrompt, userMessage)

    suspend fun record(
        onProgress: suspend (String, Int) -> Unit,
        maxSeconds: Int = RECORD_SECONDS,
        shouldStop: () -> Boolean = { false },
    ): CapturedAudio {
        val captureDispatcher = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "VoiceCoachAudioCapture")
        }.asCoroutineDispatcher()

        return try {
            withContext(captureDispatcher) {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                recordOnAudioThread(onProgress, shouldStop, maxSeconds)
            }
        } finally {
            captureDispatcher.close()
        }
    }

    private suspend fun recordOnAudioThread(
        onProgress: suspend (String, Int) -> Unit,
        shouldStop: () -> Boolean,
        maxSeconds: Int,
    ): CapturedAudio {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val focusLost = java.util.concurrent.atomic.AtomicBoolean(false)
        val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                focusLost.set(true)
            }
        }
        val focusRequestO: android.media.AudioFocusRequest? =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
            } else {
                null
            }
        @Suppress("DEPRECATION")
        val granted = if (focusRequestO != null) {
            audioManager.requestAudioFocus(focusRequestO) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_VOICE_CALL,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        if (!granted) {
            throw IllegalStateException("Could not get exclusive microphone audio focus. Pause calls or media playback, then try again.")
        }

        var recorder: AudioRecord? = null
        var effects: CaptureEffects? = null
        val wakeLock = (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "VoiceCoach:Recording")
            .apply { setReferenceCounted(false) }
        var started = false
        try {
            val handle = createAudioRecord()
            val sampleRate = handle.sampleRate
            val totalSamples = sampleRate * maxSeconds
            val shorts = ShortArray(totalSamples)
            val minBuf = handle.minBufferSize
            recorder = handle.recorder
            effects = disablePlatformEffects(recorder.audioSessionId)
            wakeLock.acquire((maxSeconds + 5) * 1000L)
            recorder.startRecording()
            started = true
            var offset = 0
            var zeroReads = 0
            while (offset < totalSamples && !shouldStop()) {
                val toRead = minOf((minBuf / 2).coerceAtLeast(1), totalSamples - offset)
                val read = recorder.read(shorts, offset, toRead)
                when {
                    read > 0 -> {
                        offset += read
                        zeroReads = 0
                    }
                    read < 0 -> throw IllegalStateException(
                        "AudioRecord.read() returned error $read — recording was interrupted (call, mic-busy, or HAL crash)"
                    )
                    else -> {
                        zeroReads += 1
                        if (zeroReads >= MAX_ZERO_READS) {
                            throw IllegalStateException("Microphone produced no audio data. Check microphone access and try again.")
                        }
                    }
                }
                if (focusLost.get()) {
                    throw IllegalStateException("Recording interrupted by another audio app (call or media takeover)")
                }
                val sec = offset / sampleRate
                onProgress("Recording... ${sec}s / ${maxSeconds}s", (sec * 100) / maxSeconds)
            }
            return CapturedAudio(
                samples = FloatArray(offset) { i -> shorts[i] / 32768f },
                sampleRate = sampleRate,
            )
        } finally {
            if (started) {
                runCatching { recorder?.stop() }
                    .onFailure { Log.w(TAG, "Failed to stop AudioRecord cleanly", it) }
            }
            effects?.release()
            recorder?.release()
            if (wakeLock.isHeld) runCatching { wakeLock.release() }
                .onFailure { Log.w(TAG, "Failed to release wake lock", it) }
            @Suppress("DEPRECATION")
            if (focusRequestO != null) {
                runCatching { audioManager.abandonAudioFocusRequest(focusRequestO) }
                    .onFailure { Log.w(TAG, "Failed to abandon audio focus (API 26+)", it) }
            } else {
                runCatching { audioManager.abandonAudioFocus(focusListener) }
                    .onFailure { Log.w(TAG, "Failed to abandon audio focus (legacy)", it) }
            }
        }
    }

    private fun createAudioRecord(): AudioRecordHandle {
        val sources = preferredAudioSources(isUnprocessedCaptureSupported())
        var lastFailure: Throwable? = null

        for (sampleRate in preferredCaptureRates()) {
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                Log.w(TAG, "AudioRecord does not support ${sampleRate}Hz mono PCM capture")
                continue
            }
            val bufferSize = maxOf(minBuf, sampleRate * 2)

            for (source in sources) {
                try {
                    val recorder = AudioRecord(
                        source,
                        sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )
                    if (recorder.state == AudioRecord.STATE_INITIALIZED) {
                        Log.i(TAG, "Using audio source ${audioSourceName(source)} at ${sampleRate}Hz")
                        return AudioRecordHandle(recorder, sampleRate, minBuf)
                    }
                    Log.w(TAG, "Audio source ${audioSourceName(source)} failed to initialize at ${sampleRate}Hz")
                    recorder.release()
                } catch (e: RuntimeException) {
                    lastFailure = e
                    Log.w(TAG, "Audio source ${audioSourceName(source)} unavailable at ${sampleRate}Hz", e)
                }
            }
        }

        throw IllegalStateException("No usable microphone audio source is available.", lastFailure)
    }

    private fun isUnprocessedCaptureSupported(): Boolean {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)
            .equals("true", ignoreCase = true)
    }

    private fun disablePlatformEffects(audioSessionId: Int): CaptureEffects {
        val effects = mutableListOf<AudioEffect>()
        disableEffect(
            name = "AGC",
            available = AutomaticGainControl.isAvailable(),
            create = { AutomaticGainControl.create(audioSessionId) },
            effects = effects,
        )
        disableEffect(
            name = "NS",
            available = NoiseSuppressor.isAvailable(),
            create = { NoiseSuppressor.create(audioSessionId) },
            effects = effects,
        )
        disableEffect(
            name = "AEC",
            available = AcousticEchoCanceler.isAvailable(),
            create = { AcousticEchoCanceler.create(audioSessionId) },
            effects = effects,
        )
        return CaptureEffects(effects)
    }

    private fun disableEffect(
        name: String,
        available: Boolean,
        create: () -> AudioEffect?,
        effects: MutableList<AudioEffect>,
    ) {
        if (!available) {
            Log.d(TAG, "$name audio effect unavailable")
            return
        }

        try {
            val effect = create()
            if (effect == null) {
                Log.d(TAG, "$name audio effect not attached to capture session")
                return
            }
            effect.enabled = false
            effects += effect
            Log.i(TAG, "$name audio effect disabled for capture session")
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to disable $name audio effect", e)
        }
    }

    private fun audioSourceName(source: Int): String = when (source) {
        MediaRecorder.AudioSource.UNPROCESSED -> "UNPROCESSED"
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
        MediaRecorder.AudioSource.MIC -> "MIC"
        else -> source.toString()
    }

    private class CaptureEffects(private val effects: List<AudioEffect>) {
        fun release() {
            effects.forEach { effect ->
                runCatching { effect.release() }
                    .onFailure { Log.w(TAG, "Failed to release audio effect", it) }
            }
        }
    }

    suspend fun decodeAudioFile(
        uri: Uri,
        onProgress: suspend (String, Int) -> Unit,
    ): CapturedAudio = withContext(Dispatchers.IO) {
        onProgress("Reading audio file…", 2)

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)

            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    trackIndex = i; inputFormat = fmt; break
                }
            }
            require(trackIndex >= 0) { "No audio track found in file" }
            extractor.selectTrack(trackIndex)

            val mime = inputFormat!!.getString(MediaFormat.KEY_MIME)!!
            val srcSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val srcChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION))
                inputFormat.getLong(MediaFormat.KEY_DURATION) else 0L
            if (durationUs > MAX_IMPORT_SECONDS * 1_000_000L) {
                throw IllegalArgumentException("Audio file is too long (${durationUs / 1_000_000}s). Maximum supported is ${MAX_IMPORT_SECONDS}s.")
            }
            Log.d(TAG, "File: mime=$mime sampleRate=$srcSampleRate channels=$srcChannels durationUs=$durationUs")

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val pcm16 = mutableListOf<Short>()
            val timeoutUs = 10_000L
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(timeoutUs)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val read = extractor.readSampleData(buf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                            if (durationUs > 0) {
                                val pct = (extractor.sampleTime * 8 / durationUs).toInt().coerceIn(0, 8)
                                onProgress("Decoding audio… ${extractor.sampleTime / 1_000_000}s", pct)
                            }
                        }
                    }
                }
                val info = MediaCodec.BufferInfo()
                val outIdx = codec.dequeueOutputBuffer(info, timeoutUs)
                when {
                    outIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(outIdx)!!
                        val shorts = ShortArray(info.size / 2)
                        buf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
                        if (srcChannels == 1) {
                            shorts.forEach { pcm16.add(it) }
                        } else {
                            var i = 0
                            while (i + srcChannels - 1 < shorts.size) {
                                var sum = 0L
                                for (ch in 0 until srcChannels) sum += shorts[i + ch]
                                pcm16.add((sum / srcChannels).toShort())
                                i += srcChannels
                            }
                        }
                        val maxDecodedSamples = srcSampleRate * MAX_IMPORT_SECONDS
                        if (pcm16.size > maxDecodedSamples) {
                            throw IllegalArgumentException("Audio file is too long. Maximum supported is ${MAX_IMPORT_SECONDS}s.")
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                }
            }

            val samples = FloatArray(pcm16.size) { i -> pcm16[i] / 32768f }
            onProgress("Decoded ${samples.size / srcSampleRate}s of audio", 10)
            Log.d(TAG, "Decoded ${samples.size} samples @ ${srcSampleRate}Hz (${samples.size / srcSampleRate}s)")
            CapturedAudio(samples, srcSampleRate)
        } finally {
            runCatching { codec?.stop() }.onFailure { Log.w(TAG, "codec.stop failed", it) }
            runCatching { codec?.release() }.onFailure { Log.w(TAG, "codec.release failed", it) }
            runCatching { extractor.release() }.onFailure { Log.w(TAG, "extractor.release failed", it) }
        }
    }

    /**
     * Thin wrapper around the three pipeline stages. Preserves the legacy single-shot flow:
     * caller passes raw audio, this loads Gemma, runs decode → transcribe → score+coach, then
     * unloads Gemma. The conversation flow uses the three stage methods directly and manages
     * engine lifecycle externally via the foreground service.
     */
    suspend fun analyze(
        audio: CapturedAudio,
        onProgress: suspend (String, Int) -> Unit,
    ): Result<CoachingReport> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        try {
            val vad = decodeAndVad(audio, onProgress).getOrElse { return@withContext Result.failure(it) }
            val tx = transcribe(vad, onProgress).getOrElse { return@withContext Result.failure(it) }

            onProgress("Loading Gemma model…", 60)
            val modelFile = ModelManager.findModel(context)
                ?: return@withContext Result.failure(IllegalStateException("Gemma model not found"))
            engine.loadModel(modelFile)
            try {
                scoreAndCoach(vad, tx, onProgress, startedAtMs = startMs)
            } finally {
                engine.close()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Pipeline failed", t)
            Result.failure(t)
        }
    }

    /** Stage 1: validate ASR readiness, resample to 16 kHz, run VAD, merge to ASR chunks. */
    internal suspend fun decodeAndVad(
        audio: CapturedAudio,
        onProgress: suspend (String, Int) -> Unit,
    ): Result<VadOutput> = withContext(Dispatchers.IO) {
        try {
            if (!AsrModelManager.isReady(context)) {
                return@withContext Result.failure(IllegalStateException("ASR model not downloaded"))
            }

            onProgress("Running VAD…", 10)
            val nativeSamples = audio.samples
            val nativeSampleRate = audio.sampleRate
            val asrSamples = resampleAudio(nativeSamples, nativeSampleRate, ASR_SAMPLE_RATE)
            Log.d(TAG, "Analysis audio: ${audio.samples.size}@${audio.sampleRate}Hz → asr=${asrSamples.size}@${ASR_SAMPLE_RATE}Hz")
            val segments = runVad(asrSamples)
            Log.d(TAG, "VAD found ${segments.size} segments")

            if (segments.isEmpty()) return@withContext Result.failure(
                IllegalStateException("No speech detected — try speaking louder or closer to mic")
            )

            val chunks = mergeSegmentsForAsr(segments)
            Log.d(TAG, "Merged into ${chunks.size} ASR chunks from ${segments.size} VAD segments")

            Result.success(
                VadOutput(
                    asrSamples = asrSamples,
                    segments = segments,
                    chunks = chunks,
                    nativeSamples = nativeSamples,
                    nativeSampleRate = nativeSampleRate,
                    inputSampleRate = audio.sampleRate,
                    inputSamples = audio.samples.size,
                )
            )
        } catch (t: Throwable) {
            Log.e(TAG, "decodeAndVad failed", t)
            Result.failure(t)
        }
    }

    /** Stage 2: run ASR on each chunk, split into sentences, compute per-sentence metrics. */
    internal suspend fun transcribe(
        vad: VadOutput,
        onProgress: suspend (String, Int) -> Unit,
    ): Result<TranscriptionOutput> = withContext(Dispatchers.IO) {
        try {
            onProgress("Transcribing ${vad.segments.size} segments…", 20)
            Log.d(TAG, "transcribe: building recognizer")
            val recognizer = buildRecognizer()
            Log.d(TAG, "transcribe: recognizer built")
            val sentences = mutableListOf<SentenceResult>()
            var segIndex = 0

            try {
                vad.chunks.forEachIndexed { idx, chunk ->
                    Log.d(TAG, "transcribe: chunk ${idx + 1}/${vad.chunks.size}, ${chunk.mergedSamples.size} samples")
                    val transcription = transcribeSegment(recognizer, normalizeAmplitudeForAsr(chunk.mergedSamples))
                    val timestampedWords = mergeTokensToWords(
                        transcription.tokens,
                        transcription.timestamps,
                        transcription.durations,
                    )

                    if (timestampedWords.isNotEmpty()) {
                        val rawSpans = splitWordsIntoSentences(timestampedWords)
                        val spans = applySentenceSafeguards(rawSpans)

                        spans.forEach { span ->
                            val audio = extractSentenceAudio(span, chunk.segments, vad.nativeSamples, vad.nativeSampleRate)
                            val absStartAsr = mapChunkLocalSecToAbsoluteSample(span.startSec, chunk.segments)
                            val absEndAsr = mapChunkLocalSecToAbsoluteSample(span.endSec, chunk.segments)
                            val startSampleMs = absStartAsr.toLong() * 1000 / ASR_SAMPLE_RATE
                            val endSampleMs = absEndAsr.toLong() * 1000 / ASR_SAMPLE_RATE
                            val pauseBefore = if (sentences.isEmpty()) 0L else startSampleMs - sentences.last().endMs

                            val pitchStats = extractPitch(audio, vad.nativeSampleRate)
                            val rms = computeRms(audio)
                            val energyFade = computeEnergyFade(audio)
                            val alphaRatio = computeAlphaRatio(audio, vad.nativeSampleRate)
                            val durationMin = (endSampleMs - startSampleMs).toFloat() / 1000f / 60f
                            val wpm = if (durationMin > 0 && span.wordCount > 0)
                                (span.wordCount / durationMin).coerceIn(0f, 300f) else 0f

                            segIndex++
                            onProgress("Analyzing sentence $segIndex…", 20 + (segIndex * 30 / vad.segments.size.coerceAtLeast(1)))
                            sentences.add(SentenceResult(
                                segIndex, span.text, startSampleMs, endSampleMs,
                                pitchStats.medianHz, pitchStats.iqrSemitones,
                                pitchStats.voicedFrameCount, pitchStats.totalFrameCount, pitchStats.voicedFramePct,
                                rms, energyFade, wpm, pauseBefore, alphaRatio,
                            ))
                        }
                    } else {
                        if (transcription.text.isNotBlank()) {
                            Log.w(TAG, "Parakeet returned text without usable timestamps; using proportional fallback")
                        }
                        val wordsBySegment = distributeTextProportionally(transcription.text, chunk.segments)

                        chunk.segments.forEachIndexed { i, seg ->
                            val startSampleMs = seg.startSample.toLong() * 1000 / ASR_SAMPLE_RATE
                            val endSampleMs = (seg.startSample + seg.samples.size).toLong() * 1000 / ASR_SAMPLE_RATE
                            val pauseBefore = if (sentences.isEmpty()) 0L else startSampleMs - sentences.last().endMs
                            val segmentWords = wordsBySegment.getOrNull(i).orEmpty()
                            val wordCount = segmentWords.size
                            val segText = segmentWords.joinToString(" ")
                            val acousticSegment = mapAsrSegmentToNative(seg, vad.nativeSamples, vad.nativeSampleRate)

                            val pitchStats = extractPitch(acousticSegment.samples, vad.nativeSampleRate)
                            val rms = computeRms(acousticSegment.samples)
                            val energyFade = computeEnergyFade(acousticSegment.samples)
                            val alphaRatio = computeAlphaRatio(acousticSegment.samples, vad.nativeSampleRate)
                            val durationMin = (endSampleMs - startSampleMs).toFloat() / 1000f / 60f
                            val wpm = if (durationMin > 0 && wordCount > 0)
                                (wordCount / durationMin).coerceIn(0f, 300f) else 0f

                            segIndex++
                            onProgress("Analyzing segment $segIndex/${vad.segments.size}…",
                                20 + (segIndex * 30 / vad.segments.size.coerceAtLeast(1)))
                            sentences.add(SentenceResult(
                                segIndex, segText, startSampleMs, endSampleMs,
                                pitchStats.medianHz, pitchStats.iqrSemitones,
                                pitchStats.voicedFrameCount, pitchStats.totalFrameCount, pitchStats.voicedFramePct,
                                rms, energyFade, wpm, pauseBefore, alphaRatio,
                            ))
                        }
                    }
                }
            } finally {
                recognizer.release()
            }

            val transcript = sentences.joinToString(" ") { it.text }
            val fillers = detectFillers(transcript)
            val totalWords = sentences.sumOf { s ->
                s.text.trim().split("\\s+".toRegex()).filter { it.isNotEmpty() }.size
            }
            val totalSpeechMin = sentences.sumOf { it.endMs - it.startMs }.toFloat() / 1000f / 60f
            val overallWpm = if (totalSpeechMin > 0) totalWords / totalSpeechMin else 0f

            val pauses = sentences.drop(1).map { it.pauseBeforeMs }
            val avgPauseMs = if (pauses.isEmpty()) 0L else pauses.average().toLong()
            val longPauseCount = pauses.count { it > 1000L }
            val totalPitchFrames = sentences.sumOf { it.pitchFrameCount }
            val totalVoicedFrames = sentences.sumOf { it.voicedFrameCount }
            val voicedFramePct = if (totalPitchFrames > 0)
                totalVoicedFrames * 100f / totalPitchFrames else 0f

            Result.success(
                TranscriptionOutput(
                    sentences = sentences.toList(),
                    transcript = transcript,
                    fillers = fillers,
                    totalWords = totalWords,
                    overallWpm = overallWpm,
                    avgPauseMs = avgPauseMs,
                    longPauseCount = longPauseCount,
                    voicedFramePct = voicedFramePct,
                )
            )
        } catch (t: Throwable) {
            Log.e(TAG, "transcribe failed", t)
            Result.failure(t)
        }
    }

    /**
     * Stage 3: compute acoustic summary, score delivery, then call Gemma for a coaching narrative.
     * Requires the engine to be loaded (caller manages lifecycle).
     */
    internal suspend fun scoreAndCoach(
        vad: VadOutput,
        tx: TranscriptionOutput,
        onProgress: suspend (String, Int) -> Unit,
        startedAtMs: Long = System.currentTimeMillis(),
    ): Result<CoachingReport> = withContext(Dispatchers.IO) {
        try {
            onProgress("Scoring delivery…", 55)
            val acousticSegments = vad.segments.map { mapAsrSegmentToNative(it, vad.nativeSamples, vad.nativeSampleRate) }
            val noiseFloor = estimateNoiseFloor(vad.nativeSamples, acousticSegments, vad.nativeSampleRate)
            Log.d(TAG, "Noise floor RMS: ${"%.4f".format(noiseFloor)}")
            val volumeVariation = computeVolumeVariation(tx.sentences, noiseFloor)
            val speechRatio = computeSpeechRatio(vad.segments)
            val acousticSummary = summarizeAcoustics(tx.sentences, noiseFloor, volumeVariation)
            val audioProcessing = AudioProcessingDiagnostics(
                inputSampleRate = vad.inputSampleRate,
                inputSamples = vad.inputSamples,
                analysisSampleRate = vad.nativeSampleRate,
                analysisSamples = vad.nativeSamples.size,
                asrSampleRate = ASR_SAMPLE_RATE,
                signalToNoiseDb = acousticSummary.signalToNoiseDb,
            )
            Log.i(TAG, "Audio diagnostics: snr=${"%.1f".format(audioProcessing.signalToNoiseDb)}dB")
            val scoreResult = scoreDelivery(
                tx.sentences, tx.overallWpm, tx.fillers, noiseFloor, volumeVariation, speechRatio,
            )

            onProgress("Generating coaching report…", 70)
            val userMessage = buildGemmaMessage(
                tx.sentences, tx.fillers, tx.overallWpm, noiseFloor, scoreResult.scores,
                tx.avgPauseMs, tx.longPauseCount, volumeVariation, speechRatio, audioProcessing,
            )
            val gemmaResult = engine.runCoachingCall(userMessage)

            val rawJson = gemmaResult.getOrNull() ?: ""
            val (priority, observations, exercise, recommendation) = parseGemmaJson(rawJson)

            val elapsed = System.currentTimeMillis() - startedAtMs
            onProgress("Done!", 100)

            Result.success(
                CoachingReport(
                    sentences = tx.sentences,
                    transcript = tx.transcript,
                    fillers = tx.fillers,
                    overallWpm = tx.overallWpm,
                    speechSegments = vad.segments.size,
                    gemmaJson = rawJson,
                    scores = scoreResult.scores,
                    scoreReasons = scoreResult.reasons,
                    scoreConfidences = scoreResult.confidences,
                    priorityDimension = priority,
                    observations = observations,
                    exercise = exercise,
                    recommendation = recommendation,
                    avgPauseMs = tx.avgPauseMs,
                    longPauseCount = tx.longPauseCount,
                    speechRatio = speechRatio,
                    voicedFramePct = tx.voicedFramePct,
                    volumeVariation = volumeVariation,
                    audioProcessing = audioProcessing,
                    processingMs = elapsed,
                )
            )
        } catch (t: Throwable) {
            Log.e(TAG, "scoreAndCoach failed", t)
            Result.failure(t)
        }
    }

    private fun runVad(samples: FloatArray): List<VadSegment> {
        val sileroConfig = SileroVadModelConfig()
        sileroConfig.model = "silero_vad.onnx"
        sileroConfig.threshold = 0.5f
        sileroConfig.minSilenceDuration = 0.7f
        sileroConfig.minSpeechDuration = 0.5f
        sileroConfig.windowSize = VAD_WINDOW
        sileroConfig.maxSpeechDuration = 30f

        val vadConfig = VadModelConfig()
        vadConfig.sileroVadModelConfig = sileroConfig
        vadConfig.sampleRate = ASR_SAMPLE_RATE
        vadConfig.numThreads = 1

        val vad = Vad(context.assets, vadConfig)
        try {
            var offset = 0
            while (offset + VAD_WINDOW <= samples.size) {
                val chunk = samples.copyOfRange(offset, offset + VAD_WINDOW)
                vad.acceptWaveform(chunk)
                offset += VAD_WINDOW
            }
            vad.flush()

            val segments = mutableListOf<VadSegment>()
            while (!vad.empty()) {
                val seg = vad.front()
                segments.add(VadSegment(seg.start, seg.samples))
                vad.pop()
            }
            return segments
        } finally {
            vad.release()
        }
    }

    // Group consecutive VAD segments into larger chunks for better ASR context.
    // Segments separated by < MERGE_GAP_MS are merged; chunks capped at MAX_CHUNK_SEC.
    private fun mergeSegmentsForAsr(segments: List<VadSegment>): List<SegmentChunk> {
        val chunks = mutableListOf<SegmentChunk>()
        val current = mutableListOf<VadSegment>()

        for (i in segments.indices) {
            val seg = segments[i]
            val gapMs = if (current.isEmpty()) 0L else {
                val prev = current.last()
                (seg.startSample - (prev.startSample + prev.samples.size)).toLong() * 1000 / ASR_SAMPLE_RATE
            }
            val currentDurSec = current.sumOf { it.samples.size } / ASR_SAMPLE_RATE.toFloat()
            val wouldExceedMax = currentDurSec + seg.samples.size / ASR_SAMPLE_RATE.toFloat() > MAX_CHUNK_SEC

            if (current.isNotEmpty() && (gapMs >= MERGE_GAP_MS || wouldExceedMax)) {
                chunks.add(buildChunk(current.toList()))
                current.clear()
            }
            current.add(seg)
        }
        if (current.isNotEmpty()) chunks.add(buildChunk(current.toList()))
        return chunks
    }

    private fun buildChunk(segs: List<VadSegment>): SegmentChunk {
        val total = segs.sumOf { it.samples.size }
        val merged = FloatArray(total)
        var pos = 0
        for (s in segs) { s.samples.copyInto(merged, pos); pos += s.samples.size }
        return SegmentChunk(segs, merged)
    }

    private fun buildRecognizer(): OfflineRecognizer {
        val modelDir = AsrModelManager.modelDir(context)
        val transducerConfig = OfflineTransducerModelConfig()
        transducerConfig.encoder = File(modelDir, "encoder.int8.onnx").absolutePath
        transducerConfig.decoder = File(modelDir, "decoder.int8.onnx").absolutePath
        transducerConfig.joiner = File(modelDir, "joiner.int8.onnx").absolutePath

        val modelConfig = OfflineModelConfig()
        modelConfig.transducer = transducerConfig
        modelConfig.tokens = File(modelDir, "tokens.txt").absolutePath
        modelConfig.numThreads = 2
        modelConfig.modelType = "nemo_transducer"

        val config = OfflineRecognizerConfig()
        config.modelConfig = modelConfig
        return OfflineRecognizer(null, config)
    }

    private fun transcribeSegment(recognizer: OfflineRecognizer, samples: FloatArray): TranscriptionResult {
        var stream: OfflineStream? = null
        val result = try {
            stream = recognizer.createStream()
            stream.acceptWaveform(samples, ASR_SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream)
        } finally {
            stream?.release()
        }

        val text = result.text.trim()
        if (text.isEmpty()) return TranscriptionResult("", emptyList(), emptyList())
        return TranscriptionResult(text, result.tokens.toList(), result.timestamps.toList(), result.durations.toList())
    }

    private fun extractPitch(samples: FloatArray, sampleRate: Int): PitchStats {
        val frameSize = (sampleRate * 0.064f).roundToInt().coerceAtLeast(512)
        val hopSize = (frameSize / 2).coerceAtLeast(1)
        val yin = Yin(sampleRate.toFloat(), frameSize)
        val pitches = mutableListOf<Float>()
        var totalFrameCount = 0
        var start = 0
        while (start + frameSize <= samples.size) {
            totalFrameCount++
            val frame = samples.copyOfRange(start, start + frameSize)
            val result = yin.getPitch(frame)
            if (result.pitch in 60f..400f && result.probability > 0.15f) {
                pitches.add(result.pitch)
            }
            start += hopSize
        }
        if (pitches.isEmpty()) return PitchStats(0f, 0f, 0, totalFrameCount)
        // Median is more robust than mean against octave-error outliers
        val sorted = pitches.sorted()
        val median = sorted[sorted.size / 2]
        val q1 = sorted[sorted.size / 4]
        val q3 = sorted[sorted.size * 3 / 4]
        val iqr = if (q1 > 0f) 12f * log2(q3 / q1) else 0f
        return PitchStats(median, iqr, pitches.size, totalFrameCount)
    }

    private fun estimateNoiseFloor(samples: FloatArray, segments: List<VadSegment>, sampleRate: Int): Float {
        // Path 1: leading silence before first VAD segment
        val firstSpeechStart = segments.firstOrNull()?.startSample ?: samples.size
        val leadingSilenceLen = minOf(firstSpeechStart, sampleRate)
        var noiseFloor = if (leadingSilenceLen >= sampleRate / 4) {
            computeRms(samples.copyOfRange(0, leadingSilenceLen))
        } else {
            // Path 2: first long inter-segment gap
            var gapEstimate: Float? = null
            for (i in 0 until segments.size - 1) {
                val gapStart = segments[i].startSample + segments[i].samples.size
                val gapEnd = segments[i + 1].startSample
                val gapLen = gapEnd - gapStart
                if (gapLen >= sampleRate / 4 && gapStart + gapLen <= samples.size) {
                    gapEstimate = computeRms(samples.copyOfRange(gapStart, gapStart + minOf(gapLen, sampleRate / 2)))
                    break
                }
            }
            // Path 3: VAD-aware fallback — only measures silence frames, not speech
            gapEstimate ?: estimateNoiseFloorVadAware(samples, segments, sampleRate)
        }

        return noiseFloor
    }

    private fun computeRms(samples: FloatArray): Float {
        return com.voicecoach.pipeline.computeRms(samples)
    }

    private fun computeEnergyFade(samples: FloatArray): Float {
        if (samples.size < 4) return 0f
        val half = samples.size / 2
        val rmsFirst = computeRms(samples.copyOfRange(0, half))
        val rmsSecond = computeRms(samples.copyOfRange(half, samples.size))
        return if (rmsFirst > 0) (1f - rmsSecond / rmsFirst).coerceIn(0f, 1f) else 0f
    }

    private fun computeVolumeVariation(sentences: List<SentenceResult>, noiseFloor: Float): Float {
        if (sentences.size < 2) return 0f
        val rmsValues = sentences.map { it.rms }
        val mean = rmsValues.average().toFloat()
        if (mean <= 0f) return 0f
        val variance = rmsValues
            .map { value -> (value - mean) * (value - mean) }
            .average()
            .toFloat()
        return sqrt(variance) / mean
    }

    private fun labelVolumeVariation(volumeVariation: Float): String = when {
        volumeVariation < 0.10f -> "steady-volume"
        volumeVariation < 0.25f -> "moderate-volume-variation"
        else -> "dynamic-volume"
    }

    private fun summarizeAcoustics(
        sentences: List<SentenceResult>,
        noiseFloor: Float,
        volumeVariation: Float,
    ): AcousticSummary {
        val signalRms = sentences.map { it.rms }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val adjustedRms = sentences.map { (it.rms - noiseFloor).coerceAtLeast(0f) }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val voicedSentences = sentences.filter { it.pitchMean > 0 }
        val pitchIqr = voicedSentences.map { it.pitchIqr }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val energyFade = sentences.map { it.energyFade }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val totalPitchFrames = sentences.sumOf { it.pitchFrameCount }
        val totalVoicedFrames = sentences.sumOf { it.voicedFrameCount }
        val voicedPct = if (totalPitchFrames > 0) totalVoicedFrames * 100f / totalPitchFrames else 0f

        return AcousticSummary(
            signalRms = signalRms,
            adjustedRms = adjustedRms,
            volumeVariation = volumeVariation,
            pitchIqr = pitchIqr,
            voicedFramePct = voicedPct,
            energyFade = energyFade,
            noiseFloor = noiseFloor,
        )
    }

    private fun detectFillers(transcript: String): Map<String, Int> {
        return detectHighConfidenceFillers(transcript)
    }

    private fun applyShortSpeechCaps(
        scores: MutableMap<String, Int>,
        totalSpeechSec: Float,
    ) {
        if (totalSpeechSec < 10f) {
            scores["voice_quality"] = scores["voice_quality"]?.coerceAtMost(7) ?: return
            scores["continuity"] = scores["continuity"]?.coerceAtMost(7) ?: return
        }
        if (totalSpeechSec < 5f) {
            scores["vocal_variety"] = scores["vocal_variety"]?.coerceAtMost(6) ?: return
        }
    }

    private fun scoreDelivery(
        sentences: List<SentenceResult>,
        overallWpm: Float,
        fillers: Map<String, Int>,
        noiseFloor: Float,
        volumeVariation: Float,
        speechRatio: Float,
    ): ScoreDeliveryResult {
        val avgRawRms = sentences.map { it.rms }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val avgAlphaRatio = sentences.map { it.alphaRatioDb }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val snrDb = computeSignalToNoiseDb(avgRawRms, noiseFloor)
        val voicedSentences = sentences.filter { it.pitchMean > 0 }
        val avgPitch = voicedSentences.map { it.pitchMean }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val avgPitchIqr = voicedSentences.map { it.pitchIqr }.average().toFloat()
            .let { if (it.isNaN()) 0f else it }
        val avgEnergyFade = sentences.map { it.energyFade }.average().toFloat()
        val totalFillers = fillers.values.sum()
        val totalSpeechSec = sentences.sumOf { it.endMs - it.startMs }.toFloat() / 1000f
        val longPauses = sentences.drop(1).count { it.pauseBeforeMs > 1000L }
        val fluencyResult = scoreFluency(
            totalFillers = totalFillers,
            totalSpeechSec = totalSpeechSec,
            longPauses = longPauses,
        )
        val totalPitchFrames = sentences.sumOf { it.pitchFrameCount }
        val totalVoicedFrames = sentences.sumOf { it.voicedFrameCount }
        val voicedPct = if (totalPitchFrames > 0) totalVoicedFrames * 100f / totalPitchFrames else 0f

        val wpmVariation = computeWpmVariation(sentences)
        val projection = scoreProjection(avgAlphaRatio)
        val continuity = scoreContinuity(speechRatio)
        val voiceQuality = scoreVoiceQuality(avgEnergyFade)
        val fluency = fluencyResult.score
        val rate = scoreRate(overallWpm, wpmVariation)
        val vocalVariety = scoreVocalVariety(avgPitchIqr)

        val scores = mutableMapOf(
            "projection" to projection, "continuity" to continuity, "voice_quality" to voiceQuality,
            "fluency" to fluency, "rate" to rate, "vocal_variety" to vocalVariety,
        )
        applyShortSpeechCaps(scores, totalSpeechSec)
        val reasons = mapOf(
            "projection" to "alpha ratio ${"%.1f".format(avgAlphaRatio)} dB (SNR ${"%.1f".format(snrDb)} dB, raw RMS ${"%.4f".format(avgRawRms)}), volume variation ${"%.2f".format(volumeVariation)} (CV, good >= 0.10)",
            "continuity" to "speech ratio ${"%.0f".format(speechRatio * 100f)}% (optimal 78-88%, natural pauses expected)",
            "voice_quality" to "avg energy fade ${"%.2f".format(avgEnergyFade)} (0=stable, 1=full drop)",
            "fluency" to "$totalFillers fillers (${"%.1f".format(fluencyResult.fillersPerMin)}/min), ${fluencyResult.longPauses} long pauses (${"%.1f".format(fluencyResult.longPausesPerMin)}/min)",
            "rate" to "${"%.0f".format(overallWpm)} WPM (optimal 125-150), variation CV=${"%.2f".format(wpmVariation)}",
            "vocal_variety" to "pitch IQR ${"%.1f".format(avgPitchIqr)} st, ${"%.0f".format(voicedPct)}% voiced frames, volume variation ${"%.3f".format(volumeVariation)} (good >= 3.0 st)",
        )
        val confidences = computeScoreConfidences(
            segmentCount = sentences.size,
            totalVoicedFrames = totalVoicedFrames,
            voicedFramePct = voicedPct,
            signalToNoiseDb = computeSignalToNoiseDb(avgRawRms, noiseFloor),
        )
        return ScoreDeliveryResult(scores, reasons, confidences)
    }

    private fun buildGemmaMessage(
        sentences: List<SentenceResult>,
        fillers: Map<String, Int>,
        overallWpm: Float,
        noiseFloor: Float,
        scores: Map<String, Int>,
        avgPauseMs: Long,
        longPauseCount: Int,
        volumeVariation: Float,
        speechRatio: Float,
        audioProcessing: AudioProcessingDiagnostics,
    ): String {
        val totalSpeechSec = sentences.sumOf { it.endMs - it.startMs } / 1000
        val totalFillers = fillers.values.sum()
        val fillerRate = if (totalSpeechSec > 0) totalFillers * 60f / totalSpeechSec else 0f
        val volumeVariationLabel = labelVolumeVariation(volumeVariation)

        val sb = StringBuilder()
        sb.appendLine("MEASURED SCORES (ground truth — use these, do not override):")
        scores.forEach { (dim, score) -> sb.appendLine("  $dim: $score/10") }
        sb.appendLine()

        sb.appendLine("SPEECH DATA: duration=${totalSpeechSec}s wpm=${"%.0f".format(overallWpm)} segments=${sentences.size} speech_ratio=${"%.2f".format(speechRatio)} avg_pause=${avgPauseMs}ms long_pauses=$longPauseCount")
        sb.appendLine("ACOUSTICS: volume_variation=${"%.3f".format(volumeVariation)} $volumeVariationLabel")
        sb.appendLine(
            "AUDIO_PROCESSING: input_rate=${audioProcessing.inputSampleRate}Hz " +
                "analysis_rate=${audioProcessing.analysisSampleRate}Hz " +
                "snr=${"%.1f".format(audioProcessing.signalToNoiseDb)}dB"
        )
        if (fillers.isNotEmpty()) {
            sb.appendLine("FILLERS: ${fillers.entries.joinToString(" ") { "${it.key}×${it.value}" }} (${"%.1f".format(fillerRate)}/min)")
        }
        sb.appendLine()
        sb.appendLine("SEGMENTS (index | text | pitch | projection | energy | rate | pause):")
        sentences.forEach { s ->
            val pitch = when {
                s.pitchFrameCount == 0 -> "pitch-unavailable"
                s.voicedFramePct < LOW_VOICED_FRAME_PCT -> "low-voiced-evidence"
                s.pitchIqr >= 3.0f -> "varied"
                s.pitchIqr >= 1.5f -> "moderate"
                else -> "monotone"
            }
            val vol = when {
                s.alphaRatioDb < -18f -> "too-quiet"
                s.alphaRatioDb < -12f -> "quiet"
                s.alphaRatioDb < -8f  -> "adequate"
                else -> "good"
            }
            val fade = when {
                s.energyFade > 0.4f -> "fades"
                s.energyFade > 0.2f -> "slight-fade"
                else -> "stable"
            }
            val rate = when {
                s.wpm <= 0f -> "?"
                s.wpm < 100f -> "slow"
                s.wpm < 110f -> "slightly-slow"
                s.wpm > 200f -> "too-fast"
                s.wpm > 165f -> "fast"
                else -> "good"
            }
            val pause = when {
                s.index == 1 -> "start"
                s.pauseBeforeMs > 800 -> "long-gap"
                s.pauseBeforeMs > 400 -> "hesitation"
                else -> "normal"
            }
            sb.appendLine("[${s.index}] ${s.text} | $pitch | $vol | $fade | $rate | $pause")
        }
        val approxTokens = sb.length / 4
        Log.d(TAG, "Gemma user message: ~$approxTokens tokens, ${sentences.size} segments")
        return sb.toString().trimEnd()
    }

    fun close() = engine.close()
}

internal data class VadSegment(val startSample: Int, val samples: FloatArray)
internal data class SegmentChunk(val segments: List<VadSegment>, val mergedSamples: FloatArray)

/** Output of the decode + VAD stage. Consumed by `transcribe` and `scoreAndCoach`. */
internal data class VadOutput(
    val asrSamples: FloatArray,
    val segments: List<VadSegment>,
    val chunks: List<SegmentChunk>,
    val nativeSamples: FloatArray,
    val nativeSampleRate: Int,
    val inputSampleRate: Int,
    val inputSamples: Int,
)

/** Output of the transcribe stage. Consumed by `scoreAndCoach` and the conversation flow. */
data class TranscriptionOutput(
    val sentences: List<SentenceResult>,
    val transcript: String,
    val fillers: Map<String, Int>,
    val totalWords: Int,
    val overallWpm: Float,
    val avgPauseMs: Long,
    val longPauseCount: Int,
    val voicedFramePct: Float,
)

internal fun parseGemmaJson(raw: String): ParsedReport {
    val jsonText = raw.outerJsonObject() ?: raw
    return ParsedReport(
        priority = jsonText.extractJsonString("priority_dimension"),
        observations = jsonText.extractJsonString("observations")
            .ifEmpty { jsonText.extractJsonString("synthesis") },
        exercise = jsonText.extractJsonString("exercise"),
        recommendation = jsonText.extractJsonString("recommendation")
            .ifEmpty { jsonText.extractJsonString("coaching_text") },
    )
}

private fun String.outerJsonObject(): String? {
    val firstBrace = indexOf('{')
    if (firstBrace == -1) return null
    var depth = 0
    var inStr = false
    var esc = false
    for (i in firstBrace until length) {
        val c = this[i]
        if (esc) {
            esc = false
            continue
        }
        if (c == '\\' && inStr) {
            esc = true
            continue
        }
        if (c == '"') {
            inStr = !inStr
            continue
        }
        if (!inStr) when (c) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) return substring(firstBrace, i + 1)
            }
        }
    }
    return null
}

private fun String.extractJsonString(key: String): String =
    Regex(""""${Regex.escape(key)}"\s*:\s*"([^"\\]*(?:\\.[^"\\]*)*)"""")
        .find(this)
        ?.groupValues
        ?.getOrNull(1)
        ?.simpleJsonUnescape()
        ?: ""

private fun String.simpleJsonUnescape(): String {
    val sb = StringBuilder(length)
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c == '\\' && i + 1 < length) {
            when (val next = this[i + 1]) {
                '"' -> sb.append('"')
                '\\' -> sb.append('\\')
                '/' -> sb.append('/')
                'b' -> sb.append('\b')
                'f' -> sb.append('\u000C')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'u' -> {
                    val hex = substring(i + 2, (i + 6).coerceAtMost(length))
                    val decoded = hex.takeIf { it.length == 4 }?.toIntOrNull(16)?.toChar()
                    if (decoded != null) {
                        sb.append(decoded)
                        i += 4
                    } else {
                        sb.append(next)
                    }
                }
                else -> sb.append(next)
            }
            i += 2
        } else {
            sb.append(c)
            i++
        }
    }
    return sb.toString()
}
