package com.jarvis.autonomous.browser

import com.jarvis.autonomous.data.CaptchaAssistState
import com.jarvis.autonomous.data.CaptchaSource
import com.jarvis.autonomous.data.CaptchaStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (d): captcha HUD surfacing tests.
 */
class CaptchaHudSurfacePolicyTest {

    private fun state(
        taskId: String = "bt-abc",
        status: CaptchaStatus = CaptchaStatus.ACTIVE,
        assistCount: Int = 1,
        challengeType: String = "recaptcha_grid"
    ) = CaptchaAssistState(
        taskId = taskId, site = "example.com", taskName = "Browser task: example.com",
        url = "https://example.com/login", screenshotB64 = null, receivedAtMs = 12345L,
        status = status, source = CaptchaSource.LOCAL_WEBVIEW,
        assistCount = assistCount, challengeType = challengeType
    )

    @Test
    fun `active challenge surfaces once`() {
        assertTrue(CaptchaHudSurfacePolicy.shouldSurface(state(), emptySet()))
    }

    @Test
    fun `already-surfaced task does not surface again`() {
        assertFalse(CaptchaHudSurfacePolicy.shouldSurface(state(), setOf("bt-abc")))
    }

    @Test
    fun `non-active statuses never surface`() {
        for (status in listOf(CaptchaStatus.SOLVED, CaptchaStatus.ABORTED, CaptchaStatus.TIMED_OUT, CaptchaStatus.SOLVING)) {
            assertFalse(
                "status $status must not surface",
                CaptchaHudSurfacePolicy.shouldSurface(state(status = status), emptySet())
            )
        }
    }

    @Test
    fun `fourth assist never surfaces (3-assist budget)`() {
        assertFalse(CaptchaHudSurfacePolicy.shouldSurface(state(assistCount = 4), emptySet()))
        assertTrue(CaptchaHudSurfacePolicy.shouldSurface(state(assistCount = 3), emptySet()))
    }

    @Test
    fun `never-auto types surface too (surfacing is human-assist)`() {
        for (type in listOf("slider", "geetest", "turnstile", "recaptcha_v3", "")) {
            assertTrue(
                "type '$type' must surface",
                CaptchaHudSurfacePolicy.shouldSurface(state(challengeType = type), emptySet())
            )
        }
    }

    @Test
    fun `payload maps onto the HUD request shape`() {
        val payload = CaptchaHudSurfacePolicy.build(state())!!
        assertEquals("captcha", payload.hudKind)
        assertEquals("captcha:bt-abc", payload.hudKey)
        assertEquals("Captcha — example.com", payload.hudTitle)
        assertTrue(payload.hudDetail.contains("ek baar solve karo"))
        assertEquals("Captcha — example.com par madad chahiye", CaptchaHudSurfacePolicy.pillLine(payload))
    }

    @Test
    fun `payload JSON round-trips`() {
        val payload = CaptchaHudSurfacePolicy.build(state())!!
        val json = CaptchaHudSurfacePolicy.toJson(payload)
        val back = CaptchaHudSurfacePolicy.fromJson(json)
        assertNotNull(back)
        assertEquals(payload, back)
        assertNull(CaptchaHudSurfacePolicy.fromJson("{bad"))
        assertNull(CaptchaHudSurfacePolicy.fromJson(null))
    }

    @Test
    fun `build returns null without task or site`() {
        assertNull(CaptchaHudSurfacePolicy.build(state(taskId = "")))
        assertNull(
            CaptchaHudSurfacePolicy.build(
                state().copy(site = "")
            )
        )
    }
}
