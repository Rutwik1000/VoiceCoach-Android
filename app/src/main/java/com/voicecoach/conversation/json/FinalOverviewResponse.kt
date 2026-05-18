package com.voicecoach.conversation.json

import com.voicecoach.conversation.FinalOverview
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val VALID_DIMENSIONS = setOf(
    "projection", "continuity", "fluency", "rate", "voice_quality", "vocal_variety",
)

@Serializable
data class FinalOverviewResponse(
    @SerialName("overall_takeaway") val overallTakeaway: String,
    @SerialName("priority_focus") val priorityFocus: String,
    @SerialName("trend_note") val trendNote: String,
    @SerialName("next_step") val nextStep: String,
)

object FinalOverviewParser {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = false
        isLenient = false
    }

    fun parseOrNull(raw: String): FinalOverview? {
        val objectText = extractOuterJsonObject(raw) ?: return null
        val response = runCatching { json.decodeFromString<FinalOverviewResponse>(objectText) }
            .getOrNull() ?: return null
        if (response.overallTakeaway.isBlank()) return null
        if (response.priorityFocus !in VALID_DIMENSIONS) return null
        if (response.trendNote.isBlank()) return null
        if (response.nextStep.isBlank()) return null
        return FinalOverview(
            overallTakeaway = response.overallTakeaway.trim(),
            priorityFocus = response.priorityFocus.trim(),
            trendNote = response.trendNote.trim(),
            nextStep = response.nextStep.trim(),
        )
    }
}
