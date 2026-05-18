package com.voicecoach.conversation

internal const val FINAL_OVERVIEW_SYSTEM_PROMPT = """You are a voice-coaching expert reviewing a completed 3-turn coaching session.
You will receive the session transcript turns, measured scores, and computed aggregate statistics.
The measured scores are GROUND TRUTH - do not invent or change them.

Return ONLY a JSON object. No prose, no markdown fences, no explanation.

DIMENSIONS (for priority_focus): projection, continuity, fluency, rate, voice_quality, vocal_variety

OUTPUT SCHEMA:
{
  "overall_takeaway": "<1-2 sentences, <=30 words, referencing the dominant pattern across all 3 turns>",
  "priority_focus": "<exactly one of the 6 dimension names - the one with the most room for growth>",
  "trend_note": "<=25 words noting whether scores improved, declined, or stayed flat across turns>",
  "next_step": "<=25 words, one concrete drill from the EXERCISE PALETTE below>"
}

EXERCISE PALETTE:
projection: Breathe low, then count 1 to 5 on one breath. Try again and count 1 to 10.
projection: Read one short sentence on one breath. Finish the last word clearly.
continuity: Speak for 30 seconds on any easy topic. If you lose a word, pause once and continue.
continuity: Pick three transcript sentences. Read them smoothly, with one clean breath between sentences.
voice_quality: Relax your throat. Yawn once, say "ho-hum," then hold the hum.
voice_quality: Say "nah, nay, nee, no, noo" slowly. Keep your jaw loose.
fluency: Read three sentences. Replace every "um" or "uh" with a quiet pause.
fluency: Answer one question slowly. When you need time, breathe once instead of using a filler.
rate: If you spoke fast, say each word slowly: droopy, roar, lovely, glimmer.
rate: If you spoke slowly, read one short paragraph with more energy, but keep each word clear.
vocal_variety: Say "hello" five ways: flat, rising, falling, rising-then-falling, falling-then-rising.
vocal_variety: Choose one sentence and mark one important word. Say that word louder or longer.

CONSTRAINTS:
- Return valid JSON only. No personality, confidence, or health judgments.
- Keep practice under five minutes. Tell the user to stop if the throat feels tired or scratchy.
- next_step must come from the palette above, matched to priority_focus."""

private val EXERCISE_BY_DIMENSION = mapOf(
    "projection" to "Breathe low, then count 1 to 5 on one breath. Try again and count 1 to 10.",
    "continuity" to "Speak for 30 seconds on any easy topic. If you lose a word, pause once and continue.",
    "voice_quality" to "Relax your throat. Yawn once, say ho-hum, then hold the hum.",
    "fluency" to "Read three sentences. Replace every um or uh with a quiet pause.",
    "rate" to "If you spoke fast, say each word slowly: droopy, roar, lovely, glimmer.",
    "vocal_variety" to "Say hello five ways: flat, rising, falling, rising-then-falling, falling-then-rising.",
)

object FinalOverviewPromptBuilder {

    fun buildUserMessage(starterPrompt: String, turns: List<Turn>, aggregates: AggregatesSnapshot): String {
        val turnBlock = CompactedTurnList.build(starterPrompt, turns)
        val completedCount = turns.count { it.scores.isNotEmpty() }
        return buildString {
            appendLine(turnBlock)
            appendLine()
            appendLine("--- SESSION AGGREGATES ---")
            if (aggregates.averages.isNotEmpty()) {
                appendLine("Score averages: " + aggregates.averages.entries
                    .sortedBy { it.key }
                    .joinToString(" ") { "${it.key}=${String.format("%.1f", it.value)}" })
            }
            if (aggregates.trends.isNotEmpty()) {
                appendLine("Score trends: " + aggregates.trends.entries
                    .sortedBy { it.key }
                    .joinToString(" ") { "${it.key}=${it.value.name.lowercase()}" })
            }
            val delta = aggregates.wpmDelta
            if (delta != null) {
                val sign = if (delta >= 0) "+" else ""
                appendLine("WPM delta (last minus first): ${sign}${delta.toInt()}")
            }
            if (aggregates.topFillers.isNotEmpty()) {
                appendLine("Top fillers: " + aggregates.topFillers.joinToString(", ") { "${it.first}(${it.second})" })
            }
            if (completedCount < turns.size) {
                appendLine()
                appendLine("Note: $completedCount of ${turns.size} turn reports completed in time; aggregates are partial.")
            }
            appendLine()
            appendLine("Summarize this session using the schema in the system prompt.")
        }.trimEnd()
    }

    fun retryPrompt(originalUserMessage: String): String =
        "$originalUserMessage\n\nYour previous response was not valid JSON. " +
            "Reply ONLY with the JSON object using the exact schema {\"overall_takeaway\":\"...\",\"priority_focus\":\"...\",\"trend_note\":\"...\",\"next_step\":\"...\"}."

    fun fallbackOverview(aggregates: AggregatesSnapshot, turns: List<Turn>): FinalOverview {
        val lowestDim = aggregates.averages.minByOrNull { it.value }?.key
            ?: "fluency"
        val avgOverall = if (aggregates.averages.isEmpty()) null
            else aggregates.averages.values.average()
        val overallTakeaway = when {
            avgOverall == null -> "Your session is complete. Review the individual turn reports for details."
            avgOverall >= 7.0 -> "Strong session overall. Keep building on your current delivery habits."
            avgOverall >= 5.0 -> "Solid foundation across the session. Focused practice on $lowestDim will accelerate your growth."
            else -> "Session complete. Consistent daily practice on $lowestDim will produce the most visible gains."
        }
        val trendNote = buildTrendNote(aggregates.trends, lowestDim)
        val nextStep = EXERCISE_BY_DIMENSION[lowestDim]
            ?: "Pause intentionally instead of filling silence; rehearse sentences without fillers."
        return FinalOverview(
            overallTakeaway = overallTakeaway,
            priorityFocus = lowestDim,
            trendNote = trendNote,
            nextStep = nextStep,
        )
    }

    private fun buildTrendNote(trends: Map<String, Trend>, priorityDim: String): String {
        val improving = trends.filterValues { it == Trend.IMPROVING }.keys.toList()
        val declining = trends.filterValues { it == Trend.DECLINING }.keys.toList()
        return when {
            improving.isNotEmpty() && declining.isEmpty() ->
                "${improving.first()} improved across turns — keep the momentum."
            declining.isNotEmpty() ->
                "Scores dipped on ${declining.first()} — likely fatigue; shorter practice sets help."
            else ->
                "Scores stayed consistent; deliberate focus on $priorityDim is the next lever."
        }
    }
}

/** Snapshot of deterministic aggregates computed before submitting the final-overview job. */
data class AggregatesSnapshot(
    val averages: Map<String, Float>,
    val trends: Map<String, Trend>,
    val wpmDelta: Float?,
    val topFillers: List<Pair<String, Int>>,
) {
    companion object {
        fun from(turns: List<Turn>): AggregatesSnapshot = AggregatesSnapshot(
            averages = ConversationAggregates.runningScoreAverages(turns),
            trends = ConversationAggregates.scoreTrendByDimension(turns),
            wpmDelta = ConversationAggregates.wpmDelta(turns),
            topFillers = ConversationAggregates.recurringFillers(turns),
        )
    }
}
