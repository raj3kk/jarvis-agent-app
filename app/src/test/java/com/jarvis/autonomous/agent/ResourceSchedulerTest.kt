package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceSchedulerTest {

    @Test fun `first run takes the app, second is held by other`() {
        var state = ResourceScheduler.SchedulerState()
        val (s1, first) = ResourceScheduler.takeApp(state, "com.whatsapp", "run-a")
        state = s1
        assertTrue(first is ResourceScheduler.AppTake.Granted)
        val (_, second) = ResourceScheduler.takeApp(state, "com.whatsapp", "run-b")
        assertTrue(second is ResourceScheduler.AppTake.HeldByOther)
        assertEquals("run-a", (second as ResourceScheduler.AppTake.HeldByOther).holderRunId)
    }

    @Test fun `re-take by the holder grants`() {
        var state = ResourceScheduler.SchedulerState()
        val (s1, _) = ResourceScheduler.takeApp(state, "com.whatsapp", "run-a")
        val (_, again) = ResourceScheduler.takeApp(s1, "com.whatsapp", "run-a")
        assertTrue(again is ResourceScheduler.AppTake.Granted)
    }

    @Test fun `releaseRun frees the app and the clipboard`() {
        var state = ResourceScheduler.SchedulerState()
        val (s1, _) = ResourceScheduler.takeApp(state, "com.whatsapp", "run-a")
        val (s2, clip) = ResourceScheduler.takeClipboard(s1, "run-a")
        assertTrue(clip)
        state = ResourceScheduler.releaseRun(s2, "run-a")
        val (_, take) = ResourceScheduler.takeApp(state, "com.whatsapp", "run-b")
        assertTrue(take is ResourceScheduler.AppTake.Granted)
        val (_, clip2) = ResourceScheduler.takeClipboard(state, "run-b")
        assertTrue(clip2)
    }

    @Test fun `clipboard lock refuses a second holder`() {
        var state = ResourceScheduler.SchedulerState()
        val (s1, first) = ResourceScheduler.takeClipboard(state, "run-a")
        assertTrue(first)
        val (_, second) = ResourceScheduler.takeClipboard(s1, "run-b")
        assertFalse(second)
    }

    @Test fun `held message names the package and the holder`() {
        val msg = ResourceScheduler.heldMessage("com.whatsapp", "run-a")
        assertTrue(msg.contains("com.whatsapp"))
        assertTrue(msg.contains("run-a"))
        assertTrue(msg.contains("app_in_use_by_other_task"))
    }
}
