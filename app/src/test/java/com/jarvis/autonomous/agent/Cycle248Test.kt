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

    private fun mainAll(): String {
        val roots = listOf(
            File("app/src/main/java/com/jarvis/autonomous"),
            File("src/main/java/com/jarvis/autonomous"))
        val root = roots.firstOrNull { it.exists() }
            ?: return ""
        return root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .joinToString("\n") { it.readText() }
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
        // Checker B-W1: kaam-shuru stamp+refresh asal
        // darwaze — speakWrapped, mic turn, wake command,
        // resume housekeeping (def + 4 caller).
        assertTrue(svc.contains("fun kaamShuruWake248()"))
        assertTrue(svc.split("kaamShuruWake248()").size - 1 >= 5)
        val speakBody = svc.substring(
            svc.indexOf("fun speakWrapped"),
            svc.indexOf("fun speakWrapped") + 400)
        assertTrue(speakBody.contains("kaamShuruWake248()"))
        // onStartCommand ant refresh + finish ant refresh
        assertTrue(svc.contains(
            "har command ke ant me wake faisla"))
        assertTrue(svc.contains("Checker B-W1 asal ant"))
        assertTrue(svc.contains(
            "mic init ke turant baad wake"))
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
        // Checker B-N1: ghula 8000ms naam gaya, asal
        // wajah, watchdog FAIL asal rasta (throw),
        // der-se-poora generation naam, isDone jaanch.
        assertFalse(boot.contains("8000"))
        assertFalse(boot.contains("RESTORE_TIMEOUT_MS"))
        assertTrue(boot.contains("throw e"))
        assertTrue(boot.contains("f.isDone"))
        assertTrue(boot.contains("bootDerSePooraNaam248("))
        assertTrue(boot.contains("generation248"))
        assertEquals("BOOT_248_DER_SE_POORA_WATCHDOG",
            Cycle248Policy.bootDerSePooraNaam248("WATCHDOG"))
        assertTrue(Cycle248Policy.bootDerHai248(0L, 9_000L))
        assertFalse(Cycle248Policy.bootDerHai248(0L, 8_000L))
    }

    @Test fun sellingErrCap() {
        val lambi = "detail ".repeat(100) + "\n\u0001raw"
        val line = Cycle248Policy.sellingErrLine248(lambi)
        assertTrue(line.contains("paisa mat bhejo"))
        assertTrue(line.contains("…"))
        assertFalse(line.contains("\n"))
        assertFalse(line.contains("\u0001"))
        // Checker D minor: cap exact — wajah hissa
        // kul 180 (… sahit), line usse bandhi.
        assertEquals(180,
            Cycle248Policy.saafCap248(
                "x".repeat(500), 180).length)
        assertTrue(Cycle248Policy.saafCap248(
            "x".repeat(500), 180).endsWith("…"))
        assertEquals(160,
            Cycle248Policy.saafCap248(
                "y".repeat(500), 160).length)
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
        // Checker C-M2/D: beech naya sensitive approval
        // ke baad bhi band; wahi beech identity chale;
        // beech identity bina (andhi pehchan) band.
        fun bandBeech(
            preB: String?, freshB: String?,
            approval: Boolean
        ) = Cycle248Policy.gestureBand248(
            "game", "game", null, null,
            beechSensitive = freshB != null,
            approvalMila = approval,
            preBeechLabel = preB, freshBeechLabel = freshB)
        assertTrue(bandBeech(null, "pay|prompt=0", true))
        assertTrue(bandBeech(
            "delete|prompt=0", "pay|prompt=0", true))
        assertFalse(bandBeech(
            "pay|prompt=0", "pay|prompt=0", true))
        assertTrue(bandBeech(
            "pay|prompt=0", "pay|prompt=0", false))
        assertTrue(Cycle248Policy.gestureBand248(
            "game", "game", null, null,
            beechSensitive = true, approvalMila = true))
        // Checker C-M3 identity: label wahi + naya
        // prompt = alag identity = approval par band;
        // prompt wahi + naya label bhi band; dono wahi
        // + approval = chale; sensitive nahi = null.
        val preLabel = Cycle248Policy.gestureIdentity248(
            "Pay Now", false)
        val freshPrompt = Cycle248Policy
            .gestureIdentity248("Pay Now", true)
        assertTrue(preLabel != freshPrompt)
        assertTrue(band(
            preL = preLabel, freshL = freshPrompt,
            approval = true))
        assertTrue(band(
            preL = Cycle248Policy.gestureIdentity248(
                "Pay Now", true),
            freshL = Cycle248Policy.gestureIdentity248(
                "Delete account", true),
            approval = true))
        assertFalse(band(
            preL = freshPrompt, freshL = freshPrompt,
            approval = true))
        assertEquals(null, Cycle248Policy
            .gestureIdentity248("Play Level", false))
        // Multi identity: ek point naya sensitive =
        // poori identity badli = approval par band.
        assertTrue(band(
            preL = Cycle248Policy.gestureIdentity248(
                "Play Pay Now", false),
            freshL = Cycle248Policy.gestureIdentity248(
                "Play Delete account", false),
            approval = true))
        // Checker C-M2 sample: beech point asal
        // interpolation, endpoints sahit, max 9.
        val sample = GesturePlanPolicy.segmentSample248(
            0, 0, 800, 400)
        assertEquals(9, sample.size)
        assertEquals(0 to 0, sample.first())
        assertEquals(800 to 400, sample.last())
        assertTrue(sample.contains(400 to 200))
        assertEquals(1, GesturePlanPolicy
            .segmentSample248(5, 5, 5, 5).size)
        val strokeSample = GesturePlanPolicy
            .strokeSample248(listOf(0 to 0, 800 to 0, 800 to 800))
        assertTrue(strokeSample.contains(400 to 0))
        assertTrue(strokeSample.contains(800 to 400))
        val engine = src("agent/JarvisAgentEngine.kt")
        // Checker C-M1: fabricated approval gaya, asal
        // param + SWIPE validate + sample caller.
        assertFalse(engine.contains(
            "approvalMila = preSnapshot"))
        assertFalse(engine.contains("sensitive-prompt"))
        assertTrue(engine.contains("gestureApproval248"))
        assertTrue(engine.contains("gesturePrePackage248"))
        assertTrue(engine.contains("segmentSample248("))
        assertTrue(src("agent/ActionExecutor.kt")
            .contains("segmentSample248("))
        assertTrue(engine.contains("gestureBand248("))
        assertTrue(engine.contains("joyBand248"))
        assertTrue(engine.contains("gestureEkBaar248 = true"))
        // Re-gate M1: SWIPE haan exact coords se bandhi,
        // generic "SWIPE:" key reuse nahi.
        assertTrue(engine.contains(
            "d.action == \"JOYSTICK\" || d.action == \"SWIPE\""))
        assertTrue(engine.contains(
            "\${d.action}:\${d.x},\${d.y}->\${d.endX},\${d.endY}"))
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
        // Checker A/D minor: DELETE 25 naam poore main
        // me word-grep 0 (sirf 2 naam/Engine nahi).
        val allMain = mainAll()
        assertTrue(allMain.isNotEmpty())
        for (naam in listOf(
            "isAgentModeCommand", "resultFiles",
            "chatWithFilesSimple", "commandSimple",
            "brainDecide", "brainFileChat", "brainCode",
            "silentDenyChromeClient", "probeAndLog",
            "updateCaptchaAssist", "findFuzzyRoutine",
            "checkerVerdictTyped", "recordLatency",
            "openUrlOrDeepLink", "hideGhera",
            "writeStream", "dumpUiTreeText",
            "dumpUiNodeCount", "boundsForText",
            "captureTabVision", "browseSearch",
            "stopDropNote246", "fuzzyBest",
            "wakeLockChahiye247", "runWithTimeout246")) {
            assertFalse(naam, Regex(
                "\\b" + naam + "\\b")
                .containsMatchIn(allMain))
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
        // Checker A-MAJOR1 jagah-aware pin: dono call
        // stopLiveInternal shareer me liveSession stop
        // se PEHLE, onTurnComplete me bilkul nahi.
        val turnBody = svc.substring(
            svc.indexOf("override fun onTurnComplete() {"),
            svc.indexOf("private fun flushLiveTranscript()"))
        assertFalse(turnBody.contains("sendAudioStreamEnd()"))
        assertFalse(turnBody.contains("stopLiveWatch248()"))
        val stopBody = svc.substring(
            svc.indexOf("private fun stopLiveInternal("),
            svc.indexOf("private fun createLiveRecord()"))
        assertTrue(stopBody.contains("sendAudioStreamEnd()"))
        assertTrue(stopBody.contains("stopLiveWatch248()"))
        assertTrue(stopBody.indexOf("sendAudioStreamEnd()") <
            stopBody.indexOf("liveSession?.stop()"))
        assertTrue(stopBody.indexOf("stopLiveWatch248()") <
            stopBody.indexOf("liveSession?.stop()"))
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
