package com.voicecoach.conversation

/**
 * Build the compacted turn-list block that the counter-question prompt sees. Format is fixed
 * and token-budgeted: the senior review caps the entire block at ~1 200 tokens. At 3 turns
 * × 30 s × ~280 tokens we are well inside; the budget exists as a guardrail.
 */
object CompactedTurnList {

    /** Approximate chars-per-token used throughout the existing pipeline (see VoiceAnalyzer:1619). */
    const val APPROX_CHARS_PER_TOKEN = 4
    const val MAX_TURN_LIST_TOKENS = 1_200
    private const val MAX_TURN_TRANSCRIPT_TOKENS_FULL = 280
    private const val MAX_TURN_TRANSCRIPT_TOKENS_TRUNCATED = 160

    fun build(starterPrompt: String, turns: List<Turn>): String {
        val full = formatBlock(starterPrompt, turns, MAX_TURN_TRANSCRIPT_TOKENS_FULL, dropRows = false)
        if (estimateTokens(full) <= MAX_TURN_LIST_TOKENS) return full
        val tight = formatBlock(starterPrompt, turns, MAX_TURN_TRANSCRIPT_TOKENS_TRUNCATED, dropRows = false)
        if (estimateTokens(tight) <= MAX_TURN_LIST_TOKENS) return tight
        return formatBlock(starterPrompt, turns, MAX_TURN_TRANSCRIPT_TOKENS_TRUNCATED, dropRows = true)
    }

    private fun formatBlock(
        starterPrompt: String,
        turns: List<Turn>,
        maxTranscriptTokens: Int,
        dropRows: Boolean,
    ): String = buildString {
        appendLine("STARTER: $starterPrompt")
        appendLine()
        turns.forEachIndexed { i, turn ->
            // When dropRows is set, strip SCORES/FILLERS from all but the most recent turn.
            val isLast = i == turns.lastIndex
            appendLine("TURN ${turn.index + 1}")
            appendLine("Q: ${turn.question}")
            appendLine("A: ${truncateByTokens(turn.transcript, maxTranscriptTokens)}")
            if (!dropRows || isLast) {
                if (turn.scores.isNotEmpty()) {
                    appendLine("SCORES: " + turn.scores.entries.joinToString(" ") { "${it.key}=${it.value}" })
                }
                if (turn.fillers.isNotEmpty()) {
                    appendLine("FILLERS: " + turn.fillers.entries.joinToString(" ") { "${it.key}×${it.value}" })
                }
                appendLine("WPM: ${turn.overallWpm.toInt()}")
            }
            appendLine()
        }
    }.trimEnd()

    private fun truncateByTokens(text: String, maxTokens: Int): String {
        val maxChars = maxTokens * APPROX_CHARS_PER_TOKEN
        if (text.length <= maxChars) return text
        return text.substring(0, maxChars).trimEnd() + " […]"
    }

    fun estimateTokens(text: String): Int = text.length / APPROX_CHARS_PER_TOKEN
}
