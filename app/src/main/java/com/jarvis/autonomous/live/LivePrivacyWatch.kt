package com.jarvis.autonomous.live

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.jarvis.autonomous.service.JarvisAccessibilityService

/**
 * 1.53.0 (Live SL-17) — the privacy watch. While a live is on,
 * it reads the current screen every 5 s through the
 * AccessibilityService's existing snapshot (the same node tree
 * the agent's SHOW_SCREEN reads) and classifies it with
 * [LivePrivacyPolicy]. On the first sensitive screen (OTP /
 * banking / password / payment / health / private message) it
 * pauses the stream via [LiveStreamCoordinator.pauseForPrivacy]
 * and stops itself — the stream never resumes on its own
 * (resume is a fresh tap in the Live tab, SL-13).
 *
 * Cost: one node-tree traversal per 5 s, only while LIVE. The
 * snapshot text is classified in-process and never stored,
 * logged or sent anywhere.
 *
 * If Accessibility is OFF, the watch cannot run: the Live tab
 * shows "Privacy auto-pause OFF — Accessibility band hai" and
 * the manual Privacy Pause button + the pre-live warning are
 * the controls. That state is reported through the coordinator.
 */
class LivePrivacyWatch(private val scope: CoroutineScope) {

    companion object {
        /** Screen check cadence while live. */
        const val CHECK_INTERVAL_MS = 5_000L
    }

    private var job: Job? = null

    /** Starts the watch. Returns false when Accessibility is not
     *  available (the caller reports that honestly in the UI). */
    fun start(): Boolean {
        if (job?.isActive == true) return true
        if (JarvisAccessibilityService.instance == null) return false
        job = scope.launch {
            while (isActive) {
                val service = JarvisAccessibilityService.instance
                if (service == null) break
                val snapshot = runCatching { service.captureScreenSnapshot() }.getOrNull()
                if (snapshot != null) {
                    val kind = LivePrivacyPolicy.classify(
                        packageName = snapshot.packageName,
                        screenText = snapshot.formattedTree,
                        hasPasswordField = snapshot.elements.any { it.isPassword },
                        hasSensitivePaymentPrompt = snapshot.hasSensitivePaymentPrompt,
                    )
                    if (kind != null) {
                        LiveStreamCoordinator.pauseForPrivacy(kind)
                        break
                    }
                }
                delay(CHECK_INTERVAL_MS)
            }
            job = null
        }
        return true
    }

    fun stop() {
        job?.cancel()
        job = null
    }
}
