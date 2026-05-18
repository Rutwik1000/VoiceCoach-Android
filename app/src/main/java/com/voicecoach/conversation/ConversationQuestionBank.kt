package com.voicecoach.conversation

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

object ConversationQuestionBank {

    private const val ASSET_PATH = "conversation-questions.json"
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var cached: List<String>? = null

    /** Returns a random starter prompt. Loads the bank lazily on first call and caches it. */
    fun random(context: Context): String {
        val list = cached ?: load(context).also { cached = it }
        require(list.isNotEmpty()) { "Question bank is empty" }
        return list.random()
    }

    private fun load(context: Context): List<String> {
        val text = context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
        return json.decodeFromString<Bank>(text).questions
    }

    @Serializable
    private data class Bank(val version: Int, val questions: List<String>)
}
