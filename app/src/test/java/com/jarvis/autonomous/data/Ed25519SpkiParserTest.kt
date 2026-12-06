package com.jarvis.autonomous.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * 1.32.0 (PAIR-2) — a proper SPKI parse for an Ed25519 public key.
 * Pure JVM tests: the parser is pure, no I/O of any kind.
 *
 * The old code accepted only SPKI sizes 32 and 44 and threw
 * "Public key format pehchana nahi gaya" otherwise — the Vivo
 * keystore certificate on the user's phone returns another size,
 * so registerPairing's publicKeyB64 threw KEY_ERROR even though
 * the keypair EXISTS.
 */
class Ed25519SpkiParserTest {

    /** A 44-byte Ed25519 SPKI: 30 2a 30 05 06 03 2b 65 70 03 21 00 + 32 key bytes. */
    private fun spki44(key: ByteArray): ByteArray {
        val prefix = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00
        )
        return prefix + key
    }

    private val key32 = ByteArray(32) { (it * 7 + 3).toByte() }

    @Test
    fun parses44ByteSpki() {
        assertArrayEquals(key32, Ed25519SpkiParser.parseRawPublicKey(spki44(key32)))
    }

    @Test
    fun raw32ByteKeyPassesThrough() {
        assertArrayEquals(key32, Ed25519SpkiParser.parseRawPublicKey(key32))
    }

    @Test
    fun parsesSpkiWithLongerAlgorithmIdentifier() {
        // A SPKI with a longer algorithm SEQUENCE (e.g. an extra
        // NULL parameter) — the parser skips it by length, it does
        // not assume a fixed 12-byte prefix.
        val alg = byteArrayOf(
            0x30, 0x07, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x05, 0x00
        )
        val bitString = byteArrayOf(0x03, 0x21, 0x00) + key32
        val body = alg + bitString
        val spki = byteArrayOf(0x30, body.size.toByte()) + body
        assertArrayEquals(key32, Ed25519SpkiParser.parseRawPublicKey(spki))
    }

    @Test
    fun rejectsEmptyInput() {
        assertThrows(IllegalStateException::class.java) {
            Ed25519SpkiParser.parseRawPublicKey(ByteArray(0))
        }
    }

    @Test
    fun rejectsTruncatedSpki() {
        val truncated = spki44(key32).copyOfRange(0, 20)
        assertThrows(IllegalStateException::class.java) {
            Ed25519SpkiParser.parseRawPublicKey(truncated)
        }
    }

    @Test
    fun rejectsWrongOuterTag() {
        val bad = spki44(key32).copyOf()
        bad[0] = 0x31
        assertThrows(IllegalStateException::class.java) {
            Ed25519SpkiParser.parseRawPublicKey(bad)
        }
    }

    @Test
    fun rejectsNon32ByteKeyInside() {
        // A BIT STRING carrying 16 bytes instead of 32.
        val shortKey = ByteArray(16) { it.toByte() }
        val bitString = byteArrayOf(0x03, 0x11, 0x00) + shortKey
        val alg = byteArrayOf(0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70)
        val body = alg + bitString
        val spki = byteArrayOf(0x30, body.size.toByte()) + body
        assertThrows(IllegalStateException::class.java) {
            Ed25519SpkiParser.parseRawPublicKey(spki)
        }
    }

    @Test
    fun rejectsGarbageBytes() {
        assertThrows(IllegalStateException::class.java) {
            Ed25519SpkiParser.parseRawPublicKey(ByteArray(48) { 0x41 })
        }
    }
}
