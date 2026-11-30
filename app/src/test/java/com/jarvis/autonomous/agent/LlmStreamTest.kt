package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 1.28.0 (F15/F2) — streaming sentence-splitter tests.
 * Pure JVM: [splitStreamSentences] is a top-level pure function
 * (no Android, no client instance needed).
 */
class LlmStreamTest {

    @Test
    fun singleSentencePlusTail() {
        val (done, rest) = splitStreamSentences("Hello bhai. Kaise ho")
        assertEquals(listOf("Hello bhai."), done)
        assertEquals("Kaise ho", rest)
    }

    @Test
    fun multipleSentencesAllDone() {
        val (done, rest) = splitStreamSentences("Pehla. Dusra! Teesra?")
        assertEquals(listOf("Pehla.", "Dusra!", "Teesra?"), done)
        assertEquals("", rest)
    }

    @Test
    fun decimalIsNotABoundary() {
        val (done, rest) = splitStreamSentences("Price 3.5 hai. Theek hai")
        assertEquals(listOf("Price 3.5 hai."), done)
        assertEquals("Theek hai", rest)
    }

    @Test
    fun devanagariDandaEndsSentence() {
        val (done, rest) = splitStreamSentences("Sab badhiya। Tum batao")
        assertEquals(listOf("Sab badhiya।"), done)
        assertEquals("Tum batao", rest)
    }

    @Test
    fun noTerminatorStaysInTail() {
        val (done, rest) = splitStreamSentences("no terminator here")
        assertEquals(emptyList<String>(), done)
        assertEquals("no terminator here", rest)
    }

    @Test
    fun emptyBufferIsEmpty() {
        val (done, rest) = splitStreamSentences("")
        assertEquals(emptyList<String>(), done)
        assertEquals("", rest)
    }

    @Test
    fun sentenceAtEndWithoutTrailingSpace() {
        val (done, rest) = splitStreamSentences("Ho gaya.")
        assertEquals(listOf("Ho gaya."), done)
        assertEquals("", rest)
    }

    @Test
    fun incrementalChunksSplitAcrossBoundaries() {
        // Chunk 1 ends mid-sentence; chunk 2 completes it and starts another.
        val (done1, rest1) = splitStreamSentences("Hello bhai, kaise")
        assertEquals(emptyList<String>(), done1)
        assertEquals("Hello bhai, kaise", rest1)
        val (done2, rest2) = splitStreamSentences(rest1 + " ho? Main theek hoon.")
        assertEquals(listOf("Hello bhai, kaise ho?", "Main theek hoon."), done2)
        assertEquals("", rest2)
    }
}
