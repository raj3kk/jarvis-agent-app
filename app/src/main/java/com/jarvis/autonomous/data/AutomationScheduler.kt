package com.jarvis.autonomous.data

import android.content.Context
import java.util.TimeZone

/**
 * 1.52.0 (Automation + Flow→post): the Android orchestrator
 * between [AutomationStore] and [LocalScheduler].
 *
 * One entry point per lifecycle step, used by BOTH the engine
 * (AUTOMATION planner action) and the Automation tab, so the
 * two can never drift:
 *  - [create]: validate (pure) → insert → schedule the firing
 *    job (LocalScheduler cron / one-shot with the
 *    `__AUTOMATION_RUN__:<id>` marker command) → record the
 *    job id. A scheduling failure removes the inserted
 *    automation again — a half-created automation never stays.
 *  - [setEnabled]: disable cancels the firing job (the record
 *    stays, re-enable re-schedules it); enable re-schedules.
 *  - [delete]: cancel the firing job, then remove the record.
 *
 * Firing needs NO new receiver: the job lives in
 * LocalScheduler's prefs and its `rearmAlarms`
 * (BootCompletedReceiver) re-arms it after a reboot. The
 * LocalScheduler claim (at-most-once) is the double-fire
 * guard — a cron re-schedules its next occurrence at claim
 * time, so a kill mid-run never loses the next run.
 *
 * CI-gated (needs Context + AlarmManager); the pure halves
 * (parse / validate / list ops) are JVM-tested in
 * AutomationStoreTest.
 */
object AutomationScheduler {

    sealed interface ScheduleResult {
        data class Ok(val automation: AutomationStore.Automation) : ScheduleResult
        data class Err(val message: String) : ScheduleResult
    }

    /** Device timezone offset in minutes (IST = +330; India has no DST, so it is stable). */
    fun deviceTzOffsetMinutes(): Int {
        val tz = TimeZone.getDefault()
        return tz.getOffset(System.currentTimeMillis()) / 60_000
    }

    /**
     * Create an automation from a draft and schedule its firing.
     * The firing command is the run marker — the engine
     * intercepts it in `handleUserCommand` and replays the
     * automation from there.
     */
    fun create(context: Context, draft: AutomationStore.Draft): ScheduleResult {
        val nowMs = System.currentTimeMillis()
        val offset = deviceTzOffsetMinutes()
        val existing = AutomationStore.list(context)
        AutomationStore.validateCreate(existing, draft, nowMs, offset)?.let {
            return ScheduleResult.Err(it)
        }
        val created = AutomationStore.applyCreate(existing, draft, nowMs, offset).last()
        AutomationStore.insert(context, created)
        val scheduled = scheduleFiring(context, created)
            ?: run {
                // Scheduling failed — do not leave a half-created
                // automation behind (it would show in the list
                // and never fire).
                AutomationStore.delete(context, created.id)
                return ScheduleResult.Err("Schedule to lag gaya, par alarm nahi laga — dobara koshish karo.")
            }
        return ScheduleResult.Ok(scheduled)
    }

    /** Enable / disable: disabling cancels the firing job; enabling re-schedules it. */
    fun setEnabled(context: Context, id: String, enabled: Boolean): ScheduleResult {
        val automation = AutomationStore.get(context, id)
            ?: return ScheduleResult.Err("Automation nahi mili.")
        if (automation.enabled == enabled) return ScheduleResult.Ok(automation)
        if (!enabled) {
            automation.schedulerJobId?.let { LocalScheduler.cancelScheduled(context, it) }
            if (automation.triggerKind == "context") {
                ContextTriggerEngine.disarm(context, automation)
            }
            val updated = automation.copy(enabled = false, schedulerJobId = null)
            AutomationStore.update(context, updated)
            return ScheduleResult.Ok(updated)
        }
        val updated = automation.copy(enabled = true)
        AutomationStore.update(context, updated)
        val scheduled = scheduleFiring(context, updated)
            ?: return ScheduleResult.Err("Alarm nahi laga — automation band hi rahegi, dobara koshish karo.")
        return ScheduleResult.Ok(scheduled)
    }

    /** Delete: cancel the firing job first, then remove the record (and its pending post). */
    fun delete(context: Context, id: String): Boolean {
        val existing = AutomationStore.get(context, id)
        if (existing != null) {
            // 1.83.0: snapshot before delete — rollback se wapas aa sakti hai.
            AutomationNeev.takeSnapshot(context, existing, "delete se pehle")
        }
        val removed = AutomationStore.delete(context, id) ?: return false
        removed.schedulerJobId?.let { LocalScheduler.cancelScheduled(context, it) }
        if (removed.triggerKind == "context") {
            ContextTriggerEngine.disarm(context, removed)
        }
        AutomationStore.listPendingPosts(context)
            .filter { it.automationId == removed.id }
            .forEach { AutomationStore.removePendingPost(context, it.id) }
        return true
    }

    /**
     * 1.65.0: run an automation NOW. Returns the run-marker
     * command the caller sends through the FGS text-command
     * path (the same path an alarm firing takes — the engine
     * intercepts the marker in `handleUserCommand` and replays
     * the automation from there). A disabled automation refuses;
     * an automation at MAX_FAILURE_STREAK refuses with the
     * streak named (the user re-enables it deliberately after
     * fixing the cause — a stuck automation never spins).
     */
    fun runNowMarker(context: Context, id: String): ScheduleResult {
        val automation = AutomationStore.get(context, id)
            ?: return ScheduleResult.Err("Automation nahi mili.")
        if (!automation.enabled) {
            return ScheduleResult.Err("Automation band hai — pehle enable karo.")
        }
        if (automation.failureStreak >= AutomationStore.MAX_FAILURE_STREAK) {
            return ScheduleResult.Err(
                "Automation ${automation.failureStreak} baar lagatar fail hui — pehle wajah theek karo, " +
                    "phir enable karke dobara chalao."
            )
        }
        return ScheduleResult.Ok(automation)
    }

    /** The marker command for [automation] (what runNow sends to the engine). */
    fun runMarkerFor(automation: AutomationStore.Automation): String =
        AutomationStore.AUTOMATION_RUN_MARKER + automation.id

    /**
     * 1.65.0: re-schedule an automation (new schedule words).
     * Cancels the old firing job, re-parses the schedule, and
     * schedules the new firing. The failure streak is kept —
     * a re-schedule is not a fix, so it does not reset it.
     */
    fun reschedule(context: Context, id: String, scheduleRaw: String): ScheduleResult {
        val automation = AutomationStore.get(context, id)
            ?: return ScheduleResult.Err("Automation nahi mili.")
        val nowMs = System.currentTimeMillis()
        val reparsed = AutomationStore.applyReschedule(
            AutomationStore.list(context), id, scheduleRaw, nowMs, deviceTzOffsetMinutes()
        )
        val updated = reparsed.firstOrNull { it.id == id }
            ?: return ScheduleResult.Err("Schedule samajh nahi aaya — \"08:00 daily\" jaisi line do.")
        automation.schedulerJobId?.let { LocalScheduler.cancelScheduled(context, it) }
        AutomationStore.update(context, updated)
        val scheduled = scheduleFiring(context, updated)
            ?: return ScheduleResult.Err("Alarm nahi laga — dobara koshish karo.")
        return ScheduleResult.Ok(scheduled)
    }

    /**
     * Schedule (or re-schedule) the firing job for [automation]
     * and persist the job id on it. Returns the updated
     * automation, or null when LocalScheduler refused (bad cron
     * that slipped past validation, or no alarm at all).
     */
    fun scheduleFiring(context: Context, automation: AutomationStore.Automation): AutomationStore.Automation? {
        // 1.83.0 (vc148): context automations have no alarm —
        // the event receiver / geofence is the trigger. Arming
        // is ContextTriggerEngine's job; success = stored.
        if (automation.triggerKind == "context") {
            ContextTriggerEngine.arm(context, automation)
            return automation
        }
        val markerCommand = AutomationStore.AUTOMATION_RUN_MARKER + automation.id
        val result = if (automation.cronExpr != null) {
            LocalScheduler.createCron(
                context, markerCommand, automation.cronExpr,
                automation.name.ifBlank { markerCommand.take(60) }
            )
        } else if (automation.oneShotAtMs != null) {
            LocalScheduler.createOneShot(
                context, markerCommand, automation.oneShotAtMs,
                automation.name.ifBlank { markerCommand.take(60) }
            )
        } else {
            return null
        }
        return when (result) {
            is LocalScheduler.ScheduleResult.Ok -> {
                val updated = automation.copy(schedulerJobId = result.job.id)
                AutomationStore.update(context, updated)
                updated
            }
            is LocalScheduler.ScheduleResult.Err -> null
        }
    }

    /** The honest exact-alarm line for the Automation tab (empty when exact alarms are granted). */
    fun exactAlarmGuidance(context: Context): String =
        LocalScheduler.exactAlarmGuidance(LocalScheduler.canScheduleExactAlarms(context))
}
