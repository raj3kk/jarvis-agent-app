package com.jarvis.autonomous.health

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-health-connect` executor) — pure
 * health-read policy: period → time range, sleep/workout/steps
 * shaping, and the Hinglish lines the agent speaks. No Android, no
 * Health Connect client here — [HealthConnectReader] (CI-gated)
 * maps the real records onto [HealthReadData]; this file only
 * shapes and formats. Runs on the JVM harness and in CI.
 *
 * The catalog manifest's args are the contract: metric
 * sleep|steps|workout|summary, period today|yesterday|week. Sleep
 * "today" means the session that ENDED today (last night's sleep
 * started yesterday evening — a [today, now] window would miss
 * it), so sleep reads query one extra day back and filter by
 * end time; steps/workouts use the period window exactly.
 */
object HealthReadPolicy {

    val METRICS = setOf("sleep", "steps", "workout", "summary")
    val PERIODS = setOf("today", "yesterday", "week")

    data class DayRange(val startMs: Long, val endMs: Long)

    data class SleepInfo(
        val startMs: Long,
        val endMs: Long,
        /** Awake/out-of-bed time inside the session, ms (0 when unknown). */
        val awakeMs: Long,
        val title: String
    )

    data class WorkoutInfo(
        val type: Int,
        val startMs: Long,
        val endMs: Long,
        val title: String
    )

    data class HealthReadData(
        val sleeps: List<SleepInfo>,
        val stepsTotal: Long,
        /** (day-start ms, steps) for the week summary, oldest first. */
        val daySteps: List<Pair<Long, Long>>,
        val workouts: List<WorkoutInfo>
    )

    // Health Connect exercise-type constants (verified by javap
    // against connect-client 1.1.0). Unknown types fall back to
    // "workout" — never a guessed name.
    const val EXERCISE_TYPE_RUNNING = 56
    const val EXERCISE_TYPE_WALKING = 79
    const val EXERCISE_TYPE_YOGA = 83
    const val EXERCISE_TYPE_CRICKET = 14
    const val EXERCISE_TYPE_BADMINTON = 2
    const val EXERCISE_TYPE_TENNIS = 76
    const val EXERCISE_TYPE_SWIMMING_POOL = 74
    const val EXERCISE_TYPE_SWIMMING_OPEN_WATER = 73
    const val EXERCISE_TYPE_CYCLING = 8
    const val EXERCISE_TYPE_STRENGTH_TRAINING = 70
    const val EXERCISE_TYPE_WEIGHTLIFTING = 81
    const val EXERCISE_TYPE_HIKING = 37
    const val EXERCISE_TYPE_DANCING = 16

    fun exerciseTypeName(type: Int): String = when (type) {
        EXERCISE_TYPE_RUNNING -> "running"
        EXERCISE_TYPE_WALKING -> "walking"
        EXERCISE_TYPE_YOGA -> "yoga"
        EXERCISE_TYPE_CRICKET -> "cricket"
        EXERCISE_TYPE_BADMINTON -> "badminton"
        EXERCISE_TYPE_TENNIS -> "tennis"
        EXERCISE_TYPE_SWIMMING_POOL, EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "swimming"
        EXERCISE_TYPE_CYCLING -> "cycling"
        EXERCISE_TYPE_STRENGTH_TRAINING, EXERCISE_TYPE_WEIGHTLIFTING -> "strength training"
        EXERCISE_TYPE_HIKING -> "hiking"
        EXERCISE_TYPE_DANCING -> "dancing"
        else -> "workout"
    }

    /**
     * [startMs, endMs) for a period, in [zone]. "today" ends at
     * now; "yesterday" is the full previous day; "week" is the
     * last 7 days ending now (today + previous 6 days).
     */
    fun periodRange(period: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): DayRange {
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMs), zone)
        return when (period) {
            "yesterday" -> {
                val y = today.minusDays(1)
                DayRange(
                    y.atStartOfDay(zone).toInstant().toEpochMilli(),
                    today.atStartOfDay(zone).toInstant().toEpochMilli()
                )
            }
            "week" -> DayRange(
                today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli(),
                nowMs
            )
            else -> DayRange(
                today.atStartOfDay(zone).toInstant().toEpochMilli(),
                nowMs
            )
        }
    }

    /** Sleep query window: one extra day back, so a session that
     *  started last evening is not missed. */
    fun sleepQueryRange(period: String, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): DayRange {
        val r = periodRange(period, nowMs, zone)
        return DayRange(r.startMs - 24L * 60 * 60 * 1000, r.endMs)
    }

    /** Sleep sessions whose END falls inside the period (a session
     *  that started last evening and ended this morning counts for
     *  "today"). Latest first. */
    fun sleepSessionsForPeriod(
        sessions: List<SleepInfo>,
        period: String,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<SleepInfo> {
        val r = periodRange(period, nowMs, zone)
        return sessions.filter { it.endMs in r.startMs..r.endMs }
            .sortedByDescending { it.endMs }
    }

    /** Asleep time = session length minus awake/out-of-bed stages. */
    fun sleepDurationMs(session: SleepInfo): Long =
        (session.endMs - session.startMs - session.awakeMs).coerceAtLeast(0L)

    fun formatDurationMs(ms: Long): String {
        val totalMin = ms / 60_000
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "$h ghante $m minute"
            h > 0 -> "$h ghante"
            else -> "$m minute"
        }
    }

    fun formatClock(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val t = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime()
        val hour12 = when (val h = t.hour % 12) {
            0 -> 12
            else -> h
        }
        val ampm = if (t.hour < 12) "am" else "pm"
        return "%d:%02d %s".format(hour12, t.minute, ampm)
    }

    fun formatDayLabel(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
            .format(Instant.ofEpochMilli(ms).atZone(zone))

    /** "kal raat 6 ghante 20 minute neend, 11:40 pm se 6:00 am" —
     *  the manifest's own example shape. */
    fun formatSleepLine(session: SleepInfo, period: String, zone: ZoneId = ZoneId.systemDefault()): String {
        val whenWord = when (period) {
            "yesterday" -> "parso raat"
            "week" -> formatDayLabel(session.startMs, zone) + " raat"
            else -> "kal raat"
        }
        return "$whenWord ${formatDurationMs(sleepDurationMs(session))} neend, " +
            "${formatClock(session.startMs, zone)} se ${formatClock(session.endMs, zone)}"
    }

    fun formatStepsLine(steps: Long, period: String): String {
        val whenWord = when (period) {
            "yesterday" -> "kal"
            "week" -> "is hafte"
            else -> "aaj"
        }
        return "$whenWord $steps steps"
    }

    fun formatWorkoutLine(w: WorkoutInfo, zone: ZoneId = ZoneId.systemDefault()): String {
        val name = w.title.ifBlank { exerciseTypeName(w.type) }
        return "${formatDayLabel(w.startMs, zone)}: $name, " +
            "${formatDurationMs(w.endMs - w.startMs)}, " +
            "${formatClock(w.startMs, zone)} se ${formatClock(w.endMs, zone)}"
    }

    /** Weekly summary: one line per day with steps, then the best
     *  and worst day. Empty when there is nothing at all. */
    fun formatWeekSummary(data: HealthReadData, zone: ZoneId = ZoneId.systemDefault()): String {
        val lines = ArrayList<String>()
        if (data.daySteps.isNotEmpty()) {
            lines.add("Steps:")
            data.daySteps.forEach { (dayMs, steps) ->
                lines.add("${formatDayLabel(dayMs, zone)}: $steps steps")
            }
            val best = data.daySteps.maxByOrNull { it.second }
            val worst = data.daySteps.minByOrNull { it.second }
            if (best != null && worst != null && best != worst) {
                lines.add(
                    "Sabse zyada ${formatDayLabel(best.first, zone)} " +
                        "(${best.second} steps), sabse kam " +
                        "${formatDayLabel(worst.first, zone)} (${worst.second} steps)."
                )
            }
        }
        if (data.sleeps.isNotEmpty()) {
            lines.add("Neend:")
            data.sleeps.sortedBy { it.startMs }.forEach { s ->
                lines.add(formatSleepLine(s, "week", zone))
            }
        }
        if (data.workouts.isNotEmpty()) {
            lines.add("Workout:")
            data.workouts.sortedBy { it.startMs }.forEach { w ->
                lines.add(formatWorkoutLine(w, zone))
            }
        }
        return lines.joinToString("\n")
    }

    /** The one spoken/chat line for a metric × period read. Empty
     *  string when the data has nothing for the request — the
     *  caller turns that into "data nahi mila", never a guess.
     *  The zone is explicit (default: the device zone) — the
     *  harness JVM runs UTC, and a leaked default would shift
     *  every clock by 5:30. */
    fun formatRead(
        metric: String,
        period: String,
        data: HealthReadData,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): String {
        return when (metric) {
            "sleep" -> {
                val sessions = sleepSessionsForPeriod(data.sleeps, period, nowMs, zone)
                if (sessions.isEmpty()) "" else if (period == "week") {
                    sessions.sortedBy { it.startMs }
                        .joinToString("\n") { formatSleepLine(it, period, zone) }
                } else {
                    formatSleepLine(sessions.first(), period, zone)
                }
            }
            "steps" -> formatStepsLine(data.stepsTotal, period)
            "workout" -> {
                val range = periodRange(period, nowMs, zone)
                val list = data.workouts
                    .filter { it.startMs in range.startMs..range.endMs }
                    .sortedBy { it.startMs }
                if (list.isEmpty()) "" else list.joinToString("\n") { formatWorkoutLine(it, zone) }
            }
            else -> formatWeekSummary(data, zone) // "summary" (and any unknown → summary, never a crash)
        }
    }
}
