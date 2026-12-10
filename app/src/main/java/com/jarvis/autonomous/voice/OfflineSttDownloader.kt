package com.jarvis.autonomous.voice

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 1.49.0 (P3, offline STT) — Moonshine Tiny model downloader.
 *
 * Same rule as the 1.40.0 embedder: Wi-Fi-only, resumable
 * (HTTP Range into a `.part` file), SHA-256-verified, atomic
 * rename into place. Never throws: every public call returns
 * false / a FAILED state on any problem, and a partial download
 * resumes on the next run instead of restarting.
 *
 * CI-gated (needs a Context + network) — NOT in the JVM harness.
 * The file list + hashes live in the pure [OfflineSttPolicy].
 */
object OfflineSttDownloader {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Where the model lives: filesDir/offline-stt/<MODEL_DIR>/. */
    fun modelDir(context: Context): File =
        File(File(context.filesDir, "offline-stt"), OfflineSttPolicy.MODEL_DIR)

    /** Bytes present on disk per model file (final files only — `.part` files do not count). */
    fun presentSizes(context: Context): Map<String, Long> {
        val dir = modelDir(context)
        val out = HashMap<String, Long>()
        for (file in OfflineSttPolicy.MODEL_FILES) {
            val f = File(dir, file.name)
            if (f.isFile) out[file.name] = f.length()
        }
        return out
    }

    /** True when the model is fully downloaded (sizes match — content is verified at download time). */
    fun isComplete(context: Context): Boolean =
        OfflineSttPolicy.isComplete(presentSizes(context))

    /** True only on an unmetered Wi-Fi transport (never mobile data, never a metered hotspot). */
    fun isWifi(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        }.getOrDefault(false)
    }

    /**
     * Downloads every missing model file (Wi-Fi only — returns
     * false immediately otherwise). [onProgress] gets
     * (downloadedBytes, totalBytes) as files complete. A file
     * whose `.part` already holds bytes resumes from there; a
     * file that fails verification is deleted and reported false
     * (the next run retries it from zero).
     */
    suspend fun ensureModel(
        context: Context,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isWifi(context)) return@withContext false
        val dir = modelDir(context).apply { mkdirs() }
        var downloaded = OfflineSttPolicy.MODEL_FILES.sumOf { file ->
            val f = File(dir, file.name)
            if (f.isFile && f.length() == file.sizeBytes) file.sizeBytes else 0L
        }
        onProgress?.invoke(downloaded, OfflineSttPolicy.TOTAL_BYTES)
        for (file in OfflineSttPolicy.MODEL_FILES) {
            val final = File(dir, file.name)
            if (final.isFile && final.length() == file.sizeBytes) continue
            if (!downloadOne(file, dir)) return@withContext false
            downloaded += file.sizeBytes
            onProgress?.invoke(downloaded, OfflineSttPolicy.TOTAL_BYTES)
        }
        true
    }

    /** One file: resume-or-download into `.part`, SHA-256-verify, atomic rename. */
    private fun downloadOne(file: OfflineSttPolicy.ModelFile, dir: File): Boolean {
        val part = File(dir, file.name + ".part")
        val final = File(dir, file.name)
        return runCatching {
            var have = if (part.isFile) part.length() else 0L
            if (have > file.sizeBytes) {
                part.delete()
                have = 0L
            }
            // A previous run may have left a complete-but-unverified
            // .part (crash between download and rename): verify it
            // instead of re-downloading.
            if (have == file.sizeBytes) {
                if (sha256Hex(part) == file.sha256) {
                    if (!part.renameTo(final)) return false
                    return true
                }
                part.delete()
                have = 0L
            }
            val request = Request.Builder()
                .url(file.url())
                .header("User-Agent", "Jarvis/1.49.0 (offline-stt; Moonshine Tiny)")
                .apply { if (have > 0) header("Range", "bytes=$have-") }
                .get()
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return false
                if (have > 0 && resp.code != 206) {
                    // Server ignored the Range — restart from zero
                    // rather than appending a duplicate prefix.
                    part.delete()
                    have = 0L
                }
                val body = resp.body ?: return false
                RandomAccessFile(part, "rw").use { raf ->
                    raf.seek(have)
                    val buf = ByteArray(256 * 1024)
                    var read: Int
                    val stream = body.byteStream()
                    while (stream.read(buf).also { read = it } != -1) {
                        raf.write(buf, 0, read)
                    }
                }
            }
            if (part.length() != file.sizeBytes) return false
            if (sha256Hex(part) != file.sha256) {
                part.delete()
                return false
            }
            part.renameTo(final)
        }.getOrDefault(false)
    }

    /** Lowercase hex SHA-256 of a file (streamed — never loads it whole). */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { stream ->
            val buf = ByteArray(256 * 1024)
            var read: Int
            while (stream.read(buf).also { read = it } != -1) {
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
