package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.83.0-PRO (vc148) — Automation neev.
 *
 * Describe-to-automate (Hinglish words -> schema -> preview ->
 * approve), context triggers (event-based, no polling), modes
 * (auto / sirf-batao / har-baar-poochho), rollback snapshots,
 * India template gallery, and the background budget caps.
 *
 * Safety (SL-1..17): an automation NEVER pays, never uses a
 * PIN/OTP, never solves a captcha, never deletes or sends money
 * on its own. The schema validator refuses such commands in
 * AUTO mode and offers notify/ask mode instead; at run time the
 * TRIGGER run-context gates still apply unchanged.
 */
object AutomationNeev {

    // ---- Context triggers (event-based) ----

    enum class ContextKind(val id: String, val label: String) {
        WIFI_CONNECTED("wifi_connected", "Wi-Fi connect hote hi"),
        WIFI_DISCONNECTED("wifi_disconnected", "Wi-Fi disconnect hote hi"),
        BT_CONNECTED("bt_connected", "Bluetooth device connect hote hi"),
        BT_DISCONNECTED("bt_disconnected", "Bluetooth device disconnect hote hi"),
        GEOFENCE_ENTER("geofence_enter", "Jagah par pahunchte hi"),
        GEOFENCE_EXIT("geofence_exit", "Jagah se nikalte hi"),
        CHARGER_CONNECTED("charger_connected", "Charger lagte hi"),
        CHARGER_DISCONNECTED("charger_disconnected", "Charger hat-te hi"),
        SCREEN_ON("screen_on", "Screen on hote hi"),
        SCREEN_OFF("screen_off", "Screen off hote hi"),
        SCREEN_UNLOCK("screen_unlock", "Phone unlock hote hi"),
        BATTERY_LOW("battery_low", "Battery low hote hi"),
        // 1.84.0 (vc149) B3/B4: app-foreground, notification,
        // calendar, SMS/call (notification channel se — call-log
        // /phone-state permission kabhi nahi).
        APP_FOREGROUND("app_foreground", "App khulte hi"),
        NOTIFICATION("notification", "Notification aate hi"),
        CALENDAR_START("calendar_start", "Calendar event shuru hote hi"),
        CALENDAR_END("calendar_end", "Calendar event khatam hote hi"),
        SMS_NOTIFICATION("sms_notification", "SMS/bank message aate hi"),
        CALL_NOTIFICATION("call_notification", "Call notification aate hi");

        companion object {
            fun byId(id: String): ContextKind? = entries.firstOrNull { it.id == id }
        }
    }

    /**
     * One context trigger. [match] = optional Wi-Fi SSID / BT
     * device name (blank = any). Geofence carries coordinates.
     * Encoded as "kind|match|lat|lng|radiusM" in the automation
     * record so old records (no field) stay valid.
     */
    data class ContextSpec(
        val kind: ContextKind,
        val match: String = "",
        val latitude: Double? = null,
        val longitude: Double? = null,
        val radiusM: Int = 150
    ) {
        fun encode(): String =
            listOf(kind.id, match.replace("|", " "), latitude?.toString() ?: "",
                longitude?.toString() ?: "", radiusM.toString()).joinToString("|")

        fun humanLabel(): String = when (kind) {
            ContextKind.WIFI_CONNECTED ->
                if (match.isBlank()) "Wi-Fi connect hote hi" else "Wi-Fi '$match' connect hote hi"
            ContextKind.WIFI_DISCONNECTED ->
                if (match.isBlank()) "Wi-Fi disconnect hote hi" else "Wi-Fi '$match' disconnect hote hi"
            ContextKind.BT_CONNECTED ->
                if (match.isBlank()) "Bluetooth connect hote hi" else "Bluetooth '$match' connect hote hi"
            ContextKind.BT_DISCONNECTED ->
                if (match.isBlank()) "Bluetooth disconnect hote hi" else "Bluetooth '$match' disconnect hote hi"
            ContextKind.GEOFENCE_ENTER -> "Jagah (${latitude ?: "?"}, ${longitude ?: "?"}) par pahunchte hi"
            ContextKind.GEOFENCE_EXIT -> "Jagah (${latitude ?: "?"}, ${longitude ?: "?"}) se nikalte hi"
            else -> kind.label
        }

        companion object {
            fun decode(raw: String): ContextSpec? {
                val parts = raw.split("|")
                if (parts.isEmpty()) return null
                val kind = ContextKind.byId(parts[0].trim()) ?: return null
                return ContextSpec(
                    kind = kind,
                    match = parts.getOrNull(1)?.trim() ?: "",
                    latitude = parts.getOrNull(2)?.toDoubleOrNull(),
                    longitude = parts.getOrNull(3)?.toDoubleOrNull(),
                    radiusM = parts.getOrNull(4)?.toIntOrNull()?.coerceIn(50, 5000) ?: 150
                )
            }
        }
    }

    /** Pure validation of a context spec; refusal line or null. */
    fun validateContextSpec(spec: ContextSpec): String? {
        if (spec.kind == ContextKind.GEOFENCE_ENTER || spec.kind == ContextKind.GEOFENCE_EXIT) {
            val lat = spec.latitude ?: return "Jagah wale trigger ke liye latitude/longitude chahiye — jaise 25.61, 85.14."
            val lng = spec.longitude ?: return "Jagah wale trigger ke liye latitude/longitude chahiye — jaise 25.61, 85.14."
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return "Coordinates galat lag rahe hain — dobara check karo."
            if (spec.radiusM !in 50..5000) return "Radius 50 se 5000 meter ke beech rakho."
        }
        if (spec.match.length > 64) return "Naam bahut lamba hai."
        return null
    }

    // ---- Modes ----

    enum class Mode(val id: String, val label: String) {
        AUTO("auto", "Khud chalao"),
        NOTIFY("notify", "Sirf batao (kaam mat karo)"),
        ASK("ask", "Har baar pehle poochho");

        companion object {
            fun byId(id: String): Mode = entries.firstOrNull { it.id == id } ?: AUTO
        }
    }

    // ---- Schema validator (safety + budget) ----

    /** Hard background budget: at most this many automation runs a day, all automations together. */
    const val GLOBAL_DAILY_RUN_CAP = 50
    const val DEFAULT_COOLDOWN_MIN = 10
    const val DEFAULT_DAILY_CAP = 20

    private val SENSITIVE_PATTERNS = listOf(
        "otp", "pin daal", "pin dal", "upi pin", "password daal", "password dal",
        "captcha solve", "captcha bhar", "payment kar", "pay kar do", "paisa bhej",
        "paise bhej", "money transfer", "delete kar do", "hata do permanently",
        "account band", "recharge kar do", "order kar do", "booking kar do"
    )
    private val REMINDER_WORDS = listOf("yaad", "reminder", "batao", "bata dena", "check karo", "status")

    /** True when the command itself asks for a never-auto action. */
    fun isSensitiveCommand(command: String): Boolean {
        val c = command.lowercase()
        if (REMINDER_WORDS.any { c.contains(it) } &&
            !c.contains("otp") && !c.contains("pin") && !c.contains("captcha")
        ) {
            // "bill bharne ki yaad dilao" is a reminder, not a payment.
            return SENSITIVE_PATTERNS.any { c.contains(it) && it.contains("otp") }
        }
        return SENSITIVE_PATTERNS.any { c.contains(it) }
    }

    /**
     * Validate a full automation schema before preview/approve.
     * Returns refusal lines (empty = valid). This is the gate
     * between describe-words and a stored automation.
     */
    fun validateSchema(
        name: String,
        command: String,
        mode: Mode,
        cooldownMin: Int,
        dailyCap: Int,
        contextSpec: ContextSpec?,
        scheduleRaw: String
    ): List<String> {
        val errors = ArrayList<String>()
        if (name.isBlank()) errors.add("Naam khaali hai.")
        if (name.length > 60) errors.add("Naam 60 akshar se chhota rakho.")
        if (command.isBlank()) errors.add("Kaam khaali hai — kya karna hai, wo likho.")
        if (command.length > 500) errors.add("Kaam bahut lamba hai (500 akshar tak).")
        if (command.trim().startsWith("__")) errors.add("Ye command automation se nahi chal sakta.")
        if (contextSpec == null && scheduleRaw.isBlank()) {
            errors.add("Trigger nahi mila — time ('roz subah 7 baje') ya event ('charger lagte hi') batao.")
        }
        contextSpec?.let { validateContextSpec(it)?.let { e -> errors.add(e) } }
        if (cooldownMin !in 1..1440) errors.add("Cooldown 1 se 1440 minute ke beech rakho.")
        if (dailyCap !in 1..GLOBAL_DAILY_RUN_CAP) {
            errors.add("Roz ki limit 1 se $GLOBAL_DAILY_RUN_CAP ke beech rakho.")
        }
        if (mode == Mode.AUTO && isSensitiveCommand(command)) {
            errors.add(
                "Ye kaam khud-b-khud nahi chal sakta (paisa/OTP/PIN/captcha/delete hamesha tumhare haath me). " +
                    "Mode 'Sirf batao' ya 'Har baar poochho' chuno."
            )
        }
        return errors
    }

    // ---- Describe-to-automate (Hinglish parser) ----

    data class Described(
        val name: String,
        val command: String,
        /** "HH:MM daily" style when a time trigger was found, else "". */
        val scheduleRaw: String,
        val contextSpec: ContextSpec?,
        val mode: Mode,
        /** What the parser could not settle — shown in preview, never guessed silently. */
        val notes: List<String>
    ) {
        fun previewLines(): List<String> {
            val lines = ArrayList<String>()
            lines.add("Naam: $name")
            lines.add(
                "Trigger: " + when {
                    contextSpec != null -> contextSpec.humanLabel()
                    scheduleRaw.isNotBlank() -> scheduleRaw
                    else -> "samajh nahi aaya"
                }
            )
            lines.add("Kaam: $command")
            lines.add("Mode: ${mode.label}")
            lines.add("Limit: roz zyada se zyada $DEFAULT_DAILY_CAP baar, do run ke beech $DEFAULT_COOLDOWN_MIN minute ka gap")
            notes.forEach { lines.add("Dhyaan do: $it") }
            return lines
        }
    }

    private val TIME_WORDS = mapOf(
        "subah" to 7, "savere" to 7, "dopahar" to 13, "shaam" to 18, "raat" to 21
    )

    /**
     * Parse Hinglish describe-words into a schema draft. Pure
     * and deterministic (no model call): what it cannot settle
     * lands in [Described.notes] for the preview, and approval
     * is always the user's tap.
     */
    fun describe(rawText: String): Described {
        val raw = rawText.trim()
        val lower = raw.lowercase()
        val notes = ArrayList<String>()
        var contextSpec: ContextSpec? = null
        var scheduleRaw = ""
        var command = raw

        // Context triggers first (they carry their own phrases).
        val contextRules: List<Pair<List<String>, ContextKind>> = listOf(
            listOf("wifi connect", "wi-fi connect", "wifi se connect", "wifi jud") to ContextKind.WIFI_CONNECTED,
            listOf("wifi disconnect", "wi-fi disconnect", "wifi kat", "wifi band") to ContextKind.WIFI_DISCONNECTED,
            listOf("bluetooth connect", "bluetooth jud", "earbuds connect", "headphone connect") to ContextKind.BT_CONNECTED,
            listOf("bluetooth disconnect", "bluetooth kat") to ContextKind.BT_DISCONNECTED,
            listOf("charger lag", "charging lag", "charge par lag") to ContextKind.CHARGER_CONNECTED,
            listOf("charger hat", "charger nikal", "charging band") to ContextKind.CHARGER_DISCONNECTED,
            listOf("screen on", "screen khul") to ContextKind.SCREEN_ON,
            listOf("screen off", "screen band") to ContextKind.SCREEN_OFF,
            listOf("unlock kar", "phone khul", "lock khul") to ContextKind.SCREEN_UNLOCK,
            listOf("battery low", "battery kam") to ContextKind.BATTERY_LOW,
            listOf("ghar pahunch", "jagah pahunch", "location par aa", "wahan pahunch") to ContextKind.GEOFENCE_ENTER,
            listOf("ghar se nikal", "jagah se nikal", "wahan se nikal") to ContextKind.GEOFENCE_EXIT,
            listOf("app khulte hi", "app khule to", "app open hote hi") to ContextKind.APP_FOREGROUND,
            listOf("notification aate hi", "notification aaye to") to ContextKind.NOTIFICATION,
            listOf("meeting shuru", "calendar event shuru", "event shuru hote hi") to ContextKind.CALENDAR_START,
            listOf("meeting khatam", "calendar event khatam", "event khatam hote hi") to ContextKind.CALENDAR_END,
            listOf("bank sms", "sms aate hi", "bank message aate hi") to ContextKind.SMS_NOTIFICATION,
            listOf("call aate hi", "missed call aate hi") to ContextKind.CALL_NOTIFICATION
        )
        for ((phrases, kind) in contextRules) {
            if (phrases.any { lower.contains(it) }) {
                val coords = Regex("(-?\\d+\\.\\d+)\\s*,\\s*(-?\\d+\\.\\d+)").find(raw)
                val quoted = Regex("\"([^\"]{2,64})\"").find(raw)?.groupValues?.get(1) ?: ""
                contextSpec = ContextSpec(
                    kind = kind,
                    match = quoted,
                    latitude = coords?.groupValues?.get(1)?.toDoubleOrNull(),
                    longitude = coords?.groupValues?.get(2)?.toDoubleOrNull()
                )
                if ((kind == ContextKind.GEOFENCE_ENTER || kind == ContextKind.GEOFENCE_EXIT) && coords == null) {
                    notes.add("Jagah ke coordinates nahi mile — preview ke neeche lat,lng likh kar dobara banao.")
                }
                break
            }
        }

        if (contextSpec == null) {
            // Time trigger: "7 baje", "07:30", "subah 7", "roz raat 9 baje".
            val hm = Regex("(\\d{1,2}):(\\d{2})").find(lower)
            val baje = Regex("(\\d{1,2})\\s*baje").find(lower)
            var hour: Int? = null
            var minute = 0
            if (hm != null) {
                hour = hm.groupValues[1].toIntOrNull()
                minute = hm.groupValues[2].toIntOrNull() ?: 0
            } else if (baje != null) {
                hour = baje.groupValues[1].toIntOrNull()
            }
            val dayWord = TIME_WORDS.keys.firstOrNull { lower.contains(it) }
            if (hour != null && dayWord != null) {
                // "shaam 7 baje" = 19:00, "raat 9" = 21:00, "dopahar 1" = 13:00.
                if ((dayWord == "shaam" || dayWord == "raat" || dayWord == "dopahar") && hour in 1..11) {
                    hour += 12
                }
            } else if (hour == null && dayWord != null) {
                hour = TIME_WORDS[dayWord]
                notes.add("Sirf '$dayWord' mila — ${hour}:00 maan liya, preview me check kar lo.")
            }
            if (hour != null && hour in 0..23 && minute in 0..59) {
                val qualifier = when {
                    lower.contains("weekday") || lower.contains("somvaar se shukravaar") -> "weekdays"
                    lower.contains("weekend") || lower.contains("shanivaar") && lower.contains("ravivaar") -> "weekends"
                    lower.contains("ek baar") || lower.contains("sirf aaj") || lower.contains("kal ") -> "once"
                    else -> "daily"
                }
                scheduleRaw = "%02d:%02d %s".format(hour, minute, qualifier)
            }
        }

        // Command = words after the trigger phrase ("... hote hi X",
        // "... baje X", "... par X"); fallback = whole text.
        val separators = listOf("hote hi", "lagte hi", "pahunchte hi", "nikalte hi", "baje", "par ")
        for (sep in separators) {
            val idx = lower.indexOf(sep)
            if (idx >= 0) {
                val after = raw.substring(idx + sep.length).trim().trimStart(',', ':', '-').trim()
                if (after.length >= 4) {
                    command = after
                    break
                }
            }
        }
        command = command.replace(Regex("(?i)^(to|toh|phir|fir)\\s+"), "").trim()
        if (command.isBlank()) command = raw

        val mode = when {
            lower.contains("sirf bata") || lower.contains("sirf yaad dila") -> Mode.NOTIFY
            lower.contains("poochh kar") || lower.contains("pooch ke") || lower.contains("approval") -> Mode.ASK
            isSensitiveCommand(command) -> {
                notes.add("Ye kaam sensitive hai — mode 'Har baar poochho' rakha hai, paisa/OTP/PIN kabhi auto nahi hoga.")
                Mode.ASK
            }
            else -> Mode.AUTO
        }

        val name = command.take(40).trim().replaceFirstChar { it.uppercase() }
            .ifBlank { "Meri automation" }
        if (contextSpec == null && scheduleRaw.isBlank()) {
            notes.add("Trigger samajh nahi aaya — 'roz subah 7 baje …' ya 'charger lagte hi …' jaise likho.")
        }
        return Described(name, command, scheduleRaw, contextSpec, mode, notes)
    }

    // ---- India template gallery ----

    data class Template(
        val id: String,
        val title: String,
        val detail: String,
        val describeText: String,
        val interest: String
    )

    val TEMPLATES: List<Template> = listOf(
        Template("subah-brief", "Subah ka brief", "Roz subah 7 baje din ka brief — goals, tracking, automations.",
            "roz subah 7 baje aaj ka brief batao", "din"),
        Template("mausam", "Subah mausam", "Roz subah 6:30 mausam + baarish ki chetaavni.",
            "roz subah 6:30 mausam batao, baarish ho to chetaavni do", "kheti"),
        Template("pnr", "Train PNR yaad", "Roz shaam PNR status check karne ki yaad.",
            "roz shaam 6 baje train PNR status check karne ki yaad dilao", "safar"),
        Template("bijli-bill", "Bijli bill reminder", "Har mahine ki tay tareekh par bill ki yaad (payment hamesha tum).",
            "roz subah 9 baje bijli bill bharne ki yaad dilao, sirf batao", "ghar"),
        Template("scholarship", "Scholarship deadline watch", "Roz scholarship/form ki last date check.",
            "roz subah 8 baje scholarship aur form ki last date check karo", "padhai"),
        Template("mandi", "Mandi bhav", "Roz subah fasal ke mandi bhav.",
            "roz subah 8 baje mandi bhav batao", "kheti"),
        Template("recharge", "Recharge expiry yaad", "Recharge khatam hone se pehle yaad.",
            "roz raat 9 baje recharge expiry check karke yaad dilao, sirf batao", "ghar"),
        Template("charger", "Charger lagte hi battery", "Charger lagte hi battery % aur kal ka plan.",
            "charger lagte hi battery kitni hai batao", "phone"),
        Template("wifi-ghar", "Ghar Wi-Fi par brief", "Ghar ke Wi-Fi se judte hi din ka haal.",
            "wifi connect hote hi aaj ka brief batao", "ghar"),
        Template("raat-plan", "Raat ko kal ka plan", "Roz raat 9:30 kal ke kaam ki list.",
            "roz raat 9:30 kal ka plan batao", "din")
    )

    // ---- Budget gate (pure) ----

    sealed interface FireDecision {
        data object Fire : FireDecision
        data class Skip(val reason: String) : FireDecision
    }

    /**
     * Pure fire gate for context triggers: cooldown, per-
     * automation daily cap, global daily cap. Proactivity spam
     * rokna isi ka kaam hai — event kitni bhi baar aaye, run
     * limit ke andar hi hoga.
     */
    fun shouldFire(
        automation: AutomationStore.Automation,
        nowMs: Long,
        globalRunsToday: Int,
        dayStartMs: Long
    ): FireDecision {
        if (!automation.enabled) return FireDecision.Skip("band hai")
        if (automation.failureStreak >= AutomationStore.MAX_FAILURE_STREAK) {
            return FireDecision.Skip("failure streak — auto-pause")
        }
        val cooldownMs = automation.cooldownMin.coerceAtLeast(1) * 60_000L
        val last = automation.lastRunMs
        if (last != null && nowMs - last < cooldownMs) return FireDecision.Skip("cooldown")
        val runsToday = automation.runs.count { it.startedAtMs >= dayStartMs }
        if (runsToday >= automation.dailyCap.coerceAtLeast(1)) return FireDecision.Skip("roz ki limit poori")
        if (globalRunsToday >= GLOBAL_DAILY_RUN_CAP) return FireDecision.Skip("global roz limit poori")
        return FireDecision.Fire
    }

    fun dayStartMs(nowMs: Long, tzOffsetMinutes: Int): Long {
        val offsetMs = tzOffsetMinutes * 60_000L
        val dayMs = 24L * 60 * 60 * 1000
        return ((nowMs + offsetMs) / dayMs) * dayMs - offsetMs
    }

    // ---- Rollback snapshots ----

    data class Snapshot(
        val automationId: String,
        val label: String,
        val takenAtMs: Long,
        val automationJson: String
    )

    private const val SNAP_PREFS = "jarvis_automation_snapshots"
    private const val SNAP_KEY = "snapshots_json"
    const val MAX_SNAPSHOTS_PER_AUTOMATION = 5

    /** Pure: append a snapshot, keeping the newest [MAX_SNAPSHOTS_PER_AUTOMATION] per automation. */
    fun applyAddSnapshot(existing: List<Snapshot>, snapshot: Snapshot): List<Snapshot> {
        val mine = existing.filter { it.automationId == snapshot.automationId }
        val others = existing.filterNot { it.automationId == snapshot.automationId }
        return others + (mine + snapshot).takeLast(MAX_SNAPSHOTS_PER_AUTOMATION)
    }

    fun listSnapshots(context: Context): List<Snapshot> {
        val raw = context.applicationContext
            .getSharedPreferences(SNAP_PREFS, Context.MODE_PRIVATE)
            .getString(SNAP_KEY, "[]") ?: "[]"
        val out = ArrayList<Snapshot>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    Snapshot(
                        o.optString("automationId"), o.optString("label"),
                        o.optLong("takenAtMs"), o.optString("automationJson")
                    )
                )
            }
        }
        return out.filter { it.automationId.isNotBlank() }
    }

    /** Snapshot BEFORE a change (edit/mode/delete/enable) so rollback can undo it. */
    fun takeSnapshot(context: Context, automation: AutomationStore.Automation, label: String) {
        val snapshot = Snapshot(
            automation.id, label, System.currentTimeMillis(), automation.toJson().toString()
        )
        val updated = applyAddSnapshot(listSnapshots(context), snapshot)
        val arr = JSONArray()
        updated.forEach {
            arr.put(JSONObject().apply {
                put("automationId", it.automationId); put("label", it.label)
                put("takenAtMs", it.takenAtMs); put("automationJson", it.automationJson)
            })
        }
        context.applicationContext.getSharedPreferences(SNAP_PREFS, Context.MODE_PRIVATE)
            .edit().putString(SNAP_KEY, arr.toString()).commit()
    }

    /** Latest snapshot for one automation, parsed back (null when none/corrupt). */
    fun latestSnapshotAutomation(context: Context, automationId: String): AutomationStore.Automation? {
        val snap = listSnapshots(context)
            .filter { it.automationId == automationId }
            .maxByOrNull { it.takenAtMs } ?: return null
        return runCatching {
            AutomationStore.Automation.fromJson(JSONObject(snap.automationJson))
        }.getOrNull()
    }

    // ---- Pending run approvals (ASK mode) ----

    data class PendingApproval(
        val id: String,
        val automationId: String,
        val automationName: String,
        val command: String,
        val askedAtMs: Long
    )

    const val APPROVE_RUN_MARKER = "__AUTOMATION_APPROVE_RUN__:"
    private const val PEND_PREFS = "jarvis_automation_pending"
    private const val PEND_KEY = "pending_json"
    const val MAX_PENDING_APPROVALS = 10

    fun listPendingApprovals(context: Context): List<PendingApproval> {
        val raw = context.applicationContext
            .getSharedPreferences(PEND_PREFS, Context.MODE_PRIVATE)
            .getString(PEND_KEY, "[]") ?: "[]"
        val out = ArrayList<PendingApproval>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(PendingApproval(
                    o.optString("id"), o.optString("automationId"),
                    o.optString("automationName"), o.optString("command"),
                    o.optLong("askedAtMs")
                ))
            }
        }
        return out.filter { it.id.isNotBlank() }
    }

    private fun savePendingApprovals(context: Context, list: List<PendingApproval>) {
        val arr = JSONArray()
        list.takeLast(MAX_PENDING_APPROVALS).forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("automationId", it.automationId)
                put("automationName", it.automationName); put("command", it.command)
                put("askedAtMs", it.askedAtMs)
            })
        }
        context.applicationContext.getSharedPreferences(PEND_PREFS, Context.MODE_PRIVATE)
            .edit().putString(PEND_KEY, arr.toString()).commit()
    }

    fun addPendingApproval(context: Context, approval: PendingApproval) {
        // One pending per automation — a newer ask replaces the older.
        val kept = listPendingApprovals(context).filterNot { it.automationId == approval.automationId }
        savePendingApprovals(context, kept + approval)
    }

    fun removePendingApproval(context: Context, id: String): PendingApproval? {
        val current = listPendingApprovals(context)
        val removed = current.firstOrNull { it.id == id } ?: return null
        savePendingApprovals(context, current.filterNot { it.id == id })
        return removed
    }
}
