package com.jarvis.autonomous.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — WatchdogReapply (§5.4): the app-side watchdog.
 *
 * JVM-runnable surface: the pure merge rule — the component
 * string and the colon-list merge that [WatchdogReapply]
 * writes with. The rule is the safety core (only OUR entry is
 * ever added; another app's entry is never touched), so it is
 * tested here in full. The Settings write itself needs a
 * device (WRITE_SECURE_SETTINGS grant + Settings.Secure) —
 * CI / phone only.
 */
class WatchdogReapplyTest {

    private val component = "com.jarvis.autonomous/com.jarvis.autonomous.service.JarvisAccessibilityService"

    @Test fun `component string is package plus service class`() {
        val built = WatchdogReapply.componentFor("com.jarvis.autonomous")
        assertEquals(component, built)
    }

    @Test fun `empty list gains only our entry`() {
        assertEquals(component, WatchdogReapply.mergeServiceEntry("", component))
    }

    @Test fun `other apps entries are preserved in order`() {
        val current = "com.talkback/com.talkback.Service:com.other/com.other.Service"
        assertEquals(
            "$current:$component",
            WatchdogReapply.mergeServiceEntry(current, component)
        )
    }

    @Test fun `already listed returns null — nothing is written`() {
        assertNull(WatchdogReapply.mergeServiceEntry(component, component))
        assertNull(
            WatchdogReapply.mergeServiceEntry("com.other/com.other.Service:$component", component)
        )
    }

    @Test fun `already listed matches case-insensitively`() {
        assertNull(
            WatchdogReapply.mergeServiceEntry(
                "COM.JARVIS.AUTONOMOUS/COM.JARVIS.AUTONOMOUS.SERVICE.JARVISACCESSIBILITYSERVICE",
                component
            )
        )
    }

    @Test fun `blank segments are dropped, never kept as empty entries`() {
        val merged = WatchdogReapply.mergeServiceEntry("com.other/com.other.Service::", component)
        assertEquals("com.other/com.other.Service:$component", merged)
        assertTrue(!merged!!.contains("::"))
    }

    // 1.67.0 (S1.4): the nullable-read merge from the keep-alive slice.
    @Test fun `null read means write nothing`() {
        assertNull(WatchdogReapply.mergeEnabledServices(null, component))
    }

    @Test fun `blank or null-string read becomes just our entry`() {
        assertEquals(component, WatchdogReapply.mergeEnabledServices("", component))
        assertEquals(component, WatchdogReapply.mergeEnabledServices("   ", component))
        assertEquals(component, WatchdogReapply.mergeEnabledServices("null", component))
    }

    @Test fun `append-only merge preserves other entries and already-listed is unchanged`() {
        val other = "com.example.other/com.example.other.Service"
        assertEquals("$other:$component", WatchdogReapply.mergeEnabledServices(other, component))
        assertEquals("$other:$component", WatchdogReapply.mergeEnabledServices("$other:$component", component))
        assertEquals(component.uppercase(), WatchdogReapply.mergeEnabledServices(component.uppercase(), component))
    }

    @Test fun `a partial name match is not a match`() {
        // "JarvisAccessibilityService2" must not count as listed.
        val lookalike = "com.jarvis.autonomous/com.jarvis.autonomous.service.JarvisAccessibilityService2"
        assertEquals(
            "$lookalike:$component",
            WatchdogReapply.mergeServiceEntry(lookalike, component)
        )
    }
}
