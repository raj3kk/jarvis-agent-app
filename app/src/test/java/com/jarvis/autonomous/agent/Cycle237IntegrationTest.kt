package com.jarvis.autonomous.agent

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.3.7 coordinator integration: lane hook asal shared file
 * me lage hain — caller-dead phir na bane, ye wiring saboot
 * test bandha hai. Phone proof alag, delivered != verified.
 */
class Cycle237IntegrationTest {

    private fun readSource(relativePath: String): String {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("../app/$relativePath"),
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("source not found: $relativePath")
        return file.readText(Charsets.UTF_8)
    }

    private fun main(name: String): String = readSource(
        "src/main/java/com/jarvis/autonomous/$name")

    @Test fun gameLoopAsalCallerEngineMe() {
        val engine = main("agent/JarvisAgentEngine.kt")
        assertTrue(engine.contains("GameLoopRunner237.shuru("))
        assertTrue(engine.contains("gameDecide237(g, kadam)"))
        assertTrue(engine.contains("answerWithVision("))
        assertTrue(engine.contains("captureScreenshotBase64()"))
        // STOP har jagah: Live tool + cancelActiveTask kendra
        assertTrue(engine.split("GameLoopRunner237.bandKaro()")
            .size >= 3)
        val main = main("ui/MainActivity.kt")
        assertTrue(main.contains("GameLoopRunner237.bandKaro()"))
        val fgs = main("service/JarvisForegroundService.kt")
        assertTrue(fgs.contains("GameLoopRunner237"))
        assertTrue(fgs.contains(".bandKaro()"))
    }

    @Test fun gameDecideFormatParseHotaHai() {
        // decide prompt wale format runner parse kare
        assertTrue(GameLoopPolicy.parseAction("tap 500 600")
            is GameLoopPolicy.GameAction.Tap)
        assertTrue(GameLoopPolicy.parseAction("done")
            is GameLoopPolicy.GameAction.Done)
        assertTrue(GameLoopPolicy.parseAction("stuck")
            is GameLoopPolicy.GameAction.Stuck)
    }

    @Test fun videoConsentSwitchLiveScreenMe() {
        val live = main("ui/LiveScreen.kt")
        assertTrue(live.contains("VideoPump237.consentAurShuru("))
        assertTrue(live.contains("VideoPump237.consentWapas()"))
        assertTrue(live.contains("VideoPump237.PRIVACY_SACH"))
        assertTrue(live.contains("liveSessionProvider()"))
        val fgs = main("service/JarvisForegroundService.kt")
        assertTrue(fgs.contains("fun liveSessionProvider()"))
    }

    @Test fun chatViewerTextFgsToolSessionMeNahi() {
        // B1 checker-fix: FGS me chat injector hi nahi.
        val fgs = main("service/JarvisForegroundService.kt")
        assertTrue(!fgs.contains("LiveChatGeminiBridge"))
        assertTrue(!fgs.contains(".injector"))
    }

    @Test fun ekStripHookBrowserAurOwnLaneMe() {
        val browser = main("ui/BrowserScreen.kt")
        assertTrue(browser.contains(
            "EkStrip236.navigateDecision("))
        assertTrue(browser.contains("borrowedLaneWv ?: webViewHolder[0]"))
        assertTrue(browser.contains("EkStrip236.stripModel("))
        assertTrue(browser.contains("EkStrip236.crashRecovery("))
        assertTrue(browser.contains("EkStrip236.persistDecision("))
        assertTrue(browser.contains("EkStrip236.closeDecision("))
        assertTrue(browser.contains("EkStrip236.evictDecision("))
        assertTrue(browser.contains(
            "EkStrip236.profileFailSachLine("))
        assertTrue(browser.contains("JarvisCookieLogin.flushAll()"))
        val own = main("agent/OwnLaneEngine.kt")
        assertTrue(own.contains("EkStrip236.navigateDecision("))
        assertTrue(own.contains("EkStrip236.crashRecovery("))
        assertTrue(own.contains("JarvisCookieLogin.flushAll()"))
        assertTrue(own.contains("OWN_LANE_GUEST_PROFILE_FAIL"))
        assertTrue(own.contains("OWN_LANE_MODE_GALAT"))
        assertTrue(own.contains("onRenderProcessGone"))
    }

    @Test fun museHookEngineLlmApprovalMemoryMe() {
        val engine = main("agent/JarvisAgentEngine.kt")
        assertTrue(engine.contains(
            "BlockedRun237.outcomeAfterCommand("))
        assertTrue(engine.contains("EngineUpkeep237.runIfDue("))
        assertTrue(engine.contains("MemoryMap.recordFact("))
        val llm = main("agent/LlmClient.kt")
        assertTrue(llm.contains(
            "ToolRegistry.describeForPlanner(goal)"))
        val approval = main("ui/ApprovalCardView.kt")
        assertTrue(approval.contains(
            "EngineUpkeep237.recordGateDecision("))
        val memory = main("ui/MemoryUiScreen.kt")
        assertTrue(memory.contains("MemoryMap.loadFacts()"))
        assertTrue(memory.contains("MemoryMap.deleteFact("))
        assertTrue(memory.contains("MemoryMap.clearAllFacts()"))
    }
}
