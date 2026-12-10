package com.jarvis.autonomous.shell

import android.content.Context
import android.util.Log
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.Socket
import java.security.KeyPair
import java.security.KeyStore
import java.util.UUID

/**
 * 1.65.0-PRO (vc 130) — Mika §5.1: the helper lifecycle.
 *
 * The helper is a second process running as the shell UID
 * (2000), started with the app's own APK on the classpath — no
 * extra binary is shipped or downloaded. Launch line (Mika's,
 * verified against the published source read):
 * `CLASSPATH=<base.apk> app_process /system/bin
 * --nice-name=<pkg>:helper <HelperMain class> <pkg> <app uid>
 * <cert fingerprint> <one-time token>`
 *
 * Start transports (in order):
 * 1. Shizuku (PRIMARY in 1.65.0 — see AdbClient's C2 note):
 *    the Shizuku app already performed the wireless pairing
 *    (its native SPAKE2), and its UserService (shell UID) runs
 *    the launch line. Same one-time Wi-Fi session, same
 *    6-digit code — the code is entered in the Shizuku app's
 *    pairing flow, not re-implemented here.
 * 2. Direct ADB: AdbClient connects to the already-paired
 *    adbd (loopback, discovered port) and execs the launch
 *    line. Used after a pairing the system already holds.
 *
 * The app verifies the helper by the socket handshake (a
 * one-time token minted at start, kept in memory only, rotated
 * on every restart). The helper verifies itself (UID 2000, pkg
 * UID, cert fingerprint) in HelperMain — if any check fails it
 * exits immediately and logs nothing sensitive.
 *
 * The helper listens on loopback TCP [HELPER_PORT] (token-gated
 * HelperProtocol IPC). No other process on the phone can use
 * it without the token, and the token never leaves the app.
 */
object HelperProcess {

    private const val TAG = "HelperProcess"

    /** Loopback port the helper listens on (token-gated IPC). */
    const val HELPER_PORT = 18791

    /** IPC socket timeout. */
    const val IPC_TIMEOUT_MS = 10_000

    /** Keystore alias for the app's ADB keypair (RSA 2048). */
    const val ADB_KEY_ALIAS = "jarvis-adb"

    enum class HelperState {
        /** Never paired / no transport available. */
        NOT_PAIRED,
        /** Paired (Shizuku running or adbd reachable) but the helper is down. */
        PAIRED_DOWN,
        /** Helper process alive + handshake token valid. */
        ALIVE,
        /** Helper down with a reason (reported honestly, never "ready"). */
        DOWN
    }

    data class Status(
        val state: HelperState,
        val displayId: Int = -1,
        val trusted: Boolean = false,
        val transport: String = "",
        val reason: String = ""
    )

    /** The current one-time IPC token (memory only, rotated on every start). */
    @Volatile
    private var ipcToken: String = ""

    @Volatile
    private var lastTransport: String = ""

    /** Mint a fresh IPC token (called on every helper start). */
    fun mintToken(): String {
        ipcToken = UUID.randomUUID().toString().replace("-", "")
        return ipcToken
    }

    /** The app's ADB keypair, from the Android Keystore (generated once, never leaves the Keystore). */
    fun adbKeypair(context: Context): KeyPair? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getEntry(ADB_KEY_ALIAS, null) as? KeyStore.PrivateKeyEntry
        if (existing != null) return KeyPair(existing.certificate.publicKey, existing.privateKey)
        val gen = android.security.keystore.KeyPairGeneratorSpec.Builder(context)
            .setAlias(ADB_KEY_ALIAS)
            .setSubject(javax.security.auth.x500.X500Principal("CN=Jarvis ADB"))
            .setSerialNumber(java.math.BigInteger.ONE)
            .setStartDate(java.util.Date())
            .setEndDate(java.util.Date(System.currentTimeMillis() + 10L * 365 * 24 * 60 * 60 * 1000))
            .build()
        val kpg = java.security.KeyPairGenerator.getInstance("RSA", "AndroidKeyStore")
        kpg.initialize(gen)
        kpg.generateKeyPair()
    }.getOrNull()

    /** The helper launch line (Mika's shape, Jarvis args). */
    fun launchLine(context: Context, certSha256: String, token: String): String {
        val baseApk = context.applicationInfo.sourceDir
        val uid = android.os.Process.myUid()
        return "CLASSPATH=$baseApk app_process /system/bin " +
            "--nice-name=${context.packageName}:helper " +
            "com.jarvis.autonomous.shell.HelperMain " +
            "${context.packageName} $uid $certSha256 $token"
    }

    /** Start the helper via the Shizuku transport (primary). */
    suspend fun startViaShizuku(context: Context, certSha256: String): Status = withContext(Dispatchers.IO) {
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) {
            return@withContext Status(HelperState.NOT_PAIRED, reason = "Shizuku not ready — Shizuku app kholo aur Start dabao (isi Wi-Fi session mein)")
        }
        val token = mintToken()
        val line = launchLine(context, certSha256, token)
        val result = ShizukuManager.exec(line, timeoutMs = 15_000)
        val out = result.getOrNull() ?: ""
        // app_process detaches: a successful start prints nothing on stdout; a failure prints the error.
        if (result.isFailure || out.contains("Error", ignoreCase = true)) {
            return@withContext Status(HelperState.DOWN, reason = "helper start via Shizuku failed: ${out.take(200)}")
        }
        lastTransport = "shizuku"
        // The helper takes a moment to open its IPC socket — the health check proves it, not the exec.
        val health = ping()
        if (!health) {
            return@withContext Status(HelperState.DOWN, reason = "helper started but IPC ping failed — check Phone Control self-check")
        }
        Status(HelperState.ALIVE, transport = "shizuku")
    }

    /** Start the helper via direct ADB (already-paired adbd). */
    suspend fun startViaAdb(context: Context, certSha256: String, host: String, port: Int): Status = withContext(Dispatchers.IO) {
        val keypair = adbKeypair(context)
            ?: return@withContext Status(HelperState.DOWN, reason = "ADB keypair unavailable (Keystore)")
        val token = mintToken()
        val line = launchLine(context, certSha256, token)
        val conn = runCatching { AdbClient.connect(host, port, keypair) }.getOrElse { e ->
            return@withContext Status(HelperState.DOWN, reason = "adbd connect failed ($host:$port): ${e.message}")
        }
        try {
            conn.openService("exec:$line")
        } catch (e: Exception) {
            conn.close()
            return@withContext Status(HelperState.DOWN, reason = "adbd exec failed: ${e.message}")
        }
        lastTransport = "adb"
        conn.close()
        val health = ping()
        if (!health) {
            return@withContext Status(HelperState.DOWN, reason = "helper started but IPC ping failed")
        }
        Status(HelperState.ALIVE, transport = "adb")
    }

    /** One IPC call to the helper (token-gated). Null on any failure (never a fake ok). */
    fun call(op: String, params: JSONObject = JSONObject()): JSONObject? {
        val token = ipcToken
        if (token.isBlank()) return null
        return runCatching {
            val socket = Socket()
            socket.connect(java.net.InetSocketAddress("127.0.0.1", HELPER_PORT), IPC_TIMEOUT_MS)
            socket.soTimeout = IPC_TIMEOUT_MS
            socket.use { s ->
                val request = HelperProtocol.Request(op, params.apply { put("_token", token) })
                s.getOutputStream().write(HelperProtocol.encode(request.toJson()))
                s.getOutputStream().flush()
                val response = HelperProtocol.decode { n -> AdbClient.readFully(s.getInputStream(), n) }
                val validated = HelperProtocol.validateResponse(response) ?: return null
                if (!validated.ok) {
                    Log.w(TAG, "helper op $op failed: ${validated.error}")
                    return null
                }
                validated.data
            }
        }.getOrNull()
    }

    /** Ping the helper (handshake token valid). */
    fun ping(): Boolean {
        val data = call("ping") ?: return false
        return data.optString("pong", "") == "ok"
    }

    /** Full status (helper + display) for Phone Control / self-check. */
    fun status(): Status {
        val data = call("status") ?: return Status(HelperState.DOWN, reason = "helper IPC unreachable")
        val alive = data.optBoolean("alive", false)
        if (!alive) return Status(HelperState.DOWN, reason = data.optString("reason", "helper reports not alive"))
        return Status(
            state = HelperState.ALIVE,
            displayId = data.optInt("displayId", -1),
            trusted = data.optBoolean("trusted", false),
            transport = lastTransport,
            reason = ""
        )
    }

    /** Stop the helper (destroy the display first, then exit the process). */
    fun stop(): Boolean {
        val data = call("destroy_display")
        val stopped = data != null
        ipcToken = ""
        JarvisStateRepository.addDiagnostic("phone-control", "HELPER_STOP", "helper stopped (display destroyed=$stopped)")
        return stopped
    }

    /** Port discovery for adbd: last-used port, then the system-reported port, then a bounded local scan. */
    fun discoverAdbPort(context: Context, lastUsedPort: Int): Int? {
        if (lastUsedPort in AdbClient.WIRELESS_DEBUG_PORT_RANGE) {
            if (isAdbPortOpen(lastUsedPort)) return lastUsedPort
        }
        // System-reported port (hidden Global setting "adb_wifi_port" — read-only, best-effort).
        val reported = runCatching {
            android.provider.Settings.Global.getInt(context.contentResolver, "adb_wifi_port", -1)
        }.getOrDefault(-1)
        if (reported in AdbClient.WIRELESS_DEBUG_PORT_RANGE && isAdbPortOpen(reported)) return reported
        // Bounded local scan of THIS phone only (loopback, common wireless-debug ports first).
        val candidates = listOf(5555, 37123, 37465, 40000) +
            AdbClient.WIRELESS_DEBUG_PORT_RANGE.filter { it % 997 == 0 }
        for (port in candidates) {
            if (isAdbPortOpen(port)) return port
        }
        return null
    }

    private fun isAdbPortOpen(port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(java.net.InetSocketAddress("127.0.0.1", port), 300)
            true
        }
    }.getOrDefault(false)
}
