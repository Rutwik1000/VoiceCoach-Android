package com.voicecoach.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TokenMergeTest {

    @Test
    fun `mergeTokensToWords handles sentencepiece word starts and punctuation`() {
        val words = mergeTokensToWords(
            tokens = listOf("\u2581thank", "\u2581you", ",", "\u2581Toast", "masters", "."),
            timestamps = listOf(0.1f, 0.4f, 0.5f, 0.8f, 0.9f, 1.1f),
        )

        assertEquals(
            listOf(
                TimestampedWord("thank", 0.1f),
                TimestampedWord("you,", 0.4f),
                TimestampedWord("Toastmasters.", 0.8f),
            ),
            words,
        )
    }

    @Test
    fun `mergeTokensToWords handles space-prefixed word starts`() {
        val words = mergeTokensToWords(
            tokens = listOf(" over", " to", " you", "."),
            timestamps = listOf(0.0f, 0.2f, 0.4f, 0.5f),
        )

        assertEquals(
            listOf(
                TimestampedWord("over", 0.0f),
                TimestampedWord("to", 0.2f),
                TimestampedWord("you.", 0.4f),
            ),
            words,
        )
    }

    @Test
    fun `mergeTokensToWords only pairs available timestamps`() {
        val words = mergeTokensToWords(
            tokens = listOf("\u2581hello", "\u2581world"),
            timestamps = listOf(0.25f),
        )

        assertEquals(listOf(TimestampedWord("hello", 0.25f)), words)
    }

    @Test
    fun `assignWordsToSegments uses cumulative chunk local ranges`() {
        val segments = listOf(
            VadSegment(startSample = 4_000, samples = FloatArray(16_000)),
            VadSegment(startSample = 40_000, samples = FloatArray(16_000)),
        )
        val assigned = assignWordsToSegments(
            segments,
            listOf(
                TimestampedWord("early", -0.1f),
                TimestampedWord("first", 0.5f),
                TimestampedWord("boundary", 1.0f),
                TimestampedWord("second", 1.7f),
                TimestampedWord("late", 3.0f),
            ),
        )

        assertEquals(listOf("early", "first"), assigned[0].map { it.text })
        assertEquals(listOf("boundary", "second", "late"), assigned[1].map { it.text })
    }

    @Test
    fun `proportional fallback preserves Toastmasters phrases`() {
        val assigned = distributeTextProportionally(
            text = "thank you for listening over to you",
            segments = listOf(VadSegment(startSample = 0, samples = FloatArray(16_000))),
        )

        assertEquals(listOf(listOf("thank", "you", "for", "listening", "over", "to", "you")), assigned)
    }

    // --- mergeTokensToWords with durations ---

    @Test
    fun `mergeTokensToWords with durations computes word end times`() {
        val words = mergeTokensToWords(
            tokens = listOf("▁hello", "▁world"),
            timestamps = listOf(0.1f, 0.5f),
            durations = listOf(0.3f, 0.4f),
        )
        assertEquals(2, words.size)
        assertEquals(0.3f, words[0].durationSec, 0.001f)
        assertEquals(0.4f, words[1].durationSec, 0.001f)
        assertEquals(0.4f, words[0].endSec, 0.001f)
        assertEquals(0.9f, words[1].endSec, 0.001f)
    }

    @Test
    fun `mergeTokensToWords multi-token word accumulates duration to last token`() {
        val words = mergeTokensToWords(
            tokens = listOf("▁Toast", "masters", "."),
            timestamps = listOf(0.8f, 0.9f, 1.1f),
            durations = listOf(0.08f, 0.15f, 0.05f),
        )
        assertEquals(1, words.size)
        assertEquals("Toastmasters.", words[0].text)
        assertEquals(0.8f, words[0].timestampSec, 0.001f)
        // endSec = last token start + duration = 1.1 + 0.05 = 1.15, durationSec = 1.15 - 0.8 = 0.35
        assertEquals(0.35f, words[0].durationSec, 0.01f)
        assertEquals(1.15f, words[0].endSec, 0.01f)
    }

    @Test
    fun `mergeTokensToWords without durations produces zero durationSec`() {
        val words = mergeTokensToWords(
            tokens = listOf("▁hello", "▁world"),
            timestamps = listOf(0.1f, 0.5f),
        )
        assertEquals(0f, words[0].durationSec, 0.001f)
        assertEquals(0f, words[1].durationSec, 0.001f)
    }

    // --- splitWordsIntoSentences ---

    @Test
    fun `splitWordsIntoSentences empty input returns empty`() {
        assertEquals(emptyList<SentenceSpan>(), splitWordsIntoSentences(emptyList()))
    }

    @Test
    fun `splitWordsIntoSentences splits on period`() {
        val words = listOf(
            TimestampedWord("Hello", 0.0f, 0.3f),
            TimestampedWord("world.", 0.4f, 0.3f),
            TimestampedWord("How", 1.0f, 0.2f),
            TimestampedWord("are", 1.3f, 0.2f),
            TimestampedWord("you?", 1.6f, 0.3f),
        )
        val sentences = splitWordsIntoSentences(words)
        assertEquals(2, sentences.size)
        assertEquals("Hello world.", sentences[0].text)
        assertEquals("How are you?", sentences[1].text)
        assertEquals(0.0f, sentences[0].startSec, 0.001f)
        assertEquals(0.7f, sentences[0].endSec, 0.001f)
        assertEquals(1.0f, sentences[1].startSec, 0.001f)
        assertEquals(1.9f, sentences[1].endSec, 0.001f)
    }

    @Test
    fun `splitWordsIntoSentences handles no terminal punctuation`() {
        val words = listOf(
            TimestampedWord("hello", 0.0f, 0.3f),
            TimestampedWord("world", 0.4f, 0.3f),
        )
        val sentences = splitWordsIntoSentences(words)
        assertEquals(1, sentences.size)
        assertEquals("hello world", sentences[0].text)
        assertEquals(0.0f, sentences[0].startSec, 0.001f)
        assertEquals(0.7f, sentences[0].endSec, 0.001f)
    }

    @Test
    fun `splitWordsIntoSentences splits on exclamation mark`() {
        val words = listOf(
            TimestampedWord("Stop!", 0.0f, 0.5f),
            TimestampedWord("Listen", 0.8f, 0.4f),
            TimestampedWord("carefully.", 1.3f, 0.6f),
        )
        val sentences = splitWordsIntoSentences(words)
        assertEquals(2, sentences.size)
        assertEquals("Stop!", sentences[0].text)
        assertEquals("Listen carefully.", sentences[1].text)
    }

    // --- applySentenceSafeguards ---

    @Test
    fun `applySentenceSafeguards preserves normal sentences unchanged`() {
        val spans = listOf(
            SentenceSpan(
                listOf(
                    TimestampedWord("This", 0.0f, 0.2f),
                    TimestampedWord("is", 0.3f, 0.15f),
                    TimestampedWord("good.", 0.5f, 0.3f),
                ),
                0.0f, 4.0f,
            ),
            SentenceSpan(
                listOf(
                    TimestampedWord("And", 4.5f, 0.2f),
                    TimestampedWord("so", 4.8f, 0.2f),
                    TimestampedWord("is", 5.1f, 0.2f),
                    TimestampedWord("this.", 5.4f, 0.4f),
                ),
                4.5f, 8.0f,
            ),
        )
        val result = applySentenceSafeguards(spans)
        assertEquals(2, result.size)
        assertEquals("This is good.", result[0].text)
        assertEquals("And so is this.", result[1].text)
    }

    @Test
    fun `applySentenceSafeguards merges short sentence forward into next`() {
        val spans = listOf(
            SentenceSpan(
                listOf(TimestampedWord("Yes.", 0.0f, 0.3f)),
                0.0f, 0.3f,
            ),
            SentenceSpan(
                listOf(
                    TimestampedWord("I", 0.5f, 0.1f),
                    TimestampedWord("completely", 0.7f, 0.4f),
                    TimestampedWord("agree.", 1.2f, 0.4f),
                ),
                0.5f, 4.0f,
            ),
        )
        val result = applySentenceSafeguards(spans)
        assertEquals(1, result.size)
        assertEquals("Yes. I completely agree.", result[0].text)
        assertEquals(0.0f, result[0].startSec, 0.001f)
        assertEquals(4.0f, result[0].endSec, 0.001f)
    }

    @Test
    fun `applySentenceSafeguards merges short last sentence backward`() {
        val spans = listOf(
            SentenceSpan(
                listOf(
                    TimestampedWord("I", 0.0f, 0.1f),
                    TimestampedWord("agree", 0.2f, 0.4f),
                    TimestampedWord("completely.", 0.7f, 0.4f),
                ),
                0.0f, 4.0f,
            ),
            SentenceSpan(
                listOf(TimestampedWord("Yes.", 4.5f, 0.3f)),
                4.5f, 4.8f,
            ),
        )
        val result = applySentenceSafeguards(spans)
        assertEquals(1, result.size)
        assertEquals("I agree completely. Yes.", result[0].text)
    }

    @Test
    fun `applySentenceSafeguards splits long sentence at largest gap`() {
        // 20 words, each 0.3s with a 0.4s gap at index 9→10 (largest)
        val words = (0 until 20).map { i ->
            val gap = if (i == 10) 0.4f else 0.1f
            TimestampedWord("word$i", i * 0.7f + (if (i >= 10) gap else 0f), 0.3f)
        }
        val spans = listOf(SentenceSpan(words, words.first().timestampSec, words.last().endSec))
        val result = applySentenceSafeguards(spans, maxDurationSec = 12f)
        assertEquals(2, result.size)
        assertTrue(result.all { it.wordCount > 0 })
    }

    // --- mapChunkLocalSecToAbsoluteSample ---

    @Test
    fun `mapChunkLocalSecToAbsoluteSample maps within single segment`() {
        val segments = listOf(VadSegment(startSample = 8_000, samples = FloatArray(16_000)))
        // 0.5s into chunk = 8000 samples into chunk, absolute = 8000 + 8000 = 16000
        assertEquals(16_000, mapChunkLocalSecToAbsoluteSample(0.5f, segments))
    }

    @Test
    fun `mapChunkLocalSecToAbsoluteSample maps across segment gap`() {
        val segments = listOf(
            VadSegment(startSample = 0, samples = FloatArray(16_000)),       // local 0-1s
            VadSegment(startSample = 32_000, samples = FloatArray(16_000)),  // local 1-2s
        )
        // Local 0.5s -> within first segment, offset 8000, absolute = 0 + 8000 = 8000
        assertEquals(8_000, mapChunkLocalSecToAbsoluteSample(0.5f, segments))
        // Local 1.5s -> within second segment, offset 8000, absolute = 32000 + 8000 = 40000
        assertEquals(40_000, mapChunkLocalSecToAbsoluteSample(1.5f, segments))
    }

    @Test
    fun `mapChunkLocalSecToAbsoluteSample clamps before first segment`() {
        val segments = listOf(VadSegment(startSample = 5_000, samples = FloatArray(16_000)))
        assertEquals(5_000, mapChunkLocalSecToAbsoluteSample(-0.5f, segments))
    }

    @Test
    fun `mapChunkLocalSecToAbsoluteSample clamps after last segment`() {
        val segments = listOf(VadSegment(startSample = 0, samples = FloatArray(16_000)))
        // 1s past end, last segment ends at 16000, clamp to 16000
        assertEquals(16_000, mapChunkLocalSecToAbsoluteSample(2.0f, segments))
    }
}
