package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.BrowserTaskRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.7-PRO (vc 89) — Work tab policy tests (pure JVM).
 * The DONE report is derived from the record's own fields — these
 * tests pin that nothing is invented: what happened, what did NOT
 * happen, and the live status lines.
 */
class WorkTaskPolicyTest {

    private fun rec(
        id: String,
        goal: String,
        status: String,
        stepIndex: Int = -1,
        steps: List<String> = emptyList(),
        lastResult: String = "",
        discarded: Boolean = false,
        createdAtMs: Long = 1_000L,
        updatedAtMs: Long = 2_000L,
        parkedTurnText: String? = null,
        currentUrl: String = "",
        llmCallsUsed: Int = 0,
        workUnitsDone: Int = 0
    ) = BrowserTaskRecord(
        taskId = id, goal = goal, kind = "browser_job", status = status,
        stepIndex = stepIndex, steps = steps, lastResult = lastResult,
        discarded = discarded, createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs, parkedTurnText = parkedTurnText,
        currentUrl = currentUrl, llmCallsUsed = llmCallsUsed,
        workUnitsDone = workUnitsDone
    )

    // ---- grouping ----

    @Test
    fun groupTasksSplitsActiveAndDoneNewestFirst() {
        val old = rec("t1", "pehla kaam", "DONE", updatedAtMs = 1_000L)
        val running = rec("t2", "chal raha kaam", "RUNNING", updatedAtMs = 3_000L)
        val queued = rec("t3", "queue wala", "QUEUED", updatedAtMs = 2_000L)
        val (active, done) = WorkTaskPolicy.groupTasks(listOf(old, running, queued))
        assertEquals(listOf("t2", "t3"), active.map { it.taskId })
        assertEquals(listOf("t1"), done.map { it.taskId })
    }

    @Test
    fun groupTasksPutsDiscardedInDoneNotActive() {
        val discarded = rec("t1", "chhoda hua", "DONE", discarded = true)
        val parked = rec("t2", "ruka hua", "PARKED", parkedTurnText = "kya karna hai?")
        val (active, done) = WorkTaskPolicy.groupTasks(listOf(discarded, parked))
        assertEquals(listOf("t2"), active.map { it.taskId })
        assertEquals(listOf("t1"), done.map { it.taskId })
    }

    // 1.36.16 (Audit 1 K3): a CANCELLED record is finished — it
    // must show in DONE, never vanish from the Work tab (before
    // this fix it matched NEITHER filter).
    @Test
    fun groupTasksPutsCancelledInDoneNotActive() {
        val cancelled = rec("t1", "roka hua kaam", "CANCELLED", updatedAtMs = 3_000L)
        val running = rec("t2", "chal raha kaam", "RUNNING", updatedAtMs = 2_000L)
        val (active, done) = WorkTaskPolicy.groupTasks(listOf(cancelled, running))
        assertEquals(listOf("t2"), active.map { it.taskId })
        assertEquals(listOf("t1"), done.map { it.taskId })
    }

    // ---- task reference resolution ----

    @Test
    fun resolveTaskRefExactIdWinsOverGoalSubstring() {
        val older = rec("task-1", "flight search karo", "DONE", updatedAtMs = 1_000L)
        val newer = rec("task-2", "flight search karo", "RUNNING", updatedAtMs = 2_000L)
        // An id must never match the older run of the same goal.
        assertEquals("task-1", WorkTaskPolicy.resolveTaskRef("task-1", listOf(older, newer))?.taskId)
        // A goal name resolves to the NEWEST unfinished run.
        assertEquals("task-2", WorkTaskPolicy.resolveTaskRef("flight search", listOf(older, newer))?.taskId)
    }

    @Test
    fun resolveTaskRefBlankAndMissingReturnNull() {
        val r = rec("t1", "kuch kaam", "RUNNING")
        assertNull(WorkTaskPolicy.resolveTaskRef("", listOf(r)))
        assertNull(WorkTaskPolicy.resolveTaskRef("   ", listOf(r)))
        assertNull(WorkTaskPolicy.resolveTaskRef("aisa koi kaam nahi", listOf(r)))
        assertNull(WorkTaskPolicy.resolveTaskRef("kuch kaam", emptyList()))
    }

    // ---- instruction prefix ----

    @Test
    fun parseTaskInstructionValidPrefix() {
        val parsed = WorkTaskPolicy.parseTaskInstruction(
            "[Kaam: flight search karo] ab Delhi wali flight dikhao"
        )
        assertEquals("flight search karo", parsed?.first)
        assertEquals("ab Delhi wali flight dikhao", parsed?.second)
    }

    @Test
    fun parseTaskInstructionRejectsBadShapes() {
        assertNull(WorkTaskPolicy.parseTaskInstruction("flight search karo"))
        assertNull(WorkTaskPolicy.parseTaskInstruction("[Kaam: flight search karo]"))
        assertNull(WorkTaskPolicy.parseTaskInstruction("[Kaam: ] kuch karo"))
        assertNull(WorkTaskPolicy.parseTaskInstruction("[Kaam: goal kuch karo"))
        // Case-insensitive prefix, goal keeps its case.
        val parsed = WorkTaskPolicy.parseTaskInstruction("[kaam: Flight Search] aage badho")
        assertEquals("Flight Search", parsed?.first)
        assertEquals("aage badho", parsed?.second)
    }

    // ---- steps math ----

    @Test
    fun stepsDoneAndRemaining() {
        val r = rec("t1", "kaam", "RUNNING", stepIndex = 1, steps = listOf("goto", "extract", "answer"))
        assertEquals(2, WorkTaskPolicy.stepsDone(r))
        assertEquals(listOf("answer"), WorkTaskPolicy.stepsRemaining(r))
        val fresh = rec("t1", "kaam", "RUNNING")
        assertEquals(0, WorkTaskPolicy.stepsDone(fresh))
        assertTrue(WorkTaskPolicy.stepsRemaining(fresh).isEmpty())
    }

    @Test
    fun formatDuration() {
        assertEquals("45s", WorkTaskPolicy.formatDuration(rec("t1", "k", "DONE", createdAtMs = 1_000L, updatedAtMs = 46_000L)))
        assertEquals("2m 30s", WorkTaskPolicy.formatDuration(rec("t1", "k", "DONE", createdAtMs = 1_000L, updatedAtMs = 151_000L)))
        assertEquals("", WorkTaskPolicy.formatDuration(rec("t1", "k", "DONE", createdAtMs = 0L, updatedAtMs = 0L)))
    }

    // ---- status lines ----

    @Test
    fun statusLineRunningShowsStepAndUrl() {
        val r = rec("t1", "kaam", "RUNNING", stepIndex = 0, steps = listOf("goto", "extract"), currentUrl = "https://example.com/page")
        val line = WorkTaskPolicy.statusLine(r)
        assertTrue(line.contains("Chal raha hai"))
        assertTrue(line.contains("step 2/2"))
        assertTrue(line.contains("example.com"))
    }

    @Test
    fun statusLineParkedShowsQuestion() {
        val r = rec("t1", "kaam", "PARKED", parkedTurnText = "konsi date chahiye?")
        assertTrue(WorkTaskPolicy.statusLine(r).contains("konsi date chahiye?"))
        val noQ = rec("t1", "kaam", "PARKED")
        assertTrue(WorkTaskPolicy.statusLine(noQ).contains("instruction do"))
    }

    // ---- DONE report (remarks) ----

    @Test
    fun buildReportDoneNamesWhatHappenedAndWhatDidNot() {
        val r = rec(
            "t1", "flight search karo", "DONE", stepIndex = 1,
            steps = listOf("goto site", "search flights", "book ticket"),
            lastResult = "3 flights mili, sabse sasti ₹4,200 ki hai.",
            llmCallsUsed = 4, workUnitsDone = 2,
            createdAtMs = 1_000L, updatedAtMs = 61_000L
        )
        val report = WorkTaskPolicy.buildReport(r)
        assertTrue(report.contains("Ho gaya."))
        assertTrue(report.contains("3 flights mili"))
        assertTrue(report.contains("Steps: 2/3."))
        assertTrue(report.contains("Nahi hua: book ticket."))
        assertTrue(report.contains("Budget: 4 calls / 2 units."))
        assertTrue(report.contains("Time: 1m 0s."))
    }

    @Test
    fun buildReportFailedNamesReasonAndRemaining() {
        val r = rec(
            "t1", "form bharo", "FAILED", stepIndex = 0,
            steps = listOf("goto form", "fill name", "submit"),
            lastResult = "Network timeout on submit"
        )
        val report = WorkTaskPolicy.buildReport(r)
        assertTrue(report.contains("Poora nahi hua."))
        assertTrue(report.contains("Network timeout on submit"))
        assertTrue(report.contains("Steps: 1/3."))
        assertTrue(report.contains("fill name"))
        assertTrue(report.contains("submit"))
    }

    @Test
    fun buildReportDiscardedAndNoStepInfoAreHonest() {
        val discarded = rec("t1", "kaam", "DONE", discarded = true, stepIndex = 1, steps = listOf("a", "b"))
        assertTrue(WorkTaskPolicy.buildReport(discarded).contains("Chhod diya gaya."))
        val noSteps = rec("t1", "kaam", "DONE", lastResult = "Ho gaya.")
        val report = WorkTaskPolicy.buildReport(noSteps)
        assertTrue(report.contains("Ho gaya."))
        assertTrue(report.contains("Steps ka hisaab nahi hai."))
        assertTrue(!report.contains("Nahi hua:"))
    }

    // 1.36.16 (Audit 1 K3): a cancelled task reports "Rok diya
    // gaya." — neither "Ho gaya." nor "Poora nahi hua."
    @Test
    fun buildReportCancelledSaysRokDiyaGaya() {
        val r = rec(
            "t1", "form bharo", "CANCELLED", stepIndex = 0,
            steps = listOf("goto form", "fill name", "submit")
        )
        val report = WorkTaskPolicy.buildReport(r)
        assertTrue(report.contains("Rok diya gaya."))
        assertTrue(!report.contains("Ho gaya."))
        assertTrue(!report.contains("Poora nahi hua."))
        assertTrue(report.contains("Steps: 1/3."))
    }
}
