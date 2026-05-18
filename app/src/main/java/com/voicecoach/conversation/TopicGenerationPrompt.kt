package com.voicecoach.conversation

internal const val TOPIC_GENERATION_SYSTEM_PROMPT =
    "You are a topic labeler for a speech coaching app. " +
    "Given the user's spoken responses, output a concise topic label of 3 to 7 words that captures the main theme they discussed. " +
    "Output ONLY the label — no punctuation at the end, no quotes, no explanation."

internal object TopicGenerationPromptBuilder {
    fun buildUserMessage(turns: List<Turn>): String = buildString {
        appendLine("Here are the user's spoken responses:")
        turns.forEachIndexed { i, turn ->
            appendLine("Response ${i + 1}: ${turn.transcript}")
        }
        append("Generate the topic label.")
    }
}
