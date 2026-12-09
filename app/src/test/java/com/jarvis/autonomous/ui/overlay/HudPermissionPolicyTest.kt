package com.jarvis.autonomous.ui.overlay

import com.jarvis.autonomous.data.HudPermissionAnswer
import com.jarvis.autonomous.data.HudPermissionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 1.38.0 — pure JVM tests for the HUD permission channel. No Android,
 * no I/O.
 */
class HudPermissionPolicyTest {

    @Test
    fun browserOpenKeyIsPerHost() {
        assertEquals(
            "browser.open:example.com",
            HudPermissionPolicy.browserOpenKey("https://www.example.com/page?q=1")
        )
        assertEquals(
            "browser.open:example.com",
            HudPermissionPolicy.browserOpenKey("https://example.com/other")
        )
        // Same host, different paths -> same key (one grant covers
        // the host, not one URL).
        assertEquals(
            HudPermissionPolicy.browserOpenKey("https://example.com/a"),
            HudPermissionPolicy.browserOpenKey("https://example.com/b")
        )
    }

    @Test
    fun browserOpenKeyNormalisesCaseAndPort() {
        assertEquals(
            "browser.open:example.com",
            HudPermissionPolicy.browserOpenKey("HTTPS://WWW.EXAMPLE.COM:8080/x")
        )
    }

    @Test
    fun differentHostsGetDifferentKeys() {
        assertNotEquals(
            HudPermissionPolicy.browserOpenKey("https://example.com/"),
            HudPermissionPolicy.browserOpenKey("https://other.com/")
        )
    }

    @Test
    fun androidKeyIsPerPermission() {
        assertEquals(
            "android:android.permission.RECORD_AUDIO",
            HudPermissionPolicy.androidKey("android.permission.RECORD_AUDIO")
        )
        assertNotEquals(
            HudPermissionPolicy.androidKey("android.permission.RECORD_AUDIO"),
            HudPermissionPolicy.androidKey("android.permission.CAMERA")
        )
    }

    @Test
    fun browserOpenRequestCarriesUrlAsDetail() {
        val req = HudPermissionPolicy.browserOpenRequest("https://example.com/page")
        assertEquals(HudPermissionKind.BROWSER_OPEN, req.kind)
        assertEquals("browser.open:example.com", req.key)
        assertEquals("https://example.com/page", req.detail)
        assertEquals("Ye page kholun?", req.title)
    }

    @Test
    fun androidRequestCarriesPermissionAsDetail() {
        val req = HudPermissionPolicy.androidRequest(
            "android.permission.RECORD_AUDIO", "Mic"
        )
        assertEquals(HudPermissionKind.ANDROID, req.kind)
        assertEquals("android:android.permission.RECORD_AUDIO", req.key)
        assertEquals("android.permission.RECORD_AUDIO", req.detail)
        assertEquals("Mic permission chahiye", req.title)
    }

    @Test
    fun answersAreThreeDistinctOptions() {
        val answers = HudPermissionAnswer.values()
        assertEquals(3, answers.size)
        assertEquals(HudPermissionAnswer.ALLOW_ONCE, answers[0])
        assertEquals(HudPermissionAnswer.ALLOW_ALL_TIME, answers[1])
        assertEquals(HudPermissionAnswer.DENY, answers[2])
    }
}
