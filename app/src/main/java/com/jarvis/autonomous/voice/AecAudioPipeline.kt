package com.jarvis.autonomous.voice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 1.36.0 — real on-device acoustic echo cancellation pipeline.
 *
 * The app captures the mic itself (AudioRecord, MIC source —
 * raw, no platform processing that could fight Speex), runs the
 * cleaned frames through the native SpeexDSP echo canceller
 * (far-end reference = fallback awaaz ki decoded PCM, fed by
 * AwaazTap240 ke far-end tap), and pipes the cleaned 16 kHz
 * mono PCM to the system SpeechRecognizer through a
 * [ParcelFileDescriptor] pipe attached to the recognizer intent
 * ([RecognizerIntent.EXTRA_AUDIO_SOURCE], API 33+). Google's
 * recognizer still does the transcription — only its AUDIO
 * INPUT changes, so Hinglish accuracy is untouched.
 *
 * LIFETIME: one pipeline per recognizer session. The mic is held
 * ONLY while a session is listening; the pipeline stops (and
 * releases AudioRecord + the pipe) the moment the session ends,
 * and a fresh pipeline starts with the next session. A pipeline
 * never outlives its session, and it never blocks the main
 * thread: the writer thread owns the read -> cancel -> write
 * loop, and every failure path ends in [stop] with a reason —
 * never a crash, never a hang, never a silently dropped turn
 * (the manager falls back to the direct-recognizer path).
 *
 * GENERIC ANDROID ONLY: no device-model checks anywhere in this
 * file (a CI gate greps for them). The AEC path activates on any
 * Android 13+ phone where the recognizer honors the supplied
 * audio; otherwise the fallback runs (see [AecEligibility]).
 *
 * TESTABILITY: the engine, the audio source and the pipe are
 * constructor-injected interfaces, so the whole lifecycle
 * (start/stop/fallback/RMS/far-end) is unit-testable on the JVM
 * with fakes. The production wiring is [createReal].
 */

/** Why the AEC path is not in use (diagnostics + fallback reason). */
enum class AecUnavailableReason {
    /** Android < 13 — EXTRA_AUDIO_SOURCE does not exist. */
    API_TOO_LOW,
    /** libjarvis_aec.so failed to load (or the native create failed). */
    NATIVE_MISSING,
    /** Latched off after repeated AEC session failures (this loop enable). */
    LATCHED_OFF,
    /** AudioRecord could not start (mic busy / init failed). */
    MIC_START_FAILED,
    /** The ParcelFileDescriptor pipe could not be created. */
    PIPE_FAILED,
    /** startListening threw on the AEC intent (recognizer rejected it). */
    RECOGNIZER_START_FAILED,
    /** The pipe broke or the mic source ended mid-session. */
    PIPELINE_BROKEN,
    /** The recognizer errored during an AEC session (hard error). */
    RECOGNIZER_ERROR
}

/** Pure eligibility decision: null = the AEC path may be attempted. */
object AecEligibility {
    fun decide(
        sdkInt: Int,
        nativeAvailable: Boolean,
        latchedOff: Boolean
    ): AecUnavailableReason? {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU) return AecUnavailableReason.API_TOO_LOW
        if (latchedOff) return AecUnavailableReason.LATCHED_OFF
        if (!nativeAvailable) return AecUnavailableReason.NATIVE_MISSING
        return null
    }
}

/** RMS level of one cleaned frame, in dBFS (floor -120 dB). Pure. */
object AecRms {
    fun rmsDb(samples: ShortArray): Float {
        if (samples.isEmpty()) return -120f
        var sum = 0.0
        for (s in samples) {
            val x = s / 32768.0
            sum += x * x
        }
        val rms = sqrt(sum / samples.size)
        if (rms <= 0.0) return -120f
        return (20.0 * log10(rms)).toFloat()
    }
}

/** The native echo canceller behind one interface (fake in tests). */
interface AecEngine {
    /** Creates a native canceller; 0 = failed. */
    fun create(): Long
    fun feedFarEnd(handle: Long, samples: ShortArray, sampleRateHz: Int)
    /** Processes one 160-sample frame; returns the cleaned frame. */
    fun processFrame(handle: Long, mic: ShortArray): ShortArray
    fun destroy(handle: Long)
}

/** Production engine: the JNI bridge in [AecNative]. */
class JniAecEngine : AecEngine {
    override fun create(): Long {
        if (!AecNative.isAvailable) return 0L
        return runCatching { AecNative.nativeCreate() }.getOrDefault(0L)
    }

    override fun feedFarEnd(handle: Long, samples: ShortArray, sampleRateHz: Int) {
        runCatching { AecNative.nativeFeedFarEnd(handle, samples, sampleRateHz) }
    }

    override fun processFrame(handle: Long, mic: ShortArray): ShortArray {
        return runCatching { AecNative.nativeProcessFrame(handle, mic) }.getOrNull() ?: mic
    }

    override fun destroy(handle: Long) {
        runCatching { AecNative.nativeDestroy(handle) }
    }
}

/** The mic behind one interface (fake in tests). */
interface AecAudioSource {
    /** Starts capture; false = the mic could not be opened. */
    fun start(): Boolean
    /** Reads one frame into [frame]; returns samples read, <= 0 = ended/error. */
    fun readFrame(frame: ShortArray): Int
    fun stop()
}

/** Production source: AudioRecord, MIC, 16 kHz mono PCM_16BIT. */
class AudioRecordSource : AecAudioSource {
    private var record: AudioRecord? = null

    override fun start(): Boolean {
        return runCatching {
            val minBuf = AudioRecord.getMinBufferSize(
                AecNative.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) return false
            val bufSize = maxOf(minBuf * 2, AecNative.FRAME_SIZE * 2 * 4)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                AecNative.SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                return false
            }
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { rec.stop() }
                rec.release()
                return false
            }
            record = rec
            true
        }.getOrDefault(false)
    }

    override fun readFrame(frame: ShortArray): Int {
        val rec = record ?: return -1
        val n = runCatching {
            rec.read(frame, 0, frame.size, AudioRecord.READ_BLOCKING)
        }.getOrDefault(-1)
        return if (n < 0) -1 else n
    }

    override fun stop() {
        val rec = record
        record = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
    }
}

/** The pipe to the recognizer behind one interface (fake in tests). */
interface AecPipe {
    enum class WriteResult {
        /** The whole frame reached the pipe. */
        OK,
        /** The pipe was full — the frame was dropped, stream stays aligned. */
        DROPPED,
        /** The reader is gone — the pipeline must stop. */
        BROKEN
    }

    /** The read end handed to the recognizer intent (null for fakes). */
    fun readFd(): ParcelFileDescriptor?
    fun write(bytes: ByteArray, offset: Int, length: Int): WriteResult
    fun close()
}

/**
 * Production pipe: ParcelFileDescriptor.createPipe(). The WRITE
 * end is set NON-BLOCKING (Os.setBlocking): if the recognizer
 * is not consuming, the writer drops the frame and counts it
 * instead of blocking forever on a dead session — a full pipe
 * is itself the signal that the recognizer is ignoring the
 * supplied audio (see [AecAudioPipeline.droppedFrames]).
 * PCM is a byte stream, so a dropped frame is a ~10 ms hole in
 * time, never a misalignment.
 */
class RealAecPipe : AecPipe {
    private val pipeEnds: Array<ParcelFileDescriptor> = ParcelFileDescriptor.createPipe()
    private val readEnd: ParcelFileDescriptor = pipeEnds[0]
    private val writeEnd: ParcelFileDescriptor = pipeEnds[1]
    private val writeFd = writeEnd.fileDescriptor

    init {
        // Best-effort: make the write end non-blocking via
        // fcntl (there is no Os.setBlocking on Android). If
        // this throws, writes stay blocking and the writer
        // still exits on EPIPE when the session ends.
        runCatching {
            val flags = Os.fcntlInt(writeFd, OsConstants.F_GETFL, 0)
            Os.fcntlInt(writeFd, OsConstants.F_SETFL, flags or OsConstants.O_NONBLOCK)
        }
    }

    override fun readFd(): ParcelFileDescriptor = readEnd

    override fun write(bytes: ByteArray, offset: Int, length: Int): AecPipe.WriteResult {
        var written = 0
        while (written < length) {
            val n = try {
                Os.write(writeFd, bytes, offset + written, length - written)
            } catch (e: ErrnoException) {
                // EAGAIN is the only non-fatal errno here
                // (EWOULDBLOCK is the same value on Linux).
                return if (e.errno == OsConstants.EAGAIN) {
                    AecPipe.WriteResult.DROPPED
                } else {
                    AecPipe.WriteResult.BROKEN
                }
            } catch (e: Exception) {
                return AecPipe.WriteResult.BROKEN
            }
            if (n <= 0) return AecPipe.WriteResult.DROPPED
            written += n
        }
        return AecPipe.WriteResult.OK
    }

    override fun close() {
        runCatching { writeEnd.close() }
        runCatching { readEnd.close() }
    }
}

/**
 * One AEC session: owns the native canceller, the mic source and
 * the pipe for a single recognizer session. Single-use: create,
 * [start], [stop]. The writer thread runs the read -> cancel ->
 * write loop; [feedFarEnd] is called from the TTS drain thread
 * and only ever touches the native core under [engineLock]
 * (the core is single-threaded by construction — the lock is
 * the one synchronisation point, held only across pure compute).
 *
 * [onRms] fires on the writer thread, throttled to one call per
 * 10 frames (~100 ms). [onStopped] fires exactly once, with the
 * reason and whether the stop was requested (manager-initiated)
 * or a break (pipe/mic failure mid-session).
 */
class AecAudioPipeline(
    private val engine: AecEngine,
    private val source: AecAudioSource,
    private val pipeFactory: () -> AecPipe?,
    private val onRms: (Float) -> Unit = {},
    private val onStopped: (AecUnavailableReason, Boolean) -> Unit = { _, _ -> }
) {
    @Volatile
    var isRunning: Boolean = false
        private set

    /** Frames dropped because the recognizer was not consuming the pipe. */
    @Volatile
    var droppedFrames: Int = 0
        private set

    private val engineLock = Any()
    private var handle: Long = 0L
    private var pipe: AecPipe? = null
    private var writerThread: Thread? = null

    /** Frames the writer thread processed (cleaned + written, incl. dropped). */
    @Volatile
    var framesProcessed: Int = 0
        private set

    @Volatile
    private var stopped: Boolean = false
    private var teardownDone: Boolean = false

    private val farEndListener = AwaazTap240.PcmListener { pcm, rate, channels ->
        feedFarEnd(pcm, rate, channels)
    }

    companion object {
        /** Production wiring: JNI engine + AudioRecord + real pipe. */
        fun createReal(
            onRms: (Float) -> Unit = {},
            onStopped: (AecUnavailableReason, Boolean) -> Unit = { _, _ -> }
        ): AecAudioPipeline {
            return AecAudioPipeline(
                engine = JniAecEngine(),
                source = AudioRecordSource(),
                pipeFactory = { runCatching { RealAecPipe() }.getOrNull() },
                onRms = onRms,
                onStopped = onStopped
            )
        }
    }

    /**
     * Starts the session. Returns the pipe's read end for the
     * recognizer intent, or null when the AEC path could not
     * start (the caller then uses the direct intent instead).
     * [onStopped] fires with the failure reason on a null return.
     */
    fun start(): ParcelFileDescriptor? {
        if (isRunning) return pipe?.readFd()
        val h = engine.create()
        if (h == 0L) {
            finish(AecUnavailableReason.NATIVE_MISSING, requested = true)
            return null
        }
        handle = h
        val p = try {
            pipeFactory()
        } catch (e: Exception) {
            null
        }
        if (p == null) {
            finish(AecUnavailableReason.PIPE_FAILED, requested = true)
            return null
        }
        pipe = p
        if (!source.start()) {
            finish(AecUnavailableReason.MIC_START_FAILED, requested = true)
            return null
        }
        stopped = false
        framesProcessed = 0
        droppedFrames = 0
        // 1.36.18: isRunning + teardownDone reset BEFORE the
        // writer thread starts. The thread can drain a short
        // source and finish() before start() returns — with
        // isRunning = true after thread.start(), the finish
        // set isRunning = false and start() then set it back
        // to true on a dead pipeline (teardownDone blocked any
        // later correction), so a stopped pipeline reported
        // running (AecPipelineTest
        // sourceEndingAloneStopsWithPipelineBroken). The same
        // ordering also makes a restart after a stop work: the
        // old teardownDone would have swallowed the next finish.
        teardownDone = false
        isRunning = true
        AwaazTap240.lagao(AwaazTap240.Tap.FAR_END, farEndListener, this)
        writerThread = Thread({ writerLoop() }, "jarvis-aec-writer").apply {
            isDaemon = true
            start()
        }
        return p.readFd()
    }

    /**
     * Far-end reference (fallback PCM, 16-bit little-endian). Called
     * from the TTS drain thread; never blocks, never throws —
     * a feed that cannot be applied is dropped, never queued.
     */
    fun feedFarEnd(pcm: ByteArray, sampleRateHz: Int, channels: Int) {
        if (!isRunning) return
        val shorts = pcmToMonoShorts(pcm, channels) ?: return
        synchronized(engineLock) {
            val h = handle
            if (h == 0L) return
            runCatching { engine.feedFarEnd(h, shorts, sampleRateHz) }
        }
    }

    /** Ends the session (idempotent). The mic + pipe are released. */
    fun stop(reason: AecUnavailableReason) {
        finish(reason, requested = true)
    }

    private fun writerLoop() {
        val micFrame = ShortArray(AecNative.FRAME_SIZE)
        val frameBytes = ByteArray(AecNative.FRAME_SIZE * 2)
        while (!stopped) {
            val n = try {
                source.readFrame(micFrame)
            } catch (e: Exception) {
                -1
            }
            if (stopped) break
            if (n <= 0) {
                finish(AecUnavailableReason.PIPELINE_BROKEN, requested = false)
                return
            }
            if (n < AecNative.FRAME_SIZE) {
                // Short read (should not happen with READ_BLOCKING):
                // zero-pad so the frame stays 10 ms.
                micFrame.fill(0, n, AecNative.FRAME_SIZE)
            }
            val cleaned: ShortArray = synchronized(engineLock) {
                val h = handle
                if (h == 0L) micFrame else runCatching {
                    engine.processFrame(h, micFrame)
                }.getOrDefault(micFrame)
            }
            if (stopped) break
            shortsToBytesLe(cleaned, frameBytes)
            when (pipe?.write(frameBytes, 0, frameBytes.size)) {
                null, AecPipe.WriteResult.BROKEN -> {
                    finish(AecUnavailableReason.PIPELINE_BROKEN, requested = false)
                    return
                }
                AecPipe.WriteResult.DROPPED -> droppedFrames++
                AecPipe.WriteResult.OK -> Unit
            }
            framesProcessed++
            if (framesProcessed % 10 == 0) {
                runCatching { onRms(AecRms.rmsDb(cleaned)) }
            }
        }
    }

    private fun finish(reason: AecUnavailableReason, requested: Boolean) {
        synchronized(this) {
            if (teardownDone) return
            teardownDone = true
        }
        stopped = true
        isRunning = false
        AwaazTap240.hatao(AwaazTap240.Tap.FAR_END, this)
        runCatching { source.stop() }
        val t = writerThread
        writerThread = null
        if (t != null && Thread.currentThread() !== t) {
            // Bounded join: a writer stuck in a blocking read
            // must not hang the main thread (it is a daemon).
            runCatching { t.join(300) }
        }
        runCatching { pipe?.close() }
        pipe = null
        synchronized(engineLock) {
            if (handle != 0L) {
                engine.destroy(handle)
                handle = 0L
            }
        }
        runCatching { onStopped(reason, requested) }
    }

    private fun pcmShortAt(pcm: ByteArray, index: Int): Short {
        val lo = pcm[index * 2].toInt() and 0xFF
        val hi = pcm[index * 2 + 1].toInt()
        return ((hi shl 8) or lo).toShort()
    }

    private fun pcmToMonoShorts(pcm: ByteArray, channels: Int): ShortArray? {
        if (pcm.isEmpty() || pcm.size % 2 != 0) return null
        val frames = pcm.size / 2
        if (channels == 2) {
            if (frames % 2 != 0) return null
            val out = ShortArray(frames / 2)
            for (i in out.indices) {
                val l = pcmShortAt(pcm, i * 2).toInt()
                val r = pcmShortAt(pcm, i * 2 + 1).toInt()
                out[i] = ((l + r) / 2).toShort()
            }
            return out
        }
        val out = ShortArray(frames)
        for (i in out.indices) out[i] = pcmShortAt(pcm, i)
        return out
    }

    private fun shortsToBytesLe(samples: ShortArray, out: ByteArray) {
        for (i in samples.indices) {
            val s = samples[i].toInt()
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
    }
}
