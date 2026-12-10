package com.jarvis.autonomous.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Base64
import android.view.View
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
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

    // ---- 1.41.0 (vc 106) — Set-of-Mark element numbering ----------
    // The model guesses 0-1000 coordinates for icons and buttons it
    // sees in the screenshot — and guesses wrong. SoM numbers the
    // page's interactable elements ON the screenshot (red boxes with
    // a number) and lists them in the prompt, so the model taps an
    // element BY ITS NUMBER (tap_element) instead of by coordinates.
    // The sense round's list is a hint, never the authority: the
    // engine re-collects the inventory AT ACT TIME, so a stale
    // element can never be tapped.

    /** Max elements numbered per page (the prompt + the frame stay readable). */
    const val SOM_MAX_ELEMENTS = 60

    /**
     * 1.65.0 (OPU loop — phone SoM): the native-app cap. A phone
     * screen holds more actionable elements than a web page, and
     * the TreeCompressor cap is 120 — the SoM list matches it so
     * the numbered frame and the numbered tree never disagree.
     * The WEB cap stays 60 (SOM_MAX_ELEMENTS above).
     */
    const val PHONE_SOM_MAX_ELEMENTS = 120

    /**
     * The element inventory JS. Returns a JSON string of
     * {id, tag, role, label, x, y, w, h} — coordinates normalized
     * 0-1000 of the CURRENT viewport. Labels only — never
     * `input.value` (a typed password / OTP must never reach the
     * prompt), the same privacy boundary as the inventory JS: an
     * input's label comes from its <label>, aria-label, placeholder,
     * name or id, and for submit/button inputs from the `value`
     * ATTRIBUTE (the button's own text, not a typed value).
     * Off-viewport and sub-2px elements are skipped; the list is
     * capped at [SOM_MAX_ELEMENTS].
     */
    const val SOM_JS = """(function(){try{
var els=[];var vw=window.innerWidth||1,vh=window.innerHeight||1;
var nodes=document.querySelectorAll('a[href],button,input,select,textarea,[role=button],[role=link],[onclick]');
for(var i=0;i<nodes.length&&els.length<60;i++){
 var el=nodes[i];var r=el.getBoundingClientRect();
 if(r.width<2||r.height<2)continue;
 if(r.bottom<0||r.top>vh||r.right<0||r.left>vw)continue;
 var tag=(el.tagName||'').toLowerCase();
 var role=el.getAttribute('role')||'';
 var label='';
 if(el.labels&&el.labels.length)label=(el.labels[0].innerText||'').trim();
 if(!label)label=el.getAttribute('aria-label')||el.placeholder||el.name||el.id||'';
 if(!label)label=(el.innerText||el.textContent||'').replace(/\s+/g,' ').trim();
 if(!label&&tag==='input')label=el.getAttribute('value')||'';
 if(!label)label=tag;
 els.push({id:els.length,tag:tag,role:role,label:label.slice(0,60),
  x:Math.round(r.left/vw*1000),y:Math.round(r.top/vh*1000),
  w:Math.round(r.width/vw*1000),h:Math.round(r.height/vh*1000)});
}
return JSON.stringify(els);
}catch(e){return '[]';}})()"""

    /** One numbered interactable element on the page. */
    data class SomElement(
        val id: Int,
        val tag: String,
        val role: String,
        val label: String,
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int
    ) {
        /** The tap point: the element's centre (normalized 0-1000). */
        val centerX: Int get() = (x + w / 2).coerceIn(0, COORD_MAX)
        val centerY: Int get() = (y + h / 2).coerceIn(0, COORD_MAX)
    }

    /**
     * Parse the SOM_JS result into elements. Pure — covered by unit
     * tests. Malformed entries are skipped, a malformed document
     * returns an empty list (never a throw) — the sense round falls
     * back to the plain frame.
     */
    fun parseSomElements(json: String): List<SomElement> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            val out = ArrayList<SomElement>(SOM_MAX_ELEMENTS)
            for (i in 0 until arr.length().coerceAtMost(SOM_MAX_ELEMENTS)) {
                val o = arr.optJSONObject(i) ?: continue
                val x = o.optInt("x", -1)
                val y = o.optInt("y", -1)
                val w = o.optInt("w", -1)
                val h = o.optInt("h", -1)
                if (!isValidCoord(x) || !isValidCoord(y) || w < 0 || h < 0 ||
                    x + w > COORD_MAX || y + h > COORD_MAX
                ) continue
                out.add(
                    SomElement(
                        id = o.optInt("id", out.size),
                        tag = o.optString("tag", "").take(20),
                        role = o.optString("role", "").take(20),
                        label = o.optString("label", "").take(60),
                        x = x, y = y, w = w, h = h
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /**
     * The numbered element list as the model reads it in the prompt.
     * Pure — covered by unit tests. The centre is printed so the
     * model can still fall back to tap_xy when a number is not
     * what it wants.
     */
    fun somContextText(elements: List<SomElement>): String {
        if (elements.isEmpty()) return ""
        return buildString {
            appendLine("Elements (numbered — tap by number with tap_element):")
            for (el in elements) {
                append("[${el.id}] ${el.tag}")
                if (el.role.isNotBlank()) append(" (${el.role})")
                append(" \"${el.label}\" (${el.centerX},${el.centerY})")
                appendLine()
            }
        }.take(4000)
    }

    /**
     * Draw the numbered boxes on the vision bitmap (the downscaled
     * frame the model sees) — a red outline around each element and
     * a red badge with its number at the box's top-left. Mutates
     * [bitmap] in place; the caller recycles it. Coordinates are
     * normalized 0-1000, converted to the bitmap's own pixels, so
     * the numbers the model reads match the coordinates it reports.
     */
    fun markElements(bitmap: Bitmap, elements: List<SomElement>) {
        if (elements.isEmpty()) return
        val canvas = Canvas(bitmap)
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val boxPaint = Paint().apply {
            color = Color.RED
            style = Paint.Style.STROKE
            strokeWidth = (w / 256f).coerceAtLeast(3f)
            isAntiAlias = true
        }
        val badgePaint = Paint().apply {
            color = Color.RED
            style = Paint.Style.FILL
            isAntiAlias = true
        }
        val textPaint = Paint().apply {
            color = Color.WHITE
            textSize = (w / 28f).coerceAtLeast(20f)
            typeface = Typeface.DEFAULT_BOLD
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
        for (el in elements) {
            val left = (el.x / 1000f * w).coerceIn(0f, w - 1f)
            val top = (el.y / 1000f * h).coerceIn(0f, h - 1f)
            val right = ((el.x + el.w) / 1000f * w).coerceIn(left + 1f, w)
            val bottom = ((el.y + el.h) / 1000f * h).coerceIn(top + 1f, h)
            canvas.drawRect(left, top, right, bottom, boxPaint)
            val label = el.id.toString()
            val badgeW = textPaint.measureText(label) + 16f
            val badgeH = textPaint.textSize + 12f
            val badgeRight = (left + badgeW).coerceAtMost(w)
            val badgeBottom = (top + badgeH).coerceAtMost(h)
            canvas.drawRect(left, top, badgeRight, badgeBottom, badgePaint)
            canvas.drawText(label, (left + badgeRight) / 2f, top + badgeH - 8f, textPaint)
        }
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
    suspend fun capture(webView: WebView): String? = captureInternal(webView, elements = null)

    /**
     * 1.41.0 (vc 106) — the same capture, with the SoM numbered
     * boxes drawn on the downscaled frame (the one the model sees).
     * An empty element list is the plain capture. Returns null on
     * ANY failure, like [capture].
     */
    suspend fun captureMarked(webView: WebView, elements: List<SomElement>): String? =
        captureInternal(webView, elements = elements)

    /**
     * 1.65.0 (OPU loop — Set-of-Mark screenshot for NATIVE apps):
     * the same numbered-frame encoding, but from a display-frame
     * [Bitmap] (the helper's ImageReader frame or the
     * Accessibility screenshot of the hidden display) instead of
     * a WebView draw. The caller owns [bitmap] and recycles it
     * after this returns. Returns null on ANY failure (blank
     * frame, too large) — the caller falls back to text-only.
     * Never throws.
     */
    fun captureMarkedForDisplay(bitmap: Bitmap, elements: List<SomElement>): String? {
        return runCatching {
            if (isBlankPixels(samplePixels(bitmap))) return null
            val (dw, dh) = downscaleForVision(bitmap.width, bitmap.height)
            val scaled = if (dw != bitmap.width || dh != bitmap.height) {
                Bitmap.createScaledBitmap(bitmap, dw, dh, true)
            } else {
                bitmap
            }
            try {
                if (elements.isNotEmpty()) markElements(scaled, elements)
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, VISION_JPEG_QUALITY, out)
                val bytes = out.toByteArray()
                if (bytes.isEmpty() || bytes.size > VISION_MAX_BYTES) return null
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        }.getOrNull()
    }

    private suspend fun captureInternal(webView: WebView, elements: List<SomElement>?): String? = withContext(Dispatchers.IO) {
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
                    // The numbers are drawn on the frame the model
                    // sees — never on the full-size bitmap, so the
                    // numbers match the coordinates the model reads.
                    if (!elements.isNullOrEmpty()) markElements(scaled, elements)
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
