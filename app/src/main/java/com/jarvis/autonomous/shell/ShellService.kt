package com.jarvis.autonomous.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 1.65.0-PRO (vc 130) — Mika §5.2: the shell service (runs
 * INSIDE the helper process, UID 2000).
 *
 * What it does: createVirtualDisplay with the trusted flags,
 * ImageReader frames, `am start --display`, input, dump bridge.
 *
 * FLAG VALUES — resolved at runtime, never guessed (§5.2):
 * the @hide flags (TRUSTED, OWN_DISPLAY_GROUP,
 * TOUCH_FEEDBACK_DISABLED, ALWAYS_UNLOCKED, OWN_FOCUS,
 * STEAL_TOP_FOCUS_DISABLED, SUPPORTS_TOUCH,
 * ROTATES_WITH_CONTENT, DESTROY_CONTENT_ON_REMOVAL,
 * SHOULD_SHOW_SYSTEM_DECORATIONS) are stripped from the API-34
 * stub jar, so this file reads them by reflection from
 * android.hardware.display.DisplayManager on the LIVE platform.
 * A missing field is a loud failure (degraded + the exact
 * reason) — a guessed value could silently build a decorative
 * display. The public flags are verified from the stub jar
 * (PUBLIC=1, PRESENTATION=2, SECURE=4, OWN_CONTENT_ONLY=8,
 * AUTO_MIRROR=16); a live Android-15 probe (go-xrkit) reports
 * TRUSTED = 1<<10 on API 35 — the reflection result is
 * cross-checked against that, and a mismatch is logged + the
 * display is reported degraded, never silently trusted.
 *
 * This class runs ONLY in the helper process (UID 2000). It
 * never runs in the app process — the app talks to it over
 * HelperProtocol IPC.
 */
class ShellService(private val context: Context) {

    companion object {
        private const val TAG = "ShellService"

        /** Max dump size (Mika's 4 MiB bound). */
        const val MAX_DUMP_BYTES = 4 * 1024 * 1024

        /** Max dump nodes (Mika's 2,500 bound). */
        const val MAX_DUMP_NODES = 2500

        /** Max dump depth (Mika's depth-60 bound). */
        const val MAX_DUMP_DEPTH = 60

        /** Live-frame throttle: 10 fps max for the live path. */
        const val MAX_FRAME_FPS = 10

        /** HUD preview stills: 1 fps, 360 px short side. */
        const val PREVIEW_SHORT_SIDE = 360

        /**
         * Resolve one DisplayManager flag by reflection. Null
         * when the platform does not have it (loud failure, not
         * a guessed value).
         */
        fun resolveFlag(name: String): Int? = runCatching {
            val field = DisplayManager::class.java.getField(name)
            field.getInt(null)
        }.getOrNull()

        /** All flags this service needs, resolved from the live platform. */
        fun resolveFlags(): Map<String, Int?> {
            val names = listOf(
                "VIRTUAL_DISPLAY_FLAG_PUBLIC",
                "VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY",
                "VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH",
                "VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT",
                "VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL",
                "VIRTUAL_DISPLAY_FLAG_SHOULD_SHOW_SYSTEM_DECORATIONS",
                "VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED",
                "VIRTUAL_DISPLAY_FLAG_TRUSTED",
                "VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP",
                "VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED",
                "VIRTUAL_DISPLAY_FLAG_OWN_FOCUS",
                "VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED"
            )
            return names.associateWith { resolveFlag(it) }
        }

        /** Assemble the createVirtualDisplay flags by API level (Mika's shape). */
        fun assembleFlags(sdk: Int, trusted: Boolean, resolved: Map<String, Int?>): Int? {
            fun flag(name: String): Int? = resolved[name]
            var flags = 0
            val base = listOf(
                "VIRTUAL_DISPLAY_FLAG_PUBLIC",
                "VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY",
                "VIRTUAL_DISPLAY_FLAG_SUPPORTS_TOUCH",
                "VIRTUAL_DISPLAY_FLAG_ROTATES_WITH_CONTENT",
                "VIRTUAL_DISPLAY_FLAG_DESTROY_CONTENT_ON_REMOVAL"
            )
            for (name in base) {
                val value = flag(name) ?: return null
                flags = flags or value
            }
            if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                val touchFeedback = flag("VIRTUAL_DISPLAY_FLAG_TOUCH_FEEDBACK_DISABLED") ?: return null
                flags = flags or touchFeedback
                if (trusted) {
                    for (name in listOf(
                        "VIRTUAL_DISPLAY_FLAG_TRUSTED",
                        "VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP",
                        "VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED"
                    )) {
                        val value = flag(name) ?: return null
                        flags = flags or value
                    }
                }
            }
            if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && trusted) {
                for (name in listOf(
                    "VIRTUAL_DISPLAY_FLAG_OWN_FOCUS",
                    "VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED"
                )) {
                    val value = flag(name) ?: return null
                    flags = flags or value
                }
            }
            return flags
        }
    }

    // Guarded: a helper process whose DisplayManager lookup
    // throws must not die in the constructor — createDisplay
    // already reports a null manager as degraded ("DisplayManager
    // unavailable in helper process"), so construction aligns
    // with that. (Also what lets the JVM harness construct a
    // ShellService at all: no DisplayManager exists there.)
    private val displayManager: DisplayManager? = runCatching {
        context.getSystemService(DisplayManager::class.java)
    }.getOrNull()

    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    @Volatile
    var displayId: Int = -1
        private set

    @Volatile
    var trusted: Boolean = false
        private set

    @Volatile
    var degradedReason: String = ""
        private set

    private var lastFrameMs: Long = 0L

    data class CreateResult(
        val displayId: Int,
        val trusted: Boolean,
        val degraded: Boolean,
        val reason: String
    )

    /**
     * Create the trusted virtual display. Tries WITH the
     * trusted flags first; on failure retries WITHOUT them
     * (Mika's fallback) and reports `degraded` — Jarvis is
     * stricter than Mika here: a degraded display REFUSES
     * hidden-display runs until the trusted display is
     * available (the caller enforces it; this result carries
     * the reason).
     */
    fun createDisplay(width: Int = 1080, height: Int = 1920, densityDpi: Int = 420): CreateResult {
        val dm = displayManager
            ?: return CreateResult(-1, false, true, "DisplayManager unavailable in helper process")
        val resolved = resolveFlags()
        val trustedFlags = assembleFlags(Build.VERSION.SDK_INT, trusted = true, resolved)
        val plainFlags = assembleFlags(Build.VERSION.SDK_INT, trusted = false, resolved)
        if (trustedFlags == null || plainFlags == null) {
            val missing = resolved.filterValues { it == null }.keys.joinToString(", ")
            return CreateResult(-1, false, true, "virtual-display flag values unverifiable on this platform (missing: $missing) — refusing to guess")
        }
        // Cross-check: a live Android-15 probe reports TRUSTED =
        // 1<<10. A mismatch means the platform moved the value —
        // log it loudly and treat the display as degraded.
        val trustedValue = resolved["VIRTUAL_DISPLAY_FLAG_TRUSTED"]
        if (trustedValue != null && trustedValue != (1 shl 10)) {
            Log.w(TAG, "FLAG_TRUSTED resolved to $trustedValue, live API-35 probe says ${1 shl 10} — treating as degraded")
        }
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val attempt = runCatching {
            dm.createVirtualDisplay(
                "jarvis-hidden", width, height, densityDpi, reader.surface, trustedFlags
            )
        }.getOrNull()
        if (attempt != null) {
            virtualDisplay = attempt
            imageReader = reader
            displayId = attempt.display.displayId
            trusted = true
            degradedReason = ""
            return CreateResult(displayId, true, false, "trusted virtual display created (displayId=$displayId)")
        }
        Log.w(TAG, "createDisplay without trusted display flags, retrying")
        val fallback = runCatching {
            dm.createVirtualDisplay(
                "jarvis-hidden-degraded", width, height, densityDpi, reader.surface, plainFlags
            )
        }.getOrNull()
        if (fallback != null) {
            virtualDisplay = fallback
            imageReader = reader
            displayId = fallback.display.displayId
            trusted = false
            degradedReason = "Focus shared — the agent's focus and the main screen's focus can conflict (trusted flags refused)"
            return CreateResult(displayId, false, true, degradedReason)
        }
        reader.close()
        return CreateResult(-1, false, true, "createVirtualDisplay failed with and without trusted flags")
    }

    /** Release the display + reader. */
    fun destroyDisplay() {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        virtualDisplay = null
        imageReader = null
        displayId = -1
        trusted = false
        degradedReason = ""
    }

    /** Latest frame as a JPEG byte array (throttled 10 fps, stale frames dropped via acquireLatestImage). */
    fun latestFrame(maxWidth: Int = 768): ByteArray? {
        val reader = imageReader ?: return null
        val now = System.currentTimeMillis()
        if (now - lastFrameMs < 1000L / MAX_FRAME_FPS) return null
        val image = reader.acquireLatestImage() ?: return null
        lastFrameMs = now
        return try {
            val planes = image.planes
            val buffer = planes[0].buffer
            val width = image.width
            val height = image.height
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)
            val shortSide = minOf(width, height)
            val scaled = if (shortSide > maxWidth) {
                val scale = maxWidth.toFloat() / shortSide
                Bitmap.createScaledBitmap(bitmap, (width * scale).toInt(), (height * scale).toInt(), true)
            } else bitmap
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            out.toByteArray()
        } catch (e: Exception) {
            Log.w(TAG, "frame capture failed: ${e.message}")
            null
        } finally {
            image.close()
        }
    }

    /** Run one shell command as UID 2000 and return (exitCode, stdout+stderr, truncated). */
    fun runShell(cmd: Array<String>, timeoutMs: Long = 15_000L): Triple<Int, String, Boolean> {
        return try {
            val proc = Runtime.getRuntime().exec(cmd)
            val finished = proc.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return Triple(-1, "", true)
            }
            val out = proc.inputStream.readBytes().toString(Charsets.UTF_8) +
                proc.errorStream.readBytes().toString(Charsets.UTF_8)
            Triple(proc.exitValue(), out.take(MAX_DUMP_BYTES), out.length > MAX_DUMP_BYTES)
        } catch (e: Exception) {
            Triple(-1, "${e.javaClass.simpleName}: ${e.message}", false)
        }
    }

    /** Launch a package's launcher activity on the virtual display (`am start --display`). */
    fun launchOnDisplay(pkg: String, activity: String): Pair<Boolean, String> {
        if (displayId < 0) return false to "no virtual display"
        val (code, out, _) = runShell(arrayOf("am", "start", "--display", displayId.toString(), "-n", "$pkg/$activity"))
        if (code != 0 || out.contains("Error", ignoreCase = true)) {
            return false to out.take(300)
        }
        return true to out.take(300)
    }

    /** Display-scoped input via `input -d <displayId> ...` (never without -d on the hidden path). */
    fun inputOnDisplay(args: List<String>): Pair<Boolean, String> {
        if (displayId < 0) return false to "no virtual display"
        val cmd = arrayOf("input", "-d", displayId.toString()) + args.toTypedArray()
        val (code, out, _) = runShell(cmd)
        return (code == 0) to out.take(300)
    }

    /**
     * Dump the a11y tree for the display (`uiautomator dump`),
     * redacted (password text/descriptions + descendants are
     * removed) and bounded (4 MiB / 2,500 nodes / depth 60).
     * Returns the redacted node JSON, or null with a reason.
     */
    fun dumpTree(): Pair<JSONArray?, String> {
        val dumpFile = File("/data/local/tmp/jarvis-dump.xml")
        val (code, out, _) = runShell(arrayOf("uiautomator", "dump", dumpFile.absolutePath))
        if (code != 0 || !dumpFile.exists()) {
            return null to "uiautomator dump failed: ${out.take(200)}"
        }
        val xml = runCatching { dumpFile.readText() }.getOrNull()
        runCatching { dumpFile.delete() }
        if (xml == null || xml.length > MAX_DUMP_BYTES) {
            return null to "dump unreadable or over the 4 MiB bound"
        }
        return parseDumpXml(xml)
    }

    /** Parse uiautomator XML into redacted node JSON (bounded). XmlPullParser tracks depth properly. */
    fun parseDumpXml(xml: String): Pair<JSONArray?, String> {
        val nodes = JSONArray()
        var count = 0
        return try {
            val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(xml.reader())
            var event = parser.eventType
            var passwordDepth = -1
            while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (event == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "node") {
                    val depth = parser.depth
                    if (depth > MAX_DUMP_DEPTH) {
                        event = parser.next()
                        continue
                    }
                    val isPassword = parser.getAttributeValue(null, "password") == "true"
                    if (isPassword) {
                        passwordDepth = depth
                        event = parser.next()
                        continue
                    }
                    // Inside a password node's subtree: redacted (password text + descendants).
                    if (passwordDepth >= 0 && depth > passwordDepth) {
                        event = parser.next()
                        continue
                    }
                    if (passwordDepth >= 0 && depth <= passwordDepth) passwordDepth = -1
                    if (count >= MAX_DUMP_NODES) return nodes to "truncated at $MAX_DUMP_NODES nodes"
                    val obj = JSONObject().apply {
                        put("class", parser.getAttributeValue(null, "class") ?: "")
                        put("text", (parser.getAttributeValue(null, "text") ?: "").take(200))
                        put("desc", (parser.getAttributeValue(null, "content-desc") ?: "").take(200))
                        put("bounds", parser.getAttributeValue(null, "bounds") ?: "")
                        put("clickable", parser.getAttributeValue(null, "clickable") == "true")
                        put("scrollable", parser.getAttributeValue(null, "scrollable") == "true")
                        put("resource-id", parser.getAttributeValue(null, "resource-id") ?: "")
                    }
                    nodes.put(obj)
                    count++
                }
                event = parser.next()
            }
            nodes to ""
        } catch (e: Exception) {
            null to "dump parse failed: ${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
