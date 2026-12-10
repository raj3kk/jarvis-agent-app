package com.jarvis.autonomous.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * 1.46.0 (Memory M3 — OSS OCR): Wi-Fi-only, resumable,
 * SHA-256-verified downloads for the OSS OCR models — Tesseract
 * traineddata (eng + hin) and the PaddleOCR PP-OCRv6-tiny tars
 * (det + rec). Models live in filesDir (never in the APK) and can
 * be deleted by clearing the app's files; the download needs no
 * account. CI-gated (OkHttp + ConnectivityManager) — the harness
 * stubs this object.
 *
 * Safety lines (plan §6): model downloads are Wi-Fi-only by
 * default, resumable (HTTP Range into `.part`), checksum-verified,
 * into filesDir. A failed/partial download never leaves a bad
 * file in place — the `.part` file stays for resume, the final
 * file only appears after the SHA matches.
 */
object OssOcrModelDownloader {

    data class OssModelStatus(
        val tesseractReady: Boolean,
        val paddleReady: Boolean,
        val detail: String
    )

    data class OssDownloadResult(
        val downloaded: List<String>,
        val failed: List<String>,
        val note: String
    )

    private val httpClient = OkHttpClient.Builder().build()

    private data class ModelFile(
        val name: String, val url: String, val sha: String, val size: Long
    )

    private fun tessdataDir(context: Context): File =
        File(context.filesDir, "tessdata")

    private fun paddleDir(context: Context): File =
        File(context.filesDir, "oss-ocr/paddle")

    fun status(context: Context): OssModelStatus {
        val tess = TesseractOcrEngine(context.applicationContext)
        val paddle = PaddleOcrEngine(context.applicationContext)
        val detail = listOf(tess.readyNote(), paddle.readyNote()).joinToString(" · ")
        return OssModelStatus(tess.isReady(), paddle.isReady(), detail)
    }

    private fun isWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** Download every missing model file. Returns what landed. */
    suspend fun downloadMissing(context: Context): OssDownloadResult =
        withContext(Dispatchers.IO) {
            if (!isWifi(context)) {
                return@withContext OssDownloadResult(
                    emptyList(), listOf("wifi"),
                    "Wi-Fi nahi hai — OSS OCR models sirf Wi-Fi par download hote hain."
                )
            }
            val downloaded = ArrayList<String>()
            val failed = ArrayList<String>()
            val appContext = context.applicationContext

            // Tesseract traineddata (direct files).
            val tessDir = tessdataDir(appContext).apply { mkdirs() }
            for (mf in listOf(
                ModelFile(
                    OssOcrPolicy.TESSDATA_ENG_FILE,
                    OssOcrPolicy.TESSDATA_BASE_URL + OssOcrPolicy.TESSDATA_ENG_FILE,
                    OssOcrPolicy.TESSDATA_ENG_SHA256,
                    OssOcrPolicy.TESSDATA_ENG_SIZE
                ),
                ModelFile(
                    OssOcrPolicy.TESSDATA_HIN_FILE,
                    OssOcrPolicy.TESSDATA_BASE_URL + OssOcrPolicy.TESSDATA_HIN_FILE,
                    OssOcrPolicy.TESSDATA_HIN_SHA256,
                    OssOcrPolicy.TESSDATA_HIN_SIZE
                )
            )) {
                val dest = File(tessDir, mf.name)
                if (dest.exists() && sha256Hex(dest) == mf.sha) {
                    downloaded.add("${mf.name} (pehle se hai)")
                } else if (downloadVerified(mf.url, dest, mf.sha, mf.size)) {
                    downloaded.add(mf.name)
                } else {
                    failed.add(mf.name)
                }
            }

            // PaddleOCR tars -> onnx + dict.
            val paddle = paddleDir(appContext).apply { mkdirs() }
            val detDir = File(paddle, "det").apply { mkdirs() }
            val recDir = File(paddle, "rec").apply { mkdirs() }
            val detOnnx = File(detDir, "inference.onnx")
            val recOnnx = File(recDir, "inference.onnx")
            val dictFile = File(recDir, "dict.txt")
            if (!detOnnx.exists() || !recOnnx.exists() || !dictFile.exists()) {
                val detTar = downloadVerifiedToTemp(
                    OssOcrPolicy.PADDLE_DET_TAR_URL,
                    File(paddle, "det.tar"),
                    OssOcrPolicy.PADDLE_DET_TAR_SHA256,
                    OssOcrPolicy.PADDLE_DET_TAR_SIZE
                )
                val recTar = downloadVerifiedToTemp(
                    OssOcrPolicy.PADDLE_REC_TAR_URL,
                    File(paddle, "rec.tar"),
                    OssOcrPolicy.PADDLE_REC_TAR_SHA256,
                    OssOcrPolicy.PADDLE_REC_TAR_SIZE
                )
                if (detTar != null && recTar != null) {
                    val detEntries = TarReader.extract(detTar.readBytes())
                    val recEntries = TarReader.extract(recTar.readBytes())
                    val detBytes = detEntries.firstOrNull {
                        it.name == OssOcrPolicy.PADDLE_DET_ONNX_IN_TAR
                    }?.bytes
                    val recBytes = recEntries.firstOrNull {
                        it.name == OssOcrPolicy.PADDLE_REC_ONNX_IN_TAR
                    }?.bytes
                    val recYml = recEntries.firstOrNull {
                        it.name == OssOcrPolicy.PADDLE_REC_YML_IN_TAR
                    }?.bytes?.toString(Charsets.UTF_8)
                    val dict = recYml?.let { PaddleOcrPostProcess.parseCharacterDict(it) }
                    if (detBytes != null && recBytes != null && dict != null &&
                        dict.size == OssOcrPolicy.PADDLE_REC_DICT_SIZE
                    ) {
                        detOnnx.writeBytes(detBytes)
                        recOnnx.writeBytes(recBytes)
                        dictFile.writeText(dict.joinToString("\n"), Charsets.UTF_8)
                        downloaded.add("PP-OCRv6 tiny (det + rec)")
                    } else {
                        failed.add("paddle-extract (dict ${dict?.size ?: -1})")
                    }
                    runCatching { detTar.delete() }
                    runCatching { recTar.delete() }
                } else {
                    if (detTar == null) failed.add("paddle-det-tar")
                    if (recTar == null) failed.add("paddle-rec-tar")
                }
            } else {
                downloaded.add("PP-OCRv6 tiny (pehle se hai)")
            }

            val note = when {
                failed.isEmpty() -> "OSS OCR models taiyaar hain."
                downloaded.isEmpty() -> "Koi model download nahi hua — Wi-Fi/network check karo."
                else -> "Kuch models aaye, kuch nahi: ${failed.joinToString(", ")}."
            }
            OssDownloadResult(downloaded, failed, note)
        }

    /** Download + SHA-verify into place (atomic rename). */
    private fun downloadVerified(
        url: String, dest: File, sha256: String, expectedSize: Long
    ): Boolean {
        val tmp = File(dest.parentFile, dest.name + ".part")
        if (!downloadToFile(url, tmp)) return false
        if (tmp.length() != expectedSize) return false
        if (sha256Hex(tmp) != sha256) return false
        return tmp.renameTo(dest)
    }

    /** Download + SHA-verify, keeping the verified tar file (caller deletes). */
    private fun downloadVerifiedToTemp(
        url: String, dest: File, sha256: String, expectedSize: Long
    ): File? {
        if (dest.exists() && dest.length() == expectedSize &&
            sha256Hex(dest) == sha256
        ) return dest
        if (!downloadToFile(url, dest)) return null
        if (dest.length() != expectedSize) return null
        if (sha256Hex(dest) != sha256) return null
        return dest
    }

    /** HTTP GET with Range resume into `dest` (append to a `.part`). */
    private fun downloadToFile(url: String, dest: File): Boolean {
        return try {
            dest.parentFile?.mkdirs()
            val already = if (dest.exists()) dest.length() else 0L
            val requestBuilder = Request.Builder().url(url)
            if (already > 0) requestBuilder.header("Range", "bytes=$already-")
            val request = requestBuilder.build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return false
                val body = resp.body ?: return false
                val append = resp.code == 206
                FileOutputStream(dest, append).use { out ->
                    body.byteStream().copyTo(out)
                }
                true
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun sha256Hex(file: File): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                var n: Int
                while (input.read(buf).also { n = it } > 0) {
                    digest.update(buf, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: Exception) {
            ""
        }
    }
}
