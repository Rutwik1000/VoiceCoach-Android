package com.voicecoach.conversation.json

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FinalOverviewParserTest {

    private fun validJson(
        takeaway: String = "Good session with consistent delivery.",
        focus: String = "fluency",
        trend: String = "Scores held steady across all three turns.",
        nextStep: String = "Read three sentences and replace every filler with a pause.",
    ) = """{"overall_takeaway":"$takeaway","priority_focus":"$focus","trend_note":"$trend","next_step":"$nextStep"}"""

    @Test
    fun `well-formed JSON parses to FinalOverview`() {
        val parsed = FinalOverviewParser.parseOrNull(validJson())!!
        assertEquals("Good session with consistent delivery.", parsed.overallTakeaway)
        assertEquals("fluency", parsed.priorityFocus)
        assertEquals("Scores held steady across all three turns.", parsed.trendNote)
        assertEquals("Read three sentences and replace every filler with a pause.", parsed.nextStep)
    }

    @Test
    fun `JSON wrapped in prose is extracted`() {
        val raw = "Here is the overview: ${validJson()} That is all."
        val parsed = FinalOverviewParser.parseOrNull(raw)
        assertEquals("fluency", parsed?.priorityFocus)
    }

    @Test
    fun `JSON wrapped in markdown fence is extracted`() {
        val raw = "```json\n${validJson()}\n```"
        val parsed = FinalOverviewParser.parseOrNull(raw)
        assertEquals("Good session with consistent delivery.", parsed?.overallTakeaway)
    }

    @Test
    fun `all 6 valid dimensions are accepted`() {
        val dimensions = listOf("volume", "continuity", "fluency", "rate", "voice_quality", "vocal_variety")
        for (dim in dimensions) {
            val parsed = FinalOverviewParser.parseOrNull(validJson(focus = dim))
            assertEquals("dimension $dim should parse", dim, parsed?.priorityFocus)
        }
    }

    @Test
    fun `invalid priority_focus returns null`() {
        assertNull(FinalOverviewParser.parseOrNull(validJson(focus = "energy")))
        assertNull(FinalOverviewParser.parseOrNull(validJson(focus = "confidence")))
        assertNull(FinalOverviewParser.parseOrNull(validJson(focus = "")))
    }

    @Test
    fun `blank overall_takeaway returns null`() {
        assertNull(FinalOverviewParser.parseOrNull(validJson(takeaway = "")))
        assertNull(FinalOverviewParser.parseOrNull(validJson(takeaway = "   ")))
    }

    @Test
    fun `blank trend_note returns null`() {
        assertNull(FinalOverviewParser.parseOrNull(validJson(trend = "")))
    }

    @Test
    fun `blank next_step returns null`() {
        assertNull(FinalOverviewParser.parseOrNull(validJson(nextStep = "")))
    }

    @Test
    fun `missing field returns null`() {
        assertNull(FinalOverviewParser.parseOrNull("""{"overall_takeaway":"ok","priority_focus":"fluency","trend_note":"flat"}"""))
    }

    @Test
    fun `extra unknown keys are ignored`() {
        val raw = """{"overall_takeaway":"ok","priority_focus":"rate","trend_note":"flat","next_step":"drill","extra":"ignored"}"""
        val parsed = FinalOverviewParser.parseOrNull(raw)
        assertEquals("rate", parsed?.priorityFocus)
    }

    @Test
    fun `braces inside string values do not confuse the extractor`() {
        val raw = validJson(takeaway = "Session {score} improved.")
        val parsed = FinalOverviewParser.parseOrNull(raw)
        assertEquals("Session {score} improved.", parsed?.overallTakeaway)
    }

    @Test
    fun `malformed JSON returns null`() {
        assertNull(FinalOverviewParser.parseOrNull("""{"overall_takeaway": not closed"""))
    }

    @Test
    fun `empty string returns null`() {
        assertNull(FinalOverviewParser.parseOrNull(""))
    }

    @Test
    fun `leading and trailing whitespace on fields is trimmed`() {
        val raw = """{"overall_takeaway":"  good session  ","priority_focus":"volume","trend_note":" steady ","next_step":" drill "}"""
        val parsed = FinalOverviewParser.parseOrNull(raw)!!
        assertEquals("good session", parsed.overallTakeaway)
        assertEquals("steady", parsed.trendNote)
        assertEquals("drill", parsed.nextStep)
    }
}
