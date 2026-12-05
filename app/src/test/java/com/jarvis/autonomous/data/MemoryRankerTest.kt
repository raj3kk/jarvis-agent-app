package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3.5 (1.31.0) — unit tests for MemoryIndex.rankCandidates: the
 * weighted ranking (IDF per keyword + goal-phrase bonus + recency
 * bonus) over the existing turn-keyword index.
 */
class MemoryRankerTest {

    private fun tenTurns() = (0..9).map { "t$it" }

    @Test
    fun emptyQueryReturnsEmpty() {
        assertEquals(
            emptyList<String>(),
            MemoryIndex.rankCandidates(emptyList(), mapOf("kaam" to listOf("t1")), mapOf(), listOf("t1"))
        )
    }

    @Test
    fun noMatchReturnsEmpty() {
        assertEquals(
            emptyList<String>(),
            MemoryIndex.rankCandidates(
                listOf("flipify"), mapOf("kaam" to listOf("t1")),
                mapOf("t1" to "kaam ho gaya"), listOf("t1")
            )
        )
    }

    @Test
    fun rareKeywordBeatsCommonKeyword() {
        // "flipify" lives in 1 turn, "kaam" in all 10. The turn with
        // BOTH must rank first even though it is old (t3) and the
        // kaam-only newest turn (t9) is fresh.
        val order = tenTurns()
        val postings = mapOf(
            "flipify" to listOf("t3"),
            "kaam" to order
        )
        val summaries = mapOf("t3" to "flipify dealer kaam", "t9" to "kaam ho gaya")
        val ranked = MemoryIndex.rankCandidates(listOf("flipify", "kaam"), postings, summaries, order)
        assertEquals("t3", ranked.first())
        assertTrue(ranked.contains("t9"))
    }

    @Test
    fun recencyBreaksTiesBetweenEqualMatches() {
        val order = tenTurns()
        val postings = mapOf("kaam" to listOf("t1", "t5"))
        val ranked = MemoryIndex.rankCandidates(listOf("kaam"), postings, mapOf(), order)
        assertEquals(listOf("t5", "t1"), ranked)
    }

    @Test
    fun recencyNeverOutweighsAnExtraKeywordMatch() {
        // Nine turns match BOTH common keywords; the newest turn
        // (t9) matches only one. Even with max recency (+0.5), the
        // 1-match turn must rank below every 2-match turn — so it
        // must not even make the top 5, while the newest 2-match
        // turn (t8) ranks first.
        val order = tenTurns()
        val postings = mapOf("kaam" to order, "dealer" to order.dropLast(1))
        val ranked = MemoryIndex.rankCandidates(listOf("kaam", "dealer"), postings, mapOf(), order)
        assertEquals("t8", ranked.first())
        assertFalse(ranked.contains("t9"))
    }

    @Test
    fun idfBeatsRecencyForOldRareTurn() {
        // t0 is the oldest turn but the ONLY one carrying the rare
        // keyword "dealer" — it must still rank first over the
        // newest turn that only matches the common keyword.
        val order = tenTurns()
        val postings = mapOf("kaam" to order, "dealer" to listOf("t0"))
        val ranked = MemoryIndex.rankCandidates(listOf("kaam", "dealer"), postings, mapOf(), order)
        assertEquals("t0", ranked.first())
        assertEquals("t9", ranked[1])
    }

    @Test
    fun goalPhraseBonusBeatsRecency() {
        // Both turns match both keywords. t1's summary has the goal
        // phrase "flipify dealer" in order; t2 has the words
        // scattered and is NEWER. The phrase bonus (+0.75) must beat
        // the recency bonus (max +0.5).
        val order = listOf("t1", "t2")
        val postings = mapOf(
            "flipify" to listOf("t1", "t2"),
            "dealer" to listOf("t1", "t2")
        )
        val summaries = mapOf(
            "t1" to "flipify dealer dhundo",
            "t2" to "dealer ka kaam, flipify bhi"
        )
        val ranked = MemoryIndex.rankCandidates(
            listOf("flipify", "dealer"), postings, summaries, order
        )
        assertEquals(listOf("t1", "t2"), ranked)
    }

    @Test
    fun topKIsFive() {
        val order = (0..6).map { "t$it" }
        val postings = mapOf("kaam" to order)
        val ranked = MemoryIndex.rankCandidates(listOf("kaam"), postings, mapOf(), order)
        assertEquals(5, ranked.size)
        assertEquals(listOf("t6", "t5", "t4", "t3", "t2"), ranked)
    }
}
