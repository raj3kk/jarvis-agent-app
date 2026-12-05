package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (S9) — unit tests for the prune policy: disabled skills
 * are NEVER victims, only enabled ones go, oldest lastUsedAtMs +
 * lowest useCount first, and the cap is 100. Also covers the
 * prune chat line (never the trigger text) and the durable
 * prune-notice JSON seam. Pure JVM, no Android — runs in the
 * local harness and in CI.
 */
class SkillPrunePolicyTest {

    private fun manifest(
        id: String,
        trigger: String,
        displayName: String = trigger,
        lastUsedAtMs: Long = 0L,
        useCount: Int = 0,
        enabled: Boolean = true
    ) = LocalSkillManifest(
        id = id,
        trigger = trigger,
        displayName = displayName,
        steps = listOf(LearnedStep("OPEN_APP", "com.example.app")),
        lastUsedAtMs = lastUsedAtMs,
        useCount = useCount,
        enabled = enabled
    )

    @Test
    fun capIs100() {
        assertEquals(100, LearnedRoutineStore.MAX_SKILLS)
    }

    @Test
    fun disabledSkillIsNeverTheVictim() {
        val skills = listOf(
            manifest("disabled-stale", "purana kaam", lastUsedAtMs = 0L, useCount = 0, enabled = false),
            manifest("enabled-fresh", "naya kaam", lastUsedAtMs = 999L, useCount = 99, enabled = true)
        )
        // The only enabled skill is picked even though it is the
        // freshest and most-used one in the list.
        assertEquals("enabled-fresh", LearnedRoutineStore.pickPruneVictim(skills)?.id)
    }

    @Test
    fun allDisabledMeansNoVictim() {
        val skills = listOf(
            manifest("d1", "kaam ek", enabled = false),
            manifest("d2", "kaam do", enabled = false)
        )
        assertEquals(null, LearnedRoutineStore.pickPruneVictim(skills))
        assertTrue(LearnedRoutineStore.selectPruneVictims(skills, cap = 1).isEmpty())
        assertEquals(null, LearnedRoutineStore.pickPruneVictim(emptyList()))
    }

    @Test
    fun victimIsOldestLastUsedThenLowestUseCount() {
        val skills = listOf(
            manifest("recent", "recent kaam", lastUsedAtMs = 5000L, useCount = 0),
            manifest("old-used", "purana used kaam", lastUsedAtMs = 1000L, useCount = 50),
            manifest("old-unused", "purana unused kaam", lastUsedAtMs = 1000L, useCount = 1),
            manifest("never-used", "kabhi nahi kaam", lastUsedAtMs = 0L, useCount = 9)
        )
        // Never used (lastUsed 0) beats everything, regardless of useCount.
        assertEquals("never-used", LearnedRoutineStore.pickPruneVictim(skills)?.id)
        val withoutNever = skills.filterNot { it.id == "never-used" }
        // Same lastUsedAtMs -> lowest useCount wins.
        assertEquals("old-unused", LearnedRoutineStore.pickPruneVictim(withoutNever)?.id)
    }

    @Test
    fun selectPruneVictimsTrimsToCapInOrder() {
        val skills = (1..105).map { i ->
            manifest("s$i", "kaam $i", lastUsedAtMs = i.toLong(), useCount = i)
        }
        val victims = LearnedRoutineStore.selectPruneVictims(skills)
        assertEquals(5, victims.size)
        assertEquals(listOf("s1", "s2", "s3", "s4", "s5"), victims.map { it.id })
        // At/below the cap nothing is pruned.
        assertTrue(LearnedRoutineStore.selectPruneVictims(skills.take(100)).isEmpty())
    }

    @Test
    fun selectPruneVictimsStopsWhenOnlyDisabledRemain() {
        // 3 enabled + 102 disabled, cap 100: only the 3 enabled
        // can go; the list honestly stays over the cap afterwards.
        val skills = (1..3).map { i ->
            manifest("e$i", "enabled kaam $i", lastUsedAtMs = i.toLong())
        } + (1..102).map { i ->
            manifest("d$i", "disabled kaam $i", enabled = false)
        }
        val victims = LearnedRoutineStore.selectPruneVictims(skills, cap = 100)
        assertEquals(listOf("e1", "e2", "e3"), victims.map { it.id })
    }

    @Test
    fun pruneChatLineNeverContainsTriggerText() {
        // Learned skills carry the trigger as displayName — the
        // line must name the id instead.
        val learned = manifest("1765000000000", "mummy ko message bhejo")
        val line = LearnedRoutineStore.pruneChatLine(learned)
        assertFalse(line.contains("mummy ko message bhejo"))
        assertTrue(line.contains("1765000000000"))

        // A distinct displayName IS named.
        val named = manifest("s1", "mummy ko message bhejo", displayName = "Mummy Message")
        val namedLine = LearnedRoutineStore.pruneChatLine(named)
        assertTrue(namedLine.contains("Mummy Message"))
        assertFalse(namedLine.contains("mummy ko message bhejo"))
    }

    @Test
    fun pruneNoticesJsonRoundTripAndSkipsMalformedRows() {
        val notices = listOf(
            PruneNotice("id-1", "", useCount = 3, prunedAtMs = 111L),
            PruneNotice("id-2", "Mummy Message", useCount = 0, prunedAtMs = 222L)
        )
        val json = LearnedRoutineStore.pruneNoticesToJson(notices)
        val parsed = LearnedRoutineStore.pruneNoticesFromJson(json)
        assertEquals(2, parsed.size)
        assertEquals("id-1", parsed[0].skillId)
        assertEquals("", parsed[0].displayName)
        assertEquals(3, parsed[0].useCount)
        assertEquals(111L, parsed[0].prunedAtMs)
        assertEquals("Mummy Message", parsed[1].displayName)

        val mixed = JSONArray(
            """[{"skillId":"ok","useCount":1,"prunedAtMs":5},{"noId":true},null]"""
        )
        val parsedMixed = LearnedRoutineStore.pruneNoticesFromJson(mixed)
        assertEquals(1, parsedMixed.size)
        assertEquals("ok", parsedMixed[0].skillId)
        assertTrue(LearnedRoutineStore.pruneNoticesFromJson(null).isEmpty())
        assertTrue(LearnedRoutineStore.pruneNoticesFromJson(JSONArray()).isEmpty())
    }

    @Test
    fun pruneNoticesToJsonNeverStoresTriggerAsDisplayName() {
        // The store layer only records a displayName that differs
        // from the trigger; this guards the JSON seam's contract
        // (an empty displayName round-trips as empty).
        val json = LearnedRoutineStore.pruneNoticesToJson(
            listOf(PruneNotice("id-1", "", useCount = 0, prunedAtMs = 1L))
        )
        assertEquals("", (json.get(0) as JSONObject).optString("displayName", ""))
    }
}
