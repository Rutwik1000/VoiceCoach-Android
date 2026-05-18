package com.voicecoach.conversation

import com.voicecoach.pipeline.CoachingReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationAggregatesTest {

    private fun turn(
        idx: Int,
        scores: Map<String, Int>,
        fillers: Map<String, Int> = emptyMap(),
        wpm: Float = 0f,
    ) = Turn(
        index = idx,
        createdAt = 100L + idx,
        question = "q$idx",
        transcript = "a$idx",
        scores = scores,
        fillers = fillers,
        overallWpm = wpm,
        report = null as CoachingReport?,
    )

    @Test
    fun `runningScoreAverages averages by dimension`() {
        val turns = listOf(
            turn(0, mapOf("fluency" to 2, "rate" to 4)),
            turn(1, mapOf("fluency" to 4, "rate" to 5)),
            turn(2, mapOf("fluency" to 6, "rate" to 6)),
        )
        val avg = ConversationAggregates.runningScoreAverages(turns)
        assertEquals(4.0f, avg["fluency"]!!, 0.001f)
        assertEquals(5.0f, avg["rate"]!!, 0.001f)
    }

    @Test
    fun `runningScoreAverages on empty list is empty`() {
        assertTrue(ConversationAggregates.runningScoreAverages(emptyList()).isEmpty())
    }

    @Test
    fun `recurringFillers sums across turns, sorts desc, top 5`() {
        val turns = listOf(
            turn(0, emptyMap(), fillers = mapOf("um" to 2, "uh" to 1)),
            turn(1, emptyMap(), fillers = mapOf("um" to 3, "like" to 4)),
        )
        val recurring = ConversationAggregates.recurringFillers(turns)
        assertEquals(listOf("um" to 5, "like" to 4, "uh" to 1), recurring)
    }

    @Test
    fun `wpmDelta requires at least two turns`() {
        assertNull(ConversationAggregates.wpmDelta(emptyList()))
        assertNull(ConversationAggregates.wpmDelta(listOf(turn(0, emptyMap(), wpm = 100f))))
        val delta = ConversationAggregates.wpmDelta(
            listOf(turn(0, emptyMap(), wpm = 120f), turn(1, emptyMap(), wpm = 145f))
        )
        assertEquals(25f, delta!!, 0.01f)
    }

    @Test
    fun `scoreTrendByDimension flags improving when slope is positive`() {
        val turns = listOf(
            turn(0, mapOf("fluency" to 2)),
            turn(1, mapOf("fluency" to 4)),
            turn(2, mapOf("fluency" to 6)),
        )
        val trend = ConversationAggregates.scoreTrendByDimension(turns)
        assertEquals(Trend.IMPROVING, trend["fluency"])
    }

    @Test
    fun `scoreTrendByDimension flags declining for negative slope`() {
        val turns = listOf(
            turn(0, mapOf("rate" to 6)),
            turn(1, mapOf("rate" to 4)),
            turn(2, mapOf("rate" to 2)),
        )
        assertEquals(Trend.DECLINING, ConversationAggregates.scoreTrendByDimension(turns)["rate"])
    }

    @Test
    fun `scoreTrendByDimension flags flat for near-zero slope`() {
        val turns = listOf(
            turn(0, mapOf("volume" to 4)),
            turn(1, mapOf("volume" to 4)),
            turn(2, mapOf("volume" to 4)),
        )
        assertEquals(Trend.FLAT, ConversationAggregates.scoreTrendByDimension(turns)["volume"])
    }

    @Test
    fun `scoreTrendByDimension is empty with fewer than two turns`() {
        val trend = ConversationAggregates.scoreTrendByDimension(
            listOf(turn(0, mapOf("fluency" to 3)))
        )
        assertTrue(trend.isEmpty())
    }
}
