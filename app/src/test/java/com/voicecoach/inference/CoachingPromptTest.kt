package com.voicecoach.inference

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachingPromptTest {

    @Test
    fun `coaching prompt uses expanded plain-language exercise palette`() {
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Breathe low, then count 1 to 5 on one breath."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Read one short sentence on one breath."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Speak for 30 seconds on any easy topic."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Pick three sentences from your transcript."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Relax your throat. Yawn once, say \"ho-hum,\""))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Say \"nah, nay, nee, no, noo\" slowly."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Replace every \"um\" or \"uh\" with a quiet pause."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("breathe once instead of using a filler word."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("droopy, roar, lovely, glimmer."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("read one short paragraph with a little more energy"))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Say \"hello\" five ways: flat, rising, falling"))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Say that word louder or longer."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("Use the exact exercise text from the palette."))
        assertTrue(COACHING_SYSTEM_PROMPT.contains("stop if the throat feels tired or scratchy."))
    }

    @Test
    fun `coaching prompt no longer uses compact old palette wording`() {
        assertFalse(COACHING_SYSTEM_PROMPT.contains("diaphragmatic breathing; count 1-5"))
        assertFalse(COACHING_SYSTEM_PROMPT.contains("six-step relaxation"))
        assertFalse(COACHING_SYSTEM_PROMPT.contains("five inflection types"))
    }
}
