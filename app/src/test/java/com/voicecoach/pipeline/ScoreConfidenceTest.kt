package com.voicecoach.pipeline

import org.junit.Assert.assertEquals
import org.junit.Test

class ScoreConfidenceTest {

    @Test
    fun `single segment gives low confidence for all dimensions`() {
        val confidences = computeScoreConfidences(
            segmentCount = 1,
            totalVoicedFrames = 40,
            voicedFramePct = 30f,
        )

        assertEquals("Low", confidences.getValue("volume"))
        assertEquals("Low", confidences.getValue("continuity"))
        assertEquals("Low", confidences.getValue("voice_quality"))
        assertEquals("Low", confidences.getValue("fluency"))
        assertEquals("Low", confidences.getValue("rate"))
        assertEquals("Low", confidences.getValue("vocal_variety"))
    }

    @Test
    fun `medium segment evidence gives medium confidence for non voiced dimensions`() {
        val confidences = computeScoreConfidences(
            segmentCount = 3,
            totalVoicedFrames = 40,
            voicedFramePct = 30f,
        )

        assertEquals("Medium", confidences.getValue("volume"))
        assertEquals("Medium", confidences.getValue("continuity"))
        assertEquals("Medium", confidences.getValue("voice_quality"))
        assertEquals("Medium", confidences.getValue("fluency"))
        assertEquals("Medium", confidences.getValue("rate"))
    }

    @Test
    fun `high segment evidence gives high confidence for non voiced dimensions`() {
        val confidences = computeScoreConfidences(
            segmentCount = 5,
            totalVoicedFrames = 40,
            voicedFramePct = 30f,
        )

        assertEquals("High", confidences.getValue("volume"))
        assertEquals("High", confidences.getValue("continuity"))
        assertEquals("High", confidences.getValue("voice_quality"))
        assertEquals("High", confidences.getValue("fluency"))
        assertEquals("High", confidences.getValue("rate"))
    }

    @Test
    fun `low voiced evidence lowers vocal variety only`() {
        val confidences = computeScoreConfidences(
            segmentCount = 6,
            totalVoicedFrames = 8,
            voicedFramePct = 8f,
        )

        assertEquals("High", confidences.getValue("volume"))
        assertEquals("High", confidences.getValue("continuity"))
        assertEquals("Low", confidences.getValue("vocal_variety"))
    }

    @Test
    fun `low snr lowers volume and voice quality confidence only`() {
        val confidences = computeScoreConfidences(
            segmentCount = 6,
            totalVoicedFrames = 40,
            voicedFramePct = 30f,
            signalToNoiseDb = 7f,
        )

        assertEquals("Low", confidences.getValue("volume"))
        assertEquals("High", confidences.getValue("continuity"))
        assertEquals("Low", confidences.getValue("voice_quality"))
        assertEquals("High", confidences.getValue("fluency"))
        assertEquals("High", confidences.getValue("rate"))
        assertEquals("High", confidences.getValue("vocal_variety"))
    }

    @Test
    fun `medium snr gives medium confidence for volume and voice quality`() {
        val confidences = computeScoreConfidences(
            segmentCount = 6,
            totalVoicedFrames = 40,
            voicedFramePct = 30f,
            signalToNoiseDb = 12f,
        )

        assertEquals("Medium", confidences.getValue("volume"))
        assertEquals("Medium", confidences.getValue("voice_quality"))
    }

    @Test
    fun `zero noise floor defaults to high snr`() {
        assertEquals(30f, computeSignalToNoiseDb(signalRms = 0.05f, noiseFloor = 0f), 0.001f)
    }

    @Test
    fun `snr uses rms ratio in decibels`() {
        assertEquals(20f, computeSignalToNoiseDb(signalRms = 0.1f, noiseFloor = 0.01f), 0.001f)
        assertEquals(6.0206f, computeSignalToNoiseDb(signalRms = 0.02f, noiseFloor = 0.01f), 0.001f)
    }

    @Test
    fun `vocal variety requires both segment and voiced evidence`() {
        val medium = computeScoreConfidences(
            segmentCount = 4,
            totalVoicedFrames = 30,
            voicedFramePct = 20f,
        )
        val high = computeScoreConfidences(
            segmentCount = 5,
            totalVoicedFrames = 30,
            voicedFramePct = 20f,
        )

        assertEquals("Medium", medium.getValue("continuity"))
        assertEquals("Medium", medium.getValue("vocal_variety"))
        assertEquals("High", high.getValue("continuity"))
        assertEquals("High", high.getValue("vocal_variety"))
    }

}
