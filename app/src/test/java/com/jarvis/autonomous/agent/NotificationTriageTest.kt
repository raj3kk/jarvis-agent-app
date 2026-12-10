package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTriageTest {

    @Test fun `whatsapp is whitelisted, a random app is not`() {
        assertTrue(NotificationTriage.isWhitelisted("com.whatsapp"))
        assertFalse(NotificationTriage.isWhitelisted("com.example.random"))
    }

    @Test fun `default enabled is whatsapp only`() {
        assertEquals(setOf("com.whatsapp"), NotificationTriage.DEFAULT_ENABLED)
        assertTrue(NotificationTriage.isEnabled("com.whatsapp", NotificationTriage.DEFAULT_ENABLED))
        assertFalse(NotificationTriage.isEnabled("org.telegram.messenger", NotificationTriage.DEFAULT_ENABLED))
    }

    @Test fun `an urgent message is worth acting on`() {
        assertEquals(
            NotificationTriage.Verdict.WORTH_ACTING,
            NotificationTriage.triage("jaldi reply karo, urgent hai", "Amit")
        )
    }

    @Test fun `a bare otp is a note, never worth acting`() {
        assertEquals(
            NotificationTriage.Verdict.NOTE,
            NotificationTriage.triage("Your OTP is 123456", "Bank")
        )
    }

    @Test fun `promo noise is ignored`() {
        assertEquals(
            NotificationTriage.Verdict.IGNORE,
            NotificationTriage.triage("50% off sale — unsubscribe here", "Shop")
        )
    }

    @Test fun `a plain message from a person is a note`() {
        assertEquals(
            NotificationTriage.Verdict.NOTE,
            NotificationTriage.triage("Hi, kaise ho?", "Amit")
        )
    }

    @Test fun `maskOtp hides digit runs in logs`() {
        assertEquals("code •••• hai", NotificationTriage.maskOtp("code 123456 hai"))
        assertFalse(NotificationTriage.maskOtp("code 123456 hai").contains("123456"))
    }

    @Test fun `hud count line is a count only, never the text`() {
        assertEquals("", NotificationTriage.hudCountLine(0, "WhatsApp"))
        assertEquals("WhatsApp: 2 messages — kholo to padho", NotificationTriage.hudCountLine(2, "WhatsApp"))
        assertEquals("WhatsApp: 1 message — kholo to padho", NotificationTriage.hudCountLine(1, "WhatsApp"))
    }

    @Test fun `ledger line never carries verbatim text`() {
        val line = NotificationTriage.ledgerLine("com.whatsapp", "Amit", NotificationTriage.Verdict.NOTE)
        assertTrue(line.contains("com.whatsapp"))
        assertTrue(line.contains("NOTE"))
        assertFalse(line.contains("kaise ho"))
    }
}
