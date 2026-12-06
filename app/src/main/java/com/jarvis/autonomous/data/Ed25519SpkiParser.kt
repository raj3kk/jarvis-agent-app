package com.jarvis.autonomous.data

/**
 * 1.32.0 (PAIR-2): a proper SPKI parse for an Ed25519 public key.
 *
 * The old code accepted only SPKI sizes 32 and 44 and threw
 * "Public key format pehchana nahi gaya" otherwise — the Vivo
 * keystore certificate on the user's phone returns another size,
 * so registerPairing's publicKeyB64 threw KEY_ERROR even though
 * the keypair EXISTS. This parser reads the DER structure
 * (SEQUENCE → algorithm SEQUENCE → BIT STRING, skipping the
 * 0x00 unused-bits byte) and accepts any well-formed SPKI that
 * yields 32 key bytes. A bare 32-byte raw key passes through.
 * Pure Kotlin — unit-tested in Ed25519SpkiParserTest.
 */
object Ed25519SpkiParser {

    /**
     * Extract the 32 raw Ed25519 public-key bytes from [spki].
     * @throws IllegalStateException when the bytes are not a
     *   well-formed SPKI (or raw key) — the message names the
     *   size and the step that failed, for the card diagnosis.
     */
    fun parseRawPublicKey(spki: ByteArray): ByteArray {
        if (spki.size == 32) return spki.copyOf()
        if (spki.isEmpty()) {
            throw IllegalStateException("public key khaali hai (0 bytes)")
        }
        // DER: SEQUENCE { SEQUENCE { OID } BIT STRING }
        var pos = 0
        fun need(n: Int, what: String): Int {
            if (pos + n > spki.size) {
                throw IllegalStateException(
                    "SPKI ${spki.size} bytes: $what padhte waqt khatm ho gaya"
                )
            }
            val v = spki[pos].toInt() and 0xFF
            pos += n
            return v
        }
        fun readLength(): Int {
            val first = need(1, "length")
            if (first < 0x80) return first
            val count = first and 0x7F
            if (count == 0 || count > 4) {
                throw IllegalStateException(
                    "SPKI ${spki.size} bytes: lambi length samajh nahi aayi ($count bytes)"
                )
            }
            var len = 0
            repeat(count) { len = (len shl 8) or need(1, "length") }
            return len
        }
        fun readTag(expected: Int, what: String) {
            val tag = need(1, what)
            if (tag != expected) {
                throw IllegalStateException(
                    "SPKI ${spki.size} bytes: $what ki jagah tag 0x${tag.toString(16)} mila"
                )
            }
        }
        // Outer SEQUENCE.
        readTag(0x30, "outer SEQUENCE")
        val outerLen = readLength()
        if (outerLen < 0 || pos + outerLen > spki.size) {
            throw IllegalStateException(
                "SPKI ${spki.size} bytes: outer SEQUENCE ki length $outerLen galat hai"
            )
        }
        // Algorithm identifier SEQUENCE — skip it whole.
        readTag(0x30, "algorithm SEQUENCE")
        val algLen = readLength()
        if (algLen < 0 || pos + algLen > spki.size) {
            throw IllegalStateException(
                "SPKI ${spki.size} bytes: algorithm SEQUENCE ki length $algLen galat hai"
            )
        }
        pos += algLen
        // BIT STRING: first content byte is the unused-bits count (must be 0).
        readTag(0x03, "BIT STRING")
        val bitLen = readLength()
        if (bitLen < 1 || pos + bitLen > spki.size) {
            throw IllegalStateException(
                "SPKI ${spki.size} bytes: BIT STRING ki length $bitLen galat hai"
            )
        }
        val unusedBits = need(1, "BIT STRING unused-bits")
        if (unusedBits != 0) {
            throw IllegalStateException(
                "SPKI ${spki.size} bytes: BIT STRING me $unusedBits unused bits hain"
            )
        }
        val keyLen = bitLen - 1
        if (keyLen != 32) {
            throw IllegalStateException(
                "SPKI ${spki.size} bytes: andar key $keyLen bytes ki hai, 32 honi chahiye"
            )
        }
        return spki.copyOfRange(pos, pos + 32)
    }
}
