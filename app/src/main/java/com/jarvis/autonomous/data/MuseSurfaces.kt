package com.jarvis.autonomous.data

import android.content.Context
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.83.0-PRO (vc148) — Muse surfaces v1: Goals, Tracking,
 * Watch, Daily Brief, onboarding personalisation.
 *
 * All on-device (SharedPreferences JSON, same shape as the
 * other stores). Proactivity rule: Jarvis speaks/notifies only
 * on a real change or a due check-in the user set up — never
 * spam. Watch is change-only by construction (hash compare);
 * Tracking auto-closes only on a terminal status word or a
 * passed expiry the user set; the Daily Brief is composed
 * from these objects + today's automation runs, nothing
 * invented.
 */
object MuseSurfaces {

    // ---- Goals ----

    data class Goal(
        val id: String,
        val title: String,
        val why: String,
        val targetDateMs: Long?,
        /** Check-in cadence in days (0 = no check-in). */
        val checkInEveryDays: Int,
        val createdAtMs: Long,
        val lastCheckInMs: Long?,
        /** Progress notes, oldest first, capped. */
        val progress: List<String>,
        val status: String // "active" | "done" | "paused"
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id); put("title", title); put("why", why)
            if (targetDateMs != null) put("targetDateMs", targetDateMs)
            put("checkInEveryDays", checkInEveryDays)
            put("createdAtMs", createdAtMs)
            if (lastCheckInMs != null) put("lastCheckInMs", lastCheckInMs)
            put("progress", JSONArray(progress)); put("status", status)
        }

        companion object {
            fun fromJson(o: JSONObject): Goal? = runCatching {
                Goal(
                    id = o.optString("id"), title = o.optString("title"),
                    why = o.optString("why"),
                    targetDateMs = o.optLong("targetDateMs", -1L).takeIf { it >= 0 },
                    checkInEveryDays = o.optInt("checkInEveryDays", 0),
                    createdAtMs = o.optLong("createdAtMs"),
                    lastCheckInMs = o.optLong("lastCheckInMs", -1L).takeIf { it >= 0 },
                    progress = (0 until (o.optJSONArray("progress")?.length() ?: 0))
                        .map { o.optJSONArray("progress").optString(it) }
                        .filter { it.isNotBlank() },
                    status = o.optString("status", "active")
                        .takeIf { it in setOf("active", "done", "paused") } ?: "active"
                ).takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
            }.getOrNull()
        }
    }

    /** Pure: is a goal check-in due at [nowMs]? */
    fun goalCheckInDue(goal: Goal, nowMs: Long): Boolean {
        if (goal.status != "active" || goal.checkInEveryDays <= 0) return false
        val base = goal.lastCheckInMs ?: goal.createdAtMs
        return nowMs - base >= goal.checkInEveryDays * 24L * 60 * 60 * 1000
    }

    /** Pure: days left to target (negative = overdue), null = no target. */
    fun goalDaysLeft(goal: Goal, nowMs: Long): Long? =
        goal.targetDateMs?.let { (it - nowMs) / (24L * 60 * 60 * 1000) }

    fun validateGoal(title: String, checkInEveryDays: Int): String? = when {
        title.isBlank() -> "Goal ka naam khaali hai."
        title.length > 120 -> "Goal ka naam 120 akshar se chhota rakho."
        checkInEveryDays !in 0..90 -> "Check-in 0 (band) ya 1–90 din rakho."
        else -> null
    }

    // ---- Tracking ----

    data class TrackingItem(
        val id: String,
        val title: String,
        val kind: String, // parcel | form | bill | recharge | other
        val expectedMs: Long?,
        val statusText: String,
        val createdAtMs: Long,
        val closedAtMs: Long?,
        val closeReason: String
    ) {
        val isOpen: Boolean get() = closedAtMs == null

        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id); put("title", title); put("kind", kind)
            if (expectedMs != null) put("expectedMs", expectedMs)
            put("statusText", statusText); put("createdAtMs", createdAtMs)
            if (closedAtMs != null) put("closedAtMs", closedAtMs)
            put("closeReason", closeReason)
        }

        companion object {
            fun fromJson(o: JSONObject): TrackingItem? = runCatching {
                TrackingItem(
                    id = o.optString("id"), title = o.optString("title"),
                    kind = o.optString("kind", "other"),
                    expectedMs = o.optLong("expectedMs", -1L).takeIf { it >= 0 },
                    statusText = o.optString("statusText"),
                    createdAtMs = o.optLong("createdAtMs"),
                    closedAtMs = o.optLong("closedAtMs", -1L).takeIf { it >= 0 },
                    closeReason = o.optString("closeReason")
                ).takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
            }.getOrNull()
        }
    }

    private val TERMINAL_WORDS = listOf(
        "delivered", "pahunch gaya", "mil gaya", "complete", "ho gaya",
        "approved", "manzoor", "paid", "bhar diya", "done", "khatam",
        "cancelled", "radd", "rejected", "expired", "samapt"
    )

    /**
     * Pure auto-close rule: terminal status word, or expected
     * date passed by more than [graceDays] (the user set that
     * date — Jarvis does not invent closure). Returns the
     * close reason or null (still open).
     */
    fun trackingAutoCloseReason(item: TrackingItem, nowMs: Long, graceDays: Int = 2): String? {
        if (!item.isOpen) return null
        val status = item.statusText.lowercase()
        if (TERMINAL_WORDS.any { status.contains(it) }) {
            return "Status '${item.statusText}' — kaam poora, tracking band."
        }
        val expected = item.expectedMs
        if (expected != null && nowMs - expected > graceDays * 24L * 60 * 60 * 1000) {
            return "Tay tareekh beet gayi — tracking band (galat ho to dobara kholo)."
        }
        return null
    }

    /** Apply auto-close to a list; returns (updated, closedNow). */
    fun applyTrackingAutoClose(
        items: List<TrackingItem>,
        nowMs: Long
    ): Pair<List<TrackingItem>, List<TrackingItem>> {
        val closedNow = ArrayList<TrackingItem>()
        val updated = items.map { item ->
            val reason = trackingAutoCloseReason(item, nowMs)
            if (reason == null) item else {
                val closed = item.copy(closedAtMs = nowMs, closeReason = reason)
                closedNow.add(closed)
                closed
            }
        }
        return updated to closedNow
    }

    // ---- Watch (change-only notify) ----

    enum class WatchKind(val id: String, val label: String) {
        BATTERY("battery", "Battery %"),
        WIFI("wifi", "Wi-Fi naam"),
        GOAL_PROGRESS("goal_progress", "Goal progress"),
        TRACKING_STATUS("tracking_status", "Tracking status"),
        AUTOMATION_OUTCOME("automation_outcome", "Automation ka last result"),
        CUSTOM("custom", "Meri likhi value");

        companion object {
            fun byId(id: String): WatchKind = entries.firstOrNull { it.id == id } ?: CUSTOM
        }
    }

    data class Watch(
        val id: String,
        val title: String,
        val kind: String,
        /** Goal/tracking/automation id for entity kinds, else "". */
        val entityId: String,
        val checkEveryHours: Int,
        val lastValue: String,
        val lastHash: String,
        val lastCheckedMs: Long?,
        val lastChangedMs: Long?,
        val enabled: Boolean,
        val schedulerJobId: String?
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id); put("title", title); put("kind", kind)
            put("entityId", entityId); put("checkEveryHours", checkEveryHours)
            put("lastValue", lastValue); put("lastHash", lastHash)
            if (lastCheckedMs != null) put("lastCheckedMs", lastCheckedMs)
            if (lastChangedMs != null) put("lastChangedMs", lastChangedMs)
            put("enabled", enabled)
            if (schedulerJobId != null) put("schedulerJobId", schedulerJobId)
        }

        companion object {
            fun fromJson(o: JSONObject): Watch? = runCatching {
                Watch(
                    id = o.optString("id"), title = o.optString("title"),
                    kind = o.optString("kind", "custom"),
                    entityId = o.optString("entityId"),
                    checkEveryHours = o.optInt("checkEveryHours", 6).coerceIn(1, 168),
                    lastValue = o.optString("lastValue"),
                    lastHash = o.optString("lastHash"),
                    lastCheckedMs = o.optLong("lastCheckedMs", -1L).takeIf { it >= 0 },
                    lastChangedMs = o.optLong("lastChangedMs", -1L).takeIf { it >= 0 },
                    enabled = o.optBoolean("enabled", true),
                    schedulerJobId = o.optString("schedulerJobId").takeIf { it.isNotBlank() }
                ).takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
            }.getOrNull()
        }
    }

    const val WATCH_CHECK_MARKER = "__WATCH_CHECK__:"
    const val DAILY_BRIEF_MARKER = "__DAILY_BRIEF__"

    /** Pure: stable hash of a watch value (change detection). */
    fun valueHash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.trim().lowercase().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    /**
     * Pure watch check: returns (updated watch, changed?).
     * First check only records the baseline — no notify.
     * Notify happens ONLY when the value actually changed.
     */
    fun applyWatchCheck(watch: Watch, newValue: String, nowMs: Long): Pair<Watch, Boolean> {
        val hash = valueHash(newValue)
        val changed = watch.lastHash.isNotBlank() && hash != watch.lastHash
        val updated = watch.copy(
            lastValue = newValue,
            lastHash = hash,
            lastCheckedMs = nowMs,
            lastChangedMs = if (changed) nowMs else watch.lastChangedMs
        )
        return updated to changed
    }

    // ---- Personalisation (onboarding) ----

    data class Personalisation(
        val callName: String = "",
        val language: String = "hinglish", // hinglish | hindi | english
        val interests: List<String> = emptyList(),
        val briefTime: String = "07:00",
        /** "kam" = sirf zaroori, "normal", "zyada" = har change. */
        val proactivity: String = "normal"
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("callName", callName); put("language", language)
            put("interests", JSONArray(interests)); put("briefTime", briefTime)
            put("proactivity", proactivity)
        }

        companion object {
            fun fromJson(o: JSONObject): Personalisation = Personalisation(
                callName = o.optString("callName"),
                language = o.optString("language", "hinglish")
                    .takeIf { it in setOf("hinglish", "hindi", "english") } ?: "hinglish",
                interests = (0 until (o.optJSONArray("interests")?.length() ?: 0))
                    .map { o.optJSONArray("interests").optString(it) }
                    .filter { it.isNotBlank() },
                briefTime = o.optString("briefTime", "07:00"),
                proactivity = o.optString("proactivity", "normal")
                    .takeIf { it in setOf("kam", "normal", "zyada") } ?: "normal"
            )
        }
    }

    val INTEREST_OPTIONS = listOf(
        "padhai", "kheti", "safar", "ghar", "din", "phone", "kaam", "sehat"
    )

    /** Templates matching the user's interests first (personalised gallery order). */
    fun personalisedTemplates(p: Personalisation): List<AutomationNeev.Template> {
        if (p.interests.isEmpty()) return AutomationNeev.TEMPLATES
        val (mine, rest) = AutomationNeev.TEMPLATES.partition { it.interest in p.interests }
        return mine + rest
    }

    // ---- Daily Brief (pure compose) ----

    /**
     * Compose the brief from real objects only. Empty sections
     * say so plainly — nothing is invented, no weather/news
     * claim without a source (that stays a chat command).
     */
    fun composeBrief(
        personalisation: Personalisation,
        goals: List<Goal>,
        tracking: List<TrackingItem>,
        watches: List<Watch>,
        automations: List<AutomationStore.Automation>,
        nowMs: Long,
        dayStartMs: Long
    ): String {
        val lines = ArrayList<String>()
        val name = personalisation.callName.trim()
        lines.add(if (name.isBlank()) "Aaj ka brief:" else "$name, aaj ka brief:")

        val dueGoals = goals.filter { goalCheckInDue(it, nowMs) }
        val activeGoals = goals.filter { it.status == "active" }
        if (activeGoals.isEmpty()) {
            lines.add("Goals: koi goal nahi hai — Surfaces tab se pehla goal banao.")
        } else {
            lines.add("Goals: ${activeGoals.size} chalu.")
            dueGoals.forEach { lines.add("  • Check-in due: ${it.title} — progress batao.") }
            activeGoals.forEach { goal ->
                val days = goalDaysLeft(goal, nowMs)
                if (days != null && days in 0..7) {
                    lines.add("  • '${goal.title}' ki tareekh $days din me hai.")
                } else if (days != null && days < 0) {
                    lines.add("  • '${goal.title}' ki tareekh beet gayi hai.")
                }
            }
        }

        val openTracking = tracking.filter { it.isOpen }
        if (openTracking.isEmpty()) {
            lines.add("Tracking: kuch khula nahi hai.")
        } else {
            lines.add("Tracking: ${openTracking.size} khula hai.")
            openTracking.take(5).forEach {
                lines.add("  • ${it.title}" + if (it.statusText.isNotBlank()) " — ${it.statusText}" else "")
            }
        }

        val changedWatches = watches.filter {
            it.enabled && it.lastChangedMs != null && it.lastChangedMs >= dayStartMs
        }
        if (changedWatches.isNotEmpty()) {
            lines.add("Watch me badlaav:")
            changedWatches.forEach { lines.add("  • ${it.title}: ${it.lastValue}") }
        }

        val runsToday = automations.sumOf { a -> a.runs.count { it.startedAtMs >= dayStartMs } }
        val failedToday = automations.sumOf { a ->
            a.runs.count {
                it.startedAtMs >= dayStartMs &&
                    it.outcome == AutomationStore.RunOutcome.FAILED
            }
        }
        val paused = automations.filter {
            !it.enabled && it.failureStreak >= AutomationStore.MAX_FAILURE_STREAK
        }
        lines.add(
            "Automations: ${automations.count { it.enabled }} chalu, aaj $runsToday run" +
                if (failedToday > 0) ", $failedToday fail." else "."
        )
        paused.forEach {
            lines.add("  • '${it.name}' fail hone par band hai — wajah theek karke enable karo.")
        }
        return lines.joinToString("\n")
    }

    // ---- Stores (thin Context wrappers) ----

    private const val PREFS = "jarvis_muse_surfaces"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun <T> loadList(context: Context, key: String, parse: (JSONObject) -> T?): List<T> {
        val raw = prefs(context).getString(key, "[]") ?: "[]"
        val out = ArrayList<T>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                parse(arr.optJSONObject(i) ?: continue)?.let { out.add(it) }
            }
        }
        return out
    }

    private fun saveList(context: Context, key: String, items: List<JSONObject>) {
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        prefs(context).edit().putString(key, arr.toString()).commit()
    }

    fun listGoals(context: Context): List<Goal> =
        loadList(context, "goals_json") { Goal.fromJson(it) }

    fun saveGoals(context: Context, goals: List<Goal>) =
        saveList(context, "goals_json", goals.map { it.toJson() })

    fun addGoal(context: Context, goal: Goal) = saveGoals(context, listGoals(context) + goal)

    fun updateGoal(context: Context, goal: Goal) =
        saveGoals(context, listGoals(context).map { if (it.id == goal.id) goal else it })

    fun deleteGoal(context: Context, id: String) =
        saveGoals(context, listGoals(context).filterNot { it.id == id })

    fun listTracking(context: Context): List<TrackingItem> =
        loadList(context, "tracking_json") { TrackingItem.fromJson(it) }

    fun saveTracking(context: Context, items: List<TrackingItem>) =
        saveList(context, "tracking_json", items.map { it.toJson() })

    fun addTracking(context: Context, item: TrackingItem) =
        saveTracking(context, listTracking(context) + item)

    fun updateTracking(context: Context, item: TrackingItem) =
        saveTracking(context, listTracking(context).map { if (it.id == item.id) item else it })

    fun deleteTracking(context: Context, id: String) =
        saveTracking(context, listTracking(context).filterNot { it.id == id })

    /** Run auto-close over stored tracking; returns items closed by this pass. */
    fun runTrackingAutoClose(context: Context, nowMs: Long): List<TrackingItem> {
        val (updated, closedNow) = applyTrackingAutoClose(listTracking(context), nowMs)
        if (closedNow.isNotEmpty()) saveTracking(context, updated)
        return closedNow
    }

    fun listWatches(context: Context): List<Watch> =
        loadList(context, "watches_json") { Watch.fromJson(it) }

    fun saveWatches(context: Context, watches: List<Watch>) =
        saveList(context, "watches_json", watches.map { it.toJson() })

    fun addWatch(context: Context, watch: Watch) =
        saveWatches(context, listWatches(context) + watch)

    fun updateWatch(context: Context, watch: Watch) =
        saveWatches(context, listWatches(context).map { if (it.id == watch.id) watch else it })

    fun deleteWatch(context: Context, id: String) =
        saveWatches(context, listWatches(context).filterNot { it.id == id })

    fun getWatch(context: Context, id: String): Watch? =
        listWatches(context).firstOrNull { it.id == id }

    fun loadPersonalisation(context: Context): Personalisation {
        val raw = prefs(context).getString("personalisation_json", null) ?: return Personalisation()
        return runCatching { Personalisation.fromJson(JSONObject(raw)) }
            .getOrDefault(Personalisation())
    }

    fun savePersonalisation(context: Context, p: Personalisation) {
        prefs(context).edit().putString("personalisation_json", p.toJson().toString()).commit()
    }

    fun newId(prefix: String): String = prefix + "-" + UUID.randomUUID().toString().take(8)
}
