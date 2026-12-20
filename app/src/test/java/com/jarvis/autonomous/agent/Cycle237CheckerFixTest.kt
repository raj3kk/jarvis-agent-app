package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.EkStrip236
import com.jarvis.autonomous.data.MemoryMap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.3.7 checker FAIL fix saboot: B1 public-chat tool
 * injection, B2 guest fail-open, B3 paisa fail-open +
 * MAJOR M1-M9 ke pure/source saboot. Phone proof alag —
 * delivered != phone-verified.
 */
class Cycle237CheckerFixTest {

    private fun main(name: String): String {
        val rel = "src/main/java/com/jarvis/autonomous/$name"
        val file = listOf(File(rel), File("app/$rel"),
            File("../app/$rel")).firstOrNull { it.isFile }
            ?: error("source not found: $rel")
        return file.readText(Charsets.UTF_8)
    }

    @Test fun b1ViewerTextToolSessionMeKabhiNahi() {
        // Viewer hukm tool-wale Live session tak ja hi nahi
        // sakta: bridge/injector code me hai hi nahi, chat
        // jawab LLM+Swara (tool-bina) rasta hai. Tool call 0
        // isiliye pakka — rasta hi band hai, prompt gate nahi.
        val coord = main("live/LiveChatCoordinator.kt")
        val fgs = main("service/JarvisForegroundService.kt")
        assertFalse(coord.contains("LiveChatGeminiBridge"))
        assertFalse(fgs.contains("LiveChatGeminiBridge"))
        assertFalse(coord.contains("injector"))
        assertTrue(coord.contains("boloFallback"))
        assertTrue(coord.contains("LlmClient"))
    }

    @Test fun b2GuestFailClosedTeenoJagah() {
        val browser = main("ui/BrowserScreen.kt")
        // Hidden guest + saved guest + crash guest: profile
        // fail par null, caller rukta hai.
        assertTrue(browser.contains("): DWebView? {"))
        assertTrue(browser.contains("created.destroy()"))
        assertTrue(browser.split("?: return null").size >= 4)
        assertTrue(browser.contains("?: return false"))
        // JobEngine external default jar par guest job fail.
        // 2.4.3 L2 fail-closed aur sakht: jaanch throw =
        // null par bahariTabChale false -> JobFailed
        // jaanchFailSachLine; asalTabProfile null par bhi
        // throw, phir hi guest takraav shart. Purana
        // tabProfile seedha guest se nahi takrata.
        val job = main("browser/JarvisJobEngine.kt")
        assertTrue(job.contains(
            "jobProfile == EkStrip236.GUEST_PROFILE &&"))
        // 2.4.4 P16: takraav faisla BahariTab244 pure
        // helper me — asal==job ya login/default hi chale,
        // jaanch-fail null band, har kadam dobara jaanch.
        assertTrue(job.contains(
            "BahariTab244.chale(jobProfile, asalTabProfile)"))
        assertTrue(job.contains("return asal == jobProfile ||"))
        assertTrue(job.contains(
            "val asal = asalTabProfile ?: return false"))
        assertTrue(job.contains("bahariTabChale(tabProfile)"))
        assertTrue(job.contains("jaanchFailSachLine"))
        assertTrue(job.contains("val asalTabProfile = tabProfile"))
        // OwnLane wala kayam.
        val own = main("agent/OwnLaneEngine.kt")
        assertTrue(own.contains("OWN_LANE_PROFILE_FAIL"))
        // Sach line: guest kaam roka, ek-jar bharosa nahi.
        assertTrue(EkStrip236.profileFailSachLine(
            "guest", "default", false).contains("roka gaya"))
    }

    @Test fun b3SnapshotNullSensitiveFailClosed() {
        // Snapshot na mile = sensitive, tap dispatch nahi.
        assertTrue(GameLoopRunner237.sensitiveHai(
            null, listOf(100 to 100)))
        assertTrue(GameLoopRunner237.sensitiveHai(
            null, emptyList()))
        // Video: snap null par frame hi nahi banta.
        val pump = main("voice/VideoPump237.kt")
        assertTrue(pump.contains("?: return@runCatching null"))
        assertFalse(pump.contains("snap?.hasSensitivePaymentPrompt"))
    }

    @Test fun m1CaptureSessionRateKeBaadHi() {
        val pump = main("voice/VideoPump237.kt")
        val sessionIdx = pump.indexOf("sessionProvider()")
        val captureIdx = pump.indexOf("captureFrame(")
        assertTrue(sessionIdx in 0 until captureIdx)
        assertTrue(pump.indexOf("now - lastCaptureMs") in 0 until captureIdx)
        assertTrue(pump.contains("capture nahi ho"))
    }

    @Test fun m2PuranaPlanBlockedNahi() {
        // Wahi goal + run ke baad bana plan hi is run ka hai.
        assertTrue(BlockedRun237.planIsRunKaHai(
            "kaam karo", 2_000L, "kaam karo", 1_000L))
        assertFalse(BlockedRun237.planIsRunKaHai(
            "purana kaam", 2_000L, "kaam karo", 1_000L))
        assertFalse(BlockedRun237.planIsRunKaHai(
            "kaam karo", 500L, "kaam karo", 1_000L))
        assertFalse(BlockedRun237.planIsRunKaHai(
            "kaam karo", 2_000L, "", 1_000L))
        // pin shabd se, shopping me nahi; aapko chauda nahi.
        assertFalse(BlockedRun237.isUserAction(
            "shopping page khul gaya"))
        assertTrue(BlockedRun237.isUserAction("pin daalna hai"))
        assertFalse(BlockedRun237.isUserAction(
            "aapko ye dekhna hai"))
    }

    @Test fun m3EkStripPauseAurFindGuard() {
        val browser = main("ui/BrowserScreen.kt")
        assertTrue(browser.contains("ctl.pauseAutomation"))
        assertTrue(browser.contains("StopSignal.requestStop()"))
        assertTrue(browser.contains("kuchChalRahaHai()"))
        assertTrue(browser.contains("currentJobInfo() != null"))
        assertFalse(browser.contains("showFindBar || control237"))
    }

    @Test fun m4FactDeleteAurForgetAll() {
        val a = MemoryMap.FactRecord(
            "chai pasand", MemoryMap.Source.USER_BOLA, 1L)
        val b = MemoryMap.FactRecord(
            "subah uthna", MemoryMap.Source.USER_BOLA, 2L)
        assertEquals(listOf(b), MemoryMap.binaFact(listOf(a, b), a))
        assertEquals(listOf(a, b),
            MemoryMap.binaFact(listOf(a, b), a.copy(text = "aur")))
        val ui = main("ui/MemoryUiScreen.kt")
        assertTrue(ui.contains(".deleteFact(fact)"))
        assertTrue(ui.contains("MemoryMap.clearAllFacts()"))
    }

    @Test fun m5UpkeepGateLock() {
        val upkeep = main("agent/EngineUpkeep237.kt")
        assertTrue(upkeep.split("synchronized(lock)").size >= 3)
    }

    @Test fun m6OwnLaneCrashWindow() {
        val own = main("agent/OwnLaneEngine.kt")
        assertTrue(own.contains("BrowserRecovery1910.WINDOW_MS"))
        assertTrue(own.contains("times.removeAll"))
    }

    @Test fun m7BroadcastGeneration() {
        val svc = main("live/LiveStreamService.kt")
        assertTrue(svc.contains("broadcastGeneration"))
        assertTrue(svc.contains("incrementAndGet()"))
        assertTrue(svc.contains("apnaSession"))
    }

    @Test fun m8FinallyApnaJobHiSaafKare() {
        assertTrue(main("voice/VideoPump237.kt").contains(
            "job === currentCoroutineContext()[Job]"))
        assertTrue(main("agent/GameLoopRunner237.kt").contains(
            "job === currentCoroutineContext()[Job]"))
    }

    @Test fun m9PopupChildNavigateGuard() {
        val own = main("agent/OwnLaneEngine.kt")
        assertTrue(own.contains("OWN_LANE_POPUP_NAV_ROKA"))
        assertTrue(own.split("EkStrip236.navigateDecision(")
            .size >= 3)
    }

    @Test fun minorGameLoopCaseAurMultiTap() = runBlocking {
        // "Done" capital par bhi loop ruke, act 0.
        var actCount = 0
        val loop = GameLoop(
            captureGray = { IntArray(64 * 36) { 7 } },
            decide = { "Done" },
            act = { actCount++; true },
            isStopped = { false },
        )
        assertTrue(loop.run().sach.contains("pura"))
        assertEquals(0, actCount)
        // Ek galat point = pura multi_tap null.
        assertNull(GameLoopPolicy.parseAction(
            "multi_tap 100,200;9999,200"))
        assertTrue(GameLoopPolicy.parseAction(
            "multi_tap 100,200;800,200")
            is GameLoopPolicy.GameAction.MultiTap)
    }
}
