package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.66.0-PRO (vc 131) — unit tests for the durable skill-run
 * record (superpowers Phase 3). Pure JVM tests: the record is a
 * pure function on data + org.json — no Android, no Store.
 */
class SkillRunRecordTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `start creates a running run with no steps`() {
        val run = SkillRunRecord.start("cat-weather-news|1000", "cat-weather-news", "mausam batao", 1000L)
        assertEquals(SkillRunStatus.RUNNING, run.status)
        assertTrue(run.steps.isEmpty())
        assertFalse(run.truncated)
        assertEquals("cat-weather-news|1000", run.id)
    }

    @Test
    fun `run id is skill plus start time`() {
        assertEquals("cat-x|42", SkillRunRecord.runId("cat-x", 42L))
    }

    @Test
    fun `recorded steps keep order and results`() {
        var run = SkillRunRecord.start("id", "cat-x", "goal", now)
        run = SkillRunRecord.recordStep(run, "RESUME_TASK", "step 'RESUME_TASK' -> ok: resumed", now + 1)
        run = SkillRunRecord.recordStep(run, "follow-skill-instructions", "playbook armed", now + 2)
        assertEquals(2, run.steps.size)
        assertEquals("RESUME_TASK", run.steps[0].step)
        assertTrue(run.steps[0].result.contains("-> ok"))
        assertEquals("playbook armed", run.steps[1].result)
        assertEquals(SkillRunStatus.RUNNING, run.status)
    }

    @Test
    fun `finish closes done or failed`() {
        val run = SkillRunRecord.start("id", "cat-x", "goal", now)
        assertEquals(SkillRunStatus.DONE, SkillRunRecord.finish(run, true, now + 1).status)
        assertEquals(SkillRunStatus.FAILED, SkillRunRecord.finish(run, false, now + 1).status)
    }

    @Test
    fun `steps past the cap are dropped and the cut is recorded`() {
        var run = SkillRunRecord.start("id", "cat-x", "goal", now)
        for (i in 1..SkillRunRecord.MAX_STEPS_PER_RUN + 3) {
            run = SkillRunRecord.recordStep(run, "STEP_$i", "ok", now + i)
        }
        assertEquals(SkillRunRecord.MAX_STEPS_PER_RUN, run.steps.size)
        assertTrue(run.truncated)
        assertEquals("STEP_1", run.steps.first().step)
    }

    @Test
    fun `json round trip preserves everything`() {
        var run = SkillRunRecord.start("cat-x|100", "cat-x", "goal text", 100L)
        run = SkillRunRecord.recordStep(run, "OPEN_APP", "step 'OPEN_APP' -> ok: opened", 101L)
        run = SkillRunRecord.finish(run, false, 102L)
        val parsed = SkillRunRecord.fromJson(SkillRunRecord.toJson(run))
        assertEquals(run, parsed)
    }

    @Test
    fun `from json returns null for a corrupt record`() {
        assertNull(SkillRunRecord.fromJson(org.json.JSONObject().apply { put("goal", "x") }))
        assertNull(SkillRunRecord.fromJson(org.json.JSONObject().apply { put("id", "i") }))
    }

    @Test
    fun `parse all skips corrupt rows and never crashes`() {
        val root = org.json.JSONObject().apply {
            put("runs", org.json.JSONArray().apply {
                put(org.json.JSONObject().apply { put("goal", "corrupt") })
                put(SkillRunRecord.toJson(SkillRunRecord.start("id", "cat-x", "goal", now)))
            })
        }
        assertEquals(1, SkillRunRecord.parseAll(root).size)
        assertTrue(SkillRunRecord.parseAll(null).isEmpty())
    }

    @Test
    fun `upsert replaces by id and caps at max runs keeping live runs`() {
        val runs = (1..SkillRunRecord.MAX_RUNS).map {
            SkillRunRecord.finish(
                SkillRunRecord.start("id-$it", "cat-$it", "goal", now + it),
                true, now + it
            )
        }
        // One more terminal run: the oldest terminal run drops.
        val extra = SkillRunRecord.finish(
            SkillRunRecord.start("id-new", "cat-new", "goal", now + 100), true, now + 101
        )
        val upserted = SkillRunRecord.upsert(runs, extra)
        assertEquals(SkillRunRecord.MAX_RUNS, upserted.size)
        assertEquals("id-new", upserted.first().id)
        assertFalse(upserted.any { it.id == "id-1" })
        // A live run is never dropped for a terminal one.
        val live = SkillRunRecord.start("id-live", "cat-live", "goal", now + 200)
        val withLive = SkillRunRecord.upsert(upserted, live)
        assertEquals(SkillRunRecord.MAX_RUNS, withLive.size)
        assertTrue(withLive.any { it.id == "id-live" })
    }

    @Test
    fun `unfinished returns running runs newest first`() {
        val done = SkillRunRecord.finish(SkillRunRecord.start("d", "cat-d", "g", now), true, now + 1)
        val run1 = SkillRunRecord.start("r1", "cat-r1", "g", now + 10)
        val run2 = SkillRunRecord.start("r2", "cat-r2", "g", now + 20)
        val unfinished = SkillRunRecord.unfinished(listOf(done, run1, run2))
        assertEquals(listOf(run2, run1), unfinished)
    }

    @Test
    fun `prune drops old terminal runs but never a running run`() {
        val oldDone = SkillRunRecord.finish(
            SkillRunRecord.start("old", "cat-old", "g", now - SkillRunRecord.PRUNE_AFTER_MS - 2000),
            true, now - SkillRunRecord.PRUNE_AFTER_MS - 1000
        )
        val oldRunning = SkillRunRecord.start("old-run", "cat-r", "g", now - SkillRunRecord.PRUNE_AFTER_MS - 1000)
        val fresh = SkillRunRecord.start("fresh", "cat-f", "g", now)
        val pruned = SkillRunRecord.prune(listOf(oldDone, oldRunning, fresh), now)
        assertFalse(pruned.any { it.id == "old" })
        assertTrue(pruned.any { it.id == "old-run" })
        assertTrue(pruned.any { it.id == "fresh" })
    }
}
