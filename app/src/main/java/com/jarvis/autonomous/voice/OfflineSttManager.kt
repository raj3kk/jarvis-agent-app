package com.jarvis.autonomous.voice

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 1.49.0 (P3, offline STT) — the wiring between the voice path
 * and the offline stack (policy + downloader + engine + mic).
 *
 * RULE (cloud primary, offline fallback — plan §3.1): offline
 * listening is used when the user enabled offline-first
 * ([JarvisPreferences.offlineSttEnabled]) OR when the phone has
 * no network at all (the system recognizer cannot work offline).
 * Otherwise the system recognizer runs exactly as before.
 *
 * The model download starts on first need (Wi-Fi-only — the
 * downloader enforces it) on a plain background thread, so a
 * first offline attempt that finds no model still speaks the
 * honest line instead of hanging. CI-gated — NOT in the JVM
 * harness.
 */
object OfflineSttManager {

    private val downloadRunning = AtomicBoolean(false)

    /** True when the offline path should be tried before the system recognizer. */
    fun shouldUseOffline(context: Context, prefs: JarvisPreferences): Boolean {
        if (prefs.offlineSttEnabled) return true
        return !hasNetwork(context)
    }

    /** True when the phone has a network with internet capability. */
    fun hasNetwork(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    /** True when the Moonshine model is fully on disk. */
    fun isModelReady(context: Context): Boolean =
        OfflineSttEngine.isReady(context)

    /** One line for diagnostics / the state line: model state + size. */
    fun statusLine(context: Context): String {
        val state = OfflineSttPolicy.stateFor(OfflineSttDownloader.presentSizes(context), failed = false)
        return when (state) {
            OfflineSttPolicy.DownloadState.READY -> "Offline voice model taiyaar hai (Moonshine Tiny, ~118 MB)."
            OfflineSttPolicy.DownloadState.DOWNLOADING -> "Offline voice model download ho raha hai (Wi-Fi)."
            OfflineSttPolicy.DownloadState.NOT_STARTED -> "Offline voice model download nahi hua — Wi-Fi pe download hoga."
            OfflineSttPolicy.DownloadState.VERIFYING -> "Offline voice model verify ho raha hai."
            OfflineSttPolicy.DownloadState.FAILED -> "Offline voice model download fail hua — dobara try hoga."
        }
    }

    /**
     * Starts the model download on a background thread when it
     * is not already running or ready (Wi-Fi-only — the
     * downloader refuses otherwise). Fire-and-forget: the caller
     * never waits on it; progress is a diagnostic, not a block.
     */
    fun ensureModelAsync(context: Context) {
        if (isModelReady(context)) return
        if (!downloadRunning.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        Thread {
            try {
                JarvisStateRepository.addDiagnostic(
                    "stt", "OFFLINE_STT_DOWNLOAD_START",
                    "Moonshine Tiny download shuru (Wi-Fi only, ~118 MB)."
                )
                val ok = runCatching {
                    kotlinx.coroutines.runBlocking {
                        OfflineSttDownloader.ensureModel(appContext)
                    }
                }.getOrDefault(false)
                JarvisStateRepository.addDiagnostic(
                    "stt", if (ok) "OFFLINE_STT_READY" else "OFFLINE_STT_DOWNLOAD_FAILED",
                    if (ok) "Moonshine Tiny model taiyaar — offline sunna chalu."
                    else "Moonshine Tiny download nahi hua — Wi-Fi check karke dobara hoga."
                )
            } finally {
                downloadRunning.set(false)
            }
        }.apply { isDaemon = true }.start()
    }

    /**
     * One offline one-shot: capture from the mic, then decode.
     * Blocking — the caller runs it on Dispatchers.IO. Returns
     * the transcript, or null (no speech / model not ready /
     * decode failed).
     */
    suspend fun listenOfflineOnce(context: Context): String? = withContext(Dispatchers.IO) {
        val samples = OfflineMicListener.captureOnce() ?: return@withContext null
        OfflineSttEngine.transcribe(context, samples)
    }
}
