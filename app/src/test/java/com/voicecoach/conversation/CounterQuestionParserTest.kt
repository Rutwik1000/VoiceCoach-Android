package com.voicecoach.conversation

import com.voicecoach.conversation.json.CounterQuestionParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CounterQuestionParserTest {

    @Test
    fun `well-formed JSON parses`() {
        val raw = """{"counter_question":"What surprised you about that?"}"""
        val parsed = CounterQuestionParser.parseOrNull(raw)
        assertEquals("What surprised you about that?", parsed?.counterQuestion)
    }

    @Test
    fun `JSON wrapped in prose is extracted`() {
        val raw = """Here you go: {"counter_question":"Tell me more about the team."} done."""
        val parsed = CounterQuestionParser.parseOrNull(raw)
        assertEquals("Tell me more about the team.", parsed?.counterQuestion)
    }

    @Test
    fun `extra unknown keys are ignored`() {
        val raw = """{"counter_question":"What did you learn?","extra":"x","memory_candidates":[]}"""
        val parsed = CounterQuestionParser.parseOrNull(raw)
        assertEquals("What did you learn?", parsed?.counterQuestion)
    }

    @Test
    fun `braces inside string do not confuse the extractor`() {
        val raw = """{"counter_question":"How did you handle the message {alert}?"}"""
        val parsed = CounterQuestionParser.parseOrNull(raw)
        assertEquals("How did you handle the message {alert}?", parsed?.counterQuestion)
    }

    @Test
    fun `missing required field returns null`() {
        val raw = """{"foo":"bar"}"""
        assertNull(CounterQuestionParser.parseOrNull(raw))
    }

    @Test
    fun `empty counter_question returns null`() {
        val raw = """{"counter_question":""}"""
        assertNull(CounterQuestionParser.parseOrNull(raw))
    }

    @Test
    fun `malformed JSON returns null`() {
        val raw = """{"counter_question": not closed"""
        assertNull(CounterQuestionParser.parseOrNull(raw))
    }
}
