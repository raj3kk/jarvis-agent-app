package com.jarvis.autonomous.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (NS-4 residual): which FCM push kinds nudge the
 * foreground service awake. Pure Kotlin — runs on the JVM
 * harness and in CI.
 */
class FcmNudgeTest {

    @Test
    fun `due-job nudges the FGS`() {
        assertTrue(FcmPushPayload.needsFgsNudge("due-job"))
    }

    @Test
    fun `cron nudges the FGS`() {
        assertTrue(FcmPushPayload.needsFgsNudge("cron"))
    }

    @Test
    fun `skill_approved does not nudge`() {
        assertFalse(FcmPushPayload.needsFgsNudge("skill_approved"))
    }

    @Test
    fun `memory_push does not nudge`() {
        assertFalse(FcmPushPayload.needsFgsNudge("memory_push"))
    }

    @Test
    fun `test and unknown kinds do not nudge`() {
        assertFalse(FcmPushPayload.needsFgsNudge("test"))
        assertFalse(FcmPushPayload.needsFgsNudge("job_done"))
        assertFalse(FcmPushPayload.needsFgsNudge(""))
    }
}
