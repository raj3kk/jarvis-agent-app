package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.83.0-PRO (vc148) — Automation neev + Muse surfaces v1:
 * describe parser, schema validator (safety), context spec,
 * budget gate, snapshot cap, auto-pause, goals check-in,
 * tracking auto-close, watch change-only, brief compose,
 * personalised templates. Pure JVM.
 */
class AutomationNeev1830Test {

    private val nowMs = 1_765_238_400_000L

    @Test
    fun describeTimeTrigger() {
        val d = AutomationNeev.describe("roz subah 7 baje mausam batao")
        assertEquals("07:00 daily", d.scheduleRaw)
        assertNull(d.contextSpec)
        assertTrue(d.command.contains("mausam"))
        assertEquals(AutomationNeev.Mode.AUTO, d.mode)
    }

    @Test
    fun describeEveningTime() {
        val d = AutomationNeev.describe("roz shaam 6 baje PNR status check karne ki yaad dilao")
        assertEquals("18:00 daily", d.scheduleRaw)
    }

    @Test
    fun describeChargerContext() {
        val d = AutomationNeev.describe("charger lagte hi battery kitni hai batao")
        assertEquals(AutomationNeev.ContextKind.CHARGER_CONNECTED, d.contextSpec?.kind)
        assertTrue(d.command.contains("battery"))
    }

    @Test
    fun describeWifiContext() {
        val d = AutomationNeev.describe("wifi connect hote hi aaj ka brief batao")
        assertEquals(AutomationNeev.ContextKind.WIFI_CONNECTED, d.contextSpec?.kind)
    }

    @Test
    fun describeSensitiveForcesAsk() {
        val d = AutomationNeev.describe("roz subah 8 baje OTP daal kar payment kar do")
        assertEquals(AutomationNeev.Mode.ASK, d.mode)
        assertTrue(d.notes.isNotEmpty())
    }

    @Test
    fun describeUnknownTriggerNotes() {
        val d = AutomationNeev.describe("kuch kar do")
        assertTrue(d.scheduleRaw.isBlank())
        assertNull(d.contextSpec)
        assertTrue(d.notes.isNotEmpty())
    }

    @Test
    fun schemaRejectsSensitiveAuto() {
        val errors = AutomationNeev.validateSchema(
            "Pay", "UPI PIN daal kar payment kar do", AutomationNeev.Mode.AUTO,
            10, 20, null, "08:00 daily"
        )
        assertTrue(errors.isNotEmpty())
        val askErrors = AutomationNeev.validateSchema(
            "Pay", "UPI PIN daal kar payment kar do", AutomationNeev.Mode.ASK,
            10, 20, null, "08:00 daily"
        )
        assertTrue(askErrors.isEmpty())
    }

    @Test
    fun schemaAllowsBillReminder() {
        assertFalse(AutomationNeev.isSensitiveCommand("bijli bill bharne ki yaad dilao"))
        assertTrue(AutomationNeev.isSensitiveCommand("otp batao"))
    }

    @Test
    fun schemaRejectsBadCaps() {
        val errors = AutomationNeev.validateSchema(
            "X", "mausam batao", AutomationNeev.Mode.AUTO, 0, 999, null, "08:00 daily"
        )
        assertEquals(2, errors.size)
    }

    @Test
    fun contextSpecRoundTripAndGeofenceValidation() {
        val spec = AutomationNeev.ContextSpec(
            AutomationNeev.ContextKind.GEOFENCE_ENTER, "", 25.61, 85.14, 200
        )
        val decoded = AutomationNeev.ContextSpec.decode(spec.encode())
        assertEquals(spec, decoded)
        assertNull(AutomationNeev.validateContextSpec(spec))
        val noCoords = AutomationNeev.ContextSpec(AutomationNeev.ContextKind.GEOFENCE_ENTER)
        assertNotNull(AutomationNeev.validateContextSpec(noCoords))
    }

    private fun automation(
        enabled: Boolean = true,
        lastRunMs: Long? = null,
        runs: List<AutomationStore.AutomationRun> = emptyList(),
        failureStreak: Int = 0
    ) = AutomationStore.Automation(
        id = "a1", name = "Test", kind = AutomationStore.AutomationKind.COMMAND,
        scheduleRaw = "Charger lagte hi", cronExpr = null, oneShotAtMs = null,
        command = "battery batao", videoPrompt = "", videoDurationSec = 8,
        platforms = emptyList(), caption = "", schedulerJobId = null,
        enabled = enabled, createdAtMs = nowMs, lastRunMs = lastRunMs,
        runCount = runs.size, runs = runs, lastError = null,
        triggerKind = "context",
        contextSpec = AutomationNeev.ContextSpec(
            AutomationNeev.ContextKind.CHARGER_CONNECTED
        ).encode(),
        mode = "auto", cooldownMin = 10, dailyCap = 2,
        failureStreak = failureStreak
    )

    @Test
    fun budgetGateCooldownCapAndGlobal() {
        val dayStart = AutomationNeev.dayStartMs(nowMs, 330)
        // Cooldown: last run 1 minute ago, cooldown 10.
        assertTrue(
            AutomationNeev.shouldFire(automation(lastRunMs = nowMs - 60_000), nowMs, 0, dayStart)
                is AutomationNeev.FireDecision.Skip
        )
        // Daily cap: 2 runs today, cap 2.
        val runs = listOf(
            AutomationStore.AutomationRun(dayStart + 1000, dayStart + 2000,
                AutomationStore.RunOutcome.OK, "ok"),
            AutomationStore.AutomationRun(dayStart + 3000, dayStart + 4000,
                AutomationStore.RunOutcome.OK, "ok")
        )
        assertTrue(
            AutomationNeev.shouldFire(automation(runs = runs), nowMs, 2, dayStart)
                is AutomationNeev.FireDecision.Skip
        )
        // Global cap.
        assertTrue(
            AutomationNeev.shouldFire(
                automation(), nowMs, AutomationNeev.GLOBAL_DAILY_RUN_CAP, dayStart
            ) is AutomationNeev.FireDecision.Skip
        )
        // Clean: fires.
        assertEquals(
            AutomationNeev.FireDecision.Fire,
            AutomationNeev.shouldFire(automation(), nowMs, 0, dayStart)
        )
        // Disabled / auto-paused never fire.
        assertTrue(
            AutomationNeev.shouldFire(automation(enabled = false), nowMs, 0, dayStart)
                is AutomationNeev.FireDecision.Skip
        )
        assertTrue(
            AutomationNeev.shouldFire(automation(failureStreak = 3), nowMs, 0, dayStart)
                is AutomationNeev.FireDecision.Skip
        )
    }

    @Test
    fun autoPauseOnThirdFailure() {
        var list = listOf(automation(failureStreak = 2))
        list = AutomationStore.applyRecordRun(
            list, "a1",
            AutomationStore.AutomationRun(nowMs, nowMs + 1,
                AutomationStore.RunOutcome.FAILED, "fail")
        )
        assertEquals(3, list[0].failureStreak)
        assertFalse(list[0].enabled)
    }

    @Test
    fun contextAutomationCreateAndJsonRoundTrip() {
        val draft = AutomationStore.Draft(
            name = "Charger battery",
            kind = AutomationStore.AutomationKind.COMMAND,
            scheduleRaw = "Charger lagte hi",
            command = "battery batao",
            triggerKind = "context",
            contextSpec = AutomationNeev.ContextSpec(
                AutomationNeev.ContextKind.CHARGER_CONNECTED
            ).encode(),
            mode = "notify"
        )
        assertNull(AutomationStore.validateCreate(emptyList(), draft, nowMs, 330))
        val created = AutomationStore.applyCreate(emptyList(), draft, nowMs, 330)
        assertEquals(1, created.size)
        assertEquals("context", created[0].triggerKind)
        assertEquals("notify", created[0].mode)
        assertNull(created[0].cronExpr)
        val restored = AutomationStore.Automation.fromJson(
            JSONObject(created[0].toJson().toString())
        )
        assertNotNull(restored)
        assertEquals("context", restored!!.triggerKind)
        assertEquals(created[0].contextSpec, restored.contextSpec)
    }

    @Test
    fun oldAutomationJsonDefaultsToTimeAuto() {
        val json = JSONObject().apply {
            put("id", "old1"); put("name", "Purani"); put("kind", "COMMAND")
            put("scheduleRaw", "08:00 daily"); put("command", "mausam batao")
            put("enabled", true); put("createdAtMs", nowMs)
        }
        val restored = AutomationStore.Automation.fromJson(json)
        assertNotNull(restored)
        assertEquals("time", restored!!.triggerKind)
        assertEquals("auto", restored.mode)
    }

    @Test
    fun snapshotCapPerAutomation() {
        var list = emptyList<AutomationNeev.Snapshot>()
        repeat(8) { i ->
            list = AutomationNeev.applyAddSnapshot(
                list, AutomationNeev.Snapshot("a1", "s$i", nowMs + i, "{}")
            )
        }
        assertEquals(AutomationNeev.MAX_SNAPSHOTS_PER_AUTOMATION, list.size)
        assertEquals("s7", list.last().label)
    }

    @Test
    fun templatesAreIndiaAndParse() {
        assertTrue(AutomationNeev.TEMPLATES.size >= 8)
        for (template in AutomationNeev.TEMPLATES) {
            val d = AutomationNeev.describe(template.describeText)
            val errors = AutomationNeev.validateSchema(
                d.name, d.command, d.mode,
                AutomationNeev.DEFAULT_COOLDOWN_MIN, AutomationNeev.DEFAULT_DAILY_CAP,
                d.contextSpec, d.scheduleRaw
            )
            assertTrue("${template.id}: $errors", errors.isEmpty())
        }
    }

    // ---- Muse surfaces ----

    @Test
    fun goalCheckInDue() {
        val goal = MuseSurfaces.Goal(
            id = "g1", title = "English", why = "kaam", targetDateMs = null,
            checkInEveryDays = 7, createdAtMs = nowMs, lastCheckInMs = null,
            progress = emptyList(), status = "active"
        )
        assertFalse(MuseSurfaces.goalCheckInDue(goal, nowMs + 6L * 24 * 3600 * 1000))
        assertTrue(MuseSurfaces.goalCheckInDue(goal, nowMs + 7L * 24 * 3600 * 1000))
        assertFalse(
            MuseSurfaces.goalCheckInDue(
                goal.copy(status = "done"), nowMs + 30L * 24 * 3600 * 1000
            )
        )
    }

    @Test
    fun trackingAutoCloseTerminalAndExpiry() {
        val item = MuseSurfaces.TrackingItem(
            id = "t1", title = "Parcel", kind = "parcel", expectedMs = null,
            statusText = "raaste me hai", createdAtMs = nowMs,
            closedAtMs = null, closeReason = ""
        )
        assertNull(MuseSurfaces.trackingAutoCloseReason(item, nowMs))
        assertNotNull(
            MuseSurfaces.trackingAutoCloseReason(
                item.copy(statusText = "Delivered ho gaya"), nowMs
            )
        )
        val expired = item.copy(expectedMs = nowMs - 3L * 24 * 3600 * 1000)
        assertNotNull(MuseSurfaces.trackingAutoCloseReason(expired, nowMs))
        val (updated, closedNow) = MuseSurfaces.applyTrackingAutoClose(
            listOf(item.copy(statusText = "paid")), nowMs
        )
        assertEquals(1, closedNow.size)
        assertFalse(updated[0].isOpen)
    }

    @Test
    fun watchChangeOnly() {
        val watch = MuseSurfaces.Watch(
            id = "w1", title = "Battery", kind = "battery", entityId = "",
            checkEveryHours = 6, lastValue = "", lastHash = "",
            lastCheckedMs = null, lastChangedMs = null,
            enabled = true, schedulerJobId = null
        )
        val (baseline, changed1) = MuseSurfaces.applyWatchCheck(watch, "80%", nowMs)
        assertFalse(changed1) // first check = baseline, no notify
        val (same, changed2) = MuseSurfaces.applyWatchCheck(baseline, "80%", nowMs + 1000)
        assertFalse(changed2)
        val (_, changed3) = MuseSurfaces.applyWatchCheck(same, "60%", nowMs + 2000)
        assertTrue(changed3)
    }

    @Test
    fun briefComposesFromRealObjects() {
        val brief = MuseSurfaces.composeBrief(
            MuseSurfaces.Personalisation(callName = "Bhai"),
            listOf(
                MuseSurfaces.Goal(
                    "g1", "English seekhna", "", null, 7,
                    nowMs - 8L * 24 * 3600 * 1000, null, emptyList(), "active"
                )
            ),
            listOf(
                MuseSurfaces.TrackingItem(
                    "t1", "Parcel", "parcel", null, "raaste me",
                    nowMs, null, ""
                )
            ),
            emptyList(),
            listOf(automation()),
            nowMs,
            AutomationNeev.dayStartMs(nowMs, 330)
        )
        assertTrue(brief.contains("Bhai"))
        assertTrue(brief.contains("Check-in due"))
        assertTrue(brief.contains("Parcel"))
    }

    @Test
    fun personalisedTemplatesInterestFirst() {
        val p = MuseSurfaces.Personalisation(interests = listOf("kheti"))
        val ordered = MuseSurfaces.personalisedTemplates(p)
        assertEquals("kheti", ordered.first().interest)
        assertEquals(AutomationNeev.TEMPLATES.size, ordered.size)
    }
}
