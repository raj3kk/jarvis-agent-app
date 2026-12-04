package com.jarvis.autonomous.browser

import android.app.DownloadManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.28.4 (G6) — downloads-list helper tests. Pure JVM: the
 * DownloadManager query itself is Android I/O (tested on the
 * phone via APP_NOTES C5); this file pins the pure mapping —
 * status codes, progress math, and the Jarvis-only filter.
 *
 * NOTE: statusFromCode reads DownloadManager.STATUS_* constants
 * (compile-time int constants, inlined) — no Android method is
 * ever called here, so this runs on plain JVM with android.jar
 * on the compile classpath only.
 */
class BrowserDownloadsTest {

    @Test
    fun statusCodesMap() {
        assertEquals(BrowserDownloadStatus.SUCCESSFUL, statusFromCode(DownloadManager.STATUS_SUCCESSFUL))
        assertEquals(BrowserDownloadStatus.FAILED, statusFromCode(DownloadManager.STATUS_FAILED))
        assertEquals(BrowserDownloadStatus.PAUSED, statusFromCode(DownloadManager.STATUS_PAUSED))
        assertEquals(BrowserDownloadStatus.PENDING, statusFromCode(DownloadManager.STATUS_PENDING))
        assertEquals(BrowserDownloadStatus.RUNNING, statusFromCode(DownloadManager.STATUS_RUNNING))
    }

    @Test
    fun unknownStatusCodeIsRunning() {
        assertEquals(BrowserDownloadStatus.RUNNING, statusFromCode(999))
    }

    @Test
    fun progressPercentMath() {
        val half = BrowserDownload(1L, "a.mp4", BrowserDownloadStatus.RUNNING, 50L, 100L, null, null)
        assertEquals(50, half.progressPercent)
        val full = BrowserDownload(1L, "a.mp4", BrowserDownloadStatus.SUCCESSFUL, 100L, 100L, null, null)
        assertEquals(100, full.progressPercent)
        val unknown = BrowserDownload(1L, "a.mp4", BrowserDownloadStatus.RUNNING, 50L, -1L, null, null)
        assertEquals(0, unknown.progressPercent)
        val over = BrowserDownload(1L, "a.mp4", BrowserDownloadStatus.RUNNING, 150L, 100L, null, null)
        assertEquals(100, over.progressPercent)
    }

    @Test
    fun jarvisFilterByUriOrDescription() {
        assertTrue(isJarvisDownload("file:///storage/emulated/0/Download/Jarvis/a.mp4", null))
        assertTrue(isJarvisDownload(null, "Jarvis browser download"))
        assertTrue(isJarvisDownload("content://downloads/all_downloads/7", "Jarvis browser download"))
        assertFalse(isJarvisDownload("file:///storage/emulated/0/Download/other.pdf", null))
        assertFalse(isJarvisDownload(null, null))
        assertFalse(isJarvisDownload(null, "Some other download"))
    }

    @Test
    fun statusLabelsAreHinglish() {
        assertEquals("Ho gaya", BrowserDownload(1L, "a", BrowserDownloadStatus.SUCCESSFUL, 1L, 1L, null, null).statusLabel)
        assertEquals("Fail ho gaya", BrowserDownload(1L, "a", BrowserDownloadStatus.FAILED, 0L, 100L, null, null).statusLabel)
        assertEquals("Download ho raha hai 50%", BrowserDownload(1L, "a", BrowserDownloadStatus.RUNNING, 50L, 100L, null, null).statusLabel)
    }
}
