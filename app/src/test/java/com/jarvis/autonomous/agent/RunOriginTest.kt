package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunOriginTest {

    @Test fun `trigger cannot pay send-new delete security schedule or post`() {
        val caps = RunOrigin.capabilitiesFor(RunOrigin.Origin.TRIGGER)
        assertFalse(caps.mayPay)
        assertFalse(caps.maySendToNewRecipient)
        assertFalse(caps.mayDelete)
        assertFalse(caps.mayChangeSecurity)
        assertFalse(caps.mayCreateSchedule)
        assertFalse(caps.mayPost)
    }

    @Test fun `ui can do everything (per-action approvals still apply in the engine)`() {
        val caps = RunOrigin.capabilitiesFor(RunOrigin.Origin.UI)
        assertTrue(caps.mayPay)
        assertTrue(caps.maySendToNewRecipient)
        assertTrue(caps.mayDelete)
        assertTrue(caps.mayCreateSchedule)
        assertTrue(caps.mayPost)
    }

    @Test fun `channel can only create and manage schedules`() {
        val caps = RunOrigin.capabilitiesFor(RunOrigin.Origin.CHANNEL)
        assertTrue(caps.mayCreateSchedule)
        assertFalse(caps.mayPay)
        assertFalse(caps.maySendToNewRecipient)
        assertFalse(caps.mayDelete)
        assertFalse(caps.mayPost)
    }

    @Test fun `child can send to a named recipient but cannot pay or schedule`() {
        val caps = RunOrigin.capabilitiesFor(RunOrigin.Origin.CHILD)
        assertTrue(caps.maySendToNewRecipient)
        assertFalse(caps.mayPay)
        assertFalse(caps.mayCreateSchedule)
        assertFalse(caps.mayDelete)
    }

    @Test fun `allowed denies pay on a trigger run`() {
        assertFalse(RunOrigin.allowed(RunOrigin.Origin.TRIGGER, RunOrigin.NeedKind.PAY))
        assertTrue(RunOrigin.allowed(RunOrigin.Origin.UI, RunOrigin.NeedKind.PAY))
        assertTrue(RunOrigin.allowed(RunOrigin.Origin.CHANNEL, RunOrigin.NeedKind.CREATE_SCHEDULE))
    }

    @Test fun `parkReason names the missing capability`() {
        assertTrue(
            RunOrigin.parkReason(RunOrigin.Origin.TRIGGER, RunOrigin.NeedKind.PAY)
                .contains("cannot pay")
        )
    }

    @Test fun `unknown origin string parses to strictest`() {
        assertEquals(RunOrigin.Origin.TRIGGER, RunOrigin.parseOrigin("mystery"))
        assertEquals(RunOrigin.Origin.UI, RunOrigin.parseOrigin("ui"))
        assertEquals(RunOrigin.Attendance.UNATTENDED, RunOrigin.parseAttendance("mystery"))
    }
}
