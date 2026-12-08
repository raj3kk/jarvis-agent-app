package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.36.11-PRO (vc 93) — the ONE page-data shape.
 *
 * Unification of the two parallel shapes that grew in 1.36.5 and
 * 1.36.8 and were only rename-patched at the 1.36.6–1.36.9 merge
 * (Inventory* prefix fixed the PageLink/PageForm compile
 * collision, but both shapes still coexisted):
 *
 * - 1.36.5 `PageData` (inspector): url/title/collectedAtMs, meta,
 *   headings with levels, links, images, forms (method + required),
 *   tables, full text, search-results JSON. Rich, display-oriented.
 * - 1.36.8 `PageInventory` (agent sense): url/title, links WITH
 *   index, forms WITH label/id/submitText, buttons, headings as
 *   plain strings. Actionable, compact.
 *
 * The unified [PageInventory] is the union — nothing is lost:
 * the inspector reads this shape (it gains buttons + link
 * indices + form labels/ids/submit text), and the agent senses
 * this shape (it gains meta/images/tables/full text, though the
 * model call still sees only [toContextText], never the full
 * text — token bound). One JS eval ([PAGE_INVENTORY_JS]) collects
 * once; [JarvisBackgroundBrowser.collectPageInventory]
 * (ui/BrowserScreen.kt) feeds BOTH the agent extraction result
 * and the UI dialog. The UI never builds a second copy, and the
 * agent never works from a different snapshot.
 *
 * Privacy (unchanged from 1.36.5): form fields carry
 * name/type/placeholder/required/label/id ONLY — values are
 * NEVER collected. The JS never reads `input.value`, and
 * [parse]/[fromJson] drop any `value` key if one ever arrives.
 * A password field shows as `type=password, name=…` — never what
 * the user typed. Hidden inputs are collected with
 * [InventoryField.hidden] = true (name/type only, never value)
 * so the inspector can show them marked "(hidden)"; the agent's
 * [matchFormFields] never fills a hidden field.
 *
 * Bounds: every section is capped below, in the JS AND again in
 * [parse] (defence in depth) — the JSON is small enough to
 * render, keep in memory, and never stuffed into an LLM prompt
 * (the loop sees [PageInventory.summaryLine] only).
 *
 * Pure Kotlin — zero Android imports — so this file unit-tests
 * on a plain JVM, exactly like TaskBudget / ModelRouter.
 */
data class PageHeading(val level: Int, val text: String)

data class InventoryLink(val index: Int, val text: String, val href: String)

data class PageImage(val alt: String, val src: String)

/**
 * One form field. [label] is the <label>/aria-label text the
 * agent matches on; [required] and [id] come from the inspector;
 * [hidden] marks type=hidden inputs — shown in the inspector,
 * never filled by the agent.
 */
data class InventoryField(
    val label: String,
    val name: String,
    val type: String,
    val placeholder: String,
    val id: String,
    val required: Boolean = false,
    val hidden: Boolean = false
)

data class InventoryForm(
    val index: Int,
    val action: String,
    val fields: List<InventoryField>,
    val submitText: String,
    val method: String = "get"
)

data class InventoryButton(val index: Int, val text: String)

data class PageTable(
    val headers: List<String>,
    val rows: List<List<String>>
)

/**
 * The full structured data of one browsed page. In-memory per
 * tab only — never persisted to the Store, never synced, never
 * in a training payload, never spoken, never posted to chat.
 */
data class PageInventory(
    val url: String,
    val title: String,
    val collectedAtMs: Long = System.currentTimeMillis(),
    val meta: Map<String, String> = emptyMap(),
    val headings: List<PageHeading> = emptyList(),
    val links: List<InventoryLink> = emptyList(),
    val images: List<PageImage> = emptyList(),
    val forms: List<InventoryForm> = emptyList(),
    val buttons: List<InventoryButton> = emptyList(),
    val tables: List<PageTable> = emptyList(),
    val text: String = "",
    /** Existing search-cards JSON (browseSearch) — "[]" otherwise. */
    val searchResultsJson: String = "[]"
) {
    /**
     * One compact line for the agent loop context
     * ([com.jarvis.autonomous.agent.JarvisAgentEngine.backgroundTabDomContext]).
     * The full JSON never enters an LLM prompt — this line is the
     * bound. Bounded to [BrowserPageInventory.MAX_SUMMARY_CHARS].
     * The "PageData:" prefix is kept from 1.36.5 so the loop
     * context format does not change.
     */
    fun summaryLine(): String {
        val h1 = headings.filter { it.level == 1 }.map { it.text }.take(3)
        val searchCount = runCatching { JSONArray(searchResultsJson).length() }
            .getOrNull() ?: 0
        val parts = ArrayList<String>()
        parts.add("PageData: $url")
        if (title.isNotBlank()) parts.add("title=${title.take(120)}")
        if (h1.isNotEmpty()) parts.add("h1=[${h1.joinToString("; ")}]")
        parts.add(
            "links=${links.size} images=${images.size} " +
                "forms=${forms.size} tables=${tables.size} " +
                "text=${text.length} chars"
        )
        if (searchCount > 0) parts.add("searchResults=$searchCount results")
        return parts.joinToString(" | ").take(BrowserPageInventory.MAX_SUMMARY_CHARS)
    }

    /** Serialise back to JSON. `pretty=true` is the Raw view + Copy. */
    fun toJson(pretty: Boolean = false): String {
        val s = BrowserPageInventory.toJson(this).toString()
        return if (pretty) JSONObject(s).toString(2) else s
    }
}

object BrowserPageInventory {

    // -- collection caps (union of the 1.36.5 inspector caps and the
    // 1.36.8 agent caps — the broader inspector bound wins, so no
    // data is lost by unifying; the agent's model-call text is
    // still bounded separately by CONTEXT_MAX_* below). ----------
    const val MAX_META = 30
    const val MAX_META_VALUE = 300
    const val MAX_HEADINGS = 100
    const val MAX_HEADING_TEXT = 200
    const val MAX_LINKS = 100
    const val MAX_LINK_TEXT = 120
    const val MAX_URL = 500
    const val MAX_IMAGES = 50
    const val MAX_ALT = 120
    const val MAX_FORMS = 10
    const val MAX_FIELDS_PER_FORM = 20
    const val MAX_BUTTONS = 30
    const val MAX_TABLES = 10
    const val MAX_ROWS_PER_TABLE = 20
    const val MAX_CELLS_PER_ROW = 10
    const val MAX_CELL = 200
    const val MAX_TEXT_CHARS = 8000
    const val MAX_SUMMARY_CHARS = 600

    /** Links shown to the model per page (the inventory may hold more). */
    const val CONTEXT_MAX_LINKS = 25

    /** Forms shown to the model per page. */
    const val CONTEXT_MAX_FORMS = 3

    /** Buttons shown to the model per page. */
    const val CONTEXT_MAX_BUTTONS = 15

    /** Headings shown to the model per page. */
    const val CONTEXT_MAX_HEADINGS = 10

    /**
     * One JS eval returns the whole page as a JSON string:
     * {url, title, collectedAtMs, meta, headings:[{level,text}],
     *  links:[{i,t,h}], images:[{alt,src}],
     *  forms:[{i,action,method,fields:[{label,name,type,ph,required,id,hidden}],submit}],
     *  buttons:[{i,t}], tables:[{headers,rows}], text}.
     * Hidden inputs are collected with hidden:true (never filled
     * by the agent — see [matchFormFields]). Link text is visible
     * text only. NEVER reads `input.value` (or any `.value`) —
     * form fields are name/type/placeholder/required/label/id
     * only; the harness test asserts the script text contains
     * no `.value`.
     */
    const val PAGE_INVENTORY_JS = """(function(){try{
var d=document;
function txt(el){return (el.innerText||el.textContent||'').replace(/\s+/g,' ').trim();}
var meta={};var ms=d.querySelectorAll('meta[name],meta[property]');
for(var i=0;i<ms.length&&Object.keys(meta).length<30;i++){var m=ms[i];var k=m.getAttribute('name')||m.getAttribute('property')||'';var v=m.getAttribute('content')||'';if(k&&v){meta[k]=v.slice(0,300);}}
var heads=[];var hs=d.querySelectorAll('h1,h2,h3');
for(var i=0;i<hs.length&&heads.length<100;i++){var h=hs[i];var t=txt(h).slice(0,200);if(t){heads.push({level:parseInt(h.tagName.substring(1),10),text:t});}}
var links=[];var as=d.querySelectorAll('a[href]');
for(var i=0;i<as.length&&links.length<100;i++){var a=as[i];var t=txt(a).slice(0,120);var u=a.href||'';if(u){links.push({i:links.length,t:t,h:u.slice(0,500)});}}
var imgs=[];var ims=d.querySelectorAll('img[src]');
for(var i=0;i<ims.length&&imgs.length<50;i++){var im=ims[i];imgs.push({alt:(im.alt||'').slice(0,120),src:(im.src||'').slice(0,500)});}
var forms=[];var fs=d.querySelectorAll('form');
for(var i=0;i<fs.length&&forms.length<10;i++){var f=fs[i];var fields=[];var ins=f.querySelectorAll('input,select,textarea');
for(var j=0;j<ins.length&&fields.length<20;j++){var el=ins[j];var ty=(el.type||el.tagName||'').toLowerCase();var lab='';if(el.labels&&el.labels.length)lab=txt(el.labels[0]);if(!lab)lab=el.getAttribute('aria-label')||el.placeholder||el.name||el.id||'';fields.push({label:lab.slice(0,60),name:el.name||'',type:ty,ph:el.placeholder||'',required:!!el.required,id:el.id||'',hidden:ty==='hidden'});}
var sub=f.querySelector('button[type=submit],input[type=submit],button:not([type])');
forms.push({i:forms.length,action:f.action||'',method:(f.method||'get').toLowerCase(),fields:fields,submit:sub?txt(sub):''});}
var buttons=[];var bs=d.querySelectorAll('button,[role=button],input[type=submit]');
for(var i=0;i<bs.length&&buttons.length<30;i++){var b=bs[i];var bt=txt(b).slice(0,80)||b.getAttribute('value')||'';if(!bt)continue;buttons.push({i:buttons.length,t:bt});}
var tables=[];var ts=d.querySelectorAll('table');
for(var i=0;i<ts.length&&tables.length<10;i++){var tb=ts[i];var hdrs=[];var ths=tb.querySelectorAll('th');
for(var j=0;j<ths.length&&hdrs.length<10;j++){hdrs.push(txt(ths[j]).slice(0,120));}
var rows=[];var trs=tb.querySelectorAll('tr');
for(var j=0;j<trs.length&&rows.length<20;j++){var cells=[];var tds=trs[j].querySelectorAll('td,th');
for(var k=0;k<tds.length&&cells.length<10;k++){cells.push(txt(tds[k]).slice(0,200));}
if(cells.length){rows.push(cells);}}
tables.push({headers:hdrs,rows:rows});}
var text=(d.body?d.body.innerText:'').replace(/\s+/g,' ').trim().slice(0,8000);
return JSON.stringify({url:location.href,title:d.title||'',collectedAtMs:Date.now(),meta:meta,headings:heads,links:links,images:imgs,forms:forms,buttons:buttons,tables:tables,text:text});
}catch(e){return null;}})()"""

    /**
     * Parse the [PAGE_INVENTORY_JS] result into a [PageInventory].
     * Null on blank/malformed JSON — never throws. The JSON's own
     * url/title win when non-blank; the passed [url]/[title] are
     * the fallback (the JobEngine passes "" for title). Caps are
     * enforced here too, so any JSON source (not just the JS)
     * cannot smuggle an unbounded section in. `searchResults` is
     * read when present (old PageData JSON / round-trip); the JS
     * itself does not emit it — the collector attaches it.
     */
    fun parse(json: String?, url: String, title: String): PageInventory? {
        if (json.isNullOrBlank()) return null
        return runCatching { fromJson(JSONObject(json), url, title) }.getOrNull()
    }

    /** Lenient parse of an already-parsed object (never throws). */
    fun fromJson(obj: JSONObject): PageInventory = fromJson(obj, "", "")

    fun fromJson(obj: JSONObject, url: String, title: String): PageInventory {
        val meta = LinkedHashMap<String, String>()
        obj.optJSONObject("meta")?.let { m ->
            val keys = m.keys()
            while (keys.hasNext() && meta.size < MAX_META) {
                val k = keys.next()
                val v = m.optString(k, "")
                if (k.isNotBlank() && v.isNotBlank()) {
                    meta[k] = v.take(MAX_META_VALUE)
                }
            }
        }
        val headings = parseHeadings(obj.optJSONArray("headings"))
        val links = parseLinks(obj.optJSONArray("links"))
        val images = parseImages(obj.optJSONArray("images"))
        val forms = parseForms(obj.optJSONArray("forms"))
        val buttons = parseButtons(obj.optJSONArray("buttons"))
        val tables = parseTables(obj.optJSONArray("tables"))
        val searchJson = obj.optJSONArray("searchResults")?.toString() ?: "[]"
        val jsonUrl = obj.optString("url", "")
        val jsonTitle = obj.optString("title", "")
        return PageInventory(
            url = jsonUrl.ifBlank { url },
            title = jsonTitle.ifBlank { title },
            collectedAtMs = obj.optLong("collectedAtMs", System.currentTimeMillis()),
            meta = meta,
            headings = headings,
            links = links,
            images = images,
            forms = forms,
            buttons = buttons,
            tables = tables,
            text = obj.optString("text", "").take(MAX_TEXT_CHARS),
            searchResultsJson = searchJson
        )
    }

    fun parseHeadings(arr: JSONArray?): List<PageHeading> {
        if (arr == null) return emptyList()
        val out = ArrayList<PageHeading>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_HEADINGS) break
            val o = arr.optJSONObject(i)
            if (o != null) {
                val text = o.optString("text", "").take(MAX_HEADING_TEXT)
                if (text.isNotBlank()) {
                    out.add(PageHeading(o.optInt("level", 2), text))
                }
            } else {
                // Pre-unification inventory JSON stored headings
                // as plain strings (no level) — level 2 default.
                val h = arr.optString(i, "").trim()
                if (h.isNotEmpty()) out.add(PageHeading(2, h.take(MAX_HEADING_TEXT)))
            }
        }
        return out
    }

    fun parseLinks(arr: JSONArray?): List<InventoryLink> {
        if (arr == null) return emptyList()
        val out = ArrayList<InventoryLink>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_LINKS) break
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("t", o.optString("text", "")).trim()
            val href = o.optString("h", o.optString("href", "")).trim()
            if (text.isEmpty() || href.isEmpty()) continue
            out.add(
                InventoryLink(
                    index = o.optInt("i", out.size),
                    text = text.take(MAX_LINK_TEXT),
                    href = href.take(MAX_URL)
                )
            )
        }
        return out
    }

    fun parseImages(arr: JSONArray?): List<PageImage> {
        if (arr == null) return emptyList()
        val out = ArrayList<PageImage>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_IMAGES) break
            val o = arr.optJSONObject(i) ?: continue
            val src = o.optString("src", "").take(MAX_URL)
            if (src.isNotBlank()) {
                out.add(PageImage(o.optString("alt", "").take(MAX_ALT), src))
            }
        }
        return out
    }

    fun parseForms(arr: JSONArray?): List<InventoryForm> {
        if (arr == null) return emptyList()
        val out = ArrayList<InventoryForm>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_FORMS) break
            val o = arr.optJSONObject(i) ?: continue
            val fields = ArrayList<InventoryField>()
            val fa = o.optJSONArray("fields")
            if (fa != null) {
                for (j in 0 until fa.length()) {
                    if (fields.size >= MAX_FIELDS_PER_FORM) break
                    val f = fa.optJSONObject(j) ?: continue
                    // "value" is deliberately never read here.
                    val type = f.optString("type", "").lowercase()
                    fields.add(
                        InventoryField(
                            label = f.optString("label", ""),
                            name = f.optString("name", ""),
                            type = type,
                            placeholder = f.optString("ph", f.optString("placeholder", "")),
                            id = f.optString("id", ""),
                            required = f.optBoolean("required", false),
                            hidden = f.optBoolean("hidden", type == "hidden")
                        )
                    )
                }
            }
            out.add(
                InventoryForm(
                    index = o.optInt("i", out.size),
                    action = o.optString("action", ""),
                    fields = fields,
                    submitText = o.optString("submit", ""),
                    method = o.optString("method", "get").lowercase()
                )
            )
        }
        return out
    }

    fun parseButtons(arr: JSONArray?): List<InventoryButton> {
        if (arr == null) return emptyList()
        val out = ArrayList<InventoryButton>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_BUTTONS) break
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("t", "").trim()
            if (text.isEmpty()) continue
            out.add(InventoryButton(index = o.optInt("i", out.size), text = text.take(MAX_LINK_TEXT)))
        }
        return out
    }

    fun parseTables(arr: JSONArray?): List<PageTable> {
        if (arr == null) return emptyList()
        val out = ArrayList<PageTable>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_TABLES) break
            val t = arr.optJSONObject(i) ?: continue
            val headers = ArrayList<String>()
            t.optJSONArray("headers")?.let { ha ->
                for (j in 0 until minOf(ha.length(), MAX_CELLS_PER_ROW)) {
                    headers.add(ha.optString(j, "").take(MAX_CELL))
                }
            }
            val rows = ArrayList<List<String>>()
            t.optJSONArray("rows")?.let { ra ->
                for (j in 0 until minOf(ra.length(), MAX_ROWS_PER_TABLE)) {
                    val rowArr = ra.optJSONArray(j) ?: continue
                    val row = ArrayList<String>()
                    for (k in 0 until minOf(rowArr.length(), MAX_CELLS_PER_ROW)) {
                        row.add(rowArr.optString(k, "").take(MAX_CELL))
                    }
                    if (row.isNotEmpty()) rows.add(row)
                }
            }
            out.add(PageTable(headers, rows))
        }
        return out
    }

    private fun norm(s: String): String =
        s.lowercase().trim().replace(Regex("\\s+"), " ")

    /**
     * Pick the best link for [query]: exact visible-text match
     * first, then contains, then word overlap (most query words
     * present wins, ties go to the first link). Null when nothing
     * matches — the agent must ask or stop, never guess a link.
     */
    fun pickLink(inventory: PageInventory, query: String): InventoryLink? {
        val q = norm(query)
        if (q.isEmpty() || inventory.links.isEmpty()) return null
        for (link in inventory.links) {
            if (norm(link.text) == q) return link
        }
        for (link in inventory.links) {
            if (norm(link.text).contains(q)) return link
        }
        val words = q.split(" ").filter { it.length > 2 }
        if (words.isEmpty()) return null
        var best: InventoryLink? = null
        var bestScore = 0
        for (link in inventory.links) {
            val lt = norm(link.text)
            var score = 0
            for (w in words) if (lt.contains(w)) score++
            if (score > bestScore) {
                bestScore = score
                best = link
            }
        }
        return if (bestScore > 0) best else null
    }

    /**
     * Match user-supplied [values] (key = what the user called the
     * field, e.g. "email" / "password" / "naam") to a form's fields
     * by label, then name, then placeholder, then id (case
     * insensitive, contains). Each field is matched at most once;
     * each value at most once. Unmatched values are NOT returned —
     * the caller reports them instead of forcing them into a
     * wrong field. Hidden fields are never matched (they are not
     * user-fillable).
     */
    fun matchFormFields(form: InventoryForm, values: Map<String, String>): List<Pair<InventoryField, String>> {
        val used = HashSet<InventoryField>()
        val out = ArrayList<Pair<InventoryField, String>>()
        for ((key, value) in values) {
            val k = norm(key)
            if (k.isEmpty() || value.isEmpty()) continue
            val hit = form.fields.firstOrNull { f ->
                if (f in used) return@firstOrNull false
                if (f.hidden || f.type == "hidden") return@firstOrNull false
                val label = norm(f.label)
                val labelMatch = label.isNotEmpty() && (label.contains(k) || k.contains(label))
                labelMatch || norm(f.name).contains(k) ||
                    norm(f.placeholder).contains(k) || norm(f.id).contains(k)
            }
            if (hit != null) {
                used.add(hit)
                out.add(hit to value)
            }
        }
        return out
    }

    /**
     * Compact text for the agent's model call — links, forms,
     * buttons, headings, capped. This is the SAME data the
     * inspector shows: one source of truth, two views (agent
     * context vs user UI). The full page text is NOT included
     * (token bound — the driver appends a capped text slice
     * separately).
     */
    fun toContextText(inventory: PageInventory): String {
        val sb = StringBuilder()
        sb.appendLine("URL: ${inventory.url}")
        if (inventory.title.isNotBlank()) sb.appendLine("Title: ${inventory.title}")
        val headings = inventory.headings.take(CONTEXT_MAX_HEADINGS)
        if (headings.isNotEmpty()) {
            sb.appendLine("Headings: ${headings.joinToString(" | ") { it.text }}")
        }
        val links = inventory.links.take(CONTEXT_MAX_LINKS)
        sb.appendLine("Links (${inventory.links.size}):")
        for (link in links) {
            sb.appendLine("[${link.index}] ${link.text} -> ${link.href.take(120)}")
        }
        val forms = inventory.forms.take(CONTEXT_MAX_FORMS)
        sb.appendLine("Forms (${inventory.forms.size}):")
        for (form in forms) {
            val fields = form.fields.joinToString(", ") { f ->
                val shown = f.label.ifBlank { f.name.ifBlank { f.id } }
                "$shown (${f.type.ifBlank { "text" }})"
            }
            sb.appendLine("Form ${form.index}: $fields | submit: ${form.submitText.ifBlank { "(none)" }}")
        }
        val buttons = inventory.buttons.take(CONTEXT_MAX_BUTTONS)
        if (buttons.isNotEmpty()) {
            sb.appendLine("Buttons: ${buttons.joinToString(", ") { "[${it.index}] ${it.text}" }}")
        }
        return sb.toString()
    }

    /** JSON round-trip for the task record / diagnostics (never for speech). */
    fun toJson(inventory: PageInventory): JSONObject = JSONObject().apply {
        put("url", inventory.url)
        put("title", inventory.title)
        put("collectedAtMs", inventory.collectedAtMs)
        val metaObj = JSONObject()
        inventory.meta.forEach { (k, v) -> metaObj.put(k, v) }
        put("meta", metaObj)
        put(
            "headings", JSONArray().apply {
                for (h in inventory.headings) {
                    put(JSONObject().apply { put("level", h.level); put("text", h.text) })
                }
            }
        )
        put(
            "links", JSONArray().apply {
                for (l in inventory.links) {
                    put(JSONObject().apply { put("i", l.index); put("t", l.text); put("h", l.href) })
                }
            }
        )
        put(
            "images", JSONArray().apply {
                for (im in inventory.images) {
                    put(JSONObject().apply { put("alt", im.alt); put("src", im.src) })
                }
            }
        )
        put(
            "forms", JSONArray().apply {
                for (f in inventory.forms) {
                    put(
                        JSONObject().apply {
                            put("i", f.index)
                            put("action", f.action)
                            put("method", f.method)
                            put("submit", f.submitText)
                            put(
                                "fields", JSONArray().apply {
                                    for (fd in f.fields) {
                                        put(
                                            JSONObject().apply {
                                                put("label", fd.label); put("name", fd.name)
                                                put("type", fd.type); put("ph", fd.placeholder)
                                                put("required", fd.required); put("id", fd.id)
                                                put("hidden", fd.hidden)
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    )
                }
            }
        )
        put(
            "buttons", JSONArray().apply {
                for (b in inventory.buttons) {
                    put(JSONObject().apply { put("i", b.index); put("t", b.text) })
                }
            }
        )
        put(
            "tables", JSONArray().apply {
                for (t in inventory.tables) {
                    val headersArr = JSONArray()
                    t.headers.forEach { headersArr.put(it) }
                    val rowsArr = JSONArray()
                    t.rows.forEach { row ->
                        val rowArr = JSONArray()
                        row.forEach { rowArr.put(it) }
                        rowsArr.put(rowArr)
                    }
                    put(JSONObject().apply { put("headers", headersArr); put("rows", rowsArr) })
                }
            }
        )
        put("text", inventory.text)
        put(
            "searchResults",
            runCatching { JSONArray(inventory.searchResultsJson) }.getOrNull() ?: JSONArray()
        )
    }
}
