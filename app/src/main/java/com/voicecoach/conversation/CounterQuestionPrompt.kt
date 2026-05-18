package com.voicecoach.conversation

internal const val COUNTER_QUESTION_SYSTEM_PROMPT = """You are a voice-coaching conversation partner.
You will receive past conversation turns (starter prompt, prior questions, prior answers).
Ask EXACTLY ONE follow-up question.

RULES:
- Build on what the user just said. Refer to a specific phrase from their last answer if useful.
- Do not coach delivery. Do not mention scores, pitch, WPM, fillers, or any metric.
- Do not summarize. Do not restate the user's answer.
- Do not infer personal details (job title, employer, age, health, relationships) beyond what was explicitly said.
- Keep it to one natural sentence ending in a question mark.
- Return valid JSON only.

OUTPUT SCHEMA: {"counter_question":"<one sentence question>"}"""

object CounterQuestionPromptBuilder {

    /** Default question used when both the model and a parse retry fail. */
    const val FALLBACK_QUESTION = "Can you give one concrete example from that situation?"

    fun build(turns: List<Turn>, starterPrompt: String): String {
        val turnBlock = CompactedTurnList.build(starterPrompt, turns)
        return buildString {
            appendLine(turnBlock)
            appendLine()
            appendLine("Ask one follow-up question that builds on the most recent answer.")
        }.trimEnd()
    }

    fun retryPrompt(originalUserMessage: String): String =
        "$originalUserMessage\n\nYour previous response was not valid JSON. Repeat your answer using the exact schema {\"counter_question\":\"...\"}."
}
