package com.jarvis.autonomous.data

/**
 * 1.40.0 (M1) — Local embedder: the real Sentence-Embeddings-Android
 * implementation. The interface ([Embedder]) lives in
 * SemanticMemoryTypes.kt (pure, harness-compiled). This file needs
 * the native ONNX Runtime + Rust tokenizer, so it is CI-gated and
 * phone-proven, not harness-run.
 *
 * 1.40.0 (M1) — the real embedder, wrapping
 * `com.ml.shubham0204.sentence_embeddings.SentenceEmbedding`
 * (v6 — Maven Central; NOT v6.1, which is GitLab-Packages-only
 * and does not resolve — see build.gradle.kts). bge-small-en-v1.5 config from the
 * library's README: `useTokenTypeIds = true`,
 * `outputTensorName = "last_hidden_state"`. `useXNNPack` stays
 * false (the README's example value) — the default CPU provider
 * is the well-tested path for this model; XNNPACK is a later
 * optimisation if encode latency ever shows up in the chain.
 *
 * The model file + tokenizer bytes come from the downloader
 * (filesDir/models/bge-small-en-v1.5/) — never from assets,
 * never bundled in the APK.
 */
class SentenceEmbeddingsEmbedder(
    private val modelFilePath: String,
    private val tokenizerBytes: ByteArray
) : Embedder {

    private val embedding =
        com.ml.shubham0204.sentence_embeddings.SentenceEmbedding()

    @Volatile
    private var ready = false

    override val isReady: Boolean get() = ready

    /** Loads the ONNX model + tokenizer. Call once, off the main
     *  thread (model load takes ~200-500 ms). Returns true on
     *  success. Never throws. */
    suspend fun init(): Boolean {
        if (ready) return true
        return runCatching {
            embedding.init(
                modelFilepath = modelFilePath,
                tokenizerBytes = tokenizerBytes,
                useTokenTypeIds = SemanticMemoryPolicy.EMBEDDER_USE_TOKEN_TYPE_IDS,
                outputTensorName = SemanticMemoryPolicy.EMBEDDER_OUTPUT_TENSOR_NAME,
                useFP16 = false,
                useXNNPack = false,
                // REQUIRED (no default) in v6 — the README's 6-arg
                // example predates this param. true = the library
                // L2-normalises the pooled embedding itself (bge
                // expects normalised vectors for cosine similarity);
                // encode() still normalises defensively below, which
                // is idempotent on an already-unit vector.
                normalizeEmbeddings = true
            )
            ready = true
            true
        }.getOrDefault(false)
    }

    override suspend fun encode(text: String): FloatArray? {
        if (!ready) return null
        val clean = text.trim()
        if (clean.isEmpty()) return null
        return runCatching {
            val raw = embedding.encode(clean)
            if (raw.size != SemanticMemoryPolicy.MODEL_DIM) return null
            SemanticMemoryPolicy.normalize(raw)
        }.getOrNull()
    }
}
