package com.jarvis.autonomous.agent

import org.junit.Assert.*
import org.junit.Test

class Production1780Test {
    @Test fun redactStripsPersonal() {
        val r = NeverSilent1780.redact("mail a@b.com phone 9876543210 otp=123456 key token=abc123")
        assertFalse(r.contains("a@b.com")); assertFalse(r.contains("9876543210"))
        assertFalse(r.contains("123456")); assertFalse(r.contains("abc123"))
    }
    @Test fun cardCopyRedactedAndHonest() {
        val c = NeverSilent1780.card(FailureKind.CRASH, "boom a@b.com", 1000L, "1.78.0-PRO")
        assertTrue(c.copyText.contains("1.78.0-PRO")); assertFalse(c.copyText.contains("a@b.com"))
        assertFalse(NeverSilent1780.honestLine(FailureKind.STALL).contains("ho raha hai"))
    }
    @Test fun uploadNeedsConsent() {
        val c = NeverSilent1780.card(FailureKind.VOICE_TURN, "x", 1L, "1.78.0-PRO")
        assertNull(NeverSilent1780.uploadPayload(c, consent = false))
        assertNotNull(NeverSilent1780.uploadPayload(c, consent = true))
    }
    @Test fun stallThreshold() {
        assertFalse(NeverSilent1780.isStalled(0, 0, 10_000))
        assertTrue(NeverSilent1780.isStalled(1, 1, 100_000))
        assertFalse(NeverSilent1780.isStalled(1, 90_000, 100_000))
    }
    @Test fun goldenCovers69Unique() {
        assertEquals(69, SkillEval1780.GOLDEN.size)
        assertEquals(69, SkillEval1780.GOLDEN.map { it.skillId }.toSet().size)
        assertTrue(SkillEval1780.GOLDEN.all { it.utterance.isNotBlank() })
    }
    @Test fun evalScoringAndTelemetry() {
        val perfect = SkillEval1780.score { u -> SkillEval1780.GOLDEN.first { it.utterance == u }.skillId }
        assertEquals(100, perfect.percent)
        assertEquals(0, SkillEval1780.score { null }.passed)
        assertFalse(SkillEval1780.telemetryLine("cat-x", true, "none").contains("@"))
    }
    @Test fun rolloutAndRollback() {
        assertTrue(SkillEval1780.inStage("any", 100)); assertFalse(SkillEval1780.inStage("any", 0))
        assertTrue(SkillEval1780.shouldRollback(20, 6)); assertFalse(SkillEval1780.shouldRollback(10, 10))
        assertEquals(0, SkillEval1780.nextStage(50, 100, 40))
        assertEquals(50, SkillEval1780.nextStage(10, 100, 0))
        assertEquals(10, SkillEval1780.nextStage(10, 5, 0))
    }
    @Test fun harnessCriteriaTodo() {
        assertEquals(4, Harness1780.acceptanceCriteria("gaana chalao").size)
        val t = Harness1780.todoRecitation(listOf("a", "b"), 1)
        assertTrue(t.contains("[x] a")); assertTrue(t.contains("[ ] b"))
    }
    @Test fun idempotencyNoDoubleSend() {
        val key = Harness1780.idempotencyKey("run1", 2, "WHATSAPP_SEND")
        assertEquals(Harness1780.RetryDecision.SKIP_ALREADY_DONE,
            Harness1780.retryDecision("WHATSAPP_SEND", key, setOf(key), setOf(key)))
        assertEquals(Harness1780.RetryDecision.ASK_USER,
            Harness1780.retryDecision("WHATSAPP_SEND", key, emptySet(), setOf(key)))
        assertEquals(Harness1780.RetryDecision.RETRY,
            Harness1780.retryDecision("SHOW_SCREEN", "k", emptySet(), setOf("k")))
        assertFalse(Harness1780.isIdempotent("UPI_HELPER"))
    }
    @Test fun appCardsAndSoMStale() {
        assertTrue(AppCards1780.SEED.all { it.isValid() })
        assertNotNull(AppCards1780.forPackage("com.whatsapp"))
        val marks = SoM1780.mark(listOf("Send" to "0,0,10,10"))
        assertEquals("Send", SoM1780.resolve(marks, 1, "fp1", "fp1")?.label)
        assertNull(SoM1780.resolve(marks, 1, "fp1", "fp2"))
    }
}
