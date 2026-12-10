package com.jarvis.autonomous.live

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process

/**
 * 1.53.0 (Live camera mode) — mic capture for the live stream.
 * Reads the mic at 48 kHz mono s16le and hands each chunk to
 * [onPcm]; [LiveStreamService] mixes it with the TTS PCM
 * (half-duplex ducking — see LiveAudioMixer) and feeds the mix
 * to every destination's BufferAudioSource.
 *
 * The caller must hold RECORD_AUDIO (manifest already declares
 * it; the Permissions tab grants it). [start] returns false when
 * the recorder cannot start — the service then streams
 * TTS-only and says so on the Live tab, instead of dying.
 * Nothing here touches the speaker: no echo loop by design.
 */
class LiveMicCapture(private val onPcm: (ByteArray) -> Unit) {

    companion object {
        const val SAMPLE_RATE_HZ = LiveStreamConfig.AUDIO_SAMPLE_RATE_HZ
        private const val READ_CHUNK_BYTES = 4096
    }

    @Volatile
    private var running: Boolean = false
    private var recorder: AudioRecord? = null
    private var thread: Thread? = null

    fun isRunning(): Boolean = running

    fun start(): Boolean {
        if (running) return true
        val minBuf = runCatching {
            AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
        }.getOrDefault(-1)
        if (minBuf <= 0) return false
        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, READ_CHUNK_BYTES * 2)
            )
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return false
        }
        val started = runCatching { rec.startRecording() }.isSuccess &&
            rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
        if (!started) {
            runCatching { rec.release() }
            return false
        }
        recorder = rec
        running = true
        thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val buf = ByteArray(READ_CHUNK_BYTES)
            while (running) {
                val n = runCatching { rec.read(buf, 0, buf.size) }.getOrDefault(-1)
                if (n > 0) {
                    val chunk = buf.copyOf(n)
                    runCatching { onPcm(chunk) }
                } else if (n < 0) {
                    break
                }
            }
        }, "jarvis-live-mic").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        running = false
        runCatching { thread?.join(500L) }
        thread = null
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
    }
}
