package com.jarvis.autonomous.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.service.JarvisForegroundService
import java.util.Calendar
import java.util.TimeZone
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * G13/A1 (1.30.0) — local scheduling with AlarmManager.
 *
 * CONTRACT (parent-owned, do not reshape): this object exposes
 * exactly createOneShot / createCron / listScheduled /
 * cancelScheduled (see below). The SCHEDULE_* tool kinds call
 * this API; the executor never touches AlarmManager directly.
 *
 * The hub dispatches scheduled jobs over the WS (CRON_COMMAND) and
 * FCM (due-job notice), but a "kal subah 8 baje ye karna" job must
 * also fire when the hub is unreachable. This is the phone-side
 * catch-up + exact-time executor.
 *
 * Two firing paths, one claim (double-fire guard):
 * 1. Exact alarm — [AlarmManager.setExactAndAllowWhileIdle] delivers
 *    to [AlarmReceiver], which claims the job and starts the FGS
 *    with ACTION_TEXT_COMMAND. Exact alarms need the
 *    SCHEDULE_EXACT_ALARM manifest permission (API 31+, declared
 *    1.30.1) AND the user's grant in Settings → Alarms &
 *    reminders — until both hold, [canScheduleExactAlarms]
 *    is false and the alarm is set inexact
 *    ([AlarmManager.setAndAllowWhileIdle]) instead. Nothing throws
 *    either way — a [SecurityException] from the exact call falls
 *    back to inexact, and the job stays persisted so path 2 still
 *    fires it.
 * 2. Due-job check — [checkDueJobs] is the entry point the engine /
 *    backstop calls (the backstop tick calls it when the network is
 *    up). It claims every due job and returns it for execution.
 *    A cron job is re-scheduled to its next occurrence at claim
 *    time (before execution), so a kill mid-execution never loses
 *    the next occurrence.
 *
 * Claim = at-most-once: a job flips enabled SCHEDULED -> FIRED
 * (one-shot) and its fire key (`jobId@minute`) is recorded in one
 * persisted write. Whichever path claims first wins; the other sees
 * a seen key / disabled job and does nothing. That covers
 * local-vs-local (alarm racing the backstop tick). Hub-vs-local
 * needs the same job id on both sides: when a job is scheduled in
 * both places, the side that fires it must tell the other —
 * [recordExternalFired] is the local half (the engine calls it when
 * it runs a hub CRON_COMMAND for an id that also has a local twin;
 * it marks the twin FIRED so the alarm / due-check skips it).
 * Without that call a hub-fired job with a local twin would still
 * fire locally — the scheduler cannot see hub firings on its own,
 * and this doc does not pretend otherwise.
 * The cost is at-most-once, not at-least-once: if the FGS start is
 * denied after the claim, the job is lost (diagnostic
 * LOCAL_JOB_START_FAILED names the id so the user can re-say it).
 * That is deliberate — a duplicate email / double submit is worse
 * than a missed run the user can see.
 *
 * Storage: own SharedPreferences file ("jarvis_local_scheduler"),
 * JSON array of jobs + JSON object of fired keys (firedAtMs).
 * commit(), not apply() — a claimed job must be on disk before the
 * FGS start, or a kill between claim and start double-fires it.
 * Fired keys prune after 48 h; fired one-shots prune from the list
 * after 7 days (a reschedule of the same id + minute clears its key
 * first, so a legitimately re-scheduled job is never blocked by its
 * own old key).
 *
 * Manifest (1.30.1, landed): the AlarmReceiver declaration
 * (`com.jarvis.autonomous.data.LocalScheduler$AlarmReceiver`, so an
 * alarm can wake a dead app) + the SCHEDULE_EXACT_ALARM permission
 * (so the alarm is exact) + the BOOT_COMPLETED re-arm
 * ([rearmAlarms], called from BootCompletedReceiver — Android
 * clears all alarms on reboot). Without the receiver the alarm
 * cannot fire while the app is dead, but the backstop due-check
 * still fires the job within ~15 min of the app being alive — the
 * scheduler degrades, it never silently drops.
 */
object LocalScheduler {

    /**
     * One scheduled job, as the "mere kaam" chat view shows it.
     * [cronExpr] is null for a one-shot, non-null for a recurring
     * job (its [triggerAtMs] is always the NEXT occurrence).
     * [enabled] false = fired (one-shot, done) or disabled — the
     * job will not fire again.
     */
    data class ScheduledJob(
        val id: String,
        val command: String,
        val label: String,
        val triggerAtMs: Long,
        val cronExpr: String?,
        val enabled: Boolean
    )

    sealed interface ScheduleResult {
        data class Ok(val job: ScheduledJob) : ScheduleResult
        data class Err(val message: String) : ScheduleResult
    }

    // Internal stored record: the contract fields plus the claim
    // state (status / firedAtMs / createdAtMs) that listScheduled
    // deliberately does not expose.
    private enum class StoredStatus { SCHEDULED, FIRED }

    private data class StoredJob(
        val id: String,
        val command: String,
        val label: String,
        val triggerAtMs: Long,
        val cronExpr: String?,
        val status: StoredStatus,
        val createdAtMs: Long,
        val firedAtMs: Long? = null
    ) {
        fun toScheduled(): ScheduledJob = ScheduledJob(
            id = id,
            command = command,
            label = label,
            triggerAtMs = triggerAtMs,
            cronExpr = cronExpr,
            enabled = status == StoredStatus.SCHEDULED
        )
    }

    // ---- Contract API ----

    /**
     * Schedule a one-shot job: one alarm at [triggerAtMs] that
     * fires [command]. A past trigger time is accepted — it fires
     * on the next due-check instead of being rejected (a "5 min
     * pehle" job that errors out is worse than one that runs late).
     * [label] is the display name ("mere kaam" view); blank falls
     * back to the first 60 chars of the command.
     */
    fun createOneShot(
        context: Context,
        command: String,
        triggerAtMs: Long,
        label: String
    ): ScheduleResult {
        if (command.isBlank()) return ScheduleResult.Err("command khaali hai")
        if (triggerAtMs <= 0L) return ScheduleResult.Err("trigger time galat hai")
        val job = StoredJob(
            id = "local-" + UUID.randomUUID().toString(),
            command = command,
            label = label.ifBlank { command.take(60) },
            triggerAtMs = triggerAtMs,
            cronExpr = null,
            status = StoredStatus.SCHEDULED,
            createdAtMs = System.currentTimeMillis()
        )
        val jobs = loadJobs(context).toMutableList()
        jobs.add(job)
        saveJobs(context, jobs)
        setAlarm(context, job)
        return ScheduleResult.Ok(job.toScheduled())
    }

    /**
     * Schedule a recurring job from a 5-field cron expression
     * ("minute hour dom month dow", same shape as the hub cron —
     * see [nextCronRun]). The first occurrence is the next run
     * after now; each firing re-schedules the next occurrence.
     * Returns Err when the expression never matches (or is
     * malformed) — no job is stored then.
     */
    fun createCron(
        context: Context,
        command: String,
        cronExpr: String,
        label: String
    ): ScheduleResult {
        if (command.isBlank()) return ScheduleResult.Err("command khaali hai")
        val expr = cronExpr.trim()
        val next = nextCronRun(expr, System.currentTimeMillis())
            ?: return ScheduleResult.Err("cron samajh nahi aaya: $expr")
        val job = StoredJob(
            id = "local-" + UUID.randomUUID().toString(),
            command = command,
            label = label.ifBlank { command.take(60) },
            triggerAtMs = next,
            cronExpr = expr,
            status = StoredStatus.SCHEDULED,
            createdAtMs = System.currentTimeMillis()
        )
        val jobs = loadJobs(context).toMutableList()
        jobs.add(job)
        saveJobs(context, jobs)
        setAlarm(context, job)
        return ScheduleResult.Ok(job.toScheduled())
    }

    /**
     * "Mere kaam" view input: every stored job (both kinds),
     * oldest trigger first. Fired one-shots stay listed as
     * enabled=false (done) for 7 days, then prune. Cancelled jobs
     * are removed by [cancelScheduled] and do not appear.
     */
    fun listScheduled(context: Context): List<ScheduledJob> {
        pruneFiredOneShots(context)
        return loadJobs(context)
            .sortedBy { it.triggerAtMs }
            .map { it.toScheduled() }
    }

    /**
     * Remove one job (and its alarm). False when unknown. A fired
     * cron occurrence cannot be "cancelled" back — cancelling
     * removes the whole recurring job.
     */
    fun cancelScheduled(context: Context, jobId: String): Boolean {
        val jobs = loadJobs(context)
        val existing = jobs.firstOrNull { it.id == jobId.trim() } ?: return false
        if (existing.status == StoredStatus.SCHEDULED) cancelAlarm(context, existing)
        saveJobs(context, jobs.filterNot { it.id == existing.id })
        return true
    }

    // ---- Due-job check + claim (engine / backstop entry points) ----

    /**
     * Due-job check entry point (engine / backstop): claim every
     * due SCHEDULED job and return the claimed jobs for execution.
     * A cron job is re-scheduled to its next occurrence at claim
     * time; a one-shot flips to FIRED. A second call returns
     * nothing for the same jobs — the claim is the double-fire
     * guard. The caller runs each returned command (normally via
     * the FGS ACTION_TEXT_COMMAND path) and must NOT re-claim.
     */
    fun checkDueJobs(
        context: Context,
        nowMs: Long = System.currentTimeMillis()
    ): List<ScheduledJob> {
        val jobs = loadJobs(context)
        val due = dueJobs(jobs.map { it.toScheduled() }, nowMs)
        if (due.isEmpty()) return emptyList()
        val claimed = ArrayList<ScheduledJob>()
        val firedKeys = loadFiredKeys(context).toMutableMap()
        val updated = jobs.toMutableList()
        for (contract in due) {
            val job = jobs.firstOrNull { it.id == contract.id } ?: continue
            val key = fireKeyFor(job.id, job.triggerAtMs)
            if (firedKeys.containsKey(key)) continue
            firedKeys[key] = nowMs
            val fired = claimStored(context, updated, job, nowMs)
            claimed.add(fired.toScheduled())
        }
        if (claimed.isNotEmpty()) {
            saveJobs(context, updated)
            saveFiredKeys(context, pruneFiredKeys(firedKeys, nowMs))
        }
        return claimed
    }

    /**
     * Claim ONE job by id (AlarmReceiver path): true only when the
     * job was SCHEDULED and its fire key was unseen — i.e. this
     * caller is the one firing it. False when already fired,
     * cancelled, or unknown (double delivery / stale alarm).
     * A claimed cron job is re-scheduled to its next occurrence.
     */
    fun markFired(
        context: Context,
        jobId: String,
        triggerAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val jobs = loadJobs(context)
        val job = jobs.firstOrNull { it.id == jobId.trim() } ?: return false
        if (job.status != StoredStatus.SCHEDULED) return false
        val key = fireKeyFor(job.id, job.triggerAtMs)
        val firedKeys = loadFiredKeys(context).toMutableMap()
        if (firedKeys.containsKey(key)) return false
        firedKeys[key] = nowMs
        val updated = jobs.toMutableList()
        claimStored(context, updated, job, nowMs)
        saveJobs(context, updated)
        saveFiredKeys(context, pruneFiredKeys(firedKeys, nowMs))
        return true
    }

    /** True when this exact firing was already claimed. */
    fun hasFired(context: Context, jobId: String, triggerAtMs: Long): Boolean =
        loadFiredKeys(context).containsKey(fireKeyFor(jobId.trim(), triggerAtMs))

    /**
     * Hub-vs-local double-fire guard (other half): the engine
     * calls this when it runs a hub CRON_COMMAND whose job id also
     * has a local twin scheduled here. The twin is marked FIRED
     * and its fire key recorded, so the alarm / due-check skips it.
     * Returns true when a local twin was actually suppressed.
     * No-op (false) when no local job with this id exists.
     */
    fun recordExternalFired(
        context: Context,
        jobId: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val id = jobId.trim()
        if (id.isBlank()) return false
        val jobs = loadJobs(context)
        val twin = jobs.firstOrNull { it.id == id } ?: return false
        if (twin.status != StoredStatus.SCHEDULED) return false
        val firedKeys = loadFiredKeys(context).toMutableMap()
        firedKeys[fireKeyFor(twin.id, twin.triggerAtMs)] = nowMs
        val updated = jobs.toMutableList()
        updated.removeAll { it.id == twin.id }
        updated.add(twin.copy(status = StoredStatus.FIRED, firedAtMs = nowMs))
        saveJobs(context, updated)
        saveFiredKeys(context, pruneFiredKeys(firedKeys, nowMs))
        return true
    }

    // ---- Claim internals ----

    /**
     * Claim one stored job inside [updated] (in place): a one-shot
     * flips to FIRED; a cron job stays SCHEDULED but advances to
     * its next occurrence (and its alarm is re-set). Returns the
     * stored job as it now stands.
     */
    private fun claimStored(
        context: Context,
        updated: MutableList<StoredJob>,
        job: StoredJob,
        nowMs: Long
    ): StoredJob {
        val cronExpr = job.cronExpr
        val claimed: StoredJob
        if (cronExpr != null) {
            val next = nextCronRun(cronExpr, job.triggerAtMs)
            claimed = if (next != null) {
                job.copy(triggerAtMs = next)
            } else {
                // Cron never matches again — disable, do not loop.
                job.copy(status = StoredStatus.FIRED, firedAtMs = nowMs)
            }
        } else {
            claimed = job.copy(status = StoredStatus.FIRED, firedAtMs = nowMs)
        }
        updated.removeAll { it.id == job.id }
        updated.add(claimed)
        if (claimed.status == StoredStatus.SCHEDULED) setAlarm(context, claimed)
        return claimed
    }

    // ---- Alarms ----

    /**
     * True only when the app may use exact alarms (API 31+:
     * SCHEDULE_EXACT_ALARM granted). False without the manifest
     * permission — the scheduler then uses inexact alarms and the
     * backstop due-check as catch-up.
     */
    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = alarmManager(context) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        } else {
            true
        }
    }

    /**
     * Set the alarm for [job]. Exact when allowed, inexact
     * otherwise; a SecurityException from the exact call falls back
     * to inexact. Returns false only when no alarm could be set at
     * all (no AlarmManager, or the receiver is not registered) —
     * the job stays persisted and the backstop due-check still
     * fires it, so a false here is a degraded alarm, never a lost
     * job.
     */
    fun setAlarm(context: Context, job: ScheduledJob): Boolean {
        val am = alarmManager(context) ?: return false
        val pi = alarmPendingIntent(context, job) ?: return false
        return runCatching {
            if (canScheduleExactAlarms(context)) {
                runCatching {
                    am.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, job.triggerAtMs, pi
                    )
                }.getOrElse {
                    // Exact refused at call time (permission revoked
                    // after the check) — inexact is still a wake-up.
                    am.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP, job.triggerAtMs, pi
                    )
                }
            } else {
                am.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, job.triggerAtMs, pi
                )
            }
            true
        }.getOrDefault(false)
    }

    private fun setAlarm(context: Context, job: StoredJob): Boolean =
        setAlarm(context, job.toScheduled())

    private fun cancelAlarm(context: Context, job: StoredJob) {
        val am = alarmManager(context) ?: return
        val pi = alarmPendingIntent(context, job.toScheduled()) ?: return
        runCatching { am.cancel(pi) }
        runCatching { pi.cancel() }
    }

    /**
     * BOOT_COMPLETED re-arm (1.30.1): Android clears all alarms on
     * reboot, so re-set the alarm for every still-scheduled job
     * from the persisted list. Returns how many alarms were
     * re-set. Overdue jobs are re-armed too — their alarm fires at
     * once, and the claim guard keeps it at-most-once with the
     * backstop due-check. Never throws. Alarms survive an APK
     * update, so MY_PACKAGE_REPLACED needs no re-arm.
     */
    fun rearmAlarms(context: Context): Int {
        val jobs = loadJobs(context).filter { it.status == StoredStatus.SCHEDULED }
        var rearmed = 0
        for (job in jobs) {
            if (setAlarm(context, job)) rearmed++
        }
        return rearmed
    }

    private fun alarmManager(context: Context): AlarmManager? =
        context.applicationContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    private fun alarmPendingIntent(context: Context, job: ScheduledJob): PendingIntent? {
        val intent = Intent(context.applicationContext, AlarmReceiver::class.java).apply {
            action = ACTION_LOCAL_JOB_DUE
            putExtra(EXTRA_JOB_ID, job.id)
            putExtra(EXTRA_TRIGGER_AT_MS, job.triggerAtMs)
        }
        return runCatching {
            PendingIntent.getBroadcast(
                context.applicationContext,
                job.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }.getOrNull()
    }

    // ---- Pure helpers (unit-tested on the plain JVM) ----

    /**
     * Pure: the idempotency key for one firing. Minute-bucketed
     * (same shape as the hub cron's minute key) so a retry of the
     * same job in the same minute is one firing, while the same
     * job id at a different minute is a different firing.
     */
    fun fireKeyFor(jobId: String, triggerAtMs: Long): String =
        "$jobId@${triggerAtMs / 60_000}"

    /** Pure: true when an enabled job's time has come. */
    fun isDue(job: ScheduledJob, nowMs: Long): Boolean =
        job.enabled && job.triggerAtMs <= nowMs

    /** Pure: the due subset of [jobs] at [nowMs], oldest first. */
    fun dueJobs(jobs: List<ScheduledJob>, nowMs: Long): List<ScheduledJob> =
        jobs.filter { isDue(it, nowMs) }.sortedBy { it.triggerAtMs }

    /** Pure: the jobs whose alarm needs re-setting after a reboot
     * (still scheduled — a fired one-shot or cancelled job needs
     * no alarm). */
    fun jobsNeedingRearm(jobs: List<ScheduledJob>): List<ScheduledJob> =
        jobs.filter { it.enabled }

    /**
     * Pure: the honest line shown when a job is scheduled but
     * exact alarms are not granted (1.30.1). Empty when exact
     * alarms are available — the caller appends the line only when
     * non-empty. The grant is a user tap in Settings (Alarms &
     * reminders); the Shizuku one-tap deliberately does NOT grant
     * it (P-11, spec PROOF — phone proof owed).
     */
    fun exactAlarmGuidance(canScheduleExact: Boolean): String =
        if (canScheduleExact) "" else
            "Exact alarm ki permission nahi hai — Settings → Alarms & reminders me Jarvis ko allow karo, warna alarm thoda late ho sakta hai."

    /** Pure: drop fired keys older than the retention window. */
    fun pruneFiredKeys(keys: Map<String, Long>, nowMs: Long): Map<String, Long> =
        keys.filterValues { nowMs - it < FIRED_KEY_RETENTION_MS }

    /**
     * Pure: next run of a 5-field cron expression ("minute hour dom
     * month dow") strictly AFTER [fromMs], in UTC (same canonical
     * zone as the hub cron — hub/src/cron.ts nextCronRun). Supports
     * `*`, lists (1,2), ranges (1-5), steps (`*\/15`, `0-30/10`).
     * Day rule (standard cron): dom/dow both `*` -> any day; one
     * `*` -> the other decides; both specified -> OR. Dow 7 = Sunday.
     * Returns null when nothing matches within 366 days (malformed
     * or impossible expression) — callers treat that as Err.
     */
    fun nextCronRun(cronExpr: String, fromMs: Long): Long? {
        val fields = cronExpr.trim().split(Regex("\\s+"))
        if (fields.size != 5) return null
        fun parse(field: String, min: Int, max: Int): Set<Int>? {
            val out = HashSet<Int>()
            for (part in field.split(",")) {
                val stepSplit = part.split("/")
                val range = stepSplit[0]
                val step = if (stepSplit.size > 1) stepSplit[1].toIntOrNull() ?: return null else 1
                if (step < 1) return null
                var lo = min
                var hi = max
                if (range != "*") {
                    val dash = range.split("-")
                    if (dash.size == 1) {
                        lo = dash[0].toIntOrNull() ?: return null
                        hi = lo
                    } else if (dash.size == 2) {
                        lo = dash[0].toIntOrNull() ?: return null
                        hi = dash[1].toIntOrNull() ?: return null
                    } else {
                        return null
                    }
                    if (lo < min || hi > max || lo > hi) return null
                }
                var v = lo
                while (v <= hi) {
                    out.add(v)
                    v += step
                }
            }
            return out
        }
        val minutes = parse(fields[0], 0, 59) ?: return null
        val hours = parse(fields[1], 0, 23) ?: return null
        val doms = parse(fields[2], 1, 31) ?: return null
        val months = parse(fields[3], 1, 12) ?: return null
        val dowsRaw = parse(fields[4], 0, 7) ?: return null
        val dows = dowsRaw.map { if (it == 7) 0 else it }.toSet()
        val domStar = fields[2] == "*"
        val dowStar = fields[4] == "*"
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = (fromMs / 60_000) * 60_000 + 60_000
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val limit = fromMs + 366L * 24 * 60 * 60 * 1000
        while (cal.timeInMillis <= limit) {
            val domMatch = doms.contains(cal.get(Calendar.DAY_OF_MONTH))
            // Calendar.SUNDAY == 1 -> dow 0; MONDAY == 2 -> dow 1 ...
            val dowMatch = dows.contains((cal.get(Calendar.DAY_OF_WEEK) + 6) % 7)
            val dayMatch = when {
                domStar && dowStar -> true
                domStar -> dowMatch
                dowStar -> domMatch
                else -> domMatch || dowMatch
            }
            if (minutes.contains(cal.get(Calendar.MINUTE)) &&
                hours.contains(cal.get(Calendar.HOUR_OF_DAY)) &&
                months.contains(cal.get(Calendar.MONTH) + 1) &&
                dayMatch
            ) {
                return cal.timeInMillis
            }
            cal.add(Calendar.MINUTE, 1)
        }
        return null
    }

    // ---- Persistence (own prefs file, commit() — see class doc) ----

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun loadJobs(context: Context): List<StoredJob> {
        val raw = prefs(context).getString(KEY_JOBS, "[]") ?: "[]"
        val out = ArrayList<StoredJob>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                val status = runCatching {
                    StoredStatus.valueOf(obj.optString("status", "SCHEDULED"))
                }.getOrDefault(StoredStatus.SCHEDULED)
                out.add(
                    StoredJob(
                        id = id,
                        command = obj.optString("command", ""),
                        label = obj.optString("label", ""),
                        triggerAtMs = obj.optLong("triggerAtMs", 0L),
                        cronExpr = obj.optString("cronExpr", "").takeIf { it.isNotBlank() },
                        status = status,
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        firedAtMs = obj.optLong("firedAtMs", -1L).takeIf { it >= 0 }
                    )
                )
            }
        }
        return out
    }

    private fun saveJobs(context: Context, jobs: List<StoredJob>) {
        val arr = JSONArray()
        for (job in jobs) {
            arr.put(
                JSONObject().apply {
                    put("id", job.id)
                    put("command", job.command)
                    put("label", job.label)
                    put("triggerAtMs", job.triggerAtMs)
                    if (job.cronExpr != null) put("cronExpr", job.cronExpr)
                    put("status", job.status.name)
                    put("createdAtMs", job.createdAtMs)
                    if (job.firedAtMs != null) put("firedAtMs", job.firedAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_JOBS, arr.toString()).commit()
    }

    private fun loadFiredKeys(context: Context): Map<String, Long> {
        val raw = prefs(context).getString(KEY_FIRED_KEYS, "{}") ?: "{}"
        val out = HashMap<String, Long>()
        runCatching {
            val obj = JSONObject(raw)
            val names = obj.names() ?: return@runCatching
            for (i in 0 until names.length()) {
                val name = names.getString(i)
                out[name] = obj.optLong(name, 0L)
            }
        }
        return out
    }

    private fun saveFiredKeys(context: Context, keys: Map<String, Long>) {
        val obj = JSONObject()
        for ((key, value) in keys) obj.put(key, value)
        prefs(context).edit().putString(KEY_FIRED_KEYS, obj.toString()).commit()
    }

    /** Drop fired one-shots older than 7 days from the stored list. */
    private fun pruneFiredOneShots(context: Context) {
        val now = System.currentTimeMillis()
        val jobs = loadJobs(context)
        val kept = jobs.filterNot {
            it.cronExpr == null && it.status == StoredStatus.FIRED &&
                (it.firedAtMs ?: 0L) > 0L && now - (it.firedAtMs ?: 0L) > FIRED_ONE_SHOT_RETENTION_MS
        }
        if (kept.size != jobs.size) saveJobs(context, kept)
    }

    /**
     * Alarm delivery. Claims the job first (at-most-once — a second
     * delivery of the same alarm, or a backstop tick racing it,
     * sees the claim and does nothing), then starts the FGS with
     * the command. If the FGS start is denied the job is still
     * marked FIRED (see the class doc — at-most-once by design);
     * the failure is a diagnostic on the worker side, and the user
     * can re-say the job. Registered in the manifest since 1.30.1
     * (SCHEDULE_EXACT_ALARM permission + receiver entry + boot
     * re-arm) — before that the backstop due-check was the only
     * firing path for a dead app.
     */
    class AlarmReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != LocalScheduler.ACTION_LOCAL_JOB_DUE) return
            val jobId = intent.getStringExtra(LocalScheduler.EXTRA_JOB_ID).orEmpty()
            val triggerAtMs = intent.getLongExtra(LocalScheduler.EXTRA_TRIGGER_AT_MS, 0L)
            if (jobId.isBlank() || triggerAtMs <= 0L) return
            val appContext = context.applicationContext
            if (!LocalScheduler.markFired(appContext, jobId, triggerAtMs, System.currentTimeMillis())) return
            val job = LocalScheduler.loadJobs(appContext).firstOrNull { it.id == jobId } ?: return
            val svc = Intent(appContext, JarvisForegroundService::class.java).apply {
                action = JarvisForegroundService.ACTION_TEXT_COMMAND
                putExtra(JarvisForegroundService.EXTRA_COMMAND_TEXT, job.command)
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, svc)
            }.onFailure {
                runCatching {
                    JarvisStateRepository.addDiagnostic(
                        "scheduler", "LOCAL_JOB_START_FAILED",
                        "job=$jobId — alarm fired par FGS start deny hua (${it.javaClass.simpleName})"
                    )
                }
            }
        }
    }

    // ---- Constants ----
    //
    // (Was a `companion object` — illegal inside a standalone
    // `object`: kotlinc rejects it, so the constants live directly
    // on the object. `LocalScheduler.ACTION_LOCAL_JOB_DUE` etc.
    // still resolve the same way for outside callers.)

    const val PREFS_NAME = "jarvis_local_scheduler"
    const val KEY_JOBS = "jobs_json"
    const val KEY_FIRED_KEYS = "fired_keys_json"
    const val ACTION_LOCAL_JOB_DUE = "com.jarvis.autonomous.LOCAL_JOB_DUE"
    const val EXTRA_JOB_ID = "extra_local_job_id"
    const val EXTRA_TRIGGER_AT_MS = "extra_local_trigger_at_ms"

    /** Fired keys are kept 48 h (covers a late duplicate delivery). */
    const val FIRED_KEY_RETENTION_MS = 48L * 60 * 60 * 1000

    /** Fired one-shots stay listed for 7 days, then prune. */
    const val FIRED_ONE_SHOT_RETENTION_MS = 7L * 24 * 60 * 60 * 1000
}
