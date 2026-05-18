package com.voicecoach.conversation.json

/**
 * Lifts the outer `{ ... }` substring from mixed text (Gemma often emits surrounding prose).
 * Handles braces inside JSON strings and backslash-escaped quotes.
 * Returns null if no balanced object is found.
 */
internal fun extractOuterJsonObject(s: String): String? {
    val firstBrace = s.indexOf('{')
    if (firstBrace == -1) return null
    var depth = 0
    var inStr = false
    var esc = false
    for (i in firstBrace until s.length) {
        val c = s[i]
        if (esc) { esc = false; continue }
        if (c == '\\' && inStr) { esc = true; continue }
        if (c == '"') { inStr = !inStr; continue }
        if (!inStr) when (c) {
            '{' -> depth++
            '}' -> {
                depth--
                if (depth == 0) return s.substring(firstBrace, i + 1)
            }
        }
    }
    return null
}
