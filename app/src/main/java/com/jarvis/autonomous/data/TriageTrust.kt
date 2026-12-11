package com.jarvis.autonomous.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.agent.NotificationTriage
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * 1.84.0-PRO (vc149) — Triage + trust.
 *
 * A4 notification/WhatsApp triage (summary + draft + confirm;
 * unofficial WhatsApp automation KABHI nahi, OTP auto-use KABHI
 * nahi), B3/B4 app-foreground/notification/calendar/SMS/call
 * triggers (ContextKind extension + wiring), B7 variables +
 * constraints, B8 AI step node (structured classify/extract/
 * route), B12 dry-run, B15 approval modes per category
 * (pay/PIN/OTP/captcha = Never HARDCODED, mode se upar),
 * B19 cost guard, C3 Feed (cited only), C5 Ideas (capped),
 * C6 proactivity controls (quiet hours + kyun bheja),
 * C10 Sentinel approval scopes + activity log, C11 model-blind
 * vault injection (secret LLM context me kabhi nahi),
 * C12 hooks v1 (debounce + rate-limit).
 *
 * Sab on-device. Notification text untrusted data hai; OTP
 * hamesha masked; draft bina user confirm ke send nahi hota.
 */
object TriageTrust {

    // ---------- A4: triage summary + draft + confirm ----------

    data class TriageEntry(
        val packageName: String,
        val sender: String,
        val text: String,
        val timestampMs: Long
    )

    data class ExpenseNote(val amountRupees: Double, val direction: String, val maskedLine: String)

    private val AMOUNT_RE = Regex("(?i)(?:rs\\.?|inr|₹)\\s*([0-9][0-9,]*\\.?[0-9]*)")

    /** B3 field parse: bank SMS/notification se amount + direction. OTP kabhi nahi nikalta. */
    fun parseExpense(text: String): ExpenseNote? {
        val lower = text.lowercase()
        val amount = AMOUNT_RE.find(text)?.groupValues?.get(1)
            ?.replace(",", "")?.toDoubleOrNull() ?: return null
        val direction = when {
            listOf("debited", "debit", "paid", "sent", "withdrawn", "kata", "bheja").any { lower.contains(it) } -> "debit"
            listOf("credited", "credit", "received", "mila", "aaya").any { lower.contains(it) } -> "credit"
            else -> return null
        }
        return ExpenseNote(amount, direction, NotificationTriage.maskOtp(text.take(120)))
    }

    /** True jab text me OTP/code hai — sirf dikhao (masked), auto-use kabhi nahi. */
    fun containsOtp(text: String): Boolean {
        val n = text.lowercase()
        return n.contains("otp") || n.contains("verification code") ||
            (n.contains("code") && Regex("\\b\\d{4,8}\\b").containsMatchIn(text))
    }

    /**
     * "Aaj kya important aaya" — on-device summary. Verbatim
     * message body summary me nahi aata: app, sender, verdict
     * count aur kharcha note hi aata hai; OTP masked rehta hai.
     */
    fun composeTriageSummary(entries: List<TriageEntry>, dayStartMs: Long): String {
        val today = entries.filter { it.timestampMs >= dayStartMs }
        if (today.isEmpty()) return "Aaj koi notification nahi aaya jo triage me aaye."
        val lines = ArrayList<String>()
        lines.add("Aaj ka triage: kul ${today.size} notification.")
        val byApp = today.groupBy { it.packageName }
        for ((pkg, items) in byApp.entries.sortedByDescending { it.value.size }) {
            val worth = items.count {
                NotificationTriage.triage(it.text, it.sender) ==
                    NotificationTriage.Verdict.WORTH_ACTING
            }
            val senders = items.map { it.sender }.filter { it.isNotBlank() }
                .distinct().take(4).joinToString(", ")
            lines.add(
                "• ${appLabel(pkg)}: ${items.size}" +
                    (if (worth > 0) ", $worth zaroori" else "") +
                    (if (senders.isNotBlank()) " — $senders" else "")
            )
        }
        val expenses = today.mapNotNull { parseExpense(it.text) }
        if (expenses.isNotEmpty()) {
            val debit = expenses.filter { it.direction == "debit" }.sumOf { it.amountRupees }
            val credit = expenses.filter { it.direction == "credit" }.sumOf { it.amountRupees }
            lines.add("Kharcha note: debit ₹${formatRupees(debit)}, credit ₹${formatRupees(credit)} (${expenses.size} bank message).")
        }
        val otpCount = today.count { containsOtp(it.text) }
        if (otpCount > 0) {
            lines.add("OTP wale $otpCount message aaye — code main kabhi khud nahi bharta, tum hi daalna.")
        }
        return lines.joinToString("\n")
    }

    fun appLabel(pkg: String): String = when (pkg) {
        "com.whatsapp" -> "WhatsApp"
        "com.instagram.android" -> "Instagram"
        "org.telegram.messenger" -> "Telegram"
        "com.facebook.orca" -> "Messenger"
        "com.google.android.apps.messaging", "com.samsung.android.messaging" -> "SMS"
        else -> pkg.substringAfterLast('.')
    }

    private fun formatRupees(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else "%.2f".format(v)

    /**
     * Draft reply — deterministic Hinglish draft. Ye sirf DRAFT
     * hai: send tabhi hoga jab user confirm kare (confirmDraft).
     * Unofficial WhatsApp automation kabhi nahi — reply sirf
     * notification ke official RemoteInput se, confirm ke baad.
     */
    fun draftReply(sender: String, text: String): String {
        val n = text.lowercase()
        return when {
            containsOtp(text) -> ""
            n.contains("kab") || n.contains("when") ->
                "Haan, main dekh ke thodi der me batata hun."
            n.contains("call") ->
                "Abhi busy hun, thodi der me call karta hun."
            n.contains("paisa") || n.contains("payment") || n.contains("paise") ->
                "Theek hai, main check karke batata hun."
            n.contains("?") -> "Haan, samajh gaya. Main jawab deta hun thodi der me."
            else -> "Theek hai, mil gaya message. Dhanyavaad."
        }
    }

    data class Draft(
        val id: String,
        val packageName: String,
        val sender: String,
        val draftText: String,
        val createdAtMs: Long,
        val confirmed: Boolean = false
    )

    /** Draft send ho sakta hai sirf confirm ke baad — ye gate test-pinned hai. */
    fun canSendDraft(draft: Draft): Boolean = draft.confirmed && draft.draftText.isNotBlank()

    // ---------- B7: variables + constraints ----------

    enum class VarType { TEXT, NUMBER, BOOL }

    data class Variable(val name: String, val type: VarType, val value: String) {
        fun asNumber(): Double? = value.toDoubleOrNull()
        fun asBool(): Boolean = value.equals("true", true) || value == "1" || value.equals("haan", true)
    }

    private val VAR_NAME_RE = Regex("^[a-zA-Z_][a-zA-Z0-9_]{0,31}$")

    fun validateVariable(name: String, type: VarType, value: String): String? = when {
        !VAR_NAME_RE.matches(name) -> "Variable naam akshar se shuru ho, sirf akshar/ank/_ (32 tak)."
        type == VarType.NUMBER && value.toDoubleOrNull() == null -> "Number variable me number hi rakho."
        value.length > 200 -> "Value 200 akshar tak rakho."
        else -> null
    }

    /** Magic text: {{naam}} ki jagah variable value; anjaan naam waisa hi rehta hai (guess nahi). */
    fun substitute(template: String, variables: List<Variable>): String {
        var out = template
        for (v in variables) out = out.replace("{{${v.name}}}", v.value)
        return out
    }

    /**
     * Constraint evaluator: "battery < 20 AND ghar == true",
     * OR bhi; Hinglish "aur"/"ya" bhi. Safe expression — code
     * kabhi nahi chalta, sirf comparison. Galat expression =
     * false + wajah (fail-closed).
     */
    fun evaluateConstraint(expr: String, variables: List<Variable>): Pair<Boolean, String> {
        val trimmed = expr.trim()
        if (trimmed.isBlank()) return true to "koi constraint nahi"
        val orParts = splitTop(trimmed, listOf(" OR ", " ya "))
        var lastReason = ""
        for (orPart in orParts) {
            val andParts = splitTop(orPart, listOf(" AND ", " aur "))
            var allTrue = true
            for (term in andParts) {
                val (ok, reason) = evaluateTerm(term.trim(), variables)
                lastReason = reason
                if (!ok) { allTrue = false; break }
            }
            if (allTrue) return true to "constraint poora: $trimmed"
        }
        return false to "constraint poora nahi ($lastReason)"
    }

    private fun splitTop(expr: String, separators: List<String>): List<String> {
        var parts = listOf(expr)
        for (sep in separators) {
            parts = parts.flatMap { it.split(Regex("(?i)${Regex.escape(sep)}")) }
        }
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun evaluateTerm(term: String, variables: List<Variable>): Pair<Boolean, String> {
        val m = Regex("^([a-zA-Z_][a-zA-Z0-9_]*)\\s*(<=|>=|==|!=|<|>)\\s*(.+)$").find(term)
            ?: return false to "samajh nahi aaya: '$term'"
        val (name, op, rawValue) = m.destructured
        val variable = variables.firstOrNull { it.name == name }
            ?: return false to "variable '$name' nahi mila"
        val rhs = rawValue.trim().trim('"', '\'')
        val lhsNum = variable.asNumber()
        val rhsNum = rhs.toDoubleOrNull()
        if (lhsNum != null && rhsNum != null) {
            val ok = when (op) {
                "<" -> lhsNum < rhsNum; ">" -> lhsNum > rhsNum
                "<=" -> lhsNum <= rhsNum; ">=" -> lhsNum >= rhsNum
                "==" -> lhsNum == rhsNum; "!=" -> lhsNum != rhsNum
                else -> false
            }
            return ok to "$name=$lhsNum $op $rhsNum"
        }
        val eq = variable.value.equals(rhs, ignoreCase = true)
        return when (op) {
            "==" -> eq to "$name == $rhs"
            "!=" -> !eq to "$name != $rhs"
            else -> false to "text par sirf == / != chalta hai"
        }
    }

    // ---------- B8: AI step node ----------

    enum class AiCategory(val id: String) {
        PAISA("paisa"), OTP("otp"), MEETING("meeting"), DELIVERY("delivery"),
        PROMO("promo"), PERSONAL("personal"), OTHER("other")
    }

    data class AiStepResult(
        val category: AiCategory,
        val summary: String,
        val amountRupees: Double?,
        val route: String
    ) {
        fun toJsonString(): String = JSONObject().apply {
            put("category", category.id); put("summary", summary)
            if (amountRupees != null) put("amountRupees", amountRupees)
            put("route", route)
        }.toString()
    }

    /**
     * AI step node: classify + extract + route, structured
     * output variable me jaata hai. On-device deterministic
     * node hai (quota kharch nahi); summary me OTP masked.
     * Route kabhi auto-send/auto-pay nahi hota.
     */
    fun aiStep(text: String, sender: String = ""): AiStepResult {
        val n = text.lowercase()
        val expense = parseExpense(text)
        val category = when {
            containsOtp(text) -> AiCategory.OTP
            expense != null || listOf("bank", "upi", "payment", "bill").any { n.contains(it) } -> AiCategory.PAISA
            listOf("meeting", "call par", "zoom", "appointment").any { n.contains(it) } -> AiCategory.MEETING
            listOf("delivered", "out for delivery", "parcel", "order pahunch").any { n.contains(it) } -> AiCategory.DELIVERY
            listOf("offer", "% off", "sale", "unsubscribe").any { n.contains(it) } -> AiCategory.PROMO
            sender.isNotBlank() -> AiCategory.PERSONAL
            else -> AiCategory.OTHER
        }
        val summary = NotificationTriage.maskOtp(text.trim().take(140))
        val route = when (category) {
            AiCategory.OTP -> "sirf-batao-otp-auto-use-kabhi-nahi"
            AiCategory.PAISA -> "kharcha-note"
            AiCategory.MEETING -> "calendar-yaad"
            AiCategory.DELIVERY -> "tracking-update"
            AiCategory.PROMO -> "ignore"
            AiCategory.PERSONAL -> "triage-draft-confirm"
            AiCategory.OTHER -> "note"
        }
        return AiStepResult(category, summary, expense?.amountRupees, route)
    }

    // ---------- B15: approval modes per category ----------

    enum class ActionCategory { READ, WRITE, SEND, DELETE, CALL, PAY, PIN, OTP, CAPTCHA }
    enum class ApprovalMode(val id: String, val label: String) {
        ALWAYS_ALLOW("always", "Hamesha allow"),
        ASK("ask", "Har baar poochho"),
        ASK_WRITES("ask_writes", "Sirf likhne/bhejne par poochho"),
        NEVER("never", "Kabhi nahi")
    }
    enum class ApprovalDecision { ALLOW, ASK, NEVER }

    /** Hardcoded never-auto categories — koi mode inhe allow nahi kar sakta. */
    val NEVER_AUTO: Set<ActionCategory> = setOf(
        ActionCategory.PAY, ActionCategory.PIN, ActionCategory.OTP, ActionCategory.CAPTCHA
    )

    fun approvalDecision(category: ActionCategory, mode: ApprovalMode): ApprovalDecision {
        if (category in NEVER_AUTO) return ApprovalDecision.NEVER
        return when (mode) {
            ApprovalMode.NEVER -> ApprovalDecision.NEVER
            ApprovalMode.ALWAYS_ALLOW -> ApprovalDecision.ALLOW
            ApprovalMode.ASK -> ApprovalDecision.ASK
            ApprovalMode.ASK_WRITES ->
                if (category == ActionCategory.READ) ApprovalDecision.ALLOW else ApprovalDecision.ASK
        }
    }

    fun categorize(command: String): ActionCategory {
        val c = command.lowercase()
        return when {
            c.contains("otp") -> ActionCategory.OTP
            c.contains("captcha") -> ActionCategory.CAPTCHA
            c.contains("upi pin") || c.contains("pin daal") || c.contains("pin dal") -> ActionCategory.PIN
            listOf("payment kar", "pay kar", "paisa bhej", "paise bhej", "recharge kar do", "order kar do")
                .any { c.contains(it) } -> ActionCategory.PAY
            listOf("delete", "hata do", "mita do").any { c.contains(it) } -> ActionCategory.DELETE
            listOf("call karo", "call kar do", "phone lagao").any { c.contains(it) } -> ActionCategory.CALL
            listOf("bhej do", "send karo", "message karo", "post karo", "reply karo")
                .any { c.contains(it) } -> ActionCategory.SEND
            listOf("likho", "save karo", "banao", "badlo", "set karo").any { c.contains(it) } -> ActionCategory.WRITE
            else -> ActionCategory.READ
        }
    }

    // ---------- B12: dry-run ----------

    /**
     * Dry-run: side-effect simulated. Send/delete/call/post =
     * "would do X" log only — asal me kuch nahi hota. Proof
     * line hamesha aati hai taaki user ko pakka pata chale.
     */
    fun dryRun(command: String, variables: List<Variable> = emptyList()): List<String> {
        val resolved = substitute(command, variables)
        val category = categorize(resolved)
        val lines = ArrayList<String>()
        lines.add("Dry-run (test mode) — asal me kuch nahi hoga.")
        lines.add("Kaam: $resolved")
        lines.add("Category: ${category.name}")
        when (approvalDecision(category, ApprovalMode.ALWAYS_ALLOW)) {
            ApprovalDecision.NEVER ->
                lines.add("Would NOT do: ye category (paisa/PIN/OTP/captcha) kabhi auto nahi hoti — tumhare haath me rahegi.")
            else -> when (category) {
                ActionCategory.SEND -> lines.add("Would do: message/post bhejta (dry-run me bheja NAHI gaya).")
                ActionCategory.DELETE -> lines.add("Would do: delete karta (dry-run me kuch delete NAHI hua).")
                ActionCategory.CALL -> lines.add("Would do: call lagata (dry-run me call NAHI lagi).")
                ActionCategory.WRITE -> lines.add("Would do: likhta/save karta (dry-run me kuch save NAHI hua).")
                else -> lines.add("Would do: padh ke batata (koi side-effect nahi).")
            }
        }
        lines.add("Proof: dry-run me kuch bheja/delete/call nahi gaya.")
        return lines
    }

    // ---------- B19: cost guard ----------

    const val DEFAULT_DAILY_TOKEN_CAP = 20_000

    /** Rough token estimate (chars/4) — quota surprise rokne ke liye kaafi hai. */
    fun estimateTokens(text: String): Int = (text.length + 3) / 4

    data class CostCheck(val allowed: Boolean, val reason: String)

    fun costCheck(usedToday: Int, estimated: Int, cap: Int): CostCheck {
        val safeCap = cap.coerceAtLeast(0)
        if (safeCap == 0) return CostCheck(false, "cost cap 0 hai — automation pause hai, cap badhao to chalega")
        return if (usedToday + estimated <= safeCap) {
            CostCheck(true, "cap ke andar (${usedToday + estimated}/$safeCap token)")
        } else {
            CostCheck(false, "roz ka token cap poora ($usedToday/$safeCap) — pause karke poochha jayega, quota surprise nahi")
        }
    }

    // ---------- C3: Feed (cited only) ----------

    data class FeedPost(
        val id: String,
        val title: String,
        val summary: String,
        val sourceName: String,
        val sourceUrl: String,
        val dateMs: Long
    )

    /** Bina citation post nahi — source naam + http(s) link + date teeno zaroori. */
    fun validateFeedPost(post: FeedPost): String? = when {
        post.title.isBlank() -> "Feed post ka title khaali hai."
        post.summary.isBlank() -> "Feed post ka summary khaali hai."
        post.sourceName.isBlank() -> "Bina source ke feed post nahi banega."
        !(post.sourceUrl.startsWith("https://") || post.sourceUrl.startsWith("http://")) ->
            "Bina citation link ke feed post nahi banega."
        post.dateMs <= 0L -> "Feed post par date zaroori hai."
        else -> null
    }

    fun feedPostLine(post: FeedPost): String {
        val date = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.ENGLISH)
            .format(java.util.Date(post.dateMs))
        return "${post.title}\n${post.summary}\nSource: ${post.sourceName} ($date) ${post.sourceUrl}"
    }

    // ---------- C5: Ideas (capped) ----------

    const val IDEAS_WEEKLY_CAP = 3

    data class Idea(val id: String, val title: String, val why: String)

    /**
     * Weekly ideas goals/interests se, capped. Dismiss kiye hue
     * dobara nahi aate (seekhta hai). Spam kabhi nahi.
     */
    fun generateIdeas(
        goalTitles: List<String>,
        interests: List<String>,
        dismissedIds: Set<String>,
        cap: Int = IDEAS_WEEKLY_CAP
    ): List<Idea> {
        val candidates = ArrayList<Idea>()
        for (goal in goalTitles.take(3)) {
            candidates.add(Idea(
                "idea-goal-${goal.lowercase().hashCode()}",
                "'$goal' ke liye roz ka chhota step automation banao",
                "Tumhara goal hai — roz ki yaad se progress banta hai."
            ))
        }
        val interestIdeas = mapOf(
            "padhai" to ("Scholarship/form deadline watch lagao" to "Padhai me deadline miss sabse mehenga padta hai."),
            "kheti" to ("Mandi bhav roz subah" to "Bhav dekh ke bechne ka din chun sakte ho."),
            "safar" to ("Train PNR watch lagao" to "Status badle tabhi khabar milegi, spam nahi."),
            "ghar" to ("Bijli bill reminder lagao" to "Late fee se bachoge, payment hamesha tum karoge."),
            "phone" to ("Battery low par brief band karo" to "Battery bachegi, zaroori khabar phir bhi aayegi."),
            "kaam" to ("Meeting se pehle DND automation" to "Meeting me disturb nahi hoga."),
            "sehat" to ("Dawai ki roz yaad" to "Sehat ka chhota routine, roz ek yaad."),
            "din" to ("Subah ka brief set karo" to "Din ki shuruaat saaf plan se hogi.")
        )
        for (interest in interests) {
            val pair = interestIdeas[interest] ?: continue
            candidates.add(Idea("idea-$interest", pair.first, pair.second))
        }
        return candidates.filter { it.id !in dismissedIds }
            .distinctBy { it.id }
            .take(cap.coerceIn(0, IDEAS_WEEKLY_CAP))
    }

    // ---------- C6: proactivity controls ----------

    enum class ProactivityLevel(val id: String, val label: String) {
        OFF("off", "Band"), IMPORTANT("important", "Sirf zaroori"), ALL("all", "Sab batao")
    }

    data class ProactivitySettings(
        val level: ProactivityLevel = ProactivityLevel.IMPORTANT,
        /** Quiet hours start/end minute-of-day; start>end = raat bhar (wrap). */
        val quietStartMin: Int = 22 * 60,
        val quietEndMin: Int = 7 * 60,
        val dailyCap: Int = 10
    )

    fun inQuietHours(settings: ProactivitySettings, minuteOfDay: Int): Boolean {
        val s = settings.quietStartMin; val e = settings.quietEndMin
        if (s == e) return false
        return if (s < e) minuteOfDay in s until e else minuteOfDay >= s || minuteOfDay < e
    }

    data class NotifyDecision(val send: Boolean, val reason: String)

    /** "Kyun bheja" reason har decision ke saath — user dial-down kar sakta hai. */
    fun shouldNotify(
        settings: ProactivitySettings,
        important: Boolean,
        minuteOfDay: Int,
        sentToday: Int
    ): NotifyDecision = when {
        settings.level == ProactivityLevel.OFF ->
            NotifyDecision(false, "proactivity band hai")
        sentToday >= settings.dailyCap.coerceAtLeast(0) ->
            NotifyDecision(false, "roz ki limit (${settings.dailyCap}) poori")
        inQuietHours(settings, minuteOfDay) && !important ->
            NotifyDecision(false, "quiet hours chal rahe hain")
        settings.level == ProactivityLevel.IMPORTANT && !important ->
            NotifyDecision(false, "sirf zaroori mode hai, ye zaroori nahi")
        else -> NotifyDecision(true,
            if (important) "zaroori khabar hai isliye bheja" else "tumne 'sab batao' rakha hai isliye bheja")
    }

    // ---------- C10: Sentinel scopes + activity log ----------

    enum class SentinelScope(val id: String, val label: String) {
        ONCE("once", "Sirf ek baar"), TASK("task", "Is kaam ke liye"),
        SITE("site", "Is site ke liye"), ALWAYS("always", "Hamesha (sirf low-risk read)")
    }

    data class SentinelGrant(
        val action: String,
        val site: String,
        val taskId: String,
        val scope: SentinelScope,
        val grantedAtMs: Long,
        val expiresAtMs: Long
    )

    /**
     * Deterministic policy, LLM se alag. Always-allow sirf
     * low-risk READ par; pay/PIN/OTP/captcha par koi grant
     * kaam nahi karta (Never hardcoded).
     */
    fun sentinelAllows(
        grants: List<SentinelGrant>,
        action: String,
        site: String,
        taskId: String,
        category: ActionCategory,
        nowMs: Long
    ): Boolean {
        if (category in NEVER_AUTO) return false
        return grants.any { g ->
            g.action.equals(action, ignoreCase = true) && nowMs < g.expiresAtMs &&
                when (g.scope) {
                    SentinelScope.ONCE -> false // once grant ek use ke baad khatam (consume alag se)
                    SentinelScope.TASK -> taskId.isNotBlank() && g.taskId == taskId
                    SentinelScope.SITE -> site.isNotBlank() && g.site.equals(site, ignoreCase = true)
                    SentinelScope.ALWAYS -> category == ActionCategory.READ
                }
        }
    }

    data class ActivityEntry(
        val atMs: Long,
        val action: String,
        val category: String,
        val decision: String,
        val detail: String
    )

    const val MAX_ACTIVITY_LOG = 200

    fun activityLine(e: ActivityEntry): String =
        "${java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.ENGLISH).format(java.util.Date(e.atMs))} • ${e.action} • ${e.category} • ${e.decision}" +
            (if (e.detail.isNotBlank()) " • ${NotificationTriage.maskOtp(e.detail.take(80))}" else "")

    // ---------- C11: model-blind vault injection ----------

    /**
     * Injection plan me secret VALUE kabhi nahi hota — sirf
     * host + field kind + vault reference. Asal value approval
     * ke baad seedha field me jaati hai (autofill/accessibility),
     * LLM context/prompt/log me kabhi nahi.
     */
    data class InjectionPlan(val host: String, val fieldKind: String, val vaultRef: String) {
        fun promptSafeLine(): String =
            "Vault se $host ka $fieldKind field bhara jayega (value model ko nahi dikhti)."
    }

    fun injectionPlan(host: String, fieldKind: String): InjectionPlan =
        InjectionPlan(host.lowercase().trim(), fieldKind, "vault:site:${host.lowercase().trim()}")

    /** Secret values ko text se scrub karo (prompt/log scan ke liye). */
    fun scrubSecrets(text: String, secrets: List<String>): String {
        var out = text
        for (secret in secrets) {
            if (secret.length >= 4) out = out.replace(secret, "••••")
        }
        return NotificationTriage.maskOtp(out)
    }

    /** True jab text me koi secret nahi hai — prompt bhej ne se pehle ka gate. */
    fun assertNoSecret(text: String, secrets: List<String>): Boolean =
        secrets.none { it.length >= 4 && text.contains(it) }

    // ---------- C12: hooks v1 ----------

    data class Hook(
        val id: String,
        val eventKind: String, // notification | price_watch | app_foreground
        val keyword: String,
        val debounceMs: Long = 60_000L,
        val ratePerHour: Int = 5,
        val enabled: Boolean = true
    )

    data class HookDecision(val fire: Boolean, val reason: String)

    /** Debounce + rate-limit: event kitni bhi baar aaye, spam nahi. */
    fun shouldFireHook(
        hook: Hook,
        eventText: String,
        nowMs: Long,
        lastFiredMs: Long?,
        firedTimesMs: List<Long>
    ): HookDecision {
        if (!hook.enabled) return HookDecision(false, "hook band hai")
        if (hook.keyword.isNotBlank() &&
            !eventText.contains(hook.keyword, ignoreCase = true)
        ) return HookDecision(false, "keyword match nahi")
        if (lastFiredMs != null && nowMs - lastFiredMs < hook.debounceMs.coerceAtLeast(0)) {
            return HookDecision(false, "debounce — abhi-abhi chala tha")
        }
        val lastHour = firedTimesMs.count { nowMs - it < 3_600_000L }
        if (lastHour >= hook.ratePerHour.coerceAtLeast(1)) {
            return HookDecision(false, "rate-limit — ghante me ${hook.ratePerHour} baar ho gaya")
        }
        return HookDecision(true, "hook fire")
    }

    // ---------- B4: calendar trigger check ----------

    const val CALENDAR_CHECK_MARKER = "__CALENDAR_CHECK__"
    const val TRIAGE_SUMMARY_MARKER = "__TRIAGE_SUMMARY__"
    const val DRY_RUN_MARKER = "__DRY_RUN__:"

    fun hasCalendarPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    data class CalendarEventInfo(val id: Long, val title: String, val beginMs: Long, val endMs: Long)

    /** Aane wale [windowMs] me shuru/khatam hone wale events (permission ho tabhi). */
    fun calendarEventsAround(context: Context, nowMs: Long, windowMs: Long = 16 * 60_000L): List<CalendarEventInfo> {
        if (!hasCalendarPermission(context)) return emptyList()
        val out = ArrayList<CalendarEventInfo>()
        runCatching {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath((nowMs - windowMs).toString())
                .appendPath((nowMs + windowMs).toString()).build()
            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END
            )
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    out.add(CalendarEventInfo(
                        cursor.getLong(0), cursor.getString(1) ?: "",
                        cursor.getLong(2), cursor.getLong(3)
                    ))
                }
            }
        }
        return out
    }

    /**
     * Calendar trigger pass: shuru hone wala event -> CALENDAR_START,
     * khatam hua -> CALENDAR_END. Har event+kind ek hi baar
     * (dedupe prefs me). Meeting -> DND jaisi automation isi se
     * chalti hai; khatam par restore wali automation bhi.
     */
    fun checkCalendarTriggers(context: Context, nowMs: Long): List<String> {
        val fired = ArrayList<String>()
        val prefs = prefs(context)
        val seen = (prefs.getString("calendar_fired", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toMutableSet()
        for (event in calendarEventsAround(context, nowMs)) {
            val startKey = "${event.id}:start:${event.beginMs}"
            if (event.beginMs in (nowMs - 16 * 60_000L)..(nowMs + 16 * 60_000L) && startKey !in seen) {
                seen.add(startKey)
                ContextTriggerEngine.onEvent(
                    context, AutomationNeev.ContextKind.CALENDAR_START, event.title
                )
                fired.add("Calendar shuru: ${event.title}")
            }
            val endKey = "${event.id}:end:${event.endMs}"
            if (event.endMs in (nowMs - 16 * 60_000L)..nowMs && endKey !in seen) {
                seen.add(endKey)
                ContextTriggerEngine.onEvent(
                    context, AutomationNeev.ContextKind.CALENDAR_END, event.title
                )
                fired.add("Calendar khatam: ${event.title}")
            }
        }
        prefs.edit().putString("calendar_fired", seen.toList().takeLast(100).joinToString(",")).commit()
        return fired
    }

    // ---------- Stores (thin Context wrappers) ----------

    private const val PREFS = "jarvis_triage_trust"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun newId(prefix: String): String = prefix + "-" + UUID.randomUUID().toString().take(8)

    // Drafts
    fun listDrafts(context: Context): List<Draft> {
        val raw = prefs(context).getString("drafts_json", "[]") ?: "[]"
        val out = ArrayList<Draft>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(Draft(
                    o.optString("id"), o.optString("packageName"), o.optString("sender"),
                    o.optString("draftText"), o.optLong("createdAtMs"),
                    o.optBoolean("confirmed", false)
                ))
            }
        }
        return out.filter { it.id.isNotBlank() }
    }

    private fun saveDrafts(context: Context, drafts: List<Draft>) {
        val arr = JSONArray()
        drafts.takeLast(20).forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("packageName", it.packageName); put("sender", it.sender)
                put("draftText", it.draftText); put("createdAtMs", it.createdAtMs)
                put("confirmed", it.confirmed)
            })
        }
        prefs(context).edit().putString("drafts_json", arr.toString()).commit()
    }

    fun addDraft(context: Context, draft: Draft) = saveDrafts(context, listDrafts(context) + draft)

    fun confirmDraft(context: Context, id: String): Draft? {
        val updated = listDrafts(context).map {
            if (it.id == id) it.copy(confirmed = true) else it
        }
        saveDrafts(context, updated)
        return updated.firstOrNull { it.id == id }
    }

    fun removeDraft(context: Context, id: String) =
        saveDrafts(context, listDrafts(context).filterNot { it.id == id })

    // Variables
    fun listVariables(context: Context): List<Variable> {
        val raw = prefs(context).getString("variables_json", "[]") ?: "[]"
        val out = ArrayList<Variable>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val type = runCatching { VarType.valueOf(o.optString("type", "TEXT")) }
                    .getOrDefault(VarType.TEXT)
                out.add(Variable(o.optString("name"), type, o.optString("value")))
            }
        }
        return out.filter { it.name.isNotBlank() }
    }

    fun saveVariable(context: Context, variable: Variable) {
        val kept = listVariables(context).filterNot { it.name == variable.name } + variable
        val arr = JSONArray()
        kept.forEach {
            arr.put(JSONObject().apply {
                put("name", it.name); put("type", it.type.name); put("value", it.value)
            })
        }
        prefs(context).edit().putString("variables_json", arr.toString()).commit()
    }

    fun deleteVariable(context: Context, name: String) {
        val kept = listVariables(context).filterNot { it.name == name }
        val arr = JSONArray()
        kept.forEach {
            arr.put(JSONObject().apply {
                put("name", it.name); put("type", it.type.name); put("value", it.value)
            })
        }
        prefs(context).edit().putString("variables_json", arr.toString()).commit()
    }

    // Approval modes per category
    fun approvalModeFor(context: Context, category: ActionCategory): ApprovalMode {
        if (category in NEVER_AUTO) return ApprovalMode.NEVER
        // Default purana behaviour rakhta hai (TRIGGER gates
        // pehle se send/delete park karte hain); user Trust tab
        // se sakht kar sakta hai. Never-auto upar hardcoded hai.
        val raw = prefs(context).getString("approval_${category.name}", null)
            ?: return ApprovalMode.ALWAYS_ALLOW
        return ApprovalMode.entries.firstOrNull { it.id == raw } ?: ApprovalMode.ASK
    }

    fun setApprovalMode(context: Context, category: ActionCategory, mode: ApprovalMode) {
        // Never-auto categories ka mode badla hi nahi ja sakta.
        if (category in NEVER_AUTO) return
        prefs(context).edit().putString("approval_${category.name}", mode.id).commit()
    }

    // Cost guard ledger (per automation, per day)
    fun costUsedToday(context: Context, automationId: String, dayStartMs: Long): Int {
        val key = "cost_${automationId}_$dayStartMs"
        return prefs(context).getInt(key, 0)
    }

    fun recordCost(context: Context, automationId: String, dayStartMs: Long, tokens: Int) {
        val key = "cost_${automationId}_$dayStartMs"
        val used = prefs(context).getInt(key, 0)
        prefs(context).edit().putInt(key, used + tokens.coerceAtLeast(0)).commit()
    }

    fun costCap(context: Context): Int =
        prefs(context).getInt("cost_cap", DEFAULT_DAILY_TOKEN_CAP).coerceAtLeast(0)

    fun setCostCap(context: Context, cap: Int) {
        prefs(context).edit().putInt("cost_cap", cap.coerceIn(0, 1_000_000)).commit()
    }

    // Feed
    fun feedPrompt(context: Context): String =
        prefs(context).getString("feed_prompt", "") ?: ""

    fun setFeedPrompt(context: Context, prompt: String) {
        prefs(context).edit().putString("feed_prompt", prompt.take(500)).commit()
    }

    fun listFeedPosts(context: Context): List<FeedPost> {
        val raw = prefs(context).getString("feed_json", "[]") ?: "[]"
        val out = ArrayList<FeedPost>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(FeedPost(
                    o.optString("id"), o.optString("title"), o.optString("summary"),
                    o.optString("sourceName"), o.optString("sourceUrl"), o.optLong("dateMs")
                ))
            }
        }
        return out.filter { validateFeedPost(it) == null }
            .sortedByDescending { it.dateMs }
    }

    /** Cited post hi save hoga; uncited par refusal line, save nahi. */
    fun addFeedPost(context: Context, post: FeedPost): String? {
        validateFeedPost(post)?.let { return it }
        val kept = (listFeedPosts(context) + post).takeLast(50)
        val arr = JSONArray()
        kept.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("title", it.title); put("summary", it.summary)
                put("sourceName", it.sourceName); put("sourceUrl", it.sourceUrl)
                put("dateMs", it.dateMs)
            })
        }
        prefs(context).edit().putString("feed_json", arr.toString()).commit()
        return null
    }

    // Ideas dismiss
    fun dismissedIdeaIds(context: Context): Set<String> =
        (prefs(context).getString("ideas_dismissed", "") ?: "")
            .split(",").filter { it.isNotBlank() }.toSet()

    fun dismissIdea(context: Context, id: String) {
        val updated = dismissedIdeaIds(context) + id
        prefs(context).edit().putString("ideas_dismissed", updated.joinToString(",")).commit()
    }

    // Proactivity
    fun loadProactivity(context: Context): ProactivitySettings {
        val p = prefs(context)
        val level = ProactivityLevel.entries
            .firstOrNull { it.id == p.getString("pro_level", "important") }
            ?: ProactivityLevel.IMPORTANT
        return ProactivitySettings(
            level = level,
            quietStartMin = p.getInt("pro_quiet_start", 22 * 60),
            quietEndMin = p.getInt("pro_quiet_end", 7 * 60),
            dailyCap = p.getInt("pro_daily_cap", 10)
        )
    }

    fun saveProactivity(context: Context, settings: ProactivitySettings) {
        prefs(context).edit()
            .putString("pro_level", settings.level.id)
            .putInt("pro_quiet_start", settings.quietStartMin.coerceIn(0, 1439))
            .putInt("pro_quiet_end", settings.quietEndMin.coerceIn(0, 1439))
            .putInt("pro_daily_cap", settings.dailyCap.coerceIn(0, 100))
            .commit()
    }

    fun proactivitySentToday(context: Context, dayStartMs: Long): Int =
        prefs(context).getInt("pro_sent_$dayStartMs", 0)

    fun recordProactivitySent(context: Context, dayStartMs: Long) {
        val key = "pro_sent_$dayStartMs"
        prefs(context).edit().putInt(key, prefs(context).getInt(key, 0) + 1).commit()
    }

    // Sentinel grants + activity log
    fun listSentinelGrants(context: Context): List<SentinelGrant> {
        val raw = prefs(context).getString("sentinel_grants", "[]") ?: "[]"
        val out = ArrayList<SentinelGrant>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val scope = SentinelScope.entries
                    .firstOrNull { it.id == o.optString("scope") } ?: continue
                out.add(SentinelGrant(
                    o.optString("action"), o.optString("site"), o.optString("taskId"),
                    scope, o.optLong("grantedAtMs"), o.optLong("expiresAtMs")
                ))
            }
        }
        return out
    }

    fun addSentinelGrant(context: Context, grant: SentinelGrant) {
        val kept = listSentinelGrants(context) + grant
        val arr = JSONArray()
        kept.takeLast(50).forEach {
            arr.put(JSONObject().apply {
                put("action", it.action); put("site", it.site); put("taskId", it.taskId)
                put("scope", it.scope.id); put("grantedAtMs", it.grantedAtMs)
                put("expiresAtMs", it.expiresAtMs)
            })
        }
        prefs(context).edit().putString("sentinel_grants", arr.toString()).commit()
    }

    fun listActivity(context: Context): List<ActivityEntry> {
        val raw = prefs(context).getString("activity_json", "[]") ?: "[]"
        val out = ArrayList<ActivityEntry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(ActivityEntry(
                    o.optLong("atMs"), o.optString("action"), o.optString("category"),
                    o.optString("decision"), o.optString("detail")
                ))
            }
        }
        return out.sortedByDescending { it.atMs }
    }

    /** Har outbound action log me — detail OTP-masked, secret kabhi nahi. */
    fun logActivity(context: Context, entry: ActivityEntry) {
        val kept = (listActivity(context) + entry.copy(
            detail = NotificationTriage.maskOtp(entry.detail.take(120))
        )).sortedBy { it.atMs }.takeLast(MAX_ACTIVITY_LOG)
        val arr = JSONArray()
        kept.forEach {
            arr.put(JSONObject().apply {
                put("atMs", it.atMs); put("action", it.action); put("category", it.category)
                put("decision", it.decision); put("detail", it.detail)
            })
        }
        prefs(context).edit().putString("activity_json", arr.toString()).commit()
    }

    // Hooks
    fun listHooks(context: Context): List<Hook> {
        val raw = prefs(context).getString("hooks_json", "[]") ?: "[]"
        val out = ArrayList<Hook>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(Hook(
                    o.optString("id"), o.optString("eventKind", "notification"),
                    o.optString("keyword"), o.optLong("debounceMs", 60_000L),
                    o.optInt("ratePerHour", 5), o.optBoolean("enabled", true)
                ))
            }
        }
        return out.filter { it.id.isNotBlank() }
    }

    fun saveHooks(context: Context, hooks: List<Hook>) {
        val arr = JSONArray()
        hooks.takeLast(20).forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("eventKind", it.eventKind); put("keyword", it.keyword)
                put("debounceMs", it.debounceMs); put("ratePerHour", it.ratePerHour)
                put("enabled", it.enabled)
            })
        }
        prefs(context).edit().putString("hooks_json", arr.toString()).commit()
    }

    fun hookFiredTimes(context: Context, hookId: String): List<Long> =
        (prefs(context).getString("hook_fired_$hookId", "") ?: "")
            .split(",").mapNotNull { it.toLongOrNull() }

    fun recordHookFired(context: Context, hookId: String, nowMs: Long) {
        val kept = (hookFiredTimes(context, hookId) + nowMs)
            .filter { nowMs - it < 3_600_000L }
        prefs(context).edit()
            .putString("hook_fired_$hookId", kept.joinToString(",")).commit()
    }

    /**
     * Hook pass ek event par: jo hook fire kare, uski id list.
     * Caller (notification service) fire par automation marker
     * bhejta hai; yahan sirf debounce/rate gate + record hai.
     */
    fun runHooks(context: Context, eventKind: String, eventText: String, nowMs: Long): List<Hook> {
        val fired = ArrayList<Hook>()
        for (hook in listHooks(context)) {
            if (hook.eventKind != eventKind) continue
            val times = hookFiredTimes(context, hook.id)
            val decision = shouldFireHook(
                hook, NotificationTriage.maskOtp(eventText), nowMs, times.maxOrNull(), times
            )
            if (decision.fire) {
                recordHookFired(context, hook.id, nowMs)
                fired.add(hook)
            }
        }
        return fired
    }
}
