package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.65.0-PRO (vc 130) — Mika §20: Screen Map for NATIVE apps.
 *
 * The web Screen Map (BrowserScreenMap) is per-site+screen-kind
 * with stable CSS selectors. This is the native port, same
 * shape: per-app graph — nodes are structural pages
 * (identified by skeleton anchors), edges are tap-navigation.
 * For native apps the anchor is the a11y skeleton: package +
 * window title + the set of stable resource-ids/texts, NOT
 * pixels.
 *
 * - Nodes keyed by skeleton hash; edges = the action that
 *   moved between screens.
 * - Grown at run end from the run record (replay must be
 *   deterministic — same record, same bytes).
 * - Stored per package under the JarvisStore (see
 *   AppScreenMapStore); injected once per app per run.
 * - ScreenRecognizer is pure (no model call) and on a mismatch
 *   reports the landed screen.
 *
 * The web BrowserScreenMap is untouched.
 *
 * Pure Kotlin — no Android imports.
 */
object AppScreenMap {

    /** Max elements per screen map (same cap as the web map). */
    const val MAX_ELEMENTS = 60

    /** Max entries persisted per package (LRU eviction past this). */
    const val MAX_ENTRIES = 30

    /** Elements shown to the model per sense round. */
    const val CONTEXT_MAX_ELEMENTS = 15

    /** Min element overlap (Jaccard) for a stored map to count as a reuse. */
    const val REUSE_MIN_OVERLAP = 0.5

    /** Min shared elements for a reuse (a 1-element "map" proves nothing). */
    const val REUSE_MIN_SHARED = 3

    /** Max label chars stored per element (labels are text, never values). */
    const val MAX_LABEL = 60

    /** Max anchor chars stored per element. */
    const val MAX_ANCHOR = 200

    /** One mapped element: stable a11y anchor + role + label + 0-1000 rect. */
    data class AppElement(
        /** Stable anchor: resource-id first, else class + label path (never pixels, never values). */
        val anchor: String,
        val role: String,
        val label: String,
        val x: Int,
        val y: Int,
        val x2: Int,
        val y2: Int,
        val somNumber: Int? = null
    )

    /** One screen's map: which app + kind it is, what it holds, how often it was reused. */
    data class AppScreenEntry(
        val pkg: String,
        val windowTitle: String,
        val screenKind: String,
        /** The skeleton hash this entry was keyed on. */
        val skeletonHash: String,
        val elements: List<AppElement>,
        val updatedAtMs: Long = System.currentTimeMillis(),
        val useCount: Int = 0
    )

    /** The whole persisted map: entries keyed by [keyFor]. */
    data class AppMap(val entries: Map<String, AppScreenEntry> = emptyMap())

    /** One navigation edge: from screen -> action -> to screen. */
    data class ScreenEdge(
        val fromSkeleton: String,
        val action: String,
        val toSkeleton: String
    )

    /** Store key for one screen: package + kind (one entry per kind per package). */
    fun keyFor(pkg: String, screenKind: String): String = "$pkg|$screenKind"

    /** The skeleton hash for a screen: package + title + sorted stable anchors (digits ignored). */
    fun skeletonHash(pkg: String, windowTitle: String, anchors: List<String>): String {
        val clean = anchors.map { it.filterNot { c -> c.isDigit() }.trim() }
            .filter { it.isNotBlank() }.sorted().joinToString("|")
        return "$pkg|$windowTitle|$clean".hashCode().toString(16)
    }

    /**
     * What kind of screen this is, from the live elements —
     * cheapest signal first (payment words, then forms/inputs,
     * then settings, then lists, then content).
     */
    fun screenKindFor(windowTitle: String, labels: List<String>): String {
        val hay = (windowTitle + " " + labels.take(20).joinToString(" ")).lowercase()
        if ((hay.contains("checkout") || hay.contains("payment") || hay.contains("pay now") ||
                hay.contains("place order") || hay.contains("buy now")) &&
            (hay.contains("pay") || hay.contains("checkout"))
        ) return "checkout"
        if (labels.any { it.contains("password", ignoreCase = true) || it.contains("otp", ignoreCase = true) }) {
            return "login"
        }
        if (hay.contains("settings") || hay.contains("account") || hay.contains("profile")) return "settings"
        if (labels.size >= 10) return "list"
        return "unknown"
    }

    /**
     * The reuse decision: the stored entry for this package +
     * kind, when the live elements overlap it enough to be the
     * same screen. A changed screen re-maps. Null = no reuse.
     */
    fun matchEntry(
        map: AppMap,
        pkg: String,
        screenKind: String,
        liveElements: List<AppElement>
    ): AppScreenEntry? {
        if (pkg.isBlank() || liveElements.isEmpty()) return null
        val entry = map.entries[keyFor(pkg, screenKind)] ?: return null
        if (entry.elements.isEmpty()) return null
        val liveKeys = liveElements.map { "${it.role}|${it.label}" }.toSet()
        val storedKeys = entry.elements.map { "${it.role}|${it.label}" }.toSet()
        val shared = liveKeys.intersect(storedKeys).size
        if (shared < REUSE_MIN_SHARED) return null
        val union = liveKeys.union(storedKeys).size.coerceAtLeast(1)
        if (shared.toDouble() / union < REUSE_MIN_OVERLAP) return null
        return entry
    }

    /**
     * ScreenRecognizer (pure, never calls the model): given the
     * live skeleton hash + the map, name the screen the agent
     * landed on. Returns the matched entry, or null + the
     * landed-screen line (the model is told which screen it
     * landed on instead of guessing).
     */
    fun recognize(map: AppMap, pkg: String, liveSkeletonHash: String, liveElements: List<AppElement>): Pair<AppScreenEntry?, String> {
        val entry = map.entries.values.firstOrNull { it.pkg == pkg && it.skeletonHash == liveSkeletonHash }
        if (entry != null) return entry to "Recognised screen: ${entry.screenKind} (${entry.windowTitle}) — map reuse, ${entry.useCount + 1} visits."
        val kind = screenKindFor("", liveElements.map { it.label })
        return null to "New screen in $pkg (kind=$kind, ${liveElements.size} elements) — no map yet, mapping as I go."
    }

    /** Compact map text for the LLM prompt: numbered elements with anchors + labels. */
    fun toContextText(entry: AppScreenEntry): String {
        val sb = StringBuilder()
        sb.appendLine(
            "App Screen Map (pehle dekha hua ${entry.screenKind} screen ${entry.pkg} mein, ${entry.useCount} baar use hua): " +
                "anchors seedhe tap/type match me use karo."
        )
        entry.elements.take(CONTEXT_MAX_ELEMENTS).forEachIndexed { i, el ->
            sb.appendLine("${i + 1}. [${el.role}] \"${el.label}\" — ${el.anchor}")
        }
        if (entry.elements.size > CONTEXT_MAX_ELEMENTS) {
            sb.appendLine("... aur ${entry.elements.size - CONTEXT_MAX_ELEMENTS} elements.")
        }
        return sb.toString()
    }

    /**
     * Grow the map at run end from the run record: one entry per
     * visited screen (replay is deterministic — the same record
     * produces the same bytes: entries are sorted by key before
     * encoding, and useCount only grows on a real reuse).
     */
    fun grow(
        map: AppMap,
        pkg: String,
        windowTitle: String,
        screenKind: String,
        skeletonHash: String,
        elements: List<AppElement>,
        nowMs: Long = System.currentTimeMillis()
    ): AppMap {
        val key = keyFor(pkg, screenKind)
        val existing = map.entries[key]
        val entry = AppScreenEntry(
            pkg = pkg,
            windowTitle = windowTitle,
            screenKind = screenKind,
            skeletonHash = skeletonHash,
            elements = elements.take(MAX_ELEMENTS),
            updatedAtMs = nowMs,
            useCount = (existing?.useCount ?: 0) + 1
        )
        val next = LinkedHashMap(map.entries)
        next[key] = entry
        while (next.size > MAX_ENTRIES) {
            val oldest = next.entries.minByOrNull { it.value.updatedAtMs }?.key ?: break
            next.remove(oldest)
        }
        return AppMap(next)
    }
}

/**
 * Pure persistence for [AppScreenMap.AppMap]: one JSON object
 * per package (the engine owns the JarvisStore read/write;
 * this object only encodes, decodes, and upserts).
 */
object AppScreenMapStore {

    /** Encode a map to its Store JSON ("" when empty). */
    fun toJson(map: AppScreenMap.AppMap): String {
        if (map.entries.isEmpty()) return ""
        return JSONObject().apply {
            put("entries", JSONArray().apply {
                for ((_, e) in map.entries.toSortedMap()) {
                    put(JSONObject().apply {
                        put("pkg", e.pkg)
                        put("title", e.windowTitle)
                        put("kind", e.screenKind)
                        put("skel", e.skeletonHash)
                        put("updated", e.updatedAtMs)
                        put("uses", e.useCount)
                        put("els", JSONArray().apply {
                            for (el in e.elements) {
                                put(JSONObject().apply {
                                    put("a", el.anchor)
                                    put("r", el.role)
                                    put("l", el.label)
                                    put("x", el.x)
                                    put("y", el.y)
                                    put("x2", el.x2)
                                    put("y2", el.y2)
                                    el.somNumber?.let { put("n", it) }
                                })
                            }
                        })
                    })
                }
            })
        }.toString()
    }

    /** Decode Store JSON back to a map (empty map on blank/malformed — never throws). */
    fun fromJson(json: String?): AppScreenMap.AppMap {
        if (json.isNullOrBlank()) return AppScreenMap.AppMap()
        return runCatching {
            val root = JSONObject(json)
            val arr = root.optJSONArray("entries") ?: return AppScreenMap.AppMap()
            val entries = LinkedHashMap<String, AppScreenMap.AppScreenEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val pkg = o.optString("pkg", "")
                val kind = o.optString("kind", "")
                if (pkg.isBlank() || kind.isBlank()) continue
                val els = ArrayList<AppScreenMap.AppElement>()
                val elsArr = o.optJSONArray("els")
                if (elsArr != null) {
                    for (j in 0 until elsArr.length().coerceAtMost(AppScreenMap.MAX_ELEMENTS)) {
                        val e = elsArr.optJSONObject(j) ?: continue
                        val anchor = e.optString("a", "").take(AppScreenMap.MAX_ANCHOR)
                        val label = e.optString("l", "").take(AppScreenMap.MAX_LABEL)
                        if (anchor.isBlank() || label.isBlank()) continue
                        val x = e.optInt("x", -1)
                        val y = e.optInt("y", -1)
                        val x2 = e.optInt("x2", -1)
                        val y2 = e.optInt("y2", -1)
                        if (x !in 0..1000 || y !in 0..1000 || x2 !in 0..1000 || y2 !in 0..1000) continue
                        if (x2 < x || y2 < y) continue
                        els.add(
                            AppScreenMap.AppElement(
                                anchor = anchor,
                                role = e.optString("r", "").take(40),
                                label = label,
                                x = x, y = y, x2 = x2, y2 = y2,
                                somNumber = if (e.has("n")) e.optInt("n") else null
                            )
                        )
                    }
                }
                val entry = AppScreenMap.AppScreenEntry(
                    pkg = pkg,
                    windowTitle = o.optString("title", ""),
                    screenKind = kind,
                    skeletonHash = o.optString("skel", ""),
                    elements = els,
                    updatedAtMs = o.optLong("updated", 0L),
                    useCount = o.optInt("uses", 0)
                )
                entries[AppScreenMap.keyFor(pkg, kind)] = entry
            }
            AppScreenMap.AppMap(entries)
        }.getOrDefault(AppScreenMap.AppMap())
    }
}
