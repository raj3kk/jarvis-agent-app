package com.jarvis.autonomous.voice

/**
 * 1.36.0 — JNI bridge to the native SpeexDSP echo canceller
 * (libjarvis_aec.so, app/src/main/cpp/). The native library is
 * loaded LAZILY and guarded: if the .so is missing (or the
 * load fails for any reason) [isAvailable] is false and the
 * caller falls back to the direct-recognizer path — the AEC
 * path must never crash a turn. On the JVM unit-test
 * classpath there is no .so at all, so isAvailable is false
 * there by construction (the pipeline's fallback paths are
 * tested with a fake engine instead).
 *
 * All native methods are exception-safe on the C++ side: a null
 * handle or a short array degrades to a pass-through copy.
 */
object AecNative {
    const val SAMPLE_RATE_HZ: Int = 16000
    const val FRAME_SIZE: Int = 160 // 10 ms @ 16 kHz

    /** True only when the native library loaded successfully. */
    val isAvailable: Boolean

    init {
        var loaded = false
        try {
            System.loadLibrary("jarvis_aec")
            loaded = true
        } catch (e: Throwable) {
            loaded = false
        }
        isAvailable = loaded
    }

    /** Creates a native AecCore; 0 = creation failed. */
    @JvmStatic
    external fun nativeCreate(): Long

    /** Feeds far-end (Swara PCM) reference audio. Never throws. */
    @JvmStatic
    external fun nativeFeedFarEnd(handle: Long, farEnd: ShortArray, sampleRateHz: Int)

    /** Processes one 160-sample mic frame; returns the cleaned frame. */
    @JvmStatic
    external fun nativeProcessFrame(handle: Long, mic: ShortArray): ShortArray?

    /** Destroys a native AecCore created by [nativeCreate]. */
    @JvmStatic
    external fun nativeDestroy(handle: Long)
}
