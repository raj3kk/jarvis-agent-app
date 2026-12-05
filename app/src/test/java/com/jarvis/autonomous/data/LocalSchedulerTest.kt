package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G13/A1 (1.30.0) — LocalScheduler pure-logic tests (plain JVM:
 * the functions under test touch no Android type).
 * Pins the idempotency contract (a firing is claimed once, a
 * reschedule clears its key) and the cron next-run parser (same
 * semantics as the hub cron: hub/src/cron.ts nextCronRun).
 * The AlarmManager / SharedPreferences halves are phone-verified
 * only (U-proof), by design.
 */
class LocalSchedulerTest {

    private fun job(
        id: String,
        triggerAtMs: Long,
        enabled: Boolean = true,
        cronExpr: String? = null
    ) = LocalScheduler.ScheduledJob(
        id = id,
        command = "test karo",
        label = "test",
        triggerAtMs = triggerAtMs,
        cronExpr = cronExpr,
        enabled = enabled
    )

    @Test
    fun `fire key is minute-bucketed per job`() {
        // Same job, same minute -> same key (a retry is one firing).
        assertEquals(
            LocalScheduler.fireKeyFor("job-1", 60_000L),
            LocalScheduler.fireKeyFor("job-1", 60_999L)
        )
        // Same job, next minute -> different key (a recurring job
        // fires again next minute).
        assertFalse(
            LocalScheduler.fireKeyFor("job-1", 60_000L) ==
                LocalScheduler.fireKeyFor("job-1", 120_000L)
        )
        // Different job, same minute -> different key.
        assertFalse(
            LocalScheduler.fireKeyFor("job-1", 60_000L) ==
                LocalScheduler.fireKeyFor("job-2", 60_000L)
        )
    }

    @Test
    fun `isDue only for enabled jobs at or past trigger`() {
        val now = 10_000L
        assertTrue(LocalScheduler.isDue(job("a", 10_000L), now))
        assertTrue(LocalScheduler.isDue(job("a", 9_000L), now))
        assertFalse(LocalScheduler.isDue(job("a", 10_001L), now))
        // Disabled (fired one-shot) never due again.
        assertFalse(LocalScheduler.isDue(job("a", 9_000L, enabled = false), now))
    }

    @Test
    fun `dueJobs returns due jobs oldest first`() {
        val jobs = listOf(
            job("late", 9_000L),
            job("future", 99_000L),
            job("early", 5_000L),
            job("fired", 1_000L, enabled = false)
        )
        val due = LocalScheduler.dueJobs(jobs, 10_000L)
        assertEquals(listOf("early", "late"), due.map { it.id })
    }

    @Test
    fun `pruneFiredKeys drops keys older than 48h`() {
        val now = 100L * 60 * 60 * 1000
        val keys = mapOf(
            "old" to now - LocalScheduler.FIRED_KEY_RETENTION_MS - 1L,
            "edge" to now - LocalScheduler.FIRED_KEY_RETENTION_MS + 1L,
            "fresh" to now
        )
        val kept = LocalScheduler.pruneFiredKeys(keys, now)
        assertFalse(kept.containsKey("old"))
        assertTrue(kept.containsKey("edge"))
        assertTrue(kept.containsKey("fresh"))
    }

    // ---- nextCronRun (UTC; base = 2026-12-05 00:00 UTC, a Saturday) ----

    // 2026-12-05T00:00:00Z in ms.
    private val baseMs = 1_796_428_800_000L

    @Test
    fun `cron daily 8am is the next morning`() {
        val next = LocalScheduler.nextCronRun("0 8 * * *", baseMs)
        assertNotNull(next)
        // 2026-12-05 08:00 UTC.
        assertEquals(baseMs + 8L * 60 * 60 * 1000, next)
    }

    @Test
    fun `cron past time today rolls to tomorrow`() {
        // Base is 00:00; "0 0 * * *" (midnight) already passed at
        // 00:00:00 — strictly after, so tomorrow midnight.
        val next = LocalScheduler.nextCronRun("0 0 * * *", baseMs)
        assertEquals(baseMs + 24L * 60 * 60 * 1000, next)
    }

    @Test
    fun `cron every 15 minutes steps forward`() {
        val next = LocalScheduler.nextCronRun("*/15 * * * *", baseMs + 7L * 60 * 1000)
        assertEquals(baseMs + 15L * 60 * 1000, next)
    }

    @Test
    fun `cron monday-only skips to monday`() {
        // 2026-12-05 is a Saturday; next Monday is 2026-12-07.
        val next = LocalScheduler.nextCronRun("0 9 * * 1", baseMs)
        assertEquals(baseMs + 2L * 24 * 60 * 60 * 1000 + 9L * 60 * 60 * 1000, next)
    }

    @Test
    fun `cron malformed expressions return null`() {
        assertNull(LocalScheduler.nextCronRun("0 8 * *", baseMs))
        assertNull(LocalScheduler.nextCronRun("0 8 * * * *", baseMs))
        assertNull(LocalScheduler.nextCronRun("x 8 * * *", baseMs))
        assertNull(LocalScheduler.nextCronRun("0 25 * * *", baseMs))
        assertNull(LocalScheduler.nextCronRun("0 8 32 * *", baseMs))
    }

    // ---- 1.30.1 (exact alarms) ----

    @Test
    fun `jobsNeedingRearm keeps only enabled jobs`() {
        val jobs = listOf(
            job("one-shot", 9_000L),
            job("cron", 5_000L, cronExpr = "0 8 * * *"),
            job("fired", 1_000L, enabled = false)
        )
        assertEquals(
            listOf("one-shot", "cron"),
            LocalScheduler.jobsNeedingRearm(jobs).map { it.id }
        )
    }

    @Test
    fun `jobsNeedingRearm on an empty list is empty`() {
        assertTrue(LocalScheduler.jobsNeedingRearm(emptyList()).isEmpty())
    }

    @Test
    fun `exactAlarmGuidance is empty when exact alarms are available`() {
        assertEquals("", LocalScheduler.exactAlarmGuidance(true))
    }

    @Test
    fun `exactAlarmGuidance names the Settings path when not granted`() {
        val line = LocalScheduler.exactAlarmGuidance(false)
        assertTrue(line.contains("Settings"))
        assertTrue(line.contains("Alarms & reminders"))
        assertTrue(line.contains("late"))
    }
}
