package com.jarvis.autonomous.agent

/**
 * 1.78.0-PRO (vc143) — never-silent + skill depth + harness.
 * Pure Kotlin, zero Android imports (JVM unit-tested).
 *
 * OpenPhoneUse audit (MIT, joungminsung/OpenPhoneUse): RiskGuard
 * was already selectively ported in 1.65.0 (RiskGuard.kt). This
 * release ports the remaining two patterns — Set-of-Marks numbered
 * elements and stale-target invalidation — reimplemented here,
 * MIT attribution retained in this header. No code copied.
 * App Cards pattern: Mobilerun (MIT) per-app cheat-sheet idea,
 * reimplemented as a Jarvis skill type. No GPL code anywhere.
 */

// ---------- 1. Never-silent bug catcher ----------

enum class FailureKind { VOICE_TURN, CRASH, STALL, SKILL, BROWSER, UNKNOWN }

data class FailureCardData(
    val kind: FailureKind,
    val title: String,
    val detail: String,
    val atMs: Long,
    val appVersion: String,
    /** Redacted, shareable text. Never contains personal details. */
    val copyText: String
)

object NeverSilent1780 {
    const val STALL_THRESHOLD_MS = 45_000L

    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val PHONE = Regex("(?<!\\d)(?:\\+?91[\\s-]?)?[6-9]\\d{9}(?!\\d)")
    private val LONG_DIGITS = Regex("(?<!\\d)\\d{6,}(?!\\d)")
    private val SECRET = Regex("(?i)(api[_-]?key|token|password|otp|pin)\\s*[:=]\\s*\\S+")

    /** Strip personal/secret material before anything is shown-shared or uploaded. */
    fun redact(text: String): String = text
        .replace(SECRET, "$1=[redacted]")
        .replace(EMAIL, "[email]")
        .replace(PHONE, "[phone]")
        .replace(LONG_DIGITS, "[number]")
        .take(1200)

    fun titleFor(kind: FailureKind): String = when (kind) {
        FailureKind.VOICE_TURN -> "Awaaz wala kaam nahi hua"
        FailureKind.CRASH -> "Jarvis band ho gaya tha"
        FailureKind.STALL -> "Kaam atak gaya tha"
        FailureKind.SKILL -> "Kaam poora nahi hua"
        FailureKind.BROWSER -> "Browser wala kaam nahi hua"
        FailureKind.UNKNOWN -> "Kuch gadbad hui"
    }

    /** Honest spoken/chat line: result only, no filler, no raw data. */
    fun honestLine(kind: FailureKind): String = when (kind) {
        FailureKind.VOICE_TURN -> "Ye baat samajh nahi aayi — phir se bolo, main sun raha hoon."
        FailureKind.CRASH -> "Main beech me band ho gaya tha. Card me detail hai, chaaho to bhej do."
        FailureKind.STALL -> "Kaam atak gaya, isliye rok diya. Card me detail hai."
        FailureKind.SKILL -> "Ye kaam poora nahi hua. Card me wajah hai."
        FailureKind.BROWSER -> "Page par kaam nahi hua. Card me wajah hai."
        FailureKind.UNKNOWN -> "Kuch gadbad hui, kaam nahi hua. Card me detail hai."
    }

    fun card(kind: FailureKind, rawDetail: String, atMs: Long, appVersion: String): FailureCardData {
        val detail = redact(rawDetail).ifBlank { "wajah record nahi hui" }
        val copy = buildString {
            append("Jarvis bug report\n")
            append("version: ").append(appVersion).append('\n')
            append("kind: ").append(kind.name.lowercase()).append('\n')
            append("at: ").append(atMs).append('\n')
            append("detail: ").append(detail)
        }
        return FailureCardData(kind, titleFor(kind), detail, atMs, appVersion, copy)
    }

    /** ANR-ish stall: work started, no progress heartbeat past threshold. */
    fun isStalled(startedMs: Long, lastProgressMs: Long, nowMs: Long): Boolean =
        startedMs > 0 && nowMs - maxOf(startedMs, lastProgressMs) >= STALL_THRESHOLD_MS

    /**
     * Consent-gated upload payload. Returns null without explicit
     * consent — upload is impossible by construction, not by flag.
     * Payload carries kind/version/redacted detail only.
     */
    fun uploadPayload(card: FailureCardData, consent: Boolean): Map<String, String>? {
        if (!consent) return null
        return mapOf(
            "kind" to card.kind.name.lowercase(),
            "app_version" to card.appVersion,
            "detail" to redact(card.detail),
            "at_ms" to card.atMs.toString()
        )
    }
}

// ---------- 2/3. Skill eval harness + rollout ----------

data class GoldenTask(val skillId: String, val utterance: String, val expectSkillId: String)

object SkillEval1780 {
    /**
     * Golden Hinglish task per catalogue skill (69). Utterance is
     * what the user would say; expect is the skill that must win.
     * Router/eval scoring is deterministic string/skill matching —
     * no personal details, safe to log aggregate counts only.
     */
    val GOLDEN: List<GoldenTask> = listOf(
        "cat-email-management" to "email check karo",
        "cat-scheduling" to "kal meeting laga do",
        "cat-web-research" to "internet par khojo ye jaankari",
        "cat-documents" to "ek letter likho",
        "cat-place-discovery" to "paas me achha khana batao",
        "cat-trip-planning" to "yatra ka plan banao",
        "cat-shopping" to "ye cheez kharidni hai daam compare karo",
        "cat-messaging" to "message likho uske liye",
        "cat-meeting-follow-up" to "meeting ke notes se kaam nikalo",
        "cat-knowledge-organization" to "ye notes sambhalo",
        "cat-live-page-checks" to "is page par daam abhi kitna hai check karo",
        "cat-transcription" to "is recording ko likh do",
        "cat-whatsapp-messaging" to "whatsapp par message bhejo",
        "cat-reminders" to "kal subah yaad dilana",
        "cat-morning-briefing" to "aaj ka din batao subah ki khabar",
        "cat-device-control" to "torch jala do",
        "cat-flipify-store" to "flipify store ke order batao",
        "cat-formmitra-tracker" to "form ki last date batao",
        "cat-whopclip-helper" to "clip ka kaam batao",
        "cat-health-connect" to "aaj kitne kadam chale",
        "cat-price-watch" to "is cheez ke daam par nazar rakho",
        "cat-upi-helper" to "upi payment ki jaankari batao",
        "cat-calls" to "usko call karo",
        "cat-coding-builder" to "ek app banao mere liye",
        "cat-tutor" to "ye topic samjhao padhai ke liye",
        "cat-travel-search" to "train ki ticket khojo",
        "cat-saved-routines" to "roz subah wala routine chalao",
        "cat-browser-driving" to "website kholo aur form bharo",
        "cat-files-on-device" to "phone ki file khojo",
        "cat-terminal" to "terminal me command chalao",
        "cat-trained-memory" to "ye baat yaad rakho",
        "cat-voice-control" to "awaaz se control karo",
        "cat-notification-triage" to "notification batao kya aaya",
        "cat-phone-health" to "phone ki battery aur storage batao",
        "cat-cron-jobs" to "har roz ye kaam apne aap karo",
        "cat-task-control" to "ruka hua kaam phir shuru karo",
        "cat-whiteboard" to "whiteboard par likho",
        "cat-live-screen" to "screen par kya hai batao",
        "cat-captcha-assist" to "captcha aaya hai madad karo",
        "cat-hub-setup" to "hub setup karo jodo",
        "cat-supabase-tables" to "supabase table ka data batao",
        "cat-learn-skill" to "ye naya kaam seekho",
        "cat-browser-clipboard" to "copy kiya hua chipkao browser me",
        "cat-browser-find" to "page me ye shabd khojo",
        "cat-browser-downloads" to "download ki hui file batao",
        "cat-browser-tabs" to "browser ke tab batao",
        "cat-browser-history" to "pehle kholi website batao history",
        "cat-browser-background" to "browser peeche chalao",
        "cat-browser-cookies" to "website ka login yaad rakho cookies",
        "cat-chat-export" to "chat bhej do export karo",
        "cat-weather-news" to "aaj mausam kaisa hai",
        "cat-music-media" to "gaana chalao",
        "cat-navigation" to "wahan ka rasta batao maps",
        "cat-image-generation" to "ek tasveer banao",
        "cat-translation" to "is ko hindi me badlo translate",
        "cat-smart-home" to "ghar ki light band karo",
        "cat-expense-tracker" to "kharcha likho hisaab rakho",
        "cat-data-analysis" to "is data ka hisaab nikalo",
        "cat-contacts-relationships" to "uska number contacts me khojo",
        "cat-package-tracking" to "parcel kahan pahuncha tracking",
        "cat-podcasts-audiobooks" to "podcast chalao sunna hai",
        "cat-cafe-intake" to "certificate ke liye form shuru karo",
        "cat-cafe-tracker" to "mere form ka status batao",
        "cat-certificates-edistrict" to "jaati praman patra banao",
        "cat-scholarship-apply" to "scholarship ke liye apply karo",
        "cat-train-enquiry" to "train kahan hai running status",
        "cat-vehicle-details" to "gaadi ke number se malik batao",
        "cat-bills-recharge" to "bijli bill bharna hai recharge",
        "cat-roz-marra-lookup" to "roz ka kaam jaankari nikalo"
    ).map { (id, u) -> GoldenTask(id, u, id) }

    data class Score(val total: Int, val passed: Int) {
        val percent: Int get() = if (total == 0) 0 else passed * 100 / total
    }

    /** Score a router: utterance -> chosen skillId (null = none). */
    fun score(choose: (String) -> String?): Score {
        var passed = 0
        for (g in GOLDEN) if (choose(g.utterance) == g.expectSkillId) passed++
        return Score(GOLDEN.size, passed)
    }

    /** Aggregate telemetry line: counts only, never utterance/personal. */
    fun telemetryLine(skillId: String, ok: Boolean, errorClass: String): String =
        "skill=${skillId.take(64)} ok=$ok err=${errorClass.take(32)}"

    // Manifest staged rollout + rollback. A bad manifest must not
    // auto-apply to everyone: stage by stable tenant hash, and
    // roll back when observed failure rate crosses the line.
    fun inStage(tenantKey: String, stagePercent: Int): Boolean {
        if (stagePercent >= 100) return true
        if (stagePercent <= 0) return false
        val bucket = (tenantKey.hashCode() and Int.MAX_VALUE) % 100
        return bucket < stagePercent
    }

    fun shouldRollback(runs: Int, failures: Int): Boolean =
        runs >= 20 && failures * 100 / runs >= 30

    /** Next stage only when healthy; rollback wins over promotion. */
    fun nextStage(currentPercent: Int, runs: Int, failures: Int): Int = when {
        shouldRollback(runs, failures) -> 0
        runs < 20 -> currentPercent
        currentPercent < 10 -> 10
        currentPercent < 50 -> 50
        else -> 100
    }
}

// ---------- 5. Harness: criteria + todo + idempotency ----------

object Harness1780 {
    /** Acceptance criteria initializer: done-bar before work starts. */
    fun acceptanceCriteria(goal: String): List<String> {
        val g = goal.trim().take(160)
        return listOf(
            "Goal poora: $g",
            "Result screen/evidence se verify hua, andaza nahi",
            "User ko result bola gaya, process nahi",
            "Fail hua to wajah card me dikhi, chup nahi raha"
        )
    }

    /** Todo recitation block for the prompt (visible plan, not spoken). */
    fun todoRecitation(todos: List<String>, doneCount: Int): String {
        if (todos.isEmpty()) return ""
        val lines = todos.mapIndexed { i, t ->
            (if (i < doneCount) "[x] " else "[ ] ") + t.take(120)
        }
        return "Plan (done $doneCount/${todos.size}):\n" + lines.joinToString("\n")
    }

    /**
     * Non-idempotent actions: a retry/resume must NEVER blindly
     * re-run these (double-send / double-pay / double-delete).
     * Money/OTP/PIN stay user-only regardless (SL lines).
     */
    val NON_IDEMPOTENT: Set<String> = setOf(
        "WHATSAPP_SEND", "CALL", "POST_SOCIAL", "REPLY_NOTIFICATION",
        "FILE_DELETE", "FILE_INSTALL_APK", "UPI_HELPER", "SET_ALARM",
        "ROUTINE", "AUTOMATION", "SAVE_MEMORY", "GENERATE_IMAGE"
    )

    fun isIdempotent(action: String): Boolean = action.uppercase() !in NON_IDEMPOTENT

    /** Stable idempotency key for one tool call in one run. */
    fun idempotencyKey(runId: String, stepIndex: Int, action: String): String =
        "$runId|$stepIndex|${action.uppercase()}"

    enum class RetryDecision { RETRY, SKIP_ALREADY_DONE, ASK_USER }

    /**
     * Checkpoint decision before (re-)running a tool call.
     * Already-checkpointed key = skip. Non-idempotent + unknown
     * outcome (started, no checkpoint) = ask, never re-send.
     */
    fun retryDecision(
        action: String,
        key: String,
        checkpointedKeys: Set<String>,
        startedKeys: Set<String>
    ): RetryDecision = when {
        key in checkpointedKeys -> RetryDecision.SKIP_ALREADY_DONE
        !isIdempotent(action) && key in startedKeys -> RetryDecision.ASK_USER
        else -> RetryDecision.RETRY
    }
}

// ---------- 4. App Cards + SoM + stale invalidation ----------

/** Per-app cheat-sheet skill type (Mobilerun App Cards pattern, MIT idea). */
data class AppCard(
    val packageName: String,
    val appName: String,
    val howTo: List<String>,
    val avoid: List<String> = emptyList()
) {
    fun isValid(): Boolean =
        packageName.contains('.') && appName.isNotBlank() &&
            howTo.isNotEmpty() && howTo.all { it.isNotBlank() && it.length <= 240 }

    /** Prompt block; silent skill use — never announced to user. */
    fun promptBlock(): String = buildString {
        append("App card: ").append(appName).append(" (").append(packageName).append(")\n")
        howTo.forEach { append("- ").append(it).append('\n') }
        avoid.forEach { append("- AVOID: ").append(it).append('\n') }
    }.trim()
}

object AppCards1780 {
    /** Seed cards for high-demand apps; learned cards extend on-device. */
    val SEED: List<AppCard> = listOf(
        AppCard("com.whatsapp", "WhatsApp",
            listOf("Search icon se chat khojo, phir naam par tap karo",
                   "Message box neeche hai, type karke send arrow dabao"),
            listOf("Status/ads par tap mat karo")),
        AppCard("com.google.android.youtube", "YouTube",
            listOf("Search upar hai, video naam likho",
                   "Video khulne par play apne aap hota hai"),
            listOf("Shorts shelf se kaam ka video mat chuno")),
        AppCard("in.amazon.mShop.android.shopping", "Amazon",
            listOf("Search bar upar hai, cheez ka naam likho",
                   "Daam aur delivery date product page par dekho"),
            listOf("Buy Now / payment user hi karega")),
        AppCard("com.phonepe.app", "PhonePe",
            listOf("Balance/history sirf dekho, batao"),
            listOf("PIN/payment kabhi Jarvis nahi karega"))
    )

    fun forPackage(pkg: String, learned: List<AppCard> = emptyList()): AppCard? =
        learned.firstOrNull { it.packageName == pkg }
            ?: SEED.firstOrNull { it.packageName == pkg }
}

/** Set-of-Marks: numbered screen elements (OpenPhoneUse pattern, MIT). */
data class MarkedElement(val mark: Int, val label: String, val boundsKey: String)

object SoM1780 {
    fun mark(labels: List<Pair<String, String>>): List<MarkedElement> =
        labels.mapIndexed { i, (label, bounds) -> MarkedElement(i + 1, label.take(80), bounds) }

    /**
     * Stale-target invalidation: a mark is usable only if the
     * screen fingerprint is unchanged since marking. Any change
     * invalidates every mark — re-read before acting.
     */
    fun isStale(markedFingerprint: String, currentFingerprint: String): Boolean =
        markedFingerprint.isBlank() || markedFingerprint != currentFingerprint

    fun resolve(marks: List<MarkedElement>, mark: Int, markedFp: String, currentFp: String): MarkedElement? =
        if (isStale(markedFp, currentFp)) null else marks.firstOrNull { it.mark == mark }
}
