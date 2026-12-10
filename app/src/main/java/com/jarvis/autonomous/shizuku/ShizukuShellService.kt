package com.jarvis.autonomous.shizuku

import android.content.Context
import androidx.annotation.Keep
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * 1.25.0 (Shizuku): the privileged shell runner.
 *
 * Instantiated by the Shizuku server via reflection (it tries the
 * (Context) constructor first, then the no-arg one — both must be
 * public). The Context it receives is a bare android.app.Application
 * created by the server: JarvisApplication is NOT instantiated and
 * onCreate() is NOT called in this process, so this class must NEVER
 * touch any Jarvis singleton, repository, or preference — it is pure
 * ProcessBuilder + Bundle, nothing else.
 *
 * Runs in a separate process (`com.jarvis.autonomous:shizuku-shell`)
 * as the shell identity (UID 2000 on a non-root phone, UID 0 on a
 * rooted phone). The app process talks to it over Binder through
 * [IShizukuShellService].
 *
 * Single-flight: the bridge ([ShizukuManager]) serialises calls with
 * a Mutex, so one exec at a time.
 */
@Keep
class ShizukuShellService : IShizukuShellService.Stub {

    /**
     * The Context the Shizuku server passes (a bare Application).
     * Stored ONLY so [isCallAudioInterceptable] can reach the
     * system AudioManager — nothing else in this class touches it,
     * and no Jarvis singleton, repository, or preference is ever
     * touched here (this process has no JarvisApplication).
     */
    private var serviceContext: Context? = null

    /**
     * 1.64.0 (call receive — Mika route): the two-way call-audio
     * engine. Created lazily on first use, from the stored Context
     * only — never from a Jarvis singleton (this process has no
     * JarvisApplication). Refuses to run unless this process is
     * shell (uid 2000) or root (uid 0); see ShellCallAudio.
     */
    private var callAudio: ShellCallAudio? = null

    private fun callAudio(): ShellCallAudio {
        return callAudio ?: ShellCallAudio(
            serviceContext ?: throw IllegalStateException("no Context in this process")
        ).also { callAudio = it }
    }

    /** Required constructor. */
    constructor() : super()

    /**
     * Constructor with Context (Shizuku API v13 tries this first).
     */
    @Keep
    @Suppress("unused")
    constructor(context: Context) : super() {
        serviceContext = context
    }

    override fun exec(command: String, timeoutMs: Int): android.os.Bundle {
        val timeout = timeoutMs.coerceAtLeast(1).toLong()
        var outText = ""
        var errText = ""
        return try {
            val proc = ProcessBuilder("sh", "-c", command)
                .directory(File("/"))
                .redirectErrorStream(false)
                .start()
            // Drain both streams concurrently to avoid pipe-buffer
            // deadlock (a full stdout/stderr buffer blocks the child).
            val outThread = Thread {
                runCatching { outText = proc.inputStream.bufferedReader().readText() }
            }
            val errThread = Thread {
                runCatching { errText = proc.errorStream.bufferedReader().readText() }
            }
            outThread.start()
            errThread.start()
            val finished = proc.waitFor(timeout, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
            }
            // Join with a cap: if a grandchild keeps a pipe open the
            // reader could block forever — never hang the binder
            // thread on it.
            outThread.join(2000)
            errThread.join(2000)
            android.os.Bundle().apply {
                putInt("code", if (finished) proc.exitValue() else 124)
                putString("out", outText)
                putString(
                    "err",
                    if (finished) errText
                    else (errText + "\n[timeout after ${timeoutMs}ms: $command]")
                )
            }
        } catch (e: Exception) {
            android.os.Bundle().apply {
                putInt("code", 127)
                putString("out", "")
                putString("err", e.message ?: e.javaClass.simpleName)
            }
        }
    }

    override fun exit() {
        destroy()
    }

    /**
     * 1.26.0 (M0 probe P3): calls the hidden
     * AudioManager.isPstnCallAudioInterceptable() in this process.
     * The shell UID holds CALL_AUDIO_INTERCEPTION, but the hidden
     * API itself may still refuse reflection on this build — that
     * is a real probe outcome (supported=false), not a crash: the
     * caller reports UNKNOWN and the audio engine is not built.
     * Catches Throwable on purpose: hidden-API enforcement throws
     * Errors (not Exceptions) on some builds.
     */
    override fun isCallAudioInterceptable(): android.os.Bundle {
        val ctx = serviceContext
        if (ctx == null) {
            return android.os.Bundle().apply {
                putBoolean("supported", false)
                putBoolean("interceptable", false)
                putString("error", "no Context in this process")
            }
        }
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val method = android.media.AudioManager::class.java.getMethod(
                "isPstnCallAudioInterceptable"
            )
            val result = method.invoke(am) as? Boolean
            android.os.Bundle().apply {
                putBoolean("supported", result != null)
                putBoolean("interceptable", result == true)
                putString("error", if (result == null) "method returned null" else "")
            }
        } catch (t: Throwable) {
            android.os.Bundle().apply {
                putBoolean("supported", false)
                putBoolean("interceptable", false)
                putString(
                    "error",
                    (t.javaClass.simpleName + ": " + (t.message ?: "")).take(300)
                )
            }
        }
    }

    /**
     * 1.64.0 (call receive — Mika route): the five call-audio
     * Binder entries. Each runs in this shell-uid process (never
     * the app process — the app uid can never hold
     * CAPTURE_AUDIO_OUTPUT). Every call is guarded: no Context,
     * or a wrong UID, returns ok=false instead of throwing across
     * the Binder. See ShellCallAudio for the engine + Bundle shapes.
     */
    override fun probeCallAudio(mode: Int): android.os.Bundle {
        return runCatching { callAudio().probe(mode) }
            .getOrElse { e -> errorBundle(e) }
    }

    override fun openCallAudio(mode: Int, owner: String): android.os.Bundle {
        return runCatching { callAudio().open(mode, owner) }
            .getOrElse { e -> errorBundle(e) }
    }

    override fun stopCallAudio(owner: String): android.os.Bundle {
        return runCatching { callAudio().stop(owner) }
            .getOrElse { e -> errorBundle(e) }
    }

    override fun flushCallAudio(owner: String): android.os.Bundle {
        return runCatching { callAudio().flush(owner) }
            .getOrElse { e -> errorBundle(e) }
    }

    override fun callAudioStats(owner: String): android.os.Bundle {
        return runCatching { callAudio().stats(owner) }
            .getOrElse { e -> errorBundle(e) }
    }

    private fun errorBundle(e: Throwable): android.os.Bundle =
        android.os.Bundle().apply {
            putBoolean("ok", false)
            putString("error", (e.javaClass.simpleName + ": " + (e.message ?: "")).take(300))
            putBoolean("verified", false)
        }

    /**
     * Called by the Shizuku server with transaction 16777115
     * (oneway) when the service is removed. Must terminate the
     * process — otherwise a shell-UID process lingers after unbind.
     */
    override fun destroy() {
        exitProcess(0)
    }
}
