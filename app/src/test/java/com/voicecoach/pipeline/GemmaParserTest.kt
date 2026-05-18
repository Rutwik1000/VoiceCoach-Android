package com.voicecoach.pipeline

import org.junit.Assert.assertEquals
import org.junit.Test

class GemmaParserTest {

    @Test
    fun `new schema parses observations and recommendation`() {
        val parsed = parseGemmaJson(
            """
            {"priority_dimension":"fluency","observations":"You paused well.","recommendation":"Replace fillers with silence.","exercise":"pause drill"}
            """.trimIndent()
        )

        assertEquals("fluency", parsed.priority)
        assertEquals("You paused well.", parsed.observations)
        assertEquals("Replace fillers with silence.", parsed.recommendation)
        assertEquals("pause drill", parsed.exercise)
    }

    @Test
    fun `old schema falls back to observations and recommendation`() {
        val parsed = parseGemmaJson(
            """
            {"priority_dimension":"rate","synthesis":"The pace was fast.","coaching_text":"Slow the first sentence.","exercise":"rate drill"}
            """.trimIndent()
        )

        assertEquals("rate", parsed.priority)
        assertEquals("The pace was fast.", parsed.observations)
        assertEquals("Slow the first sentence.", parsed.recommendation)
        assertEquals("rate drill", parsed.exercise)
    }

    @Test
    fun `mixed schema prefers new fields`() {
        val parsed = parseGemmaJson(
            """
            {"priority_dimension":"volume","observations":"New observations.","synthesis":"Old synthesis.","recommendation":"New recommendation.","coaching_text":"Old coaching.","exercise":"volume drill"}
            """.trimIndent()
        )

        assertEquals("New observations.", parsed.observations)
        assertEquals("New recommendation.", parsed.recommendation)
    }

    @Test
    fun `partial json salvages new fields`() {
        val parsed = parseGemmaJson(
            """
            {"priority_dimension":"continuity","observations":"Continuity evidence is limited.","recommendation":"Use the uninterrupted delivery drill.","exercise":"continuity drill"
            """.trimIndent()
        )

        assertEquals("continuity", parsed.priority)
        assertEquals("Continuity evidence is limited.", parsed.observations)
        assertEquals("Use the uninterrupted delivery drill.", parsed.recommendation)
        assertEquals("continuity drill", parsed.exercise)
    }

    @Test
    fun `invalid output returns empty fields`() {
        val parsed = parseGemmaJson("not json at all")

        assertEquals("", parsed.priority)
        assertEquals("", parsed.observations)
        assertEquals("", parsed.recommendation)
        assertEquals("", parsed.exercise)
    }
}
