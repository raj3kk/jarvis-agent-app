package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.14 — speaking policy tests (pure JVM, no Android).
 *
 * F2 ("speak only the result", user corrections 19:26 + 19:28 IST):
 * Jarvis speaks ONLY the result, a genuine question, a blocker,
 * or a confirmation — never the thinking filler, the process /
 * mechanics, raw JSON/data, or repeated filler. Thinking and
 * skill use are SHOWN (chat + Talker card), not spoken.
 * [TalkerReplyPolicy.isThinkingOrProcessLine] is the choke-point
 * guard in the engine's speak().
 *
 * F2'' ("proactive completion report", user correction 19:30 IST):
 * a promised check's result MUST be spoken when it finishes —
 * no silent completion. [TalkerVerificationPolicy
 * .verifiedResultSpokenLine] speaks the result's first speakable
 * sentence (URLs / JSON / paths stripped); the bare "Ho gaya
 * bhai!" template is only the fallback.
 */
class SpeakPolicy13614Test {

    // ---- F2: thinking / process lines are NOT spoken ----

    @Test
    fun `thinking filler is a process line`() {
        // The exact lines the user quoted (2026-12-08).
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("Haan bhai, soch raha hoon."))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("main soch raha hun"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("Ho raha hai, main yahin hoon"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("main yahin hoon"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("Soch raha hoon."))
    }

    @Test
    fun `process lines are not spoken`() {
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("YouTube par gaana dhoondh raha hoon."))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("check kar raha hoon"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("Main tumhara email check kar raha hoon."))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("site khol raha hoon"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("ek second"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("ruko"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("Ek second, dekh raha hoon."))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("I'm thinking"))
        assertTrue(TalkerReplyPolicy.isThinkingOrProcessLine("let me check"))
    }

    @Test
    fun `results questions blockers confirmations are spoken`() {
        // (1) direct answer / result
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Ho gaya bhai!"))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Tumhare email me 3 naye message hain."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Tumhara order deliver ho gaya hai."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Message bhej diya."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Torch on kar diya."))
        // (2) genuine question
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Aur kya karna hai?"))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Kaunsa email bhejna hai?"))
        // (3) blocker
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Kaam ruk gaya — tumhare jawab ka intezaar hai. Batao to aage badhaun."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Bhai, kaam poora nahi ho paya — dobara bolo to phir se koshish karunga."))
        // (4) confirmation
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Theek hai, ruk gaya."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Chala diya."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Alarm lag gaya."))
    }

    @Test
    fun `promises stay spoken (the result follows proactively)`() {
        // "check karke batata hun" / "ruko batata hun" are
        // acknowledgments, not thinking filler — they stay spoken,
        // and F2'' makes the result follow when the check lands.
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("check karke batata hun"))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("ruko batata hun"))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("dobara check karke bataunga"))
    }

    @Test
    fun `third-person results are not blocked`() {
        // "hai" (third person) is a result about the world, not
        // Jarvis acting — only first-person "hoon/hun" is process.
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Tumhara bhai kaam kar raha hai."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Tumhara order abhi raste me hai, delivery ho rahi hai."))
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine("Samajh gaya, aage badh raha hoon."))
    }

    @Test
    fun `long lines are never treated as filler`() {
        val long = "Main tumhara email check kar raha hoon aur uske baad tumhe ek detailed summary dunga jisme har message ka sender aur subject hoga, phir tum batao kaunsa reply karna hai aur main turant bhej dunga bina kisi deri ke."
        assertTrue(long.length >= 200)
        assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine(long))
    }

    // ---- F2'': the verified result is spoken ----

    @Test
    fun `verified result line speaks the finding`() {
        val line = TalkerVerificationPolicy.verifiedResultSpokenLine(
            "Tumhare email me 3 naye message hain. Pehla Flipkart se hai.", false
        )
        assertEquals("Ho gaya bhai! Tumhare email me 3 naye message hain", line)
    }

    @Test
    fun `verified result line strips urls`() {
        val line = TalkerVerificationPolicy.verifiedResultSpokenLine(
            "Tumhari site https://example.com par live hai. Preview kholo.", false
        )
        assertEquals("Ho gaya bhai! Tumhari site par live hai", line)
        assertFalse(line.contains("example.com"))
        assertFalse(line.contains("http"))
    }

    @Test
    fun `verified result line falls back to template for json or blank`() {
        assertEquals(
            "Ho gaya bhai!",
            TalkerVerificationPolicy.verifiedResultSpokenLine("{\"status\":\"ok\"}", false)
        )
        assertEquals(
            "Ho gaya bhai!",
            TalkerVerificationPolicy.verifiedResultSpokenLine("", false)
        )
        assertEquals(
            "Ho gaya bhai!",
            TalkerVerificationPolicy.verifiedResultSpokenLine("   ", false)
        )
    }

    @Test
    fun `verified result line keeps the late prefix`() {
        val line = TalkerVerificationPolicy.verifiedResultSpokenLine(
            "Order deliver ho gaya hai.", true
        )
        assertTrue(line.startsWith("Der se hi sahi — Ho gaya bhai! Order deliver ho gaya hai"))
    }

    @Test
    fun `first speakable sentence strips json spans and paths`() {
        assertEquals(
            "Tumhari site live hai",
            TalkerVerificationPolicy.firstSpeakableSentence(
                "Tumhari site live hai {\"url\":\"https://x\"}. Preview dekho."
            )
        )
        assertEquals(
            "",
            TalkerVerificationPolicy.firstSpeakableSentence(
                "Files /data/data/com.jarvis/files/a/b.kt me hain."
            )
        )
        assertEquals(
            "File report.pdf ban gaya",
            TalkerVerificationPolicy.firstSpeakableSentence(
                "File report.pdf ban gaya. Preview me dekho."
            )
        )
    }
}
