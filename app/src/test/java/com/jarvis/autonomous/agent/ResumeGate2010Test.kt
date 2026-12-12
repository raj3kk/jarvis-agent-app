package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.1-PRO (vc166) regression — 2026-12-12 1957 export pattern:
 * har ~15 min resume loop "flow99 p Kro login" ko user ke naam se
 * bhejta tha, adhure list, generic plan, accessibility lecture,
 * "Pehla kaam rok diya" repeat. User niyam: app khole to chup,
 * purana kaam sirf explicit resume par, ek baat ek baar.
 */
class ResumeGate2010Test {

    @Test fun appOpenAndStallNeverResume() {
        assertFalse(ResumeGate2010.resumeAllowed(ResumeGate2010.Trigger.FGS_START))
        assertFalse(ResumeGate2010.resumeAllowed(ResumeGate2010.Trigger.STALL_TICK))
        assertFalse(ResumeGate2010.resumeAllowed(ResumeGate2010.Trigger.SCHEDULE))
        assertTrue(ResumeGate2010.resumeAllowed(ResumeGate2010.Trigger.EXPLICIT_USER))
        assertTrue(ResumeGate2010.resumeAllowed(ResumeGate2010.Trigger.WORK_TAB_TAP))
    }

    @Test fun greetingAndNewWorkNeverResume() {
        for (s in listOf(
            "hello", "hlo", "namaste", "kaun sa project tha",
            "abhi ek website banao chai store ka",
            "flow99 ki deep research karo",
            "flow99 p Kro login", "resume banao mera"
        )) assertFalse(s, ResumeGate2010.explicitResumeRequested(s))
    }

    @Test fun explicitResumeOnly() {
        for (s in listOf(
            "resume karo", "adhure kaam resume karo",
            "ye kaam tha isko aage badhao", "purana kaam aage badhao",
            "flow99 wala kaam dobara shuru karo", "aage badhao"
        )) assertTrue(s, ResumeGate2010.explicitResumeRequested(s))
    }

    @Test fun adhureQueryOnlyWhenAsked() {
        assertTrue(ResumeGate2010.adhureQueryRequested("adhure kaam batao"))
        assertTrue(ResumeGate2010.adhureQueryRequested("kaun se kaam adhure hain"))
        assertFalse(ResumeGate2010.adhureQueryRequested("adhure kaam resume karo"))
        assertFalse(ResumeGate2010.adhureQueryRequested("hello"))
    }

    @Test fun processNarrationNeverInChat() {
        for (s in listOf(
            "Resume kar raha hoon: 'flow99 p Kro login' — aage ka step dobara plan kar raha hoon.",
            "Pichla kaam dobara shuru kar raha hoon — 'flow99.in'.",
            "Adhure kaam (Force Stop / kill ke baad):\n1. flow99 — FAILED",
            "Plan (rev 1): flow99 p Kro login\n1. Kaam ko chhote steps me todo",
            "Pehla kaam rok diya hai, naya wala shuru kar diya hai.",
            "Browsing ruk gaya, dobara koshish karun?",
            "Screen off hai aur helper display bhi nahi hai — isliye ye kaam rok diya.",
            "Pehle wale kaam ka jawab chahiye ('x') — ye follow-up queue me daal diya"
        )) {
            assertTrue(s, ResumeGate2010.isProcessNarration(s))
            assertNull(s, ChatLoopGuard.shapeChatLine(s))
            assertNull(s, ChatSurface1960.shape(s).chatText)
        }
        // Asal result/jawab chat me aayega.
        assertEquals(
            "Flow99 WhatsApp automation platform hai bhai.",
            ChatLoopGuard.shapeChatLine("Flow99 WhatsApp automation platform hai bhai.")
        )
    }

    @Test fun accessibilityLectureOnceCanonical() {
        val variants = listOf(
            "Screen nahi dekh pa raha hoon — Accessibility service band hai. Phone restart karke ya Settings se ON karo. Website ka kaam main apne browser se kar dunga, uske liye Accessibility nahi chahiye.",
            "Screen nahi dekh pa raha hoon — Accessibility service band hai, isliye aage badh nahi paya. Phone restart karke ya Settings se ON karo, phir dobara bolo."
        )
        for (v in variants) {
            assertEquals(ResumeGate2010.ACCESSIBILITY_LINE, ChatLoopGuard.shapeChatLine(v))
            assertEquals("cat:accessibility", ChatLoopGuard.duplicateKey(v))
        }
        val now = 100_000_000L
        assertTrue(
            ChatLoopGuard.isDuplicate(
                variants[1],
                mapOf("cat:accessibility" to now - 15 * 60_000L), now
            )
        )
        // Browser/research/website kaam ko screen chahiye hi nahi.
        for (g in listOf(
            "flow99 p Kro login", "flow99 ki deep research karo",
            "abhi ek website banao chai store ka", "flow99.in kholo"
        )) assertFalse(g, ChatLoopGuard.goalNeedsScreen(g))
    }

    @Test fun stepFailLineNotRepeated() {
        assertNull(
            ChatLoopGuard.shapeChatLine(
                "Ruk gaya — kiya: Step 1: BROWSER_AGENT('x') -> y. Bahari actions: 0."
            )
        )
        val now = 100_000_000L
        val line = "Bhai, wo step pura nahi ho paya — main doosre tareeke se koshish kar raha hoon."
        assertTrue(
            ChatLoopGuard.isDuplicate(line, mapOf("cat:step-fail" to now - 15 * 60_000L), now)
        )
    }

    @Test fun failedParkedAutoArchive() {
        val now = 200_000_000L
        assertTrue(ResumeGate2010.shouldAutoArchive("FAILED", now - 25L * 3600_000, now))
        assertTrue(ResumeGate2010.shouldAutoArchive("PARKED", 0L, now))
        assertFalse(ResumeGate2010.shouldAutoArchive("FAILED", now - 3600_000, now))
        assertFalse(ResumeGate2010.shouldAutoArchive("RUNNING", 0L, now))
    }

    @Test fun chatTitleBoundedOneLine() {
        val long = "flow99 ki deep research karo aur sources ke sath details nikalo"
        val shown = ResumeGate2010.displayTitle(long)
        assertTrue(shown.length <= ResumeGate2010.TITLE_MAX_CHARS)
        assertTrue(shown.endsWith("…"))
        assertEquals("Sabhi chats", ResumeGate2010.displayTitle("Sabhi chats"))
        assertEquals("a b c", ResumeGate2010.displayTitle("a   b\n c"))
    }

    @Test fun doubleDobaraBoloSuffixOnce() {
        val summary = "Screen nahi dekh pa raha, dobara bolo to phir se koshish karungi."
        val line = TalkerReplyPolicy.resultChatLine(
            ExecutorResult(
                commandId = "c1", status = ExecutorResultStatus.FAILED,
                summary = summary, evidence = "", isLate = false
            )
        )
        assertEquals(1, line.split("Dobara bolo", ignoreCase = true).size - 1)
    }
}
