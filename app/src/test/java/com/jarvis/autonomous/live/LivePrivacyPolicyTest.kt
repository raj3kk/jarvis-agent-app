package com.jarvis.autonomous.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 1.53.0 (Live SL-17) — pure tests for LivePrivacyPolicy: the
 * classifier that pauses the stream when private content
 * appears. No Android APIs — runs in the JVM harness.
 */
class LivePrivacyPolicyTest {

    @Test
    fun `clean screen is safe to stream`() {
        assertNull(
            LivePrivacyPolicy.classify(
                packageName = "com.jarvis.autonomous",
                screenText = "Jarvis ki screen YouTube par live",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `payment prompt pauses as payment`() {
        assertEquals(
            "payment",
            LivePrivacyPolicy.classify(
                packageName = "com.example.shop",
                screenText = "buy now",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = true,
            )
        )
    }

    @Test
    fun `banking app package pauses as banking`() {
        assertEquals(
            "banking",
            LivePrivacyPolicy.classify(
                packageName = "com.phonepe.app",
                screenText = "home",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `password field pauses as password`() {
        assertEquals(
            "password",
            LivePrivacyPolicy.classify(
                packageName = "com.example.app",
                screenText = "sign in",
                hasPasswordField = true,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `otp text pauses as otp`() {
        assertEquals(
            "otp",
            LivePrivacyPolicy.classify(
                packageName = "com.example.app",
                screenText = "Your OTP is 482910",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `payment text pauses as payment`() {
        assertEquals(
            "payment",
            LivePrivacyPolicy.classify(
                packageName = "com.example.app",
                screenText = "Confirm payment of ₹500",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `health text pauses as health`() {
        assertEquals(
            "health",
            LivePrivacyPolicy.classify(
                packageName = "com.example.app",
                screenText = "Your lab report is ready",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `messaging app in foreground pauses as private message`() {
        assertEquals(
            "private-message",
            LivePrivacyPolicy.classify(
                packageName = "com.whatsapp",
                screenText = "chats",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = false,
            )
        )
    }

    @Test
    fun `payment prompt wins over a messaging app`() {
        assertEquals(
            "payment",
            LivePrivacyPolicy.classify(
                packageName = "com.whatsapp",
                screenText = "send money",
                hasPasswordField = false,
                hasSensitivePaymentPrompt = true,
            )
        )
    }

    @Test
    fun `human line names the kind`() {
        assertEquals("OTP screen", LivePrivacyPolicy.humanLine("otp"))
        assertEquals("Private message", LivePrivacyPolicy.humanLine("private-message"))
        assertEquals("Private content", LivePrivacyPolicy.humanLine("unknown-kind"))
    }
}
