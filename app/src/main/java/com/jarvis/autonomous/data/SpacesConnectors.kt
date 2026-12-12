package com.jarvis.autonomous.data

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * 1.89.0-PRO (vc154) — Spaces + custom connectors + sandboxed
 * code transform.
 *
 * C16 Spaces: template gallery PEHLE (order tracker, train,
 * price, bill, scholarship, kharcha), phir describe-to-space
 * (Hinglish bolo -> custom tab jaisa pinned space), live
 * update sirf badle hue field dikhata hai, stale stamp ke
 * saath. Space data phone par hi rehta hai.
 * C17 Custom connector generator: OpenAPI JSON ya MCP URL
 * se tool schema banta hai -> sandbox test (network nahi)
 * -> user approve -> tabhi catalogue. Domain allowlist
 * lazmi; unreviewed connector WRITE kabhi nahi kar sakta;
 * approved ke baad bhi har write par alag user approval.
 * Secret value kabhi store nahi — sirf header ka naam.
 * C18 Sandboxed code: hub JS-transform endpoint declarative
 * ops chalata hai (arbitrary JS eval kabhi nahi — escape
 * surface hi nahi), timeout/step + size cap, user approve
 * lazmi, personal data (phone/email/Aadhaar/PAN/OTP jaisa)
 * input me dikhe to phone se bahar hi nahi jata.
 *
 * SL-1..17 + speaking: paisa/PIN/OTP/captcha auto kabhi
 * nahi; bolna sirf result/sawal/blocker/confirm.
 */
object SpacesConnectors {

    // ---------- C16: Spaces ----------

    data class SpaceTemplate(
        val id: String,
        val title: String,
        val hint: String,
        val fields: List<String>,
        val refreshMinutes: Int,
        val keywords: List<String>
    )

    /** Template gallery pehle — describe baad me. */
    val TEMPLATES: List<SpaceTemplate> = listOf(
        SpaceTemplate(
            "order-tracker", "Order Tracker",
            "Parcel/order ki haalat ek jagah, badlav par hi update",
            listOf("status", "eta", "courier", "last_place"), 60,
            listOf("order", "parcel", "delivery", "courier", "package")
        ),
        SpaceTemplate(
            "train-status", "Train Status",
            "Train kahan hai, kitni late hai",
            listOf("train", "status", "delay", "platform"), 30,
            listOf("train", "rail", "pnr", "station")
        ),
        SpaceTemplate(
            "price-watch", "Price Watch",
            "Daam gire to pata chale",
            listOf("item", "price", "target", "store"), 360,
            listOf("price", "daam", "sasta", "offer", "discount")
        ),
        SpaceTemplate(
            "bill-due", "Bill Due",
            "Bill ki date aur rakam, late fee se pehle",
            listOf("bill", "amount", "due_date", "paid"), 1440,
            listOf("bill", "bijli", "recharge", "due", "payment date")
        ),
        SpaceTemplate(
            "scholarship", "Scholarship / Form",
            "Form ki last date aur haalat",
            listOf("form", "last_date", "status", "document_baaki"), 1440,
            listOf("scholarship", "form", "certificate", "exam", "admit")
        ),
        SpaceTemplate(
            "kharcha", "Kharcha",
            "Roz ka kharcha ek nazar me",
            listOf("aaj", "hafte", "mahina", "sabse_bada"), 1440,
            listOf("kharcha", "expense", "spend", "budget")
        )
    )

    data class Space(
        val id: String,
        val templateId: String,
        val title: String,
        val fields: List<String>,
        val values: Map<String, String> = emptyMap(),
        val pinned: Boolean = true,
        val refreshMinutes: Int = 60,
        val createdAtMs: Long = 0L,
        val updatedAtMs: Long = 0L
    )

    const val MAX_SPACES = 20

    private fun slug(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40)
            .ifEmpty { "space" }

    /** Template se seedha space (gallery one-tap). */
    fun spaceFromTemplate(
        templateId: String,
        titleRaw: String,
        nowMs: Long
    ): Space? {
        val t = TEMPLATES.firstOrNull { it.id == templateId } ?: return null
        val title = titleRaw.trim().take(60).ifEmpty { t.title }
        return Space(
            id = "sp-${slug(title)}-${nowMs.toString(36)}",
            templateId = t.id, title = title, fields = t.fields,
            pinned = true, refreshMinutes = t.refreshMinutes,
            createdAtMs = nowMs, updatedAtMs = nowMs
        )
    }

    /**
     * Describe-to-space: Hinglish description se template
     * chuno, title nikalo. Koi template na mile to custom
     * space (status/note fields) — guess karke data nahi.
     */
    fun describeToSpace(descriptionRaw: String, nowMs: Long): Space? {
        val desc = descriptionRaw.trim().take(200)
        if (desc.length < 3) return null
        val lower = desc.lowercase()
        val t = TEMPLATES.maxByOrNull { tpl ->
            tpl.keywords.count { lower.contains(it) }
        }?.takeIf { tpl -> tpl.keywords.any { lower.contains(it) } }
        val title = desc.replace(Regex("(?i)\\b(space|tab|banao|bana|do|ke liye|mujhe|ek)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim().take(60)
            .ifEmpty { t?.title ?: "Mera Space" }
        return Space(
            id = "sp-${slug(title)}-${nowMs.toString(36)}",
            templateId = t?.id ?: "custom",
            title = title.replaceFirstChar { it.uppercase() },
            fields = t?.fields ?: listOf("status", "note", "date"),
            pinned = true,
            refreshMinutes = t?.refreshMinutes ?: 1440,
            createdAtMs = nowMs, updatedAtMs = nowMs
        )
    }

    data class SpaceUpdate(
        val space: Space,
        val changedFields: List<String>,
        val summary: String
    )

    /**
     * Live update: sirf space ke apne fields, value capped,
     * badlav hi summary me. Kuch na badle to summary khaali
     * (spam nahi). OTP jaisi value mask ho jati hai.
     */
    fun applyLiveUpdate(
        space: Space,
        newValues: Map<String, String>,
        nowMs: Long
    ): SpaceUpdate {
        val merged = space.values.toMutableMap()
        val changed = mutableListOf<String>()
        for (f in space.fields) {
            val v = newValues[f]?.trim()?.take(160) ?: continue
            val safe = maskSensitive(v)
            if (merged[f] != safe) {
                merged[f] = safe
                changed += f
            }
        }
        val updated = space.copy(values = merged, updatedAtMs = nowMs)
        val summary = if (changed.isEmpty()) "" else
            "${space.title}: " + changed.joinToString(", ") { "$it = ${merged[it]}" }
        return SpaceUpdate(updated, changed, summary)
    }

    fun isStale(space: Space, nowMs: Long): Boolean =
        nowMs - space.updatedAtMs > space.refreshMinutes * 60_000L

    fun spaceLine(space: Space, nowMs: Long): String {
        val vals = space.fields.mapNotNull { f ->
            space.values[f]?.let { "$f: $it" }
        }
        val stale = if (isStale(space, nowMs)) " (purana data — refresh baaki)" else ""
        return "${space.title}${if (space.pinned) " [pinned tab]" else ""}" +
            (if (vals.isEmpty()) " — abhi data nahi" else " — " + vals.joinToString(" · ")) + stale
    }

    // ---------- shared safety ----------

    private val OTP_RE = Regex("(?i)\\b(otp|code|pin)\\D{0,12}\\d{4,8}\\b")
    private val PHONE_RE = Regex("(?<!\\d)(?:\\+?91[\\s-]?)?[6-9]\\d{9}(?!\\d)")
    private val EMAIL_RE = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val AADHAAR_RE = Regex("(?<!\\d)\\d{4}[\\s-]\\d{4}[\\s-]\\d{4}(?!\\d)")
    private val PAN_RE = Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b")
    private val CARD_RE = Regex("(?<!\\d)(?:\\d[\\s-]?){15}\\d(?!\\d)")

    fun maskSensitive(text: String): String =
        text.replace(OTP_RE, "OTP ••••")
            .replace(PHONE_RE, "••••••••••")
            .replace(EMAIL_RE, "•••@•••")
            .replace(AADHAAR_RE, "•••• •••• ••••")
            .replace(PAN_RE, "••••••••••")

    /** Personal data dikha to hub/sandbox ko kabhi nahi. */
    fun containsPersonalData(text: String): Boolean =
        PHONE_RE.containsMatchIn(text) || EMAIL_RE.containsMatchIn(text) ||
            AADHAAR_RE.containsMatchIn(text) || PAN_RE.containsMatchIn(text) ||
            CARD_RE.containsMatchIn(text) || OTP_RE.containsMatchIn(text)

    // ---------- C17: custom connector generator ----------

    enum class ToolKind { READ, WRITE }
    enum class ConnectorState { DRAFT, TESTED, APPROVED, REJECTED }

    data class ConnectorTool(
        val name: String,
        val method: String,
        val path: String,
        val kind: ToolKind,
        val params: List<String> = emptyList()
    )

    data class Connector(
        val id: String,
        val name: String,
        val source: String, // openapi | mcp
        val domain: String,
        val tools: List<ConnectorTool>,
        val state: ConnectorState = ConnectorState.DRAFT,
        val authHeaderName: String = "",
        val createdAtMs: Long = 0L
    )

    const val MAX_TOOLS = 50

    fun domainOf(urlRaw: String): String? = runCatching {
        val uri = URI(urlRaw.trim())
        if (uri.scheme != "https") return null
        uri.host?.lowercase()?.takeIf { it.contains('.') }
    }.getOrNull()

    /** Domain allowlist: exact ya subdomain, wildcard nahi. */
    fun domainAllowed(domain: String, allowlist: List<String>): Boolean {
        val d = domain.lowercase().trim()
        if (d.isEmpty() || d.contains('*')) return false
        return allowlist.map { it.lowercase().trim() }
            .filter { it.isNotEmpty() && !it.contains('*') }
            .any { d == it || d.endsWith(".$it") }
    }

    private fun kindOf(method: String): ToolKind =
        if (method.uppercase() in setOf("GET", "HEAD", "OPTIONS")) ToolKind.READ
        else ToolKind.WRITE

    /**
     * OpenAPI JSON -> tool schema. Sirf paths/methods/params;
     * example/default values (secret ho sakta hai) kabhi nahi
     * uthate. Domain servers[0].url se, allowlist lazmi.
     */
    fun connectorFromOpenApi(
        specJson: String,
        allowlist: List<String>,
        nowMs: Long
    ): Connector? {
        if (specJson.length > 512_000) return null
        val root = runCatching { JSONObject(specJson) }.getOrNull() ?: return null
        val serverUrl = root.optJSONArray("servers")?.optJSONObject(0)
            ?.optString("url", "") ?: ""
        val domain = domainOf(serverUrl) ?: return null
        if (!domainAllowed(domain, allowlist)) return null
        val name = root.optJSONObject("info")?.optString("title", "")
            ?.trim()?.take(60)?.ifEmpty { domain } ?: domain
        val paths = root.optJSONObject("paths") ?: return null
        val tools = mutableListOf<ConnectorTool>()
        val pathKeys = paths.keys()
        while (pathKeys.hasNext() && tools.size < MAX_TOOLS) {
            val path = pathKeys.next()
            if (!path.startsWith("/")) continue
            val ops = paths.optJSONObject(path) ?: continue
            for (method in listOf("get", "post", "put", "patch", "delete")) {
                val op = ops.optJSONObject(method) ?: continue
                if (tools.size >= MAX_TOOLS) break
                val opName = op.optString("operationId", "").trim()
                    .ifEmpty { "${method}_${slug(path)}" }.take(64)
                val params = mutableListOf<String>()
                val arr = op.optJSONArray("parameters")
                if (arr != null) {
                    for (i in 0 until minOf(arr.length(), 20)) {
                        val p = arr.optJSONObject(i) ?: continue
                        val pn = p.optString("name", "").trim().take(48)
                        if (pn.isNotEmpty() && !isSecretName(pn)) params += pn
                    }
                }
                tools += ConnectorTool(opName, method.uppercase(), path.take(200), kindOf(method), params)
            }
        }
        if (tools.isEmpty()) return null
        val authName = root.optJSONObject("components")
            ?.optJSONObject("securitySchemes")?.let { schemes ->
                val k = schemes.keys()
                var found = ""
                while (k.hasNext() && found.isEmpty()) {
                    val s = schemes.optJSONObject(k.next()) ?: continue
                    val hn = s.optString("name", "").trim()
                    if (s.optString("in", "") == "header" && hn.isNotEmpty()) found = hn.take(48)
                }
                found
            } ?: ""
        return Connector(
            id = "cn-${slug(name)}-${nowMs.toString(36)}",
            name = name, source = "openapi", domain = domain,
            tools = tools, state = ConnectorState.DRAFT,
            authHeaderName = authName, createdAtMs = nowMs
        )
    }

    fun isSecretName(name: String): Boolean =
        name.lowercase().let {
            it.contains("password") || it.contains("secret") ||
                it.contains("token") || it.contains("api_key") ||
                it.contains("apikey") || it == "pin" || it == "otp"
        }

    /** MCP URL -> draft connector (tools user baad me test kare). */
    fun connectorFromMcpUrl(
        urlRaw: String,
        allowlist: List<String>,
        nowMs: Long
    ): Connector? {
        val domain = domainOf(urlRaw) ?: return null
        if (!domainAllowed(domain, allowlist)) return null
        return Connector(
            id = "cn-mcp-${slug(domain)}-${nowMs.toString(36)}",
            name = "MCP $domain", source = "mcp", domain = domain,
            tools = listOf(
                ConnectorTool("mcp_list_tools", "GET", "/mcp", ToolKind.READ),
                ConnectorTool("mcp_call_tool", "POST", "/mcp", ToolKind.WRITE)
            ),
            state = ConnectorState.DRAFT, createdAtMs = nowMs
        )
    }

    data class SandboxTestResult(val ok: Boolean, val lines: List<String>)

    /**
     * Sandbox test: schema ki jaanch, NETWORK BILKUL NAHI.
     * Har tool ka naam/path/method sahi ho, secret param na
     * ho, domain allowlist me ho — tabhi TESTED banta hai.
     */
    fun sandboxTestConnector(
        connector: Connector,
        allowlist: List<String>
    ): SandboxTestResult {
        val lines = mutableListOf<String>()
        var ok = true
        if (!domainAllowed(connector.domain, allowlist)) {
            ok = false; lines += "Domain allowlist me nahi: ${connector.domain}"
        } else lines += "Domain allowlist me hai: ${connector.domain}"
        if (connector.tools.isEmpty()) { ok = false; lines += "Koi tool nahi" }
        for (tool in connector.tools) {
            if (!tool.path.startsWith("/") || tool.name.isBlank()) {
                ok = false; lines += "Tool kharab: ${tool.name}"
            }
            if (tool.params.any { isSecretName(it) }) {
                ok = false; lines += "Secret param mana hai: ${tool.name}"
            }
        }
        val writes = connector.tools.count { it.kind == ToolKind.WRITE }
        lines += "${connector.tools.size} tool (${connector.tools.size - writes} read, $writes write)"
        lines += "Sandbox test me network call nahi hua"
        if (ok) lines += "Test pass — ab user approve kare to catalogue me jayega"
        return SandboxTestResult(ok, lines)
    }

    fun markTested(connector: Connector, result: SandboxTestResult): Connector =
        if (result.ok && connector.state == ConnectorState.DRAFT)
            connector.copy(state = ConnectorState.TESTED) else connector

    /** Approve sirf TESTED ke baad, user ke haath se. */
    fun approveConnector(connector: Connector, userApproved: Boolean): Connector =
        if (userApproved && connector.state == ConnectorState.TESTED)
            connector.copy(state = ConnectorState.APPROVED) else connector

    enum class InvokeDecision {
        ALLOWED_READ, ALLOWED_WRITE_APPROVED,
        BLOCKED_UNREVIEWED, BLOCKED_WRITE_NO_APPROVAL, BLOCKED_NO_TOOL
    }

    /**
     * Done-bar: unreviewed connector write nahi kar sakta.
     * Approved ke baad bhi har WRITE par usi waqt ka user
     * approval lazmi; read approved par chal sakta hai.
     */
    fun invokeDecision(
        connector: Connector,
        toolName: String,
        userApprovedWrite: Boolean
    ): InvokeDecision {
        val tool = connector.tools.firstOrNull { it.name == toolName }
            ?: return InvokeDecision.BLOCKED_NO_TOOL
        if (connector.state != ConnectorState.APPROVED)
            return InvokeDecision.BLOCKED_UNREVIEWED
        return if (tool.kind == ToolKind.READ) InvokeDecision.ALLOWED_READ
        else if (userApprovedWrite) InvokeDecision.ALLOWED_WRITE_APPROVED
        else InvokeDecision.BLOCKED_WRITE_NO_APPROVAL
    }

    fun connectorLine(c: Connector): String =
        "${c.name} (${c.source}, ${c.domain}) — ${c.tools.size} tool, haalat: ${c.state}" +
            if (c.state != ConnectorState.APPROVED) " — write band hai jab tak approve na ho" else ""

    // ---------- C18: sandboxed code transform ----------

    const val MAX_CODE_CHARS = 8_000
    const val MAX_INPUT_CHARS = 20_000
    const val MAX_OUTPUT_CHARS = 20_000
    const val SANDBOX_TIMEOUT_MS = 2_000
    const val MAX_OPS = 20

    /** Declarative ops hi chalte hain — eval/Function nahi. */
    val ALLOWED_OPS = setOf(
        "trim", "upper", "lower", "title", "replace", "split_join",
        "lines_sort", "lines_unique", "lines_count", "word_count",
        "sum_numbers", "extract_numbers", "mask_sensitive", "template"
    )

    data class TransformOp(val op: String, val arg1: String = "", val arg2: String = "")

    data class TransformRequest(
        val ops: List<TransformOp>,
        val input: String,
        val userApproved: Boolean
    )

    enum class TransformGate {
        READY, BLOCKED_NO_APPROVAL, BLOCKED_PERSONAL_DATA,
        BLOCKED_BAD_OP, BLOCKED_TOO_BIG, BLOCKED_EMPTY
    }

    /**
     * Hub ko bhejne se pehle ka gate: approve lazmi, personal
     * data kabhi nahi, sirf allowed ops, size cap. Escape
     * koshish (eval/fetch/process jaisi op ya arg) reject.
     */
    fun transformGate(req: TransformRequest): TransformGate {
        if (!req.userApproved) return TransformGate.BLOCKED_NO_APPROVAL
        if (req.input.isEmpty() || req.ops.isEmpty()) return TransformGate.BLOCKED_EMPTY
        if (req.input.length > MAX_INPUT_CHARS || req.ops.size > MAX_OPS ||
            req.ops.sumOf { it.op.length + it.arg1.length + it.arg2.length } > MAX_CODE_CHARS
        ) return TransformGate.BLOCKED_TOO_BIG
        if (containsPersonalData(req.input) ||
            req.ops.any { containsPersonalData(it.arg1) || containsPersonalData(it.arg2) }
        ) return TransformGate.BLOCKED_PERSONAL_DATA
        val banned = listOf(
            "eval", "function", "fetch", "process", "require", "import",
            "globalthis", "constructor", "__proto__", "prototype", "deno", "bun"
        )
        for (op in req.ops) {
            if (op.op !in ALLOWED_OPS) return TransformGate.BLOCKED_BAD_OP
            val blob = (op.arg1 + " " + op.arg2).lowercase()
            if (banned.any { blob.contains(it) }) return TransformGate.BLOCKED_BAD_OP
        }
        return TransformGate.READY
    }

    /**
     * Wahi ops phone par bhi (preview / hub band ho to sach
     * batao). Hub wala result hi asal hai; ye deterministic
     * mirror hai, dono ka output ek jaisa hona chahiye.
     */
    fun runTransformLocal(req: TransformRequest): String? {
        if (transformGate(req) != TransformGate.READY) return null
        var cur = req.input
        for (op in req.ops) {
            cur = when (op.op) {
                "trim" -> cur.trim()
                "upper" -> cur.uppercase()
                "lower" -> cur.lowercase()
                "title" -> cur.split(Regex("\\s+")).joinToString(" ") {
                    it.replaceFirstChar { c -> c.uppercase() }
                }
                "replace" -> if (op.arg1.isEmpty()) cur else cur.replace(op.arg1, op.arg2)
                "split_join" -> cur.split(op.arg1.ifEmpty { "," })
                    .map { it.trim() }.filter { it.isNotEmpty() }
                    .joinToString(op.arg2.ifEmpty { ", " })
                "lines_sort" -> cur.lines().map { it.trim() }
                    .filter { it.isNotEmpty() }.sorted().joinToString("\n")
                "lines_unique" -> cur.lines().map { it.trim() }
                    .filter { it.isNotEmpty() }.distinct().joinToString("\n")
                "lines_count" -> cur.lines().count { it.isNotBlank() }.toString()
                "word_count" -> cur.split(Regex("\\s+"))
                    .count { it.isNotBlank() }.toString()
                "extract_numbers" -> Regex("-?\\d+(?:\\.\\d+)?")
                    .findAll(cur).map { it.value }.joinToString(", ")
                "sum_numbers" -> {
                    val sum = Regex("-?\\d+(?:\\.\\d+)?").findAll(cur)
                        .sumOf { it.value.toDoubleOrNull() ?: 0.0 }
                    if (sum % 1.0 == 0.0) sum.toLong().toString() else sum.toString()
                }
                "mask_sensitive" -> maskSensitive(cur)
                "template" -> op.arg1.replace("{input}", cur).take(MAX_OUTPUT_CHARS)
                else -> return null
            }
            if (cur.length > MAX_OUTPUT_CHARS) return null
        }
        return cur
    }

    // ---------- store (phone par hi) ----------

    private const val PREFS = "spaces_connectors_1890"

    fun saveSpaces(context: Context, spaces: List<Space>) {
        val arr = JSONArray()
        for (s in spaces.take(MAX_SPACES)) {
            arr.put(JSONObject()
                .put("id", s.id).put("templateId", s.templateId)
                .put("title", s.title)
                .put("fields", JSONArray(s.fields))
                .put("values", JSONObject(s.values))
                .put("pinned", s.pinned)
                .put("refreshMinutes", s.refreshMinutes)
                .put("createdAtMs", s.createdAtMs)
                .put("updatedAtMs", s.updatedAtMs))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("spaces", arr.toString()).apply()
    }

    fun loadSpaces(context: Context): List<Space> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("spaces", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Space>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val fields = mutableListOf<String>()
            val fa = o.optJSONArray("fields")
            if (fa != null) for (j in 0 until fa.length()) fields += fa.optString(j)
            val values = mutableMapOf<String, String>()
            val vo = o.optJSONObject("values")
            if (vo != null) {
                val k = vo.keys()
                while (k.hasNext()) { val key = k.next(); values[key] = vo.optString(key) }
            }
            out += Space(
                id = o.optString("id"), templateId = o.optString("templateId"),
                title = o.optString("title"), fields = fields, values = values,
                pinned = o.optBoolean("pinned", true),
                refreshMinutes = o.optInt("refreshMinutes", 60),
                createdAtMs = o.optLong("createdAtMs"),
                updatedAtMs = o.optLong("updatedAtMs")
            )
        }
        return out
    }

    fun saveConnectors(context: Context, connectors: List<Connector>) {
        val arr = JSONArray()
        for (c in connectors.take(30)) {
            val tools = JSONArray()
            for (t in c.tools) tools.put(JSONObject()
                .put("name", t.name).put("method", t.method)
                .put("path", t.path).put("kind", t.kind.name)
                .put("params", JSONArray(t.params)))
            arr.put(JSONObject()
                .put("id", c.id).put("name", c.name)
                .put("source", c.source).put("domain", c.domain)
                .put("tools", tools).put("state", c.state.name)
                .put("authHeaderName", c.authHeaderName)
                .put("createdAtMs", c.createdAtMs))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("connectors", arr.toString()).apply()
    }

    fun loadConnectors(context: Context): List<Connector> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("connectors", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Connector>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val tools = mutableListOf<ConnectorTool>()
            val ta = o.optJSONArray("tools")
            if (ta != null) for (j in 0 until ta.length()) {
                val t = ta.optJSONObject(j) ?: continue
                val params = mutableListOf<String>()
                val pa = t.optJSONArray("params")
                if (pa != null) for (k in 0 until pa.length()) params += pa.optString(k)
                tools += ConnectorTool(
                    t.optString("name"), t.optString("method"),
                    t.optString("path"),
                    runCatching { ToolKind.valueOf(t.optString("kind")) }
                        .getOrDefault(ToolKind.WRITE),
                    params
                )
            }
            out += Connector(
                id = o.optString("id"), name = o.optString("name"),
                source = o.optString("source"), domain = o.optString("domain"),
                tools = tools,
                state = runCatching { ConnectorState.valueOf(o.optString("state")) }
                    .getOrDefault(ConnectorState.DRAFT),
                authHeaderName = o.optString("authHeaderName"),
                createdAtMs = o.optLong("createdAtMs")
            )
        }
        return out
    }

    fun saveAllowlist(context: Context, domains: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("allowlist", JSONArray(domains).toString()).apply()
    }

    fun loadAllowlist(context: Context): List<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("allowlist", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).map { arr.optString(it) }
            .filter { it.isNotBlank() }
    }

    // ---------- hub sandbox client (device-signed) ----------

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    sealed interface HubResult {
        data class Ok(val output: String, val opsRun: Int) : HubResult
        data class Failed(val reason: String) : HubResult
    }

    /**
     * Hub POST /api/sandbox/transform — gate pehle phone par,
     * phir device-signed call. Personal data gate par hi ruk
     * jata hai, network tak jata hi nahi.
     */
    suspend fun runTransformOnHub(
        context: Context,
        req: TransformRequest
    ): HubResult {
        val gate = transformGate(req)
        if (gate != TransformGate.READY) return HubResult.Failed(gate.name.lowercase())
        val opsArr = JSONArray()
        for (op in req.ops) opsArr.put(JSONObject()
            .put("op", op.op).put("arg1", op.arg1).put("arg2", op.arg2))
        val body = JSONObject()
            .put("ops", opsArr)
            .put("input", req.input)
            .put("approved", true)
            .put("timeout_ms", SANDBOX_TIMEOUT_MS)
        val deviceId = runCatching { PairingManager.deviceId(context) }
            .getOrNull()?.takeIf { it.isNotBlank() }
            ?: return HubResult.Failed("not_paired")
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId\n$nonce\n$ts\n${DocConfirmClient.sortedJson(body)}"
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return HubResult.Failed("not_paired")
        val json = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${PairingManager.HUB_URL}/api/sandbox/transform")
                    .addHeader("x-device-id", deviceId)
                    .addHeader("x-nonce", nonce)
                    .addHeader("x-ts", ts.toString())
                    .addHeader("x-signature", sig)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                    runCatching { JSONObject(text) }.getOrNull()
                }
            }.getOrNull()
        } ?: return HubResult.Failed("network")
        if (!json.optBoolean("ok", false)) {
            return HubResult.Failed(
                json.optString("error", "sandbox_unavailable")
                    .ifBlank { "sandbox_unavailable" }
            )
        }
        return HubResult.Ok(
            output = json.optString("output", "").take(MAX_OUTPUT_CHARS),
            opsRun = json.optInt("ops_run", req.ops.size)
        )
    }

    /** Audit ke liye chhota hash — content kabhi log nahi. */
    fun contentHash(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)
}
