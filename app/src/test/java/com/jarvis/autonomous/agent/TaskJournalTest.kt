package com.jarvis.autonomous.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.19-PRO (vc 101) — the durable task journal (L1/L2/L4).
 * Pure JVM: entry ids, upsert/cap, auto-resume + card filters,
 * continuation cap, prune, and JSON round-trip — no Android.
 */
class TaskJournalTest {

    private fun entry(
        id: String = "LOOP|abc|2026-12-09",
        kind: TaskKind = TaskKind.LOOP,
        goal: String = "test goal",
        chunkIndex: Int = 0,
        status: JournalStatus = JournalStatus.RUNNING,
        stepIndex: Int = 0,
        trajectory: List<String> = emptyList(),
        updatedAtMs: Long = 1_000_000L,
        dayKey: String = "2026-12-09"
    ) = JournalEntry(
        id = id, kind = kind, goal = goal, chunkIndex = chunkIndex,
        status = status, stepIndex = stepIndex, trajectory = trajectory,
        llmCallsUsed = 0, workUnitsDone = 0, skillId = "",
        remainingSkillSteps = emptyList(), browserTaskId = "",
        browserUrl = "", createdAtMs = updatedAtMs,
        updatedAtMs = updatedAtMs, dayKey = dayKey
    )

    // ---- entryId / dayKey ----

    @Test
    fun `entryId is stable for the same kind goal and day`() {
        val a = TaskJournal.entryId(TaskKind.LOOP, "do the thing", "2026-12-09")
        val b = TaskJournal.entryId(TaskKind.LOOP, "do the thing", "2026-12-09")
        assertEquals(a, b)
    }

    @Test
    fun `entryId differs across kind goal and day`() {
        val base = TaskJournal.entryId(TaskKind.LOOP, "do the thing", "2026-12-09")
        assertNotEquals(base, TaskJournal.entryId(TaskKind.PLAN, "do the thing", "2026-12-09"))
        assertNotEquals(base, TaskJournal.entryId(TaskKind.LOOP, "do another", "2026-12-09"))
        assertNotEquals(base, TaskJournal.entryId(TaskKind.LOOP, "do the thing", "2026-12-10"))
    }

    @Test
    fun `dayKeyFor returns a yyyy-MM-dd date`() {
        val key = TaskJournal.dayKeyFor(1_765_000_000_000L)
        assertTrue(key.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }

    // ---- upsert / cap ----

    @Test
    fun `upsert replaces an entry with the same id`() {
        val first = entry(status = JournalStatus.RUNNING, stepIndex = 1)
        val second = entry(status = JournalStatus.DONE, stepIndex = 5)
        val out = TaskJournal.upsert(listOf(first), second)
        assertEquals(1, out.size)
        assertEquals(JournalStatus.DONE, out[0].status)
        assertEquals(5, out[0].stepIndex)
    }

    @Test
    fun `upsert caps at MAX_ENTRIES dropping oldest terminal first`() {
        val entries = (0 until TaskJournal.MAX_ENTRIES).map { i ->
            entry(
                id = "LOOP|g$i|2026-12-09", goal = "goal $i",
                status = if (i < 5) JournalStatus.DONE else JournalStatus.RUNNING,
                updatedAtMs = 1_000_000L + i
            )
        }
        val extra = entry(
            id = "LOOP|new|2026-12-09", goal = "new goal",
            status = JournalStatus.RUNNING, updatedAtMs = 2_000_000L
        )
        val out = TaskJournal.upsert(entries, extra)
        assertEquals(TaskJournal.MAX_ENTRIES, out.size)
        // The 5 oldest DONE entries are the drop candidates — at
        // least the oldest DONE (goal 0) is gone, the new entry stays.
        assertFalse(out.any { it.goal == "goal 0" })
        assertTrue(out.any { it.goal == "new goal" })
    }

    // ---- auto-resume / card filters ----

    @Test
    fun `resumableForAutoResume keeps RUNNING QUEUED CONTINUED within 72h`() {
        val now = 1_000_000_000L
        val entries = listOf(
            entry(id = "a", status = JournalStatus.RUNNING, updatedAtMs = now - 1_000L),
            entry(id = "b", status = JournalStatus.QUEUED, updatedAtMs = now - 1_000L),
            entry(id = "c", status = JournalStatus.CONTINUED, updatedAtMs = now - 1_000L),
            entry(id = "d", status = JournalStatus.DONE, updatedAtMs = now - 1_000L),
            entry(id = "e", status = JournalStatus.FAILED, stepIndex = 3, updatedAtMs = now - 1_000L),
            entry(id = "f", status = JournalStatus.PARKED, updatedAtMs = now - 1_000L),
            entry(id = "g", status = JournalStatus.RUNNING, updatedAtMs = now - TaskJournal.AUTO_RESUME_MAX_AGE_MS - 1L)
        )
        val out = TaskJournal.resumableForAutoResume(entries, now)
        assertEquals(setOf("a", "b", "c"), out.map { it.id }.toSet())
    }

    @Test
    fun `resumableForCard adds FAILED with progress`() {
        val now = 1_000_000_000L
        val entries = listOf(
            entry(id = "a", status = JournalStatus.RUNNING, updatedAtMs = now - 1_000L),
            entry(id = "b", status = JournalStatus.FAILED, stepIndex = 3, updatedAtMs = now - 1_000L),
            entry(id = "c", status = JournalStatus.FAILED, stepIndex = 0, updatedAtMs = now - 1_000L),
            entry(id = "d", status = JournalStatus.FAILED, stepIndex = 0, trajectory = listOf("step 1"), updatedAtMs = now - 1_000L)
        )
        val out = TaskJournal.resumableForCard(entries, now)
        assertEquals(setOf("a", "b", "d"), out.map { it.id }.toSet())
    }

    // ---- continuation cap ----

    @Test
    fun `continuationCount counts chunks and canContinue caps at 8`() {
        val day = "2026-12-09"
        val entries = listOf(
            entry(id = "a", goal = "g", chunkIndex = 0, dayKey = day),
            entry(id = "b", goal = "g", chunkIndex = 6, dayKey = day),
            entry(id = "c", goal = "other", chunkIndex = 7, dayKey = day),
            entry(id = "d", goal = "g", chunkIndex = 2, dayKey = "2026-12-08")
        )
        // Highest chunkIndex for "g" today is 6 → count 7.
        assertEquals(7, TaskJournal.continuationCount(entries, "g", day))
        assertTrue(TaskJournal.canContinue(entries, "g", day))
        val capped = entries + entry(id = "e", goal = "g", chunkIndex = 7, dayKey = day)
        assertEquals(8, TaskJournal.continuationCount(capped, "g", day))
        assertFalse(TaskJournal.canContinue(capped, "g", day))
    }

    // ---- prune ----

    @Test
    fun `prune drops terminal entries older than 7 days and keeps live ones`() {
        val now = 1_000_000_000L
        val old = now - TaskJournal.PRUNE_AFTER_MS - 1L
        val entries = listOf(
            entry(id = "a", status = JournalStatus.DONE, updatedAtMs = old),
            entry(id = "b", status = JournalStatus.FAILED, updatedAtMs = old),
            entry(id = "c", status = JournalStatus.RUNNING, updatedAtMs = old),
            entry(id = "d", status = JournalStatus.DONE, updatedAtMs = now - 1_000L)
        )
        val out = TaskJournal.prune(entries, now)
        assertEquals(setOf("c", "d"), out.map { it.id }.toSet())
    }

    // ---- JSON round-trip ----

    @Test
    fun `toJson fromJson round-trips an entry`() {
        val original = entry(
            kind = TaskKind.SKILL, goal = "skill goal", chunkIndex = 2,
            status = JournalStatus.QUEUED, stepIndex = 7,
            trajectory = listOf("step 1", "step 2")
        ).copy(skillId = "weather", remainingSkillSteps = listOf("s3", "s4"))
        val restored = TaskJournal.fromJson(TaskJournal.toJson(original))
        assertEquals(original, restored)
    }

    @Test
    fun `fromJson returns null on a corrupt object`() {
        assertNull(TaskJournal.fromJson(JSONObject().put("kind", "BOGUS")))
        assertNull(TaskJournal.fromJson(JSONObject()))
        assertNull(TaskJournal.fromJson(JSONObject().put("id", "x")))
    }
}
