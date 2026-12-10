package com.jarvis.autonomous.browser

import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Build
import android.util.Log
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * 1.50.0-PRO (vc 115) — Browser agent P2: virtual-display SPIKE
 * probe (plan §8 P2(a)). CI-gated (Android-only APIs); the pure
 * verdict lives in [VirtualDisplayPolicy].
 *
 * What [probe] does: create a 720×1280 virtual display backed by
 * an ImageReader surface (PUBLIC + OWN_CONTENT_ONLY — no TRUSTED
 * flag, no special permission), read back its display id, then
 * release it and close the reader. Best-effort by design: ANY
 * failure (SecurityException on an OEM, no DisplayManager, a
 * background restriction) returns a failed [Report] with the
 * reason — never a crash, never a silent success.
 *
 * What it does NOT do (deliberately — the next step, not this
 * spike): attach a WebView via Presentation, or launch any
 * Activity on the display (background activity launch is
 * restricted; Mika uses wireless-debug pairing for that half).
 * The probe answers ONE question — "can this phone create a
 * hidden display at all?" — and records the rest as unproven.
 *
 * Wiring: the `probe_virtual_display` JarvisJobEngine step runs
 * the probe (result in `extracted`, so the spike is runnable on
 * the phone through the normal job path with no UI change).
 * [probeAndLog] runs the probe and posts the report as a
 * diagnostic, so the next release's Phone Health trigger has one
 * call to make.
 */
class VirtualDisplaySpike(private val ctx: Context) {

    data class Report(
        val created: Boolean,
        val displayId: Int,
        val width: Int,
        val height: Int,
        val reason: String
    )

    fun probe(): Report {
        if (Build.VERSION.SDK_INT < VirtualDisplayPolicy.MIN_API_LAUNCH_DISPLAY) {
            return Report(false, -1, 0, 0, "API ${Build.VERSION.SDK_INT} < 26: no launch-display support")
        }
        var reader: ImageReader? = null
        var display: android.hardware.display.VirtualDisplay? = null
        return try {
            val dm = ctx.getSystemService(DisplayManager::class.java)
                ?: return Report(false, -1, 0, 0, "DisplayManager unavailable")
            reader = ImageReader.newInstance(720, 1280, PixelFormat.RGBA_8888, 2)
            display = dm.createVirtualDisplay(
                "jarvis-spike",
                720, 1280, 240,
                reader.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
            ) ?: return Report(false, -1, 720, 1280, "createVirtualDisplay returned null")
            val id = display.display.displayId
            Report(true, id, 720, 1280, "virtual display created (displayId=$id)")
        } catch (e: Exception) {
            Log.w(TAG, "virtual display probe failed: ${e.message}")
            Report(false, -1, 720, 1280, "probe failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            runCatching { display?.release() }
            runCatching { reader?.close() }
        }
    }

    /** Run the probe and post the report as a diagnostic (Memory & Logs). */
    fun probeAndLog(): Report {
        val report = probe()
        JarvisStateRepository.addDiagnostic(
            "browser", "VIRTUAL_DISPLAY_SPIKE",
            "Virtual display spike: created=${report.created} displayId=${report.displayId} — ${report.reason}"
        )
        return report
    }

    companion object {
        private const val TAG = "VirtualDisplaySpike"
    }
}
