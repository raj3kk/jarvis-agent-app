package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.autonomous.skills.social.SocialPostPolicy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.52.0 (Automation + Flow→post — LIVE_3D_PLAN Phase 1 P1-5 /
 * Phase 3 P3-3): the durable Automation entity.
 *
 * An Automation is ONE thing the user sets up once and Jarvis
 * runs on a schedule, fully, in the background: a name, a
 * schedule, the work (either a free-text COMMAND replayed
 * through the normal planner chain, or a FLOW_POST chain —
 * generate a video with Google Flow / Veo, then post it to
 * Instagram / YouTube / Facebook), plus its progress (run
 * history, last error) and its continuation state.
 *
 * It is built ON the schedulers that already exist, never a
 * second scheduler: firing is a [LocalScheduler] cron / one-shot
 * job whose command is the run marker
 * ([AUTOMATION_RUN_MARKER] + id). The alarm / backstop claim
 * the job at-most-once, the FGS runs the marker through
 * `handleUserCommand`, and the engine replays the automation
 * from there — so every existing gate, the multi-step loop and
 * skill attribution apply unchanged. A routine is never a
 * second execution path (same rule as 1.42.0 N5 routines, whose
 * marker `__ROUTINE_RUN__:` this one deliberately does NOT
 * collide with).
 *
 * Scheduling notes (same UTC rule as LocalScheduler + 1.42.0
 * RoutineStore): LocalScheduler evaluates cron in UTC, so a
 * wall-clock time ("08:00 daily" in the DEVICE timezone) is
 * converted to a UTC cron expression at creation
 * ([parseSchedule]). The `scheduleRaw` text is the source of
 * truth shown in the list; `cronExpr` is derived. Boot re-arm
 * needs NO new receiver: the firing jobs live in
 * LocalScheduler's own prefs, and its `rearmAlarms` (called
 * from BootCompletedReceiver) re-arms them.
 *
 * Posting safety (SL-13, user Q6 2026-12-09): a scheduled
 * Automation may PREPARE a post but may NOT publish on its own.
 * A Flow→post run that reaches the publish step parks the
 * finished video as a [PendingPost] (Automation tab → Approve /
 * Discard, or a chat "post kar do") unless EVERY platform is
 * covered by a durable 'Allow all time' grant
 * ([postGrants], per platform, revocable from the Automation
 * tab). The grant is the user's word lifting SL-13 per action;
 * nothing else lifts it. The pending-post approve marker is
 * [AUTOMATION_APPROVE_POST_MARKER].
 *
 * Credentials (1.51.0 vault seam): this store holds NO
 * credentials — only the site host a run needs a session for
 * (via [AutomationSessionGate]). When the 1.51.0 credential
 * vault + auto-login lands, the session check in the engine
 * gains the vault fallback there; this file does not change.
 * Do NOT build a second vault here.
 *
 * Storage: a dedicated SharedPreferences file, JSON array
 * (same shape as LearnedRoutineStore / RoutineStore). Writes
 * use commit(), not apply() — a claimed run must be on disk
 * before the FGS start. No migration — v1.
 *
 * The list-manipulation functions ([applyCreate],
 * [applyDelete], [applySetEnabled], [applyRecordRun] …) are
 * pure (they take the list and return the new list) so the
 * JVM harness covers them; the Context wrappers below are
 * thin load → apply → save. [parseSchedule],
 * [validateCreate], [resolveByName] and [describe] are pure
 * for the same reason.
 */
object AutomationStore {

    /** The marker a firing carries: "__AUTOMATION_RUN__:<id>". Never user language, never stored in a command. */
    const val AUTOMATION_RUN_MARKER = "__AUTOMATION_RUN__:"

    /** The marker an Approve tap carries: "__AUTOMATION_APPROVE_POST__:<pendingPostId>". */
    const val AUTOMATION_APPROVE_POST_MARKER = "__AUTOMATION_APPROVE_POST__:"

    const val PREFS_NAME = "jarvis_automations"
    private const val KEY_AUTOMATIONS = "automations_json"
    private const val KEY_PENDING_POSTS = "pending_posts_json"
    private const val KEY_POST_GRANTS = "post_grants_json"

    /** At most this many runs are kept per automation (newest kept). */
    const val MAX_RUNS_KEPT = 10

    /** At most this many prepared posts wait for approval at once. */
    const val MAX_PENDING_POSTS = 10

    enum class AutomationKind { COMMAND, FLOW_POST }

    /** Terminal outcome of one run (stored, shown in the list). */
    enum class RunOutcome {
        OK, FAILED, SKIPPED_DISABLED, WAITING_APPROVAL, BLOCKED_NO_SESSION,
        // 2.3.6: RUNNING pehle record, captcha/login ruka alag,
        // STOP alag (purane JSON bina badle padhe jayein)
        RUNNING, BLOCKED_USER_ACTION, CANCELLED
    }

    data class AutomationRun(
        val startedAtMs: Long,
        val finishedAtMs: Long,
        val outcome: RunOutcome,
        /** Short plain-words detail (never a credential, URL or token). */
        val detail: String
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("startedAtMs", startedAtMs)
            put("finishedAtMs", finishedAtMs)
            put("outcome", outcome.name)
            put("detail", detail)
        }

        companion object {
            fun fromJson(obj: JSONObject): AutomationRun? = runCatching {
                AutomationRun(
                    startedAtMs = obj.optLong("startedAtMs", 0L),
                    finishedAtMs = obj.optLong("finishedAtMs", 0L),
                    outcome = runCatching {
                        RunOutcome.valueOf(obj.optString("outcome", "FAILED"))
                    }.getOrDefault(RunOutcome.FAILED),
                    detail = obj.optString("detail", "")
                ).takeIf { it.startedAtMs > 0L }
            }.getOrNull()
        }
    }

    /**
     * A video prepared by a Flow→post run, waiting for the user's
     * per-action approval (SL-13). The video file is on the
     * device (Downloads/Jarvis/); only its PATH is stored here —
     * never the bytes, never a URL.
     */
    data class PendingPost(
        val id: String,
        val automationId: String,
        val videoPath: String,
        val platforms: List<String>,
        val caption: String,
        val videoPrompt: String,
        val createdAtMs: Long
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id)
            put("automationId", automationId)
            put("videoPath", videoPath)
            put("platforms", JSONArray(platforms))
            put("caption", caption)
            put("videoPrompt", videoPrompt)
            put("createdAtMs", createdAtMs)
        }

        companion object {
            fun fromJson(obj: JSONObject): PendingPost? = runCatching {
                PendingPost(
                    id = obj.optString("id", ""),
                    automationId = obj.optString("automationId", ""),
                    videoPath = obj.optString("videoPath", ""),
                    platforms = (0 until (obj.optJSONArray("platforms")?.length() ?: 0))
                        .map { obj.optJSONArray("platforms").optString(it) }
                        .filter { it.isNotBlank() },
                    caption = obj.optString("caption", ""),
                    videoPrompt = obj.optString("videoPrompt", ""),
                    createdAtMs = obj.optLong("createdAtMs", 0L)
                ).takeIf { it.id.isNotBlank() && it.videoPath.isNotBlank() }
            }.getOrNull()
        }
    }

    data class Automation(
        val id: String,
        val name: String,
        val kind: AutomationKind,
        /** The schedule in the user's words (source of truth, shown in the list). */
        val scheduleRaw: String,
        /** Recurring: the UTC cron expression (derived). Null otherwise. */
        val cronExpr: String?,
        /** One-shot: the absolute fire time (epoch ms). Null otherwise. */
        val oneShotAtMs: Long?,
        /** COMMAND kind: the user's own words to replay. */
        val command: String,
        /** FLOW_POST kind: the video prompt for Google Flow / Veo. */
        val videoPrompt: String,
        /** FLOW_POST kind: clip length in seconds (4 / 6 / 8). */
        val videoDurationSec: Int,
        /** FLOW_POST kind: platforms to post to (instagram / youtube / facebook). */
        val platforms: List<String>,
        /** FLOW_POST kind: caption for the post (may be blank). */
        val caption: String,
        /** LocalScheduler job id for the firing (for cancel). Null until scheduled. */
        val schedulerJobId: String?,
        val enabled: Boolean,
        val createdAtMs: Long,
        val lastRunMs: Long?,
        val runCount: Int,
        /** Last runs, oldest first, capped at [MAX_RUNS_KEPT]. */
        val runs: List<AutomationRun>,
        val lastError: String?,
        // 1.65.0 (Phone Control — hidden-display automations):
        // where the run executes ("foreground" | "hidden" — "" =
        // an old record, read as foreground) and where the run
        // came from ("ui" | "channel" | "trigger" — RunOrigin
        // name; "" = an old record, read as UI). A hidden run
        // needs the helper alive; a run that hits a login wall
        // fails honestly with hand_to_user (D-Vault-1 deferred).
        // failureStreak counts CONSECUTIVE FAILED runs (OK
        // resets it) — the scheduler stops re-firing an
        // automation whose streak hits [MAX_FAILURE_STREAK].
        val executionSurface: String = "",
        val origin: String = "",
        val failureStreak: Int = 0,
        // 1.83.0 (vc148, Automation neev): "time" (schedule) ya
        // "context" (event trigger — Wi-Fi/BT/geofence/charger/
        // screen/battery, encoded spec in [contextSpec]); mode
        // "auto" | "notify" (sirf batao) | "ask" (har baar
        // poochho); cooldown + roz ki cap background budget hai.
        // Purane record me ye field nahi — default time/auto.
        val triggerKind: String = "time",
        val contextSpec: String = "",
        val mode: String = "auto",
        val cooldownMin: Int = AutomationNeev.DEFAULT_COOLDOWN_MIN,
        val dailyCap: Int = AutomationNeev.DEFAULT_DAILY_CAP
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("v", 1)
            put("id", id)
            put("name", name)
            put("kind", kind.name)
            put("scheduleRaw", scheduleRaw)
            if (cronExpr != null) put("cronExpr", cronExpr)
            if (oneShotAtMs != null) put("oneShotAtMs", oneShotAtMs)
            put("command", command)
            put("videoPrompt", videoPrompt)
            put("videoDurationSec", videoDurationSec)
            put("platforms", JSONArray(platforms))
            put("caption", caption)
            if (schedulerJobId != null) put("schedulerJobId", schedulerJobId)
            put("enabled", enabled)
            put("createdAtMs", createdAtMs)
            if (lastRunMs != null) put("lastRunMs", lastRunMs)
            put("runCount", runCount)
            put("runs", JSONArray().apply { runs.forEach { put(it.toJson()) } })
            if (lastError != null) put("lastError", lastError)
            put("executionSurface", executionSurface)
            put("origin", origin)
            put("failureStreak", failureStreak)
            put("triggerKind", triggerKind)
            put("contextSpec", contextSpec)
            put("mode", mode)
            put("cooldownMin", cooldownMin)
            put("dailyCap", dailyCap)
        }

        companion object {
            fun fromJson(obj: JSONObject): Automation? = runCatching {
                Automation(
                    id = obj.optString("id", ""),
                    name = obj.optString("name", ""),
                    kind = runCatching {
                        AutomationKind.valueOf(obj.optString("kind", "COMMAND"))
                    }.getOrDefault(AutomationKind.COMMAND),
                    scheduleRaw = obj.optString("scheduleRaw", ""),
                    cronExpr = obj.optString("cronExpr", "").takeIf { it.isNotBlank() },
                    oneShotAtMs = obj.optLong("oneShotAtMs", -1L).takeIf { it >= 0 },
                    command = obj.optString("command", ""),
                    videoPrompt = obj.optString("videoPrompt", ""),
                    videoDurationSec = obj.optInt("videoDurationSec", 8),
                    platforms = (0 until (obj.optJSONArray("platforms")?.length() ?: 0))
                        .map { obj.optJSONArray("platforms").optString(it) }
                        .filter { it.isNotBlank() },
                    caption = obj.optString("caption", ""),
                    schedulerJobId = obj.optString("schedulerJobId", "").takeIf { it.isNotBlank() },
                    enabled = obj.optBoolean("enabled", true),
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    lastRunMs = obj.optLong("lastRunMs", -1L).takeIf { it >= 0 },
                    runCount = obj.optInt("runCount", 0),
                    runs = (0 until (obj.optJSONArray("runs")?.length() ?: 0))
                        .mapNotNull { AutomationRun.fromJson(obj.optJSONArray("runs").getJSONObject(it)) },
                    lastError = obj.optString("lastError", "").takeIf { it.isNotBlank() },
                    executionSurface = obj.optString("executionSurface", ""),
                    origin = obj.optString("origin", ""),
                    failureStreak = obj.optInt("failureStreak", 0),
                    triggerKind = obj.optString("triggerKind", "time")
                        .takeIf { it in setOf("time", "context") } ?: "time",
                    contextSpec = obj.optString("contextSpec", ""),
                    mode = obj.optString("mode", "auto")
                        .takeIf { it in setOf("auto", "notify", "ask") } ?: "auto",
                    cooldownMin = obj.optInt("cooldownMin", AutomationNeev.DEFAULT_COOLDOWN_MIN)
                        .coerceIn(1, 1440),
                    dailyCap = obj.optInt("dailyCap", AutomationNeev.DEFAULT_DAILY_CAP)
                        .coerceIn(1, AutomationNeev.GLOBAL_DAILY_RUN_CAP)
                ).takeIf { it.id.isNotBlank() && it.name.isNotBlank() }
            }.getOrNull()
        }
    }

    /** A creation draft: everything the user (or planner) supplies, before ids / derived fields. */
    data class Draft(
        val name: String,
        val kind: AutomationKind,
        val scheduleRaw: String,
        val command: String = "",
        val videoPrompt: String = "",
        val videoDurationSec: Int = 8,
        val platforms: List<String> = emptyList(),
        val caption: String = "",
        // 1.65.0: where the run executes ("foreground" | "hidden")
        // and where it came from ("ui" | "channel" | "trigger").
        // Defaults: foreground + UI (the 1.52.0 behaviour).
        val executionSurface: String = "",
        val origin: String = "",
        // 1.83.0 (vc148): context trigger + mode + budget caps.
        val triggerKind: String = "time",
        val contextSpec: String = "",
        val mode: String = "auto",
        val cooldownMin: Int = AutomationNeev.DEFAULT_COOLDOWN_MIN,
        val dailyCap: Int = AutomationNeev.DEFAULT_DAILY_CAP
    )

    /** Max consecutive FAILED runs before the scheduler stops re-firing an automation. */
    const val MAX_FAILURE_STREAK = 3

    // ---- Pure schedule parsing ----

    /** A parsed schedule: either a recurring UTC cron or a one-shot fire time. */
    data class ParsedSchedule(val cronExpr: String?, val oneShotAtMs: Long?)

    private val DAY_NAMES: Map<String, Int> = mapOf(
        "sun" to 0, "sunday" to 0,
        "mon" to 1, "monday" to 1,
        "tue" to 2, "tues" to 2, "tuesday" to 2,
        "wed" to 3, "wednesday" to 3,
        "thu" to 4, "thur" to 4, "thurs" to 4, "thursday" to 4,
        "fri" to 5, "friday" to 5,
        "sat" to 6, "saturday" to 6
    )

    private val CRON_FIELD = Regex("^[0-9*,/\\-]+$")

    /**
     * Parse a schedule in the user's words into a UTC cron (or a
     * one-shot time). Accepted shapes:
     *  - "HH:MM [qualifier]" — qualifier "daily" (default),
     *    "weekdays", "weekends", "once", or a comma list of day
     *    names ("mon,wed,fri"). HH:MM is a WALL-CLOCK time in
     *    the DEVICE timezone ([tzOffsetMinutes] = the device
     *    offset from UTC in minutes, e.g. +330 for IST).
     *  - a raw 5-field cron expression ("0 8 * * *") — taken
     *    as-is (UTC, the LocalScheduler convention), validated
     *    with [LocalScheduler.nextCronRun].
     * Returns null when the text is not a schedule. [nowMs] is
     * explicit so the parser unit-tests.
     */
    fun parseSchedule(raw: String, nowMs: Long, tzOffsetMinutes: Int): ParsedSchedule? {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty()) return null
        // Raw 5-field cron: five cron-shaped fields.
        val fields = clean.split(Regex("\\s+"))
        if (fields.size == 5 && fields.all { CRON_FIELD.matches(it) }) {
            if (LocalScheduler.nextCronRun(clean, nowMs) == null) return null
            return ParsedSchedule(cronExpr = clean, oneShotAtMs = null)
        }
        val parts = clean.split(Regex("\\s+"))
        if (parts.isEmpty()) return null
        val hm = parts[0].split(":")
        if (hm.size != 2) return null
        val hour = hm[0].toIntOrNull() ?: return null
        val minute = hm[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        val qualifier = parts.drop(1).joinToString(" ").trim()
        if (qualifier == "once") {
            return ParsedSchedule(cronExpr = null, oneShotAtMs = nextWallClockMs(hour, minute, nowMs, tzOffsetMinutes))
        }
        // Wall-clock HH:MM -> UTC: subtract the device offset.
        // A negative / >= 24 h UTC hour shifts the day, so the
        // day-of-week set shifts with it (IST 01:00 = 19:30 UTC
        // the PREVIOUS day).
        val wallMinutes = hour * 60 + minute
        var utcMinutes = wallMinutes - tzOffsetMinutes
        var dayShift = 0
        while (utcMinutes < 0) {
            utcMinutes += 1440
            dayShift -= 1
        }
        while (utcMinutes >= 1440) {
            utcMinutes -= 1440
            dayShift += 1
        }
        val utcHour = utcMinutes / 60
        val utcMinute = utcMinutes % 60
        val dows: Set<Int>? = when {
            qualifier.isEmpty() || qualifier == "daily" -> null // every day: "*"
            qualifier == "weekdays" -> setOf(1, 2, 3, 4, 5)
            qualifier == "weekends" -> setOf(0, 6)
            else -> {
                val days = qualifier.split(",").map { it.trim() }
                    .map { DAY_NAMES[it] ?: return null }
                if (days.isEmpty()) return null
                days.toSet()
            }
        }
        val shifted = dows?.map { (it + dayShift).mod(7) }?.toSet()
        val dowField = when {
            shifted == null -> "*"
            shifted.size == 7 -> "*"
            else -> shifted.sorted().joinToString(",")
        }
        val cron = "$utcMinute $utcHour * * $dowField"
        if (LocalScheduler.nextCronRun(cron, nowMs) == null) return null
        return ParsedSchedule(cronExpr = cron, oneShotAtMs = null)
    }

    /** Pure: the next wall-clock HH:MM (device tz) strictly after [nowMs], as epoch ms. */
    fun nextWallClockMs(hour: Int, minute: Int, nowMs: Long, tzOffsetMinutes: Int): Long {
        val offsetMs = tzOffsetMinutes * 60_000L
        val localNow = nowMs + offsetMs
        val dayMs = 24L * 60 * 60 * 1000
        val dayStart = (localNow / dayMs) * dayMs
        var candidate = dayStart + (hour * 60L + minute) * 60_000L
        if (candidate <= localNow) candidate += dayMs
        return candidate - offsetMs
    }

    // ---- Pure validation + list ops ----

    /**
     * Validate a creation draft against the existing list.
     * Returns the refusal line, or null when the draft is fine.
     * Creation validates STRUCTURE only (same rule as 1.42.0
     * routines): a step that needs the user (payment, OTP,
     * captcha, a post) ASKS at run time — a keyword refusal here
     * would false-positive on reminders. A marker-prefixed
     * command is refused (it would self-trigger).
     */
    fun validateCreate(existing: List<Automation>, draft: Draft, nowMs: Long, tzOffsetMinutes: Int): String? {
        if (draft.name.isBlank()) return "Automation ka naam khaali hai."
        if (existing.any { it.name.equals(draft.name.trim(), ignoreCase = true) }) {
            return "Is naam ki automation pehle se hai — alag naam do."
        }
        if (draft.triggerKind == "context") {
            val spec = AutomationNeev.ContextSpec.decode(draft.contextSpec)
                ?: return "Context trigger samajh nahi aaya — Wi-Fi, charger, screen, Bluetooth ya jagah chuno."
            AutomationNeev.validateContextSpec(spec)?.let { return it }
            val schemaErrors = AutomationNeev.validateSchema(
                draft.name, draft.command, AutomationNeev.Mode.byId(draft.mode),
                draft.cooldownMin, draft.dailyCap, spec, ""
            )
            if (schemaErrors.isNotEmpty()) return schemaErrors.first()
        } else {
            val parsed = parseSchedule(draft.scheduleRaw, nowMs, tzOffsetMinutes)
                ?: return "Schedule samajh nahi aaya — '08:00 daily' ya '0 8 * * *' jaise likho."
            if (parsed.cronExpr == null && parsed.oneShotAtMs == null) {
                return "Schedule samajh nahi aaya."
            }
            // 1.83.0: schema safety (paisa/OTP/PIN/captcha auto
            // kabhi nahi) time automations par bhi laagu hai.
            if (draft.kind == AutomationKind.COMMAND) {
                val schemaErrors = AutomationNeev.validateSchema(
                    draft.name, draft.command, AutomationNeev.Mode.byId(draft.mode),
                    draft.cooldownMin, draft.dailyCap, null, draft.scheduleRaw
                )
                if (schemaErrors.isNotEmpty()) return schemaErrors.first()
            }
        }
        return when (draft.kind) {
            AutomationKind.COMMAND -> {
                if (draft.command.isBlank()) return "Kaam (command) khaali hai — kya karna hai, wo likho."
                if (draft.command.trim().startsWith(AUTOMATION_RUN_MARKER) ||
                    draft.command.trim().startsWith(AUTOMATION_APPROVE_POST_MARKER)
                ) return "Ye command automation se nahi chal sakta."
                null
            }
            AutomationKind.FLOW_POST -> {
                if (draft.videoPrompt.isBlank()) return "Video ka prompt khaali hai — kaisi video banani hai, wo likho."
                if (draft.videoDurationSec !in setOf(4, 6, 8)) return "Video 4, 6 ya 8 second ki ho sakti hai."
                val parsedPlatforms = SocialPostPolicy.parsePlatforms(draft.platforms.joinToString(","))
                    ?: return "Platform samajh nahi aaya — instagram, youtube ya facebook me se chuno."
                if (parsedPlatforms.isEmpty()) return "Kam se kam ek platform chuno — instagram, youtube ya facebook."
                null
            }
        }
    }

    /** Pure: create the automation from a validated draft (id + derived schedule assigned). */
    fun applyCreate(existing: List<Automation>, draft: Draft, nowMs: Long, tzOffsetMinutes: Int): List<Automation> {
        val isContext = draft.triggerKind == "context"
        val parsed = if (isContext) {
            ParsedSchedule(cronExpr = null, oneShotAtMs = null)
        } else {
            parseSchedule(draft.scheduleRaw, nowMs, tzOffsetMinutes) ?: return existing
        }
        val automation = Automation(
            id = "automation-" + UUID.randomUUID().toString(),
            name = draft.name.trim(),
            kind = draft.kind,
            scheduleRaw = draft.scheduleRaw.trim(),
            cronExpr = parsed.cronExpr,
            oneShotAtMs = parsed.oneShotAtMs,
            command = draft.command.trim(),
            videoPrompt = draft.videoPrompt.trim(),
            videoDurationSec = draft.videoDurationSec,
            platforms = SocialPostPolicy.parsePlatforms(draft.platforms.joinToString(","))
                ?: draft.platforms.map { it.trim().lowercase() }.filter { it.isNotBlank() },
            caption = draft.caption.trim(),
            schedulerJobId = null,
            enabled = true,
            createdAtMs = nowMs,
            lastRunMs = null,
            runCount = 0,
            runs = emptyList(),
            lastError = null,
            executionSurface = draft.executionSurface.trim().lowercase().takeIf { it in setOf("foreground", "hidden") } ?: "",
            origin = draft.origin.trim().lowercase().takeIf { it in setOf("ui", "channel", "trigger", "child") } ?: "",
            failureStreak = 0,
            triggerKind = if (isContext) "context" else "time",
            contextSpec = if (isContext) draft.contextSpec.trim() else "",
            mode = draft.mode.trim().lowercase()
                .takeIf { it in setOf("auto", "notify", "ask") } ?: "auto",
            cooldownMin = draft.cooldownMin.coerceIn(1, 1440),
            dailyCap = draft.dailyCap.coerceIn(1, AutomationNeev.GLOBAL_DAILY_RUN_CAP)
        )
        return existing + automation
    }

    /** Pure: remove one automation by id. */
    fun applyDelete(existing: List<Automation>, id: String): List<Automation> =
        existing.filterNot { it.id == id.trim() }

    /** Pure: enable / disable one automation by id. */
    fun applySetEnabled(existing: List<Automation>, id: String, enabled: Boolean): List<Automation> =
        existing.map { if (it.id == id.trim()) it.copy(enabled = enabled) else it }

    /** Pure: record the LocalScheduler job id on one automation. */
    fun applySetSchedulerJobId(existing: List<Automation>, id: String, jobId: String?): List<Automation> =
        existing.map { if (it.id == id.trim()) it.copy(schedulerJobId = jobId) else it }

    /** 2.3.6 pure sanitizer: phone/email/URL/token mask, cap 200. */
    fun sanitizeRunDetail(detail: String): String = detail
        .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+"), "[email]")
        .replace(Regex("https?://\\S+"), "[link]")
        .replace(Regex("\\+?\\d[\\d -]{8,}\\d"), "[phone]")
        .replace(Regex("(?i)(token|key|secret)\\s*[:=]\\s*\\S+"), "$1=[chhupa]")
        .take(200)

    fun resumeLine(outcome: RunOutcome): String = when (outcome) {
        RunOutcome.BLOCKED_USER_ACTION ->
            "Login/captcha khud karke Chalu karo bhai."
        RunOutcome.CANCELLED -> "STOP se ruka tha — bolo to dobara chalau."
        RunOutcome.RUNNING -> "Chal raha tha — app band hua to record yahi dikhega."
        else -> ""
    }

    /** 2.3.6: shuru me RUNNING record (kill ho to ghayab nahi). */
    fun applyStartRun(existing: List<Automation>, id: String, startedAtMs: Long):
        List<Automation> = existing.map {
            if (it.id != id.trim()) it else it.copy(
                runs = (it.runs + AutomationRun(
                    startedAtMs, 0L, RunOutcome.RUNNING, "chal raha hai"))
                    .takeLast(MAX_RUNS_KEPT))
        }

    /** Khatm par wahi RUNNING record terminal outcome se update. */
    fun applyFinishRun(existing: List<Automation>, id: String, run: AutomationRun):
        List<Automation> = existing.map { auto ->
            if (auto.id != id.trim()) auto else {
                val clean = run.copy(detail = sanitizeRunDetail(run.detail))
                val idx = auto.runs.indexOfLast {
                    it.outcome == RunOutcome.RUNNING &&
                        it.startedAtMs == run.startedAtMs }
                val runs = if (idx >= 0) {
                    auto.runs.toMutableList().also { it[idx] = clean }
                } else (auto.runs + clean).takeLast(MAX_RUNS_KEPT)
                // F4: finish par wahi streak/auto-pause hisaab jo
                // applyRecordRun karta tha — start/finish rasta
                // purani suraksha kamzor nahi karega.
                auto.copy(
                    lastRunMs = clean.startedAtMs,
                    runCount = auto.runCount + 1,
                    runs = runs,
                    lastError = if (clean.outcome == RunOutcome.OK) null
                        else clean.detail,
                    failureStreak = when (clean.outcome) {
                        RunOutcome.OK -> 0
                        RunOutcome.FAILED -> auto.failureStreak + 1
                        else -> auto.failureStreak
                    },
                    enabled = if (
                        clean.outcome == RunOutcome.FAILED &&
                        auto.failureStreak + 1 >= MAX_FAILURE_STREAK
                    ) false else auto.enabled
                )
            }
        }

    fun historyLine(auto: Automation): String {
        val last = auto.runs.lastOrNull() ?: return "Abhi koi run nahi."
        val resume = resumeLine(last.outcome)
        return "${last.outcome.name}: ${sanitizeRunDetail(last.detail)}" +
            if (resume.isNotBlank()) " $resume" else ""
    }

    /** Pure: append a run record (capped at [MAX_RUNS_KEPT]) and bump the counters. */
    fun applyRecordRun(existing: List<Automation>, id: String, run: AutomationRun): List<Automation> =
        existing.map {
            if (it.id != id.trim()) it else it.copy(
                lastRunMs = run.startedAtMs,
                runCount = it.runCount + 1,
                runs = (it.runs + run).takeLast(MAX_RUNS_KEPT),
                lastError = if (run.outcome == RunOutcome.OK) null else sanitizeRunDetail(run.detail),
                // 1.65.0: the failure streak — OK resets it, FAILED
                // grows it, any other outcome leaves it alone. The
                // scheduler stops re-firing at MAX_FAILURE_STREAK.
                failureStreak = when (run.outcome) {
                    RunOutcome.OK -> 0
                    RunOutcome.FAILED -> it.failureStreak + 1
                    else -> it.failureStreak
                },
                // 1.83.0 (vc148): asal auto-pause — streak 3 par
                // automation band ho jati hai (pehle sirf notice
                // aata tha, schedule chalta rehta tha). Dobara
                // enable user khud karega, wajah theek karke.
                enabled = if (
                    run.outcome == RunOutcome.FAILED &&
                    it.failureStreak + 1 >= MAX_FAILURE_STREAK
                ) false else it.enabled
            )
        }

    /** Pure: the failure streak from a run list (OK resets, FAILED grows). */
    fun failureStreakAfter(runs: List<AutomationRun>): Int {
        var streak = 0
        for (run in runs) {
            streak = when (run.outcome) {
                RunOutcome.OK -> 0
                RunOutcome.FAILED -> streak + 1
                else -> streak
            }
        }
        return streak
    }

    /**
     * 1.65.0: missed-interval merging. A recurring automation
     * whose phone was off misses N intervals — the catch-up
     * runs ONCE (one run covers all missed intervals), never
     * once per missed interval. The LocalScheduler due-job
     * catch-up is already at-most-once per job; this is the
     * named rule the engine's runAutomation catch-up reads.
     */
    fun missedIntervalsMerged(missedCount: Int): Int = 1

    /** Pure: re-schedule one automation (new schedule words → new cron / one-shot, old job id cleared). */
    fun applyReschedule(
        existing: List<Automation>,
        id: String,
        scheduleRaw: String,
        nowMs: Long,
        tzOffsetMinutes: Int
    ): List<Automation> {
        val parsed = parseSchedule(scheduleRaw, nowMs, tzOffsetMinutes) ?: return existing
        return existing.map {
            if (it.id != id.trim()) it else it.copy(
                scheduleRaw = scheduleRaw.trim(),
                cronExpr = parsed.cronExpr,
                oneShotAtMs = parsed.oneShotAtMs,
                schedulerJobId = null
            )
        }
    }

    /** Pure: add a pending post (one per automation — a second replaces the first, never two). */
    fun applyAddPendingPost(existing: List<PendingPost>, post: PendingPost): List<PendingPost> {
        val withoutSame = existing.filterNot { it.automationId == post.automationId }
        return (withoutSame + post).takeLast(MAX_PENDING_POSTS)
    }

    /** Pure: remove a pending post by id. */
    fun applyRemovePendingPost(existing: List<PendingPost>, id: String): List<PendingPost> =
        existing.filterNot { it.id == id.trim() }

    /** Pure: next run of an automation (cron → next occurrence; one-shot → its time when future). */
    fun nextRunMs(automation: Automation, nowMs: Long): Long? {
        automation.cronExpr?.let { return LocalScheduler.nextCronRun(it, nowMs) }
        automation.oneShotAtMs?.let { return if (it > nowMs) it else null }
        return null
    }

    /** Name lookup: exact (case-insensitive) first, then a unique substring match. */
    sealed interface NameResolution {
        data class Found(val automation: Automation) : NameResolution
        data object NotFound : NameResolution
        data class Ambiguous(val matches: List<Automation>) : NameResolution
    }

    fun resolveByName(existing: List<Automation>, name: String): NameResolution {
        val clean = name.trim()
        if (clean.isEmpty()) return NameResolution.NotFound
        existing.firstOrNull { it.name.equals(clean, ignoreCase = true) }
            ?.let { return NameResolution.Found(it) }
        val matches = existing.filter { it.name.contains(clean, ignoreCase = true) }
        return when (matches.size) {
            0 -> NameResolution.NotFound
            1 -> NameResolution.Found(matches[0])
            else -> NameResolution.Ambiguous(matches)
        }
    }

    /** Pure: "08:00, 10 Dec" style display for an epoch-ms time (explicit zone, so tests are stable). */
    fun formatTime(ms: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val fmt = SimpleDateFormat("dd MMM, HH:mm", Locale("en", "IN"))
        fmt.timeZone = tz
        return fmt.format(Date(ms))
    }

    /** Pure: one plain-words line describing an automation (shown in chat + the list). */
    fun describe(automation: Automation, nowMs: Long): String {
        val next = if (automation.triggerKind == "context") {
            "Trigger: " + (AutomationNeev.ContextSpec.decode(automation.contextSpec)
                ?.humanLabel() ?: "context")
        } else {
            nextRunMs(automation, nowMs)?.let { "Agla run: ${formatTime(it)}" } ?: "Agla run: —"
        }
        val last = automation.lastRunMs?.let {
            val outcome = automation.runs.lastOrNull()?.outcome?.name ?: "?"
            "Pichla run: ${formatTime(it)} ($outcome)"
        } ?: "Pichla run: abhi tak nahi chala"
        val what = when (automation.kind) {
            AutomationKind.COMMAND -> automation.command.take(80)
            AutomationKind.FLOW_POST -> "Flow video (${automation.videoDurationSec}s) → ${automation.platforms.joinToString(", ")}"
        }
        return "${automation.name} — ${automation.scheduleRaw} — $what — $next — $last — " +
            "history: ${historyLine(automation)} — " +
            "mode: ${AutomationNeev.Mode.byId(automation.mode).label} — " +
            if (automation.enabled) "Chalu" else "Band"
    }

    // ---- Context wrappers (thin load → apply → save) ----

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun list(context: Context): List<Automation> {
        val raw = prefs(context).getString(KEY_AUTOMATIONS, "[]") ?: "[]"
        val out = ArrayList<Automation>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                Automation.fromJson(arr.optJSONObject(i) ?: continue)?.let { out.add(it) }
            }
        }
        return out
    }

    private fun save(context: Context, list: List<Automation>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY_AUTOMATIONS, arr.toString()).commit()
    }

    fun get(context: Context, id: String): Automation? =
        list(context).firstOrNull { it.id == id.trim() }

    fun insert(context: Context, automation: Automation) {
        save(context, list(context) + automation)
    }

    fun update(context: Context, automation: Automation) {
        save(context, list(context).map { if (it.id == automation.id) automation else it })
    }

    /** Delete by id; returns the deleted automation (so the caller can cancel its alarm), or null. */
    fun delete(context: Context, id: String): Automation? {
        val current = list(context)
        val removed = current.firstOrNull { it.id == id.trim() } ?: return null
        save(context, current.filterNot { it.id == removed.id })
        return removed
    }

    fun listPendingPosts(context: Context): List<PendingPost> {
        val raw = prefs(context).getString(KEY_PENDING_POSTS, "[]") ?: "[]"
        val out = ArrayList<PendingPost>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                PendingPost.fromJson(arr.optJSONObject(i) ?: continue)?.let { out.add(it) }
            }
        }
        return out
    }

    private fun savePendingPosts(context: Context, list: List<PendingPost>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs(context).edit().putString(KEY_PENDING_POSTS, arr.toString()).commit()
    }

    fun addPendingPost(context: Context, post: PendingPost) {
        savePendingPosts(context, applyAddPendingPost(listPendingPosts(context), post))
    }

    fun removePendingPost(context: Context, id: String) {
        savePendingPosts(context, applyRemovePendingPost(listPendingPosts(context), id))
    }

    /** Durable 'Allow all time' grants, per platform (SL-13 lift, user Q6). Values are platform ids. */
    fun getPostGrants(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_POST_GRANTS, "[]") ?: "[]"
        val out = HashSet<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim().lowercase()
                if (v.isNotBlank()) out.add(v)
            }
        }
        return out
    }

    fun setPostGrants(context: Context, grants: Set<String>) {
        val arr = JSONArray()
        grants.map { it.trim().lowercase() }.filter { it.isNotBlank() }.sorted().forEach { arr.put(it) }
        prefs(context).edit().putString(KEY_POST_GRANTS, arr.toString()).commit()
    }
}
