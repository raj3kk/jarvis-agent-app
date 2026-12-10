package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R2.7 (1.17.0-PRO) — unit tests for the ToolRegistry: every Executor
 * step kind resolves, unknown kinds resolve to null (the executor
 * turns that into the T-NO-HANDLER failure), and the planner
 * description names every tool.
 */
class ToolRegistryTest {

    @Test
    fun allExecutorKindsResolve() {
        val kinds = listOf(
            "BUILD", "GITHUB_PUSH", "SUPABASE_TABLES", "VERCEL_DEPLOY",
            "HTTP_CHECK", "GMAIL_SEND", "GMAIL_READ", "DRIVE_READ", "BROWSER_JOB",
            // 1.26.0 (power features): the five shell automation kinds.
            "SHELL_TAP", "SHELL_TYPE", "SHELL_SCREENSHOT", "SHELL_APP", "SHELL_SETTING",
            // 1.30.0 (G1): the six tools the planner could not emit
            // before — the prompt named 6, the registry held 14.
            "CALENDAR_LIST", "CALENDAR_CREATE", "DRIVE_UPLOAD",
            "NOTIFY", "SCHEDULE_CREATE", "SCHEDULE_LIST",
            // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the eight
            // files-on-device tools.
            "FILE_LIST", "FILE_READ", "FILE_WRITE", "FILE_COPY",
            "FILE_MOVE", "FILE_DELETE", "FILE_SEARCH", "FILE_INSTALL_APK",
            // 1.65.0 (OPU loop): the three new loop actions as plan
            // tools + the hidden-display execution tool.
            "HAND_TO_USER", "DELEGATE", "UPDATE_PLAN", "HIDDEN_DISPLAY_RUN"
        )
        for (kind in kinds) {
            val entry = ToolRegistry.resolve(kind)
            assertNotNull("kind must resolve: $kind", entry)
            assertEquals(kind, entry!!.name)
            assertTrue(entry.description.isNotBlank())
            // SCHEDULE_LIST takes no arguments (a pure list) — every
            // other tool names at least one arg.
            if (kind != "SCHEDULE_LIST") assertTrue(entry.args.isNotEmpty())
        }
        assertEquals(32, ToolRegistry.all().size)
    }

    @Test
    fun unknownKindResolvesToNull() {
        assertNull(ToolRegistry.resolve("NOPE"))
        assertNull(ToolRegistry.resolve(""))
        assertNull(ToolRegistry.resolve("build"))
    }

    @Test
    fun describeForPlannerNamesEveryTool() {
        val text = ToolRegistry.describeForPlanner()
        for (kind in listOf("BUILD", "GITHUB_PUSH", "BROWSER_JOB", "GMAIL_SEND")) {
            assertTrue(text.contains(kind))
        }
    }

    @Test
    fun sensitiveToolsSitBehindTheHardGates() {
        assertEquals(
            ToolRegistry.GateLevel.SENSITIVE,
            ToolRegistry.resolve("GMAIL_SEND")!!.gate
        )
        assertEquals(
            ToolRegistry.GateLevel.SENSITIVE,
            ToolRegistry.resolve("SUPABASE_TABLES")!!.gate
        )
        assertEquals(
            ToolRegistry.GateLevel.SAFE,
            ToolRegistry.resolve("HTTP_CHECK")!!.gate
        )
    }

    // R3.6: live-mode tools — only the registry SAFE tools may
    // run from a Gemini Live function call (executeLiveTool
    // gate-checks through here). CONFIRM / SENSITIVE tools are
    // REFUSED from live mode; the local device tools (torch /
    // volume / media) are not registry tools — the engine allowlists
    // them by name.
    //
    // 1.26.0: the SAFE shell kinds (TAP/TYPE/SCREENSHOT) join the
    // live-mode set (6 SAFE tools now); SHELL_APP/SHELL_SETTING are
    // CONFIRM and stay refused from live mode.
    //
    // 1.30.0 (G1): the three new SAFE kinds (CALENDAR_LIST,
    // SCHEDULE_LIST, NOTIFY) join the live-mode set (9 SAFE tools
    // now); the three new CONFIRM kinds (CALENDAR_CREATE,
    // DRIVE_UPLOAD, SCHEDULE_CREATE) stay refused from live mode.
    //
    // 1.36.16 (D2/S3-4): the three new SAFE file kinds
    // (FILE_LIST, FILE_READ, FILE_SEARCH) join the live-mode set
    // (12 SAFE tools now); the three new CONFIRM kinds
    // (FILE_WRITE, FILE_COPY, FILE_MOVE) and the two new
    // SENSITIVE kinds (FILE_DELETE, FILE_INSTALL_APK) stay
    // refused from live mode.
    @Test
    fun liveModeRegistryToolsAreSafeOnly() {
        for (kind in listOf("HTTP_CHECK", "GMAIL_READ", "DRIVE_READ", "SHELL_TAP", "SHELL_TYPE", "SHELL_SCREENSHOT", "CALENDAR_LIST", "SCHEDULE_LIST", "NOTIFY", "FILE_LIST", "FILE_READ", "FILE_SEARCH")) {
            assertEquals(
                ToolRegistry.GateLevel.SAFE,
                ToolRegistry.resolve(kind)!!.gate
            )
        }
        for (kind in listOf("BUILD", "GITHUB_PUSH", "VERCEL_DEPLOY", "BROWSER_JOB", "SHELL_APP", "SHELL_SETTING", "CALENDAR_CREATE", "DRIVE_UPLOAD", "SCHEDULE_CREATE", "FILE_WRITE", "FILE_COPY", "FILE_MOVE")) {
            assertEquals(
                ToolRegistry.GateLevel.CONFIRM,
                ToolRegistry.resolve(kind)!!.gate
            )
        }
        for (kind in listOf("GMAIL_SEND", "SUPABASE_TABLES", "FILE_DELETE", "FILE_INSTALL_APK")) {
            assertEquals(
                ToolRegistry.GateLevel.SENSITIVE,
                ToolRegistry.resolve(kind)!!.gate
            )
        }
    }

    // 1.26.0: destructive app actions sit behind CONFIRM — the
    // executor hard-gates them again when needsGate is false.
    @Test
    fun shellAppAndSettingAreConfirmGated() {
        assertEquals(
            ToolRegistry.GateLevel.CONFIRM,
            ToolRegistry.resolve("SHELL_APP")!!.gate
        )
        assertEquals(
            ToolRegistry.GateLevel.CONFIRM,
            ToolRegistry.resolve("SHELL_SETTING")!!.gate
        )
        assertTrue(ToolRegistry.resolve("SHELL_APP")!!.args.contains("action"))
        assertTrue(ToolRegistry.resolve("SHELL_SETTING")!!.args.contains("setting"))
    }

    // F1 (1.28.0): the pure gate decision the executor enforces in
    // gateStep — ToolRegistry.shouldAskForStep. The planner's
    // needsGate flag alone never decides.
    @Test
    fun sensitiveAlwaysAsksEvenWhenNeedsGateIsFalse() {
        // A GMAIL_SEND step with needsGate=false must still ask.
        assertTrue(
            ToolRegistry.shouldAskForStep(
                ToolRegistry.resolve("GMAIL_SEND")!!.gate, false, false
            )
        )
        assertTrue(
            ToolRegistry.shouldAskForStep(
                ToolRegistry.resolve("SUPABASE_TABLES")!!.gate, false, false
            )
        )
        // SENSITIVE re-asks on a retry too — alreadyAsked never
        // bypasses it.
        assertTrue(
            ToolRegistry.shouldAskForStep(ToolRegistry.GateLevel.SENSITIVE, false, true)
        )
        assertTrue(
            ToolRegistry.shouldAskForStep(ToolRegistry.GateLevel.SENSITIVE, true, true)
        )
    }

    @Test
    fun confirmAsksOnceThenNeverReasks() {
        val gate = ToolRegistry.resolve("GITHUB_PUSH")!!.gate
        assertEquals(ToolRegistry.GateLevel.CONFIRM, gate)
        // First encounter asks, even with needsGate=false.
        assertTrue(ToolRegistry.shouldAskForStep(gate, false, false))
        assertTrue(ToolRegistry.shouldAskForStep(gate, true, false))
        // Already asked for this step: no re-ask, either way.
        assertFalse(ToolRegistry.shouldAskForStep(gate, false, true))
        assertFalse(ToolRegistry.shouldAskForStep(gate, true, true))
    }

    @Test
    fun safeNeverAsksUnlessPlannerFlagged() {
        assertFalse(
            ToolRegistry.shouldAskForStep(ToolRegistry.GateLevel.SAFE, false, false)
        )
        assertFalse(
            ToolRegistry.shouldAskForStep(ToolRegistry.GateLevel.SAFE, false, true)
        )
        // A planner-flagged SAFE step still asks (unchanged).
        assertTrue(
            ToolRegistry.shouldAskForStep(ToolRegistry.GateLevel.SAFE, true, false)
        )
        assertFalse(
            ToolRegistry.shouldAskForStep(ToolRegistry.GateLevel.SAFE, true, true)
        )
    }
}
