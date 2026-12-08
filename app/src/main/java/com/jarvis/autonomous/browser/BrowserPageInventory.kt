package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.36.8-PRO (vc 90) — the browser agent's page sense layer.
 *
 * The loop before 1.36.8 could only see a page as flat text
 * (readTabDom: title + innerText). An autonomous agent cannot
 * work from flat text: it needs the page's ACTIONABLE structure
 * — which links exist, which forms exist, what fields they take,
 * which buttons are there. This file is that structure:
 *
 * - [PageInventory]: links + forms + buttons + headings for one
 *   loaded page, extracted by one JS eval ([INVENTORY_JS]).
 * - [pickLink]: the agent's link choice — exact text, then
 *   contains, then word overlap. Never a guess: no match = null.
 * - [matchFormFields]: user-supplied values matched to form
 *   fields by label / name / placeholder / id. Unmatched values
 *   are dropped and reported, never forced into a wrong field.
 * - [toContextText]: the compact text the agent's model call
 *   sees. This is the SAME data the 1.36.5 inspector shows —
 *   one source of truth: what the user sees in the inspector is
 *   what the agent works with, and vice versa.
 *
 * Pure Kotlin — zero Android imports — so this file unit-tests
 * on a plain JVM, exactly like TaskBudget / ModelRouter. The
 * Android side (running the JS on a tab's WebView) lives in
 * JarvisBackgroundBrowser.readPageInventory; the JS strings here
 * are the contract both sides share.
 */
data class InventoryLink(val index: Int, val text: String, val href: String)

data class InventoryField(
    val label: String,
    val name: String,
    val type: String,
    val placeholder: String,
    val id: String
)

data class InventoryForm(
    val index: Int,
    val action: String,
    val fields: List<InventoryField>,
    val submitText: String
)

data class InventoryButton(val index: Int, val text: String)

data class PageInventory(
    val url: String,
    val title: String,
    val links: List<InventoryLink> = emptyList(),
    val forms: List<InventoryForm> = emptyList(),
    val buttons: List<InventoryButton> = emptyList(),
    val headings: List<String> = emptyList()
)

object BrowserPageInventory {

    const val MAX_LINKS = 60
    const val MAX_FORMS = 5
    const val MAX_FIELDS_PER_FORM = 20
    const val MAX_BUTTONS = 30
    const val MAX_HEADINGS = 10
    const val MAX_LINK_TEXT = 80

    /** Links shown to the model per page (the inventory may hold more). */
    const val CONTEXT_MAX_LINKS = 25

    /** Forms shown to the model per page. */
    const val CONTEXT_MAX_FORMS = 3

    /** Buttons shown to the model per page. */
    const val CONTEXT_MAX_BUTTONS = 15

    /**
     * One JS eval returns the whole inventory as a JSON string:
     * {links:[{i,t,h}], forms:[{i,action,fields:[{label,name,type,ph,id}],submit}],
     *  buttons:[{i,t}], headings:[...]}. Hidden inputs are skipped
     *  (they are not user-fillable); link text is visible text only.
     */
    const val INVENTORY_JS = """(function(){
var out={links:[],forms:[],buttons:[],headings:[]};
function txt(el){return (el.innerText||el.textContent||'').trim().replace(/\s+/g,' ').slice(0,80);}
var as=document.querySelectorAll('a[href]');
for(var i=0;i<as.length&&out.links.length<60;i++){var a=as[i];var t=txt(a);if(!t)continue;out.links.push({i:out.links.length,t:t,h:a.href});}
var fs=document.querySelectorAll('form');
for(var fi=0;fi<fs.length&&out.forms.length<5;fi++){var f=fs[fi];var fields=[];
var ins=f.querySelectorAll('input,select,textarea');
for(var j=0;j<ins.length&&fields.length<20;j++){var el=ins[j];if((el.type||'').toLowerCase()==='hidden')continue;
var lab='';if(el.labels&&el.labels.length)lab=txt(el.labels[0]);
if(!lab)lab=el.getAttribute('aria-label')||el.placeholder||el.name||el.id||'';
fields.push({label:lab.slice(0,60),name:el.name||'',type:(el.type||el.tagName||'').toLowerCase(),ph:el.placeholder||'',id:el.id||''});}
var sub=f.querySelector('button[type=submit],input[type=submit],button:not([type])');
out.forms.push({i:fi,action:f.action||'',fields:fields,submit:sub?txt(sub):''});}
var bs=document.querySelectorAll('button,[role=button],input[type=submit]');
for(var bi=0;bi<bs.length&&out.buttons.length<30;bi++){var b=bs[bi];var bt=txt(b)||b.value||'';if(!bt)continue;out.buttons.push({i:out.buttons.length,t:bt});}
var hs=document.querySelectorAll('h1,h2');
for(var hi=0;hi<hs.length&&out.headings.length<10;hi++){var h=txt(hs[hi]);if(h)out.headings.push(h);}
return JSON.stringify(out);})()"""

    /** Parse the [INVENTORY_JS] result into a [PageInventory]. Null on malformed JSON. */
    fun parse(json: String, url: String, title: String): PageInventory? {
        return try {
            val obj = JSONObject(json)
            PageInventory(
                url = url,
                title = title,
                links = parseLinks(obj.optJSONArray("links")),
                forms = parseForms(obj.optJSONArray("forms")),
                buttons = parseButtons(obj.optJSONArray("buttons")),
                headings = parseHeadings(obj.optJSONArray("headings"))
            )
        } catch (e: Exception) {
            null
        }
    }

    fun parseLinks(arr: JSONArray?): List<InventoryLink> {
        if (arr == null) return emptyList()
        val out = ArrayList<InventoryLink>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_LINKS) break
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("t", "").trim()
            val href = o.optString("h", "").trim()
            if (text.isEmpty() || href.isEmpty()) continue
            out.add(InventoryLink(index = o.optInt("i", out.size), text = text.take(MAX_LINK_TEXT), href = href))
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
                    fields.add(
                        InventoryField(
                            label = f.optString("label", ""),
                            name = f.optString("name", ""),
                            type = f.optString("type", ""),
                            placeholder = f.optString("ph", ""),
                            id = f.optString("id", "")
                        )
                    )
                }
            }
            out.add(
                InventoryForm(
                    index = o.optInt("i", out.size),
                    action = o.optString("action", ""),
                    fields = fields,
                    submitText = o.optString("submit", "")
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

    fun parseHeadings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_HEADINGS) break
            val h = arr.optString(i, "").trim()
            if (h.isNotEmpty()) out.add(h.take(MAX_LINK_TEXT))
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
     * wrong field.
     */
    fun matchFormFields(form: InventoryForm, values: Map<String, String>): List<Pair<InventoryField, String>> {
        val used = HashSet<InventoryField>()
        val out = ArrayList<Pair<InventoryField, String>>()
        for ((key, value) in values) {
            val k = norm(key)
            if (k.isEmpty() || value.isEmpty()) continue
            val hit = form.fields.firstOrNull { f ->
                if (f in used) return@firstOrNull false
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
     * buttons, headings, capped. This is the SAME data the 1.36.5
     * inspector shows: one source of truth, two views (agent
     * context vs user UI).
     */
    fun toContextText(inventory: PageInventory): String {
        val sb = StringBuilder()
        sb.appendLine("URL: ${inventory.url}")
        if (inventory.title.isNotBlank()) sb.appendLine("Title: ${inventory.title}")
        if (inventory.headings.isNotEmpty()) {
            sb.appendLine("Headings: ${inventory.headings.joinToString(" | ")}")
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
        put(
            "links", JSONArray().apply {
                for (l in inventory.links) {
                    put(JSONObject().apply { put("i", l.index); put("t", l.text); put("h", l.href) })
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
                            put("submit", f.submitText)
                            put(
                                "fields", JSONArray().apply {
                                    for (fd in f.fields) {
                                        put(
                                            JSONObject().apply {
                                                put("label", fd.label); put("name", fd.name)
                                                put("type", fd.type); put("ph", fd.placeholder); put("id", fd.id)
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
        put("headings", JSONArray(inventory.headings))
    }

    fun fromJson(obj: JSONObject): PageInventory = PageInventory(
        url = obj.optString("url", ""),
        title = obj.optString("title", ""),
        links = parseLinks(obj.optJSONArray("links")),
        forms = parseForms(obj.optJSONArray("forms")),
        buttons = parseButtons(obj.optJSONArray("buttons")),
        headings = parseHeadings(obj.optJSONArray("headings"))
    )
}
