package com.jarvis.autonomous.health

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-health-connect`) — harness
 * tests for the pure health-read policy. The Health Connect
 * client calls themselves are CI-gated (need the AAR + a device).
 * All times are Asia/Kolkata, passed explicitly — the harness
 * JVM's default zone is UTC and must never leak into a test.
 */
class HealthReadPolicyTest {

    private val zone = ZoneId.of("Asia/Kolkata")

    /** 2026-12-08 10:30 IST. */
    private val nowMs = LocalDateTime.of(2026, 12, 8, 10, 30)
        .atZone(zone).toInstant().toEpochMilli()

    private fun at(day: Int, hour: Int, min: Int): Long =
        LocalDateTime.of(2026, 12, day, hour, min).atZone(zone)
            .toInstant().toEpochMilli()

    @Test
    fun `period today starts at midnight and ends at now`() {
        val r = HealthReadPolicy.periodRange("today", nowMs, zone)
        assertEquals(at(8, 0, 0), r.startMs)
        assertEquals(nowMs, r.endMs)
    }

    @Test
    fun `period yesterday is the full previous day`() {
        val r = HealthReadPolicy.periodRange("yesterday", nowMs, zone)
        assertEquals(at(7, 0, 0), r.startMs)
        assertEquals(at(8, 0, 0), r.endMs)
    }

    @Test
    fun `period week covers today plus six days`() {
        val r = HealthReadPolicy.periodRange("week", nowMs, zone)
        assertEquals(at(2, 0, 0), r.startMs)
        assertEquals(nowMs, r.endMs)
    }

    @Test
    fun `sleep ending today counts for today even when it started yesterday`() {
        val lastNight = HealthReadPolicy.SleepInfo(at(7, 23, 40), at(8, 6, 0), 0L, "")
        val nightBefore = HealthReadPolicy.SleepInfo(at(6, 23, 30), at(7, 6, 10), 0L, "")
        val today = HealthReadPolicy.sleepSessionsForPeriod(
            listOf(lastNight, nightBefore), "today", nowMs, zone
        )
        assertEquals(listOf(lastNight), today)
        val yesterday = HealthReadPolicy.sleepSessionsForPeriod(
            listOf(lastNight, nightBefore), "yesterday", nowMs, zone
        )
        assertEquals(listOf(nightBefore), yesterday)
    }

    @Test
    fun `sleep duration subtracts awake stages`() {
        val s = HealthReadPolicy.SleepInfo(at(7, 23, 0), at(8, 6, 30), 30L * 60_000, "")
        assertEquals(7L * 60 * 60_000, HealthReadPolicy.sleepDurationMs(s))
    }

    @Test
    fun `format duration hours and minutes`() {
        assertEquals("6 ghante 20 minute", HealthReadPolicy.formatDurationMs(6L * 3_600_000 + 20L * 60_000))
        assertEquals("45 minute", HealthReadPolicy.formatDurationMs(45L * 60_000))
        assertEquals("2 ghante", HealthReadPolicy.formatDurationMs(2L * 3_600_000))
    }

    @Test
    fun `format clock is 12-hour with am pm`() {
        assertEquals("11:40 pm", HealthReadPolicy.formatClock(at(7, 23, 40), zone))
        assertEquals("6:00 am", HealthReadPolicy.formatClock(at(8, 6, 0), zone))
        assertEquals("12:05 pm", HealthReadPolicy.formatClock(at(8, 12, 5), zone))
    }

    @Test
    fun `sleep line matches the manifest example shape`() {
        val s = HealthReadPolicy.SleepInfo(at(7, 23, 40), at(8, 6, 0), 0L, "")
        assertEquals(
            "kal raat 6 ghante 20 minute neend, 11:40 pm se 6:00 am",
            HealthReadPolicy.formatSleepLine(s, "today", zone)
        )
    }

    @Test
    fun `exercise type names map known types and fall back to workout`() {
        assertEquals("running", HealthReadPolicy.exerciseTypeName(56))
        assertEquals("cricket", HealthReadPolicy.exerciseTypeName(14))
        assertEquals("yoga", HealthReadPolicy.exerciseTypeName(83))
        assertEquals("workout", HealthReadPolicy.exerciseTypeName(999))
    }

    @Test
    fun `steps line uses the period word`() {
        assertEquals("aaj 8432 steps", HealthReadPolicy.formatStepsLine(8432, "today"))
        assertEquals("kal 1200 steps", HealthReadPolicy.formatStepsLine(1200, "yesterday"))
        assertEquals("is hafte 50000 steps", HealthReadPolicy.formatStepsLine(50000, "week"))
    }

    @Test
    fun `week summary lists days and best and worst`() {
        val data = HealthReadPolicy.HealthReadData(
            sleeps = emptyList(),
            stepsTotal = 21000L,
            daySteps = listOf(
                at(2, 0, 0) to 3000L,
                at(3, 0, 0) to 9000L,
                at(4, 0, 0) to 9000L
            ),
            workouts = emptyList()
        )
        val out = HealthReadPolicy.formatWeekSummary(data, zone)
        // 2 Dec 2026 is a Wednesday, 3 Dec a Thursday (verified
        // with `date -d` in Asia/Kolkata — the first draft of
        // this test had Tue/Wed, wrong by one day).
        assertTrue(out.contains("Wed, 2 Dec: 3000 steps"))
        assertTrue(out.contains("Thu, 3 Dec: 9000 steps"))
        assertTrue(out.contains("Sabse zyada Thu, 3 Dec (9000 steps)"))
        assertTrue(out.contains("sabse kam Wed, 2 Dec (3000 steps)"))
    }

    @Test
    fun `formatRead sleep today returns the latest session line`() {
        val data = HealthReadPolicy.HealthReadData(
            sleeps = listOf(HealthReadPolicy.SleepInfo(at(7, 23, 40), at(8, 6, 0), 0L, "")),
            stepsTotal = 0L,
            daySteps = emptyList(),
            workouts = emptyList()
        )
        assertEquals(
            "kal raat 6 ghante 20 minute neend, 11:40 pm se 6:00 am",
            HealthReadPolicy.formatRead("sleep", "today", data, nowMs, zone)
        )
    }

    @Test
    fun `formatRead with no data returns empty never a guess`() {
        val empty = HealthReadPolicy.HealthReadData(
            sleeps = emptyList(), stepsTotal = 0L,
            daySteps = emptyList(), workouts = emptyList()
        )
        assertEquals("", HealthReadPolicy.formatRead("sleep", "today", empty, nowMs))
        assertEquals("", HealthReadPolicy.formatRead("workout", "today", empty, nowMs))
        assertEquals("", HealthReadPolicy.formatRead("summary", "week", empty, nowMs))
    }
}
