package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.BahariTab244
import com.jarvis.autonomous.browser.Cookie244
import com.jarvis.autonomous.browser.JobCaptcha244
import com.jarvis.autonomous.data.SkillGate244
import com.jarvis.autonomous.ui.PopupTab244
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.4 Lane A: G1/G4/G5/P14/P15/P16 pure faisla saboot.
 * Caller wiring file:line LANE_A.md me; yahan vyavhaar. */
class Cycle244ATest {

    // G1: guest popup guest jar me hi, login popup login me,
    // ajnabee/jaanch-fail profile par popup band (null).
    @Test fun popupProfileParentJaisaHi() {
        assertEquals("guest", PopupTab244.popupProfile("guest"))
        assertEquals("login", PopupTab244.popupProfile("login"))
        // Multi na ho to parent default jar = ek login jar.
        assertEquals("login", PopupTab244.popupProfile("default"))
        assertNull(PopupTab244.popupProfile(null))
        assertNull(PopupTab244.popupProfile(""))
        assertNull(PopupTab244.popupProfile("ajnabee"))
    }

    @Test fun popupCapSachLineChupNahi() {
        val line = PopupTab244.capLine(5)
        assertTrue(line.contains("5"))
        assertTrue(line.contains("popup"))
        assertTrue(PopupTab244.failLine("profile").contains("profile"))
    }

    // G1: band-khol par tab id takraav nahi — seq + maujood
    // id se aage badho, millis ek hi ho tab bhi.
    @Test fun tabIdTakraavNahi() {
        val existing = setOf("tab-100-3", "tab-100-4")
        assertEquals("tab-100-5",
            PopupTab244.nextTabId("tab-", 100L, 3L, existing))
        assertEquals("tab-100-7",
            PopupTab244.nextTabId("tab-", 100L, 7L, existing))
        assertEquals("tab-bg-100-0",
            PopupTab244.nextTabId("tab-bg-", 100L, 0L, emptySet()))
    }

    // G4: JobEngine captcha JS me slider/geetest marker
    // BrowserScreen/Captcha242 jitne hi.
    @Test fun jobCaptchaMarkerPure() {
        val js = JobCaptcha244.JS
        for (marker in listOf("turnstile", "recaptcha",
            "hcaptcha", "geetest", "slider", "text",
            "unknown", "none")) {
            assertTrue("marker $marker", js.contains("'$marker'"))
        }
        assertTrue(js.contains("slider-captcha"))
        assertTrue(js.contains("slide-verify"))
        assertTrue(js.contains("captcha-slider"))
        assertTrue(JobCaptcha244.markersThik(js))
        assertFalse(JobCaptcha244.markersThik(
            "if(q('.g-recaptcha'))return 'recaptcha';return 'none'"))
    }

    // G5: ajnabee/fail skill gate sabse sakht, band;
    // asal skill ka likha gate waisa hi (none bhi).
    @Test fun skillGateFailClosed() {
        assertEquals("approval", SkillGate244.faisla(null, false))
        assertEquals("approval", SkillGate244.faisla("none", false))
        assertEquals("approval", SkillGate244.faisla("", true))
        assertEquals("approval", SkillGate244.faisla("garbage", true))
        assertEquals("approval", SkillGate244.faisla(null, true))
        assertEquals("none", SkillGate244.faisla("none", true))
        assertEquals("confirm", SkillGate244.faisla(" Confirm ", true))
        assertEquals("approval", SkillGate244.faisla("approval", true))
    }

    @Test fun skillEnabledFailClosed() {
        assertFalse(SkillGate244.enabledFaisla(false, true))
        assertFalse(SkillGate244.enabledFaisla(false, null))
        assertFalse(SkillGate244.enabledFaisla(true, null))
        assertTrue(SkillGate244.enabledFaisla(true, true))
        assertFalse(SkillGate244.enabledFaisla(true, false))
    }

    // P14: transport-null / nested popup / cm-null sach line.
    @Test fun ownLanePopupSachLine() {
        assertTrue(OwnLanePopup244.transportNullLine()
            .contains("transport"))
        // 2.4.6: semantic pin — cap number, popup, ilaaj.
        val capLine = OwnLanePopup244.capLine246(3)
        assertTrue(capLine.contains("3"))
        assertTrue(capLine.contains("popup"))
        assertTrue(capLine.contains("band"))
        assertTrue(OwnLanePopup244.capLine246(5)
            .contains("5"))
        assertTrue(OwnLanePopup244.cmNullLine("lane")
            .contains("lane"))
        assertTrue(OwnLanePopup244.cmNullLine("popup")
            .contains("cookie"))
    }

    // P15: cookie naam segment-exact — xsid me sid nahi,
    // khaali value session nahi, saare naam chahiye.
    @Test fun cookieNaamSegmentExact() {
        assertFalse(Cookie244.naamMila("xsid=abc", listOf("sid")))
        assertTrue(Cookie244.naamMila("xsid=abc; sid=xyz",
            listOf("sid")))
        assertTrue(Cookie244.naamMila("SID=xyz", listOf("sid")))
        assertFalse(Cookie244.naamMila("sid=", listOf("sid")))
        assertFalse(Cookie244.naamMila("sid=  ; a=b",
            listOf("sid")))
        assertTrue(Cookie244.naamMila("a=1; b=2",
            listOf("a", "b")))
        assertFalse(Cookie244.naamMila("a=1", listOf("a", "b")))
        assertFalse(Cookie244.naamMila("", listOf("sid")))
        assertFalse(Cookie244.naamMila(null, listOf("sid")))
        // Value me = ho to bhi naam sahi pakdo.
        assertTrue(Cookie244.naamMila("sid=a=b=c", listOf("sid")))
    }

    // P15: dono jar ki fail line ek dusre ko mitaye nahi.
    @Test fun cookieFailSachDonoBache() {
        val joda = Cookie244.failSachJodo(
            listOf("login fail", "guest fail"))
        assertTrue(joda.contains("login fail"))
        assertTrue(joda.contains("guest fail"))
        assertEquals("", Cookie244.failSachJodo(emptyList()))
        assertEquals("ek", Cookie244.failSachJodo(listOf("ek")))
    }

    // P16: bahari tab profile har kadam dobara jaanch —
    // badla profile / jaanch-fail = job band.
    @Test fun bahariTabProfileDobaraJaanch() {
        assertTrue(BahariTab244.chale("login", "login"))
        assertTrue(BahariTab244.chale("login", "default"))
        assertTrue(BahariTab244.chale("guest", "guest"))
        assertFalse(BahariTab244.chale("guest", "login"))
        assertFalse(BahariTab244.chale("guest", "default"))
        assertFalse(BahariTab244.chale("login", "guest"))
        assertFalse(BahariTab244.chale("login", null))
        assertFalse(BahariTab244.chale("guest", null))
        assertFalse(BahariTab244.chale("ajnabee", "ajnabee"))
        assertTrue(BahariTab244.sachLine("guest", "login")
            .contains("guest"))
    }
}
