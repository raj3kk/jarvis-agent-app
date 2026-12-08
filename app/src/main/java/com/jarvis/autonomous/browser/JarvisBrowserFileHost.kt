package com.jarvis.autonomous.browser

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.Toast
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * R3.5 — downloads + file-upload host for the in-app browser.
 *
 * DEVIATION (AgentWeb NOT embedded — see work/1.18.0/BUILD_NOTES.md
 * §6): AgentWeb (v5.1.7-androidx, CVE-2026-95180 fixed) was
 * evaluated and rejected as the browser host — it owns its WebView
 * lifecycle (breaks the shared-WebView + DWebView architecture)
 * and its default client had an access-control flaw. The two
 * behaviours it would provide are implemented directly here,
 * behind the same interface shape, keeping the adoption path open.
 *
 * Downloads: DownloadManager → Downloads/Jarvis/<name> (public
 * Downloads dir — the manager's own completion notification
 * carries the open action, so no custom receiver is needed).
 * Upload: the foreground host (MainActivity) owns the system
 * picker — a WebView on the application context cannot launch
 * one itself. When no foreground host exists (background /
 * headless), the chooser falls back to the bridge's pre-supplied
 * file (JobEngine upload step), then cancels honestly.
 */
object JarvisBrowserFileHost {

    /** The foreground Activity's file-chooser launcher. Set by
     *  MainActivity on create, cleared on destroy. */
    fun interface FileChooserHost {
        fun openChooser(
            filePathCallback: ValueCallback<Array<Uri>>?,
            params: WebChromeClient.FileChooserParams?
        ): Boolean
    }

    @Volatile
    var fileChooserHost: FileChooserHost? = null

    /**
     * 1.31.0 (G7): pure camera-capture decision for the browser
     * file chooser — the Activity passes the raw
     * FileChooserParams values, so this is unit-testable on the
     * JVM with no WebView types. The camera is offered ONLY when
     * the page asked for capture (capture="camera" on the file
     * input) AND the accepted types are images (or unspecified —
     * an empty acceptTypes means "any file", and a photo is a
     * fair offer there). A video/audio capture request falls
     * back to the picker: TakePicture can only produce a still
     * photo, and offering it for video would silently deliver
     * the wrong media. The permission grant flow lives in
     * MainActivity (RequestPermission launcher → TakePicture on
     * grant, picker fallback on deny) — never copied from
     * TrainedJarvisScreen.startPhoto, which launches TakePicture
     * with NO permission check.
     */
    fun shouldOfferCameraCapture(isCaptureEnabled: Boolean, acceptTypes: Array<String>?): Boolean {
        if (!isCaptureEnabled) return false
        val types = acceptTypes?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (types.isEmpty()) return true
        return types.any { it.startsWith("image/", ignoreCase = true) }
    }

    /**
     * 1.31.0 (G7): picker MIME types from
     * FileChooserParams.acceptTypes — blanks dropped, any-type
     * when the page specified nothing (the old code always
     * launched any-type and ignored acceptTypes entirely, so an
     * image-only input showed every file type).
     */
    fun pickerMimeTypes(acceptTypes: Array<String>?): Array<String> {
        val types = acceptTypes?.map { it.trim() }
            ?.filter { it.isNotEmpty() }?.toTypedArray()
        return if (types.isNullOrEmpty()) arrayOf("*/*") else types
    }

    /**
     * 1.36.10 (G7, audit 0031 §3 gap 7): the chooser mode for a
     * file input — the 1.31.0 flow only offered the camera when
     * the input carried capture="camera", so the common case
     * (an image-only file input WITHOUT capture) never got a
     * camera offer at all. CAMERA = capture + image (unchanged
     * 1.31.0 behaviour); CHOICE = image-only accept without
     * capture (the user picks Camera or Files); PICKER =
     * everything else (video/audio/mixed/any-file). Pure —
     * unit-testable on the JVM. (NOTE: this comment must not
     * contain a slash-star sequence — Kotlin block comments
     * nest, so one would swallow the closer.)
     */
    enum class FileChooserMode { CAMERA, CHOICE, PICKER }

    private val IMAGE_EXTENSIONS = setOf(
        ".jpg", ".jpeg", ".png", ".gif", ".webp", ".heic", ".heif", ".bmp"
    )

    private fun isImageAcceptType(type: String): Boolean {
        val t = type.trim()
        return t.startsWith("image/", ignoreCase = true) ||
            IMAGE_EXTENSIONS.contains(t.lowercase())
    }

    fun chooserMode(isCaptureEnabled: Boolean, acceptTypes: Array<String>?): FileChooserMode {
        if (shouldOfferCameraCapture(isCaptureEnabled, acceptTypes)) return FileChooserMode.CAMERA
        val types = acceptTypes?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        if (types.isNotEmpty() && types.all { isImageAcceptType(it) }) return FileChooserMode.CHOICE
        return FileChooserMode.PICKER
    }

    /**
     * Enqueue a download via DownloadManager. Returns the download
     * id, or null when the request could not be enqueued (bad URL /
     * no DownloadManager). The file lands in
     * Downloads/Jarvis/<guessed name>.
     */
    fun download(
        context: Context,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long
    ): Long? {
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
        return runCatching {
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setMimeType(mimeType)
                if (userAgent.isNotBlank()) addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setDescription("Jarvis browser download")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Jarvis/$fileName")
                setAllowedOverMetered(true)
                setAllowedOverRoaming(false)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(request)
            Toast.makeText(
                context.applicationContext,
                "Download ho raha hai: $fileName → Downloads/Jarvis/",
                Toast.LENGTH_LONG
            ).show()
            JarvisStateRepository.addLog("Browser download shuru: $fileName (id=$id)")
            id
        }.onFailure {
            Toast.makeText(
                context.applicationContext,
                "Download nahi ho paya: $fileName",
                Toast.LENGTH_LONG
            ).show()
            JarvisStateRepository.addLog("Browser download fail: $fileName (${it.message})")
        }.getOrNull()
    }
}
