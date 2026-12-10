package com.jarvis.autonomous.shizuku

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * 1.64.0 (call receive — Mika route): two-way cellular call audio,
 * hosted in the Shizuku shell-uid process (uid 2000).
 *
 * Design (verified from source — wangzan101/Mika, Apache-2.0, HEAD
 * 78cd46c5312b; see ~/workspace/call-receive/mika-audio-mechanism.md):
 * Android 13+ PSTN call-audio redirection (CALL_AUDIO_INTERCEPTION)
 * plus a shell-privileged DIRECT fallback, both executed ONLY in a
 * helper running as Android shell. The helper opens an AudioRecord
 * on VOICE_DOWNLINK (caller -> 16 kHz PCM pipe -> app/STT) and an
 * AudioTrack tagged for the PSTN path (app/TTS 24 kHz PCM pipe ->
 * cellular uplink), mutes the handset mic through Telecom first so
 * room audio does not leak into the uplink, and polices
 * routing/health itself. It is NOT speakerphone/mic loopback and NOT
 * the getCallDownlinkExtractionAudioRecord / getCallUplinkInjection-
 * AudioTrack pair.
 *
 * This file is a clean-room reimplementation of that design for
 * Jarvis's Shizuku shell service (Mika's own Shizuku transport —
 * the same ShellService over a Shizuku UserService — so no separate
 * wireless-debugging helper process is needed). Apache-2.0 permits
 * this reuse with attribution preserved; the mechanism, constants
 * and policies below follow Mika's ShellCallAudio.kt, including the
 * RedirectApi reflection surface, the pump, and the liveness /
 * rebuild policies. Portions of Mika's ShellContext are adapted
 * from scrcpy (Genymobile, Apache-2.0) — no ShellContext code is
 * copied here.
 *
 * Differences from Mika (deliberate, documented):
 * - Pipes use blocking Java streams on dedicated threads instead of
 *   android.system.Os.poll — same behaviour, fewer native calls.
 * - No VirtualDisplay / helper-launch code: Shizuku owns the
 *   process lifetime here.
 * - No per-vendor mute quirk table beyond the Huawei rule: Vivo /
 *   OriginOS has NO quirk in Mika's code and none is invented here
 *   — Vivo behaviour is empirical (Phase 0 + P10 decide it).
 *
 * Runs ONLY as shell (uid 2000, or 0 under root). The app process
 * talks to it over the IShizukuShellService Binder (probe/open/stop/
 * flush/stats). Nothing here touches a Jarvis singleton — this
 * process has no JarvisApplication.
 */
class ShellCallAudio(private val context: Context) {

    companion object {
        private const val TAG = "ShellCallAudio"
        const val SHELL_UID = 2000

        /** Modes on the AIDL wire (mirror Mika's AUTO/DIRECT/REDIRECT). */
        const val MODE_AUTO = 0
        const val MODE_DIRECT = 1
        const val MODE_REDIRECT = 2

        const val CAPTURE_RATE = 16000
        const val PLAY_RATE = 24000
        private const val FRAME_MS = 20
        private const val CAPTURE_FRAME_SAMPLES = CAPTURE_RATE / (1000 / FRAME_MS) // 320
        private const val PLAY_FRAME_SAMPLES = PLAY_RATE / (1000 / FRAME_MS) // 480

        /** Downlink stall / dead-capture thresholds (Mika values). */
        private const val CAPTURE_LOUD_PEAK = 24
        private const val MAX_CAPTURE_REBUILDS = 4
        private const val MAX_TRACK_REBUILDS_PER_15S = 3
        private const val ROUTE_TIMEOUT_MS = 700L
        private const val MAX_CAPTURE_SILENCED_MS = 2_000L
        private const val BRIDGE_NO_BYTES_MS = 7_000L

        fun backendName(mode: Int): String = when (mode) {
            MODE_DIRECT -> "DIRECT"
            MODE_REDIRECT -> "REDIRECT"
            else -> "AUTO"
        }
    }

    // ---- Session state (one session at a time) ----

    private val lock = Any()
    private var owner: String? = null
    private var backend: Int = MODE_AUTO
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var downRead: ParcelFileDescriptor? = null
    private var downWrite: ParcelFileDescriptor? = null
    private var upRead: ParcelFileDescriptor? = null
    private var upWrite: ParcelFileDescriptor? = null
    private val running = AtomicBoolean(false)
    private val downBytes = AtomicLong(0)
    private val upBytes = AtomicLong(0)
    private val rebuilds = AtomicInteger(0)
    private val trackRebuilds = AtomicInteger(0)
    private var trackRebuildWindowStartMs = 0L
    private var lastDownReadMs = 0L
    private var sessionStartMs = 0L
    private var lastError: String = ""
    private var silenced = false
    private var pumpDown: Thread? = null
    private var pumpUp: Thread? = null
    private var monitor: Thread? = null
    @Volatile private var lastDownPeak = 0
    @Volatile private var lastTrackHeadPosition = 0
    @Volatile private var lastTrackHeadMs = 0L
    /** Set by flush(): the pump thread discards uplink bytes while set. */
    @Volatile private var drainUplink = false
    /**
     * Bumped on every (re)build: a pump thread whose generation no
     * longer matches stops at once, so a rebuild never leaves two
     * pumps feeding the same track / record (AudioRecord.read does
     * not unblock on interrupt — the old thread must exit by
     * generation, not by interruption).
     */
    @Volatile private var sessionGeneration = 0

    private fun am(): AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun uidOk(): Boolean =
        Process.myUid() == SHELL_UID || Process.myUid() == 0

    private fun errBundle(error: String): Bundle = Bundle().apply {
        putBoolean("ok", false)
        putString("error", error)
        putBoolean("verified", false)
    }

    // ---- Hidden-API reflection (Mika RedirectApi) ----

    private object RedirectApi {
        var callRedirectPstn: Int? = null
        var usageCallAssistant: Int? = null
        var setSystemUsage: java.lang.reflect.Method? = null
        var setInternalCapturePreset: java.lang.reflect.Method? = null
        var recordSetAudioAttributes: java.lang.reflect.Method? = null
        var recordSetCallRedirectionMode: java.lang.reflect.Method? = null
        var trackSetCallRedirectionMode: java.lang.reflect.Method? = null
        var resolved = false

        fun resolve(): Boolean {
            if (resolved) return callRedirectPstn != null
            resolved = true
            try {
                callRedirectPstn = AudioManager::class.java
                    .getField("CALL_REDIRECT_PSTN").getInt(null)
                usageCallAssistant = AudioAttributes::class.java
                    .getField("USAGE_CALL_ASSISTANT").getInt(null)
                setSystemUsage = AudioAttributes.Builder::class.java.getMethod(
                    "setSystemUsage", Int::class.javaPrimitiveType
                )
                setInternalCapturePreset = AudioAttributes.Builder::class.java.getMethod(
                    "setInternalCapturePreset", Int::class.javaPrimitiveType
                )
                recordSetAudioAttributes = AudioRecord.Builder::class.java.getMethod(
                    "setAudioAttributes", AudioAttributes::class.java
                )
                recordSetCallRedirectionMode = AudioRecord.Builder::class.java.getMethod(
                    "setCallRedirectionMode", Int::class.javaPrimitiveType
                )
                trackSetCallRedirectionMode = AudioTrack.Builder::class.java.getMethod(
                    "setCallRedirectionMode", Int::class.javaPrimitiveType
                )
            } catch (t: Throwable) {
                Log.w(TAG, "RedirectApi resolve failed: ${t.javaClass.simpleName}")
                callRedirectPstn = null
            }
            return callRedirectPstn != null
        }
    }

    private fun isInterceptable(): Boolean {
        return try {
            val m = AudioManager::class.java.getMethod("isPstnCallAudioInterceptable")
            (m.invoke(am()) as? Boolean) == true
        } catch (t: Throwable) {
            false
        }
    }

    private fun telephonyDevice(direction: Int): AudioDeviceInfo? {
        return try {
            am().getDevices(direction).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_TELEPHONY
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun hasPermission(perm: String): Boolean =
        context.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    // ---- Probe ----

    fun probe(mode: Int): Bundle {
        if (!uidOk()) return errBundle("Call audio must run as Android shell (uid 2000)")
        val candidates = when (mode) {
            MODE_DIRECT -> listOf(MODE_DIRECT, MODE_REDIRECT)
            MODE_REDIRECT -> listOf(MODE_REDIRECT, MODE_DIRECT)
            else -> listOf(MODE_DIRECT, MODE_REDIRECT)
        }
        for (candidate in candidates) {
            val (ok, error) = probeBackend(candidate)
            if (ok) {
                return Bundle().apply {
                    putBoolean("ok", true)
                    putString("backend", backendName(candidate))
                    putBoolean("interceptable", isInterceptable())
                    putString("error", "")
                    putBoolean("verified", false)
                }
            }
            Log.w(TAG, "probe ${backendName(candidate)} unavailable: $error")
        }
        return errBundle("No call-audio backend available on this phone")
    }

    private fun probeBackend(mode: Int): Pair<Boolean, String> {
        return when (mode) {
            MODE_DIRECT -> {
                if (!hasPermission(android.Manifest.permission.RECORD_AUDIO)) {
                    return false to "shell lacks RECORD_AUDIO"
                }
                if (!hasPermission(android.Manifest.permission.CAPTURE_AUDIO_OUTPUT)) {
                    return false to "shell lacks CAPTURE_AUDIO_OUTPUT"
                }
                if (!hasPermission(android.Manifest.permission.MODIFY_PHONE_STATE)) {
                    return false to "shell lacks MODIFY_PHONE_STATE"
                }
                if (telephonyDevice(AudioManager.GET_DEVICES_INPUTS) == null ||
                    telephonyDevice(AudioManager.GET_DEVICES_OUTPUTS) == null
                ) {
                    return false to "no TYPE_TELEPHONY device in both directions"
                }
                true to ""
            }
            MODE_REDIRECT -> {
                if (android.os.Build.VERSION.SDK_INT < 33) {
                    return false to "redirect needs Android 13+"
                }
                if (!hasPermission("android.permission.CALL_AUDIO_INTERCEPTION")) {
                    return false to "shell lacks CALL_AUDIO_INTERCEPTION"
                }
                if (!RedirectApi.resolve()) {
                    return false to "hidden RedirectApi not resolvable on this build"
                }
                if (!isInterceptable()) {
                    return false to "Android audio policy does not expose PSTN interception"
                }
                true to ""
            }
            else -> false to "unknown mode"
        }
    }

    // ---- Open / stop / flush / stats ----

    fun open(mode: Int, ownerName: String): Bundle {
        if (!uidOk()) return errBundle("Call audio must run as Android shell (uid 2000)")
        synchronized(lock) {
            if (running.get()) return errBundle("call audio already open")
            if (am().mode != AudioManager.MODE_IN_CALL) {
                return errBundle("cellular_audio_not_ready")
            }
            // Mic-mute precondition (Mika §5.5): the handset mic
            // must be muted through Telecom before audio opens, so
            // room audio never leaks into the uplink. Huawei is the
            // only known family where muting kills the injection —
            // Vivo has no such quirk in Mika's code and none is
            // assumed here.
            if (!am().isMicrophoneMute) {
                return errBundle("mic_not_muted")
            }
            val candidates = when (mode) {
                MODE_DIRECT -> listOf(MODE_DIRECT, MODE_REDIRECT)
                MODE_REDIRECT -> listOf(MODE_REDIRECT, MODE_DIRECT)
                else -> listOf(MODE_DIRECT, MODE_REDIRECT)
            }
            var lastErrorText = ""
            for (candidate in candidates) {
                val (ok, error) = probeBackend(candidate)
                if (!ok) {
                    lastErrorText = error
                    continue
                }
                try {
                    startSession(candidate, ownerName)
                    return Bundle().apply {
                        putBoolean("ok", true)
                        putString("backend", backendName(candidate))
                        putInt("captureRate", CAPTURE_RATE)
                        putInt("playRate", PLAY_RATE)
                        putParcelable("downlink", downRead)
                        putParcelable("uplink", upWrite)
                        putString("error", "")
                        putBoolean("verified", false)
                    }
                } catch (e: Exception) {
                    lastErrorText = e.message ?: e.javaClass.simpleName
                    Log.w(TAG, "open ${backendName(candidate)} failed: $lastErrorText")
                    releaseLocked()
                }
            }
            lastError = lastErrorText
            return errBundle(lastErrorText.ifBlank { "could not open call audio" })
        }
    }

    private fun startSession(mode: Int, ownerName: String) {
        val rec = buildRecord(mode)
        val trk = buildTrack(mode)
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            runCatching { trk.release() }
            throw IllegalStateException("AudioRecord not initialised")
        }
        if (trk.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { rec.release() }
            runCatching { trk.release() }
            throw IllegalStateException("AudioTrack not initialised")
        }
        val down = ParcelFileDescriptor.createPipe()
        val up = ParcelFileDescriptor.createPipe()
        record = rec
        track = trk
        downRead = down[0]
        downWrite = down[1]
        upRead = up[0]
        upWrite = up[1]
        owner = ownerName
        backend = mode
        sessionGeneration++
        downBytes.set(0)
        upBytes.set(0)
        rebuilds.set(0)
        trackRebuilds.set(0)
        trackRebuildWindowStartMs = System.currentTimeMillis()
        lastError = ""
        silenced = false
        sessionStartMs = System.currentTimeMillis()
        lastDownReadMs = sessionStartMs
        running.set(true)
        // Prime the track with silence, then verify the route is
        // telephony (a redirect track may hide its sink — a known
        // speaker is never ready, per Mika).
        trk.play()
        primeSilence(trk)
        val deadline = System.currentTimeMillis() + ROUTE_TIMEOUT_MS
        var routedOk = mode == MODE_REDIRECT
        while (System.currentTimeMillis() < deadline) {
            val dev = runCatching { trk.routedDevice }.getOrNull()
            if (dev != null) {
                routedOk = dev.type == AudioDeviceInfo.TYPE_TELEPHONY
                break
            }
            Thread.sleep(50)
        }
        if (!routedOk) {
            throw IllegalStateException("Telephony uplink routing was rejected")
        }
        rec.startRecording()
        pumpDown = Thread({ pumpDownLoop() }, "jarvis-call-pump-down").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
        pumpUp = Thread({ pumpUpLoop() }, "jarvis-call-pump-up").apply {
            priority = Thread.MAX_PRIORITY
            isDaemon = true
            start()
        }
        monitor = Thread({ monitorLoop() }, "jarvis-call-monitor").apply {
            isDaemon = true
            start()
        }
    }

    private fun buildRecord(mode: Int): AudioRecord {
        val format = AudioFormat.Builder()
            .setSampleRate(CAPTURE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(
            CAPTURE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val builder = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_DOWNLINK)
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuf, CAPTURE_FRAME_SAMPLES * 2 * 4))
        if (mode == MODE_REDIRECT) {
            val redirect = RedirectApi.callRedirectPstn
                ?: throw IllegalStateException("RedirectApi not resolved")
            val attrsBuilder = AudioAttributes.Builder()
            RedirectApi.setInternalCapturePreset?.invoke(
                attrsBuilder, MediaRecorder.AudioSource.VOICE_DOWNLINK
            )
            val attrs = attrsBuilder.build()
            RedirectApi.recordSetAudioAttributes?.invoke(builder, attrs)
            RedirectApi.recordSetCallRedirectionMode?.invoke(builder, redirect)
        }
        val rec = builder.build()
        if (rec.audioSource != MediaRecorder.AudioSource.VOICE_DOWNLINK) {
            runCatching { rec.release() }
            throw IllegalStateException("The recorder is not using the cellular downlink source")
        }
        return rec
    }

    private fun buildTrack(mode: Int): AudioTrack {
        val format = AudioFormat.Builder()
            .setSampleRate(PLAY_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(
            PLAY_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val builder = AudioTrack.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuf, PLAY_FRAME_SAMPLES * 2 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (mode == MODE_REDIRECT) {
            val redirect = RedirectApi.callRedirectPstn
                ?: throw IllegalStateException("RedirectApi not resolved")
            val usageAssistant = RedirectApi.usageCallAssistant
                ?: throw IllegalStateException("RedirectApi not resolved")
            val attrsBuilder = AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            RedirectApi.setSystemUsage?.invoke(attrsBuilder, usageAssistant)
            builder.setAudioAttributes(attrsBuilder.build())
            RedirectApi.trackSetCallRedirectionMode?.invoke(builder, redirect)
        } else {
            builder.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        }
        val trk = builder.build()
        if (mode == MODE_DIRECT) {
            val dev = telephonyDevice(AudioManager.GET_DEVICES_OUTPUTS)
                ?: throw IllegalStateException("no telephony output device")
            if (!trk.setPreferredDevice(dev)) {
                throw IllegalStateException("Telephony uplink routing was rejected")
            }
        }
        return trk
    }

    private fun primeSilence(trk: AudioTrack) {
        val silence = ByteArray(PLAY_FRAME_SAMPLES * 2)
        runCatching { trk.write(silence, 0, silence.size) }
    }

    // ---- Pump threads ----

    private fun pumpDownLoop() {
        val gen = sessionGeneration
        val rec = record ?: return
        val out = downWrite?.let { FileOutputStream(it.fileDescriptor) } ?: return
        val buf = ShortArray(CAPTURE_FRAME_SAMPLES)
        try {
            while (running.get() && sessionGeneration == gen) {
                val read = rec.read(buf, 0, buf.size)
                // Any negative read ends this pump: ERROR_DEAD_OBJECT,
                // ERROR_INVALID_OPERATION (record stopped under us by
                // a rebuild) and ERROR_BAD_VALUE are all terminal for
                // this record instance — spinning on them (continue)
                // would burn CPU. The rebuild starts a fresh pump.
                if (read < 0) break
                if (read == 0) continue
                var peak = 0
                for (i in 0 until read) {
                    val a = abs(buf[i].toInt())
                    if (a > peak) peak = a
                }
                lastDownPeak = peak
                lastDownReadMs = System.currentTimeMillis()
                val bytes = ByteArray(read * 2)
                for (i in 0 until read) {
                    bytes[i * 2] = (buf[i].toInt() and 0xFF).toByte()
                    bytes[i * 2 + 1] = ((buf[i].toInt() shr 8) and 0xFF).toByte()
                }
                try {
                    out.write(bytes)
                    out.flush()
                    downBytes.addAndGet(bytes.size.toLong())
                } catch (e: Exception) {
                    break // pipe closed — session ends
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "pump down ended: ${e.javaClass.simpleName}")
        } finally {
            runCatching { out.close() }
        }
    }

    private fun pumpUpLoop() {
        val gen = sessionGeneration
        val inp = upRead?.let { FileInputStream(it.fileDescriptor) } ?: return
        val buf = ByteArray(PLAY_FRAME_SAMPLES * 2)
        try {
            while (running.get() && sessionGeneration == gen) {
                val trk = track ?: break
                val read = try {
                    inp.read(buf)
                } catch (e: Exception) {
                    break
                }
                if (read <= 0) break
                if (drainUplink) continue // flush(): discard, do not play
                var off = 0
                while (off < read && running.get()) {
                    val written = trk.write(buf, off, read - off)
                    if (written < 0) break
                    if (written == 0) {
                        Thread.sleep(5)
                        continue
                    }
                    off += written
                    upBytes.addAndGet(written.toLong())
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "pump up ended: ${e.javaClass.simpleName}")
        } finally {
            runCatching { inp.close() }
        }
    }

    private fun monitorLoop() {
        var quietSinceMs = 0L
        var silenceSinceMs = 0L
        try {
            while (running.get()) {
                Thread.sleep(100)
                val now = System.currentTimeMillis()
                val rec = record
                val trk = track
                if (rec == null || trk == null) continue
                // Dead downlink: peak < 24 LSB (line noise only) —
                // rebuild the AudioRecord once (max 4 per call).
                val sinceStart = now - sessionStartMs
                val quietWindow = if (sinceStart < 5_000) 2_000L else 5_000L
                if (lastDownPeak < CAPTURE_LOUD_PEAK) {
                    if (quietSinceMs == 0L) quietSinceMs = now
                    if (now - quietSinceMs >= quietWindow && rebuilds.get() < MAX_CAPTURE_REBUILDS) {
                        rebuilds.incrementAndGet()
                        quietSinceMs = 0L
                        rebuildRecordLocked()
                    }
                } else {
                    quietSinceMs = 0L
                }
                // Android silencing the capture.
                val silencedNow = runCatching {
                    rec.activeRecordingConfiguration?.isClientSilenced == true
                }.getOrDefault(false)
                if (silencedNow) {
                    if (silenceSinceMs == 0L) silenceSinceMs = now
                    if (now - silenceSinceMs >= MAX_CAPTURE_SILENCED_MS) {
                        silenced = true
                        lastError = "Android silenced the cellular audio capture"
                        running.set(false)
                    }
                } else {
                    silenceSinceMs = 0L
                }
                // Mic-mute precondition must hold for the session.
                if (!am().isMicrophoneMute) {
                    lastError = "handset mic unmuted mid-call"
                    running.set(false)
                }
                // Dead track: playback head frozen >= 1 s.
                val head = runCatching { trk.playbackHeadPosition }.getOrDefault(0)
                if (head == lastTrackHeadPosition) {
                    if (lastTrackHeadMs == 0L) lastTrackHeadMs = now
                    if (now - lastTrackHeadMs >= 1_000) {
                        if (now - trackRebuildWindowStartMs > 15_000) {
                            trackRebuildWindowStartMs = now
                            trackRebuilds.set(0)
                        }
                        if (trackRebuilds.get() < MAX_TRACK_REBUILDS_PER_15S) {
                            trackRebuilds.incrementAndGet()
                            lastTrackHeadMs = 0L
                            rebuildTrackLocked()
                        } else {
                            lastError = "playback track dead after rebuilds"
                            running.set(false)
                        }
                    }
                } else {
                    lastTrackHeadPosition = head
                    lastTrackHeadMs = 0L
                }
                // Downlink stall: no bytes at all for 7 s.
                if (downBytes.get() == 0L && now - sessionStartMs > BRIDGE_NO_BYTES_MS) {
                    lastError = "no downlink bytes in 7 s"
                    running.set(false)
                }
            }
        } catch (e: InterruptedException) {
            // Stopped.
        }
    }

    private fun rebuildRecordLocked() {
        synchronized(lock) {
            val old = record
            runCatching { old?.stop() }
            runCatching { old?.release() }
            try {
                val rec = buildRecord(backend)
                record = rec
                rec.startRecording()
                // Restart the down pump against the new record; the
                // generation bump stops the old pump (its read is
                // unblocked by the stop() above, then it sees the
                // new generation and exits).
                sessionGeneration++
                pumpDown?.interrupt()
                pumpDown = Thread({ pumpDownLoop() }, "jarvis-call-pump-down").apply {
                    priority = Thread.MAX_PRIORITY
                    isDaemon = true
                    start()
                }
            } catch (e: Exception) {
                lastError = "capture rebuild failed: ${e.message}"
                running.set(false)
            }
        }
    }

    private fun rebuildTrackLocked() {
        synchronized(lock) {
            val old = track
            runCatching { old?.pause() }
            runCatching { old?.flush() }
            runCatching { old?.release() }
            try {
                val trk = buildTrack(backend)
                track = trk
                trk.play()
                primeSilence(trk)
                // Generation bump stops the old pump; the new one
                // feeds the rebuilt track.
                sessionGeneration++
                pumpUp?.interrupt()
                pumpUp = Thread({ pumpUpLoop() }, "jarvis-call-pump-up").apply {
                    priority = Thread.MAX_PRIORITY
                    isDaemon = true
                    start()
                }
            } catch (e: Exception) {
                lastError = "playback rebuild failed: ${e.message}"
                running.set(false)
            }
        }
    }

    // ---- Stop / flush / stats ----

    fun stop(ownerName: String): Bundle {
        synchronized(lock) {
            if (owner != null && owner != ownerName) {
                return errBundle("call audio owned by another session")
            }
            val wasActive = running.get()
            running.set(false)
            releaseLocked()
            return Bundle().apply {
                putBoolean("ok", true)
                putBoolean("wasActive", wasActive)
                putLong("downBytes", downBytes.get())
                putLong("upBytes", upBytes.get())
                putInt("rebuilds", rebuilds.get())
                putString("error", lastError)
                putBoolean("verified", false)
            }
        }
    }

    fun flush(ownerName: String): Bundle {
        synchronized(lock) {
            if (!running.get() || owner != ownerName) return errBundle("no active session")
            val trk = track ?: return errBundle("no track")
            return try {
                // Drain the uplink pipe via the pump thread (never
                // open a second stream on the shared fd — its GC
                // close would kill the pump's fd), then re-prime
                // with silence.
                drainUplink = true
                Thread.sleep(150)
                drainUplink = false
                trk.pause()
                trk.flush()
                trk.play()
                primeSilence(trk)
                Bundle().apply {
                    putBoolean("ok", true)
                    putString("error", "")
                    putBoolean("verified", false)
                }
            } catch (e: Exception) {
                errBundle(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun stats(ownerName: String): Bundle {
        val active = running.get() && (owner == null || owner == ownerName)
        return Bundle().apply {
            putBoolean("active", active)
            putString("backend", backendName(backend))
            putLong("downBytes", downBytes.get())
            putLong("upBytes", upBytes.get())
            putLong("downStallMs", System.currentTimeMillis() - lastDownReadMs)
            putInt("rebuilds", rebuilds.get())
            putBoolean("silenced", silenced)
            putString("error", lastError)
            putBoolean("verified", false)
        }
    }

    private fun releaseLocked() {
        running.set(false)
        drainUplink = false
        pumpDown?.interrupt()
        pumpUp?.interrupt()
        monitor?.interrupt()
        pumpDown = null
        pumpUp = null
        monitor = null
        runCatching { record?.stop() }
        runCatching { record?.release() }
        runCatching { track?.pause() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        record = null
        track = null
        runCatching { downRead?.close() }
        runCatching { downWrite?.close() }
        runCatching { upRead?.close() }
        runCatching { upWrite?.close() }
        downRead = null
        downWrite = null
        upRead = null
        upWrite = null
        owner = null
    }
}
