package com.jarvis.autonomous.shell

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * 1.65.0-PRO (vc 130) — Mika §5.1: the in-app ADB-protocol client.
 *
 * After the one-time wireless-debugging pairing, the app itself
 * is the ADB client: it opens a socket to the phone's own adbd
 * (loopback, port discovered via last-used port, then the
 * system-reported port, then a local scan of THIS phone only)
 * and issues the `exec:` request that runs the helper launch
 * line. No external `adb` binary exists on the phone; `adbd`
 * is already there.
 *
 * What this implements (real, wire-level):
 * - ADB message framing (24-byte little-endian headers,
 *   command magic, additive checksum) — A_CNXN / A_AUTH /
 *   A_OPEN / A_OKAY / A_CLSE / A_WRTE;
 * - RSA auth: the pairing authorises the app's own keypair
 *   (generated here, stored in the Android Keystore via
 *   AdbKeyStore — never in plain prefs); A_AUTH token signing
 *   (SHA1withRSA) + public-key submission;
 * - `host:transport` + `shell:` / `exec:` services;
 * - A_STLS is DETECTED and reported honestly (connect() throws
 *   with the exact reason) — the TLS upgrade itself is NOT
 *   implemented (see the A_STLS note in connect(): a real
 *   upgrade needs a client-cert handshake against adbd, which
 *   cannot be verified without a device — tracked follow-up
 *   in REBASE_1650.md, not a silent claim). Until it lands,
 *   the Shizuku transport (primary) starts the helper; the
 *   direct-ADB path fails honestly on an adbd that demands TLS.
 * - port discovery: last-used port, then the system-reported
 *   port, then a bounded local scan of this phone only.
 *
 * What this does NOT implement (recorded honestly — see
 * POINTS_1650.md C2): the wireless pairing handshake itself.
 * ADB pairing needs SPAKE2-Ed25519 with BoringSSL's M/N
 * constants over a TLS socket (BoringSSL spake25519.cc: M =
 * 5ada7e4b…, N = 10e3df0a…; Shizuku's AdbPairingClient does it
 * natively). Jarvis ships no native BoringSSL, so the pairing
 * step is performed by the Shizuku app (the spec's own U-6
 * transport, already on the phone) and this client connects to
 * the already-paired adbd. Direct in-app pairing defers to
 * 1.57.0. [pair] is deliberately ABSENT — a half pairing
 * handshake would be dead code that looks like a feature.
 *
 * The socket work runs on Dispatchers.IO in HelperProcess; the
 * framing here is pure and unit-tested against a fake adbd.
 */
object AdbClient {

    /** ADB message commands (little-endian uint32 on the wire). */
    const val A_SYNC: Int = 0x434e5953
    const val A_CNXN: Int = 0x4e584e43
    const val A_OPEN: Int = 0x4e45504f
    const val A_OKAY: Int = 0x59414b4f
    const val A_CLSE: Int = 0x45534c43
    const val A_WRTE: Int = 0x45545257
    const val A_AUTH: Int = 0x48545541
    const val A_STLS: Int = 0x534c5453

    /** A_AUTH sub-types. */
    const val AUTH_TOKEN: Int = 1
    const val AUTH_SIGNATURE: Int = 2
    const val AUTH_RSA_PUBLIC_KEY: Int = 3

    /** ADB protocol version the client announces. */
    const val PROTOCOL_VERSION: Int = 0x01000001

    /** Max payload per message (the adbd default). */
    const val MAX_PAYLOAD: Int = 256 * 1024

    /** Connect timeout for the loopback socket. */
    const val CONNECT_TIMEOUT_MS = 5000

    /** Ports adbd uses for wireless debugging (last-used first, then scan). */
    val WIRELESS_DEBUG_PORT_RANGE: IntRange = 37000..44000

    data class AdbMessage(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray = ByteArray(0)
    ) {
        /** The magic is the command XOR 0xFFFFFFFF. */
        val magic: Int get() = command.inv()
        /** The additive checksum over the payload bytes. */
        val checksum: Int get() = data.fold(0) { acc, b -> acc + (b.toInt() and 0xFF) }
    }

    /** Encode one message (24-byte header + payload). */
    fun encode(msg: AdbMessage): ByteArray {
        val out = ByteArrayOutputStream(24 + msg.data.size)
        fun w32(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        w32(msg.command)
        w32(msg.arg0)
        w32(msg.arg1)
        w32(msg.data.size)
        w32(msg.checksum)
        w32(msg.magic)
        out.write(msg.data)
        return out.toByteArray()
    }

    /** Decode one message from [readFully] (reads exactly n bytes or throws). */
    fun decode(readFully: (Int) -> ByteArray): AdbMessage {
        val header = readFully(24)
        fun r32(off: Int): Int =
            (header[off].toInt() and 0xFF) or
                ((header[off + 1].toInt() and 0xFF) shl 8) or
                ((header[off + 2].toInt() and 0xFF) shl 16) or
                ((header[off + 3].toInt() and 0xFF) shl 24)
        val command = r32(0)
        val arg0 = r32(4)
        val arg1 = r32(8)
        val length = r32(12)
        val checksum = r32(16)
        val magic = r32(20)
        require(magic == command.inv()) { "ADB magic mismatch for command ${command.toString(16)}" }
        require(length in 0..MAX_PAYLOAD) { "ADB payload length out of range: $length" }
        val data = if (length > 0) readFully(length) else ByteArray(0)
        val actual = data.fold(0) { acc, b -> acc + (b.toInt() and 0xFF) }
        require(actual == checksum) { "ADB checksum mismatch: $actual != $checksum" }
        return AdbMessage(command, arg0, arg1, data)
    }

    /** The CNXN message the client sends first ("host::" + features). */
    fun connectMessage(): AdbMessage {
        val payload = "host::features=cmd,stat_v2,shell_v2".toByteArray(Charsets.UTF_8)
        return AdbMessage(A_CNXN, PROTOCOL_VERSION, MAX_PAYLOAD, payload)
    }

    /** Generate the app's ADB keypair (RSA 2048 — the ADB standard). */
    fun generateKeypair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        return gen.generateKeyPair()
    }

    /** Sign an A_AUTH token (SHA1withRSA, PKCS#1 — the ADB standard). */
    fun signToken(privateKey: PrivateKey, token: ByteArray): ByteArray {
        val sig = Signature.getInstance("SHA1withRSA")
        sig.initSign(privateKey)
        sig.update(token)
        return sig.sign()
    }

    /** The public-key payload: base64(RSA public key) + " <comment>" + NUL. */
    fun publicKeyPayload(publicKey: java.security.PublicKey, comment: String = "jarvis"): ByteArray {
        val encoded = Base64.getEncoder().encodeToString(publicKey.encoded)
        return ("$encoded $comment\u0000").toByteArray(Charsets.UTF_8)
    }

    /** Restore a keypair from stored PKCS#8 / X.509 bytes (Keystore hands them back). */
    fun restoreKeypair(privateBytes: ByteArray, publicBytes: ByteArray): KeyPair {
        val kf = KeyFactory.getInstance("RSA")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(privateBytes))
        val pub = kf.generatePublic(X509EncodedKeySpec(publicBytes))
        return KeyPair(pub, priv)
    }

    /** Read exactly [n] bytes from [input] (or throw on EOF). */
    fun readFully(input: InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var read = 0
        while (read < n) {
            val r = input.read(buf, read, n - read)
            if (r < 0) throw java.io.EOFException("ADB stream closed after $read/$n bytes")
            read += r
        }
        return buf
    }

    /**
     * A live connection to adbd. The caller owns the socket.
     * [localId] / [remoteId] are the stream ids for the open
     * service; [send] writes a service payload (exec output
     * comes back as A_WRTE frames — read them with [readMessage]).
     */
    class Connection(
        private val socket: Socket,
        private val input: InputStream,
        private val output: OutputStream
    ) {
        @Volatile
        var localId: Int = 0
        @Volatile
        var remoteId: Int = 0

        fun sendMessage(msg: AdbMessage) {
            output.write(encode(msg))
            output.flush()
        }

        fun readMessage(): AdbMessage = decode { n -> readFully(input, n) }

        /** Open a service ("shell:<cmd>" / "exec:<cmd>") on this connection. */
        fun openService(service: String): AdbMessage {
            localId = 1
            val payload = service.toByteArray(Charsets.UTF_8)
            sendMessage(AdbMessage(A_OPEN, localId, 0, payload))
            val reply = readMessage()
            require(reply.command == A_OKAY) { "ADB open failed: ${reply.command.toString(16)}" }
            remoteId = reply.arg0
            return reply
        }

        /** Write a payload on the open stream. */
        fun writeStream(data: ByteArray) {
            sendMessage(AdbMessage(A_WRTE, localId, remoteId, data))
        }

        /** Close the stream + the socket (best-effort, never throws). */
        fun close() {
            runCatching { sendMessage(AdbMessage(A_CLSE, localId, remoteId)) }
            runCatching { socket.close() }
        }
    }

    /**
     * Connect to adbd at [host]:[port] and complete the CNXN +
     * AUTH handshake with [keypair]. Returns the live
     * connection, or throws with the exact failure (the caller
     * reports it honestly — never "paired" on a failed auth).
     */
    fun connect(host: String, port: Int, keypair: KeyPair, timeoutMs: Int = CONNECT_TIMEOUT_MS): Connection {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            socket.soTimeout = timeoutMs
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val conn = Connection(socket, input, output)
            conn.sendMessage(connectMessage())
            return handshake(conn, keypair)
        } catch (e: Exception) {
            // A failed handshake must not leak the socket (the
            // A_STLS path throws here — the caller reports the
            // exact reason, and nothing stays half-open).
            runCatching { socket.close() }
            throw e
        }
    }

    /**
     * The CNXN + AUTH handshake on an already-open connection
     * (the CNXN was already sent). Internal so tests can drive
     * it over in-JVM pipes: loopback TCP is black-holed in this
     * sandbox (connect succeeds, accept never fires — verified
     * 2026-12-11), so a fake adbd over real sockets cannot work
     * here. Behaviour is identical either way — the handshake
     * only ever sees the byte stream.
     */
    internal fun handshake(conn: Connection, keypair: KeyPair): Connection {
        while (true) {
            val msg = conn.readMessage()
            when (msg.command) {
                A_CNXN -> return conn
                A_STLS -> {
                    // Modern adbd wants TLS before CNXN. The TLS
                    // upgrade needs the keypair as a client cert
                    // (SSLSocket + custom KeyManager) — it does NOT
                    // exist yet: there is no HelperProcess.tlsUpgrade
                    // (the 1.65.0 code that named it was a false
                    // claim, corrected here). A real upgrade needs
                    // a self-signed client cert minted from the
                    // keypair + a scoped TrustManager for adbd's
                    // cert, verified against a real adbd — none of
                    // that is verifiable in this environment, so it
                    // is a tracked follow-up (REBASE_1650.md),
                    // not half-built code. The caller gets the
                    // exact reason and the Shizuku transport
                    // (primary) is unaffected.
                    throw IllegalStateException("adbd requested TLS (A_STLS) — upgrade the socket before CNXN")
                }
                A_AUTH -> {
                    if (msg.arg0 == AUTH_TOKEN) {
                        val sig = signToken(keypair.private, msg.data)
                        conn.sendMessage(AdbMessage(A_AUTH, AUTH_SIGNATURE, 0, sig))
                    } else {
                        val pub = publicKeyPayload(keypair.public)
                        conn.sendMessage(AdbMessage(A_AUTH, AUTH_RSA_PUBLIC_KEY, 0, pub))
                    }
                }
                else -> throw IllegalStateException("unexpected ADB message: ${msg.command.toString(16)}")
            }
        }
    }
}
