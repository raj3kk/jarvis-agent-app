package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.InstalledSkill
import com.jarvis.autonomous.data.SkillsClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.14 — loophole audit + fix tests (pure JVM, no Android).
 *  - F1: SkillAttribution (action/tool -> skill) + ExecutorProgress
 *    skillName wire round-trip + TalkerReplyPolicy skill prefix.
 *  - F3: BrowserTaskAutoResumePolicy (which unfinished browser tasks
 *    the FGS auto-resumes on start).
 *  - F4: SkillsClient.promptLineForSkill names the planner action
 *    for a mapped skill.
 */
class SkillAttribution13614Test {

    // ---- F1: action -> skill ----

    @Test
    fun `skillForAction maps dedicated executors`() {
        assertEquals("cat-health-connect", SkillAttribution.skillForAction("HEALTH_READ")?.id)
        assertEquals("Health Connect", SkillAttribution.skillForAction("HEALTH_READ")?.name)
        assertEquals("cat-upi-helper", SkillAttribution.skillForAction("UPI_HELPER")?.id)
        assertEquals("cat-chat-export", SkillAttribution.skillForAction("CHAT_EXPORT")?.id)
        assertEquals("cat-task-control", SkillAttribution.skillForAction("RESUME_TASK")?.id)
        assertEquals("cat-calls", SkillAttribution.skillForAction("CALL")?.id)
        assertEquals("cat-whatsapp-messaging", SkillAttribution.skillForAction("WHATSAPP_SEND")?.id)
        assertEquals("cat-trained-memory", SkillAttribution.skillForAction("SAVE_MEMORY")?.id)
        assertEquals("cat-reminders", SkillAttribution.skillForAction("SET_ALARM")?.id)
        assertEquals("cat-browser-clipboard", SkillAttribution.skillForAction("COPY_CLIPBOARD")?.id)
        assertEquals("cat-browser-driving", SkillAttribution.skillForAction("BROWSER_AGENT")?.id)
        assertEquals("cat-browser-driving", SkillAttribution.skillForAction("OPEN_URL")?.id)
        assertEquals("cat-device-control", SkillAttribution.skillForAction("OPEN_APP")?.id)
        // 1.36.16 (D2/D3 + S3-4/S3-5): the files-on-device actions
        // and the live-screen read.
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_LIST")?.id)
        assertEquals("Files on Device", SkillAttribution.skillForAction("FILE_LIST")?.name)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_READ")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_WRITE")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_COPY")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_MOVE")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_DELETE")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_SEARCH")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForAction("FILE_INSTALL_APK")?.id)
        assertEquals("cat-live-screen", SkillAttribution.skillForAction("SHOW_SCREEN")?.id)
        assertEquals("Live Screen", SkillAttribution.skillForAction("SHOW_SCREEN")?.name)
        // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4): the five new
        // dedicated actions. ROUTINE upgrades cat-saved-routines
        // in place (same catalog id); the other four are new
        // catalog skills (server migration 0037).
        assertEquals("cat-saved-routines", SkillAttribution.skillForAction("ROUTINE")?.id)
        assertEquals("Saved Routines", SkillAttribution.skillForAction("ROUTINE")?.name)
        assertEquals("cat-navigation", SkillAttribution.skillForAction("NAVIGATE_MAPS")?.id)
        assertEquals("Navigation", SkillAttribution.skillForAction("NAVIGATE_MAPS")?.name)
        assertEquals("cat-image-generation", SkillAttribution.skillForAction("GENERATE_IMAGE")?.id)
        assertEquals("Image Generation", SkillAttribution.skillForAction("GENERATE_IMAGE")?.name)
        assertEquals("cat-translation", SkillAttribution.skillForAction("TRANSLATE")?.id)
        assertEquals("Translation", SkillAttribution.skillForAction("TRANSLATE")?.name)
        assertEquals("cat-smart-home", SkillAttribution.skillForAction("SMART_HOME")?.id)
        assertEquals("Smart Home", SkillAttribution.skillForAction("SMART_HOME")?.name)
        // EXECUTE_SKILL is generic (1.36.16 D1/S3-2): it belongs
        // to no single skill, so it maps to nothing here — the
        // progress line for it uses the decision's skillId.
        assertNull(SkillAttribution.skillForAction("EXECUTE_SKILL"))
        // 1.52.0: AUTOMATION maps to Cron Jobs (its schedule
        // half). 2.1.2: catalogue 84 — FLOW_VIDEO / POST_SOCIAL
        // ke catalog skill jud gaye, attribution asal hai.
        assertEquals("cat-cron-jobs", SkillAttribution.skillForAction("AUTOMATION")?.id)
        assertEquals("Cron Jobs", SkillAttribution.skillForAction("AUTOMATION")?.name)
        assertEquals("cat-flow-video", SkillAttribution.skillForAction("FLOW_VIDEO")?.id)
        assertEquals("cat-social-post", SkillAttribution.skillForAction("POST_SOCIAL")?.id)
    }

    @Test
    fun `skillForAction returns null for actions with no skill`() {
        assertNull(SkillAttribution.skillForAction("NONE"))
        assertNull(SkillAttribution.skillForAction("WAIT"))
        assertNull(SkillAttribution.skillForAction("YOUTUBE_SEARCH"))
        assertNull(SkillAttribution.skillForAction("YOUTUBE_PLAY"))
        assertNull(SkillAttribution.skillForAction("BOGUS_ACTION"))
        assertNull(SkillAttribution.skillForAction(""))
    }

    // ---- F4: skill -> primary action ----

    @Test
    fun `actionForSkill returns the primary action`() {
        assertEquals("HEALTH_READ", SkillAttribution.actionForSkill("cat-health-connect"))
        assertEquals("UPI_HELPER", SkillAttribution.actionForSkill("cat-upi-helper"))
        assertEquals("CHAT_EXPORT", SkillAttribution.actionForSkill("cat-chat-export"))
        // Browser Driving has many actions — the primary is BROWSER_AGENT.
        assertEquals("BROWSER_AGENT", SkillAttribution.actionForSkill("cat-browser-driving"))
        assertEquals("OPEN_APP", SkillAttribution.actionForSkill("cat-device-control"))
        // 1.36.16 (D2/D3 + S3-4/S3-5): Files on Device and Live
        // Screen now have dedicated actions (FILE_LIST is the
        // primary file action — list first, then decide).
        assertEquals("FILE_LIST", SkillAttribution.actionForSkill("cat-files-on-device"))
        assertEquals("SHOW_SCREEN", SkillAttribution.actionForSkill("cat-live-screen"))
        // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4): each new skill
        // maps back to its dedicated action (the planner names
        // the action for a matched skill — F4).
        assertEquals("ROUTINE", SkillAttribution.actionForSkill("cat-saved-routines"))
        assertEquals("NAVIGATE_MAPS", SkillAttribution.actionForSkill("cat-navigation"))
        assertEquals("GENERATE_IMAGE", SkillAttribution.actionForSkill("cat-image-generation"))
        assertEquals("TRANSLATE", SkillAttribution.actionForSkill("cat-translation"))
        assertEquals("SMART_HOME", SkillAttribution.actionForSkill("cat-smart-home"))
        // 1.52.0: Cron Jobs' primary action is now AUTOMATION
        // (the Automation entity owns the schedule half).
        assertEquals("AUTOMATION", SkillAttribution.actionForSkill("cat-cron-jobs"))
    }

    @Test
    fun `actionForSkill returns null for a skill with no action`() {
        assertNull(SkillAttribution.actionForSkill("cat-flipify-store"))
        assertNull(SkillAttribution.actionForSkill("cat-morning-briefing"))
        assertNull(SkillAttribution.actionForSkill("cat-unknown"))
    }

    // ---- F1: tool -> skill (plan steps) ----

    @Test
    fun `skillForTool maps plan tools`() {
        assertEquals("cat-email-management", SkillAttribution.skillForTool("GMAIL_SEND")?.id)
        assertEquals("cat-email-management", SkillAttribution.skillForTool("GMAIL_READ")?.id)
        assertEquals("cat-supabase-tables", SkillAttribution.skillForTool("SUPABASE_TABLES")?.id)
        assertEquals("cat-documents", SkillAttribution.skillForTool("DRIVE_READ")?.id)
        assertEquals("cat-scheduling", SkillAttribution.skillForTool("CALENDAR_CREATE")?.id)
        assertEquals("cat-cron-jobs", SkillAttribution.skillForTool("SCHEDULE_CREATE")?.id)
        assertEquals("cat-browser-driving", SkillAttribution.skillForTool("BROWSER_JOB")?.id)
        assertEquals("cat-device-control", SkillAttribution.skillForTool("SHELL_APP")?.id)
        assertEquals("cat-coding-builder", SkillAttribution.skillForTool("BUILD")?.id)
        assertEquals("cat-coding-builder", SkillAttribution.skillForTool("GITHUB_PUSH")?.id)
        // 1.36.16 (D2 + S3-4): the FILE_* plan tools.
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_LIST")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_READ")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_WRITE")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_COPY")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_MOVE")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_DELETE")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_SEARCH")?.id)
        assertEquals("cat-files-on-device", SkillAttribution.skillForTool("FILE_INSTALL_APK")?.id)
    }

    @Test
    fun `skillForTool is case-insensitive and null for unmapped tools`() {
        assertEquals("cat-email-management", SkillAttribution.skillForTool("gmail_send")?.id)
        assertNull(SkillAttribution.skillForTool("VERCEL_DEPLOY"))
        assertNull(SkillAttribution.skillForTool("HTTP_CHECK"))
        assertNull(SkillAttribution.skillForTool("NOTIFY"))
        assertNull(SkillAttribution.skillForTool("BOGUS_TOOL"))
    }

    // ---- F1: ExecutorProgress skillName wire round-trip ----

    @Test
    fun `progress skillName round-trips through json`() {
        val p = ExecutorProgress(
            commandId = "cmd-1", stepIndex = 1, stepTotal = 0,
            stepLabel = "Health padho", skillName = "Health Connect"
        )
        val parsed = ExecutorProgress.fromJson(p.toJson())
        assertNotNull(parsed)
        assertEquals("Health Connect", parsed!!.skillName)
        assertEquals(p, parsed)
        assertTrue(parsed.validate().isEmpty())
    }

    @Test
    fun `progress without skillName parses as empty (old wire compat)`() {
        val json = "{\"version\":1,\"messageKind\":\"STEP_PROGRESS\"," +
            "\"commandId\":\"c\",\"stepIndex\":1,\"stepTotal\":0," +
            "\"stepLabel\":\"Kaam\",\"detail\":\"\",\"progressFraction\":\"-1.0\"," +
            "\"etaSeconds\":-1,\"isMilestone\":true,\"phase\":\"DONE\"," +
            "\"nextLabel\":\"\",\"emittedAtMs\":1700000000000}"
        val parsed = ExecutorProgress.fromJson(json)
        assertNotNull(parsed)
        assertEquals("", parsed!!.skillName)
        assertTrue(parsed.validate().isEmpty())
    }

    @Test
    fun `progress line never names the skill (Samajhdar P4 silent skills)`() {
        // Even a legacy wire value in skillName must not render:
        // the F1 "Skill: <name> — " prefix is disarmed.
        val withSkill = ExecutorProgress(
            commandId = "c", stepIndex = 1, stepTotal = 0,
            stepLabel = "Health padho", phase = "DONE", skillName = "Health Connect"
        )
        val line = TalkerReplyPolicy.progressLine(withSkill, null)
        assertEquals("Health padho ho gaya", line)
        val chatLine = TalkerReplyPolicy.progressChatLine(withSkill, null)
        assertEquals("⏳ Health padho ho gaya", chatLine)
    }

    @Test
    fun `progress line without skill is unchanged`() {
        val plain = ExecutorProgress(
            commandId = "c", stepIndex = 1, stepTotal = 0,
            stepLabel = "Kaam", phase = "DONE"
        )
        assertEquals("Kaam ho gaya", TalkerReplyPolicy.progressLine(plain, null))
        assertEquals("⏳ Kaam ho gaya", TalkerReplyPolicy.progressChatLine(plain, null))
    }

    // ---- F4: prompt line names the action ----

    @Test
    fun `prompt line names the planner action for a mapped skill`() {
        val health = InstalledSkill(
            id = "cat-health-connect", name = "Health Connect",
            trigger = "health padho", description = "Read health data",
            instructions = "Read steps and sleep.", allowedTools = listOf("HEALTH_READ"),
            gate = "none"
        )
        val line = SkillsClient.promptLineForSkill(health)
        assertTrue(line.contains("Action: HEALTH_READ (use this planner action for this skill)."))
    }

    @Test
    fun `prompt line has no action for an unmapped skill`() {
        val store = InstalledSkill(
            id = "cat-flipify-store", name = "Flipify Store",
            trigger = "dukaan", description = "Store help",
            instructions = "", allowedTools = emptyList(), gate = "none"
        )
        val line = SkillsClient.promptLineForSkill(store)
        assertFalse(line.contains("Action:"))
    }

    // 1.36.16 (D1/S3-2): a stepped skill with no dedicated action
    // gets the generic executor in its prompt line.
    @Test
    fun `prompt line names EXECUTE_SKILL for a stepped skill without a dedicated action`() {
        val cookies = InstalledSkill(
            id = "cat-browser-cookies", name = "Browser Cookies",
            trigger = "cookies", description = "Manage browser cookies",
            instructions = "Read and manage cookies.",
            allowedTools = listOf("browser-cookies-read"),
            gate = "none",
            steps = listOf("follow-skill-instructions")
        )
        val line = SkillsClient.promptLineForSkill(cookies)
        assertTrue(line.contains("Action: EXECUTE_SKILL"))
        assertTrue(line.contains("skillId \"cat-browser-cookies\""))
    }

    @Test
    fun `prompt line names EXECUTE_SKILL for an instructions-only skill`() {
        val briefing = InstalledSkill(
            id = "cat-morning-briefing", name = "Morning Briefing",
            trigger = "briefing", description = "Morning briefing",
            instructions = "Summarise the morning.",
            allowedTools = emptyList(), gate = "none"
        )
        val line = SkillsClient.promptLineForSkill(briefing)
        assertTrue(line.contains("Action: EXECUTE_SKILL"))
    }

    // ---- F3: auto-resume policy ----

    private val now = 1_700_000_000_000L
    private val hour = 60L * 60L * 1000L

    @Test
    fun `running recent task auto-resumes`() {
        assertTrue(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "site kholo",
                updatedAtMs = now - hour, nowMs = now
            )
        )
    }

    @Test
    fun `queued recent task auto-resumes`() {
        assertTrue(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "QUEUED", discarded = false, goal = "site kholo",
                updatedAtMs = now - hour, nowMs = now
            )
        )
    }

    @Test
    fun `parked task never auto-resumes (needs the user)`() {
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "PARKED", discarded = false, goal = "site kholo",
                updatedAtMs = now - hour, nowMs = now
            )
        )
    }

    @Test
    fun `done and failed never auto-resume`() {
        for (status in listOf("DONE", "FAILED")) {
            assertFalse(
                BrowserTaskAutoResumePolicy.shouldAutoResume(
                    status = status, discarded = false, goal = "site kholo",
                    updatedAtMs = now - hour, nowMs = now
                )
            )
        }
    }

    @Test
    fun `discarded task never auto-resumes`() {
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = true, goal = "site kholo",
                updatedAtMs = now - hour, nowMs = now
            )
        )
    }

    @Test
    fun `blank goal never auto-resumes`() {
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "   ",
                updatedAtMs = now - hour, nowMs = now
            )
        )
    }

    @Test
    fun `stale task older than 24h never auto-resumes`() {
        val maxAge = BrowserTaskAutoResumePolicy.AUTO_RESUME_MAX_AGE_MS
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "site kholo",
                updatedAtMs = now - maxAge - 1L, nowMs = now
            )
        )
        // Exactly at the bound still resumes.
        assertTrue(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "site kholo",
                updatedAtMs = now - maxAge, nowMs = now
            )
        )
    }

    @Test
    fun `missing or future updatedAt never auto-resumes`() {
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "site kholo",
                updatedAtMs = 0L, nowMs = now
            )
        )
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "site kholo",
                updatedAtMs = now + hour, nowMs = now
            )
        )
    }
}
