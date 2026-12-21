package com.jarvis.autonomous.agent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.8 pure faisla + source-pin saboot. */
class Cycle248Test {

    private fun src(path: String): String {
        val roots = listOf(
            File("app/src/main/java/com/jarvis/autonomous"),
            File("src/main/java/com/jarvis/autonomous"))
        val f = roots.map { File(it, path) }
            .firstOrNull { it.exists() }
        return f?.readText().orEmpty()
    }

    private fun wake(
        live: Boolean = false, engine: Boolean = false,
        loop: Boolean = false, wake: Boolean = false,
        one: Boolean = false, tts: Boolean = false,
        grace: Long = 0L
    ) = Cycle248Policy.wakeLockChahiye248(
        live, engine, loop, wake, one, tts, grace)

    @Test fun wakeSignalPooraGrace() {
        assertFalse(wake())
        assertTrue(wake(live = true))
        assertTrue(wake(engine = true))
        assertTrue(wake(loop = true))
        // 2.4.7 me gayab signal ab asal
        assertTrue(wake(wake = true))
        assertTrue(wake(one = true))
        assertTrue(wake(tts = true))
        assertTrue(wake(grace = 1L))
        assertEquals(120_000L,
            Cycle248Policy.graceBacha248(1_000L, 1_000L))
        assertEquals(0L,
            Cycle248Policy.graceBacha248(1_000L, 200_000L))
        assertEquals(0L, Cycle248Policy.graceBacha248(0L, 5L))
        val svc = src("service/JarvisForegroundService.kt")
        assertTrue(svc.contains("isWakeActive()"))
        assertTrue(svc.contains("isOneShotActive()"))
        assertTrue(svc.contains("isSpeaking"))
        assertTrue(svc.contains("refreshWakeLock248()"))
        // onCreate bina-shart acquire gaya: acquire caller
        // sirf refresh/renewal/stall me (3 jagah)
        assertEquals(3,
            svc.split("acquirePartialWakeLock()").size - 2)
    }

    @Test fun bootDeadlineNaam() {
        // sync 3s khaya to bacha 5.5s
        assertEquals(5_500L,
            Cycle248Policy.bootBachaMs248(0L, 3_000L))
        assertEquals(0L,
            Cycle248Policy.bootBachaMs248(0L, 99_000L))
        assertEquals("BOOT_248_TIMEOUT_SHIZUKU",
            Cycle248Policy.bootDiagnosticNaam248(
                Cycle248Policy.BootNatija248.TIMEOUT,
                "SHIZUKU"))
        assertEquals("BOOT_248_FAIL_WATCHDOG",
            Cycle248Policy.bootDiagnosticNaam248(
                Cycle248Policy.BootNatija248.FAIL,
                "WATCHDOG"))
        val wajah = Cycle248Policy.bootWajah248(
            IllegalStateException("x".repeat(500) + "\nboom"))
        assertTrue(wajah.length <= 165)
        assertFalse(wajah.contains("\n"))
        val boot = src("service/BootCompletedReceiver.kt")
        assertTrue(boot.contains("val shuruMs248"))
        assertTrue(boot.contains("bootBachaMs248("))
        assertTrue(boot.contains("ExecutionException"))
        assertFalse(boot.contains("BOOT_247_TIMEOUT"))
    }

    @Test fun sellingErrCap() {
        val lambi = "detail ".repeat(100) + "\n\u0001raw"
        val line = Cycle248Policy.sellingErrLine248(lambi)
        assertTrue(line.contains("paisa mat bhejo"))
        assertTrue(line.contains("…"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("\u0001"))
        // cap 180 + aas-paas ki line
        assertTrue(line.length < 320)
        assertTrue(Cycle248Policy.sellingErrLine248(null)
            .contains("wajah server se nahi mili"))
        assertTrue(src("ui/LicenceScreen.kt")
            .contains("sellingErrLine248("))
    }

    @Test fun gestureBandFailClosed() {
        fun band(
            pre: String? = "game", fresh: String? = "game",
            preL: String? = null, freshL: String? = null,
            beech: Boolean = false, approval: Boolean = false
        ) = Cycle248Policy.gestureBand248(
            pre, fresh, preL, freshL, beech, approval)
        assertFalse(band())
        // snap-null dono taraf band
        assertTrue(band(pre = null))
        assertTrue(band(fresh = null))
        assertTrue(band(fresh = "unknown"))
        assertTrue(band(fresh = "bank"))
        // naya sensitive bina approval band
        assertTrue(band(freshL = "Pay Now"))
        // wahi sensitive + approval = chale
        assertFalse(band(
            preL = "Pay Now", freshL = "Pay Now",
            approval = true))
        // approval ke baad NAYA sensitive = band
        assertTrue(band(
            preL = "Pay Now", freshL = "Delete account",
            approval = true))
        // beech-point sensitive band
        assertTrue(band(beech = true))
        val engine = src("agent/JarvisAgentEngine.kt")
        assertTrue(engine.contains("gestureBand248("))
        assertTrue(engine.contains("joyBand248"))
        assertTrue(engine.contains("gestureEkBaar248 = true"))
    }

    @Test fun sensitiveEkSach() {
        assertTrue(Cycle248Policy
            .sensitiveLabel248("Pay Now"))
        assertTrue(Cycle248Policy
            .sensitiveLabel248("btn_pay_now"))
        assertTrue(Cycle248Policy
            .sensitiveLabel248("Delete"))
        assertTrue(Cycle248Policy
            .sensitiveLabel248("upi pin dalo"))
        // aam game label band nahi
        assertFalse(Cycle248Policy
            .sensitiveLabel248("Play"))
        assertFalse(Cycle248Policy
            .sensitiveLabel248("Level 5"))
        // "display" me "pay" galat pakad nahi
        assertFalse(Cycle248Policy
            .sensitiveLabel248("Display settings"))
        val a11y = src(
            "service/JarvisAccessibilityService.kt")
        assertTrue(a11y.contains("sensitiveLabel248("))
        assertTrue(a11y.contains("sensitiveHit248"))
        assertFalse(a11y.contains("sensitiveKeywords"))
        assertTrue(src("agent/LiveHaathPolicy.kt")
            .contains("sensitiveLabel248(label)"))
    }

    @Test fun callerDeadDeleteJodPin() {
        val engine = src("agent/JarvisAgentEngine.kt")
        // DELETE naam main me 0 (kuch naam)
        for (naam in listOf(
            "isAgentModeCommand", "stopDropNote246")) {
            assertFalse(engine.contains(naam))
        }
        assertFalse(src("browser/VirtualDisplayProbe.kt")
            .contains("jarvis-spike"))
        assertTrue(src("browser/VirtualDisplayProbe.kt")
            .contains("jarvis-probe"))
        // JOD asal caller
        assertTrue(src("ui/BrowserScreen.kt")
            .contains("restoreTabsFromStore(context)"))
        assertTrue(engine.contains("stopWatch()"))
        assertTrue(engine.contains("hasCheckpointedTask()"))
        val svc = src("service/JarvisForegroundService.kt")
        assertTrue(svc.contains("sendAudioStreamEnd()"))
        assertTrue(svc.contains("JarvisStore.saveNow()"))
        assertTrue(src("shell/WatchdogBootstrap.kt")
            .contains("verifyWatchdogGrant()"))
        // Swara duplicate gaya
        val main = src("ui/MainActivity.kt")
        assertEquals(1,
            main.split("setSwaraEnabled(").size - 1)
        val settings = src("ui/AiBrainSettingsScreen.kt")
        assertEquals(1,
            settings.split("prefs.swaraEnabled =").size - 1)
        // Engine E1: helper asal caller bahut saare
        assertTrue(engine.split("postChatLine(line)")
            .size - 1 > 150)
        assertTrue(engine.contains("fun postChatLine("))
        assertFalse(engine.contains("postAutomationChat"))
    }
}
