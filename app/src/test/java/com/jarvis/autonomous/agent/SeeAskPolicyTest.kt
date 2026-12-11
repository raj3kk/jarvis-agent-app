package com.jarvis.autonomous.agent

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * See & Ask (demand-audit top slice, D7) — the pure policy.
 * Pure JVM: no Android, no client instance (same pattern as the
 * LlmClient pure-helper tests).
 */
class SeeAskPolicyTest {

    // ---- visionTargetSize ----

    @Test fun `photo that fits is unchanged`() {
        assertEquals(800 to 600, visionTargetSize(800, 600))
        assertEquals(1024 to 1024, visionTargetSize(1024, 1024))
    }

    @Test fun `landscape photo scales longest side to 1024`() {
        assertEquals(1024 to 768, visionTargetSize(2048, 1536))
    }

    @Test fun `portrait photo scales longest side to 1024`() {
        assertEquals(576 to 1024, visionTargetSize(1080, 1920))
    }

    @Test fun `tiny photo is never upscaled`() {
        assertEquals(100 to 80, visionTargetSize(100, 80))
    }

    @Test fun `degenerate sizes come back unchanged`() {
        assertEquals(0 to 0, visionTargetSize(0, 0))
        assertEquals(-10 to 100, visionTargetSize(-10, 100))
    }

    // ---- buildVisionUserPrompt ----

    @Test fun `blank question uses the default question`() {
        val prompt = buildVisionUserPrompt("")
        assertTrue(prompt.contains(SeeAskPolicy.DEFAULT_QUESTION))
        assertTrue(prompt.startsWith("Sawal: "))
    }

    @Test fun `typed question is kept verbatim`() {
        val prompt = buildVisionUserPrompt("Is bill me total kitna hai?")
        assertEquals("Sawal: Is bill me total kitna hai?", prompt)
    }

    // ---- buildOcrFallbackQuestion ----

    @Test fun `OCR fallback prompt carries question and OCR text`() {
        val prompt = buildOcrFallbackQuestion("Total kitna hai?", "TOTAL 499")
        assertTrue(prompt.contains("Total kitna hai?"))
        assertTrue(prompt.contains("TOTAL 499"))
    }

    @Test fun `long OCR text is capped and the cap is named`() {
        val long = "x".repeat(5000)
        val prompt = buildOcrFallbackQuestion("Kya hai?", long)
        assertTrue(prompt.contains("4000 chars par kata hai"))
        assertTrue(prompt.length < 5000)
    }

    @Test fun `short OCR text carries no cap notice`() {
        val prompt = buildOcrFallbackQuestion("Kya hai?", "chhota text")
        assertFalse(prompt.contains("kata hai"))
    }

    // ---- isVisionFailure ----

    @Test fun `any ordinary failure is vision-fallback eligible`() {
        assertTrue(isVisionFailure(IllegalStateException("HTTP 400: image input not supported")))
        assertTrue(isVisionFailure(IllegalStateException("HTTP 429: quota")))
        assertTrue(isVisionFailure(java.net.SocketTimeoutException("read timed out")))
    }

    @Test fun `cancellation is never a vision failure`() {
        assertFalse(isVisionFailure(CancellationException("cancelled")))
    }

    // ---- seeAskChatLine ----

    @Test fun `vision answer posts as-is`() {
        assertEquals(
            "Isme ek bill hai, total 499 hai.",
            seeAskChatLine(SeeAskResult.Vision("Isme ek bill hai, total 499 hai."))
        )
    }

    @Test fun `OCR fallback answer carries the honest label`() {
        val line = seeAskChatLine(SeeAskResult.OcrFallback("Total 499 hai.", "TOTAL 499"))
        assertTrue(line.startsWith(SeeAskPolicy.OCR_FALLBACK_LABEL))
        assertTrue(line.contains("Total 499 hai."))
    }

    @Test fun `failure posts its reason`() {
        assertEquals(
            "Photo khul nahi payi — dobara photo lo.",
            seeAskChatLine(SeeAskResult.Failed("Photo khul nahi payi — dobara photo lo."))
        )
    }

    // ---- policy constants ----

    @Test fun `vision payload budget is 1024 px and JPEG 80`() {
        assertEquals(1024, SeeAskPolicy.MAX_SIDE_PX)
        assertEquals(80, SeeAskPolicy.JPEG_QUALITY)
        assertEquals(30_000L, SeeAskPolicy.VISION_TIMEOUT_MS)
    }

    @Test fun `privacy line names the BYOK endpoint and no memory`() {
        assertTrue(SeeAskPolicy.PRIVACY_LINE.contains("Gemini"))
        assertTrue(SeeAskPolicy.PRIVACY_LINE.contains("memory me save nahi hoti"))
    }

    @Test fun `vision system prompt forbids JSON`() {
        assertTrue(SeeAskPolicy.VISION_SYSTEM_PROMPT.contains("kabhi JSON object nahi"))
        assertTrue(SeeAskPolicy.VISION_SYSTEM_PROMPT.contains("Hinglish"))
    }
}
