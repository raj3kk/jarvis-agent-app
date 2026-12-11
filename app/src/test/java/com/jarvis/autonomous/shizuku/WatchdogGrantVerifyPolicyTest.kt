package com.jarvis.autonomous.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchdogGrantVerifyPolicyTest {

    private val pmOk = "Package com.jarvis.autonomous has android.permission.WRITE_SECURE_SETTINGS"
    private val opsOk = "ACCESS_RESTRICTED_SETTINGS: allow"

    @Test fun `both read-backs pass means granted`() {
        val v = WatchdogGrantVerifyPolicy.verify(pmOk, opsOk)
        assertTrue(v.granted)
        assertTrue(v.writeSecureSettingsGranted)
        assertTrue(v.restrictedSettingsAllowed)
        assertEquals("", v.failureReason)
    }

    @Test fun `pm read-back failing means not granted`() {
        val v = WatchdogGrantVerifyPolicy.verify(
            "Package com.jarvis.autonomous does not have android.permission.WRITE_SECURE_SETTINGS",
            opsOk
        )
        assertFalse(v.granted)
        assertFalse(v.writeSecureSettingsGranted)
        assertTrue(v.failureReason.contains("WRITE_SECURE_SETTINGS"))
    }

    @Test fun `appops deny means not granted`() {
        val v = WatchdogGrantVerifyPolicy.verify(pmOk, "ACCESS_RESTRICTED_SETTINGS: deny")
        assertFalse(v.granted)
        assertFalse(v.restrictedSettingsAllowed)
    }

    @Test fun `unparseable output is never assumed granted`() {
        val v = WatchdogGrantVerifyPolicy.verify("", "")
        assertFalse(v.granted)
    }

    @Test fun `fallback line names the retry`() {
        assertTrue(WatchdogGrantVerifyPolicy.fallbackLine().contains("dobara"))
    }

    // 1.67.0 (S1.3): three-read-back form from the keep-alive slice.
    @Test fun `all three reads agree means granted`() {
        val v = WatchdogGrantVerifyPolicy.verify("granted=true", "ACCESS_RESTRICTED_SETTINGS: allow", true)
        assertTrue(v.granted)
    }

    @Test fun `denied permission does not verify and detail names it`() {
        val v = WatchdogGrantVerifyPolicy.verify("granted=false", "ACCESS_RESTRICTED_SETTINGS: allow", true)
        assertFalse(v.granted)
        assertTrue(v.detail.contains("granted=false"))
    }

    @Test fun `denied appop or failed settings read does not verify`() {
        assertFalse(WatchdogGrantVerifyPolicy.verify("granted=true", "ACCESS_RESTRICTED_SETTINGS: default", true).granted)
        assertFalse(WatchdogGrantVerifyPolicy.verify("granted=true", "Uid mode: allow", false).granted)
        assertFalse(WatchdogGrantVerifyPolicy.verify("", "", false).granted)
    }

    @Test fun `fallback is re-run wizard when not granted and null when granted`() {
        assertEquals(WatchdogGrantVerifyPolicy.Fallback.RE_RUN_WIZARD, WatchdogGrantVerifyPolicy.fallbackFor(false))
        assertNull(WatchdogGrantVerifyPolicy.fallbackFor(true))
    }

    @Test fun `appopAllowed matches the extra-grant pattern`() {
        assertTrue(WatchdogGrantVerifyPolicy.appopAllowed("Uid mode: allow"))
        assertFalse(WatchdogGrantVerifyPolicy.appopAllowed("Uid mode: deny"))
        assertFalse(WatchdogGrantVerifyPolicy.appopAllowed("Uid mode: default"))
    }
}
