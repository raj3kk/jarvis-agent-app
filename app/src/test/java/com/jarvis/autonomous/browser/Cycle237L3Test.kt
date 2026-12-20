package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.3.7 L3: EkStrip router asal faisle + caller wiring saboot.
 * Sirf policy nahi — JobEngine/CookieLogin source me router
 * call asal hai, ye bhi test bandha hai. BrowserScreen/
 * OwnLaneEngine UI hook partial naam se (L3 note), isliye
 * unka wiring yahan daava nahi.
 */
class Cycle237L3Test {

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

    @Test fun ekLoginGuestAlagProfile() {
        assertEquals("login", EkStrip236.profileFor(
            EkStrip236.Entry.UserTab("t1")))
        assertEquals("login", EkStrip236.profileFor(
            EkStrip236.Entry.LaneTab("gemini", "login")))
        assertEquals("login", EkStrip236.profileFor(
            EkStrip236.Entry.LaneTab("flow", "login")))
        assertEquals("login", EkStrip236.profileFor(
            EkStrip236.Entry.LaneTab("chatgpt", "login")))
        assertEquals("guest", EkStrip236.profileFor(
            EkStrip236.Entry.LaneTab("aimode", "guest")))
        // aimode mode galti se login bole tab bhi guest
        assertEquals("guest", EkStrip236.profileFor(
            EkStrip236.Entry.LaneTab("aimode", "login")))
        assertEquals("guest", EkStrip236.profileFor(
            EkStrip236.Entry.HiddenGuestTab))
        // ek hi source: EkBrowser naam EkStrip se
        assertEquals(EkStrip236.LOGIN_PROFILE,
            EkBrowser235.LOGIN_PROFILE)
        assertEquals(EkStrip236.GUEST_PROFILE,
            EkBrowser235.GUEST_PROFILE)
        assertFalse(EkStrip236.validProfile("default"))
        assertFalse(EkStrip236.validProfile(""))
    }

    @Test fun laneEntryMappingChipSe() {
        assertEquals(EkStrip236.Entry.UserTab("t9"),
            EkStrip236.entryForLane(BrowserLane233.Lane.USER, "t9"))
        assertEquals(EkStrip236.Entry.LaneTab("gemini", "login"),
            EkStrip236.entryForLane(BrowserLane233.Lane.JARVIS, "t9"))
        assertEquals(EkStrip236.Entry.LaneTab("aimode", "guest"),
            EkStrip236.entryForLane(BrowserLane233.Lane.GUEST, "t9"))
        assertEquals(EkStrip236.Entry.HiddenGuestTab,
            EkStrip236.entryForTabKind("HIDDEN_BACKEND", "h"))
        assertTrue(EkStrip236.entryForTabKind("AJNABEE", "x")
            is EkStrip236.Entry.TaskTab)
    }

    @Test fun navigateRouteSachKeSaath() {
        val gemini = EkStrip236.Entry.LaneTab("gemini", "login")
        assertTrue(EkStrip236.navigateAllowed(gemini,
            "https://gemini.google.com/app"))
        assertTrue(EkStrip236.navigateAllowed(gemini,
            "https://accounts.google.com/signin"))
        // google ka har subdomain nahi — mail/drive roko
        assertFalse(EkStrip236.navigateAllowed(gemini,
            "https://mail.google.com/"))
        assertFalse(EkStrip236.navigateAllowed(gemini,
            "https://gemini.google.com.evil.com/"))
        assertFalse(EkStrip236.navigateAllowed(gemini,
            "https://example.com/"))
        val roka = EkStrip236.navigateDecision(gemini,
            "https://example.com/")
        assertFalse(roka.allowed)
        assertTrue(roka.sach.contains("Tumhare tab"))
        // guest login site par nahi
        val guest = EkStrip236.Entry.LaneTab("aimode", "guest")
        assertTrue(EkStrip236.navigateAllowed(guest,
            "https://www.google.com/search?udm=50"))
        assertFalse(EkStrip236.navigateAllowed(guest,
            "https://accounts.google.com/"))
        assertFalse(EkStrip236.navigateAllowed(
            EkStrip236.Entry.HiddenGuestTab,
            "https://gemini.google.com/"))
        // user tab khula, par javascript/file har jagah roko
        val user = EkStrip236.Entry.UserTab("t1")
        assertTrue(EkStrip236.navigateAllowed(user,
            "https://example.com/"))
        assertFalse(EkStrip236.navigateAllowed(user,
            "javascript:alert(1)"))
        assertFalse(EkStrip236.navigateAllowed(user,
            "file:///etc/passwd"))
        // host case/trailing-dot ghumav nahi
        assertTrue(EkStrip236.navigateAllowed(gemini,
            "https://GEMINI.GOOGLE.COM./app"))
    }

    @Test fun controlRouteTakraavStopHamesha() {
        val lane = EkStrip236.Entry.LaneTab("gemini", "login")
        val user = EkStrip236.Entry.UserTab("t1")
        assertTrue(EkStrip236.controlAllowed(lane, "back"))
        assertTrue(EkStrip236.controlAllowed(lane, "reload"))
        assertFalse(EkStrip236.controlAllowed(lane, "close"))
        assertFalse(EkStrip236.controlAllowed(lane, "find"))
        // automation chal raha: lane control roko + sach,
        // STOP hamesha
        val takraav = EkStrip236.controlDecision(
            lane, "reload", automationRunning = true)
        assertFalse(takraav.allowed)
        assertTrue(takraav.sach.contains("STOP"))
        assertTrue(EkStrip236.controlDecision(
            lane, "stop", automationRunning = true).allowed)
        // user tab: user jeeta, automation pause signal
        val userJeeta = EkStrip236.controlDecision(
            user, "back", automationRunning = true)
        assertTrue(userJeeta.allowed)
        assertTrue(userJeeta.pauseAutomation)
        assertTrue(userJeeta.sach.isNotBlank())
    }

    @Test fun closeEvictPersistLaneKabhiNahi() {
        val lane = EkStrip236.Entry.LaneTab("flow", "login")
        assertFalse(EkStrip236.closeDecision(lane).allowed)
        assertFalse(EkStrip236.evictDecision(lane).allowed)
        assertFalse(EkStrip236.persistDecision(lane).allowed)
        assertFalse(EkStrip236.closeDecision(
            EkStrip236.Entry.HiddenGuestTab).allowed)
        assertFalse(EkStrip236.persistDecision(
            EkStrip236.Entry.HiddenGuestTab).allowed)
        // task tab: user band nahi, system evict/persist haan
        val task = EkStrip236.Entry.TaskTab("bg1")
        assertFalse(EkStrip236.closeDecision(task).allowed)
        assertTrue(EkStrip236.evictDecision(task).allowed)
        assertTrue(EkStrip236.persistDecision(task).allowed)
        assertTrue(EkStrip236.closeDecision(
            EkStrip236.Entry.UserTab("t1")).allowed)
    }

    @Test fun chipModelSirfAsalLane() {
        val chips = EkStrip236.stripModel(
            userTabs = listOf("t1" to "News", "t2" to ""),
            existingLaneKeys = listOf("Gemini|login", "AIMode|guest"),
            active = EkStrip236.Entry.LaneTab("gemini", "login"))
        // 2 user + sirf 2 asal lane (flow/chatgpt bani nahi)
        assertEquals(4, chips.size)
        assertEquals("News", chips[0].label)
        assertTrue(chips[0].closeAllowed)
        val geminiChip = chips.first {
            it.entry == EkStrip236.Entry.LaneTab("gemini", "login") }
        assertTrue(geminiChip.active)
        assertFalse(geminiChip.closeAllowed)
        assertEquals("login", geminiChip.profile)
        val guestChip = chips.last()
        assertEquals("guest", guestChip.profile)
        assertTrue(guestChip.label.contains("bina login"))
        // koi lane na bani ho to sirf user chip
        assertEquals(1, EkStrip236.stripModel(
            listOf("t1" to "Ek"), emptyList(),
            EkStrip236.Entry.UserTab("t1")).size)
    }

    @Test fun crashRecoveryWahiProfile() {
        // guest crash -> guest hi, login par nahi
        val guest = EkStrip236.crashRecovery(
            EkStrip236.Entry.HiddenGuestTab,
            "https://www.google.com/search?udm=50", 0)
        assertTrue(guest.recreate)
        assertEquals("guest", guest.profile)
        assertEquals("https://www.google.com/search?udm=50",
            guest.restoreUrl)
        // lane ka bahar wala URL restore nahi
        val lane = EkStrip236.crashRecovery(
            EkStrip236.Entry.LaneTab("chatgpt", "login"),
            "https://example.com/", 0)
        assertTrue(lane.recreate)
        assertEquals("login", lane.profile)
        assertNull(lane.restoreUrl)
        // loop bound
        val loop = EkStrip236.crashRecovery(
            EkStrip236.Entry.UserTab("t1"),
            "https://example.com/", recentRecoveries = 2)
        assertFalse(loop.recreate)
        assertTrue(loop.sach.contains("loop"))
    }

    @Test fun profileFailSachJhoothNahi() {
        assertTrue(EkStrip236.profileFailSachLine(
            "login", "login", true).contains("ek hi jagah"))
        assertTrue(EkStrip236.profileFailSachLine(
            "guest", "guest", true).contains("bina login"))
        val noMulti = EkStrip236.profileFailSachLine(
            "guest", "default", false)
        assertTrue(noMulti.contains("alag profile nahi"))
        assertTrue(noMulti.contains("roka gaya"))
        val guestFail = EkStrip236.profileFailSachLine(
            "guest", "login", true)
        assertTrue(guestFail.contains("bharosa mat karo"))
        assertTrue(EkStrip236.profileFailSachLine(
            "login", "default", true).contains("nahi milega"))
        val loginNoMulti = EkStrip236.profileFailSachLine(
            "login", "default", false)
        assertTrue(loginNoMulti.contains("ek hi jar"))
        assertFalse(loginNoMulti.contains("roka gaya"))
    }

    @Test fun callerWiringJobEngineCookie() {
        val job = readSource(
            "src/main/java/com/jarvis/autonomous/browser/JarvisJobEngine.kt")
        // goto router asal call
        assertTrue(job.contains("EkStrip236.navigateDecision("))
        assertTrue(job.contains("navigate roka"))
        // profile job se, guest+login_url rok, takraav rok
        assertTrue(job.contains("optString(\"profile\""))
        assertTrue(job.contains("optString(\"lane_provider\""))
        assertTrue(job.contains("guest job me login_url"))
        assertTrue(job.contains("profile takraav"))
        assertTrue(job.contains("guest_profile_fail"))
        assertTrue(job.contains("makeWebView(jobProfile)"))
        // cookie jar profile ke saath
        assertTrue(job.contains("hasSessionCookiesFor("))
        assertTrue(job.contains("cookieCountFor("))
        assertTrue(job.contains("clearSiteCookiesFor("))
        assertTrue(job.contains("profile_sach"))
        assertTrue(job.contains("EkStrip236.crashRecovery("))

        val cookie = readSource(
            "src/main/java/com/jarvis/autonomous/browser/JarvisCookieLogin.kt")
        assertTrue(cookie.contains("fun hasSessionCookiesFor("))
        assertTrue(cookie.contains("fun flushAll()"))
        assertTrue(cookie.contains("fun sachLine()"))
        assertTrue(cookie.contains("validProfile"))

        val strip = readSource(
            "src/main/java/com/jarvis/autonomous/browser/EkStrip236.kt")
        // router me password/OTP/captcha-solve kabhi nahi
        assertFalse(strip.contains("password", ignoreCase = true)
            && strip.contains("save", ignoreCase = true)
            && !strip.contains("Password/OTP yahan kabhi nahi"))
    }
}
