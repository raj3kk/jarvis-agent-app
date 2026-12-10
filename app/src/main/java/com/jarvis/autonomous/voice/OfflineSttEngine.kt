package com.jarvis.autonomous.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.io.File

/**
 * 1.49.0 (P3, offline STT) — sherpa-onnx OfflineRecognizer
 * wrapper around the downloaded Moonshine Tiny int8 model.
 *
 * The config mirrors sherpa-onnx v1.13.5's own example (type 21,
 * `sherpa-onnx-moonshine-tiny-en-int8`): preprocessor + encoder
 * + uncached decoder + cached decoder + tokens, 16 kHz / 80-dim
 * features, greedy search. The recognizer is created lazily on
 * first transcribe and held for the process lifetime (creating
 * it loads ~118 MB of weights — never per utterance).
 *
 * Never throws: every public call returns null / false on any
 * problem (model missing, native load failure, empty audio).
 * CI-gated (needs the sherpa-onnx native lib) — NOT in the JVM
 * harness. The model list + sizes live in [OfflineSttPolicy].
 */
object OfflineSttEngine {

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    /** True when every model file is present at its exact size. */
    fun isReady(context: Context): Boolean =
        OfflineSttDownloader.isComplete(context)

    /** The model directory (for diagnostics — never logged with contents). */
    fun modelDir(context: Context): File =
        OfflineSttDownloader.modelDir(context)

    /**
     * Transcribes one utterance of 16 kHz mono PCM ([samples] in
     * Short range). Returns the trimmed transcript, or null when
     * the model is not ready, the recognizer cannot start, or the
     * result is empty. Float conversion is [-1, 1] (sherpa-onnx
     * `acceptWaveform` takes normalised floats).
     */
    fun transcribe(context: Context, samples: ShortArray): String? {
        if (samples.isEmpty()) return null
        val rec = getOrCreate(context) ?: return null
        return runCatching {
            val stream = rec.createStream()
            try {
                val floats = FloatArray(samples.size) { i -> samples[i] / 32768f }
                stream.acceptWaveform(floats, sampleRate = OfflineSttPolicy.SAMPLE_RATE)
                rec.decode(stream)
                rec.getResult(stream).text.trim().takeIf { it.isNotBlank() }
            } finally {
                runCatching { stream.release() }
            }
        }.getOrNull()
    }

    /** Drops the held recognizer (process teardown / model re-download). */
    fun release() {
        runCatching { recognizer?.release() }
        recognizer = null
    }

    private fun getOrCreate(context: Context): OfflineRecognizer? {
        recognizer?.let { return it }
        return runCatching {
            val dir = OfflineSttDownloader.modelDir(context)
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(
                    sampleRate = OfflineSttPolicy.SAMPLE_RATE,
                    featureDim = 80
                ),
                modelConfig = OfflineModelConfig(
                    moonshine = OfflineMoonshineModelConfig(
                        preprocessor = File(dir, "preprocess.onnx").absolutePath,
                        encoder = File(dir, "encode.int8.onnx").absolutePath,
                        uncachedDecoder = File(dir, "uncached_decode.int8.onnx").absolutePath,
                        cachedDecoder = File(dir, "cached_decode.int8.onnx").absolutePath
                    ),
                    tokens = File(dir, "tokens.txt").absolutePath
                )
            )
            OfflineRecognizer(config = config).also { recognizer = it }
        }.getOrNull()
    }
}
