package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.30.0 (S7) — unit tests for the fuzzy/token-overlap trigger
 * matcher. Pure JVM, no Context, no Robolectric: the matcher is a
 * pure function over the stored routines.
 *
 * The threshold (Jaccard >= 0.60) is chosen so the old safety
 * example still holds: a phrase that only overlaps a routine must
 * NOT fire it.
 */
class RoutineFuzzyMatcherTest {

    private fun routine(trigger: String) = LearnedRoutine(
        id = trigger.hashCode().toString(),
        trigger = trigger,
        steps = listOf(LearnedStep(action = "OPEN_APP", target = "x"))
    )

    @Test
    fun paraphraseFires() {
        // "please play some lofi music" vs trigger "play lofi":
        // significant tokens {play, lofi, music} vs {play, lofi}
        // -> 2/3 = 0.67 >= 0.60.
        assertEquals(
            2.0 / 3.0,
            RoutineFuzzyMatcher.score("please play some lofi music", "play lofi"),
            0.001
        )
        val match = RoutineFuzzyMatcher.bestMatch(
            "please play some lofi music",
            listOf(routine("play lofi"))
        )
        assertEquals("play lofi", match?.trigger)
    }

    @Test
    fun partialOverlapDoesNotFire() {
        // The old safety example: "play lofi" vs
        // "play lofi and message mom" -> 2/4 = 0.50 < 0.60.
        assertEquals(
            0.5,
            RoutineFuzzyMatcher.score("play lofi", "play lofi and message mom"),
            0.001
        )
        assertNull(
            RoutineFuzzyMatcher.bestMatch(
                "play lofi",
                listOf(routine("play lofi and message mom"))
            )
        )
    }

    @Test
    fun singleSharedWordDoesNotFire() {
        // One shared word out of 2+ significant tokens on either
        // side can never reach 0.60.
        assertTrue(RoutineFuzzyMatcher.score("play jazz", "play lofi") < 0.60)
        assertNull(
            RoutineFuzzyMatcher.bestMatch("play jazz", listOf(routine("play lofi")))
        )
    }

    @Test
    fun wordOrderDoesNotMatter() {
        assertEquals(
            1.0,
            RoutineFuzzyMatcher.score("lofi play", "play lofi"),
            0.001
        )
        val match = RoutineFuzzyMatcher.bestMatch(
            "lofi play",
            listOf(routine("play lofi"))
        )
        assertEquals("play lofi", match?.trigger)
    }

    @Test
    fun emptyOrBlankScoresZero() {
        assertEquals(0.0, RoutineFuzzyMatcher.score("", "play lofi"), 0.001)
        assertEquals(0.0, RoutineFuzzyMatcher.score("play lofi", ""), 0.001)
        assertNull(RoutineFuzzyMatcher.bestMatch("", listOf(routine("play lofi"))))
        assertNull(RoutineFuzzyMatcher.bestMatch("play lofi", emptyList()))
    }

    @Test
    fun bestMatchPicksHighestScore() {
        val routines = listOf(
            routine("play lofi and message mom"),
            routine("play lofi music")
        )
        // "play lofi music please": vs #1 -> 2/5 = 0.40 (no fire);
        // vs #2 -> 3/3 = 1.0.
        val match = RoutineFuzzyMatcher.bestMatch("play lofi music please", routines)
        assertEquals("play lofi music", match?.trigger)
    }

    @Test
    fun fillerWordsDoNotChangeScore() {
        assertEquals(
            RoutineFuzzyMatcher.score("play lofi", "play lofi"),
            RoutineFuzzyMatcher.score("bhai jarvis play lofi please", "play lofi"),
            0.001
        )
    }
}
