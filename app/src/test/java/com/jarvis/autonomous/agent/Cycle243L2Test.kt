package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.LogBook1980
import com.jarvis.autonomous.live.YouTubeOAuthPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.3 L2 browser/P2 kinare behaviour test.
 * Token literal kabhi nahi — code se banao. Caller wiring
 * file:line report me; yahan pure faisla sabit. */
class Cycle243L2Test {

    @Test fun cookieJarFailClosed() {
        // Guest: sirf multi pakka ho tab jar.
        assertTrue(Profile243.jarChale("guest", true))
        assertFalse(Profile243.jarChale("guest", false))
        assertFalse(Profile243.jarChale("guest", null))
        // Login: multi na ho to ek jar chalega, jaanch
        // fail (null) par band.
        assertTrue(Profile243.jarChale("login", true))
        assertTrue(Profile243.jarChale("login", false))
        assertFalse(Profile243.jarChale("login", null))
        // Galat naam hamesha band.
        assertFalse(Profile243.jarChale("ajnabee", true))
        assertFalse(Profile243.jarChale("", false))
        // Popup jaanch fail = band, multi-na = purana rasta.
        assertFalse(Profile243.popupJaanchChale(null))
        assertTrue(Profile243.popupJaanchChale(false))
        assertTrue(Profile243.popupJaanchChale(true))
        // Bahari tab jaanch fail = job band.
        assertFalse(Profile243.bahariTabChale(null))
        assertTrue(Profile243.bahariTabChale("default"))
        assertTrue(Profile243.bahariTabChale("guest"))
    }

    @Test fun captchaJaanchFailDaavaNahi() {
        assertEquals(Captcha243.Faisla.NONE,
            Captcha243.faisla("none"))
        assertEquals(Captcha243.Faisla.JAANCH_FAIL,
            Captcha243.faisla("jaanch-fail"))
        // text/unknown dono jagah ek faisla: CAPTCHA.
        assertEquals(Captcha243.Faisla.CAPTCHA,
            Captcha243.faisla("text"))
        assertEquals(Captcha243.Faisla.CAPTCHA,
            Captcha243.faisla("unknown"))
        assertEquals(Captcha243.Faisla.CAPTCHA,
            Captcha243.faisla("recaptcha"))
        val line = Captcha243.jaanchFailLine()
        assertTrue(line.contains("pakka nahi"))
        assertTrue(line.contains("partial sach"))
        assertFalse(line.contains("Captcha aaya hai"))
        val job = Captcha243.jaanchFailJobLine()
        assertTrue(job.startsWith("jaanch-fail:"))
        assertTrue(job.contains("pakka nahi"))
        assertFalse(job.contains("captcha hai;"))
    }

    @Test fun recheckTabStateMel() {
        assertTrue(Recheck243.recheckChale(true, true, true))
        assertFalse(Recheck243.recheckChale(false, true, true))
        assertFalse(Recheck243.recheckChale(true, false, true))
        assertFalse(Recheck243.recheckChale(true, true, false))
        assertFalse(Recheck243.recheckChale(false, false, false))
        val line = Recheck243.tabNahiLine()
        assertTrue(line.contains("tab hi nahi raha"))
        assertTrue(line.contains("partial sach"))
        assertFalse(line.contains("solve ho gaya"))
    }

    @Test fun browserCreateFailAsalWajah() {
        val timeout = BrowserError243.browserErrorLine(
            true, "", null)
        assertTrue(timeout.contains("15 second"))
        assertTrue(timeout.contains("provider atka"))
        // Profile sach wahi line, generic se nahi dabegi.
        assertEquals("profile jaanch fail sach",
            BrowserError243.browserErrorLine(
                false, "profile jaanch fail sach",
                IllegalStateException("x")))
        // Generic: class + wajah, token mask.
        val generic = BrowserError243.browserErrorLine(
            false, "",
            IllegalStateException(
                "provider band " + "gho_" + "A".repeat(24)))
        assertTrue(generic.contains("IllegalStateException"))
        assertTrue(generic.contains("provider band"))
        assertFalse(generic.contains("gho_"))
        assertFalse(generic.contains("WebView load nahi hua"))
        // Wajah hi nahi: partial naam se.
        assertTrue(BrowserError243.browserErrorLine(
            false, "", null).contains("partial sach"))
    }

    @Test fun tokenExpirySeemaMel() {
        val now = 1_000_000L
        // Aakhri 30s: haal + setupState dono EXPIRE taraf.
        assertEquals(YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, now + 10_000L, now, true, "live"))
        assertEquals(YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, now + 30_000L, now, true, "live"))
        assertEquals(YouTubeOAuthPolicy.SetupState.EXPIRED,
            YouTubeOAuthPolicy.setupState(
                true, now + 10_000L,
                setOf(YouTubeOAuthPolicy.SCOPE_READONLY), now))
        // expiry=0 bhi dono jagah expire (ek sach).
        assertEquals(YouTube239.Haal.TOKEN_EXPIRE,
            YouTube239.haal(true, 0L, now, true, "live"))
        // Seema ke baahar purani line/haal kayam.
        assertEquals(YouTube239.Haal.BROADCAST_LIVE,
            YouTube239.haal(true, now + 60_000L, now, true, "live"))
        assertEquals(YouTubeOAuthPolicy.SetupState.READY_READ,
            YouTubeOAuthPolicy.setupState(
                true, now + 60_000L,
                setOf(YouTubeOAuthPolicy.SCOPE_READONLY), now))
        assertTrue(YouTube239.sachStatus(
            true, now + 10_000L, now, true, "live")
            .contains("expire ho gaya/hone wala"))
        assertTrue(YouTubeOAuthPolicy.sachLine(
            YouTubeOAuthPolicy.SetupState.EXPIRED)
            .contains("expire ho gaya/hone wala"))
    }

    @Test fun tokenSeemaDasMel() {
        for (prefix in listOf(
            "gho_", "ghu_", "ghp_", "ghs_", "ghr_")) {
            // 9 akshar = rok null.
            assertNull("$prefix 9",
                TrainedSach239.personalDetailWajah(
                    "mera " + prefix + "A".repeat(9) + " hai"))
            // 10 aur 19 akshar = rok.
            assertTrue("$prefix 10",
                TrainedSach239.personalDetailWajah(
                    "mera " + prefix + "A".repeat(10) +
                        " hai") != null)
            assertTrue("$prefix 19",
                TrainedSach239.personalDetailWajah(
                    "mera " + prefix + "A".repeat(19) +
                        " hai") != null)
            // LogBook {10,} mask: prefix na dikhe.
            assertFalse("$prefix log10",
                LogBook1980.redact(
                    "x " + prefix + "A".repeat(10) + " y")
                    .contains(prefix))
        }
        // 9 akshar log me seema ke neeche (rok se mel).
        assertTrue(LogBook1980.redact(
            "x " + "gho_" + "A".repeat(9) + " y")
            .contains("gho_"))
        // Aam baat na atke.
        assertNull(TrainedSach239.personalDetailWajah(
            "ghoomna hai bhai, kal chalenge"))
        assertTrue(LogBook1980.redact("ghoomna hai bhai")
            .contains("ghoomna"))
    }
}
