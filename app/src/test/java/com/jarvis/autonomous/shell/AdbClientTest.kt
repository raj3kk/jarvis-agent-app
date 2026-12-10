package com.jarvis.autonomous.shell

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.Socket
import java.security.Signature
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbClientTest {

    private fun roundtrip(msg: AdbClient.AdbMessage): AdbClient.AdbMessage {
        val bytes = AdbClient.encode(msg)
        val input = ByteArrayInputStream(bytes)
        return AdbClient.decode { n ->
            val buf = ByteArray(n)
            var read = 0
            while (read < n) {
                val r = input.read(buf, read, n - read)
                if (r < 0) throw IllegalStateException("short read")
                read += r
            }
            buf
        }
    }

    @Test fun `encode decode roundtrip preserves command args and payload`() {
        val msg = AdbClient.AdbMessage(AdbClient.A_CNXN, AdbClient.PROTOCOL_VERSION, AdbClient.MAX_PAYLOAD, "hello".toByteArray())
        val back = roundtrip(msg)
        assertEquals(msg.command, back.command)
        assertEquals(msg.arg0, back.arg0)
        assertEquals(msg.arg1, back.arg1)
        assertArrayEquals(msg.data, back.data)
    }

    @Test fun `magic is the command inverted and checksum is additive`() {
        val msg = AdbClient.AdbMessage(AdbClient.A_WRTE, 1, 2, byteArrayOf(1, 2, 3))
        assertEquals(msg.command.inv(), msg.magic)
        assertEquals(6, msg.checksum)
        assertEquals(0, AdbClient.AdbMessage(AdbClient.A_OKAY, 0, 0).checksum)
    }

    @Test fun `connect message announces the protocol version`() {
        val msg = AdbClient.connectMessage()
        assertEquals(AdbClient.A_CNXN, msg.command)
        assertEquals(AdbClient.PROTOCOL_VERSION, msg.arg0)
        assertEquals(AdbClient.MAX_PAYLOAD, msg.arg1)
        assertTrue(String(msg.data).startsWith("host::"))
    }

    @Test fun `rsa token signature verifies`() {
        val keypair = AdbClient.generateKeypair()
        val token = ByteArray(20) { it.toByte() }
        val sig = AdbClient.signToken(keypair.private, token)
        val verifier = Signature.getInstance("SHA1withRSA")
        verifier.initVerify(keypair.public)
        verifier.update(token)
        assertTrue(verifier.verify(sig))
    }

    @Test fun `keypair restores from its encoded form`() {
        val keypair = AdbClient.generateKeypair()
        val restored = AdbClient.restoreKeypair(keypair.private.encoded, keypair.public.encoded)
        assertArrayEquals(keypair.private.encoded, restored.private.encoded)
        assertArrayEquals(keypair.public.encoded, restored.public.encoded)
    }

    @Test fun `public key payload is non-empty`() {
        val keypair = AdbClient.generateKeypair()
        val payload = AdbClient.publicKeyPayload(keypair.public)
        assertTrue(payload.isNotEmpty())
        assertTrue(String(payload).contains("jarvis"))
    }

    @Test fun `handshake fails honestly when adbd demands TLS (A_STLS)`() {
        // Fake adbd over in-JVM pipes: the handshake is driven on
        // a Connection whose stream is a Piped pair, so no network
        // is involved. (A fake adbd over loopback sockets cannot
        // work in this sandbox — connect succeeds but accept never
        // fires and the bytes are black-holed, verified 2026-12-11
        // with a minimal accept/connect probe. The handshake only
        // ever sees the byte stream, so the branch is identical.)
        // The client must throw with the exact reason — never hang,
        // never claim a connection. (Finding B: the TLS upgrade
        // itself is a tracked follow-up, not silent behaviour.)
        val pipeIn = PipedInputStream()
        val pipeOut = PipedOutputStream(pipeIn)
        // The socket is never used for I/O here (input/output are
        // the pipes); an unconnected Socket is enough to build
        // the Connection.
        val conn = AdbClient.Connection(
            Socket(), pipeIn, ByteArrayOutputStream()
        )
        val writer = Thread {
            pipeOut.write(AdbClient.encode(AdbClient.AdbMessage(AdbClient.A_STLS, 0, 0)))
            pipeOut.flush()
        }
        writer.isDaemon = true
        writer.start()
        val keypair = AdbClient.generateKeypair()
        val failure = assertThrows(IllegalStateException::class.java) {
            AdbClient.handshake(conn, keypair)
        }
        assertTrue(failure.message!!.contains("A_STLS"))
        writer.join(5000)
    }
}
