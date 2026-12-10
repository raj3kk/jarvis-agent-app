package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualDisplayPolicyTest {

    @Test fun apiBelow26IsNotViable() {
        val a = VirtualDisplayPolicy.assess(25, shizukuReady = false)
        assertEquals(VirtualDisplayPolicy.Verdict.NOT_VIABLE, a.verdict)
        assertFalse(a.separateFocus)
    }

    @Test fun api26To33IsViableWithoutSeparateFocus() {
        val a = VirtualDisplayPolicy.assess(33, shizukuReady = false)
        assertEquals(VirtualDisplayPolicy.Verdict.OWN_WEBVIEW_VIABLE, a.verdict)
        assertFalse(a.separateFocus)
        assertTrue(a.notes.any { it.contains("no separate focus") })
    }

    @Test fun api34HasSeparateFocus() {
        val a = VirtualDisplayPolicy.assess(34, shizukuReady = false)
        assertEquals(VirtualDisplayPolicy.Verdict.OWN_WEBVIEW_VIABLE, a.verdict)
        assertTrue(a.separateFocus)
        assertTrue(a.notes.any { it.contains("separate focus") })
    }

    @Test fun shizukuNamesTheThirdPartyCandidate() {
        val a = VirtualDisplayPolicy.assess(34, shizukuReady = true)
        assertTrue(a.notes.any { it.contains("am start --display") })
        val b = VirtualDisplayPolicy.assess(34, shizukuReady = false)
        assertTrue(b.notes.any { it.contains("wireless-debug pairing") })
    }

    @Test fun trustedFlagIsNeverAttempted() {
        val a = VirtualDisplayPolicy.assess(34, shizukuReady = true)
        assertTrue(a.notes.any { it.contains("TRUSTED") && it.contains("never attempted") })
    }

    @Test fun handsBoundaryIsStated() {
        val a = VirtualDisplayPolicy.assess(34, shizukuReady = true)
        assertTrue(a.notes.any { it.contains("EYES") && it.contains("HANDS") })
    }
}
