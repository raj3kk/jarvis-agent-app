package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * 1.85.0-PRO (vc150) — Share + surface.
 *
 * B5 webhook/email-forward/share-to-Jarvis triggers (auth-gated:
 * webhook secret sirf hash store, galat secret = reject; share
 * intent pending card banta hai, khud kuch run nahi hota),
 * B9 sub-automation call + error policy (retry/skip/rollback/
 * stop; send-step auto-retry KABHI nahi) + cooldown/caps/
 * concurrency, B11 import/export/share automation (secrets-strip
 * mandatory + permission preview + sensitive steps highlighted),
 * B14 permission health per automation, B16 AI fix/explain +
 * version history/revert (proposal auto-apply kabhi nahi),
 * A8 SKILL.md/MCP format compat (export->import round-trip),
 * A9 per-app reliability matrix (honest status, fail par graceful
 * handover), C7 Library/artifacts surface (HTML sandbox: script/
 * network default band), C8 native widgets (approval card hamesha
 * native deterministic, LLM HTML kabhi nahi).
 *
 * SL-1..17 + speaking rules laagu: paisa/PIN/OTP/captcha kabhi
 * auto nahi; bahar se aaya text untrusted data hai.
 */
object ShareSurface {

    // ---------- B5: webhook + share + email-forward triggers ----------

    data class WebhookConfig(
        val id: String,
        val secretHash: String,
        val automationName: String,
        val commandTemplate: String,
        val enabled: Boolean = true,
        val createdAtMs: Long = 0L
    )

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Naya secret — caller ko EK baar dikhao, store sirf hash hota hai. */
    fun generateWebhookSecret(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return "jwh_" + bytes.joinToString("") { "%02x".format(it) }
    }

    fun newWebhookConfig(secret: String, automationName: String, commandTemplate: String, nowMs: Long): WebhookConfig =
        WebhookConfig(
            id = "wh_" + UUID.randomUUID().toString().take(8),
            secretHash = sha256Hex(secret),
            automationName = automationName.trim(),
            commandTemplate = commandTemplate.trim(),
            createdAtMs = nowMs
        )

    /** Auth gate: band webhook ya galat secret = reject. Hash compare constant-time. */
    fun verifyWebhook(config: WebhookConfig, presentedSecret: String): Boolean {
        if (!config.enabled || presentedSecret.isBlank()) return false
        val presented = sha256Hex(presentedSecret).toByteArray()
        val stored = config.secretHash.toByteArray()
        if (presented.size != stored.size) return false
        var diff = 0
        for (i in presented.indices) diff = diff or (presented[i].toInt() xor stored[i].toInt())
        return diff == 0
    }

    data class WebhookEvent(val command: String, val source: String, val receivedAtMs: Long)

    /**
     * Webhook payload -> command. Sirf command/message field,
     * length cap, OTP/PIN wala payload reject (bahar se OTP kabhi
     * andar nahi aayega). Command approval chain se hi chalega.
     */
    fun parseWebhookPayload(json: String, nowMs: Long): WebhookEvent? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val raw = obj.optString("command").ifBlank { obj.optString("message") }.trim()
        if (raw.isBlank() || raw.length > 500) return null
        if (TriageTrust.containsOtp(raw)) return null
        return WebhookEvent(raw, obj.optString("source", "webhook").take(40), nowMs)
    }

    fun renderWebhookCommand(config: WebhookConfig, event: WebhookEvent): String =
        if (config.commandTemplate.contains("{{command}}"))
            config.commandTemplate.replace("{{command}}", event.command)
        else event.command

    data class SharedItem(
        val id: String,
        val kind: String, // link | text
        val title: String,
        val body: String,
        val url: String,
        val receivedAtMs: Long
    )

    private val URL_RE = Regex("https?://[^\\s]+")

    /** Share-to-Jarvis: dusri app se share hua text/link pending card banta hai. */
    fun parseSharedText(subject: String?, text: String?, nowMs: Long): SharedItem? {
        val body = text?.trim().orEmpty()
        if (body.isBlank()) return null
        val url = URL_RE.find(body)?.value?.trimEnd('.', ',', ')').orEmpty()
        return SharedItem(
            id = "sh_" + UUID.randomUUID().toString().take(8),
            kind = if (url.isNotBlank()) "link" else "text",
            title = subject?.trim()?.take(120).orEmpty()
                .ifBlank { body.lineSequence().firstOrNull()?.take(80).orEmpty() },
            body = body.take(4000),
            url = url,
            receivedAtMs = nowMs
        )
    }

    /** Shared item par kya kar sakte ho — user tap kare tabhi command banta hai. */
    fun sharedItemActions(item: SharedItem): List<Pair<String, String>> =
        if (item.kind == "link") listOf(
            "Summary banao" to "Is link ka summary banao: ${item.url}",
            "Yaad rakho" to "Ye link yaad rakho: ${item.url} ${item.title}",
            "Watch lagao" to "Is page par badlaav watch lagao: ${item.url}"
        ) else listOf(
            "Summary banao" to "Is text ka summary banao: ${item.body.take(500)}",
            "Yaad rakho" to "Ye yaad rakho: ${item.body.take(500)}",
            "Automation banao" to "Is kaam ki automation banao: ${item.body.take(300)}"
        )

    /**
     * Email-forward trigger: sirf allowlist wale sender ka forward
     * command draft banta hai; baaki reject. Draft bhi approval se
     * hi chalega — email se seedha execution kabhi nahi.
     */
    fun parseEmailForward(
        from: String, subject: String, body: String,
        allowlist: List<String>, nowMs: Long
    ): WebhookEvent? {
        val sender = from.trim().lowercase()
        if (allowlist.none { it.trim().lowercase() == sender }) return null
        val command = subject.trim().removePrefix("Fwd:").removePrefix("FW:").trim()
            .ifBlank { body.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty() }
        if (command.isBlank() || command.length > 500) return null
        if (TriageTrust.containsOtp(command)) return null
        return WebhookEvent(command, "email:$sender", nowMs)
    }

    // ---------- B9: sub-automation + error policy + caps ----------

    enum class ErrorPolicy { RETRY, SKIP, ROLLBACK, STOP }
    enum class ErrorAction { RETRY_STEP, SKIP_STEP, ROLLBACK_RUN, STOP_RUN, ASK_USER }

    private val SEND_STEP_KINDS = setOf("send", "post", "pay", "call", "delete", "submit")

    /**
     * Per-step error policy. Send/post/pay/call/delete/submit step
     * auto-retry KABHI nahi (duplicate send ka risk) — policy retry
     * ho tab bhi ASK_USER. Baaki step max 2 retry.
     */
    fun decideOnError(stepKind: String, policy: ErrorPolicy, attempt: Int): ErrorAction {
        val kind = stepKind.trim().lowercase()
        return when (policy) {
            ErrorPolicy.RETRY ->
                if (kind in SEND_STEP_KINDS) ErrorAction.ASK_USER
                else if (attempt < 2) ErrorAction.RETRY_STEP else ErrorAction.STOP_RUN
            ErrorPolicy.SKIP ->
                if (kind in SEND_STEP_KINDS) ErrorAction.ASK_USER else ErrorAction.SKIP_STEP
            ErrorPolicy.ROLLBACK -> ErrorAction.ROLLBACK_RUN
            ErrorPolicy.STOP -> ErrorAction.STOP_RUN
        }
    }

    data class CallGraphResult(val ok: Boolean, val chain: List<String>, val problem: String)

    /** Sub-automation call chain: cycle aur depth>3 reject (loop/spam cap). */
    fun resolveCallChain(
        start: String,
        calls: Map<String, List<String>>,
        maxDepth: Int = 3
    ): CallGraphResult {
        val chain = ArrayList<String>()
        fun visit(name: String, depth: Int, path: List<String>): String? {
            if (name in path) return "Cycle hai: ${(path + name).joinToString(" -> ")}"
            if (depth > maxDepth) return "Sub-automation depth $maxDepth se zyada hai: $name"
            chain.add(name)
            for (next in calls[name].orEmpty()) {
                visit(next, depth + 1, path + name)?.let { return it }
            }
            return null
        }
        val problem = visit(start, 0, emptyList())
        return CallGraphResult(problem == null, chain, problem.orEmpty())
    }

    data class RunGate(val allowed: Boolean, val reason: String)

    /** Cooldown + ghante ki cap + concurrency — teeno pass tabhi run. */
    fun runGate(
        lastRunMs: Long?, nowMs: Long, cooldownMin: Int,
        runsLastHour: Int, maxRunsPerHour: Int,
        runningNow: Int, maxConcurrent: Int
    ): RunGate {
        if (runningNow >= maxConcurrent.coerceAtLeast(1))
            return RunGate(false, "Abhi $runningNow run chal rahe hain — concurrency cap $maxConcurrent hai.")
        if (runsLastHour >= maxRunsPerHour.coerceAtLeast(1))
            return RunGate(false, "Ghante ki cap $maxRunsPerHour poori ho gayi — spam rokne ke liye ruka hai.")
        if (lastRunMs != null && cooldownMin > 0) {
            val waitMs = lastRunMs + cooldownMin * 60_000L - nowMs
            if (waitMs > 0) return RunGate(false, "Cooldown chal raha hai — ${waitMs / 60_000 + 1} minute baad chalega.")
        }
        return RunGate(true, "")
    }

    // ---------- B11: import/export/share (secrets-strip + preview) ----------

    private val SECRET_KEY_RE = Regex(
        "(?i)(password|passwd|secret|token|api[_-]?key|otp|pin|cookie|auth|credential|private[_-]?key)"
    )

    /** Recursive secrets-strip: secret-naam wali har key export se bahar. */
    fun stripSecrets(value: Any?): Any? = when (value) {
        is JSONObject -> JSONObject().apply {
            for (key in value.keys()) {
                if (!SECRET_KEY_RE.containsMatchIn(key)) put(key, stripSecrets(value.opt(key)))
            }
        }
        is JSONArray -> JSONArray().apply {
            for (i in 0 until value.length()) put(stripSecrets(value.opt(i)))
        }
        else -> value
    }

    const val EXPORT_SCHEMA = "jarvis-automation/1"

    fun exportAutomation(automation: JSONObject): String {
        val clean = stripSecrets(automation) as JSONObject
        return JSONObject().apply {
            put("schema", EXPORT_SCHEMA)
            put("exported_by", "Jarvis")
            put("automation", clean)
        }.toString(2)
    }

    data class ImportPreview(
        val ok: Boolean,
        val name: String,
        val sensitiveSteps: List<String>,
        val permissions: List<String>,
        val problem: String
    )

    private val SENSITIVE_STEP_RE = Regex("(?i)\\b(send|bhejo|post|pay|payment|delete|call|submit|otp|pin)\\b")

    /** Import se pehle preview: sensitive steps + permissions saaf dikhenge. */
    fun previewImport(exportJson: String): ImportPreview {
        val root = runCatching { JSONObject(exportJson) }.getOrNull()
            ?: return ImportPreview(false, "", emptyList(), emptyList(), "JSON samajh nahi aaya.")
        if (root.optString("schema") != EXPORT_SCHEMA)
            return ImportPreview(false, "", emptyList(), emptyList(), "Schema ${EXPORT_SCHEMA} nahi hai — import nahi hoga.")
        val auto = root.optJSONObject("automation")
            ?: return ImportPreview(false, "", emptyList(), emptyList(), "Automation data nahi mila.")
        // Import file me secret aa jaye to bhi strip — dusre ka secret kabhi store nahi.
        val clean = stripSecrets(auto) as JSONObject
        val steps = ArrayList<String>()
        val arr = clean.optJSONArray("steps")
        if (arr != null) for (i in 0 until arr.length()) steps.add(arr.optString(i))
        if (steps.isEmpty()) clean.optString("command").takeIf { it.isNotBlank() }?.let { steps.add(it) }
        val sensitive = steps.filter { SENSITIVE_STEP_RE.containsMatchIn(it) }
        val perms = requiredPermissions(steps, clean.optString("triggerKind", "time"))
        return ImportPreview(
            ok = true,
            name = clean.optString("name", "Bina naam automation"),
            sensitiveSteps = sensitive,
            permissions = perms,
            problem = ""
        )
    }

    // ---------- B14: permission health ----------

    /** Automation ke steps/trigger se zaroori permissions ka map. */
    fun requiredPermissions(steps: List<String>, triggerKind: String): List<String> {
        val text = steps.joinToString(" ").lowercase()
        val perms = LinkedHashSet<String>()
        if (Regex("\\b(sms|message padho)\\b").containsMatchIn(text)) perms.add("SMS padhna")
        if (text.contains("calendar") || triggerKind == "calendar") perms.add("Calendar")
        if (text.contains("notification") || triggerKind == "notification") perms.add("Notification access")
        if (text.contains("location") || text.contains("ghar") || triggerKind == "geofence") perms.add("Location")
        if (text.contains("mic") || text.contains("voice") || text.contains("bolo")) perms.add("Microphone")
        if (text.contains("app kholo") || text.contains("screen") || text.contains("tap")) perms.add("Accessibility")
        if (triggerKind == "webhook" || triggerKind == "share") perms.add("Internet (hub)")
        return perms.toList()
    }

    data class PermissionHealth(val missing: List<String>, val healthy: Boolean, val line: String)

    /** Band permission pehle dikhe, fail baad me nahi. */
    fun permissionHealth(required: List<String>, granted: Set<String>): PermissionHealth {
        val missing = required.filter { it !in granted }
        return PermissionHealth(
            missing = missing,
            healthy = missing.isEmpty(),
            line = if (missing.isEmpty()) "Saari permission mili hui hain."
            else "Ye permission band hai: ${missing.joinToString(", ")} — automation fail hogi, pehle on karo."
        )
    }

    // ---------- B16: versions/revert + AI fix/explain ----------

    data class AutomationVersion(
        val automationName: String,
        val version: Int,
        val snapshotJson: String,
        val savedAtMs: Long,
        val note: String
    )

    fun nextVersion(existing: List<AutomationVersion>, automationName: String): Int =
        (existing.filter { it.automationName == automationName }.maxOfOrNull { it.version } ?: 0) + 1

    /** Revert: purana snapshot wapas — current pehle version ban ke save hota hai (caller). */
    fun revertTarget(versions: List<AutomationVersion>, automationName: String, version: Int): AutomationVersion? =
        versions.firstOrNull { it.automationName == automationName && it.version == version }

    /** "Kyun nahi chala" — run log se deterministic jawab, guess nahi. */
    fun explainFailure(lastError: String?, failureStreak: Int, enabled: Boolean): String = when {
        !enabled -> "Automation band hai — isliye nahi chali. On karne par chalegi."
        lastError.isNullOrBlank() && failureStreak == 0 -> "Koi fail record nahi hai — pichla run theek gaya tha."
        lastError?.contains("permission", true) == true ->
            "Permission band hone se fail hui: $lastError. Permission health me dekh ke on karo."
        lastError?.contains("network", true) == true || lastError?.contains("internet", true) == true ->
            "Internet/network ki wajah se fail hui: $lastError. Net aane par dobara chalegi."
        lastError?.contains("login", true) == true || lastError?.contains("session", true) == true ->
            "Login/session khatam ho gaya tha: $lastError. Ek baar khud login karke phir chalao."
        else -> "Pichla fail: ${lastError ?: "wajah record nahi"} (lagatar $failureStreak fail)."
    }

    /** AI fix prompt — secrets-strip kiya hua automation + redacted log hi jayega. */
    fun aiFixPrompt(automation: JSONObject, runLog: String): String {
        val clean = stripSecrets(automation) as JSONObject
        val safeLog = runLog.replace(Regex("\\b\\d{4,8}\\b"), "•••").take(1500)
        return "Is Jarvis automation me kya galat hai? Sirf JSON diff proposal do " +
            "{\"changes\":[\"...\"],\"reason\":\"...\"} — khud apply mat karo.\n" +
            "Automation: $clean\nRun log: $safeLog"
    }

    data class AiFixProposal(val changes: List<String>, val reason: String, val autoApply: Boolean = false)

    /** Proposal parse — autoApply hamesha false, user approve kare tabhi lagega. */
    fun parseAiFixProposal(json: String): AiFixProposal? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("changes") ?: return null
        val changes = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        if (changes.isEmpty()) return null
        return AiFixProposal(changes, obj.optString("reason").take(300), autoApply = false)
    }

    // ---------- A8: SKILL.md / MCP format compat ----------

    data class SkillDoc(val name: String, val description: String, val version: String, val body: String)

    /** Apni skill SKILL.md format me export (frontmatter + body). */
    fun exportSkillMd(skill: SkillDoc): String =
        "---\nname: ${skill.name}\ndescription: ${skill.description}\nversion: ${skill.version}\n---\n\n${skill.body.trim()}\n"

    /** SKILL.md import — export ke baad round-trip me wahi skill wapas. */
    fun importSkillMd(md: String): SkillDoc? {
        val trimmed = md.trim()
        if (!trimmed.startsWith("---")) return null
        val end = trimmed.indexOf("\n---", 3)
        if (end < 0) return null
        val front = trimmed.substring(3, end)
        val fields = HashMap<String, String>()
        for (line in front.lineSequence()) {
            val idx = line.indexOf(':')
            if (idx > 0) fields[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
        }
        val name = fields["name"].orEmpty()
        if (name.isBlank()) return null
        return SkillDoc(
            name = name,
            description = fields["description"].orEmpty(),
            version = fields["version"] ?: "1.0.0",
            body = trimmed.substring(end + 4).trim()
        )
    }

    /** MCP tool schema export — dusra AI tool Jarvis skill ko pehchan sake. */
    fun exportMcpTool(skill: SkillDoc): String = JSONObject().apply {
        put("name", skill.name.replace(Regex("[^a-zA-Z0-9_-]"), "_"))
        put("description", skill.description)
        put("inputSchema", JSONObject().apply {
            put("type", "object")
            put("properties", JSONObject().apply {
                put("input", JSONObject().apply {
                    put("type", "string")
                    put("description", "User ka kaam apne shabdon me")
                })
            })
            put("required", JSONArray(listOf("input")))
        })
        put("annotations", JSONObject().apply {
            put("requiresApproval", true)
            put("version", skill.version)
        })
    }.toString(2)

    // ---------- A9: per-app reliability matrix ----------

    enum class AppStatus { TESTED_OK, PARTIAL, BLOCKED, UNTESTED }

    data class AppReliability(
        val app: String,
        val packageName: String,
        val status: AppStatus,
        val note: String,
        val okRuns: Int = 0,
        val failRuns: Int = 0
    ) {
        val scoreLine: String
            get() = when (status) {
                AppStatus.TESTED_OK -> "Pakka chalta hai"
                AppStatus.PARTIAL -> "Aadha chalta hai — kuch step tumhe karna pad sakta hai"
                AppStatus.BLOCKED -> "App rokta hai — Jarvis haath se karne ko kahega"
                AppStatus.UNTESTED -> "Abhi test nahi hua — pehle run par dhyaan rakho"
            } + if (okRuns + failRuns > 0) " ($okRuns sahi / $failRuns fail)" else ""
    }

    /** Top-10 honest matrix — jo test nahi, wo UNTESTED hi dikhega, jhooth nahi. */
    fun defaultReliabilityMatrix(): List<AppReliability> = listOf(
        AppReliability("WhatsApp", "com.whatsapp", AppStatus.PARTIAL, "Notification draft confirm par; unofficial automation kabhi nahi"),
        AppReliability("Chrome", "com.android.chrome", AppStatus.TESTED_OK, "Browser agent se chalta hai"),
        AppReliability("YouTube", "com.google.android.youtube", AppStatus.PARTIAL, "Search/play theek, upload approval par"),
        AppReliability("Instagram", "com.instagram.android", AppStatus.PARTIAL, "Post approval par; automation rok sakta hai"),
        AppReliability("Gmail", "com.google.android.gm", AppStatus.PARTIAL, "WebView login Chrome par jata hai (Google policy)"),
        AppReliability("Google Maps", "com.google.android.apps.maps", AppStatus.UNTESTED, ""),
        AppReliability("PhonePe", "com.phonepe.app", AppStatus.BLOCKED, "Payment app — paisa/PIN hamesha tum khud (SL-1)"),
        AppReliability("IRCTC", "cris.org.in.prs.ima", AppStatus.UNTESTED, "Booking me payment tum khud karoge"),
        AppReliability("Amazon", "in.amazon.mShop.android.shopping", AppStatus.UNTESTED, "Compare/cart tak Jarvis, payment tum"),
        AppReliability("Settings", "com.android.settings", AppStatus.TESTED_OK, "Accessibility/Shizuku se")
    )

    /** Asli run result se matrix update — score sach par banta hai. */
    fun recordAppResult(matrix: List<AppReliability>, packageName: String, ok: Boolean): List<AppReliability> =
        matrix.map {
            if (it.packageName != packageName) it
            else it.copy(
                okRuns = it.okRuns + if (ok) 1 else 0,
                failRuns = it.failRuns + if (ok) 0 else 1,
                status = when {
                    it.status == AppStatus.BLOCKED -> AppStatus.BLOCKED
                    ok && it.failRuns == 0 -> AppStatus.TESTED_OK
                    else -> AppStatus.PARTIAL
                }
            )
        }

    /** Fail par graceful handover — atka nahi, saaf bata ke haath deta hai. */
    fun handoverLine(app: String, step: String): String =
        "$app me \"$step\" wala step main nahi kar paaya — ye step tum haath se kar do, baaki main sambhal lunga."

    // ---------- C7: Library / artifacts surface ----------

    enum class ArtifactKind { DOC, SHEET, DASHBOARD, NOTE }

    data class LibraryArtifact(
        val id: String,
        val kind: ArtifactKind,
        val title: String,
        val body: String,
        val createdAtMs: Long
    )

    fun newArtifact(kind: ArtifactKind, title: String, body: String, nowMs: Long): LibraryArtifact =
        LibraryArtifact("art_" + UUID.randomUUID().toString().take(8), kind, title.trim().take(120), body.take(50_000), nowMs)

    /** Shelves: kind ke hisaab se group, naya pehle. Banaya hua chat me khoye nahi. */
    fun shelves(artifacts: List<LibraryArtifact>): Map<ArtifactKind, List<LibraryArtifact>> =
        artifacts.sortedByDescending { it.createdAtMs }.groupBy { it.kind }

    /**
     * HTML dashboard sandbox policy: script, bahar ka network
     * (http/https src), form submit — sab band default. Sirf
     * static HTML/CSS chalega.
     */
    fun htmlSandboxViolations(html: String): List<String> {
        val lower = html.lowercase()
        val violations = ArrayList<String>()
        if (lower.contains("<script")) violations.add("script band hai")
        if (Regex("(src|href)\\s*=\\s*[\"']https?://").containsMatchIn(lower)) violations.add("bahar ka network band hai")
        if (lower.contains("<form")) violations.add("form submit band hai")
        if (lower.contains("javascript:")) violations.add("javascript: link band hai")
        if (lower.contains("<iframe")) violations.add("iframe band hai")
        return violations
    }

    fun artifactShareText(artifact: LibraryArtifact): String =
        "${artifact.title}\n\n${artifact.body.take(4000)}"

    // ---------- C8: native widgets (approval deterministic) ----------

    data class OptionsWidget(val question: String, val options: List<String>) {
        val valid: Boolean get() = question.isNotBlank() && options.size in 2..6 && options.all { it.isNotBlank() }
    }

    data class ChartWidget(val title: String, val labels: List<String>, val values: List<Double>) {
        val valid: Boolean get() = title.isNotBlank() && labels.isNotEmpty() && labels.size == values.size
        /** Bar ki chaudai 0..1 — sabse bada value poora bar. */
        fun barFractions(): List<Double> {
            val max = values.maxOrNull()?.takeIf { it > 0 } ?: return values.map { 0.0 }
            return values.map { (it / max).coerceIn(0.0, 1.0) }
        }
    }

    /**
     * Approval card — HAMESHA native deterministic. LLM ka HTML/
     * text approval card nahi ban sakta: source "native" hi
     * chalega, aur card ka hash action se bandha hai (badla to
     * hash badla, purani approval naye action par nahi lagegi).
     */
    data class ApprovalWidget(
        val action: String,
        val detail: String,
        val source: String = "native"
    ) {
        val hash: String get() = sha256Hex("$action|$detail").take(16)
        val valid: Boolean get() = source == "native" && action.isNotBlank()
    }

    fun approvalMatches(widget: ApprovalWidget, approvedHash: String): Boolean =
        widget.valid && widget.hash == approvedHash

    // ---------- Store (on-device prefs) ----------

    private const val PREFS = "jarvis_share_surface"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun savePendingShare(context: Context, item: SharedItem) {
        prefs(context).edit().putString(
            "pending_share",
            JSONObject().apply {
                put("id", item.id); put("kind", item.kind); put("title", item.title)
                put("body", item.body); put("url", item.url); put("receivedAtMs", item.receivedAtMs)
            }.toString()
        ).commit()
    }

    fun pendingShare(context: Context): SharedItem? {
        val raw = prefs(context).getString("pending_share", null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return SharedItem(
            obj.optString("id"), obj.optString("kind", "text"), obj.optString("title"),
            obj.optString("body"), obj.optString("url"), obj.optLong("receivedAtMs")
        ).takeIf { it.body.isNotBlank() }
    }

    fun clearPendingShare(context: Context) {
        prefs(context).edit().remove("pending_share").commit()
    }

    fun saveWebhook(context: Context, config: WebhookConfig) {
        prefs(context).edit().putString(
            "webhook",
            JSONObject().apply {
                put("id", config.id); put("secretHash", config.secretHash)
                put("automationName", config.automationName)
                put("commandTemplate", config.commandTemplate)
                put("enabled", config.enabled); put("createdAtMs", config.createdAtMs)
            }.toString()
        ).commit()
    }

    fun loadWebhook(context: Context): WebhookConfig? {
        val raw = prefs(context).getString("webhook", null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return WebhookConfig(
            obj.optString("id"), obj.optString("secretHash"),
            obj.optString("automationName"), obj.optString("commandTemplate"),
            obj.optBoolean("enabled", true), obj.optLong("createdAtMs")
        ).takeIf { it.id.isNotBlank() }
    }

    fun listArtifacts(context: Context): List<LibraryArtifact> {
        val raw = prefs(context).getString("library", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            LibraryArtifact(
                obj.optString("id"),
                runCatching { ArtifactKind.valueOf(obj.optString("kind", "NOTE")) }.getOrDefault(ArtifactKind.NOTE),
                obj.optString("title"), obj.optString("body"), obj.optLong("createdAtMs")
            ).takeIf { it.id.isNotBlank() }
        }
    }

    fun addArtifact(context: Context, artifact: LibraryArtifact) {
        val all = (listOf(artifact) + listArtifacts(context)).take(100)
        val arr = JSONArray()
        for (a in all) arr.put(JSONObject().apply {
            put("id", a.id); put("kind", a.kind.name); put("title", a.title)
            put("body", a.body); put("createdAtMs", a.createdAtMs)
        })
        prefs(context).edit().putString("library", arr.toString()).commit()
    }

    fun listVersions(context: Context): List<AutomationVersion> {
        val raw = prefs(context).getString("versions", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            AutomationVersion(
                obj.optString("automationName"), obj.optInt("version"),
                obj.optString("snapshotJson"), obj.optLong("savedAtMs"), obj.optString("note")
            ).takeIf { it.automationName.isNotBlank() }
        }
    }

    fun saveVersion(context: Context, version: AutomationVersion) {
        val all = (listVersions(context) + version).takeLast(50)
        val arr = JSONArray()
        for (v in all) arr.put(JSONObject().apply {
            put("automationName", v.automationName); put("version", v.version)
            put("snapshotJson", v.snapshotJson); put("savedAtMs", v.savedAtMs); put("note", v.note)
        })
        prefs(context).edit().putString("versions", arr.toString()).commit()
    }
}
