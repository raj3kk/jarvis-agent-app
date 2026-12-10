package com.jarvis.autonomous.data

import java.util.TimeZone
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.52.0 — Automation entity: pure schedule parsing (IST →
 * UTC cron, with the day shift), creation validation, list
 * ops, run records, pending posts, name resolution, JSON
 * round-trip. The Context wrappers are CI-gated (Android);
 * everything here is pure and runs on the plain JVM.
 */
class AutomationStoreTest {

    private val nowMs = 1_765_238_400_000L // 2026-12-09T00:00:00Z
    private val ist = 330 // IST = UTC+5:30, no DST

    private fun draft(
        name: String = "Subah video",
        kind: AutomationStore.AutomationKind = AutomationStore.AutomationKind.COMMAND,
        scheduleRaw: String = "08:00 daily",
        command: String = "weather batao",
        videoPrompt: String = "",
        videoDurationSec: Int = 8,
        platforms: List<String> = emptyList(),
        caption: String = ""
    ) = AutomationStore.Draft(name, kind, scheduleRaw, command, videoPrompt, videoDurationSec, platforms, caption)

    private fun created(vararg drafts: AutomationStore.Draft): List<AutomationStore.Automation> {
        var list = emptyList<AutomationStore.Automation>()
        for (d in drafts) {
            list = AutomationStore.applyCreate(list, d, nowMs, ist)
        }
        return list
    }

    // ---- parseSchedule ----

    @Test
    fun dailyTimeConvertsIstToUtcCron() {
        val parsed = AutomationStore.parseSchedule("08:00 daily", nowMs, ist)
        assertNotNull(parsed)
        // 08:00 IST = 02:30 UTC, same day.
        assertEquals("30 2 * * *", parsed!!.cronExpr)
        assertNull(parsed.oneShotAtMs)
    }

    @Test
    fun earlyMorningDailyShiftsToPreviousUtcDay() {
        val parsed = AutomationStore.parseSchedule("01:00 daily", nowMs, ist)
        assertNotNull(parsed)
        // 01:00 IST = 19:30 UTC the previous day — daily, so no
        // day-of-week field to shift.
        assertEquals("30 19 * * *", parsed!!.cronExpr)
    }

    @Test
    fun weekdayQualifierShiftsDaysWithTheUtcConversion() {
        val parsed = AutomationStore.parseSchedule("01:00 weekdays", nowMs, ist)
        assertNotNull(parsed)
        // Mon–Fri 01:00 IST = Sun–Thu 19:30 UTC.
        assertEquals("30 19 * * 0,1,2,3,4", parsed!!.cronExpr)
    }

    @Test
    fun singleDayQualifierShiftsOneDayBack() {
        val parsed = AutomationStore.parseSchedule("01:00 mon", nowMs, ist)
        assertNotNull(parsed)
        // Monday 01:00 IST = Sunday 19:30 UTC.
        assertEquals("30 19 * * 0", parsed!!.cronExpr)
    }

    @Test
    fun weekendQualifierShiftsDaysBack() {
        val parsed = AutomationStore.parseSchedule("00:30 weekends", nowMs, ist)
        assertNotNull(parsed)
        // Sat/Sun 00:30 IST = Fri/Sat 19:00 UTC.
        assertEquals("0 19 * * 5,6", parsed!!.cronExpr)
    }

    @Test
    fun lateEveningStaysSameUtcDay() {
        val parsed = AutomationStore.parseSchedule("23:00 daily", nowMs, ist)
        assertEquals("30 17 * * *", parsed!!.cronExpr)
    }

    @Test
    fun bareTimeMeansDaily() {
        val parsed = AutomationStore.parseSchedule("08:00", nowMs, ist)
        assertEquals("30 2 * * *", parsed!!.cronExpr)
    }

    @Test
    fun onceReturnsOneShotInFuture() {
        val parsed = AutomationStore.parseSchedule("08:00 once", nowMs, ist)
        assertNotNull(parsed)
        assertNull(parsed!!.cronExpr)
        assertNotNull(parsed.oneShotAtMs)
        assertTrue(parsed.oneShotAtMs!! > nowMs)
        assertTrue(parsed.oneShotAtMs!! <= nowMs + 24L * 60 * 60 * 1000)
    }

    @Test
    fun rawCronPassesThroughWhenValid() {
        val parsed = AutomationStore.parseSchedule("0 8 * * *", nowMs, ist)
        assertEquals("0 8 * * *", parsed!!.cronExpr)
    }

    @Test
    fun invalidSchedulesReturnNull() {
        assertNull(AutomationStore.parseSchedule("", nowMs, ist))
        assertNull(AutomationStore.parseSchedule("kal subah", nowMs, ist))
        assertNull(AutomationStore.parseSchedule("25:00 daily", nowMs, ist))
        assertNull(AutomationStore.parseSchedule("08:60 daily", nowMs, ist))
        assertNull(AutomationStore.parseSchedule("08:00 someday", nowMs, ist))
        assertNull(AutomationStore.parseSchedule("08:00 xyzday", nowMs, ist))
        assertNull(AutomationStore.parseSchedule("0 8 * *", nowMs, ist))
    }

    @Test
    fun nextWallClockRollsToNextDayWhenPassed() {
        // now = 2026-12-09 05:30 IST. 04:00 today already passed.
        val next = AutomationStore.nextWallClockMs(4, 0, nowMs, ist)
        assertTrue(next > nowMs)
        assertTrue(next <= nowMs + 24L * 60 * 60 * 1000)
        // And 08:00 today has not passed — it is ~2.5 h away.
        val soon = AutomationStore.nextWallClockMs(8, 0, nowMs, ist)
        assertEquals(nowMs + (2L * 60 + 30) * 60 * 1000, soon)
    }

    // ---- validateCreate ----

    @Test
    fun validateCreateAcceptsACommandAutomation() {
        assertNull(AutomationStore.validateCreate(emptyList(), draft(), nowMs, ist))
    }

    @Test
    fun validateCreateAcceptsAFlowPostAutomation() {
        val d = draft(
            kind = AutomationStore.AutomationKind.FLOW_POST,
            command = "",
            videoPrompt = "Ek royal golden Jarvis emblem, cinematic",
            platforms = listOf("instagram", "youtube"),
            caption = "Subah ki video"
        )
        assertNull(AutomationStore.validateCreate(emptyList(), d, nowMs, ist))
    }

    @Test
    fun validateCreateRefusesBlankNameDuplicateNameAndBadSchedule() {
        assertNotNull(AutomationStore.validateCreate(emptyList(), draft(name = "  "), nowMs, ist))
        val existing = created(draft())
        assertNotNull(AutomationStore.validateCreate(existing, draft(name = "subah VIDEO"), nowMs, ist))
        assertNotNull(AutomationStore.validateCreate(emptyList(), draft(scheduleRaw = "kal subah"), nowMs, ist))
    }

    @Test
    fun validateCreateRefusesMarkerPrefixedCommand() {
        val d = draft(command = AutomationStore.AUTOMATION_RUN_MARKER + "abc")
        assertNotNull(AutomationStore.validateCreate(emptyList(), d, nowMs, ist))
        val d2 = draft(command = AutomationStore.AUTOMATION_APPROVE_POST_MARKER + "abc")
        assertNotNull(AutomationStore.validateCreate(emptyList(), d2, nowMs, ist))
    }

    @Test
    fun validateCreateRefusesFlowPostWithoutPromptPlatformsOrWithBadDuration() {
        val noPrompt = draft(
            kind = AutomationStore.AutomationKind.FLOW_POST, command = "",
            videoPrompt = "", platforms = listOf("instagram")
        )
        assertNotNull(AutomationStore.validateCreate(emptyList(), noPrompt, nowMs, ist))
        val noPlatform = draft(
            kind = AutomationStore.AutomationKind.FLOW_POST, command = "",
            videoPrompt = "ek video", platforms = emptyList()
        )
        assertNotNull(AutomationStore.validateCreate(emptyList(), noPlatform, nowMs, ist))
        val badPlatform = draft(
            kind = AutomationStore.AutomationKind.FLOW_POST, command = "",
            videoPrompt = "ek video", platforms = listOf("tiktok")
        )
        assertNotNull(AutomationStore.validateCreate(emptyList(), badPlatform, nowMs, ist))
        val badDuration = draft(
            kind = AutomationStore.AutomationKind.FLOW_POST, command = "",
            videoPrompt = "ek video", videoDurationSec = 10, platforms = listOf("youtube")
        )
        assertNotNull(AutomationStore.validateCreate(emptyList(), badDuration, nowMs, ist))
    }

    // ---- list ops ----

    @Test
    fun applyCreateAssignsIdAndDerivedCron() {
        val list = created(draft())
        assertEquals(1, list.size)
        val a = list[0]
        assertTrue(a.id.startsWith("automation-"))
        assertEquals("30 2 * * *", a.cronExpr)
        assertNull(a.oneShotAtMs)
        assertTrue(a.enabled)
        assertEquals(0, a.runCount)
        assertTrue(a.runs.isEmpty())
        assertNull(a.schedulerJobId)
    }

    @Test
    fun applyCreateOnceStoresOneShotTime() {
        val list = created(draft(scheduleRaw = "08:00 once"))
        assertNull(list[0].cronExpr)
        assertNotNull(list[0].oneShotAtMs)
    }

    @Test
    fun applyDeleteAndSetEnabled() {
        val list = created(draft(), draft(name = "Dusri"))
        val id = list[0].id
        val disabled = AutomationStore.applySetEnabled(list, id, false)
        assertFalse(disabled[0].enabled)
        val reEnabled = AutomationStore.applySetEnabled(disabled, id, true)
        assertTrue(reEnabled[0].enabled)
        val afterDelete = AutomationStore.applyDelete(reEnabled, id)
        assertEquals(1, afterDelete.size)
        assertEquals("Dusri", afterDelete[0].name)
    }

    @Test
    fun applyRecordRunCapsHistoryAtTenAndTracksOutcome() {
        var list = created(draft())
        val id = list[0].id
        for (i in 1..12) {
            list = AutomationStore.applyRecordRun(
                list, id,
                AutomationStore.AutomationRun(
                    startedAtMs = nowMs + i * 1000L,
                    finishedAtMs = nowMs + i * 1000L + 500L,
                    outcome = if (i == 12) AutomationStore.RunOutcome.FAILED
                    else AutomationStore.RunOutcome.OK,
                    detail = "run $i"
                )
            )
        }
        val a = list[0]
        assertEquals(12, a.runCount)
        assertEquals(10, a.runs.size)
        assertEquals("run 3", a.runs.first().detail) // oldest kept
        assertEquals("run 12", a.runs.last().detail)
        assertEquals(nowMs + 12_000L, a.lastRunMs)
        assertEquals("run 12", a.lastError)
    }

    @Test
    fun applyRecordRunClearsLastErrorOnOk() {
        var list = created(draft())
        val id = list[0].id
        list = AutomationStore.applyRecordRun(
            list, id,
            AutomationStore.AutomationRun(nowMs, nowMs + 1, AutomationStore.RunOutcome.FAILED, "kuch toota")
        )
        assertEquals("kuch toota", list[0].lastError)
        list = AutomationStore.applyRecordRun(
            list, id,
            AutomationStore.AutomationRun(nowMs + 10, nowMs + 11, AutomationStore.RunOutcome.OK, "ho gaya")
        )
        assertNull(list[0].lastError)
    }

    // ---- pending posts ----

    @Test
    fun pendingPostOnePerAutomation() {
        val first = AutomationStore.PendingPost(
            id = "p1", automationId = "a1", videoPath = "/sdcard/Download/Jarvis/v1.mp4",
            platforms = listOf("instagram"), caption = "", videoPrompt = "ek video",
            createdAtMs = nowMs
        )
        val second = first.copy(id = "p2", videoPath = "/sdcard/Download/Jarvis/v2.mp4")
        var list = AutomationStore.applyAddPendingPost(emptyList(), first)
        assertEquals(1, list.size)
        list = AutomationStore.applyAddPendingPost(list, second)
        assertEquals(1, list.size)
        assertEquals("p2", list[0].id) // the newer one replaces the older
        list = AutomationStore.applyRemovePendingPost(list, "p2")
        assertTrue(list.isEmpty())
    }

    // ---- resolveByName / describe / nextRun / JSON ----

    @Test
    fun resolveByNameExactSubstringAmbiguousAndMissing() {
        val list = created(draft(name = "Subah video"), draft(name = "Subah headlines"))
        val exact = AutomationStore.resolveByName(list, "subah VIDEO")
        assertTrue(exact is AutomationStore.NameResolution.Found)
        val sub = AutomationStore.resolveByName(list, "headlines")
        assertTrue(sub is AutomationStore.NameResolution.Found)
        assertEquals("Subah headlines", (sub as AutomationStore.NameResolution.Found).automation.name)
        val amb = AutomationStore.resolveByName(list, "subah")
        assertTrue(amb is AutomationStore.NameResolution.Ambiguous)
        assertEquals(2, (amb as AutomationStore.NameResolution.Ambiguous).matches.size)
        assertTrue(AutomationStore.resolveByName(list, "raat") is AutomationStore.NameResolution.NotFound)
        assertTrue(AutomationStore.resolveByName(list, "  ") is AutomationStore.NameResolution.NotFound)
    }

    @Test
    fun nextRunMsUsesCronOrOneShot() {
        val cron = created(draft())[0]
        val next = AutomationStore.nextRunMs(cron, nowMs)
        assertNotNull(next)
        assertTrue(next!! > nowMs)
        val once = created(draft(scheduleRaw = "08:00 once"))[0]
        assertEquals(once.oneShotAtMs, AutomationStore.nextRunMs(once, nowMs))
        // A past one-shot has no next run.
        assertNull(AutomationStore.nextRunMs(once, nowMs + 48L * 60 * 60 * 1000))
    }

    @Test
    fun describeNamesScheduleAndState() {
        val a = created(draft())[0]
        val line = AutomationStore.describe(a, nowMs)
        assertTrue(line.contains("Subah video"))
        assertTrue(line.contains("08:00 daily"))
        assertTrue(line.contains("weather batao"))
        assertTrue(line.contains("Chalu"))
        assertTrue(line.contains("abhi tak nahi chala"))
    }

    @Test
    fun formatTimeUsesExplicitZone() {
        // 2026-12-09 02:30 UTC = 08:00 IST.
        val text = AutomationStore.formatTime(1_765_247_400_000L, TimeZone.getTimeZone("GMT+05:30"))
        assertEquals("09 Dec, 08:00", text)
    }

    @Test
    fun jsonRoundTripKeepsEveryField() {
        val list = created(
            draft(
                kind = AutomationStore.AutomationKind.FLOW_POST,
                command = "",
                videoPrompt = "ek royal video",
                videoDurationSec = 6,
                platforms = listOf("instagram", "facebook"),
                caption = "Dekho!"
            )
        )
        val withRun = AutomationStore.applyRecordRun(
            list, list[0].id,
            AutomationStore.AutomationRun(nowMs, nowMs + 1000, AutomationStore.RunOutcome.WAITING_APPROVAL, "post ka intezaar")
        )
        val json = withRun[0].toJson()
        val back = AutomationStore.Automation.fromJson(JSONObject(json.toString()))
        assertNotNull(back)
        assertEquals(withRun[0], back)
    }

    @Test
    fun jsonFromCorruptObjectIsNull() {
        assertNull(AutomationStore.Automation.fromJson(JSONObject("{}")))
        assertNull(AutomationStore.PendingPost.fromJson(JSONObject("{}")))
        assertNull(AutomationStore.AutomationRun.fromJson(JSONObject("{}")))
    }

    @Test
    fun markersDoNotCollideWithRoutineMarker() {
        // 1.42.0 routines use "__ROUTINE_RUN__:" — the automation
        // marker must be a different string, or a routine firing
        // would be misread as an automation run (and vice versa).
        assertFalse(AutomationStore.AUTOMATION_RUN_MARKER == "__ROUTINE_RUN__:")
        assertTrue(AutomationStore.AUTOMATION_RUN_MARKER.startsWith("__AUTOMATION_RUN__:"))
        assertTrue(AutomationStore.AUTOMATION_APPROVE_POST_MARKER.startsWith("__AUTOMATION_APPROVE_POST__:"))
    }
}
