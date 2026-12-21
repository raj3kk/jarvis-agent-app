package com.jarvis.autonomous.agent

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.7 pure faisla + source-pin saboot. */
class Cycle247Test {

    private fun src(path: String): String {
        val roots = listOf(
            File("app/src/main/java/com/jarvis/autonomous"),
            File("src/main/java/com/jarvis/autonomous"))
        val f = roots.map { File(it, path) }
            .firstOrNull { it.exists() }
        return f?.readText().orEmpty()
    }

    @Test fun wakeLockShartWala() {
        assertFalse(Cycle247Policy.wakeLockChahiye247(
            liveActive = false, engineKaam = false,
            micSunRaha = false))
        assertTrue(Cycle247Policy.wakeLockChahiye247(
            liveActive = false, engineKaam = false,
            micSunRaha = true))
        assertEquals(
            Cycle247Policy.WakeKadam247.RELEASE,
            Cycle247Policy.wakeKadam247(held = true, kaam = false))
        assertEquals(
            Cycle247Policy.WakeKadam247.RENEW,
            Cycle247Policy.wakeKadam247(held = true, kaam = true))
        assertEquals(
            Cycle247Policy.WakeKadam247.ACQUIRE,
            Cycle247Policy.wakeKadam247(held = false, kaam = true))
        assertEquals(
            Cycle247Policy.WakeKadam247.KUCH_NAHI,
            Cycle247Policy.wakeKadam247(held = false, kaam = false))
        val svc = src("service/JarvisForegroundService.kt")
        assertTrue(svc.contains("wakeKadam247("))
        assertTrue(svc.contains("wakeKaam247()"))
    }

    @Test fun epochLineIdentityStopKram() {
        // wahi line, marker baad ka = drop
        assertTrue(Cycle247Policy.epochDrop247(
            "42", "42", markerEpoch = 200L, lineEpoch = 100L))
        // doosri line ka marker is line ko nahi rokega
        assertFalse(Cycle247Policy.epochDrop247(
            "99", "42", markerEpoch = 200L, lineEpoch = 100L))
        // identity khaali = daava nahi
        assertFalse(Cycle247Policy.epochDrop247(
            "", "42", markerEpoch = 200L, lineEpoch = 100L))
        // purana marker nayi line nahi rokega
        assertFalse(Cycle247Policy.epochDrop247(
            "42", "42", markerEpoch = 50L, lineEpoch = 100L))
        val note = Cycle247Policy.stopNote247(true)
        assertTrue(note.indexOf("STOP") <
            note.indexOf("chat me hai"))
        assertTrue(src("service/JarvisForegroundService.kt")
            .contains("speakStopLineId247"))
        assertTrue(src("agent/JarvisAgentEngine.kt")
            .contains("epochDrop247("))
    }

    @Test fun gestureFreshBand() {
        fun band(
            pkg: String? = "game",
            sens: Boolean? = false,
            empty: Boolean = true,
            canvas: Boolean = true
        ) = Cycle247Policy.gestureFreshBand247(
            freshPackage = pkg, prePackage = "game",
            freshSensitive = sens,
            freshElementsEmpty = empty, canvasMode = canvas)
        assertFalse(band())
        assertTrue(band(pkg = null))
        assertTrue(band(pkg = "unknown"))
        assertTrue(band(pkg = "bank"))
        assertTrue(band(sens = true))
        assertTrue(band(sens = null))
        // canvas me node aa gaye = dialog kinara, band
        assertTrue(band(empty = false))
        // node-mode me elements hona aam hai
        assertFalse(band(empty = false, canvas = false))
        assertTrue(Cycle247Policy.canvasSeemaLine247()
            .contains("seema"))
        val engine = src("agent/JarvisAgentEngine.kt")
        // tap + swipe + multi teeno fresh caller
        assertTrue(engine.split("gestureFreshBand247(")
            .size - 1 >= 3)
    }

    @Test fun bootEkGoAsync() {
        val boot = src("service/BootCompletedReceiver.kt")
        // asal goAsync call sirf ek (comment wala nahi ginna:
        // "val pending = goAsync()" ek hi baar)
        assertEquals(1, boot.split("val pending = goAsync()")
            .size - 1)
        assertTrue(boot.contains("bootEkGoAsync247("))
        assertTrue(boot.contains("9_000L"))
        assertTrue(src("shizuku/ShizukuManager.kt")
            .contains("fun reapplyOnBoot247("))
    }

    @Test fun sellingErrAppJodYoutube() {
        assertTrue(Cycle247Policy.sellingErrLine247(
            "Hub se jawab nahi mila")
            .contains("Hub se jawab nahi mila"))
        assertTrue(Cycle247Policy.sellingErrLine247(null)
            .contains("wajah server se nahi mili"))
        assertTrue(Cycle247Policy.sellingErrLine247("  ")
            .contains("paisa mat bhejo"))
        assertTrue(Cycle247Policy.appJodFaislaLine247()
            .contains("Mere ticket"))
        val yt = Cycle247Policy.youtubeSetupLine247()
        assertTrue(yt.contains("GCP"))
        assertTrue(yt.contains("55 min"))
        assertTrue(yt.contains("Refresh token nahi"))
        val licence = src("ui/LicenceScreen.kt")
        assertTrue(licence.contains("sellingErrLine247("))
        assertTrue(licence.contains("BillingReadyResult.Err"))
        assertTrue(src("ui/LiveScreen.kt")
            .contains("youtubeSetupLine247()"))
    }

    @Test fun importChhantSwaraFacade() {
        val main = src("ui/MainActivity.kt")
        assertFalse(main.contains(
            "import androidx.compose.material3.Slider"))
        assertFalse(main.contains(
            "import java.text.SimpleDateFormat"))
        // delegate import kayam (by remember ke liye zaruri)
        assertTrue(main.contains(
            "import androidx.compose.runtime.getValue"))
        val engine = src("agent/JarvisAgentEngine.kt")
        assertFalse(engine.contains(
            "import com.jarvis.autonomous.data" +
                ".SelfExtensionStore"))
        // Swara facade: voice bahar seedha client call nahi
        assertFalse(main.contains("SwaraTtsClient."))
        assertFalse(engine.contains("SwaraTtsClient."))
    }
}
