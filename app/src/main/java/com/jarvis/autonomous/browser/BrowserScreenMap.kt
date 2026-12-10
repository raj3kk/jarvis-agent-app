package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (a): the Screen Map.
 *
 * Mika's Screen Map, Jarvis-shaped: every screen the agent visits
 * gets a structured element map (id, type, label, bounds, action,
 * state) — the screen's pattern, persisted per site + screen kind.
 * The next visit reuses the map (fast, no re-derivation); a changed
 * screen re-maps. The map is the memory of "how this UI works".
 *
 * Shape (matches the 1.41.0 P0 SoM element contract, so the rebase
 * onto P0 only ADDS the SoM number to each element — see
 * [ScreenMapElement.somNumber], nullable until P0 lands):
 * - elements are actionable DOM nodes (links, buttons, inputs,
 *   selects, textareas, role=button/link) with a STABLE CSS
 *   selector (id-first, else a short tag/nth-of-type path), a role,
 *   a label, and a viewport rect normalised 0-1000 (the same
 *   coordinate space the model already uses for tap_xy).
 * - the map NEVER stores field values ([SCREEN_MAP_JS] never reads
 *   `input.value` — the same privacy boundary as
 *   BrowserPageInventory.PAGE_INVENTORY_JS); labels are text only.
 *
 * Matching ([matchEntry]): same site + same screen kind + element
 * overlap (Jaccard over role|label) >= [REUSE_MIN_OVERLAP]. A
 * re-mapped screen replaces its entry; entries are LRU-capped
 * ([MAX_ENTRIES]) so the Store section stays small.
 *
 * Persistence: [BrowserScreenMapStore] is pure JSON (org.json) over
 * one JarvisStore section (SEC_BROWSER_SCREEN_MAP). The engine
 * reads it in the sense round and writes it back after a
 * successful step; every write is best-effort (a Store failure
 * never fails a browser task).
 *
 * The model sees the map as [toContextText] — numbered elements
 * with selectors, so it can use `type` with a real selector and
 * `fill_form` with a real label instead of guessing either.
 */
object BrowserScreenMap {

    /** Max elements per screen map (same cap as P0's SoM inventory). */
    const val MAX_ELEMENTS = 60

    /** Max entries persisted (LRU eviction past this). */
    const val MAX_ENTRIES = 30

    /** Elements shown to the model per sense round. */
    const val CONTEXT_MAX_ELEMENTS = 15

    /** Min element overlap (Jaccard) for a stored map to count as a reuse. */
    const val REUSE_MIN_OVERLAP = 0.5

    /** Min shared elements for a reuse (a 1-element "map" proves nothing). */
    const val REUSE_MIN_SHARED = 3

    /** Max label chars stored per element (labels are text, never values). */
    const val MAX_LABEL = 60

    /** Max selector chars stored per element. */
    const val MAX_SELECTOR = 200

    /**
     * One JS eval returns the screen's actionable elements as JSON:
     * [{s: selector, r: role, l: label, x, y, x2, y2}] with coords
     * normalised 0-1000 over the CURRENT viewport. Only visible
     * elements (non-empty rect inside the viewport) are collected.
     * NEVER reads `input.value` (or any `.value`) — field values
     * are never collected, only names/labels/placeholders.
     */
    const val SCREEN_MAP_JS = """(function(){try{
var d=document;var vw=window.innerWidth||1080;var vh=window.innerHeight||1920;
function txt(el){return (el.innerText||el.textContent||'').replace(/\s+/g,' ').trim();}
function sel(el){if(el.id)return '#'+el.id;var p=[];var n=el;while(n&&n!==d.body&&p.length<3){var t=n.tagName.toLowerCase();var sib=n.parentNode?n.parentNode.children:null;if(sib){var c=0;for(var i=0;i<sib.length;i++){if(sib[i].tagName===n.tagName){c++;if(sib[i]===n)break;}}if(c>1)t+=':nth-of-type('+c+')';}p.unshift(t);n=n.parentNode;}return p.join(' > ');}
function role(el){var t=(el.tagName||'').toLowerCase();if(t==='a')return 'link';if(t==='button')return 'button';if(t==='input'){var ty=(el.type||'text').toLowerCase();if(ty==='submit'||ty==='button')return 'button';return 'input:'+ty;}if(t==='select')return 'select';if(t==='textarea')return 'textarea';return el.getAttribute('role')||'button';}
var out=[];var els=d.querySelectorAll('a[href],button,input,select,textarea,[role=button],[role=link]');
for(var i=0;i<els.length&&out.length<60;i++){var el=els[i];var r=el.getBoundingClientRect();if(r.width<=0||r.height<=0)continue;if(r.right<0||r.bottom<0||r.left>vw||r.top>vh)continue;var lab=txt(el).slice(0,60)||el.getAttribute('aria-label')||el.placeholder||el.name||el.id||'';if(!lab)continue;out.push({s:sel(el).slice(0,200),r:role(el),l:lab,x:Math.round(r.left/vw*1000),y:Math.round(r.top/vh*1000),x2:Math.round(r.right/vw*1000),y2:Math.round(r.bottom/vh*1000)});}
return JSON.stringify(out);
}catch(e){return null;}})()"""

    /** One mapped element. [somNumber] is the P0 SoM number — null until P0 lands (rebase fills it). */
    data class ScreenMapElement(
        val selector: String,
        val role: String,
        val label: String,
        val x: Int,
        val y: Int,
        val x2: Int,
        val y2: Int,
        val somNumber: Int? = null
    )

    /** One screen's map: which site + kind it is, what it holds, how often it was reused. */
    data class ScreenMapEntry(
        val site: String,
        val url: String,
        val title: String,
        val screenKind: String,
        val elements: List<ScreenMapElement>,
        val updatedAtMs: Long = System.currentTimeMillis(),
        val useCount: Int = 0
    )

    /** The whole persisted map: entries keyed by [keyFor]. */
    data class ScreenMap(val entries: Map<String, ScreenMapEntry> = emptyMap())

    /** Store key for one screen: site + kind (one entry per kind per site). */
    fun keyFor(site: String, screenKind: String): String = "$site|$screenKind"

    /** Host of a URL ("" when unparseable — never throws). */
    fun siteOf(url: String): String = runCatching {
        val noScheme = url.substringAfter("://", url)
        val host = noScheme.substringBefore("/").substringBefore("?").substringBefore(":")
            .trim().lowercase()
        if (host.isBlank() || host.any { it.isWhitespace() }) "" else host
    }.getOrDefault("")

    /**
     * What kind of screen this is, from the page inventory —
     * cheapest signal first (search results, then payment words,
     * then forms, then settings, then lists, then articles).
     * The kind is the reuse key: a login form and a search page on
     * the same site are DIFFERENT screens and must not share a map.
     */
    fun screenKindFor(inventory: PageInventory): String {
        val searchCount = runCatching { JSONArray(inventory.searchResultsJson).length() }.getOrNull() ?: 0
        if (searchCount > 0) return "search"
        val hay = (inventory.title + " " + inventory.text.take(500)).lowercase()
        if (BrowserAgentPolicy.isPaymentText(hay) &&
            (hay.contains("checkout") || hay.contains("payment") || hay.contains("pay now") ||
                hay.contains("place order") || hay.contains("buy now"))
        ) return "checkout"
        if (inventory.forms.isNotEmpty()) return "form"
        val urlLower = inventory.url.lowercase()
        if (urlLower.contains("settings") || urlLower.contains("account") ||
            urlLower.contains("preferences") || urlLower.contains("profile")
        ) return "settings"
        if (inventory.links.size >= 10) return "list"
        if (inventory.text.length > 1000 && inventory.headings.isNotEmpty()) return "article"
        return "unknown"
    }

    /** Parse the [SCREEN_MAP_JS] result into elements (null on blank/malformed — never throws). */
    fun parseElements(json: String?): List<ScreenMapElement>? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val arr = JSONArray(json)
            val out = ArrayList<ScreenMapElement>()
            for (i in 0 until arr.length().coerceAtMost(MAX_ELEMENTS)) {
                val o = arr.optJSONObject(i) ?: continue
                val selector = o.optString("s", "").take(MAX_SELECTOR)
                val role = o.optString("r", "").take(40)
                val label = o.optString("l", "").take(MAX_LABEL)
                if (selector.isBlank() || label.isBlank()) continue
                val x = o.optInt("x", -1)
                val y = o.optInt("y", -1)
                val x2 = o.optInt("x2", -1)
                val y2 = o.optInt("y2", -1)
                if (x !in 0..1000 || y !in 0..1000 || x2 !in 0..1000 || y2 !in 0..1000) continue
                if (x2 < x || y2 < y) continue
                out.add(ScreenMapElement(selector, role, label, x, y, x2, y2))
            }
            out
        }.getOrNull()
    }

    /**
     * The reuse decision: the stored entry for this site + kind,
     * when the live elements overlap it enough to be the same
     * screen. A changed screen (new layout, new labels) does NOT
     * reuse — it re-maps. Null = no reuse (first visit or changed).
     */
    fun matchEntry(
        map: ScreenMap,
        site: String,
        screenKind: String,
        liveElements: List<ScreenMapElement>
    ): ScreenMapEntry? {
        if (site.isBlank() || liveElements.isEmpty()) return null
        val entry = map.entries[keyFor(site, screenKind)] ?: return null
        if (entry.elements.isEmpty()) return null
        val liveKeys = liveElements.map { "${it.role}|${it.label}" }.toSet()
        val storedKeys = entry.elements.map { "${it.role}|${it.label}" }.toSet()
        val shared = liveKeys.intersect(storedKeys).size
        if (shared < REUSE_MIN_SHARED) return null
        val union = liveKeys.union(storedKeys).size.coerceAtLeast(1)
        if (shared.toDouble() / union < REUSE_MIN_OVERLAP) return null
        return entry
    }

    /** Compact map text for the LLM prompt: numbered elements with selectors + labels. */
    fun toContextText(entry: ScreenMapEntry): String {
        val sb = StringBuilder()
        sb.appendLine(
            "Screen Map (pehle dekha hua ${entry.screenKind} screen, ${entry.useCount} baar use hua): " +
                "selectors seedhe `type` action me use karo; labels `fill_form` match me."
        )
        entry.elements.take(CONTEXT_MAX_ELEMENTS).forEachIndexed { i, el ->
            sb.appendLine("${i + 1}. [${el.role}] \"${el.label}\" — ${el.selector}")
        }
        if (entry.elements.size > CONTEXT_MAX_ELEMENTS) {
            sb.appendLine("... aur ${entry.elements.size - CONTEXT_MAX_ELEMENTS} elements.")
        }
        return sb.toString()
    }
}

/**
 * Pure persistence for [BrowserScreenMap.ScreenMap]: one JSON object
 * in one JarvisStore section. No Android imports — the engine owns
 * the JarvisStore read/write; this object only encodes, decodes,
 * and upserts (LRU, capped).
 */
object BrowserScreenMapStore {

    /** Encode a map to its Store JSON ("" when empty — the caller may clear the section). */
    fun toJson(map: BrowserScreenMap.ScreenMap): String {
        if (map.entries.isEmpty()) return ""
        return JSONObject().apply {
            put("entries", JSONArray().apply {
                for ((_, e) in map.entries) {
                    put(JSONObject().apply {
                        put("site", e.site)
                        put("url", e.url)
                        put("title", e.title)
                        put("kind", e.screenKind)
                        put("updated", e.updatedAtMs)
                        put("uses", e.useCount)
                        put("els", JSONArray().apply {
                            for (el in e.elements) {
                                put(JSONObject().apply {
                                    put("s", el.selector)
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
    fun fromJson(json: String?): BrowserScreenMap.ScreenMap {
        if (json.isNullOrBlank()) return BrowserScreenMap.ScreenMap()
        return runCatching {
            val root = JSONObject(json)
            val arr = root.optJSONArray("entries") ?: return BrowserScreenMap.ScreenMap()
            val entries = LinkedHashMap<String, BrowserScreenMap.ScreenMapEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val site = o.optString("site", "")
                val kind = o.optString("kind", "")
                if (site.isBlank() || kind.isBlank()) continue
                val els = ArrayList<BrowserScreenMap.ScreenMapElement>()
                val elsArr = o.optJSONArray("els")
                if (elsArr != null) {
                    for (j in 0 until elsArr.length().coerceAtMost(BrowserScreenMap.MAX_ELEMENTS)) {
                        val e = elsArr.optJSONObject(j) ?: continue
                        val selector = e.optString("s", "")
                        val label = e.optString("l", "")
                        if (selector.isBlank() || label.isBlank()) continue
                        els.add(
                            BrowserScreenMap.ScreenMapElement(
                                selector = selector,
                                role = e.optString("r", ""),
                                label = label,
                                x = e.optInt("x", -1),
                                y = e.optInt("y", -1),
                                x2 = e.optInt("x2", -1),
                                y2 = e.optInt("y2", -1),
                                somNumber = if (e.has("n")) e.optInt("n") else null
                            )
                        )
                    }
                }
                val entry = BrowserScreenMap.ScreenMapEntry(
                    site = site,
                    url = o.optString("url", ""),
                    title = o.optString("title", ""),
                    screenKind = kind,
                    elements = els,
                    updatedAtMs = o.optLong("updated", 0L),
                    useCount = o.optInt("uses", 0)
                )
                entries[BrowserScreenMap.keyFor(site, kind)] = entry
            }
            BrowserScreenMap.ScreenMap(entries)
        }.getOrDefault(BrowserScreenMap.ScreenMap())
    }

    /**
     * Insert/replace one entry (a re-map replaces the old screen;
     * a reuse bumps useCount). Evicts the least-recently-updated
     * entries past [BrowserScreenMap.MAX_ENTRIES]. Pure.
     */
    fun upsert(
        map: BrowserScreenMap.ScreenMap,
        entry: BrowserScreenMap.ScreenMapEntry
    ): BrowserScreenMap.ScreenMap {
        val entries = LinkedHashMap(map.entries)
        entries[BrowserScreenMap.keyFor(entry.site, entry.screenKind)] = entry
        if (entries.size > BrowserScreenMap.MAX_ENTRIES) {
            val sorted = entries.values.sortedBy { it.updatedAtMs }
            val drop = sorted.take(entries.size - BrowserScreenMap.MAX_ENTRIES)
            for (d in drop) entries.remove(BrowserScreenMap.keyFor(d.site, d.screenKind))
        }
        return BrowserScreenMap.ScreenMap(entries)
    }
}
