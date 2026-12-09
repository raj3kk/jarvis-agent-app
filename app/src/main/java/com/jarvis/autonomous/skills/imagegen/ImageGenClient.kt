package com.jarvis.autonomous.skills.imagegen

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 1.42.0 (N6 image-generation — cat-image-generation): generate
 * an image from a text prompt via the tenant's own Gemini key
 * (no new key, no new vendor — the same provider plumbing as
 * LlmClient's Gemini call: `generativelanguage.googleapis.com`,
 * `x-goog-api-key` header). The image is saved to the phone's
 * Gallery (Pictures/Jarvis) via MediaStore and the chat names
 * the file — ChatEntry is text-only, so there is no inline image
 * bubble in this release (BUILD_NOTES L1).
 *
 * The request/response JSON helpers are pure (java.util.Base64,
 * org.json) so they unit-test on a plain JVM; only [generate]
 * (network) and [saveToGallery] (ContentResolver) need Android.
 * The API key is passed in — never read, logged, or stored here
 * (it lives in prefs, like the chat key).
 */
class ImageGenClient(
    private val apiKey: String,
    private val httpClient: OkHttpClient = defaultClient()
) {

    sealed interface Result {
        /** The generated image bytes + MIME + the Gallery file name. */
        data class Success(val bytes: ByteArray, val mimeType: String, val fileName: String) : Result
        /** Human-readable failure (never contains the key). */
        data class Error(val message: String) : Result
    }

    companion object {
        /** The Gemini image model (same family as the chat models — no separate image vendor). */
        const val MODEL = "gemini-2.0-flash-preview-image-generation"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .build()

        /** The generateContent request body for a prompt (TEXT + IMAGE modalities). Pure — unit-tested. */
        fun buildRequestJson(prompt: String): String =
            JSONObject().apply {
                put(
                    "contents",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "parts",
                            org.json.JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                put(
                    "generationConfig",
                    JSONObject().put(
                        "responseModalities",
                        org.json.JSONArray().put("TEXT").put("IMAGE")
                    )
                )
            }.toString()

        /**
         * Extract the image from a generateContent response: the
         * first part with `inlineData` (mimeType + base64 data).
         * Returns the bytes + MIME, or null when the response has
         * no image (a text-only reply or a blocked prompt).
         * Pure — unit-tested.
         */
        fun extractImage(responseJson: String): Pair<ByteArray, String>? {
            val root = runCatching { JSONObject(responseJson) }.getOrNull() ?: return null
            val candidates = root.optJSONArray("candidates") ?: return null
            for (i in 0 until candidates.length()) {
                val parts = candidates.optJSONObject(i)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts") ?: continue
                for (j in 0 until parts.length()) {
                    val inline = parts.optJSONObject(j)?.optJSONObject("inlineData") ?: continue
                    val data = inline.optString("data", "")
                    val mime = inline.optString("mimeType", "image/png")
                    if (data.isBlank()) continue
                    val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull() ?: continue
                    if (bytes.isEmpty()) continue
                    return bytes to mime
                }
            }
            return null
        }

        /** The Gallery file name for a generation (timestamped, so two images never collide). */
        fun fileNameFor(nowMs: Long): String {
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(nowMs))
            return "jarvis-$stamp.png"
        }

        /** The Gallery folder (MediaStore relative path). */
        const val GALLERY_FOLDER = "Pictures/Jarvis/"

        /**
         * Save an image to the Gallery (Pictures/Jarvis) via
         * MediaStore. Returns the display path
         * ("Pictures/Jarvis/<file>") for the chat line, or null
         * when the save failed. A file with the same name is
         * overwritten (same proven shape as the bounce-report
         * MediaStore save — but the file name is timestamped, so
         * a collision never happens in practice). Static — it
         * uses no client state.
         */
        fun saveToGallery(context: Context, bytes: ByteArray, mimeType: String, fileName: String): String? {
            return runCatching {
                val resolver = context.contentResolver
                val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, GALLERY_FOLDER)
                }
                val uri = resolver.insert(collection, values) ?: return@runCatching null
                resolver.openOutputStream(uri, "wt")?.use { out -> out.write(bytes) }
                    ?: return@runCatching null
                "$GALLERY_FOLDER$fileName"
            }.getOrNull()
        }
    }

    /** Generate one image. A blank key or prompt fails fast with an honest message (never a network call). */
    suspend fun generate(prompt: String): Result {
        if (apiKey.isBlank()) {
            return Result.Error("Image banane ke liye Gemini key chahiye — pehle apni key jodo (Settings me), phir dobara poochho.")
        }
        if (prompt.isBlank()) {
            return Result.Error("Image ka prompt khaali hai — kaisi image chahiye, wo batao.")
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"
        val body = buildRequestJson(prompt).toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(url)
            .addHeader("x-goog-api-key", apiKey)
            .post(body)
            .build()
        val responseText = withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) return@runCatching "HTTP_${response.code}:$text"
                    text
                }
            }.getOrNull()
        } ?: return Result.Error("Image generation fail hua — network ya server se jawab nahi mila.")
        if (responseText.startsWith("HTTP_")) {
            val code = responseText.substringAfter("HTTP_").substringBefore(":")
            return Result.Error("Image generation fail hua (HTTP $code) — key ya prompt check karo, phir dobara poochho.")
        }
        val image = extractImage(responseText)
            ?: return Result.Error("Image nahi bani — Gemini ne image ke bajay text diya ya prompt block hua. Prompt badal kar dobara poochho.")
        return Result.Success(image.first, image.second, fileNameFor(System.currentTimeMillis()))
    }
}
