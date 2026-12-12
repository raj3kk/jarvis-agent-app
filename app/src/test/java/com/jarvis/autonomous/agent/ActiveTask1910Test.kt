package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.91.0-PRO (vc156): the 2026-12-12 export sequence, verbatim
 * turns, must stay on ONE active login task. Before: every short
 * follow-up lost context ("kahan login?", "yeh number kis cheez
 * ka hai?") and resume hijacked. Also: claim-gate, real plan,
 * browser recovery bound, section no-auto-create is pinned in
 * ChatSectionsTest.
 */
class ActiveTask1910Test {

    private var now = 1_700_000_000_000L
    private fun tick(): Long { now += 60_000L; return now }

    private fun continueTask(
        text: String,
        existing: ActiveTask1910.ActiveTask?
    ): ActiveTask1910.Resolution.Continue {
        val r = ActiveTask1910.resolve(text, existing, tick())
        assertTrue("expected Continue for '$text', got $r", r is ActiveTask1910.Resolution.Continue)
        return r as ActiveTask1910.Resolution.Continue
    }

    @Test
    fun exportLoginSequenceStaysOnOneTask() {
        // 08:45 login with email starts the task, page first.
        var c = continueTask("flow99 p login kro user@example.com email se", null)
        assertEquals("flow99", c.task.site)
        assertEquals("flow99.in", c.task.host)
        assertEquals("https://flow99.in", c.task.startUrl)
        assertEquals("user@example.com", c.task.email)
        assertTrue(c.goal.contains("PEHLE https://flow99.in kholo"))
        assertTrue(c.goal.contains("signup nahi, login"))
        assertTrue(c.goal.contains("evidence"))
        var task = c.task

        // 08:46 "ok" continues, never a fresh classification.
        c = continueTask("ok", task); task = c.task
        assertEquals("flow99", task.site)

        // 08:46 "otp wala se kro" = method choice on same task.
        c = continueTask("otp wala se kro", task); task = c.task
        assertEquals("otp", task.method)
        assertTrue(c.goal.contains("OTP bhejne wala button"))
        assertTrue(c.goal.contains("OTP chat me kabhi mat maango"))

        // 08:47 "login flow99 p" same task (was: "se kya matlab hai?").
        c = continueTask("login flow99 p", task); task = c.task
        assertEquals("otp", task.method)

        // 08:47 email-otp + approve.
        c = continueTask("email with otp wala se login kro flow99 p Kro i approve", task)
        task = c.task
        assertEquals("email-otp", task.method)

        // 08:48 status question names the task (was: "kis app ya
        // website me login nahi ho raha hai?").
        val status = ActiveTask1910.resolve("kya hua q login nhi hua", task, tick())
        assertTrue(status is ActiveTask1910.Resolution.Reply)
        val statusLine = (status as ActiveTask1910.Resolution.Reply).line
        assertTrue(statusLine.contains("flow99 login"))
        assertFalse(statusLine.contains("kis app"))
        task = status.task

        // 08:49 "kro login" then "flow99" — both continue.
        c = continueTask("kro login", task); task = c.task
        c = continueTask("flow99", task); task = c.task
        assertEquals("flow99.in", task.host)

        // 08:49 OTP digits: recognised, never echoed, page entry.
        val digits = ActiveTask1910.resolve("123456", task, tick())
        assertTrue(digits is ActiveTask1910.Resolution.Reply)
        val digitsLine = (digits as ActiveTask1910.Resolution.Reply).line
        assertFalse(digitsLine.contains("123456"))
        assertFalse(digitsLine.contains("kis cheez ka hai"))
        assertTrue(digitsLine.contains("chat me mat daalo"))
        task = digits.task
        assertEquals(ActiveTask1910.Awaiting.OTP_ENTRY, task.awaiting)

        // 08:49 "otp h": continue opening the page (evidence
        // still blank) — never a resume of an old task.
        c = continueTask("otp h", task); task = c.task
        assertEquals("otp-entry", task.step)
    }

    @Test
    fun staleTaskNeverHijacks() {
        val old = ActiveTask1910.ActiveTask(
            site = "flow99", host = "flow99.in", startUrl = "https://flow99.in",
            action = "login", step = "open-page", updatedMs = now
        )
        val later = now + ActiveTask1910.TTL_MS + 1
        assertTrue(
            ActiveTask1910.resolve("ok", old, later) is ActiveTask1910.Resolution.None
        )
        assertFalse(ActiveTask1910.maySurfaceResume("hello", old, now))
        assertTrue(ActiveTask1910.maySurfaceResume("adhure kaam resume karo", null, now))
        assertFalse(ActiveTask1910.maySurfaceResume("kro login", null, now))
    }

    @Test
    fun stateRoundTripAndMasking() {
        val task = ActiveTask1910.ActiveTask(
            site = "flow99", host = "flow99.in", startUrl = "https://flow99.in",
            action = "login", step = "otp-entry", method = "email-otp",
            awaiting = ActiveTask1910.Awaiting.OTP_ENTRY,
            email = "someone@example.com", updatedMs = now
        )
        val back = ActiveTask1910.ActiveTask.fromJson(task.toJson())
        assertEquals(task, back)
        assertEquals("so***@example.com", task.emailMasked())
    }

    @Test
    fun claimGateBlocksFakePageClaims() {
        // The export's fake claims, no evidence in line.
        assertEquals(
            ChatLoopGuard.NO_EVIDENCE_LINE,
            ChatLoopGuard.shapeChatLine(
                "Page khol diya hai, wahan enter karo, phir main aage badha dunga."
            )
        )
        assertEquals(
            ChatLoopGuard.NO_EVIDENCE_LINE,
            ChatLoopGuard.shapeChatLine(
                "Chrome khol diya hai, flow99 ka login page screen par hai — yahan enter karo."
            )
        )
        assertEquals(
            ChatLoopGuard.NO_EVIDENCE_LINE,
            ChatLoopGuard.shapeChatLine("Flow99 ki site par cookie banner accept kar diya hai.")
        )
        // Evidence-carrying line passes untouched.
        val withUrl = "Page dikha raha hoon: https://flow99.in/login"
        assertEquals(withUrl, ChatLoopGuard.shapeChatLine(withUrl))
        // Vault line itself claims no page any more.
        assertFalse(ChatLoopGuard.VAULT_LINE.contains("Page khol diya"))
    }

    @Test
    fun realPlanNotTemplate() {
        val steps = ActiveTask1910.planSteps(
            ActiveTask1910.ActiveTask(
                site = "flow99", host = "flow99.in",
                startUrl = "https://flow99.in", action = "login",
                step = "open-page", method = "otp"
            )
        )
        assertTrue(steps[0].contains("https://flow99.in"))
        assertTrue(steps.any { it.contains("OTP user page par") })
        assertFalse(steps.any { it.contains("chhote steps me todo") })
    }

    @Test
    fun browserRecoveryBound() {
        assertTrue(BrowserRecovery1910.shouldRecover(emptyList(), now))
        assertTrue(BrowserRecovery1910.shouldRecover(listOf(now - 1000), now))
        assertFalse(
            BrowserRecovery1910.shouldRecover(listOf(now - 2000, now - 1000), now)
        )
        // Old recoveries outside the window don't block.
        assertTrue(
            BrowserRecovery1910.shouldRecover(
                listOf(now - BrowserRecovery1910.WINDOW_MS - 1,
                    now - BrowserRecovery1910.WINDOW_MS - 2), now
            )
        )
        assertTrue(BrowserRecovery1910.crashLine(true, "https://flow99.in")
            .contains("dobara khol di hai"))
    }
}
