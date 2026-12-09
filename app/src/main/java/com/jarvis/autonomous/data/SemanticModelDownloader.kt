package com.jarvis.autonomous.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 1.40.0 (M1) — Model downloader interface (the coordinator talks
 * to this, so tests can fake it; the real implementation is the
 * class below).
 */
interface ModelDownloader {
    /** True when both files are present AND their SHA-256 matches. */
    fun isReady(): Boolean

    /** Model + tokenizer file paths (for the embedder's init). */
    fun modelFile(): File
    fun tokenizerFile(): File

    /** Downloads whatever is missing (Wi-Fi only). [onProgress]
     *  reports (downloadedBytes, totalBytes) across both files. */
    suspend fun downloadIfNeeded(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): SemanticModelDownloader.ModelDownloadResult

    /** Deletes the downloaded model + tokenizer. */
    fun deleteModels(): Boolean
}

/**
 * 1.40.0 (M1) — Model downloader for bge-small-en-v1.5 INT8.
 *
 * The model is NEVER bundled in the APK (the release APK must not
 * grow by ~35 MB, and a bundled model could never be updated
 * without a full release). It is downloaded once, on Wi-Fi only,
 * resumable (HTTP Range), SHA-256-verified against the pinned
 * values in [SemanticMemoryPolicy], into
 * `filesDir/models/bge-small-en-v1.5/`.
 *
 * Safety lines: Wi-Fi-only (no mobile-data surprise); checksum
 * verification (a corrupt model fails loudly, never silently
 * embeds garbage); `deleteModels()` so a settings entry can wipe
 * the download (the UI entry itself is a follow-up, not M1).
 */
class SemanticModelDownloader(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder().build()
) : ModelDownloader {
    private val appContext = context.applicationContext
    private val modelDir = File(appContext.filesDir, "models/${SemanticMemoryPolicy.MODEL_DIR_NAME}")
    private val modelFile = File(modelDir, SemanticMemoryPolicy.MODEL_ONNX_FILE)
    private val tokenizerFile = File(modelDir, SemanticMemoryPolicy.TOKENIZER_FILE)

    sealed class ModelDownloadResult {
        object Ready : ModelDownloadResult()
        object NotOnWifi : ModelDownloadResult()
        data class Failed(val reason: String) : ModelDownloadResult()
    }

    /** True when both files are present AND their SHA-256 matches
     *  the pinned values. Pure file check, no network. */
    override fun isReady(): Boolean {
        return fileMatches(modelFile, SemanticMemoryPolicy.MODEL_ONNX_SHA256) &&
            fileMatches(tokenizerFile, SemanticMemoryPolicy.TOKENIZER_SHA256)
    }

    /** Model + tokenizer file paths (for the embedder's init). */
    override fun modelFile(): File = modelFile
    override fun tokenizerFile(): File = tokenizerFile

    /** Downloads whatever is missing (Wi-Fi only). [onProgress]
     *  reports (downloadedBytes, totalBytes) across both files.
     *  Returns Ready when both files verify. Never throws. */
    override suspend fun downloadIfNeeded(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): ModelDownloadResult = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext ModelDownloadResult.Ready
        if (!isOnWifi()) return@withContext ModelDownloadResult.NotOnWifi
        runCatching {
            if (!modelDir.exists()) modelDir.mkdirs()
            val total = SemanticMemoryPolicy.MODEL_ONNX_BYTES + SemanticMemoryPolicy.TOKENIZER_BYTES
            var done = 0L
            val onnxOk = downloadOne(
                url = SemanticMemoryPolicy.MODEL_ONNX_URL,
                finalFile = modelFile,
                expectedSha256 = SemanticMemoryPolicy.MODEL_ONNX_SHA256,
                expectedBytes = SemanticMemoryPolicy.MODEL_ONNX_BYTES
            ) { partBytes ->
                onProgress(done + partBytes, total)
            }
            if (!onnxOk) return@withContext ModelDownloadResult.Failed("model download fail hua")
            done += SemanticMemoryPolicy.MODEL_ONNX_BYTES
            onProgress(done, total)
            val tokOk = downloadOne(
                url = SemanticMemoryPolicy.TOKENIZER_URL,
                finalFile = tokenizerFile,
                expectedSha256 = SemanticMemoryPolicy.TOKENIZER_SHA256,
                expectedBytes = SemanticMemoryPolicy.TOKENIZER_BYTES
            ) { partBytes ->
                onProgress(done + partBytes, total)
            }
            if (!tokOk) return@withContext ModelDownloadResult.Failed("tokenizer download fail hua")
            if (!isReady()) return@withContext ModelDownloadResult.Failed("checksum match nahi hua")
            ModelDownloadResult.Ready
        }.getOrElse { e ->
            ModelDownloadResult.Failed(e.javaClass.simpleName)
        }
    }

    /** Deletes the downloaded model + tokenizer (the "delete
     *  downloaded models" safety line). Returns true when the
     *  directory is gone afterwards. */
    override fun deleteModels(): Boolean {
        return runCatching {
            if (modelDir.exists()) modelDir.deleteRecursively()
            !modelDir.exists()
        }.getOrDefault(false)
    }

    // ---- internals ----

    private fun isOnWifi(): Boolean {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        }.getOrDefault(false)
    }

    /** Downloads one file (resumable, checksum-verified). Returns
     *  true when the final file exists and verifies. */
    private fun downloadOne(
        url: String,
        finalFile: File,
        expectedSha256: String,
        expectedBytes: Long,
        onPartProgress: (partBytes: Long) -> Unit
    ): Boolean {
        if (fileMatches(finalFile, expectedSha256)) return true
        val partFile = File(finalFile.parentFile, finalFile.name + ".part")
        // A stale .part that is already complete: verify, then promote.
        if (partFile.exists() && partFile.length() >= expectedBytes) {
            if (sha256Hex(partFile) == expectedSha256) {
                return promote(partFile, finalFile)
            }
            partFile.delete()
        }
        var downloaded = if (partFile.exists()) partFile.length() else 0L
        val requestBuilder = Request.Builder().url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) Jarvis/1.40.0")
        if (downloaded > 0L) {
            requestBuilder.header("Range", "bytes=$downloaded-")
        }
        httpClient.newCall(requestBuilder.build()).execute().use { resp ->
            if (resp.code == 200 && downloaded > 0L) {
                // Server ignored Range — restart from scratch.
                partFile.delete()
                downloaded = 0L
            }
            if (!resp.isSuccessful) return false
            val body = resp.body ?: return false
            FileOutputStream(partFile, downloaded > 0L).use { out ->
                val buf = ByteArray(8192)
                var n: Int
                val stream = body.byteStream()
                while (stream.read(buf).also { n = it } != -1) {
                    out.write(buf, 0, n)
                    downloaded += n
                    onPartProgress(downloaded)
                }
            }
        }
        if (sha256Hex(partFile) != expectedSha256) {
            partFile.delete()
            return false
        }
        return promote(partFile, finalFile)
    }

    /** Atomic-ish promote: same-directory rename (no cross-device
     *  copy). Falls back to copy+delete when rename fails. */
    private fun promote(partFile: File, finalFile: File): Boolean {
        if (partFile.renameTo(finalFile)) return true
        return runCatching {
            partFile.copyTo(finalFile, overwrite = true)
            partFile.delete()
            finalFile.exists()
        }.getOrDefault(false)
    }

    private fun fileMatches(file: File, expectedSha256: String): Boolean {
        if (!file.exists() || !file.isFile) return false
        return sha256Hex(file) == expectedSha256
    }

    private fun sha256Hex(file: File): String? {
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(8192)
                var n: Int
                while (input.read(buf).also { n = it } != -1) {
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }
}
