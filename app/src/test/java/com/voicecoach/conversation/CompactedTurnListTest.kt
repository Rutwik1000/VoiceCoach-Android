package com.voicecoach.conversation

import com.voicecoach.pipeline.CoachingReport
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactedTurnListTest {

    private fun turn(idx: Int, transcriptChars: Int) = Turn(
        index = idx,
        createdAt = 100L + idx,
        question = "Question $idx",
        transcript = "a".repeat(transcriptChars),
        scores = mapOf("fluency" to 4, "rate" to 5),
        fillers = mapOf("um" to 2),
        overallWpm = 140f,
        report = null as CoachingReport?,
    )

    @Test
    fun `under budget block is emitted in full`() {
        val turns = listOf(turn(0, 200), turn(1, 200), turn(2, 200))
        val block = CompactedTurnList.build("Starter prompt", turns)
        assertTrue(CompactedTurnList.estimateTokens(block) <= CompactedTurnList.MAX_TURN_LIST_TOKENS)
        assertTrue(block.contains("STARTER: Starter prompt"))
        assertTrue(block.contains("TURN 3"))
        assertTrue(block.contains("SCORES: fluency=4 rate=5"))
    }

    @Test
    fun `oversize transcripts are truncated with marker`() {
        val huge = listOf(turn(0, 6_000), turn(1, 6_000), turn(2, 6_000))
        val block = CompactedTurnList.build("S", huge)
        assertTrue(CompactedTurnList.estimateTokens(block) <= CompactedTurnList.MAX_TURN_LIST_TOKENS)
        assertTrue("Should have truncation marker", block.contains("[…]"))
    }

    @Test
    fun `extreme oversize falls back to dropping scores from older turns`() {
        val mega = listOf(turn(0, 20_000), turn(1, 20_000), turn(2, 20_000))
        val block = CompactedTurnList.build("S", mega)
        assertTrue(CompactedTurnList.estimateTokens(block) <= CompactedTurnList.MAX_TURN_LIST_TOKENS)
        // Most recent turn (index 2 → "TURN 3") always keeps its SCORES row.
        val turn3Start = block.indexOf("TURN 3")
        assertTrue(turn3Start >= 0)
        assertTrue(block.substring(turn3Start).contains("SCORES:"))
    }
}
