package com.voicecoach.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class QualityDifferentiationTier4Test {

    @Test
    fun `speech ratio uses speech samples over first-to-last segment span`() {
        val segments = listOf(
            VadSegment(startSample = 1_000, samples = FloatArray(2_000)),
            VadSegment(startSample = 5_000, samples = FloatArray(1_000)),
        )

        assertEquals(0.6f, computeSpeechRatio(segments), 0.0001f)
    }

    @Test
    fun `continuity scoring uses bell curve with optimal zone at 78-88 percent`() {
        // Too sparse — linear ramp up
        assertEquals(1, scoreContinuity(0.14f))
        assertEquals(2, scoreContinuity(0.15f))
        assertEquals(3, scoreContinuity(0.25f))
        assertEquals(4, scoreContinuity(0.35f))
        assertEquals(5, scoreContinuity(0.45f))
        assertEquals(6, scoreContinuity(0.55f))
        assertEquals(7, scoreContinuity(0.62f))
        assertEquals(8, scoreContinuity(0.70f))
        // Optimal zone: 78-88% speech = natural pause balance
        assertEquals(10, scoreContinuity(0.80f))
        assertEquals(10, scoreContinuity(0.85f))
        // Too continuous — penalized for lack of pauses
        assertEquals(9, scoreContinuity(0.90f))
        assertEquals(8, scoreContinuity(0.95f))
        assertEquals(7, scoreContinuity(0.98f))
    }

    @Test
    fun `projection scoring covers ten levels`() {
        assertEquals(1, scoreProjection(-24.1f))
        assertEquals(2, scoreProjection(-24.0f))
        assertEquals(3, scoreProjection(-21.0f))
        assertEquals(4, scoreProjection(-18.0f))
        assertEquals(5, scoreProjection(-15.0f))
        assertEquals(6, scoreProjection(-12.0f))
        assertEquals(7, scoreProjection(-9.0f))
        assertEquals(8, scoreProjection(-7.0f))
        assertEquals(9, scoreProjection(-5.0f))
        assertEquals(10, scoreProjection(-3.0f))
    }

    @Test
    fun `voice quality scoring covers ten levels`() {
        assertEquals(1, scoreVoiceQuality(0.76f))
        assertEquals(2, scoreVoiceQuality(0.75f))
        assertEquals(3, scoreVoiceQuality(0.62f))
        assertEquals(4, scoreVoiceQuality(0.50f))
        assertEquals(5, scoreVoiceQuality(0.40f))
        assertEquals(6, scoreVoiceQuality(0.32f))
        assertEquals(7, scoreVoiceQuality(0.25f))
        assertEquals(8, scoreVoiceQuality(0.18f))
        assertEquals(9, scoreVoiceQuality(0.12f))
        assertEquals(10, scoreVoiceQuality(0.06f))
    }

    @Test
    fun `vocal variety caps excessive iqr at twelve semitones`() {
        assertEquals(10, scoreVocalVariety(10f))
        assertEquals(10, scoreVocalVariety(12f))
        assertEquals(10, scoreVocalVariety(15f))
        assertEquals(7, scoreVocalVariety(4.0f))
    }

    @Test
    fun `tier four synthetic profile gives James a wider score gap`() {
        val rutwik = listOf(
            scoreProjection(-14.0f),           // 5
            scoreContinuity(0.28f),        // 3
            scoreVoiceQuality(0.37f),      // 5
            scoreFluency(totalFillers = 2, totalSpeechSec = 67f, longPauses = 23).score,  // 5
            scoreRate(135f, 0f),           // 10 (no variation penalty)
            scoreVocalVariety(2.5f),       // 5
        ).sum()
        val james = listOf(
            scoreProjection(-8.0f),            // 7 (deliberate projection)
            scoreContinuity(0.83f),        // 10 (optimal 78-88% zone)
            scoreVoiceQuality(0.31f),      // 6
            scoreFluency(totalFillers = 6, totalSpeechSec = 107f, longPauses = 5).score,  // 7
            scoreRate(175f, 0f),           // 4 (too fast: 173-184 WPM)
            scoreVocalVariety(5.5f),       // 8
        ).sum()

        assertEquals(33, rutwik)
        assertEquals(42, james)
        assertTrue(james - rutwik >= 6)
    }

    // --- VAD-aware noise floor estimation ---

    @Test
    fun `VAD-aware noise floor excludes speech frames`() {
        // Design: 5 silence frames + 50 speech frames = 55 total.
        // Old percentile 10th% index = 55/10 = 5 → first SPEECH frame (contaminated).
        // VAD-aware: 5 non-speech frames → uses median (index 2) → silence level (correct).
        val sampleRate = 16_000
        val frameSize = 1024
        val silenceLen = 5 * frameSize   // exactly 5 full silence frames = 5120 samples
        val speechLen = 50 * frameSize   // 50 speech frames = 51200 samples
        val totalLen = silenceLen + speechLen  // 56320 samples

        val samples = FloatArray(totalLen) { i -> if (i < silenceLen) 0.001f else 0.05f }
        val segments = listOf(VadSegment(startSample = silenceLen, samples = FloatArray(speechLen) { 0.05f }))

        val vadAware = estimateNoiseFloorVadAware(samples, segments, sampleRate)
        val contaminated = estimateNoiseFloorPercentileFallback(samples)

        // VAD-aware uses median of 5 silence frames → ≈ 0.001
        assertTrue("VAD-aware floor $vadAware should be < 0.005", vadAware < 0.005f)
        // Old percentile fallback: 55 frames sorted, index 5 = first speech frame → ≈ 0.05
        assertTrue("Percentile fallback $contaminated should be contaminated by speech", contaminated > 0.04f)
        assertTrue("VAD-aware $vadAware should be < 1/5 of contaminated $contaminated",
            vadAware < contaminated / 5f)
    }

    @Test
    fun `VAD-aware noise floor uses segment edges when no silence frames`() {
        val sampleRate = 16_000
        val edgeSamples = sampleRate * 50 / 1000  // 800 samples = 50ms
        val totalLen = sampleRate * 2              // 2s of continuous speech
        // Edge regions (first/last 50ms) at 0.005, middle at 0.05
        val speechData = FloatArray(totalLen) { i ->
            if (i < edgeSamples || i >= totalLen - edgeSamples) 0.005f else 0.05f
        }
        // Entire audio is one VAD segment — no silence frames
        val segments = listOf(VadSegment(startSample = 0, samples = speechData.copyOf()))
        val samples = speechData

        val result = estimateNoiseFloorVadAware(samples, segments, sampleRate)

        // Should use edge estimation, which sees 0.005, not the full speech RMS (~0.05)
        assertTrue("Edge-based estimate $result should be < 0.02", result < 0.02f)
    }

    // --- Alpha ratio spectral projection tests ---

    @Test
    fun `alpha ratio is higher for high frequency dominated signal`() {
        val sampleRate = 16_000
        val samples = 8_192
        val lowFreq = FloatArray(samples) { i -> sin(2 * PI * 200.0 * i / sampleRate).toFloat() }
        val highFreq = FloatArray(samples) { i -> sin(2 * PI * 3000.0 * i / sampleRate).toFloat() }

        val alphaLow = computeAlphaRatio(lowFreq, sampleRate)
        val alphaHigh = computeAlphaRatio(highFreq, sampleRate)

        assertTrue("High freq alpha $alphaHigh should be > low freq alpha $alphaLow by at least 10 dB",
            alphaHigh - alphaLow > 10f)
    }

    @Test
    fun `alpha ratio returns zero for too-short audio`() {
        assertEquals(0f, computeAlphaRatio(FloatArray(100), 16_000), 0.001f)
    }
}
