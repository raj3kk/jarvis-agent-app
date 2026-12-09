package com.jarvis.autonomous.shizuku

/**
 * 1.41.0-PRO (vc 106) — Shizuku agent hands: the PURE half.
 *
 * The agent's eyes + hands on ANY app without Accessibility, through
 * the Shizuku shell (UID 2000). Everything in this file is pure
 * Kotlin — no Android, no Shizuku API — so it compiles and runs in
 * the local harness (kotlinc + JUnit) as well as in CI.
 *
 * The Android half is [ShizukuAgentHands]: it calls
 * `ShizukuManager.exec` with the commands built here, then parses
 * the output with the parser here.
 *
 * What the hands are:
 * - eyes: `uiautomator dump` — the full foreground view hierarchy as
 *   XML (text, resource-id, class, bounds, clickable/enabled flags).
 * - hands: `input tap/swipe/text/keyevent` — real shell input events.
 * - vision: `screencap -p` — a PNG the model sees.
 *
 * What the hands are NOT:
 * - Not a replacement for Accessibility or for the in-app browser
 *   (BRW-1). They are the FALLBACK: browser JS first, Shizuku
 *   second, honest failure third. The Accessibility path is
 *   preferred when it is on.
 * - Not a way around the safety lines. SL-1..SL-12 stand: the
 *   planner's confirm gates still own money/delete/send, and the
 *   1.4.4 startup guard (HOME/BACK blocked until a user command
 *   arrived after launch + UI stable) applies to the Shizuku
 *   NAVIGATE path too — the shell must not bypass a guard the
 *   Accessibility path respects.
 *
 * Honest limits (do not hide these):
 * - `uiautomator dump` cannot see FLAG_SECURE windows (banking apps,
 *   password screens) and fails with the screen off — parsed as an
 *   empty hierarchy, never faked.
 * - `input text` cannot type a literal `%s` — the `input` command
 *   turns it into a space. Documented here, not hidden.
 * - The shell runs as UID 2000 (the Shizuku app's server), NOT as
 *   Jarvis's own UID — `run-as com.jarvis.autonomous` does not work,
 *   and neither does `su`.
 */
object ShizukuAgentHandsPolicy {

    // -- limits ---------------------------------------------------------
    /** Max nodes kept from a dump (the planner reads a capped tree). */
    const val MAX_DUMP_NODES = 300
    /** Max characters of the formatted tree handed to the planner. */
    const val MAX_TREE_CHARS = 8000
    /** Max characters of a node label kept in the tree. */
    const val MAX_LABEL_CHARS = 60
    /** Where the shell writes the screencap (app reads it back). */
    const val SCREENCAP_PATH = "/data/local/tmp/jarvis-cap.png"
    /** Shell call budgets (the exec layer applies its own timeout too). Int — ShizukuManager.exec takes an Int timeout. */
    const val DUMP_TIMEOUT_MS = 20_000
    const val ACT_TIMEOUT_MS = 15_000

    // -- command builders (pure) ---------------------------------------
    /** The dump goes to stdout — no file round-trip, no stale file. */
    fun dumpCommand(): String = "uiautomator dump /dev/stdout"
    /** Fallback when stdout is empty: the file the tool writes by default. */
    fun dumpFileCommand(): String = "uiautomator dump /sdcard/window_dump.xml && cat /sdcard/window_dump.xml"

    fun tapCommand(x: Int, y: Int): String = "input tap $x $y"

    fun swipeCommand(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 300): String =
        "input swipe $x1 $y1 $x2 $y2 $durationMs"

    /**
     * `input text` turns `%s` into a space; the arg is single-quoted
     * for the shell, so `$`, backticks, `;`, `|` etc. are literal.
     * A literal `%s` in the user's text still becomes a space — the
     * `input` command's own encoding, no escape exists for it.
     */
    fun typeCommand(text: String): String = "input text ${escapeInputText(text)}"

    /** The raw arg for `input text` (spaces → `%s`, shell-quoted). */
    fun escapeInputText(text: String): String {
        val encoded = text.replace(" ", "%s")
        return "'" + encoded.replace("'", "'\\''") + "'"
    }

    /** Split typed text into lines — `input text` cannot type a newline. */
    fun typeLines(text: String): List<String> = text.split("\n")

    fun keyEventCommand(keyCode: Int): String = "input keyevent $keyCode"
    fun screencapCommand(path: String = SCREENCAP_PATH): String = "screencap -p $path"
    fun removeFileCommand(path: String): String = "rm -f $path"
    fun screenSizeCommand(): String = "wm size"

    // -- nav / media keyevents ------------------------------------------
    /**
     * NAVIGATE target → `input keyevent` code. Only BACK/HOME/RECENTS
     * have a shell key. NOTIFICATIONS / QUICK_SETTINGS / LOCK_SCREEN /
     * SCREENSHOT have none and return null — the caller fails honestly
     * instead of pressing the wrong key.
     */
    fun navKeyEvent(navTarget: String): Int? = when (navTarget.trim().uppercase()) {
        "BACK" -> 4        // KEYCODE_BACK
        "HOME" -> 3        // KEYCODE_HOME
        "RECENTS" -> 187   // KEYCODE_APP_SWITCH
        else -> null
    }

    /**
     * MEDIA_CONTROL command → `input keyevent` code. Mirrors
     * `JarvisAccessibilityService.controlMediaPlayback` exactly, so
     * the fallback means the same thing as the Accessibility path.
     */
    fun mediaKeyEvent(command: String): Int = when (command.trim().uppercase()) {
        "NEXT" -> 87              // KEYCODE_MEDIA_NEXT
        "PREVIOUS", "PREV" -> 88 // KEYCODE_MEDIA_PREVIOUS
        "PAUSE" -> 127            // KEYCODE_MEDIA_PAUSE
        "PLAY" -> 126             // KEYCODE_MEDIA_PLAY
        else -> 85                // KEYCODE_MEDIA_PLAY_PAUSE
    }

    /** Scroll direction → swipe start/end as fractions of (width, height). */
    fun scrollSwipeFractions(direction: String): Array<Float> = when (direction.trim().uppercase()) {
        "UP" -> arrayOf(0.5f, 0.7f, 0.5f, 0.3f)    // swipe up → content scrolls up
        "DOWN" -> arrayOf(0.5f, 0.3f, 0.5f, 0.7f)  // swipe down → content scrolls down
        "LEFT" -> arrayOf(0.7f, 0.5f, 0.3f, 0.5f)
        "RIGHT" -> arrayOf(0.3f, 0.5f, 0.7f, 0.5f)
        else -> arrayOf(0.5f, 0.7f, 0.5f, 0.3f)
    }

    /** `wm size` prints `Physical size: 1080x2400` — parse it. */
    fun parseWmSize(out: String): Pair<Int, Int>? {
        val m = Regex("""Physical size:\s*(\d+)x(\d+)""").find(out) ?: return null
        val w = m.groupValues[1].toIntOrNull() ?: return null
        val h = m.groupValues[2].toIntOrNull() ?: return null
        return if (w > 0 && h > 0) w to h else null
    }

    // -- gate ------------------------------------------------------------
    /**
     * The gate. Two legs, both required, both re-checked on every use:
     * (1) the user allowed Shizuku hands (preference, default OFF,
     * "Allow all time" model — enabled once, never re-asked for the
     * same capability), (2) Shizuku is Ready (app installed, server
     * running, Jarvis authorized). Nothing is cached.
     */
    fun isEnabled(userAllowed: Boolean, shizukuReady: Boolean): Boolean =
        userAllowed && shizukuReady

    // -- uiautomator XML --------------------------------------------------
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
        override fun toString(): String = "[$left,$top][$right,$bottom]"
    }

    data class ShellUiNode(
        val index: Int,
        val text: String,
        val resourceId: String,
        val className: String,
        val packageName: String,
        val contentDesc: String,
        val clickable: Boolean,
        val enabled: Boolean,
        val scrollable: Boolean,
        val focused: Boolean,
        val bounds: Bounds,
        val children: List<ShellUiNode>
    ) {
        /** The label the planner reads: text, else content-desc, else id. */
        val label: String
            get() = when {
                text.isNotBlank() -> text
                contentDesc.isNotBlank() -> contentDesc
                resourceId.isNotBlank() -> resourceId.substringAfterLast('/')
                else -> className.substringAfterLast('.')
            }
    }

    /** `[0,100][1080,200]` → Bounds, or null when malformed. */
    fun parseBounds(raw: String): Bounds? {
        val m = Regex("""\[(\d+),(\d+)\]\[(\d+),(\d+)\]""").find(raw.trim()) ?: return null
        val nums = m.groupValues.drop(1).map { it.toIntOrNull() ?: return null }
        return Bounds(nums[0], nums[1], nums[2], nums[3])
    }

    /** True when the dump output is a usable hierarchy (not an error page). */
    fun isDumpUsable(xml: String): Boolean =
        xml.contains("<hierarchy") && xml.contains("<node")

    /**
     * Hand-rolled uiautomator XML parser. No javax.xml — the same code
     * must run on the JVM harness and on Android. The dump format is
     * one `<hierarchy>` root with nested `<node .../>` elements; a
     * node is self-closing or wraps its children in `<node>...</node>`.
     * Returns the root node, or null when the XML is unusable (empty
     * dump, error text, secure window, screen off).
     */
    fun parseDumpXml(xml: String): ShellUiNode? {
        if (!isDumpUsable(xml)) return null
        val parser = DumpParser(xml)
        return try {
            parser.parseRoot()
        } catch (e: Exception) {
            null
        }
    }

    /** Depth-first flatten of the tree (root first). Capped. */
    fun flattenNodes(root: ShellUiNode): List<ShellUiNode> {
        val out = ArrayList<ShellUiNode>(MAX_DUMP_NODES)
        fun walk(node: ShellUiNode) {
            if (out.size >= MAX_DUMP_NODES) return
            out.add(node)
            for (child in node.children) walk(child)
        }
        walk(root)
        return out
    }

    /** The planner-readable tree: indented, one line per node, capped. */
    fun formatTree(root: ShellUiNode, maxChars: Int = MAX_TREE_CHARS): String {
        val nodes = flattenNodes(root)
        val sb = StringBuilder()
        sb.appendLine("Screen (Shizuku dump — ${nodes.size} nodes):")
        for (node in nodes) {
            val depth = nodeDepth(root, node)
            val indent = "  ".repeat(depth.coerceAtMost(6))
            val label = node.label.replace("\n", " ").take(MAX_LABEL_CHARS)
            val cls = node.className.substringAfterLast('.')
            val marks = buildString {
                if (node.clickable) append(" [clickable]")
                if (node.scrollable) append(" [scrollable]")
                if (!node.enabled) append(" [disabled]")
            }
            sb.append(indent).append("- ").append(cls)
                .append(" \"").append(label).append("\"")
                .append(" (").append(node.bounds.centerX).append(",")
                .append(node.bounds.centerY).append(")")
                .append(marks).appendLine()
            if (sb.length > maxChars) break
        }
        return sb.toString().take(maxChars)
    }

    /** Depth of [target] in the tree (root = 0). Used by formatTree. */
    private fun nodeDepth(root: ShellUiNode, target: ShellUiNode): Int {
        fun walk(node: ShellUiNode, depth: Int): Int? {
            if (node === target) return depth
            for (child in node.children) {
                val found = walk(child, depth + 1)
                if (found != null) return found
            }
            return null
        }
        return walk(root, 0) ?: 0
    }

    /** First node whose text or content-desc contains [text] (case-insensitive). */
    fun findNodeByText(nodes: List<ShellUiNode>, text: String): ShellUiNode? {
        val needle = text.trim().lowercase()
        if (needle.isEmpty()) return null
        return nodes.firstOrNull {
            it.text.lowercase().contains(needle) || it.contentDesc.lowercase().contains(needle)
        }
    }

    /** Smallest clickable node containing the point (or null). */
    fun findClickableAt(nodes: List<ShellUiNode>, x: Int, y: Int): ShellUiNode? =
        nodes.filter { it.clickable && it.enabled && it.bounds.contains(x, y) }
            .minByOrNull { it.bounds.width * it.bounds.height }

    // -- the XML scanner ---------------------------------------------------
    private class DumpParser(private val xml: String) {
        private var pos = 0

        fun parseRoot(): ShellUiNode? {
            // Skip the XML declaration and find <hierarchy ...>.
            val hier = xml.indexOf("<hierarchy")
            if (hier < 0) return null
            pos = xml.indexOf('>', hier) + 1
            // The first <node> under the hierarchy is the root.
            return parseNode()
        }

        /** Parse one <node ...> (self-closing or with children). */
        private fun parseNode(): ShellUiNode? {
            val start = xml.indexOf("<node", pos)
            if (start < 0) return null
            val tagEnd = xml.indexOf('>', start)
            if (tagEnd < 0) return null
            val tag = xml.substring(start, tagEnd + 1)
            val selfClosing = tag.endsWith("/>")
            val attrs = parseAttrs(tag)
            val node = ShellUiNode(
                index = attrs["index"]?.toIntOrNull() ?: 0,
                text = unescape(attrs["text"].orEmpty()),
                resourceId = attrs["resource-id"].orEmpty(),
                className = attrs["class"].orEmpty(),
                packageName = attrs["package"].orEmpty(),
                contentDesc = unescape(attrs["content-desc"].orEmpty()),
                clickable = attrs["clickable"] == "true",
                enabled = attrs["enabled"] != "false",
                scrollable = attrs["scrollable"] == "true",
                focused = attrs["focused"] == "true",
                bounds = parseBounds(attrs["bounds"].orEmpty()) ?: Bounds(0, 0, 0, 0),
                children = emptyList()
            )
            pos = tagEnd + 1
            if (selfClosing) return node
            val children = ArrayList<ShellUiNode>()
            while (true) {
                val nextOpen = xml.indexOf("<node", pos)
                val nextClose = xml.indexOf("</node>", pos)
                val nextHierClose = xml.indexOf("</hierarchy>", pos)
                val next = listOfNotNull(
                    nextOpen.takeIf { it >= 0 },
                    nextClose.takeIf { it >= 0 },
                    nextHierClose.takeIf { it >= 0 }
                ).minOrNull() ?: break
                when (next) {
                    nextOpen -> {
                        val child = parseNode() ?: break
                        children.add(child)
                    }
                    nextClose -> {
                        pos = nextClose + "</node>".length
                        break
                    }
                    else -> {
                        pos = nextHierClose + "</hierarchy>".length
                        break
                    }
                }
            }
            return node.copy(children = children)
        }

        private fun parseAttrs(tag: String): Map<String, String> {
            val out = HashMap<String, String>()
            val re = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")
            for (m in re.findAll(tag)) out[m.groupValues[1]] = m.groupValues[2]
            return out
        }

        private fun unescape(s: String): String = s
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
    }
}
