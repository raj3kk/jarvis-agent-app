package com.jarvis.autonomous.shell

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log
import org.json.JSONObject
import java.net.ServerSocket
import java.security.MessageDigest

/**
 * 1.65.0-PRO (vc 130) — Mika §5.1: the helper entry point.
 *
 * Started by app_process with the app's own APK on the
 * classpath (no extra binary):
 * `CLASSPATH=<base.apk> app_process /system/bin
 * --nice-name=<pkg>:helper HelperMain <pkg> <app uid>
 * <cert fingerprint> <one-time token>`
 *
 * Authentication (both directions, §5.1.3): on start this
 * verifies (a) its own UID is 2000 (shell), (b) the passed
 * package UID matches Jarvis's UID, (c) the passed cert
 * fingerprint matches the release signing cert (read from the
 * APK via PackageManager — NEVER a hardcoded truncated value;
 * the cert SHA-256 in MEMORY.md is truncated). If any check
 * fails, the helper exits immediately and logs nothing
 * sensitive. The app verifies the helper by the socket
 * handshake (the one-time token, kept in memory only, rotated
 * on every restart).
 *
 * The helper then listens on loopback TCP [HelperProcess.HELPER_PORT]
 * and serves the allowlisted HelperProtocol ops via
 * ShellService. It serves one request at a time (the agent is
 * single-threaded by the seat) and exits when the app tells it
 * to (or when its process is killed — the app restarts it).
 *
 * This class runs ONLY as the helper process. It never runs in
 * the app process.
 */
object HelperMain {

    private const val TAG = "HelperMain"

    /** Shell UID (2000) — the helper must run as this, nothing else. */
    const val SHELL_UID = 2000

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            run(args)
        } catch (e: Exception) {
            // Never log anything sensitive; the exit code is the signal.
            Log.e(TAG, "helper failed: ${e.javaClass.simpleName}")
            Runtime.getRuntime().halt(1)
        }
    }

    private fun run(args: Array<String>) {
        if (args.size < 4) {
            Log.e(TAG, "helper: expected <pkg> <uid> <cert-sha256> <token>")
            Runtime.getRuntime().halt(2)
        }
        val pkg = args[0]
        val appUid = args[1].toIntOrNull() ?: -1
        val certSha256 = args[2].lowercase()
        val token = args[3]

        // (a) own UID must be 2000 (shell).
        if (Process.myUid() != SHELL_UID) {
            Log.e(TAG, "helper: wrong UID ${Process.myUid()} (expected $SHELL_UID)")
            Runtime.getRuntime().halt(3)
        }
        val context = makeApplicationContext(pkg)
            ?: run {
                Log.e(TAG, "helper: no application context")
                Runtime.getRuntime().halt(4)
                // Unreachable at runtime (halt never returns), but
                // without it this block types as Unit and the
                // Elvis infers Any for `context` — a latent
                // compile error the 1.65.0 harness caught (the
                // original slice never compiled HelperMain).
                error("helper: no application context")
            }
        // (b) the passed package UID must match Jarvis's UID.
        val pkgUid = runCatching {
            context.packageManager.getPackageUid(pkg, 0)
        }.getOrNull() ?: -1
        if (pkgUid != appUid || appUid < 0) {
            Log.e(TAG, "helper: package UID mismatch")
            Runtime.getRuntime().halt(5)
        }
        // (c) the passed cert fingerprint must match the release signing cert.
        val actualCert = releaseCertSha256(context, pkg)
        if (actualCert == null || actualCert.lowercase() != certSha256) {
            Log.e(TAG, "helper: cert fingerprint mismatch")
            Runtime.getRuntime().halt(6)
        }
        Log.i(TAG, "helper verified (uid=2000, pkg=$pkg) — listening")
        serve(context, token)
    }

    /** The release signing cert SHA-256, read from the APK (never hardcoded). */
    fun releaseCertSha256(context: Context, pkg: String): String? = runCatching {
        val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            context.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        }
        val signers = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() }?.let { bytes ->
                // Pre-P fallback: hash the raw signature bytes.
                return@runCatching bytes.firstOrNull()?.let { sha256Hex(it) }
            }
            null
        }
        val first = signers?.firstOrNull() ?: return null
        sha256Hex(first.toByteArray())
    }.getOrNull()

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Build an Application Context inside the app_process
     * helper (the framework does not attach one for a custom
     * main class). The Shizuku bootstrap shape: ActivityThread
     * + LoadedApk.makeApplication. Best-effort — null when it
     * cannot be built, and the helper exits (never runs blind).
     */
    fun makeApplicationContext(pkg: String): Context? = runCatching {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val systemMain = activityThreadClass.getMethod("systemMain")
        val thread = systemMain.invoke(null)
        val getApplication = activityThreadClass.getMethod("getApplication")
        (getApplication.invoke(thread) as? Application)?.applicationContext
            ?: run {
                // No attached Application yet — make one from the bound LoadedApk.
                val boundField = activityThreadClass.getDeclaredField("mBoundApplication").apply { isAccessible = true }
                val bound = boundField.get(thread) ?: return null
                val infoField = bound.javaClass.getDeclaredField("info").apply { isAccessible = true }
                val loadedApk = infoField.get(bound) ?: return null
                val makeApp = loadedApk.javaClass.getMethod("makeApplication", Boolean::class.javaPrimitiveType, android.app.Instrumentation::class.java)
                (makeApp.invoke(loadedApk, false, null) as? Application)?.applicationContext
            }
    }.getOrNull()

    /** Serve HelperProtocol IPC on loopback until told to stop (or killed). */
    private fun serve(context: Context, token: String) {
        val service = ShellService(context)
        val server = ServerSocket(HelperProcess.HELPER_PORT, 1, java.net.InetAddress.getByName("127.0.0.1"))
        Log.i(TAG, "helper IPC listening on 127.0.0.1:${HelperProcess.HELPER_PORT}")
        while (true) {
            val socket = runCatching { server.accept() }.getOrNull() ?: continue
            socket.use { s ->
                s.soTimeout = HelperProcess.IPC_TIMEOUT_MS
                val request = runCatching {
                    HelperProtocol.decode { n -> AdbClient.readFully(s.getInputStream(), n) }
                }.getOrNull()
                val response = handle(service, token, request)
                runCatching {
                    s.getOutputStream().write(HelperProtocol.encode(response.toJson()))
                    s.getOutputStream().flush()
                }
            }
        }
    }

    /** One IPC request -> one response (allowlist enforced; token checked first). */
    fun handle(service: ShellService, token: String, request: JSONObject?): HelperProtocol.Response {
        if (request == null) {
            return HelperProtocol.Response(false, error = "bad IPC frame")
        }
        val validated = HelperProtocol.validateRequest(request)
            ?: return HelperProtocol.Response(false, error = "op not allowlisted or forbidden param")
        if (validated.params.optString("_token", "") != token) {
            return HelperProtocol.Response(false, error = "bad token")
        }
        val params = validated.params
        return try {
            when (validated.op) {
                "ping" -> HelperProtocol.Response(true, JSONObject().put("pong", "ok"))
                "status" -> HelperProtocol.Response(
                    true, JSONObject().apply {
                        put("alive", true)
                        put("displayId", service.displayId)
                        put("trusted", service.trusted)
                        put("degradedReason", service.degradedReason)
                    }
                )
                "create_display" -> {
                    val width = params.optInt("width", 1080)
                    val height = params.optInt("height", 1920)
                    val density = params.optInt("densityDpi", 420)
                    val result = service.createDisplay(width, height, density)
                    HelperProtocol.Response(
                        result.displayId >= 0,
                        JSONObject().apply {
                            put("displayId", result.displayId)
                            put("trusted", result.trusted)
                            put("degraded", result.degraded)
                            put("reason", result.reason)
                        },
                        if (result.displayId < 0) result.reason else ""
                    )
                }
                "destroy_display" -> {
                    service.destroyDisplay()
                    HelperProtocol.Response(true, JSONObject().put("destroyed", true))
                }
                "launch_on_display" -> {
                    val pkg = params.optString("package", "")
                    val activity = params.optString("activity", "")
                    if (pkg.isBlank() || activity.isBlank()) {
                        HelperProtocol.Response(false, error = "package/activity blank")
                    } else {
                        val (ok, out) = service.launchOnDisplay(pkg, activity)
                        HelperProtocol.Response(ok, JSONObject().put("output", out), if (ok) "" else out)
                    }
                }
                "dump_tree" -> {
                    val (nodes, reason) = service.dumpTree()
                    if (nodes == null) HelperProtocol.Response(false, error = reason)
                    else HelperProtocol.Response(true, JSONObject().put("nodes", nodes))
                }
                "screenshot" -> {
                    val maxWidth = params.optInt("maxWidth", 768)
                    val bytes = service.latestFrame(maxWidth)
                    if (bytes == null) HelperProtocol.Response(false, error = "no frame (throttled or no display)")
                    else HelperProtocol.Response(
                        true, JSONObject().put("jpegBase64", android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                    )
                }
                "input_tap" -> {
                    val (ok, out) = service.inputOnDisplay(listOf("tap", params.optInt("x", 0).toString(), params.optInt("y", 0).toString()))
                    HelperProtocol.Response(ok, JSONObject().put("output", out), if (ok) "" else out)
                }
                "input_swipe" -> {
                    val (ok, out) = service.inputOnDisplay(
                        listOf(
                            "swipe",
                            params.optInt("x1", 0).toString(), params.optInt("y1", 0).toString(),
                            params.optInt("x2", 0).toString(), params.optInt("y2", 0).toString(),
                            params.optInt("durationMs", 350).toString()
                        )
                    )
                    HelperProtocol.Response(ok, JSONObject().put("output", out), if (ok) "" else out)
                }
                "input_text" -> {
                    val text = params.optString("text", "")
                    if (text.isBlank()) HelperProtocol.Response(false, error = "text blank")
                    else {
                        val (ok, out) = service.inputOnDisplay(listOf("text", text))
                        HelperProtocol.Response(ok, JSONObject().put("output", out), if (ok) "" else out)
                    }
                }
                "input_key" -> {
                    val key = params.optInt("keyCode", -1)
                    if (key < 0) HelperProtocol.Response(false, error = "keyCode missing")
                    else {
                        val (ok, out) = service.inputOnDisplay(listOf("keyevent", key.toString()))
                        HelperProtocol.Response(ok, JSONObject().put("output", out), if (ok) "" else out)
                    }
                }
                "grant_watchdog" -> {
                    val pkg = params.optString("package", "")
                    if (pkg.isBlank()) HelperProtocol.Response(false, error = "package blank")
                    else {
                        val (code1, out1, _) = service.runShell(arrayOf("pm", "grant", pkg, "android.permission.WRITE_SECURE_SETTINGS"))
                        val (code2, out2, _) = service.runShell(arrayOf("appops", "set", pkg, "ACCESS_RESTRICTED_SETTINGS", "allow"))
                        val ok = code1 == 0 && code2 == 0
                        HelperProtocol.Response(
                            ok, JSONObject().apply {
                                put("pmGrant", out1.take(300))
                                put("appOps", out2.take(300))
                            },
                            if (ok) "" else "pm grant: ${out1.take(200)}; appops: ${out2.take(200)}"
                        )
                    }
                }
                "set_wireless_debugging" -> {
                    val on = params.optBoolean("on", true)
                    val (code, out, _) = service.runShell(arrayOf("settings", "put", "global", "adb_wifi_enabled", if (on) "1" else "0"))
                    HelperProtocol.Response(code == 0, JSONObject().put("output", out.take(300)), if (code == 0) "" else out.take(300))
                }
                else -> HelperProtocol.Response(false, error = "unknown op ${validated.op}")
            }
        } catch (e: Exception) {
            HelperProtocol.Response(false, error = "${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
