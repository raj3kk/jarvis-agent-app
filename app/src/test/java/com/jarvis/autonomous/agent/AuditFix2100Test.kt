package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.BrowserAgentPolicy
import com.jarvis.autonomous.browser.BrowserStepConfirm2100
import com.jarvis.autonomous.browser.PopupPolicy2100
import com.jarvis.autonomous.data.ProjectBundle2100
import com.jarvis.autonomous.data.ProjectQuality1980
import com.jarvis.autonomous.data.WebsitePlan2010
import com.jarvis.autonomous.ui.APP_SECTION_GROUPS
import com.jarvis.autonomous.ui.APP_SECTIONS
import com.jarvis.autonomous.ui.UiContracts
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.1.0 pura audit fix — F-01/02/07/08/10/14/15/16/18/21/22/23/26/27. */
class AuditFix2100Test {

    @Test fun drawerHarSectionKhule28Samet() {
        val grouped = APP_SECTION_GROUPS.flatMap { it.second }
        assertEquals(APP_SECTIONS.map { it.index }.toSet(), grouped.toSet())
        assertEquals(grouped.size, grouped.distinct().size)
        assertTrue(28 in grouped)
    }

    @Test fun uiContracts0Se29() {
        // 2.3.9: tab 30 Brain Test gaya, AI Brain (2) me mila.
        assertEquals((0..29).toList() + 31, UiContracts.tabIds())
        assertTrue(UiContracts.validate().isEmpty())
        assertEquals("Subagent Team", UiContracts.contractFor(28)?.tabName)
        assertEquals(null, UiContracts.contractFor(30))
        assertTrue(UiContracts.agentActions(2)
            .any { it.name == "brainTestSend" })
    }

    @Test fun queueNestedDeadlockNahi() = runBlocking {
        val out = withTimeout(3000) {
            BrainWorkQueue.enqueue("bahar") {
                BrainWorkQueue.enqueue("andar") { 42 }
            }
        }
        assertEquals(42, out)
    }

    @Test fun catchStatusShabdWalaAsalJawab() {
        assertTrue(BrainCatchPolicy.catchable("Ruko, train 5 baje aayegi bhai."))
        assertTrue(BrainCatchPolicy.catchable("Kal subah 9 baje."))
        assertTrue(BrainCatchPolicy.catchable("Haan bhai, ho gaya hai."))
        assertFalse(BrainCatchPolicy.catchable("Ruko, soch raha hoon…"))
        assertFalse(BrainCatchPolicy.catchable("Loading…"))
        assertFalse(BrainCatchPolicy.catchable(""))
    }

    @Test fun qualityCommentApostropheRegexJhoothaFailNahi() {
        assertTrue(ProjectQuality1980.balanced(
            "// don't do (this\nfunction f(){ return 'x'; }"))
        assertTrue(ProjectQuality1980.balanced(
            "/* it's (fine) */ var r=/a(b)c/; if(r.test(s)){g();}"))
        assertFalse(ProjectQuality1980.balanced("function f(){ if(x){ }"))
    }

    @Test fun planFirstPhraseSeemaBadi() {
        assertTrue(WebsitePlan2010.isWebsiteBuildRequest("portfolio page banao mere liye"))
        assertTrue(WebsitePlan2010.isWebsiteBuildRequest("ek calculator app banao"))
        assertTrue(WebsitePlan2010.isWebsiteBuildRequest("chai store ki website banao"))
        assertFalse(WebsitePlan2010.isWebsiteBuildRequest("is button ka rang badal do"))
        assertFalse(WebsitePlan2010.isWebsiteBuildRequest("website kaise banti hai?"))
    }

    @Test fun repairSirfFinalParIntermediateMissingParNahi() {
        assertFalse(ProjectBundle2100.shouldRepair(
            isCompleted = false, missing = listOf("menu.html"),
            empty = emptyList(), invalid = listOf("menu.html link missing")))
        assertTrue(ProjectBundle2100.shouldRepair(
            isCompleted = true, missing = listOf("menu.html"),
            empty = emptyList(), invalid = emptyList()))
        assertTrue(ProjectBundle2100.shouldRepair(
            isCompleted = false, missing = emptyList(),
            empty = listOf("script.js"), invalid = emptyList()))
        assertFalse(ProjectBundle2100.shouldRepair(
            isCompleted = true, missing = emptyList(),
            empty = emptyList(), invalid = emptyList()))
    }

    @Test fun bundleParseContinuationPatchSqlManifest() {
        val raw = """
            Samajh gaya.
            ===FILE: index.html===
            <h1>Chai</h1>
            ===FILE: backend/schema.sql===
            CREATE TABLE orders (id INTEGER PRIMARY KEY);
            ===END===
        """.trimIndent()
        val b = ProjectBundle2100.parse(raw)
        assertEquals(setOf("index.html", "backend/schema.sql"), b.files.keys)
        assertTrue(b.complete)
        assertFalse(ProjectBundle2100.needsContinuation(b))
        val kata = ProjectBundle2100.parse("===FILE: index.html===\n<h1>adha")
        assertTrue(ProjectBundle2100.needsContinuation(kata))
        assertTrue(ProjectBundle2100.continuationPrompt(kata).contains("aage"))
        // Path traversal bundle se bahar nahi.
        val bura = ProjectBundle2100.parse(
            "===FILE: ../secret.txt===\nx\n===FILE: .env===\nKEY=1\n===END===")
        assertTrue(bura.files.isEmpty())
        assertTrue(bura.rejected.isNotEmpty())
        // Patch exact-match.
        val patched = ProjectBundle2100.applyPatch(
            "rang: red;\nsize: 10;", "rang: red;", "rang: blue;")
        assertEquals("rang: blue;\nsize: 10;", patched)
        assertNull(ProjectBundle2100.applyPatch("a", "nahi hai", "b"))
        // SQL gate.
        assertTrue(ProjectBundle2100.sqlIssues(
            "CREATE TABLE t (id INTEGER);").isEmpty())
        assertTrue(ProjectBundle2100.sqlIssues(
            "DROP TABLE users;").isNotEmpty())
        // Manifest / type.
        assertEquals("website", ProjectBundle2100.detectType(b.files.keys))
        assertTrue(ProjectBundle2100.manifestJson("chai", b.files.keys)
            .contains("\"type\":\"website\""))
        // Prompt me bundle dhacha + context-pack.
        val p = ProjectBundle2100.bundlePrompt(
            "chai website", mapOf("index.html" to "<h1>purana</h1>"))
        assertTrue(p.contains("===FILE:"))
        assertTrue(p.contains("purana"))
        assertTrue(p.contains("===END==="))
    }

    @Test fun browserFormBhashaSelectCheckScroll() {
        val sel = BrowserAgentPolicy.parseStep(
            """{"action":"select","selector":"#city","value":"Patna"}""")
        assertNotNull(sel)
        assertEquals("select", BrowserAgentPolicy.stepToJobJson(sel!!)
            ?.optString("action"))
        val chk = BrowserAgentPolicy.parseStep(
            """{"action":"check","selector":"#agree","checked":true}""")
        assertNotNull(chk)
        assertEquals("check", BrowserAgentPolicy.stepToJobJson(chk!!)
            ?.optString("action"))
        val scr = BrowserAgentPolicy.parseStep(
            """{"action":"scroll","to":"bottom"}""")
        assertNotNull(scr)
        val clk = BrowserAgentPolicy.parseStep(
            """{"action":"click_selector","selector":".next"}""")
        assertNotNull(clk)
        assertNull(BrowserAgentPolicy.parseStep(
            """{"action":"select","selector":"#city"}"""))
    }

    @Test fun popupSamajhKeBand() {
        // Surakshit submit confirm = Yes, andha No nahi.
        assertEquals(PopupPolicy2100.Decision.CONFIRM,
            PopupPolicy2100.decideConfirm("Form submit karun?").decision)
        // Khatarnak = No + user se pucho.
        val del = PopupPolicy2100.decideConfirm("Delete kar dun? Pakka?")
        assertEquals(PopupPolicy2100.Decision.CANCEL_ASK, del.decision)
        assertEquals(PopupPolicy2100.Decision.CANCEL_ASK,
            PopupPolicy2100.decideConfirm("Payment confirm karein?").decision)
        // Alert padh ke log line bane, gum na ho.
        val alert = PopupPolicy2100.decideAlert("Form me galti hai: naam khaali")
        assertTrue(alert.logLine.contains("naam khaali"))
        // Cookie modal: Reject pehle.
        assertEquals("reject", PopupPolicy2100.modalChoice(
            listOf("Accept all", "Reject all", "Close")))
        assertEquals("close", PopupPolicy2100.modalChoice(
            listOf("Subscribe", "Close")))
        assertTrue(PopupPolicy2100.dismissModalJs().contains("reject"))
    }

    @Test fun stepConfirmModeAurScreenshotAsk() {
        assertTrue(BrowserStepConfirm2100.confirmModeFor(
            "form bharo, har step pehle puche", prefOn = false))
        assertTrue(BrowserStepConfirm2100.confirmModeFor(
            "form bharo", prefOn = true))
        assertFalse(BrowserStepConfirm2100.confirmModeFor(
            "form bharo", prefOn = false))
        assertTrue(BrowserStepConfirm2100.isAllowAll("sab allow karo"))
        assertTrue(BrowserStepConfirm2100.isYes("haan karo"))
        assertFalse(BrowserStepConfirm2100.isYes("nahi mat karo"))
        val line = BrowserStepConfirm2100.askLine(
            goal = "scholarship form", stepDesc = "Naam bharunga",
            pageTitle = "NSP Form", url = "https://example.gov.in/form",
            hasScreenshot = true)
        assertTrue(line.contains("ye kar raha hun"))
        assertTrue(line.contains("yahan ab kya karun"))
        assertTrue(line.contains("screenshot"))
    }

    @Test fun captchaSilentAutoSolveKabhiNahi() {
        // Boundary: bina opt-in kabhi solve nahi; agent hamesha park.
        assertFalse(PopupPolicy2100.captchaAutoSolveAllowed(
            optIn = false, silent = true))
        assertFalse(PopupPolicy2100.captchaAutoSolveAllowed(
            optIn = true, silent = true))
    }

    @Test fun pendingNeedScreenshotInfoSath() {
        val need = PendingBrowserNeed(
            "t1", "form", "tab1", "https://x.in", "sawal?",
            pageTitle = "Form Page", pageInfo = "Naam wala khana",
            hasScreenshot = true)
        val back = PendingBrowserNeedStore.fromJson(
            PendingBrowserNeedStore.toJson(need))
        assertEquals("Form Page", back?.pageTitle)
        assertTrue(back?.hasScreenshot == true)
    }
}
