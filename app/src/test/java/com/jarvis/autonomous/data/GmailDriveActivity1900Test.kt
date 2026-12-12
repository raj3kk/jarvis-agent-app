package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.90.0-PRO (vc155) — Gmail/Drive imaandaar gate, unified
 * Activity merge/filter, WS reconnect policy (hello_timeout
 * terminal nahi, half-open deadline, jitter backoff),
 * background imaandaari, billing gated. Pure JVM.
 */
class GmailDriveActivity1900Test {

    @Test
    fun querySaafAurCap() {
        assertEquals("invoice 2026",
            GmailDriveActivity.cleanQuery("  invoice\n  2026  "))
        assertEquals(200, GmailDriveActivity.cleanQuery("x".repeat(500)).length)
        assertEquals("", GmailDriveActivity.cleanQuery("   "))
        assertEquals(10, GmailDriveActivity.clampGmailResults(99))
        assertEquals(1, GmailDriveActivity.clampDriveResults(0))
        assertEquals(50, GmailDriveActivity.clampDriveResults(99))
    }

    @Test
    fun googleConnectedSirfAsalPar() {
        assertEquals(GmailDriveActivity.GoogleState.CONNECTED,
            GmailDriveActivity.googleState(true, true, true))
        assertEquals(GmailDriveActivity.GoogleState.NOT_CONNECTED,
            GmailDriveActivity.googleState(true, false, true))
        assertEquals(GmailDriveActivity.GoogleState.NOT_CONFIGURED,
            GmailDriveActivity.googleState(true, false, false))
        // Jawab hi nahi mila to connected kabhi nahi.
        assertEquals(GmailDriveActivity.GoogleState.UNKNOWN,
            GmailDriveActivity.googleState(false, true, true))
        assertNull(GmailDriveActivity.searchGate(
            GmailDriveActivity.GoogleState.CONNECTED))
        assertNotNull(GmailDriveActivity.searchGate(
            GmailDriveActivity.GoogleState.NOT_CONNECTED))
        assertTrue(GmailDriveActivity.googleStateLine(
            GmailDriveActivity.GoogleState.NOT_CONNECTED, null)
            .contains("connect nahi hai"))
    }

    private fun item(
        kind: GmailDriveActivity.ActivityKind, id: String,
        at: Long, open: Boolean
    ) = GmailDriveActivity.ActivityItem(kind, id, "T-$id", "d", "s", at, open)

    @Test
    fun activityMergeKhulePehleNayaPehleDuplicateNahi() {
        val merged = GmailDriveActivity.mergeActivity(listOf(
            item(GmailDriveActivity.ActivityKind.GOAL, "g1", 100, false),
            item(GmailDriveActivity.ActivityKind.TASK, "t1", 200, true),
            item(GmailDriveActivity.ActivityKind.TASK, "t1", 300, true),
            item(GmailDriveActivity.ActivityKind.WATCH, "w1", 400, true),
            item(GmailDriveActivity.ActivityKind.TRACKING, "", 500, true)
        ))
        assertEquals(listOf("w1", "t1", "g1"), merged.map { it.id })
        assertEquals(1, GmailDriveActivity.filterActivity(
            merged, GmailDriveActivity.ActivityKind.TASK).size)
        assertEquals(3, GmailDriveActivity.filterActivity(merged, null).size)
        val counts = GmailDriveActivity.activityCounts(merged)
        assertEquals(1, counts[GmailDriveActivity.ActivityKind.GOAL])
        assertEquals(0, counts[GmailDriveActivity.ActivityKind.AUTOMATION])
        assertTrue(GmailDriveActivity.activitySummaryLine(emptyList())
            .contains("koi activity nahi"))
    }

    @Test
    fun wsTerminalSirfAsliAuthBandish() {
        // Root cause: hello_timeout pehle 1 ghante terminal latch tha.
        assertFalse(GmailDriveActivity.isTerminalClose(4401, "hello_timeout"))
        assertFalse(GmailDriveActivity.isTerminalClose(4401, "stale_timestamp"))
        assertFalse(GmailDriveActivity.isTerminalClose(4401, "nonce_replay"))
        assertFalse(GmailDriveActivity.isTerminalClose(1000, "half_open"))
        assertFalse(GmailDriveActivity.isTerminalClose(1011, "error"))
        assertTrue(GmailDriveActivity.isTerminalClose(4401, "bad_signature"))
        assertTrue(GmailDriveActivity.isTerminalClose(4401, "device_disabled"))
        assertTrue(GmailDriveActivity.isTerminalClose(403, ""))
    }

    @Test
    fun backoffJitterAurHalfOpen() {
        assertEquals(4_000L, GmailDriveActivity.backoffMs(0, 0.0))
        assertEquals(6_000L, GmailDriveActivity.backoffMs(0, 1.0))
        assertTrue(GmailDriveActivity.backoffMs(99, 1.0) <= 36_000L)
        assertTrue(GmailDriveActivity.backoffMs(2, 0.5) in 16_000L..24_000L)
        assertFalse(GmailDriveActivity.isHalfOpen(1_000L, 50_000L))
        assertTrue(GmailDriveActivity.isHalfOpen(1_000L, 200_000L))
        assertFalse(GmailDriveActivity.isHalfOpen(0L, 999_999L))
    }

    @Test
    fun backgroundImaandaarLiteral247Nahi() {
        val lines = GmailDriveActivity.backgroundLines(
            GmailDriveActivity.BackgroundFacts(
                wsState = "OFFLINE", wsAttempt = 2, fgsRunning = false,
                backstopMinutes = 15, autoStartOnBoot = false,
                fcmRegistered = false, paired = false))
        val all = lines.joinToString("\n")
        assertTrue(all.contains("band hai"))
        assertTrue(all.contains("literal 24/7 ki guarantee koi app nahi"))
        assertFalse(all.contains("24/7 chalu rahega"))
    }

    @Test
    fun billingGatedVpaUnsetImaandaar() {
        val unset = GmailDriveActivity.BillingReady(
            vpaConfigured = false, activation = "gated", launch = "GATED",
            note = "VPA set nahi", gates = listOf("upi_vpa" to "not_configured"))
        assertFalse(GmailDriveActivity.canActivate(unset))
        assertTrue(GmailDriveActivity.billingLines(unset)
            .joinToString("\n").contains("set nahi hai"))
        // VPA set ho tab bhi gate band = payment band.
        val setButGated = unset.copy(vpaConfigured = true)
        assertFalse(GmailDriveActivity.canActivate(setButGated))
        val ready = GmailDriveActivity.BillingReady(
            true, "ready", "OPEN", "", emptyList())
        assertTrue(GmailDriveActivity.canActivate(ready))
        assertFalse(GmailDriveActivity.canActivate(null))
        assertTrue(GmailDriveActivity.billingLines(null)
            .joinToString("\n").contains("koi paisa mat bhejo"))
    }
}
