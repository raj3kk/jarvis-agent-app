package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Samajhdar P2: chat detail/password capture, scrub, offer inventory. */
class ChatDetailCapturePolicyTest {

    @Test
    fun emailWithContextCaptured() {
        val capture = ChatDetailCapturePolicy.detect(
            "mera email priya@example.com hai"
        ) as ChatDetailCapturePolicy.Capture.Detail
        assertEquals("email", capture.name)
        assertEquals("priya@example.com", capture.value)
        assertTrue(capture.pureTurn)
    }

    @Test
    fun bareEmailWithoutContextNotCaptured() {
        assertNull(ChatDetailCapturePolicy.detect("priya@example.com"))
    }

    @Test
    fun labelValueDetailCaptured() {
        val capture = ChatDetailCapturePolicy.detect(
            "mera phone 9876543210 hai"
        ) as ChatDetailCapturePolicy.Capture.Detail
        assertEquals("phone", capture.name)
        assertEquals("9876543210", capture.value)
    }

    @Test
    fun questionAndSendInstructionNotCaptured() {
        assertNull(ChatDetailCapturePolicy.detect("mera email kya hai?"))
        assertNull(
            ChatDetailCapturePolicy.detect(
                "rahul ko email bhejo priya@example.com par"
            )
        )
    }

    @Test
    fun passwordWithHostAndUsernameCaptured() {
        val capture = ChatDetailCapturePolicy.detect(
            "flow99.in ka password hai Secret@123 username priya@example.com"
        ) as ChatDetailCapturePolicy.Capture.Password
        assertEquals("flow99.in", capture.host)
        assertEquals("priya@example.com", capture.username)
        assertEquals("Secret@123", capture.password)
    }

    @Test
    fun passwordResetNotCaptured() {
        assertNull(ChatDetailCapturePolicy.detect("password bhool gaya, reset karo"))
        assertNull(ChatDetailCapturePolicy.detect("mera password kya hai"))
    }

    @Test
    fun passwordAnswerDetectionAndScrub() {
        assertTrue(
            ChatDetailCapturePolicy.isPasswordAnswer(
                "password bata do", "Secret@123"
            )
        )
        assertFalse(
            ChatDetailCapturePolicy.isPasswordAnswer("password bata do", "haan")
        )
        assertEquals(
            "password hai ••••••",
            ChatDetailCapturePolicy.scrubbed("password hai Secret@123", "Secret@123")
        )
    }

    @Test
    fun offerInventoryHostsAndNamesOnly() {
        val text = ChatDetailCapturePolicy.offerInventoryText(
            listOf("flow99.in" to true, "example.com" to false),
            listOf("email", "phone")
        )
        assertTrue(text.contains("flow99.in"))
        assertTrue(text.contains("example.com (auto-login band)"))
        assertTrue(text.contains("email"))
        assertEquals("", ChatDetailCapturePolicy.offerInventoryText(emptyList(), emptyList()))
    }
}
