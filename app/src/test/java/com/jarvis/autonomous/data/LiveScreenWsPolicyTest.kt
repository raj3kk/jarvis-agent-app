package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.1 (LIVE_SCREEN WS_KEY_ERROR) — pure JVM tests for
 * [LiveScreenWsPolicy]. The policy is pure functions, no I/O.
 *
 * What is pinned here:
 * 1. The frozen canonical signed-message format — device id,
 *    nonce, ts, payload_raw, newline-separated, payload verbatim.
 *    The DO verifies this exact form; any drift breaks EVERY
 *    signed WS message (HELLO / STEP_RESULT / CAPTCHA_* /
 *    LIVE_SCREEN), so the format is tested, not just eyeballed.
 * 2. The loud sign-failure detail/diag — bare line when no
 *    diagnosis exists, diagnosis appended when one does, and
 *    blank diagnosis treated as absent.
 */
class LiveScreenWsPolicyTest {

    @Test
    fun canonicalMessageIsExactlyDeviceNonceTsPayload() {
        val out = LiveScreenWsPolicy.canonicalMessage(
            deviceId = "abc123",
            nonce = "deadbeef",
            ts = 1799999999999L,
            payloadRaw = "{\"type\":\"LIVE_SCREEN\"}"
        )
        assertEquals("abc123\ndeadbeef\n1799999999999\n{\"type\":\"LIVE_SCREEN\"}", out)
    }

    @Test
    fun canonicalMessageKeepsPayloadVerbatim() {
        // Payload contains newlines, quotes, unicode, braces —
        // the canonical form must NOT escape, trim, or re-encode
        // it: the DO verifies the signature over this exact string.
        val payload = "{\n  \"text\": \"hii bhai! \\u0939\\u093f\\u0928\\u094d\\u0926\\u0940\",\n  \"boxes\": []\n}"
        val out = LiveScreenWsPolicy.canonicalMessage("d1", "n1", 42L, payload)
        assertEquals("d1\nn1\n42\n$payload", out)
        // Exactly three newline separators: after device, nonce, ts.
        assertEquals(3 + payload.count { it == '\n' }, out.count { it == '\n' })
    }

    @Test
    fun canonicalMessageMatchesOldInlineFormat() {
        // The old inline form in HubWsClient.signedMessage was
        // "$deviceId\n$nonce\n$ts\n$payloadRaw" — the extraction
        // must produce byte-identical output for the same inputs.
        val deviceId = "vivo-9f31"
        val nonce = "0123456789abcdef0123456789abcdef"
        val ts = 1700000000000L
        val payloadRaw = "{\"text\":\"x\",\"boxes\":[],\"screen_kind\":\"unknown\",\"ts\":1700000000000}"
        val oldForm = "$deviceId\n$nonce\n$ts\n$payloadRaw"
        assertEquals(oldForm, LiveScreenWsPolicy.canonicalMessage(deviceId, nonce, ts, payloadRaw))
    }

    @Test
    fun signFailureDetailBareWhenNoDiagnosis() {
        assertEquals(
            "Key error — pairing dobara karo",
            LiveScreenWsPolicy.signFailureDetail("")
        )
        assertEquals(
            "Key error — pairing dobara karo",
            LiveScreenWsPolicy.signFailureDetail("   ")
        )
    }

    @Test
    fun signFailureDetailCarriesDiagnosis() {
        assertEquals(
            "Key error — pairing dobara karo (Keystore: load OK, sign FAIL (foo). Software fallback: load OK, sign OK.)",
            LiveScreenWsPolicy.signFailureDetail(
                "Keystore: load OK, sign FAIL (foo). Software fallback: load OK, sign OK."
            )
        )
    }

    @Test
    fun signFailureDiagBareWhenNoDiagnosis() {
        assertEquals(
            "LIVE_SCREEN sign nahi hua",
            LiveScreenWsPolicy.signFailureDiag("")
        )
    }

    @Test
    fun signFailureDiagCarriesDiagnosis() {
        val diag = LiveScreenWsPolicy.signFailureDiag("Keystore: load OK, sign FAIL (x).")
        assertEquals("LIVE_SCREEN sign nahi hua (Keystore: load OK, sign FAIL (x).)", diag)
        // The old bare code is a prefix of the new text — old
        // dashboards/greps matching "LIVE_SCREEN sign nahi hua"
        // keep matching.
        assertTrue(diag.startsWith("LIVE_SCREEN sign nahi hua"))
    }

    @Test
    fun signFailureDetailTrimsDiagnosis() {
        assertEquals(
            "Key error — pairing dobara karo (Keystore: load OK, sign OK.)",
            LiveScreenWsPolicy.signFailureDetail("  Keystore: load OK, sign OK.  ")
        )
    }
}
