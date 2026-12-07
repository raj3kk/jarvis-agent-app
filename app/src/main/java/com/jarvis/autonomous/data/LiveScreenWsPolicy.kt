package com.jarvis.autonomous.data

/**
 * 1.36.1 (LIVE_SCREEN WS_KEY_ERROR) — pure decision/format logic
 * for the live-screen WS send path. Zero Android imports, so the
 * local kotlinc+JUnit harness can test it; [HubWsClient] calls
 * into it for the pieces that must not drift.
 *
 * Background (proven from source, not guessed):
 * - The user's 1.27.0 trail showed WS_KEY_ERROR "LIVE_SCREEN sign
 *   nahi hua" x2. Every signed WS send goes through
 *   HubWsClient.signedMessage -> PairingManager.sign. On 1.27.0
 *   that sign could never succeed for the phone's keystore key:
 *   ensureKeyPair returned a present-but-broken keystore entry
 *   with NO probe (PAIR-1), and signWith used ONLY the default
 *   provider, which cannot drive a keystore-backed Ed25519 key
 *   (PAIR-6). Both defects were fixed in 1.32.0 for the SHARED
 *   sign path, and HELLO (identical path) provably signs on
 *   1.32.0+ (HELLO_ACK x2, 2026-12-06 21:48 report). The hub side
 *   is clean too: the DO verifies LIVE_SCREEN with the same
 *   shared path, and HUB-3 (stale cached key) is fixed in hub
 *   v29 (verified at server tip 4cd64dbd).
 * - What was STILL broken in the 1.34.1 tip, LIVE_SCREEN-only:
 *   on sign failure the frame vanished with ONE diag line and no
 *   status, no key diagnosis, no retry — the next key break
 *   would kill the feed silently again. The socket was only
 *   discovered down AFTER paying for a keystore sign. And a null
 *   WS client in the engine dropped frames with zero trace.
 * This file pins the two things that must not drift: the frozen
 * canonical signed-message format, and the loud failure detail.
 */
object LiveScreenWsPolicy {

    /**
     * The frozen canonical string that is signed — device id,
     * nonce, timestamp, payload_raw, newline-separated, built
     * once and never re-serialized (HubWsClient.signedMessage).
     * The DO verifies this exact form; changing a separator or
     * the field order breaks every signed message. Pinned by
     * LiveScreenWsPolicyTest.
     */
    fun canonicalMessage(deviceId: String, nonce: String, ts: Long, payloadRaw: String): String =
        "$deviceId\n$nonce\n$ts\n$payloadRaw"

    /**
     * Status detail for a LIVE_SCREEN sign failure — same wording
     * family as HELLO's "Key error — pairing dobara karo", plus
     * the per-store diagnosis when one exists (which store failed
     * and at which step: load / raw-pubkey / sign / verify).
     * Empty/blank diagnosis falls back to the bare line.
     */
    fun signFailureDetail(diagnosis: String): String {
        val d = diagnosis.trim()
        return if (d.isEmpty()) "Key error — pairing dobara karo"
        else "Key error — pairing dobara karo ($d)"
    }

    /**
     * Diagnostic text for a LIVE_SCREEN sign failure — the old
     * bare line plus the per-store diagnosis when one exists, so
     * the next bug report names the failing store/step instead
     * of a bare "sign nahi hua".
     */
    fun signFailureDiag(diagnosis: String): String {
        val d = diagnosis.trim()
        return if (d.isEmpty()) "LIVE_SCREEN sign nahi hua"
        else "LIVE_SCREEN sign nahi hua ($d)"
    }
}
