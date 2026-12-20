package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.MemoryMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.3.7 L4 caller-wiring pure core: upkeep report label,
 * BLOCKED producer terminal, gate record, tool schema,
 * FactRecord provenance. Asal caller executor park/finish/gate
 * me hai (grep saboot note me); phone proof naam se alag.
 */
class Cycle237L4Test {

    private fun auto(command: String = "khabar sunao") =
        AutomationStore.Automation(
            id = "a1", name = "Subah", kind =
                AutomationStore.AutomationKind.COMMAND,
            scheduleRaw = "08:00 daily", cronExpr = null,
            oneShotAtMs = null, command = command, videoPrompt = "",
            videoDurationSec = 0, platforms = emptyList(), caption = "",
            schedulerJobId = null, enabled = true, createdAtMs = 1L,
            lastRunMs = null, runCount = 0, runs = emptyList(),
            lastError = null, failureStreak = 2)

    @Test fun upkeepReportHinglishLabelTaskIdNahi() {
        val line = UpkeepPolicy236.reportLine(mapOf(
            "task_journal_prune" to 3, "trash_plan" to 2,
            "cafe_ttl" to 0))
        assertTrue(line.contains("purana kaam-kagaz 3"))
        assertTrue(line.contains("trash saaf hone wala 2"))
        assertFalse(line.contains("task_journal_prune"))
        assertTrue(line.contains("Kuch personal nahi hataya"))
        // Har task ka label hai — report me id kabhi nahi ghusega.
        assertTrue(UpkeepPolicy236.TASKS.all {
            it in UpkeepPolicy236.LABELS })
        // Din me ek baar + kaam-khatm bina nahi.
        assertTrue(UpkeepPolicy236.plan(1_000L, 0L, false).isEmpty())
        assertTrue(UpkeepPolicy236.plan(
            UpkeepPolicy236.DIN_MS, 1L, true).isEmpty())
        assertEquals(UpkeepPolicy236.TASKS, UpkeepPolicy236.plan(
            UpkeepPolicy236.DIN_MS + 1L, 1L, true))
    }

    @Test fun blockedProducerTerminalStreakNahiBadhta() {
        val started = AutomationStore.applyStartRun(
            listOf(auto()), "a1", 10_000L)
        val blocked = BlockedRun237.applyBlocked(
            started, "a1", 10_000L,
            "captcha aaya, login khud karo mail a@b.com", 11_000L)
            .single()
        // Wahi RUNNING record BLOCKED terminal, append nahi.
        assertEquals(1, blocked.runs.size)
        assertEquals(AutomationStore.RunOutcome.BLOCKED_USER_ACTION,
            blocked.runs.single().outcome)
        assertEquals(11_000L, blocked.runs.single().finishedAtMs)
        // User ke haath par atka = failure streak/auto-pause nahi.
        assertEquals(2, blocked.failureStreak)
        assertTrue(blocked.enabled)
        // Detail sanitize: email kabhi record me nahi.
        assertFalse(blocked.runs.single().detail.contains("a@b.com"))
        // Report line resume sach ke saath.
        val line = AutomationStore.historyLine(blocked)
        assertTrue(line.contains("BLOCKED_USER_ACTION"))
        assertTrue(line.contains("Login/captcha khud karke"))
    }

    @Test fun blockedOkRaceRecordBadleDohraNahi() {
        // Engine async ke turant baad OK likhta hai, park baad me:
        // wahi OK record BLOCKED bane, runCount dohra nahi.
        // History me 2 FAILED (streak 2 wahi se) — premature
        // OK streak 0 karega, BLOCKED replace use history se
        // wapas ginnega (CI 50603500917 root fix saboot).
        val seeded = auto().copy(runs = listOf(
            AutomationStore.AutomationRun(
                1_000L, 1_100L,
                AutomationStore.RunOutcome.FAILED, "fail"),
            AutomationStore.AutomationRun(
                2_000L, 2_100L,
                AutomationStore.RunOutcome.FAILED, "fail")))
        val started = AutomationStore.applyStartRun(
            listOf(seeded), "a1", 10_000L)
        val okWritten = AutomationStore.applyFinishRun(
            started, "a1", AutomationStore.AutomationRun(
                10_000L, 10_100L, AutomationStore.RunOutcome.OK,
                "Command planner ko diya."))
        val blocked = BlockedRun237.applyBlocked(
            okWritten, "a1", 10_000L, "captcha aaya", 20_000L).single()
        assertEquals(3, blocked.runs.size)
        assertEquals(AutomationStore.RunOutcome.BLOCKED_USER_ACTION,
            blocked.runs.last().outcome)
        assertEquals(1, blocked.runCount)
        assertEquals(2, blocked.failureStreak)
    }

    @Test fun blockedClassifyUserActionVsMana() {
        assertTrue(BlockedRun237.isUserAction("captcha dikha"))
        assertTrue(BlockedRun237.isUserAction("login wall, password aapko daalna hai"))
        assertTrue(BlockedRun237.isUserAction("OTP aaya hai"))
        assertTrue(BlockedRun237.isUserAction("session_expired"))
        assertFalse(BlockedRun237.isUserAction("user ne mana kiya"))
        assertFalse(BlockedRun237.isUserAction("STOP se ruka"))
        assertFalse(BlockedRun237.isUserAction("network fail ho gaya"))
        assertFalse(BlockedRun237.isUserAction(""))
    }

    @Test fun gateRecordEncodeDecodeTextNahi() {
        val rec = EngineUpkeep237.GateRecord(
            atMs = 123L, kind = "SENSITIVE", tool = "GMAIL_SEND",
            actionHash = "abcdef0123456789deadbeef",
            via = "PLAN_ASK", approved = true)
        val decoded = EngineUpkeep237.GateRecord.decode(rec.encode())
        assertEquals(123L, decoded!!.atMs)
        assertEquals("GMAIL_SEND", decoded.tool)
        assertTrue(decoded.approved)
        // Hash cap 16, title/kisko encode me hai hi nahi.
        assertEquals(16, decoded.actionHash.length)
        assertNull(EngineUpkeep237.GateRecord.decode("kharab"))
        assertNull(EngineUpkeep237.GateRecord.decode(""))
    }

    @Test fun toolSchemaFileHandRequiredArg() {
        assertTrue(ToolSchema237.handles("FILE_WRITE"))
        assertTrue(ToolSchema237.handles("HAND_TO_USER"))
        assertFalse(ToolSchema237.handles("BUILD"))
        assertEquals("content", ToolSchema237.missingRequired(
            "FILE_WRITE", "path=/sdcard/a.txt"))
        assertNull(ToolSchema237.missingRequired(
            "FILE_WRITE", "path=/sdcard/a.txt; content=hello"))
        assertEquals("dst", ToolSchema237.missingRequired(
            "FILE_COPY", "path=/sdcard/a.txt"))
        assertNull(ToolSchema237.missingRequired(
            "FILE_COPY", "path=/sdcard/a.txt; dst=/sdcard/b.txt"))
        assertEquals("handReason", ToolSchema237.missingRequired(
            "HAND_TO_USER", ""))
        assertNull(ToolSchema237.missingRequired(
            "HAND_TO_USER", "captcha aaya hai"))
        // Deferred detail line registry schema se asal banti hai.
        val detail = ToolSchema237.detailLine("FILE_WRITE")
        assertTrue(detail.contains("FILE_WRITE"))
        assertTrue(detail.contains("path"))
    }

    @Test fun factProvenanceCitationSach() {
        val lines = MemoryMap.provenanceLines(
            listOf("chai pasand hai", "", "  "))
        assertEquals(1, lines.size)
        assertTrue(lines.single().contains("purani yaad"))
        assertTrue(lines.single().contains("samay record nahi"))
        val userFact = MemoryMap.FactRecord(
            "mera naam Priyadarshi hai", MemoryMap.Source.USER_BOLA,
            999L, "s1")
        assertTrue(MemoryMap.citationLine(userFact)
            .startsWith("Aapne kaha tha:"))
        val nikala = MemoryMap.FactRecord(
            "Kaam atka: khabar — captcha", MemoryMap.Source.JARVIS_NIKALA,
            999L, "s1")
        // Jarvis-nikala kabhi "aapne kaha tha" daava nahi.
        assertFalse(MemoryMap.citationLine(nikala)
            .startsWith("Aapne kaha tha"))
        assertEquals(nikala, MemoryMap.FactRecord.decode(nikala.encode()))
    }

    @Test fun statusBusEkSachPublish() {
        MusePattern235.StatusBus.clearForTest()
        assertTrue(MusePattern235.StatusBus.publish(
            "plan", "Kaam atka: captcha", "user ka haath chahiye", 1L))
        // Wahi haal dobara = filler nahi.
        assertFalse(MusePattern235.StatusBus.publish(
            "plan", "Kaam atka: captcha", "", 2L))
        assertEquals("plan",
            MusePattern235.StatusBus.current()!!.lane)
        MusePattern235.StatusBus.clearForTest()
    }
}
