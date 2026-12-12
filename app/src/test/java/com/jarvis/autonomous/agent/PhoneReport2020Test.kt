package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.2-PRO (vc167) regression — 2.0.1 phone report 2026-12-12. */
class PhoneReport2020Test {

    @Test fun timeoutIsTerminalNoLadderRerun() {
        assertEquals(0, PhoneReport2020Policy.ladderRetriesFor("TIMEOUT"))
        assertEquals(0, PhoneReport2020Policy.ladderRetriesFor("RATE_LIMITED"))
        assertEquals(1, PhoneReport2020Policy.ladderRetriesFor("ERROR"))
        assertTrue(PhoneReport2020Policy.isTimeoutFailure("timeout", null))
        assertTrue(PhoneReport2020Policy.isTimeoutFailure(null, "java.net.SocketTimeoutException"))
        assertFalse(PhoneReport2020Policy.isTimeoutFailure("HTTP 503", "IllegalStateException"))
    }

    private fun el(text: String, x: Int, y: Int, viewId: String = "") =
        PhoneReport2020Policy.TapTarget(text, "", viewId, x, y, true)

    @Test fun tapIdentityReResolvedAfterRenumber() {
        val target = el("Song title", 500, 800)
        // Fresh snapshot: same element now id 7 (was 3), another
        // element sits at old id 3 — must resolve to 7, never 3.
        val fresh = listOf(
            3 to el("Shorts", 500, 800),
            7 to el("Song title", 510, 820),
            9 to el("Home", 100, 2000)
        )
        assertEquals(7, PhoneReport2020Policy.resolveTargetId(target, fresh))
    }

    @Test fun tapTargetGoneOrAmbiguousRefuses() {
        val target = el("Song title", 500, 800)
        assertNull(PhoneReport2020Policy.resolveTargetId(
            target, listOf(3 to el("Shorts", 500, 800))))
        // Moved too far = different row, refuse.
        assertNull(PhoneReport2020Policy.resolveTargetId(
            target, listOf(3 to el("Song title", 500, 1600))))
        // Two equally near duplicates = ambiguous, refuse.
        assertNull(PhoneReport2020Policy.resolveTargetId(
            target,
            listOf(3 to el("Song title", 490, 800), 4 to el("Song title", 510, 800))))
    }

    @Test fun screenSignatureIgnoresIdChurn() {
        val a = PhoneReport2020Policy.screenSignature(
            "com.google.android.youtube", listOf("Search", "Song A"))
        val b = PhoneReport2020Policy.screenSignature(
            "com.google.android.youtube", listOf("Search", "Song A"))
        val c = PhoneReport2020Policy.screenSignature(
            "com.google.android.youtube", listOf("Song A", "Pause"))
        assertFalse(PhoneReport2020Policy.screenChanged(a, b))
        assertTrue(PhoneReport2020Policy.screenChanged(a, c))
        assertTrue(PhoneReport2020Policy.tapRecoveryHint("com.google.android.youtube")
            .contains("YOUTUBE_PLAY"))
    }

    @Test fun speakFailureChatGuaranteeAndBoundedRetry() {
        assertEquals("jawab", PhoneReport2020Policy.chatGuaranteeText(false, null, "jawab"))
        assertEquals("chat", PhoneReport2020Policy.chatGuaranteeText(false, "chat", "jawab"))
        assertNull(PhoneReport2020Policy.chatGuaranteeText(true, "chat", "jawab"))
        assertTrue(PhoneReport2020Policy.shouldRetryFallback(false, 0))
        assertFalse(PhoneReport2020Policy.shouldRetryFallback(true, 0))
        assertFalse(PhoneReport2020Policy.shouldRetryFallback(false, 1))
    }

    @Test fun micNeverAutoStartsFreshProcess() {
        assertEquals(
            PhoneReport2020Policy.MicRestore.HELD_PENDING_USER,
            PhoneReport2020Policy.micRestoreDecision(true, false, true))
        assertEquals(
            PhoneReport2020Policy.MicRestore.RESTORE,
            PhoneReport2020Policy.micRestoreDecision(true, true, true))
        assertEquals(
            PhoneReport2020Policy.MicRestore.OFF,
            PhoneReport2020Policy.micRestoreDecision(false, true, true))
        assertEquals(
            PhoneReport2020Policy.MicRestore.NO_PERMISSION,
            PhoneReport2020Policy.micRestoreDecision(true, true, false))
    }

    @Test fun duplicateSpeakIntentDropped() {
        assertTrue(PhoneReport2020Policy.isDuplicateSpeakIntent(
            "SPEAK_TEXT", 42, 1_000L, "SPEAK_TEXT", 42, 2_500L))
        assertFalse(PhoneReport2020Policy.isDuplicateSpeakIntent(
            "SPEAK_TEXT", 42, 1_000L, "SPEAK_TEXT", 42, 5_000L))
        assertFalse(PhoneReport2020Policy.isDuplicateSpeakIntent(
            "SPEAK_TEXT", 42, 1_000L, "SPEAK_TEXT", 43, 1_500L))
        assertFalse(PhoneReport2020Policy.isDuplicateSpeakIntent(
            null, 0, 0L, "SPEAK_TEXT", 42, 1_500L))
    }

    @Test fun addendumScreenLiveActionClassification() {
        assertTrue(PhoneReport2020Policy.isScreenQuestion("mera screen p kya show ho raha hai"))
        assertTrue(PhoneReport2020Policy.isLiveInfoQuestion("Purnea se patna ka train dekho kl kitne baze hl"))
        // Login command kabhi live-search hijack nahi.
        assertFalse(PhoneReport2020Policy.isLiveInfoQuestion("to kya Krna h abhi ab flow99 m login kro or kuch h kya"))
        assertTrue(PhoneReport2020Policy.isActionCommand("flow99 m login kro"))
    }

    @Test fun addendumScrapedCleanAndSourceHonest() {
        val dirty = "Sign in AI Mode All Videos Images Forums News Shopping Search Results Thinking Web results flow99.in"
        assertEquals("", PhoneReport2020Policy.cleanScrapedSnippet(dirty))
        val clean = PhoneReport2020Policy.cleanScrapedSnippet(
            "Flow99 WhatsApp automation platform hai, pricing 499 rupaye mahina se shuru hai.")
        assertTrue(clean.contains("Flow99"))
        assertTrue(PhoneReport2020Policy.sourceLabel("scraped").contains("grounded jawab nahi"))
        assertTrue(PhoneReport2020Policy.sourceLabel("ai_mode").contains("AI Mode"))
    }

    @Test fun addendumSlotFollowUpYaad() {
        var slots = PhoneReport2020Policy.extractSlots("koi v comedy video chalao")
        assertEquals("comedy", slots.topic)
        assertEquals("comedy video chalao",
            PhoneReport2020Policy.resolveSlotFollowUp("jo bole the", slots))
        assertEquals("comedy video chalao",
            PhoneReport2020Policy.resolveSlotFollowUp("video chalao", slots))
        slots = PhoneReport2020Policy.extractSlots("Purnea se patna ka train dekho kl", slots)
        assertEquals("purnea", slots.from)
        assertEquals("patna", slots.to)
        assertEquals("kal", slots.whenText)
        assertNull(PhoneReport2020Policy.resolveSlotFollowUp(
            "jo bole the", PhoneReport2020Policy.Slots()))
    }
}
