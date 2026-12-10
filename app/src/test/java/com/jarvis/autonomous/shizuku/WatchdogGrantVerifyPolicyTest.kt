package com.jarvis.autonomous.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
