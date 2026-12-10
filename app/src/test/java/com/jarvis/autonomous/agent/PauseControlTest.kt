package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseControlTest {

    @Test fun `pause halts new starts and is idempotent`() {
        val (s1, d1) = PauseControl.requestPause(PauseControl.PauseState(), 1000L)
        assertEquals(PauseControl.PauseDecision.PauseNow, d1)
        assertFalse(PauseControl.mayStart(s1))
        assertTrue(PauseControl.mustHalt(s1))
        val (_, d2) = PauseControl.requestPause(s1, 2000L)
        assertEquals(PauseControl.PauseDecision.NoAction, d2)
    }

    @Test fun `resume is idempotent`() {
        val (s1, _) = PauseControl.requestPause(PauseControl.PauseState(), 1000L)
        val (s2, d) = PauseControl.requestResume(s1)
        assertEquals(PauseControl.PauseDecision.ResumeNow, d)
        assertTrue(PauseControl.mayStart(s2))
        val (_, d2) = PauseControl.requestResume(s2)
        assertEquals(PauseControl.PauseDecision.NoAction, d2)
    }

    @Test fun `skipped schedules count but are never back-filled`() {
        val (s1, _) = PauseControl.requestPause(PauseControl.PauseState(), 1000L)
        val s2 = PauseControl.skipSchedule(s1)
        val s3 = PauseControl.skipSchedule(s2)
        assertEquals(2, s3.skippedScheduleCount)
        assertTrue(PauseControl.resumeLine(s3).contains("2 schedules"))
        assertTrue(PauseControl.resumeLine(s3).contains("back-fill nahi hote"))
    }

    @Test fun `skipSchedule does nothing when not paused`() {
        val s = PauseControl.skipSchedule(PauseControl.PauseState())
        assertEquals(0, s.skippedScheduleCount)
    }

    @Test fun `resume line without skips names the restart`() {
        val (s1, _) = PauseControl.requestPause(PauseControl.PauseState(), 1000L)
        val (s2, _) = PauseControl.requestResume(s1)
        assertTrue(PauseControl.resumeLine(s2).contains("dobara ON"))
    }
}
