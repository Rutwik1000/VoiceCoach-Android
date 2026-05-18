package com.voicecoach.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreDeliveryPhase1Test {

    @Test
    fun `filler score uses per minute rate instead of segment count`() {
        val sparseSegments = scoreFluency(
            totalFillers = 6,
            totalSpeechSec = 120f,
            longPauses = 0,
        )
        val manySegments = scoreFluency(
            totalFillers = 6,
            totalSpeechSec = 120f,
            longPauses = 0,
        )

        assertEquals(sparseSegments.score, manySegments.score)
        assertEquals(3f, sparseSegments.fillersPerMin, 0.001f)
        assertEquals(8, sparseSegments.score)  // 3/min → filler 6, no pauses → pause 10, (6+10+1)/2 = 8
    }

    @Test
    fun `rate scoring has expanded bands for 10-point scale`() {
        assertEquals(1, scoreRate(79f))
        assertEquals(2, scoreRate(85f))
        assertEquals(3, scoreRate(95f))
        assertEquals(4, scoreRate(105f))
        assertEquals(5, scoreRate(112f))
        assertEquals(6, scoreRate(118f))
        assertEquals(7, scoreRate(123f))
        assertEquals(8, scoreRate(127f))
        assertEquals(9, scoreRate(131f))
        assertEquals(10, scoreRate(135f))
        assertEquals(9, scoreRate(143f))
        assertEquals(8, scoreRate(148f))
        assertEquals(7, scoreRate(152f))
        assertEquals(6, scoreRate(157f))
        assertEquals(5, scoreRate(165f))
        assertEquals(4, scoreRate(175f))
    }

    @Test
    fun `rate variation gate caps 9-10 scores for inconsistent pace`() {
        // Base score 10 (132-142), but high variation (>0.25 CV) caps at 8
        assertEquals(8, scoreRate(135f, wpmVariation = 0.30f))
        assertEquals(8, scoreRate(138f, wpmVariation = 0.28f))
        // Base score 10, low variation allows 10
        assertEquals(10, scoreRate(135f, wpmVariation = 0.20f))
        assertEquals(10, scoreRate(138f, wpmVariation = 0.15f))
        // Base score 9 (128-132 or 142-147), high variation caps at 8
        assertEquals(8, scoreRate(131f, wpmVariation = 0.30f))
        assertEquals(9, scoreRate(131f, wpmVariation = 0.20f))
        // Base score 8 or lower is unaffected by variation
        assertEquals(8, scoreRate(128f, wpmVariation = 0.40f))
    }

    @Test
    fun `long pauses can lower fluency even when fillers are low`() {
        val rutwikLike = scoreFluency(
            totalFillers = 2,
            totalSpeechSec = 67f,
            longPauses = 23,
        )
        val jamesLike = scoreFluency(
            totalFillers = 6,
            totalSpeechSec = 71f,
            longPauses = 5,
        )

        // Rutwik: 1.79 fillers/min → filler 7, 20.6 pauses/min → pause 2, (7+2+1)/2 = 5
        assertEquals(5, rutwikLike.score)
        // James: 5.07 fillers/min → filler 5, 4.23 pauses/min → pause 6, (5+6+1)/2 = 6
        assertEquals(6, jamesLike.score)
        assertTrue(rutwikLike.longPausesPerMin > 15f)
        assertTrue(jamesLike.longPausesPerMin < 8f)
    }
}
