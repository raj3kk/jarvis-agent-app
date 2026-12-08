package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.36.5 — Browser Page Data (JSON inspector). Pure Kotlin, zero
 * Android imports, org.json only (already an app dependency).
 *
 * The user order (2026-12-08 ~10:15 IST): the browser must SHOW
 * the full structured JSON of whatever Jarvis is browsing — any
 * website, any type — with all information, in a readable UI,
 * like a proper AI-agent browser; and the backend must know
 * everything completely.
 *
 * This is the OPPOSITE channel of the JSON leak (fixed 1.33.2 /
 * 1.34.1, F1–F6: JSON kept OUT of speech/chat). The JSON here is
 * SHOWN only — display, tree, raw text, copy — never spoken,
 * never posted to chat. The F1–F6 guards stay untouched, and a
 * test proves [com.jarvis.autonomous.agent.TalkerReplyPolicy.looksLikeJsonSyntax]
 * catches this JSON if it ever reached the speaker path.
 *
 * One source of truth: [PageDataJs.PAGE_DATA_JS] collects once
 * from the live DOM; [JarvisBackgroundBrowser.collectPageData]
 * (ui/BrowserScreen.kt) feeds BOTH the agent extraction result
 * ([com.jarvis.autonomous.ui.BrowserPageResult.pageDataJson]) AND
 * the UI dialog. The UI never builds a second copy, and the
 * agent never works from a different snapshot.
 *
 * Privacy: form fields carry name/type/placeholder/required
 * ONLY — values are NEVER collected. The JS never reads
 * `input.value`, and [PageData.fromJson] drops any `value` key
 * if one ever arrives. A password field shows as
 * `type=password, name=…` — never what the user typed.
 *
 * Bounds: every section is capped ([PageDataPolicy]) in the JS
 * AND again in [PageData.fromJson] (defence in depth) — the
 * JSON is small enough to render, keep in memory, and never
 * stuffed into an LLM prompt (the loop sees [summaryLine] only).
 */
object PageDataPolicy {
    const val MAX_META = 30
    const val MAX_HEADINGS = 100
    const val MAX_LINKS = 100
    const val MAX_IMAGES = 50
    const val MAX_FORMS = 10
    const val MAX_FIELDS_PER_FORM = 20
    const val MAX_TABLES = 10
    const val MAX_ROWS_PER_TABLE = 20
    const val MAX_CELLS_PER_ROW = 10
    const val MAX_TEXT_CHARS = 8000
    const val MAX_META_VALUE = 300
    const val MAX_HEADING_TEXT = 200
    const val MAX_LINK_TEXT = 120
    const val MAX_URL = 500
    const val MAX_ALT = 120
    const val MAX_CELL = 200
    const val MAX_SUMMARY_CHARS = 600
}

data class PageHeading(val level: Int, val text: String)
data class PageLink(val text: String, val href: String)
data class PageImage(val alt: String, val src: String)

/** A form field — name/type/placeholder/required ONLY. Never a value. */
data class FormField(
    val name: String,
    val type: String,
    val placeholder: String,
    val required: Boolean
)

data class PageForm(
    val action: String,
    val method: String,
    val fields: List<FormField>
)

data class PageTable(
    val headers: List<String>,
    val rows: List<List<String>>
)

/**
 * The full structured data of one browsed page. In-memory per
 * tab only — never persisted to the Store, never synced, never
 * in a training payload, never spoken, never posted to chat.
 */
data class PageData(
    val url: String,
    val title: String,
    val collectedAtMs: Long,
    val meta: Map<String, String>,
    val headings: List<PageHeading>,
    val links: List<PageLink>,
    val images: List<PageImage>,
    val forms: List<PageForm>,
    val tables: List<PageTable>,
    val text: String,
    /** Existing search-cards JSON (browseSearch) — "[]" otherwise. */
    val searchResultsJson: String = ""
) {
    companion object {
        /**
         * Lenient parse of the [PageDataJs.PAGE_DATA_JS] result.
         * Never throws; null on garbage/empty input. Caps are
         * enforced here too, so any JSON source (not just the JS)
         * cannot smuggle an unbounded section in.
         */
        fun fromJson(raw: String?): PageData? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                val meta = LinkedHashMap<String, String>()
                obj.optJSONObject("meta")?.let { m ->
                    val keys = m.keys()
                    while (keys.hasNext() && meta.size < PageDataPolicy.MAX_META) {
                        val k = keys.next()
                        val v = m.optString(k, "")
                        if (k.isNotBlank() && v.isNotBlank()) {
                            meta[k] = v.take(PageDataPolicy.MAX_META_VALUE)
                        }
                    }
                }
                val headings = ArrayList<PageHeading>()
                obj.optJSONArray("headings")?.let { arr ->
                    for (i in 0 until minOf(arr.length(), PageDataPolicy.MAX_HEADINGS)) {
                        val h = arr.optJSONObject(i) ?: continue
                        val t = h.optString("text", "").take(PageDataPolicy.MAX_HEADING_TEXT)
                        if (t.isNotBlank()) {
                            headings.add(PageHeading(h.optInt("level", 2), t))
                        }
                    }
                }
                val links = ArrayList<PageLink>()
                obj.optJSONArray("links")?.let { arr ->
                    for (i in 0 until minOf(arr.length(), PageDataPolicy.MAX_LINKS)) {
                        val l = arr.optJSONObject(i) ?: continue
                        val href = l.optString("href", "").take(PageDataPolicy.MAX_URL)
                        if (href.isNotBlank()) {
                            links.add(
                                PageLink(
                                    l.optString("text", "").take(PageDataPolicy.MAX_LINK_TEXT),
                                    href
                                )
                            )
                        }
                    }
                }
                val images = ArrayList<PageImage>()
                obj.optJSONArray("images")?.let { arr ->
                    for (i in 0 until minOf(arr.length(), PageDataPolicy.MAX_IMAGES)) {
                        val im = arr.optJSONObject(i) ?: continue
                        val src = im.optString("src", "").take(PageDataPolicy.MAX_URL)
                        if (src.isNotBlank()) {
                            images.add(
                                PageImage(
                                    im.optString("alt", "").take(PageDataPolicy.MAX_ALT),
                                    src
                                )
                            )
                        }
                    }
                }
                val forms = ArrayList<PageForm>()
                obj.optJSONArray("forms")?.let { arr ->
                    for (i in 0 until minOf(arr.length(), PageDataPolicy.MAX_FORMS)) {
                        val f = arr.optJSONObject(i) ?: continue
                        val fields = ArrayList<FormField>()
                        f.optJSONArray("fields")?.let { fa ->
                            for (j in 0 until minOf(fa.length(), PageDataPolicy.MAX_FIELDS_PER_FORM)) {
                                val fd = fa.optJSONObject(j) ?: continue
                                // "value" is deliberately never read here.
                                fields.add(
                                    FormField(
                                        fd.optString("name", ""),
                                        fd.optString("type", "").lowercase(),
                                        fd.optString("placeholder", ""),
                                        fd.optBoolean("required", false)
                                    )
                                )
                            }
                        }
                        forms.add(
                            PageForm(
                                f.optString("action", ""),
                                f.optString("method", "get").lowercase(),
                                fields
                            )
                        )
                    }
                }
                val tables = ArrayList<PageTable>()
                obj.optJSONArray("tables")?.let { arr ->
                    for (i in 0 until minOf(arr.length(), PageDataPolicy.MAX_TABLES)) {
                        val t = arr.optJSONObject(i) ?: continue
                        val headers = ArrayList<String>()
                        t.optJSONArray("headers")?.let { ha ->
                            for (j in 0 until minOf(ha.length(), PageDataPolicy.MAX_CELLS_PER_ROW)) {
                                headers.add(ha.optString(j, "").take(PageDataPolicy.MAX_CELL))
                            }
                        }
                        val rows = ArrayList<List<String>>()
                        t.optJSONArray("rows")?.let { ra ->
                            for (j in 0 until minOf(ra.length(), PageDataPolicy.MAX_ROWS_PER_TABLE)) {
                                val rowArr = ra.optJSONArray(j) ?: continue
                                val row = ArrayList<String>()
                                for (k in 0 until minOf(rowArr.length(), PageDataPolicy.MAX_CELLS_PER_ROW)) {
                                    row.add(rowArr.optString(k, "").take(PageDataPolicy.MAX_CELL))
                                }
                                if (row.isNotEmpty()) rows.add(row)
                            }
                        }
                        tables.add(PageTable(headers, rows))
                    }
                }
                val searchJson = obj.optJSONArray("searchResults")?.toString() ?: "[]"
                PageData(
                    url = obj.optString("url", ""),
                    title = obj.optString("title", ""),
                    collectedAtMs = obj.optLong("collectedAtMs", System.currentTimeMillis()),
                    meta = meta,
                    headings = headings,
                    links = links,
                    images = images,
                    forms = forms,
                    tables = tables,
                    text = obj.optString("text", "").take(PageDataPolicy.MAX_TEXT_CHARS),
                    searchResultsJson = searchJson
                )
            }.getOrNull()
        }
    }

    /** Serialise back to JSON. `pretty=true` is the Raw view + Copy. */
    fun toJson(pretty: Boolean = false): String {
        val obj = JSONObject()
        obj.put("url", url)
        obj.put("title", title)
        obj.put("collectedAtMs", collectedAtMs)
        val metaObj = JSONObject()
        meta.forEach { (k, v) -> metaObj.put(k, v) }
        obj.put("meta", metaObj)
        obj.put("headings", JSONArray().apply {
            headings.forEach { h ->
                put(JSONObject().put("level", h.level).put("text", h.text))
            }
        })
        obj.put("links", JSONArray().apply {
            links.forEach { l ->
                put(JSONObject().put("text", l.text).put("href", l.href))
            }
        })
        obj.put("images", JSONArray().apply {
            images.forEach { im ->
                put(JSONObject().put("alt", im.alt).put("src", im.src))
            }
        })
        obj.put("forms", JSONArray().apply {
            forms.forEach { f ->
                val fieldsArr = JSONArray()
                f.fields.forEach { fd ->
                    fieldsArr.put(
                        JSONObject()
                            .put("name", fd.name)
                            .put("type", fd.type)
                            .put("placeholder", fd.placeholder)
                            .put("required", fd.required)
                    )
                }
                put(
                    JSONObject()
                        .put("action", f.action)
                        .put("method", f.method)
                        .put("fields", fieldsArr)
                )
            }
        })
        obj.put("tables", JSONArray().apply {
            tables.forEach { t ->
                val headersArr = JSONArray()
                t.headers.forEach { headersArr.put(it) }
                val rowsArr = JSONArray()
                t.rows.forEach { row ->
                    val rowArr = JSONArray()
                    row.forEach { rowArr.put(it) }
                    rowsArr.put(rowArr)
                }
                put(JSONObject().put("headers", headersArr).put("rows", rowsArr))
            }
        })
        obj.put("text", text)
        obj.put(
            "searchResults",
            runCatching { JSONArray(searchResultsJson) }.getOrNull() ?: JSONArray()
        )
        return if (pretty) obj.toString(2) else obj.toString()
    }

    /**
     * One compact line for the agent loop context
     * ([com.jarvis.autonomous.agent.JarvisAgentEngine.backgroundTabDomContext]).
     * The full JSON never enters an LLM prompt — this line is the
     * bound. Bounded to [PageDataPolicy.MAX_SUMMARY_CHARS].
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
        return parts.joinToString(" | ").take(PageDataPolicy.MAX_SUMMARY_CHARS)
    }
}

/**
 * The extraction script. Same pattern as
 * [com.jarvis.autonomous.agent.BrowserSearchAnswer.SEARCH_RESULTS_JS]:
 * one IIFE, caps applied in JS, returns `JSON.stringify({...})`,
 * `null` on any exception. `evaluateJavascript` returns it as a
 * JSON-quoted string; the caller decodes it the same way the
 * search-cards path does.
 *
 * NEVER reads `input.value` (or any `.value`) — form fields are
 * name/type/placeholder/required only. The harness test asserts
 * the script text contains no `.value`.
 */
object PageDataJs {
    val PAGE_DATA_JS: String = """
(function(){try{
var d=document;
function txt(el){return (el.innerText||el.textContent||'').replace(/\s+/g,' ').trim();}
var meta={};var ms=d.querySelectorAll('meta[name],meta[property]');
for(var i=0;i<ms.length&&Object.keys(meta).length<30;i++){var m=ms[i];var k=m.getAttribute('name')||m.getAttribute('property')||'';var v=m.getAttribute('content')||'';if(k&&v){meta[k]=v.slice(0,300);}}
var heads=[];var hs=d.querySelectorAll('h1,h2,h3');
for(var i=0;i<hs.length&&heads.length<100;i++){var h=hs[i];var t=txt(h).slice(0,200);if(t){heads.push({level:parseInt(h.tagName.substring(1),10),text:t});}}
var links=[];var as=d.querySelectorAll('a[href]');
for(var i=0;i<as.length&&links.length<100;i++){var a=as[i];var t=txt(a).slice(0,120);var u=a.href||'';if(u){links.push({text:t,href:u.slice(0,500)});}}
var imgs=[];var ims=d.querySelectorAll('img[src]');
for(var i=0;i<ims.length&&imgs.length<50;i++){var im=ims[i];imgs.push({alt:(im.alt||'').slice(0,120),src:(im.src||'').slice(0,500)});}
var forms=[];var fs=d.querySelectorAll('form');
for(var i=0;i<fs.length&&forms.length<10;i++){var f=fs[i];var fields=[];var ins=f.querySelectorAll('input,select,textarea');
for(var j=0;j<ins.length&&fields.length<20;j++){var el=ins[j];fields.push({name:el.name||'',type:(el.type||el.tagName||'').toLowerCase(),placeholder:el.placeholder||'',required:!!el.required});}
forms.push({action:f.action||'',method:(f.method||'get').toLowerCase(),fields:fields});}
var tables=[];var ts=d.querySelectorAll('table');
for(var i=0;i<ts.length&&tables.length<10;i++){var tb=ts[i];var hdrs=[];var ths=tb.querySelectorAll('th');
for(var j=0;j<ths.length&&hdrs.length<10;j++){hdrs.push(txt(ths[j]).slice(0,120));}
var rows=[];var trs=tb.querySelectorAll('tr');
for(var j=0;j<trs.length&&rows.length<20;j++){var cells=[];var tds=trs[j].querySelectorAll('td,th');
for(var k=0;k<tds.length&&cells.length<10;k++){cells.push(txt(tds[k]).slice(0,200));}
if(cells.length){rows.push(cells);}}
tables.push({headers:hdrs,rows:rows});}
var text=(d.body?d.body.innerText:'').replace(/\s+/g,' ').trim().slice(0,8000);
return JSON.stringify({url:location.href,title:d.title||'',meta:meta,headings:heads,links:links,images:imgs,forms:forms,tables:tables,text:text});
}catch(e){return null;}})()
"""
}
