package com.voicecoach.conversation.json

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class CounterQuestionResponse(
    @SerialName("counter_question") val counterQuestion: String,
)

/**
 * Strict-ish JSON parser: locates the outer JSON object (Gemma often emits surrounding prose),
 * then decodes with `ignoreUnknownKeys = true` and `coerceInputValues = false`. Returns null
 * on any failure — caller decides whether to retry or fall back.
 */
object CounterQuestionParser {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = false
        isLenient = false
    }

    fun parseOrNull(raw: String): CounterQuestionResponse? {
        val objectText = extractOuterJsonObject(raw) ?: return null
        return runCatching { json.decodeFromString<CounterQuestionResponse>(objectText) }
            .getOrNull()
            ?.takeIf { it.counterQuestion.isNotBlank() }
    }
}
