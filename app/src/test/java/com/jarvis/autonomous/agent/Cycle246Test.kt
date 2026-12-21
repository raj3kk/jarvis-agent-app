package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.GmailDriveActivity
import com.jarvis.autonomous.data.SellingPolicy2000
import com.jarvis.autonomous.service.Boot245
import java.io.File
import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.6 pure faisla + source-pin saboot. */
class Cycle246Test {

    private fun src(path: String): String {
        val roots = listOf(
            File("app/src/main/java/com/jarvis/autonomous"),
            File("src/main/java/com/jarvis/autonomous"))
        val f = roots.map { File(it, path) }
            .firstOrNull { it.exists() }
        return f?.readText().orEmpty()
    }

    @Test fun sellingPooraGate() {
        fun ready(vpa: Boolean, act: String, launch: String) =
            GmailDriveActivity.BillingReady(
                vpa, act, launch, "", emptyList())
        assertTrue(SellingPolicy2000.paymentLine246(null)
            .contains("confirm"))
        assertTrue(SellingPolicy2000.paymentLine246(
            ready(true, "ready", "OPEN")).contains("UTR"))
        val gated = SellingPolicy2000.paymentLine246(
            ready(true, "gated", "GATED"))
        assertTrue(gated.contains("gated"))
        assertFalse(gated.contains("UTR submit"))
        // launch khaali = fail-closed, UTR vaada nahi
        assertFalse(SellingPolicy2000.paymentLine246(
            ready(true, "ready", "")).contains("UTR submit"))
        assertTrue(SellingPolicy2000.paymentLine246(
            ready(false, "ready", "OPEN"))
            .contains("mat bhejo"))
        // missing field = Err, false jhooth nahi (source pin)
        assertTrue(src("data/GoogleClient.kt")
            .contains("vpa_configured gayab"))
        assertTrue(src("ui/LicenceScreen.kt")
            .contains("paymentLine246("))
    }

    @Test fun canvasFreshSensitiveBand() {
        fun f(freshSensitive: Boolean?, pkg: String = "game") =
            LiveHaathPolicy.canvasTapFaisla246(
                gameMode = true, elementsEmpty = true,
                inBounds = true, snapshotPackage = pkg,
                freshPackage = pkg, freshElementsEmpty = true,
                freshSensitive = freshSensitive)
        assertTrue(f(false))
        assertFalse(f(true))
        assertFalse(f(null))
        assertFalse(f(false, "unknown"))
        val engine = src("agent/JarvisAgentEngine.kt")
        assertTrue(engine.contains("canvasTapFaisla246("))
        assertTrue(engine.contains("freshSensitive246"))
    }

    @Test fun bootBlockingTimeoutAsal() {
        val latch = CountDownLatch(1)
        val t0 = System.currentTimeMillis()
        val r = Boot245.runWithTimeout246(300L) {
            latch.await(); "kabhi nahi"
        }
        val kul = System.currentTimeMillis() - t0
        assertNull(r)
        assertTrue("kul=${kul}ms", kul < 2_000L)
        latch.countDown()
        assertEquals("ok",
            Boot245.runWithTimeout246(2_000L) { "ok" })
        assertTrue(src("service/BootCompletedReceiver.kt")
            .contains("runWithTimeout246("))
        assertTrue(Boot245.restoreSachLine(null)
            .contains("guarantee nahi"))
    }

    @Test fun epochDropRetryBand() {
        assertFalse(RootFix235.shouldRetrySpeak246(
            terminal = true, alreadyRetried = false,
            spoken = false, stopDropped = true))
        assertTrue(RootFix235.shouldRetrySpeak246(
            terminal = true, alreadyRetried = false,
            spoken = false, stopDropped = false))
        assertTrue(RootFix235.stopDropNote246()
            .contains("STOP"))
        assertFalse(src(
            "service/JarvisForegroundService.kt")
            .contains("lastSpeakIntentHash"))
    }

    @Test fun kinareSach() {
        val pehle246 = AppDekh241.screenParHai
        AppDekh241.screenParHai = false
        assertFalse(AppDekh241.screenParHai)
        AppDekh241.screenParHai = pehle246
        assertTrue(src("agent/Cycle241Policy.kt")
            .contains("screenParHai: Boolean = false"))
        assertTrue(IdleNaap246.deltaLine(
            90, 0L, 88, 3_600_000L, 0).contains("2.0%/ghanta"))
        assertTrue(IdleNaap246.deltaLine(
            90, 0L, 90, 60_000L, -1).contains("pakka nahi"))
        // YouTube sach line seema spasht
        val yt = Token241.partialSachLine()
        assertTrue(yt.contains("55"))
        assertTrue(yt.contains("Refresh token nahi"))
        assertTrue(yt.contains("GCP"))
        // key-card Home caller asal
        assertTrue(src("ui/MainActivity.kt")
            .contains("onOpenKeyCard245"))
        assertTrue(src("ui/JarvisHomeScreen.kt")
            .contains("onOpenKeyCard245"))
        // nested popup depth cap + wahi client
        val own = src("agent/OwnLaneEngine.kt")
        assertTrue(own.contains("POPUP_CAP246"))
        assertTrue(own.contains(
            "child.webChromeClient = parent.webChromeClient"))
        // Swara bahar seedha call band
        assertFalse(src("ui/MainActivity.kt")
            .contains("SwaraTtsClient."))
        assertTrue(src("voice/AwaazTap240.kt")
            .contains("fun latchSaaf"))
        // R7 move saboot: screen alag file me
        assertTrue(src("ui/AiBrainSettingsScreen.kt")
            .contains("fun AiBrainSettingsScreen"))
        assertFalse(src("ui/MainActivity.kt")
            .contains("fun AiBrainSettingsScreen"))
    }
}
