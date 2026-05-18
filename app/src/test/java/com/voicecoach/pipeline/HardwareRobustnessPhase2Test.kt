package com.voicecoach.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareRobustnessPhase2Test {

    @Test
    fun `filler detection ignores ambiguous discourse markers`() {
        val fillers = detectHighConfidenceFillers(
            "So right actually honestly obviously clearly this is the point."
        )

        assertTrue(fillers.isEmpty())
    }

    @Test
    fun `filler detection keeps high confidence fillers`() {
        val fillers = detectHighConfidenceFillers(
            "Um I like basically you know kind of sort of literally uh paused."
        )

        assertEquals(1, fillers.getValue("um"))
        assertEquals(1, fillers.getValue("uh"))
        assertEquals(1, fillers.getValue("you know"))
        assertEquals(1, fillers.getValue("sort of"))
        assertFalse(fillers.containsKey("like"))
        assertFalse(fillers.containsKey("basically"))
        assertFalse(fillers.containsKey("kind of"))
        assertFalse(fillers.containsKey("literally"))
        assertFalse(fillers.containsKey("so"))
        assertFalse(fillers.containsKey("right"))
    }

    @Test
    fun `noise floor fallback returns tenth percentile frame energy`() {
        val frameSize = 4
        val samples = FloatArray(frameSize * 10)
        for (frame in 0 until 10) {
            val amplitude = (frame + 1) / 100f
            for (i in 0 until frameSize) {
                samples[frame * frameSize + i] = amplitude
            }
        }

        val noiseFloor = estimateNoiseFloorPercentileFallback(samples, frameSize)

        assertEquals(0.02f, noiseFloor, 0.0001f)
    }

    @Test
    fun `noise floor fallback returns zero with too few frames`() {
        val samples = FloatArray(4 * 9) { 0.05f }

        assertEquals(0f, estimateNoiseFloorPercentileFallback(samples, frameSize = 4), 0.0001f)
    }
}
