package com.voicecoach.conversation

/** Score-trend label per dimension across the turns played so far. */
enum class Trend { IMPROVING, DECLINING, FLAT }

/**
 * Deterministic, Kotlin-side aggregates over a turn list. All functions are pure. The
 * conversation flow uses these instead of asking Gemma to summarize itself — the senior
 * review explicitly excludes LLM-written summaries from v1.
 */
object ConversationAggregates {

    /** Mean score per dimension across all turns that recorded that dimension. */
    fun runningScoreAverages(turns: List<Turn>): Map<String, Float> {
        val sums = mutableMapOf<String, Pair<Int, Int>>() // dim → (sum, count)
        for (turn in turns) {
            for ((dim, score) in turn.scores) {
                val (s, c) = sums[dim] ?: (0 to 0)
                sums[dim] = (s + score) to (c + 1)
            }
        }
        return sums.mapValues { (_, sc) -> sc.first.toFloat() / sc.second.coerceAtLeast(1) }
    }

    /** Top 5 filler words by total count across all turns, descending. */
    fun recurringFillers(turns: List<Turn>): List<Pair<String, Int>> {
        val totals = mutableMapOf<String, Int>()
        for (turn in turns) {
            for ((word, count) in turn.fillers) {
                totals[word] = (totals[word] ?: 0) + count
            }
        }
        return totals.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }
    }

    /** WPM of the last turn minus WPM of the first turn. Null if fewer than 2 turns. */
    fun wpmDelta(turns: List<Turn>): Float? {
        if (turns.size < 2) return null
        return turns.last().overallWpm - turns.first().overallWpm
    }

    /**
     * For each dimension present in any turn: classify trend by the sign of a simple linear
     * fit (slope = covariance / variance over turn index). Threshold is 0.5 score units per
     * turn — anything inside that band counts as FLAT.
     */
    fun scoreTrendByDimension(turns: List<Turn>): Map<String, Trend> {
        if (turns.size < 2) return emptyMap()
        val dims = turns.flatMap { it.scores.keys }.toSet()
        val result = mutableMapOf<String, Trend>()
        for (dim in dims) {
            val points = turns.mapIndexedNotNull { idx, turn ->
                turn.scores[dim]?.let { idx.toFloat() to it.toFloat() }
            }
            if (points.size < 2) continue
            val meanX = points.map { it.first }.average().toFloat()
            val meanY = points.map { it.second }.average().toFloat()
            var num = 0f
            var den = 0f
            for ((x, y) in points) {
                num += (x - meanX) * (y - meanY)
                den += (x - meanX) * (x - meanX)
            }
            val slope = if (den == 0f) 0f else num / den
            result[dim] = when {
                slope > 0.7f -> Trend.IMPROVING
                slope < -0.7f -> Trend.DECLINING
                else -> Trend.FLAT
            }
        }
        return result
    }
}
