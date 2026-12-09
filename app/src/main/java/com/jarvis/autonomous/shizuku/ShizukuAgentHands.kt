package com.jarvis.autonomous.shizuku

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.jarvis.autonomous.shizuku.ShizukuAgentHandsPolicy.Bounds
import com.jarvis.autonomous.shizuku.ShizukuAgentHandsPolicy.ShellUiNode
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 1.41.0-PRO (vc 106) — Shizuku agent hands: the ANDROID driver.
 *
 * The agent's eyes + hands on ANY app without Accessibility, through
 * the Shizuku shell (UID 2000). This is the half that needs Android
 * + the Shizuku API, so it is CI-gated — the local harness tests the
 * pure policy in [ShizukuAgentHandsPolicy] instead.
 *
 * The driver is a thin shell over [ShizukuManager.exec]: every call
 * goes through the bound UserService (serialised by the manager's
 * execMutex, shared with the Files tab + the FGS restart), and every
 * result is parsed/built by the policy. Nothing here decides policy
 * — the gate, the commands, the parser and the geometry all live in
 * the policy file.
 *
 * What runs through the shell:
 * - eyes: `uiautomator dump` — the foreground view hierarchy as XML.
 * - hands: `input tap/swipe/text/keyevent` — real shell input events.
 * - vision: `screencap -p` — a PNG the model sees.
 *
 * Safety (do not weaken):
 * - The gate is [isEnabled]: the user flag (preference, default
 *   OFF, re-read on every use, never cached) AND Shizuku Ready.
 *   A call with the gate closed fails honestly, never silently.
 * - The shell runs as UID 2000 (the Shizuku app's server), NOT as
 *   Jarvis's own UID — `run-as com.jarvis.autonomous` does not
 *   work, and neither does `su`. The screencap path is a shared
 *   /data/local/tmp file the app can read back; it is removed
 *   best-effort after the read.
 * - `actWithVerify` never claims success from a dispatched event
 *   alone: it re-dumps and compares (screen changed, or the
 *   expected text appeared), with 1 retry — the same shape as the
 *   Accessibility path's tapActionWithVerify.
 * - A dump that cannot be parsed (secure window, screen off, empty
 *   output) is an empty hierarchy, never a faked tree.
 *
 * Honest limits (see also the policy file):
 * - `uiautomator dump` cannot see FLAG_SECURE windows and fails
 *   with the screen off.
 * - `input text` cannot type a literal `%s` (it becomes a space).
 * - A screencap is a still per sense round, not video — the same
 *   as BrowserVision today.
 */
object ShizukuAgentHands {

    /** The result of one verified hand action. */
    data class HandsActResult(val ok: Boolean, val detail: String)

    /**
     * True when the hands may be used right now: the user allowed
     * them (preference) AND Shizuku is Ready. Re-checked on every
     * use — the preference is read here, never passed in cached.
     */
    fun isEnabled(userAllowed: Boolean): Boolean {
        val ready = ShizukuManager.state.value is ShizukuManager.ShizukuState.Ready
        return ShizukuAgentHandsPolicy.isEnabled(userAllowed, ready)
    }

    /**
     * One shell call through the bound Shizuku service (never a local
     * ProcessBuilder). `ShizukuManager.exec` returns `Result<String>`
     * — the stdout on success (empty string for `input` commands),
     * a failure on a non-zero exit / bind failure / timeout. Null
     * here means the call failed; the caller decides what that means.
     */
    private suspend fun exec(command: String, timeoutMs: Int): String? {
        return ShizukuManager.exec(command, timeoutMs).getOrNull()
    }

    /**
     * Dump the foreground UI hierarchy. Returns the parsed root node,
     * or null when the dump is unusable (secure window, screen off,
     * empty output, Shizuku not ready). Never throws.
     */
    suspend fun dumpUi(): ShellUiNode? {
        val out = runCatching {
            exec(ShizukuAgentHandsPolicy.dumpCommand(), ShizukuAgentHandsPolicy.DUMP_TIMEOUT_MS)
        }.getOrNull()
        val parsed = out?.let { ShizukuAgentHandsPolicy.parseDumpXml(it) }
        if (parsed != null) return parsed
        // Fallback: the tool's default file path, when stdout was empty.
        val fileOut = runCatching {
            exec(ShizukuAgentHandsPolicy.dumpFileCommand(), ShizukuAgentHandsPolicy.DUMP_TIMEOUT_MS)
        }.getOrNull()
        return fileOut?.let { ShizukuAgentHandsPolicy.parseDumpXml(it) }
    }

    /** The dump as the planner-readable tree, or null when unusable. */
    suspend fun dumpUiTreeText(): String? {
        val root = dumpUi() ?: return null
        return ShizukuAgentHandsPolicy.formatTree(root)
    }

    /** How many nodes the dump holds (0 when unusable). */
    suspend fun dumpUiNodeCount(): Int {
        val root = dumpUi() ?: return 0
        return ShizukuAgentHandsPolicy.flattenNodes(root).size
    }

    /** Tap at raw screen pixels (the same space the Accessibility tap uses). */
    suspend fun tap(x: Int, y: Int): Boolean {
        val out = runCatching {
            exec(ShizukuAgentHandsPolicy.tapCommand(x, y), ShizukuAgentHandsPolicy.ACT_TIMEOUT_MS)
        }.getOrNull()
        // `input tap` prints nothing on success and an error on
        // failure — a null/empty result with no "Error" is success.
        return out != null && !out.contains("Error", ignoreCase = true)
    }

    /** A touch drag from one raw screen point to another. */
    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 300): Boolean {
        val out = runCatching {
            exec(ShizukuAgentHandsPolicy.swipeCommand(x1, y1, x2, y2, durationMs), ShizukuAgentHandsPolicy.ACT_TIMEOUT_MS)
        }.getOrNull()
        return out != null && !out.contains("Error", ignoreCase = true)
    }

    /** Scroll in a direction (UP/DOWN/LEFT/RIGHT) — a swipe across the screen centre. */
    suspend fun scroll(direction: String): Boolean {
        val size = screenSize() ?: return false
        val (w, h) = size
        val f = ShizukuAgentHandsPolicy.scrollSwipeFractions(direction)
        val x1 = (f[0] * w).toInt()
        val y1 = (f[1] * h).toInt()
        val x2 = (f[2] * w).toInt()
        val y2 = (f[3] * h).toInt()
        return swipe(x1, y1, x2, y2)
    }

    /**
     * Type text into the currently focused field. Newlines are typed
     * as Enter key events between lines (`input text` cannot type
     * one). [pressEnter] sends one final Enter (search / submit).
     */
    suspend fun typeText(text: String, pressEnter: Boolean): Boolean {
        for ((i, line) in ShizukuAgentHandsPolicy.typeLines(text).withIndex()) {
            if (i > 0) {
                if (!keyEvent(66)) return false // KEYCODE_ENTER
            }
            if (line.isNotEmpty()) {
                val out = runCatching {
                    exec(ShizukuAgentHandsPolicy.typeCommand(line), ShizukuAgentHandsPolicy.ACT_TIMEOUT_MS)
                }.getOrNull()
                if (out == null || out.contains("Error", ignoreCase = true)) return false
            }
        }
        if (pressEnter) {
            if (!keyEvent(66)) return false
        }
        return true
    }

    /** One key event (BACK=4, HOME=3, RECENTS=187, media keys, …). */
    suspend fun keyEvent(keyCode: Int): Boolean {
        val out = runCatching {
            exec(ShizukuAgentHandsPolicy.keyEventCommand(keyCode), ShizukuAgentHandsPolicy.ACT_TIMEOUT_MS)
        }.getOrNull()
        return out != null && !out.contains("Error", ignoreCase = true)
    }

    /** The screen size in pixels (`wm size`), or null when unreadable. */
    suspend fun screenSize(): Pair<Int, Int>? {
        val out = runCatching {
            exec(ShizukuAgentHandsPolicy.screenSizeCommand(), ShizukuAgentHandsPolicy.ACT_TIMEOUT_MS)
        }.getOrNull() ?: return null
        return ShizukuAgentHandsPolicy.parseWmSize(out)
    }

    /**
     * A screencap as a base64 JPEG (in-memory only — the PNG the
     * shell writes is read + encoded + removed best-effort, never
     * kept, never synced, never in chat, never spoken — the same
     * boundary as BrowserVision). Returns null on ANY failure; the
     * caller falls back to text-only. The frame is downscaled to
     * the vision width before encoding.
     */
    suspend fun screencapBase64(): String? = withContext(Dispatchers.IO) {
        runCatching {
            val path = ShizukuAgentHandsPolicy.SCREENCAP_PATH
            exec(ShizukuAgentHandsPolicy.screencapCommand(path), ShizukuAgentHandsPolicy.ACT_TIMEOUT_MS)
                ?: return@withContext null
            val file = File(path)
            if (!file.exists() || file.length() == 0L) return@withContext null
            try {
                val bytes = file.readBytes()
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
                try {
                    val maxW = 768
                    val scaled = if (bmp.width > maxW) {
                        val scale = maxW.toFloat() / bmp.width
                        Bitmap.createScaledBitmap(bmp, maxW, (bmp.height * scale).toInt().coerceAtLeast(1), true)
                    } else {
                        bmp
                    }
                    try {
                        val out = java.io.ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
                        val jpeg = out.toByteArray()
                        if (jpeg.isEmpty() || jpeg.size > 150 * 1024) return@withContext null
                        Base64.encodeToString(jpeg, Base64.NO_WRAP)
                    } finally {
                        if (scaled !== bmp) scaled.recycle()
                    }
                } finally {
                    bmp.recycle()
                }
            } finally {
                runCatching { file.delete() }
            }
        }.getOrNull()
    }

    /**
     * Run a hand action and VERIFY it: the screen must change (the
     * dump tree hash moves) or the [expectedText] must appear in the
     * new tree. 1 retry, then an honest failure with the reason.
     * The same shape as the Accessibility path's tapActionWithVerify
     * — a dispatched event alone is never success.
     */
    suspend fun actWithVerify(
        label: String,
        expectedText: String?,
        run: suspend () -> Boolean
    ): HandsActResult {
        val preRoot = dumpUi()
            ?: return HandsActResult(
                false,
                "$label -> screen dump nahi mila (Shizuku server check karo, ya screen band hai)"
            )
        val preHash = ShizukuAgentHandsPolicy.formatTree(preRoot).hashCode()
        repeat(2) { attempt ->
            val ok = runCatching { run() }.getOrDefault(false)
            if (!ok) {
                if (attempt == 1) {
                    return HandsActResult(false, "$label -> success=false (2 koshish)")
                }
                delay(300L)
                return@repeat
            }
            delay(300L)
            val postRoot = dumpUi()
            if (postRoot != null) {
                val postTree = ShizukuAgentHandsPolicy.formatTree(postRoot)
                val changed = postTree.hashCode() != preHash
                val found = expectedText.isNullOrBlank() || postTree.contains(expectedText, ignoreCase = true)
                if (changed && found) {
                    return HandsActResult(true, "$label -> success=true (verify: screen badla)")
                }
                if (attempt == 1) {
                    return HandsActResult(
                        false,
                        "$label -> chala par screen nahi badla (2 koshish) — galat jagah tap hua ho sakta hai ya app respond nahi kar raha."
                    )
                }
            } else if (attempt == 1) {
                return HandsActResult(false, "$label -> verify ke liye dump nahi mila (2 koshish)")
            }
            delay(300L)
        }
        return HandsActResult(false, "$label -> success=false")
    }

    /** The bounds of the first node matching [text], for tap-by-text. */
    suspend fun boundsForText(text: String): Bounds? {
        val root = dumpUi() ?: return null
        val nodes = ShizukuAgentHandsPolicy.flattenNodes(root)
        return ShizukuAgentHandsPolicy.findNodeByText(nodes, text)?.bounds
    }
}
