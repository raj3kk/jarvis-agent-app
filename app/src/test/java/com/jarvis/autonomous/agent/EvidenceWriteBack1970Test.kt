package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.97.0: browser evidence write-back (1.93 caveat). */
class EvidenceWriteBack1970Test {

    private val now = 1_700_000_000_000L

    private fun task(step: String = "open-page", updatedMs: Long = now) =
        ActiveTask1910.ActiveTask(
            site = "flow99", host = "flow99.in",
            startUrl = "https://flow99.in", action = "login",
            step = step, updatedMs = updatedMs
        )

    @Test fun hostMatchWritesBackAndAdvancesStep() {
        val out = EvidenceWriteBack1970.withEvidence(
            task(), "https://flow99.in/login", "Login — Flow99", now
        )
        assertNotNull(out)
        assertEquals("https://flow99.in/login", out!!.evidenceUrl)
        assertEquals("Login — Flow99", out.evidenceTitle)
        assertEquals("method", out.step)
        assertTrue(EvidenceWriteBack1970.claimAllowed(out))
    }

    @Test fun subdomainCountsOtherSiteNever() {
        assertNotNull(EvidenceWriteBack1970.withEvidence(
            task(), "https://app.flow99.in/dashboard", "", now))
        assertNull(EvidenceWriteBack1970.withEvidence(
            task(), "https://example.com/login", "", now))
        assertNull(EvidenceWriteBack1970.withEvidence(
            task(), "https://flow99.in.evil.com/login", "", now))
        assertNull(EvidenceWriteBack1970.withEvidence(
            task(), "https://notflow99.in/login", "", now))
    }

    @Test fun queryAndFragmentStrippedNoTokenLeak() {
        val out = EvidenceWriteBack1970.withEvidence(
            task(), "https://flow99.in/login?token=secret123&otp=456789#x",
            "", now
        )
        assertEquals("https://flow99.in/login", out!!.evidenceUrl)
        assertFalse(out.evidenceUrl.contains("secret"))
        assertFalse(out.evidenceUrl.contains("456789"))
    }

    @Test fun blankAndSearchPagesAreNotEvidence() {
        assertNull(EvidenceWriteBack1970.withEvidence(
            task(), "about:blank", "", now))
        assertNull(EvidenceWriteBack1970.withEvidence(
            task(), "https://www.google.com/search?q=flow99", "", now))
        assertNull(EvidenceWriteBack1970.withEvidence(task(), "", "", now))
    }

    @Test fun staleTaskAcceptsNoEvidence() {
        val stale = task(updatedMs = now - ActiveTask1910.TTL_MS - 1)
        assertNull(EvidenceWriteBack1970.withEvidence(
            stale, "https://flow99.in/login", "", now))
    }

    @Test fun otpStepNeverDowngraded() {
        val out = EvidenceWriteBack1970.withEvidence(
            task(step = "otp-entry"), "https://flow99.in/login", "", now
        )
        assertEquals("otp-entry", out!!.step)
    }

    @Test fun claimGateNeedsSaboot() {
        assertFalse(EvidenceWriteBack1970.claimAllowed(task()))
        assertFalse(EvidenceWriteBack1970.claimAllowed(null))
    }

    @Test fun statusReplyUsesWrittenEvidence() {
        // The 1.93 caveat end-to-end: after write-back, "kya hua"
        // answers with the verified URL instead of "confirm nahi".
        val withEv = EvidenceWriteBack1970.withEvidence(
            task(), "https://flow99.in/login", "Login", now
        )!!
        val res = ActiveTask1910.resolve("kya hua", withEv, now + 1000)
        assertTrue(res is ActiveTask1910.Resolution.Reply)
        val line = (res as ActiveTask1910.Resolution.Reply).line
        assertTrue(line.contains("https://flow99.in/login"))
        assertFalse(line.contains("confirm nahi hua"))
    }
}
