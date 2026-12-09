package com.jarvis.autonomous.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * 1.42.0 (N5 routines — cat-saved-routines): pure trigger
 * parsing + creation validation. The tests pin the IST -> UTC
 * cron conversion (LocalScheduler evaluates cron in UTC) and
 * the day-shift arithmetic, with the device timezone fixed to
 * Asia/Calcutta so the one-shot wall-clock tests are
 * deterministic.
 */
class RoutineStoreTest {

    private val defaultTz: TimeZone = TimeZone.getDefault()

    // A fixed "now": 2026-12-09 06:00 IST (00:30 UTC).
    private val nowMs: Long = run {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            set(2026, Calendar.DECEMBER, 9, 6, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        cal.timeInMillis
    }

    /** IST offset in minutes (+330 — India has no DST). */
    private val istOffset = 330

    @Before
    fun fixTimezone() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Calcutta"))
    }

    @After
    fun restoreTimezone() {
        TimeZone.setDefault(defaultTz)
    }

    // ---- TIME triggers ----

    @Test
    fun timeDailyConvertsIstToUtcCron() {
        // 07:00 IST = 01:30 UTC.
        val parsed = RoutineStore.parseTimeTrigger("07:00 daily", nowMs, istOffset)
        assertEquals("30 1 * * *", parsed?.cronExpr)
        assertNull(parsed?.oneShotAtMs)
    }

    @Test
    fun timeBareHourMeansDaily() {
        val parsed = RoutineStore.parseTimeTrigger("07:00", nowMs, istOffset)
        assertEquals("30 1 * * *", parsed?.cronExpr)
    }

    @Test
    fun timeWeekdaysAndWeekends() {
        assertEquals("30 1 * * 1-5", RoutineStore.parseTimeTrigger("07:00 weekdays", nowMs, istOffset)?.cronExpr)
        assertEquals("30 1 * * 0,6", RoutineStore.parseTimeTrigger("07:00 weekends", nowMs, istOffset)?.cronExpr)
    }

    @Test
    fun timeDayList() {
        assertEquals("30 1 * * 1,3,5", RoutineStore.parseTimeTrigger("07:00 mon,wed,fri", nowMs, istOffset)?.cronExpr)
        assertEquals("30 1 * * 0", RoutineStore.parseTimeTrigger("07:00 sunday", nowMs, istOffset)?.cronExpr)
        assertEquals("30 1 * * 6", RoutineStore.parseTimeTrigger("07:00 sat", nowMs, istOffset)?.cronExpr)
    }

    @Test
    fun timeMidnightCrossingShiftsDow() {
        // 00:30 Monday IST = 19:00 Sunday UTC — the dow moves back one day.
        assertEquals("0 19 * * 0", RoutineStore.parseTimeTrigger("00:30 mon", nowMs, istOffset)?.cronExpr)
        // Daily ("*") never shifts.
        assertEquals("0 19 * * *", RoutineStore.parseTimeTrigger("00:30 daily", nowMs, istOffset)?.cronExpr)
        // Weekdays shifted back: Mon–Fri local = Sun–Thu UTC.
        assertEquals("0 19 * * 0,1,2,3,4", RoutineStore.parseTimeTrigger("00:30 weekdays", nowMs, istOffset)?.cronExpr)
    }

    @Test
    fun timeOnceIsNextWallClock() {
        // Now is 06:00 IST — the next 07:00 is today 07:00 IST.
        val parsed = RoutineStore.parseTimeTrigger("07:00 once", nowMs, istOffset)
        assertNull(parsed?.cronExpr)
        val expected = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            set(2026, Calendar.DECEMBER, 9, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expected, parsed?.oneShotAtMs)
    }

    @Test
    fun timeOnceRollsToTomorrowWhenPast() {
        // Now is 08:00 IST — the next 07:00 is tomorrow.
        val later = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            set(2026, Calendar.DECEMBER, 9, 8, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val parsed = RoutineStore.parseTimeTrigger("07:00 once", later, istOffset)
        val expected = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            set(2026, Calendar.DECEMBER, 10, 7, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals(expected, parsed?.oneShotAtMs)
    }

    @Test
    fun timeRejectsGarbage() {
        assertNull(RoutineStore.parseTimeTrigger("", nowMs, istOffset))
        assertNull(RoutineStore.parseTimeTrigger("25:00 daily", nowMs, istOffset))
        assertNull(RoutineStore.parseTimeTrigger("07:60 daily", nowMs, istOffset))
        assertNull(RoutineStore.parseTimeTrigger("7 daily", nowMs, istOffset))
        assertNull(RoutineStore.parseTimeTrigger("07:00 never", nowMs, istOffset))
        assertNull(RoutineStore.parseTimeTrigger("07:00 funday", nowMs, istOffset))
        assertNull(RoutineStore.parseTimeTrigger("hello", nowMs, istOffset))
    }

    @Test
    fun shiftDowField() {
        assertEquals("*", RoutineStore.shiftDowField("*", 3))
        assertEquals("1-5", RoutineStore.shiftDowField("1-5", 0))
        assertEquals("0,1,2,3,4", RoutineStore.shiftDowField("1-5", -1))
        assertEquals("0,1", RoutineStore.shiftDowField("0,6", 1))
        assertEquals("0", RoutineStore.shiftDowField("1", -1))
        assertEquals("1,3,5", RoutineStore.shiftDowField("1,3,5", 7))
        assertNull(RoutineStore.shiftDowField("8", 1))
        assertNull(RoutineStore.shiftDowField("abc", 1))
    }

    // ---- LOCATION triggers ----

    @Test
    fun locationCoordinates() {
        val parsed = RoutineStore.parseLocationTrigger("location 25.6,85.1")
        assertEquals(25.6, parsed?.latitude)
        assertEquals(85.1, parsed?.longitude)
        assertEquals(200, parsed?.radiusM)
        assertEquals(true, parsed?.enter)
        assertEquals(false, parsed?.isHome)
    }

    @Test
    fun locationRadiusAndExit() {
        val parsed = RoutineStore.parseLocationTrigger("location 25.6,85.1 500 exit")
        assertEquals(500, parsed?.radiusM)
        assertEquals(false, parsed?.enter)
    }

    @Test
    fun locationRadiusClamped() {
        assertEquals(50, RoutineStore.parseLocationTrigger("location 25.6,85.1 10 enter")?.radiusM)
        assertEquals(10_000, RoutineStore.parseLocationTrigger("location 25.6,85.1 99999 enter")?.radiusM)
    }

    @Test
    fun locationHome() {
        val parsed = RoutineStore.parseLocationTrigger("location home enter")
        assertEquals(true, parsed?.isHome)
        assertNull(parsed?.latitude)
        assertEquals(200, parsed?.radiusM)
        assertEquals(true, parsed?.enter)
    }

    @Test
    fun locationRejectsGarbage() {
        assertNull(RoutineStore.parseLocationTrigger(""))
        assertNull(RoutineStore.parseLocationTrigger("location"))
        assertNull(RoutineStore.parseLocationTrigger("location abc"))
        assertNull(RoutineStore.parseLocationTrigger("location 100,200"))
        assertNull(RoutineStore.parseLocationTrigger("location 25.6,200"))
        assertNull(RoutineStore.parseLocationTrigger("location 25.6,85.1 sideways"))
        assertNull(RoutineStore.parseLocationTrigger("25.6,85.1"))
    }

    // ---- EVENT triggers ----

    @Test
    fun eventBatteryLow() {
        assertEquals("battery-low", RoutineStore.parseEventTrigger("battery-low"))
        assertEquals("battery-low", RoutineStore.parseEventTrigger("battery low"))
        assertEquals("battery-low", RoutineStore.parseEventTrigger("low battery"))
        assertNull(RoutineStore.parseEventTrigger("charging"))
        assertNull(RoutineStore.parseEventTrigger(""))
    }

    // ---- Combined parse ----

    @Test
    fun parseTriggerTriesTimeThenLocationThenEvent() {
        val time = RoutineStore.parseTrigger("07:00 daily", nowMs, istOffset)
        assertEquals(RoutineStore.TriggerKind.TIME, time?.kind)
        val loc = RoutineStore.parseTrigger("location 25.6,85.1", nowMs, istOffset)
        assertEquals(RoutineStore.TriggerKind.LOCATION, loc?.kind)
        val event = RoutineStore.parseTrigger("battery-low", nowMs, istOffset)
        assertEquals(RoutineStore.TriggerKind.EVENT, event?.kind)
        assertEquals("battery-low", event?.eventKind)
        assertNull(RoutineStore.parseTrigger("hello world", nowMs, istOffset))
    }

    // ---- Creation validation (structure only) ----

    @Test
    fun validateCreateAcceptsGoodRoutine() {
        assertNull(
            RoutineStore.validateCreate("Subah 7 baje", "07:00 daily", "weather batao", nowMs, istOffset)
        )
        assertNull(
            RoutineStore.validateCreate("Ghar", "location 25.6,85.1 200 enter", "ghar aate hi batao", nowMs, istOffset)
        )
        assertNull(
            RoutineStore.validateCreate("Battery", "battery-low", "battery low hai batao", nowMs, istOffset)
        )
    }

    @Test
    fun validateCreateRejectsStructureProblems() {
        assertTrue(
            RoutineStore.validateCreate("", "07:00 daily", "weather batao", nowMs, istOffset) != null
        )
        assertTrue(
            RoutineStore.validateCreate("x".repeat(81), "07:00 daily", "weather batao", nowMs, istOffset) != null
        )
        assertTrue(
            RoutineStore.validateCreate("Subah", "kabhi bhi", "weather batao", nowMs, istOffset) != null
        )
        assertTrue(
            RoutineStore.validateCreate("Subah", "07:00 daily", "", nowMs, istOffset) != null
        )
        assertTrue(
            RoutineStore.validateCreate("Subah", "07:00 daily", "x".repeat(501), nowMs, istOffset) != null
        )
        // A routine must never trigger itself.
        assertTrue(
            RoutineStore.validateCreate(
                "Loop", "07:00 daily",
                RoutineStore.ROUTINE_RUN_MARKER + "routine-abc", nowMs, istOffset
            ) != null
        )
        // A reminder about a payment is NOT a payment — creation
        // must not refuse it (the run-time gate is the safety).
        assertNull(
            RoutineStore.validateCreate(
                "Yaad", "07:00 daily", "UPI payment yaad dilao", nowMs, istOffset
            )
        )
    }

    // ---- Helpers ----

    @Test
    fun idsAndLabels() {
        assertTrue(RoutineStore.newId().startsWith("routine-"))
        assertTrue(RoutineStore.newId() != RoutineStore.newId())
        assertEquals(
            "routine-geofence-abc",
            RoutineStore.geofenceRequestId("abc")
        )
        val routine = RoutineStore.Routine(
            id = "routine-1", name = "Subah 7 baje",
            triggerKind = RoutineStore.TriggerKind.TIME, triggerRaw = "07:00 daily",
            cronExpr = "30 1 * * *", oneShotAtMs = null,
            latitude = null, longitude = null, radiusM = 200, transitionEnter = true,
            eventKind = null, command = "weather batao",
            schedulerJobId = null, geofenceRequestId = null,
            enabled = true, createdAtMs = nowMs, lastRunMs = null, runCount = 0
        )
        assertEquals("Routine: Subah 7 baje", RoutineStore.schedulerLabel(routine))
        assertTrue(RoutineStore.listLine(routine).contains("Subah 7 baje"))
        assertTrue(RoutineStore.listLine(routine).contains("07:00 daily"))
        assertTrue(RoutineStore.listLine(routine).contains("weather batao"))
        assertTrue(RoutineStore.listLine(routine.copy(enabled = false)).contains("(band)"))
        assertTrue(RoutineStore.listLine(routine.copy(runCount = 3)).contains("3 baar chali"))
    }
}
