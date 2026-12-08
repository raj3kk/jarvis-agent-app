package com.jarvis.autonomous.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.jarvis.autonomous.shizuku.ExtraGrantVerifyPolicy.FallbackAction

/**
 * 1.36.15 — unit tests for the PURE Extra-grant verify + fallback
 * policy. No phone, no Shizuku, no Android API — every input is a
 * plain value. The first test is the exact user phone report
 * (2026-12-08 ~19:55 IST): appop "default" + 0 entries must fail,
 * and appop "allow" + 0 entries must PASS (the old code failed
 * that case — the usage-count gate false-negatived on a real grant
 * with lagging data).
 */
class ExtraGrantVerifyPolicyTest {

    @Test
    fun usageAccessScreenshotCaseFails() {
        // The exact read-back from the user's screenshot.
        assertFalse(
            ExtraGrantVerifyPolicy.usageAccessPassed("GET_USAGE_STATS: default")
        )
        assertEquals(
            "verify: appop=[GET_USAGE_STATS: default] usageEntries=0",
            ExtraGrantVerifyPolicy.usageAccessDetail("GET_USAGE_STATS: default", 0)
        )
    }

    @Test
    fun usageAccessAllowWithZeroEntriesPasses() {
        // Fresh grant, data not aggregated yet — the old
        // `usageCount > 0` gate failed this; the grant is real.
        assertTrue(
            ExtraGrantVerifyPolicy.usageAccessPassed("GET_USAGE_STATS: allow")
        )
        assertTrue(
            ExtraGrantVerifyPolicy.usageAccessDetail("GET_USAGE_STATS: allow", 0)
                .contains("grant lag gaya hai")
        )
    }

    @Test
    fun usageAccessAllowWithEntriesPasses() {
        assertTrue(
            ExtraGrantVerifyPolicy.usageAccessPassed("GET_USAGE_STATS: allow")
        )
        assertTrue(
            ExtraGrantVerifyPolicy.usageAccessDetail("GET_USAGE_STATS: allow", 5)
                .contains("5 entries")
        )
    }

    @Test
    fun usageAccessAllowWithExtraFieldsPasses() {
        // `cmd appops get` appends time/duration fields after the mode.
        assertTrue(
            ExtraGrantVerifyPolicy.usageAccessPassed(
                "GET_USAGE_STATS: allow; time=+2h3m ago; duration=+5m"
            )
        )
    }

    @Test
    fun usageAccessEmptyOutputFails() {
        assertFalse(ExtraGrantVerifyPolicy.usageAccessPassed(""))
        assertFalse(ExtraGrantVerifyPolicy.usageAccessPassed("null"))
    }

    @Test
    fun writeSettingsNeedsBothAppopAndCanWrite() {
        assertTrue(
            ExtraGrantVerifyPolicy.writeSettingsPassed("WRITE_SETTINGS: allow", true)
        )
        // Appop allow but canWrite() false — the app cannot actually
        // write settings yet.
        assertFalse(
            ExtraGrantVerifyPolicy.writeSettingsPassed("WRITE_SETTINGS: allow", false)
        )
        // canWrite() true but appop not allow — inconsistent, fail.
        assertFalse(
            ExtraGrantVerifyPolicy.writeSettingsPassed("WRITE_SETTINGS: default", true)
        )
        assertFalse(
            ExtraGrantVerifyPolicy.writeSettingsPassed("WRITE_SETTINGS: default", false)
        )
    }

    @Test
    fun writeSettingsFailureDetailNamesFallback() {
        val detail = ExtraGrantVerifyPolicy.writeSettingsDetail(
            "WRITE_SETTINGS: default", false
        )
        assertTrue(detail.contains("verify failed"))
        assertTrue(detail.contains("Settings se ek baar allow karo"))
    }

    @Test
    fun writeSettingsSuccessDetail() {
        assertEquals(
            "WRITE_SETTINGS allow — Settings.System.canWrite = true",
            ExtraGrantVerifyPolicy.writeSettingsDetail("WRITE_SETTINGS: allow", true)
        )
    }

    @Test
    fun fallbackForFailedUsageAccess() {
        assertEquals(
            FallbackAction.USAGE_ACCESS_SETTINGS,
            ExtraGrantVerifyPolicy.fallbackFor("Usage access", false)
        )
    }

    @Test
    fun fallbackForFailedWriteSettings() {
        assertEquals(
            FallbackAction.MANAGE_WRITE_SETTINGS,
            ExtraGrantVerifyPolicy.fallbackFor("Modify system settings", false)
        )
    }

    @Test
    fun fallbackForPassedStepsIsNull() {
        assertNull(ExtraGrantVerifyPolicy.fallbackFor("Usage access", true))
        assertNull(
            ExtraGrantVerifyPolicy.fallbackFor("Modify system settings", true)
        )
    }

    @Test
    fun fallbackForOtherStepsIsNull() {
        assertNull(ExtraGrantVerifyPolicy.fallbackFor("Accessibility ON", false))
        assertNull(ExtraGrantVerifyPolicy.fallbackFor("Auto-revoke OFF", false))
        assertNull(ExtraGrantVerifyPolicy.fallbackFor("", false))
    }
}
