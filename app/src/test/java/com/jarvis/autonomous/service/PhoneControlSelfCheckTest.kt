package com.jarvis.autonomous.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneControlSelfCheckTest {

    private fun passing() = PhoneControlSelfCheck.Snapshot(
        apiLevel = 35,
        wirelessDebuggingPaired = true,
        wirelessDebuggingPortFound = true,
        helperAlive = true,
        helperUid2000 = true,
        displayId = 7,
        displayTrusted = true,
        displayDegradedReason = "",
        accessibilityOn = true,
        accessibilityBound = true,
        watchdogGrantHeld = true,
        restrictedSettingsAllowed = true,
        batteryUnrestricted = true,
        fgsAlive = true
    )

    @Test fun `nine lines all pass when everything is up`() {
        val report = PhoneControlSelfCheck.evaluate(passing())
        assertEquals(9, report.lines.size)
        assertTrue(report.allPass)
        assertTrue(report.wizardReady)
        assertTrue(report.failedLines.isEmpty())
    }

    @Test fun `not paired fails line 2 and the wizard is not ready`() {
        val report = PhoneControlSelfCheck.evaluate(passing().copy(wirelessDebuggingPaired = false))
        assertFalse(report.allPass)
        assertFalse(report.wizardReady)
        assertEquals(2, report.failedLines.first().number)
        assertTrue(report.failedLines.first().detail.contains("Pair nahi hua"))
    }

    @Test fun `a degraded display fails line 4 with the reason`() {
        val report = PhoneControlSelfCheck.evaluate(
            passing().copy(displayTrusted = false, displayDegradedReason = "trusted flags refused")
        )
        assertEquals(4, report.failedLines.first().number)
        assertTrue(report.failedLines.first().detail.contains("trusted flags refused"))
    }

    @Test fun `android below 14 fails line 1`() {
        val report = PhoneControlSelfCheck.evaluate(passing().copy(apiLevel = 33))
        assertEquals(1, report.failedLines.first().number)
    }

    @Test fun `a missing watchdog grant fails line 6 only`() {
        val report = PhoneControlSelfCheck.evaluate(passing().copy(watchdogGrantHeld = false))
        assertEquals(listOf(6), report.failedLines.map { it.number })
        // Lines 1-5 still pass, so the wizard gate itself is green.
        assertTrue(report.wizardReady)
    }
}
