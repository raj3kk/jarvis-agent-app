package com.jarvis.autonomous.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import android.view.View
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * 1.36.13-PRO (vc 95) — background browser vision.
 *
 * The agent sees its own browser WITHOUT Accessibility: a WebView
 * bitmap is captured, downscaled, and sent to the LLM as a JPEG
 * (Gemini inlineData) in the agent's sense round. No Accessibility,
 * no new permission, no screenshot file — the frame is in-memory
 * only (base64 string in the LLM call), never written to disk,
 * never to the Store, never synced to the hub, never in a training
 * payload, never in chat, never spoken (same boundary as the 1.36.5
 * JSON inspector).
 *
 * THE CORE GAP THIS CLOSES: a background tab's DWebView is created
 * with application context and never attached to a window, so its
 * width/height are 0 — `captureCaptchaScreenshot` returns null and
 * `WebView.draw()` draws 1x1. [ensureLaidOut] measures + lays the
 * view out to a fixed viewport BEFORE drawing; when the view is not
 * attached to a window a software layer is used for the draw (the
 * view is never displayed, so this is harmless — and without it the
 * hardware renderer produces no frame off-screen). A visible
 * (attached) tab is left untouched.
 *
 * COORDINATE SPACE (shared with the model — see LlmClient's agent
 * prompt): normalized 0-1000, x left→right, y top→bottom of the
 * CURRENT viewport (the screenshot). [toViewPoint] converts to the
 * view's pixel space; the WebView converts to page coordinates
 * internally (scroll + scale), so a tap at a viewport point hits
 * whatever is shown there. The screenshot is downscaled for the LLM
 * but the coordinates are resolution-independent, so downscaling
 * never shifts a tap.
 *
 * HONEST LIMITS: a WebView that never laid out / never rendered
 * returns a blank frame — [capture] returns null and the driver
 * falls back to text-only for that round (never a fake "seen"
 * claim). Capture needs the process alive (foreground service);
 * a kill mid-task resumes via the existing W9 backstop.
 */
object BrowserVision {

    /** Fixed layout size for a background capture (portrait phone). */
    const val VISION_VIEWPORT_W = 1080
    const val VISION_VIEWPORT_H = 1920

    /** Downscale target for the LLM image (keeps the base64 small). */
    const val VISION_MAX_W = 768

    /** JPEG quality for the LLM image. */
    const val VISION_JPEG_QUALITY = 70

    /** The frame is dropped (null) when its JPEG exceeds this. */
    const val VISION_MAX_BYTES = 150 * 1024

    /** Normalized coordinate space (0-1000) the model reports in. */
    const val COORD_MAX = 1000

    /**
     * True when a coordinate is inside the 0-1000 space. Pure —
     * covered by unit tests. The policy parse uses the same rule,
     * so a model coordinate outside the space never becomes a tap.
     */
    fun isValidCoord(v: Int): Boolean = v in 0..COORD_MAX

    /**
     * Normalized (0-1000) → view pixels. Pure — covered by unit
     * tests. Values are clamped (a 1000 stays at the edge, never
     * past it) so a tap can never land outside the view.
     */
    fun toViewPoint(nx: Int, ny: Int, viewW: Int, viewH: Int): Pair<Float, Float> {
        val x = nx.coerceIn(0, COORD_MAX) / COORD_MAX.toFloat() * viewW.coerceAtLeast(1)
        val y = ny.coerceIn(0, COORD_MAX) / COORD_MAX.toFloat() * viewH.coerceAtLeast(1)
        return x to y
    }

    /**
     * Downscaled dimensions for a capture of (w, h) — width capped
     * at [VISION_MAX_W], aspect preserved. Pure — covered by unit
     * tests. A capture already smaller is returned unchanged (never
     * upscaled).
     */
    fun downscaleForVision(w: Int, h: Int): Pair<Int, Int> {
        if (w <= VISION_MAX_W) return w.coerceAtLeast(1) to h.coerceAtLeast(1)
        val scale = VISION_MAX_W.toFloat() / w
        return VISION_MAX_W to (h * scale).toInt().coerceAtLeast(1)
    }

    /**
     * True when a sampled pixel array is blank — every sample the
     * same colour (within [tolerance] per channel). Pure — covered
     * by unit tests. The capture samples a grid over the bitmap and
     * passes the samples here, so a uniform (unrendered) frame is
     * caught before it reaches the model.
     */
    fun isBlankPixels(pixels: IntArray, tolerance: Int = 4): Boolean {
        if (pixels.isEmpty()) return true
        val first = pixels[0]
        val fr = (first shr 16) and 0xFF
        val fg = (first shr 8) and 0xFF
        val fb = first and 0xFF
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            if (abs(r - fr) > tolerance || abs(g - fg) > tolerance || abs(b - fb) > tolerance) {
                return false
            }
        }
        return true
    }

    /**
     * Sample a grid of pixels from [bitmap] (at most [samples] per
     * side) for the blank check. Pure math on the bitmap's size —
     * the getPixels call itself is Android, so this runs on the
     * capture path, not in unit tests.
     */
    fun samplePixels(bitmap: Bitmap, samplesPerSide: Int = 32): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val n = samplesPerSide.coerceAtLeast(2)
        val out = IntArray(n * n)
        var idx = 0
        for (gy in 0 until n) {
            for (gx in 0 until n) {
                val x = (gx * w / n).coerceIn(0, w - 1)
                val y = (gy * h / n).coerceIn(0, h - 1)
                out[idx++] = bitmap.getPixel(x, y)
            }
        }
        return out
    }

    /**
     * Lay a WebView out to the vision viewport when it has no size
     * (a background tab: never attached, width/height 0). A view
     * that already has a size is left alone — a visible tab keeps
     * its own size. MUST run on the main thread (View methods).
     * No-op when the view is already laid out.
     */
    fun ensureLaidOut(webView: WebView, w: Int = VISION_VIEWPORT_W, h: Int = VISION_VIEWPORT_H) {
        if (webView.width > 0 && webView.height > 0) return
        val wSpec = View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        webView.measure(wSpec, hSpec)
        webView.layout(0, 0, w, h)
    }

    /**
     * Capture the WebView's current visible content as a base64
     * JPEG (in-memory only — nothing is written to disk). Returns
     * null on ANY failure (not laid out, blank frame, draw error,
     * too large) — the caller falls back to text-only. Never
     * throws. Must be called off the main thread; the draw itself
     * hops to the main thread.
     */
    suspend fun capture(webView: WebView): String? = withContext(Dispatchers.IO) {
        runCatching {
            val bmp = suspendCancellableCoroutine<Bitmap?> { cont ->
                val handler = android.os.Handler(android.os.Looper.getMainLooper())
                handler.post {
                    try {
                        ensureLaidOut(webView)
                        if (!webView.isAttachedToWindow) {
                            // Off-screen: the hardware renderer
                            // produces no frame for an unattached
                            // view. Software layer makes draw()
                            // render the content. The view is never
                            // displayed, so this is harmless.
                            webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                        }
                        val w = webView.width.coerceAtLeast(1)
                        val h = webView.height.coerceAtLeast(1)
                        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(b)
                        webView.draw(canvas)
                        cont.resume(b)
                    } catch (e: Exception) {
                        cont.resume(null)
                    }
                }
            } ?: return@withContext null
            try {
                if (isBlankPixels(samplePixels(bmp))) return@withContext null
                val (dw, dh) = downscaleForVision(bmp.width, bmp.height)
                val scaled = if (dw != bmp.width || dh != bmp.height) {
                    Bitmap.createScaledBitmap(bmp, dw, dh, true)
                } else {
                    bmp
                }
                try {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, VISION_JPEG_QUALITY, out)
                    val bytes = out.toByteArray()
                    if (bytes.isEmpty() || bytes.size > VISION_MAX_BYTES) return@withContext null
                    Base64.encodeToString(bytes, Base64.NO_WRAP)
                } finally {
                    if (scaled !== bmp) scaled.recycle()
                }
            } finally {
                bmp.recycle()
            }
        }.getOrNull()
    }
}
