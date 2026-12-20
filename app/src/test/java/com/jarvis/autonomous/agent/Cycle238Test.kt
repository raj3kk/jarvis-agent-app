package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.8: remove + fasna-fix policy test. */
class Cycle238Test {

    @Test fun loginAlternativePehleSigninBaadMe() {
        assertEquals(LoginGate238.Faisla.TRY_ALTERNATIVE,
            LoginGate238.faisla("human_required", "login", true))
        assertEquals(LoginGate238.Faisla.OPEN_SIGNIN_ONCE,
            LoginGate238.faisla("human_required", "login", false))
        assertEquals(LoginGate238.Faisla.CAPTCHA_VISIBLE,
            LoginGate238.faisla("human_required", "captcha aaya", true))
        assertEquals(LoginGate238.Faisla.NONE,
            LoginGate238.faisla("timeout", "", true))
        assertTrue(LoginGate238.sachLine(
            LoginGate238.Faisla.OPEN_SIGNIN_ONCE).contains("full-screen"))
    }

    @Test fun genericCaptchaShabdAsalCaptchaNahi() {
        // Checker Bug-1: video login wajah me generic
        // "(password/OTP/captcha tum khud)" hai — signin
        // khulna chahiye, captcha line nahi.
        assertEquals(LoginGate238.Faisla.OPEN_SIGNIN_ONCE,
            LoginGate238.faisla("human_required",
                RootFix235.videoLoginLine(), false))
        assertEquals(LoginGate238.Faisla.CAPTCHA_VISIBLE,
            LoginGate238.faisla("human_required",
                CaptchaLane232.sachLine("gemini"), true))
        assertEquals(LoginGate238.Faisla.CAPTCHA_VISIBLE,
            LoginGate238.faisla("human_required",
                CaptchaLane232.bandLine(), false))
        assertEquals(LoginGate238.Faisla.CAPTCHA_VISIBLE,
            LoginGate238.faisla("human_required",
                "Captcha dobara aaya bhai", false))
    }

    @Test fun bacheRasteLoginHumanBaadLoginKabhiNahi() {
        // Kram me login guest se pehle ho tab bhi hatao.
        val remaining = listOf(
            BrainAttempt("chatgpt", "login"),
            BrainAttempt("chatgpt", "guest"))
        assertEquals(listOf(BrainAttempt("chatgpt", "guest")),
            LoginGate238.bacheRaste(remaining, humanLoginAtka = true))
        assertEquals(remaining,
            LoginGate238.bacheRaste(remaining, humanLoginAtka = false))
        assertTrue(LoginGate238.bacheRaste(
            listOf(BrainAttempt("chatgpt", "login")),
            humanLoginAtka = true).isEmpty())
    }

    @Test fun parkSePehleRetryHelperAlternative() {
        assertEquals(Park238.Kadam.ALTERNATIVE,
            Park238.aglaKadam(1, false, true, humanChahiye = true))
        assertEquals(Park238.Kadam.PARK_SACH,
            Park238.aglaKadam(1, false, false, humanChahiye = true))
        assertEquals(Park238.Kadam.RETRY,
            Park238.aglaKadam(1, false, false, humanChahiye = false))
        assertEquals(Park238.Kadam.HELPER,
            Park238.aglaKadam(2, false, false, humanChahiye = false))
        assertEquals(Park238.Kadam.PARK_SACH,
            Park238.aglaKadam(3, true, false, humanChahiye = false))
    }

    @Test fun ekFallbackKramChupKabhiNahi() {
        assertEquals(EkFallback238.Rasta.LIVE_ACHERNAR,
            EkFallback238.rasta(true, false, false))
        assertEquals(EkFallback238.Rasta.SWARA,
            EkFallback238.rasta(false, true, false))
        assertEquals(EkFallback238.Rasta.SYSTEM,
            EkFallback238.rasta(false, false, true))
        assertEquals(EkFallback238.Rasta.CHUP_WAJAH_LINE,
            EkFallback238.rasta(false, false, false))
        assertTrue(EkFallback238.wajahLine("quota", "band")
            .contains("jawab upar likha hai"))
    }

    @Test fun memoryExportSachNoSecretJagah() {
        val text = MemoryExport238.banao(
            listOf("s1" to "chai pasand hai"), listOf("naam bhai"),
            "2026-12-20")
        assertTrue(text.contains("chai pasand hai"))
        assertTrue(text.contains("Key/password/OTP isme kabhi nahi"))
    }

    @Test fun supportSachLineJhoothNahi() {
        assertTrue(Support238.sandesh("awaaz nahi", "2.3.8-PRO",
            "2026-12-20").contains("awaaz nahi"))
        assertTrue(Support238.sachLine().contains("abhi nahi hai"))
    }

    @Test fun idleZeroPollBand() {
        assertFalse(IdleZero238.pollChale(false, false))
        assertTrue(IdleZero238.pollChale(true, false))
        assertTrue(IdleZero238.pollChale(false, true))
    }

    @Test fun confirmScreenTapHiPakkaStopCancel() {
        ApprovalGate.resetForTest()
        val req = ApprovalGate.request(
            ApprovalGate.Kind.SEND, "Bhejo", "kisko", "sandesh",
            "send_tool", "args", nowMs = 1000L)
        assertFalse(ApprovalGate.approve(
            req.id, req.actionHash, ApprovalGate.Via.VOICE_HAAN, 2000L))
        assertTrue(ApprovalGate.approve(
            req.id, req.actionHash, ApprovalGate.Via.SCREEN_TAP, 2000L))
        val req2 = ApprovalGate.request(
            ApprovalGate.Kind.DELETE, "Hatao", "file", "delete",
            "del_tool", "args2", nowMs = 3000L)
        ApprovalGate.stopAll()
        assertFalse(ApprovalGate.approve(
            req2.id, req2.actionHash, ApprovalGate.Via.SCREEN_TAP, 4000L))
    }
}
