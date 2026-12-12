package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Survival1960Test {

    @Test fun classifyHarCondition() {
        assertEquals(Survival1960.Condition.MODEL_BUSY_429, Survival1960.classify("rate limit", 429))
        assertEquals(Survival1960.Condition.MODEL_503, Survival1960.classify("high demand", 503))
        assertEquals(Survival1960.Condition.QUOTA_EXHAUSTED, Survival1960.classify("quota khatm"))
        assertEquals(Survival1960.Condition.CAPTCHA, Survival1960.classify("captcha aa gaya"))
        assertEquals(Survival1960.Condition.OTP_NEEDED, Survival1960.classify("otp chahiye"))
        assertEquals(Survival1960.Condition.PAYMENT_GATE, Survival1960.classify("payment gate"))
        assertEquals(Survival1960.Condition.SITE_BLOCKED, Survival1960.classify("blocked", 403))
        assertEquals(Survival1960.Condition.PERMISSION_MISSING, Survival1960.classify("permission not granted"))
        assertEquals(Survival1960.Condition.NETWORK_GONE, Survival1960.classify("no internet"))
        assertEquals(Survival1960.Condition.TIMEOUT, Survival1960.classify("request timeout"))
        assertEquals(Survival1960.Condition.SUBAGENT_STUCK, Survival1960.classify("subagent stuck"))
        assertEquals(Survival1960.Condition.SUBAGENT_DEAD, Survival1960.classify("subagent dead"))
        assertEquals(Survival1960.Condition.CRASH_PROCESS, Survival1960.classify("crash ho gaya"))
        assertEquals(Survival1960.Condition.EMPTY_ANSWER, Survival1960.classify("empty jawab"))
        assertEquals(Survival1960.Condition.WRONG_ANSWER, Survival1960.classify("galat jawab"))
        assertEquals(Survival1960.Condition.STUCK_NO_PROGRESS, Survival1960.classify("kaam atka hai"))
        assertEquals(Survival1960.Condition.STORAGE_FULL, Survival1960.classify("no space left storage"))
        assertEquals(Survival1960.Condition.BATTERY_LOW, Survival1960.classify("battery low hai"))
        assertEquals(Survival1960.Condition.DUPLICATE_LOOP, Survival1960.classify("duplicate loop"))
        assertEquals(Survival1960.Condition.TOOL_ERROR, Survival1960.classify("tool fail ho gaya"))
        assertEquals(Survival1960.Condition.PARTIAL_WORK, Survival1960.classify("aadha kaam hua"))
        assertEquals(Survival1960.Condition.PHONE_RESTART, Survival1960.classify("phone restart hua"))
        assertEquals(Survival1960.Condition.LOGIN_WALL, Survival1960.classify("login chahiye"))
        assertEquals(Survival1960.Condition.FAIL_GENERIC, Survival1960.classify("kuch gadbad"))
    }

    @Test fun harConditionDecisionNeverTerminalCleanLine() {
        for (c in Survival1960.Condition.values()) {
            for (attempt in listOf(0, 1, 3, 7)) {
                val d = Survival1960.decide(c, attempt, hasProgress = true)
                assertTrue("$c/$attempt", d.neverTerminal)
                if (d.userLine.isNotBlank()) {
                    // User line chat-safe: no internal markers.
                    assertEquals("$c/$attempt line internal: ${d.userLine}",
                        ChatSurface1960.LineKind.USER,
                        ChatSurface1960.classifyLine(d.userLine))
                }
            }
        }
    }

    @Test fun ladderRetrySwitchPark() {
        assertEquals(Survival1960.NextAction.RETRY_BACKOFF,
            Survival1960.decide(Survival1960.Condition.TIMEOUT, 0).action)
        assertEquals("", Survival1960.decide(Survival1960.Condition.TIMEOUT, 0).userLine)
        assertEquals(Survival1960.NextAction.SWITCH_ROUTE,
            Survival1960.decide(Survival1960.Condition.TIMEOUT, 2).action)
        assertEquals(Survival1960.NextAction.SWITCH_MODEL,
            Survival1960.decide(Survival1960.Condition.TIMEOUT, 4).action)
        val parked = Survival1960.decide(Survival1960.Condition.TIMEOUT, 7)
        assertEquals(Survival1960.NextAction.PARK_WAIT_NETWORK, parked.action)
        assertTrue(parked.userLine.contains("khud dobara"))
    }

    @Test fun humanOnlyGates() {
        assertEquals(Survival1960.NextAction.HANDOFF_HUD,
            Survival1960.decide(Survival1960.Condition.CAPTCHA).action)
        assertTrue(Survival1960.decide(Survival1960.Condition.OTP_NEEDED)
            .userLine.contains("chat me kabhi mat"))
        assertEquals("payment-user-only",
            Survival1960.decide(Survival1960.Condition.PAYMENT_GATE).parkReason)
    }

    @Test fun networkGoneParksAutoResume() {
        val d = Survival1960.decide(Survival1960.Condition.NETWORK_GONE, 0, networkUp = false)
        assertEquals(Survival1960.NextAction.PARK_WAIT_NETWORK, d.action)
        assertTrue(d.userLine.contains("net aate hi"))
    }

    @Test fun quotaSwitchThenParkReset() {
        assertEquals(Survival1960.NextAction.SWITCH_MODEL,
            Survival1960.decide(Survival1960.Condition.QUOTA_EXHAUSTED, 0).action)
        assertEquals(Survival1960.NextAction.PARK_WAIT_RESET,
            Survival1960.decide(Survival1960.Condition.QUOTA_EXHAUSTED, 1).action)
    }

    @Test fun subagentLadder() {
        assertEquals(Survival1960.NextAction.RESTART_SUBAGENT,
            Survival1960.decide(Survival1960.Condition.SUBAGENT_STUCK, 1).action)
        assertEquals(Survival1960.NextAction.DO_IT_SELF,
            Survival1960.decide(Survival1960.Condition.SUBAGENT_DEAD, 1).action)
        assertNull(Survival1960.forSubagentEnd("REPORTED"))
        assertEquals(Survival1960.Condition.PARTIAL_WORK,
            Survival1960.forSubagentEnd("STEP_LIMIT")!!.condition)
    }

    @Test fun crashResumeKeepsProgress() {
        val d = Survival1960.decide(Survival1960.Condition.PHONE_KILL, 0, hasProgress = true)
        assertEquals(Survival1960.NextAction.RESUME_FROM_JOURNAL, d.action)
        assertTrue(d.userLine.contains("wahin se"))
    }

    @Test fun partialIrreversibleNeverAutoRedo() {
        val plan = Survival1960.resumePlan(
            doneSteps = listOf("form-bhara"),
            pendingSteps = listOf("photo-upload", "payment"),
            irreversibleSteps = setOf("payment")
        )
        assertEquals(Survival1960.ResumeStep.SKIP_DONE, plan[0].second)
        assertEquals(Survival1960.ResumeStep.DO_PENDING, plan[1].second)
        assertEquals(Survival1960.ResumeStep.VERIFY_ASK_USER, plan[2].second)
    }

    @Test fun stuckHeartbeatLadder() {
        val t0 = 1_000_000L
        assertEquals(Survival1960.StuckLevel.NONE, Survival1960.stuckLevel(t0, t0 + 30_000))
        assertEquals(Survival1960.StuckLevel.NUDGE, Survival1960.stuckLevel(t0, t0 + 90_000))
        assertEquals(Survival1960.StuckLevel.RESTART, Survival1960.stuckLevel(t0, t0 + 200_000))
        assertEquals(Survival1960.StuckLevel.SWITCH, Survival1960.stuckLevel(t0, t0 + 400_000))
        assertEquals(Survival1960.StuckLevel.PARK_ASK, Survival1960.stuckLevel(t0, t0 + 700_000))
    }

    @Test fun backoffGrowsCaps() {
        assertTrue(Survival1960.backoffMs(0) < Survival1960.backoffMs(2))
        assertTrue(Survival1960.backoffMs(9) <= 301_000L)
        assertFalse(Survival1960.backoffMs(3, seed = -500) < 45_000L)
    }

    @Test fun wrongAnswerVerifyFirst() {
        assertEquals(Survival1960.NextAction.VERIFY_THEN_REDO,
            Survival1960.decide(Survival1960.Condition.WRONG_ANSWER, 0).action)
    }
}
