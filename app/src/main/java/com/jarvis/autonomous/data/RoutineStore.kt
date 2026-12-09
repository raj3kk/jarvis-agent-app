package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/**
 * 1.42.0 (N5 routines — cat-saved-routines, upgraded in place):
 * the user-defined routine store. A routine is a NAME + a
 * TRIGGER + the user's own words (the COMMAND to run). Firing
 * replays the command through the normal planner chain
 * (JarvisAgentEngine.runRoutine -> handleUserCommand), so every
 * existing gate, the multi-step loop and skill attribution apply
 * unchanged — a routine is never a second execution path.
 *
 * Triggers (parsed from the user's words by the pure parsers
 * below — all take an explicit "now" so they unit-test):
 *  - TIME: "07:00" / "07:00 daily" / "07:00 weekdays" /
 *    "07:00 weekends" / "07:00 mon,wed,fri" / "07:00 once".
 *    A wall-clock time in the DEVICE timezone. LocalScheduler
 *    evaluates cron in UTC, so the cron expression is converted
 *    IST/device-offset -> UTC at creation (and re-derived on
 *    boot by RoutineScheduler.rearmAll, so travel updates it).
 *    `triggerRaw` is the source of truth; `cronExpr` is derived.
 *  - LOCATION: "location <lat>,<lng> [radiusM] [enter|exit]" or
 *    "location home [radiusM] [enter|exit]" ("home" = the saved
 *    address in prefs, geocoded by the engine at creation).
 *  - EVENT: "battery-low" (the only event in v1).
 *
 * Safety (creation validates STRUCTURE only — the run-time gate
 * is the real safety, and keyword guessing would false-positive
 * on reminders like "UPI payment yaad dilao"): a blank name,
 * an unparseable trigger, a blank command, or a command starting
 * with the routine-run marker are refused. A routine step that
 * needs the user (payment, OTP, captcha) ASKS at run time
 * through the normal gate — it never completes silently.
 *
 * Storage: a dedicated SharedPreferences file, JSON array
 * (same shape as LearnedRoutineStore). No migration — v1.
 */
object RoutineStore {

    /** The marker a firing carries: "__ROUTINE_RUN__:<routineId>". Never user language, never stored in a command. */
    const val ROUTINE_RUN_MARKER = "__ROUTINE_RUN__:"

    const val PREFS_NAME = "jarvis_routines"
    private const val KEY_ROUTINES = "routines_json"

    /** The only event trigger in v1. */
    const val EVENT_BATTERY_LOW = "battery-low"

    enum class TriggerKind { TIME, LOCATION, EVENT }

    data class Routine(
        val id: String,
        val name: String,
        val triggerKind: TriggerKind,
        /** The trigger in the user's words (source of truth, shown in the list). */
        val triggerRaw: String,
        /** TIME recurring: the cron expression (UTC — see the class doc). Null otherwise. */
        val cronExpr: String?,
        /** TIME once: the absolute fire time (epoch ms). Null otherwise. */
        val oneShotAtMs: Long?,
        /** LOCATION: latitude / longitude (null when trigger is "home" until resolved). */
        val latitude: Double?,
        val longitude: Double?,
        /** LOCATION: geofence radius in metres (default 200). */
        val radiusM: Int,
        /** LOCATION: true = fire on enter, false = fire on exit. */
        val transitionEnter: Boolean,
        /** EVENT: the event kind (e.g. "battery-low"). Null otherwise. */
        val eventKind: String?,
        /** The command to run (the user's own words). */
        val command: String,
        /** LocalScheduler job id for a TIME trigger (for cancel). Null otherwise. */
        val schedulerJobId: String?,
        /** Geofence request id for a LOCATION trigger (for remove). Null otherwise. */
        val geofenceRequestId: String?,
        val enabled: Boolean,
        val createdAtMs: Long,
        val lastRunMs: Long?,
        val runCount: Int
    )

    // ---- Pure trigger parsing ----

    /** A parsed TIME trigger: either a recurring cron (UTC) or a one-shot fire time. */
    data class ParsedTimeTrigger(val cronExpr: String?, val oneShotAtMs: Long?)

    private val DAY_NAMES: Map<String, Int> = mapOf(
        "sun" to 0, "sunday" to 0,
        "mon" to 1, "monday" to 1,
        "tue" to 2, "tues" to 2, "tuesday" to 2,
        "wed" to 3, "wednesday" to 3,
        "thu" to 4, "thur" to 4, "thurs" to 4, "thursday" to 4,
        "fri" to 5, "friday" to 5,
        "sat" to 6, "saturday" to 6
    )

    /**
     * Parse a TIME trigger: "HH:MM [qualifier]". The qualifier is
     * "daily" (default), "weekdays", "weekends", "once", or a
     * comma list of day names ("mon,wed,fri"). [tzOffsetMinutes]
     * is the device timezone offset at creation (e.g. +330 for
     * IST — India has no DST, so it is stable; re-derived on
     * boot). Returns null when the text is not a time trigger.
     */
    fun parseTimeTrigger(raw: String, nowMs: Long, tzOffsetMinutes: Int): ParsedTimeTrigger? {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty()) return null
        val parts = clean.split(Regex("\\s+"))
        if (parts.isEmpty()) return null
        val hm = parts[0].split(":")
        if (hm.size != 2) return null
        val hour = hm[0].toIntOrNull() ?: return null
        val minute = hm[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        val qualifier = parts.drop(1).joinToString(" ").trim()
        if (qualifier == "once") {
            return ParsedTimeTrigger(cronExpr = null, oneShotAtMs = nextWallClockMs(hour, minute, nowMs))
        }
        val dowField = when {
            qualifier.isEmpty() || qualifier == "daily" -> "*"
            qualifier == "weekdays" -> "1-5"
            qualifier == "weekends" -> "0,6"
            else -> {
                val days = qualifier.split(",").map { it.trim() }.map { DAY_NAMES[it] ?: return null }
                if (days.isEmpty()) return null
                days.distinct().sorted().joinToString(",")
            }
        }
        // Wall-clock HH:MM in the device timezone -> UTC cron.
        // UTC minute/hour = wall-clock minus the offset.
        val totalMinutes = hour * 60 + minute - tzOffsetMinutes
        val utcTotal = ((totalMinutes % (24 * 60)) + (24 * 60)) % (24 * 60)
        val utcHour = utcTotal / 60
        val utcMinute = utcTotal % 60
        // A negative offset shift can move the day backwards; the
        // cron dow field is day-based, so a shift that crosses
        // midnight needs the dow moved by one day. IST (+330) never
        // crosses backwards (07:00 -> 01:30 same day), and a
        // forward cross (+offset) moves the day FORWARD by one.
        // Compute the day shift from the un-normalised total.
        val dayShift = Math.floorDiv(totalMinutes, 24 * 60)
        val shiftedDow = shiftDowField(dowField, dayShift) ?: return null
        return ParsedTimeTrigger(
            cronExpr = "$utcMinute $utcHour * * $shiftedDow",
            oneShotAtMs = null
        )
    }

    /** Shift a cron dow field by [days] (positive = forward). "*" stays "*"; a list/range is shifted day by day. */
    internal fun shiftDowField(dowField: String, days: Int): String? {
        if (days == 0) return dowField
        if (dowField == "*") return "*"
        val shift = ((days % 7) + 7) % 7
        if (shift == 0) return dowField
        fun shiftDay(d: Int): Int = ((d + shift) % 7 + 7) % 7
        // Expand ranges/lists into a day set, shift, re-emit as a list.
        val out = sortedSetOf<Int>()
        for (part in dowField.split(",")) {
            if (part.contains("-")) {
                val (lo, hi) = part.split("-").map { it.toIntOrNull() ?: return null }
                if (lo !in 0..7 || hi !in 0..7 || lo > hi) return null
                for (d in lo..hi) out.add(shiftDay(if (d == 7) 0 else d))
            } else {
                val d = part.toIntOrNull() ?: return null
                if (d !in 0..7) return null
                out.add(shiftDay(if (d == 7) 0 else d))
            }
        }
        return out.joinToString(",")
    }

    /** The next occurrence of a wall-clock HH:MM in the device timezone, as epoch ms (today when still ahead, else tomorrow). */
    fun nextWallClockMs(hour: Int, minute: Int, nowMs: Long): Long {
        val tz = TimeZone.getDefault()
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // Calendar is already in the device timezone, so the wall
        // clock is direct — no offset conversion needed (unlike
        // the cron path, which LocalScheduler evaluates in UTC).
        if (cal.timeInMillis <= nowMs) cal.add(Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis
    }

    /** A parsed LOCATION trigger. lat/lng are null when the place is "home" (resolved by the engine at creation). */
    data class ParsedLocationTrigger(
        val latitude: Double?,
        val longitude: Double?,
        val radiusM: Int,
        val enter: Boolean,
        val isHome: Boolean
    )

    /**
     * Parse a LOCATION trigger: "location <lat>,<lng> [radiusM]
     * [enter|exit]" or "location home [radiusM] [enter|exit]".
     * Radius defaults to 200 m (clamped 50–10,000 m); the
     * transition defaults to enter. Returns null when the text
     * is not a location trigger.
     */
    fun parseLocationTrigger(raw: String): ParsedLocationTrigger? {
        val clean = raw.trim().lowercase()
        if (!clean.startsWith("location")) return null
        val rest = clean.removePrefix("location").trim()
        if (rest.isEmpty()) return null
        val tokens = rest.split(Regex("\\s+"))
        var lat: Double? = null
        var lng: Double? = null
        var isHome = false
        var radiusM = 200
        var enter = true
        var idx = 0
        val first = tokens[0]
        if (first == "home") {
            isHome = true
            idx = 1
        } else {
            val coords = first.split(",")
            if (coords.size != 2) return null
            lat = coords[0].toDoubleOrNull() ?: return null
            lng = coords[1].toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
            idx = 1
        }
        for (t in tokens.drop(idx)) {
            when {
                t == "enter" -> enter = true
                t == "exit" -> enter = false
                t.toIntOrNull() != null -> radiusM = t.toInt().coerceIn(50, 10_000)
                else -> return null
            }
        }
        return ParsedLocationTrigger(lat, lng, radiusM, enter, isHome)
    }

    /** Parse an EVENT trigger: "battery-low" (also "battery low" / "low battery"). Null when it is not an event trigger. */
    fun parseEventTrigger(raw: String): String? {
        val clean = raw.trim().lowercase().replace(Regex("\\s+"), "-")
        return when (clean) {
            EVENT_BATTERY_LOW, "low-battery" -> EVENT_BATTERY_LOW
            else -> null
        }
    }

    /** A parsed trigger of any kind (exactly one of the three is set). */
    data class ParsedTrigger(
        val kind: TriggerKind,
        val time: ParsedTimeTrigger?,
        val location: ParsedLocationTrigger?,
        val eventKind: String?
    )

    /** Try TIME, then LOCATION, then EVENT. Null when the text is none of the three. */
    fun parseTrigger(raw: String, nowMs: Long, tzOffsetMinutes: Int): ParsedTrigger? {
        parseTimeTrigger(raw, nowMs, tzOffsetMinutes)?.let {
            return ParsedTrigger(TriggerKind.TIME, it, null, null)
        }
        parseLocationTrigger(raw)?.let {
            return ParsedTrigger(TriggerKind.LOCATION, null, it, null)
        }
        parseEventTrigger(raw)?.let {
            return ParsedTrigger(TriggerKind.EVENT, null, null, it)
        }
        return null
    }

    // ---- Creation validation (structure only — see the class doc) ----

    /**
     * Validate a routine creation. Returns the error line, or null
     * when the routine can be created. Checks: non-blank name
     * (≤ 80 chars), a parseable trigger, a non-blank command
     * (≤ 500 chars), and no routine-run marker in the command
     * (a routine must never trigger itself).
     */
    fun validateCreate(name: String, triggerRaw: String, command: String, nowMs: Long, tzOffsetMinutes: Int): String? {
        if (name.isBlank()) return "Routine ka naam khaali hai — naam do, jaise 'Subah 7 baje'."
        if (name.trim().length > 80) return "Routine ka naam bahut lamba hai (80 akshar se kam rakho)."
        if (parseTrigger(triggerRaw, nowMs, tzOffsetMinutes) == null) {
            return "Trigger samajh nahi aaya — time ('07:00 daily'), location ('location 25.6,85.1 200 enter'), ya event ('battery-low') me se ek do."
        }
        if (command.isBlank()) return "Routine me kya karna hai, wo khaali hai — command do, jaise 'weather batao aur headlines padho'."
        if (command.trim().length > 500) return "Routine ka command bahut lamba hai (500 akshar se kam rakho)."
        if (command.contains(ROUTINE_RUN_MARKER)) return "Routine ka command routine-run marker se shuru nahi ho sakta."
        return null
    }

    /** The device timezone offset in minutes right now (e.g. +330 for IST). */
    fun deviceTzOffsetMinutes(nowMs: Long): Int =
        TimeZone.getDefault().getOffset(nowMs) / 60_000

    /** The new routine id for a creation (stable, human-readable in logs — never a secret). */
    fun newId(): String = "routine-" + java.util.UUID.randomUUID().toString().take(8)

    /** The LocalScheduler job label for a routine (shown in the "mere kaam" view). */
    fun schedulerLabel(routine: Routine): String = "Routine: ${routine.name}"

    /** The Geofence request id for a routine (stable per routine, so re-arm replaces instead of duplicating). */
    fun geofenceRequestId(routineId: String): String = "routine-geofence-$routineId"

    // ---- Persistence (own SharedPreferences file, JSON array) ----

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): List<Routine> {
        val raw = prefs(context).getString(KEY_ROUTINES, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Routine>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            runCatching {
                out.add(
                    Routine(
                        id = obj.optString("id", ""),
                        name = obj.optString("name", ""),
                        triggerKind = TriggerKind.valueOf(obj.optString("triggerKind", "TIME")),
                        triggerRaw = obj.optString("triggerRaw", ""),
                        cronExpr = obj.optString("cronExpr", "").takeIf { it.isNotEmpty() },
                        oneShotAtMs = obj.optLong("oneShotAtMs", -1L).takeIf { it >= 0L },
                        latitude = obj.optDouble("latitude", Double.NaN).takeIf { !it.isNaN() },
                        longitude = obj.optDouble("longitude", Double.NaN).takeIf { !it.isNaN() },
                        radiusM = obj.optInt("radiusM", 200),
                        transitionEnter = obj.optBoolean("transitionEnter", true),
                        eventKind = obj.optString("eventKind", "").takeIf { it.isNotEmpty() },
                        command = obj.optString("command", ""),
                        schedulerJobId = obj.optString("schedulerJobId", "").takeIf { it.isNotEmpty() },
                        geofenceRequestId = obj.optString("geofenceRequestId", "").takeIf { it.isNotEmpty() },
                        enabled = obj.optBoolean("enabled", true),
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        lastRunMs = obj.optLong("lastRunMs", -1L).takeIf { it >= 0L },
                        runCount = obj.optInt("runCount", 0)
                    )
                )
            }
        }
        return out.filter { it.id.isNotBlank() && it.name.isNotBlank() }
    }

    fun save(context: Context, routines: List<Routine>) {
        val arr = JSONArray()
        for (r in routines) {
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("triggerKind", r.triggerKind.name)
                    put("triggerRaw", r.triggerRaw)
                    put("cronExpr", r.cronExpr ?: "")
                    put("oneShotAtMs", r.oneShotAtMs ?: -1L)
                    put("latitude", r.latitude ?: Double.NaN)
                    put("longitude", r.longitude ?: Double.NaN)
                    put("radiusM", r.radiusM)
                    put("transitionEnter", r.transitionEnter)
                    put("eventKind", r.eventKind ?: "")
                    put("command", r.command)
                    put("schedulerJobId", r.schedulerJobId ?: "")
                    put("geofenceRequestId", r.geofenceRequestId ?: "")
                    put("enabled", r.enabled)
                    put("createdAtMs", r.createdAtMs)
                    put("lastRunMs", r.lastRunMs ?: -1L)
                    put("runCount", r.runCount)
                }
            )
        }
        prefs(context).edit().putString(KEY_ROUTINES, arr.toString()).apply()
    }

    /** Record a firing (last run + count). */
    fun markRun(context: Context, routineId: String, nowMs: Long) {
        val routines = load(context).map {
            if (it.id == routineId) it.copy(lastRunMs = nowMs, runCount = it.runCount + 1) else it
        }
        save(context, routines)
    }

    /** The one-line list entry for a routine ("Subah 7 baje — 07:00 daily — weather batao..."). */
    fun listLine(routine: Routine): String {
        val trigger = routine.triggerRaw.trim()
        val state = if (routine.enabled) "" else " (band)"
        val runs = if (routine.runCount > 0) " — ${routine.runCount} baar chali" else ""
        return "${routine.name} — $trigger — ${routine.command.take(60)}$state$runs"
    }
}
