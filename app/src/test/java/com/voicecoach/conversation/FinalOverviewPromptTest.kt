package com.voicecoach.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FinalOverviewPromptTest {

    @Test
    fun `final overview prompt uses the same plain-language exercise families`() {
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("Breathe low, then count 1 to 5 on one breath."))
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("Speak for 30 seconds on any easy topic."))
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("Relax your throat. Yawn once, say \"ho-hum,\""))
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("Replace every \"um\" or \"uh\" with a quiet pause."))
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("droopy, roar, lovely, glimmer."))
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("Say \"hello\" five ways: flat, rising, falling"))
        assertTrue(FINAL_OVERVIEW_SYSTEM_PROMPT.contains("stop if the throat feels tired or scratchy."))
    }

    @Test
    fun `fallback overview uses plain-language next step`() {
        val overview = FinalOverviewPromptBuilder.fallbackOverview(
            aggregates = AggregatesSnapshot(
                averages = mapOf("volume" to 2f),
                trends = emptyMap(),
                wpmDelta = null,
                topFillers = emptyList(),
            ),
            turns = emptyList(),
        )

        assertEquals(
            "Breathe low, then count 1 to 5 on one breath. Try again and count 1 to 10.",
            overview.nextStep,
        )
    }
}
