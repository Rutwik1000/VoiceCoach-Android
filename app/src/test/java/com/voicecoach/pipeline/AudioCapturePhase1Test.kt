package com.voicecoach.pipeline

import android.media.MediaRecorder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioCapturePhase1Test {

    @Test
    fun `preferred audio sources use unprocessed first when available`() {
        assertEquals(
            listOf(
                MediaRecorder.AudioSource.UNPROCESSED,
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
            ),
            preferredAudioSources(supportsUnprocessed = true),
        )
    }

    @Test
    fun `preferred audio sources fall back to voice recognition before mic`() {
        assertEquals(
            listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC,
            ),
            preferredAudioSources(supportsUnprocessed = false),
        )
    }

    @Test
    fun `preferred capture rates try native rates before asr rate`() {
        assertEquals(listOf(48_000, 44_100, 16_000), preferredCaptureRates())
    }

    @Test
    fun `resampler returns expected duration for common capture rates`() {
        assertEquals(16_000, resampleAudio(FloatArray(48_000), 48_000, 16_000).size)
        assertEquals(16_000, resampleAudio(FloatArray(44_100), 44_100, 16_000).size)
        assertEquals(16_000, resampleAudio(FloatArray(16_000), 16_000, 16_000).size)
    }

    @Test
    fun `resampler preserves rough rms for a one kilohertz tone`() {
        val tone = FloatArray(48_000) { i ->
            kotlin.math.sin(2.0 * kotlin.math.PI * 1_000.0 * i / 48_000.0).toFloat() * 0.5f
        }

        val resampled = resampleAudio(tone, 48_000, 16_000)

        assertEquals(16_000, resampled.size)
        assertEquals(computeRms(tone), computeRms(resampled), 0.03f)
    }

    @Test
    fun `asr segment maps to native sample range`() {
        val native = FloatArray(48_000) { it.toFloat() }
        val segment = VadSegment(startSample = 8_000, samples = FloatArray(4_000))

        val mapped = mapAsrSegmentToNative(segment, native, nativeSampleRate = 48_000)

        assertEquals(24_000, mapped.startSample)
        assertEquals(12_000, mapped.samples.size)
        assertEquals(24_000f, mapped.samples.first(), 0.0001f)
    }

    @Test
    fun `asr normalization leaves silence unchanged`() {
        val silence = floatArrayOf(0f, 0f, 0f)

        assertSame(silence, normalizeAmplitudeForAsr(silence))
    }

    @Test
    fun `asr normalization caps quiet gain at four times`() {
        val normalized = normalizeAmplitudeForAsr(floatArrayOf(0.01f, -0.01f))

        assertArrayEquals(floatArrayOf(0.04f, -0.04f), normalized, 0.0001f)
    }

    @Test
    fun `asr normalization clamps amplified samples`() {
        val normalized = normalizeAmplitudeForAsr(floatArrayOf(0.5f, -0.5f), targetRms = 4f)

        assertTrue(normalized.all { it in -1f..1f })
        assertArrayEquals(floatArrayOf(1f, -1f), normalized, 0.0001f)
    }

}
