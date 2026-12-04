package com.jarvis.autonomous.browser

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 1.28.4 (G6) — the app's own downloads, listed from
 * DownloadManager. Downloads are enqueued by
 * JarvisBrowserFileHost.download() into Downloads/Jarvis/ with
 * the description "Jarvis browser download", so the list below
 * is exactly the browser's downloads — no storage permission is
 * needed (DownloadManager, Android 10+).
 *
 * Honest limit (audit §2 G6): WebView exposes NO upload-progress
 * callback — upload progress can only be shown for form posts
 * the engine itself drives, not for a page's own <form> submit.
 * This file covers DOWNLOADS only; uploads stay silent.
 */
enum class BrowserDownloadStatus { PENDING, RUNNING, PAUSED, SUCCESSFUL, FAILED }

data class BrowserDownload(
    val id: Long,
    val title: String,
    val status: BrowserDownloadStatus,
    val bytesSoFar: Long,
    val totalBytes: Long,
    val localUri: String?,
    val mimeType: String?
) {
    /** 0..100; 0 while the total size is still unknown. */
    val progressPercent: Int
        get() = if (totalBytes > 0) ((bytesSoFar * 100) / totalBytes).toInt().coerceIn(0, 100) else 0

    val statusLabel: String
        get() = when (status) {
            BrowserDownloadStatus.PENDING -> "Wait kar raha hai"
            BrowserDownloadStatus.RUNNING -> "Download ho raha hai $progressPercent%"
            BrowserDownloadStatus.PAUSED -> "Ruka hua hai"
            BrowserDownloadStatus.SUCCESSFUL -> "Ho gaya"
            BrowserDownloadStatus.FAILED -> "Fail ho gaya"
        }
}

/** Pure mapping of DownloadManager status codes. */
fun statusFromCode(code: Int): BrowserDownloadStatus = when (code) {
    DownloadManager.STATUS_SUCCESSFUL -> BrowserDownloadStatus.SUCCESSFUL
    DownloadManager.STATUS_FAILED -> BrowserDownloadStatus.FAILED
    DownloadManager.STATUS_PAUSED -> BrowserDownloadStatus.PAUSED
    DownloadManager.STATUS_PENDING -> BrowserDownloadStatus.PENDING
    else -> BrowserDownloadStatus.RUNNING
}

/**
 * Pure filter: a row is a Jarvis browser download when it landed
 * in Downloads/Jarvis/ or carries the browser's description.
 * The description check covers a renamed / moved file whose URI
 * no longer contains "/Jarvis/".
 */
fun isJarvisDownload(localUri: String?, description: String?): Boolean =
    (localUri?.contains("/Jarvis/") == true) || description == "Jarvis browser download"

/**
 * Lists the browser's downloads, newest first. Empty when the
 * manager is unavailable or nothing was ever downloaded.
 */
fun queryJarvisDownloads(context: Context): List<BrowserDownload> {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        ?: return emptyList()
    val cursor = runCatching { dm.query(DownloadManager.Query()) }.getOrNull()
        ?: return emptyList()
    val out = mutableListOf<BrowserDownload>()
    cursor.use {
        val idCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
        val titleCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
        val statusCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
        val soFarCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
        val totalCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
        val uriCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
        val mimeCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE)
        val descCol = it.getColumnIndexOrThrow(DownloadManager.COLUMN_DESCRIPTION)
        while (it.moveToNext()) {
            val localUri = it.getString(uriCol)
            val desc = it.getString(descCol)
            if (!isJarvisDownload(localUri, desc)) continue
            out.add(
                BrowserDownload(
                    id = it.getLong(idCol),
                    title = it.getString(titleCol) ?: "Download",
                    status = statusFromCode(it.getInt(statusCol)),
                    bytesSoFar = it.getLong(soFarCol),
                    totalBytes = it.getLong(totalCol),
                    localUri = localUri,
                    mimeType = it.getString(mimeCol)
                )
            )
        }
    }
    return out.sortedByDescending { it.id }
}

/**
 * Opens a finished download with the system viewer (the
 * DownloadManager's own content URI, read permission granted).
 * False when the file is gone or no viewer accepts it.
 */
fun openDownload(context: Context, download: BrowserDownload): Boolean {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        ?: return false
    val uri: Uri = runCatching { dm.getUriForDownloadedFile(download.id) }.getOrNull()
        ?: return false
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, download.mimeType?.takeIf { it.isNotBlank() } ?: "*/*")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { context.startActivity(intent); true }.getOrDefault(false)
}

/** Removes a download (entry + file) from DownloadManager. */
fun removeDownload(context: Context, id: Long) {
    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return
    runCatching { dm.remove(id) }
}
