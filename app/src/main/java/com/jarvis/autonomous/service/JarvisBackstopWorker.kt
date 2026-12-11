package com.jarvis.autonomous.service

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.BackstopResumeMarkers
import com.jarvis.autonomous.data.BrowserTaskStore
import com.jarvis.autonomous.data.EventSyncClient
import com.jarvis.autonomous.data.FilePower
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.data.PhoneControlStore
import com.jarvis.autonomous.data.SkillsClient
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.shell.HelperProcess
import com.jarvis.autonomous.shizuku.ShizukuGuard
import com.jarvis.autonomous.shizuku.ShizukuManager
import java.util.concurrent.TimeUnit

/**
 * 1.15.0-PRO (redesign R0, parity spec §5 #10) — WorkManager backstop for
 * browser + executor background survival.
 *
 * The problem (spec §3.2 cause 3): the headless WebView and the Executor
 * live on the foreground service; the Vivo kills background services,
 * and there was NO WorkManager anywhere in the tree ("no WorkManager"
 * is written in AgentPlanExecutor.kt:36 and JarvisAgentEngine.kt:1782).
 * A long browser job or a mid-plan kill therefore died silently until
 * the user reopened the app.
 *
 * The backstop: a periodic worker (15 min — the WorkManager floor) that
 * checks for an unfinished persisted plan and, only then, re-starts the
 * foreground service. The service's onCreate auto-resumes the plan after
 * verify (existing path — the worker never resumes a plan itself, never
 * re-runs a step, never invents work). When nothing is pending the
 * worker is a cheap no-op that returns success.
 *
 * Honest limits (do not claim otherwise):
 * - WorkManager's minimum interval is 15 min — the backstop re-arms
 *   within ~15 min of a kill, not instantly.
 * - On Android 12+, starting a foreground service from the background
 *   needs the battery exemption (the app already prompts for it, A-M8).
 *   Without the exemption the OS denies the start; the worker records
 *   a BACKSTOP_DENIED diagnostic and the next tick retries. The phone
 *   test precondition is: battery exemption allowed once.
 * - 1.23.0: NO setForeground() here, ever — in the form it had
 *   then. The worker is a PLAIN periodic worker (NOT expedited),
 *   so foreground priority is not required — and on WorkManager
 *   2.9.0 the 1.23.0 form CRASHED the app on launch: setForeground()
 *   starts WorkManager's SystemForegroundService, which declares NO
 *   foregroundServiceType in the manifest, while the ForegroundInfo
 *   carried SPECIAL_USE (0x40000000) — the system rejects it
 *   (IllegalArgumentException, "not a subset", main thread) and
 *   runCatching around the setForegroundAsync call cannot catch it
 *   because the promotion happens asynchronously inside the service.
 *   Removing the call fixed the launch-bounce crash loop (1.21.0/
 *   1.22.0); the backstop check + FGS restart below are unchanged.
 * - 1.34.0 (B4): setForeground() is BACK, in the ONLY safe form:
 *   (superseded by 1.36.6 — see below).
 * - 1.36.6: B4 is REMOVED — the "safe form" was not safe. The
 *   2-arg ForegroundInfo (type NONE = 0) dodges the OLD subset
 *   check but trips the NEW API-34 check: starting an FGS with
 *   type NONE is prohibited on targetSdk 34
 *   (InvalidForegroundServiceTypeException, "Starting FGS with
 *   type none ... has been prohibited"), thrown asynchronously
 *   inside WorkManager's typeless SystemForegroundService on
 *   the main thread — uncatchable by the worker's runCatching
 *   — and it killed the app at launch 4 times on 2026-12-08.
 *   No valid type exists for this promotion (non-zero fails
 *   the subset check against the manifest's 0; zero fails the
 *   none check), so the worker never promotes again. The plain
 *   periodic form (1.23.0) is back; B3 handoffs still protect
 *   due jobs. The WhopClip-parity claim is withdrawn (WhopClip
 *   ships the same form on the same stack — work-runtime 2.9.0,
 *   targetSdk 34 — which proves it runs, not that it is safe).
 */
class JarvisBackstopWorker(
    ctx: Context,
    params: WorkerParameters
) : CoroutineWorker(ctx, params) {

    private val TAG = "JarvisBackstop"

    companion object {
        const val UNIQUE_NAME = "jarvis-backstop"
        /** T-5 (1.30.0): a BLOCKED plan is "long-parked" after this long. */
        const val BLOCKED_NUDGE_AFTER_MS = 6L * 60 * 60 * 1000
        /** 1.36.19 (L4/A3): a PARKED browser task is "long-parked" after this long (1 h). */
        const val PARKED_NUDGE_AFTER_MS = 1L * 60 * 60 * 1000
        /** Samajhdar P7: skills re-sync throttle — at most one catalog pull per 6 h unless a paced seed is pending. */
        const val SKILLS_SYNC_THROTTLE_MS = 6L * 60 * 60 * 1000
        /** 1.34.0 (B3): SharedPreferences holding the due-job handoff list (JSON string). */
        const val HANDOFF_PREFS = "jarvis_due_job_handoffs"
        const val HANDOFF_KEY = "handoffs_json"
    }

    /** 1.34.0 (B3): read the persisted due-job handoff list. */
    private fun readHandoffs(): List<BackstopWakePolicy.DueJobHandoff> {
        val raw = applicationContext.getSharedPreferences(HANDOFF_PREFS, Context.MODE_PRIVATE)
            .getString(HANDOFF_KEY, null)
        return BackstopWakePolicy.decodeHandoffs(raw)
    }

    /** 1.34.0 (B3): persist the due-job handoff list. */
    private fun writeHandoffs(handoffs: List<BackstopWakePolicy.DueJobHandoff>) {
        applicationContext.getSharedPreferences(HANDOFF_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(HANDOFF_KEY, BackstopWakePolicy.encodeHandoffs(handoffs))
            .apply()
    }

    override suspend fun doWork(): Result {
        return try {
            // 1.36.6: NO setForeground() here, ever — the 1.34.0
            // (B4) promotion crashed the app at launch
            // (InvalidForegroundServiceTypeException, "type none",
            // targetSdk 34; see the class docstring). The worker
            // is a plain periodic worker (1.23.0 form): the
            // backstop check + FGS restart below run unchanged.
            val pending = hasPendingPlan()
            if (pending) {
                Log.i(TAG, "pending plan found — re-starting foreground service")
                JarvisStateRepository.addDiagnostic(
                    "backstop", "BACKSTOP_FIRED",
                    "Pending plan mila — foreground service dobara start ho rahi hai."
                )
                tryStartForegroundService()
            } else {
                // 1.28.3 (A-F1): auto-on — on EVERY tick, not only
                // when a plan is pending: if the service is down
                // AND the network is available AND auto-start is
                // on, start the FGS. This is the "internet on →
                // Jarvis on" trigger. Zero new wake-ups (the tick
                // already exists). Guarantee is "within ~15 min of
                // internet return", not "instant" (WorkManager
                // floor; no CONNECTIVITY_ACTION receiver exists
                // for targetSdk 34).
                tryAutoStartService()
            }
            // 1.36.19 (L3/B1): verify the FGS actually resumed
            // pending work — the check compares this tick with the
            // last one (did a resume run since the last tick's
            // FGS start?). Records BACKSTOP_RESUME_OK or
            // BACKSTOP_RESUME_MISS. Runs after the start attempt
            // above, so this tick's pending state is what it
            // records for the next tick.
            runCatching { verifyResumeRan(pending) }
            // 1.28.0 (Batch 8, §3.2.3): the Accessibility guard runs
            // AFTER the unfinished-plan check, on EVERY tick — even
            // when no plan is pending (that is the whole point: the
            // guard protects the service whether or not work is
            // waiting). Same 15-min schedule, no new worker.
            runGuardTick()
            // 1.65.0 (Phone Control): the helper health check + the
            // stale-seat reclaim ride the same 15-min tick (no new
            // worker). A dead helper is re-pinged and its store
            // state corrected; a seat whose holder died mid-run is
            // reclaimed so the next run is not stuck behind a ghost.
            runCatching { runHelperHealthTick() }
            runCatching { runSeatReclaimTick() }
            // 1.30.0 (NS-3): retry a latched Hub WS terminal stop
            // at most once per hour (fresh HELLO). No-op when the
            // service is down (no client instance exists) — the
            // auto-start above revives the service first, and its
            // fresh client starts clean.
            runCatching { HubWsClient.instance?.retryTerminalStopIfDue() }
            if (isNetworkAvailable()) {
                // 1.30.0 (F16): event-sync trigger — the sender
                // existed with zero callers; the 15-min tick with
                // the network up is the Wi-Fi/idle-ish trigger
                // (the FGS start is the other one).
                runCatching {
                    when (val result = EventSyncClient(applicationContext).syncPendingEvents()) {
                        is EventSyncClient.SyncOutcome.Ok ->
                            JarvisStateRepository.addDiagnostic(
                                "backstop", "EVENT_SYNC", "sent=${result.sent}"
                            )
                        is EventSyncClient.SyncOutcome.Err ->
                            JarvisStateRepository.addDiagnostic(
                                "backstop", "EVENT_SYNC_FAIL", result.reason.take(80)
                            )
                        is EventSyncClient.SyncOutcome.NothingPending -> Unit
                    }
                }
                // 1.30.0 (G13/A1): local due-job catch-up — claim
                // due local jobs and hand each command to the FGS.
                // The claim is at-most-once (see LocalScheduler).
                runCatching { fireDueLocalJobs() }
                // 1.30.0 (A4): trash cleanup — 24 h + 200 MB cap.
                runCatching { runTrashCleanup() }
                // Samajhdar P7 (skills auto): finish a paced seed
                // (skillsSyncPending) on the next tick, and
                // re-sync at least every 6 h so a long-lived FGS
                // still sees new skills + auto-updates. Network
                // is already checked by this block; the throttle
                // keeps the ~150-200 KB catalog pull to ≤4/day
                // plus pending-seed ticks.
                runCatching { maybeSyncSkills() }
            }
            // 1.30.0 (T-5, backstop-tick half): ONE re-ask nudge
            // per day when a plan has sat BLOCKED for a long time.
            // The park-time notification itself is the parent's job.
            runCatching { maybeNudgeBlockedPlan() }
            // 1.36.19 (L4/A3): the same nudge for a PARKED browser
            // task (waiting for the user > 1h) — once per task per
            // day. Mirrors maybeNudgeBlockedPlan (6h, plans).
            runCatching { maybeNudgeParkedBrowserTask() }
            Result.success()
        } catch (e: Exception) {
            // A backstop must never crash-loop: the next tick retries.
            Log.w(TAG, "backstop error: ${e.message}")
            Result.success()
        }
    }

    /**
     * Samajhdar P7: skills sync trigger for the backstop tick.
     * Runs [SkillsClient.syncInstalled] (auto-update + paced
     * seed) when a seed remainder is pending OR the last
     * successful sync is older than [SKILLS_SYNC_THROTTLE_MS].
     * The caller already verified the network. Best-effort: the
     * outcome lands in diagnostics with the full remainder
     * picture (seeded/updated/remaining/stoppedEarly/refused),
     * never a crash, never a user-facing line.
     */
    private suspend fun maybeSyncSkills() {
        val prefs = JarvisPreferences(applicationContext)
        val nowMs = System.currentTimeMillis()
        val due = SkillsClient.shouldSyncSkills(
            prefs.skillsSyncPending, prefs.lastSkillsSyncMs, nowMs
        )
        if (!due) return
        when (val result = SkillsClient.syncInstalled(applicationContext)) {
            is SkillsClient.SyncOutcome.Ok ->
                JarvisStateRepository.addDiagnostic(
                    "skills", "SKILLS_SYNC_BACKSTOP",
                    "installed=${result.installed.size}/${result.catalogTotal} seeded=${result.seeded.size} " +
                        "updated=${result.updated.size} remaining=${result.remaining} " +
                        "refused=${result.refused.size} dropped=${result.dropped.size}" +
                        (result.stoppedEarly?.let { " stoppedEarly=$it" } ?: "")
                )
            is SkillsClient.SyncOutcome.Err ->
                JarvisStateRepository.addDiagnostic(
                    "skills", "SKILLS_SYNC_BACKSTOP_FAIL", result.message.take(80)
                )
        }
    }

    /**
     * 1.28.3 (A-F1): the shared FGS start attempt — the same
     * denied handling as the pending-plan path (diagnostic +
     * proof-gated shell restart, next tick retries). Never throws.
     */
    private suspend fun tryStartForegroundService() {
        try {
            val intent = Intent(applicationContext, JarvisForegroundService::class.java)
            ContextCompat.startForegroundService(applicationContext, intent)
        } catch (e: Exception) {
            // Background FGS start denied (no battery exemption, OEM
            // restriction, or rate limit) — record it honestly and
            // let the next 15-min tick retry. Never crash the worker.
            Log.w(TAG, "backstop FGS start denied: ${e.message}")
            JarvisStateRepository.addDiagnostic(
                "backstop", "BACKSTOP_DENIED",
                "Foreground service start deny hua (${e.javaClass.simpleName}) — " +
                    "battery exemption allow karo, warna backstop kaam nahi karega."
            )
            // 1.28.5 (NS-6): diagnostics-only is not enough — the
            // user never learns why Jarvis keeps dying. Once per
            // day: notification + chat line naming the fix.
            ChainFailureSurfacer.surface(
                applicationContext,
                ChainFailureSurfacer.KIND_BACKSTOP_DENIED,
                "Jarvis start nahi ho pa raha",
                "Jarvis background me dobara start nahi ho pa raha — battery exemption allow karo " +
                    "(Settings → Battery → Jarvis → Unrestricted), warna band hone ke baad Jarvis wapas nahi aayega."
            )
            // 1.28.0 (Batch 8, §4.2): the shell FGS restart is
            // PROOF-GATED and ships DISABLED (default OFF). It is
            // attempted ONLY here — when the normal app-side start
            // was just denied, i.e. an observed "service down"
            // signal — never blindly every tick.
            tryShellFgsRestart()
        }
    }

    /**
     * 1.28.3 (A-F1): start the service when it is down, the
     * network is available, and the user left auto-start on.
     * No-op otherwise. The gate is the user's auto-start switch
     * (autoStartOnBoot, default ON) — the same switch the boot
     * receiver honours. After a manual Force Stop WorkManager
     * itself is stopped, so this tick cannot revive that case
     * (standard Android); it revives ordinary kills only.
     */
    private suspend fun tryAutoStartService() {
        val prefs = JarvisPreferences(applicationContext)
        val shouldStart = BackstopAutoStartPolicy.shouldStart(
            serviceRunning = isForegroundServiceRunning(),
            networkAvailable = isNetworkAvailable(),
            autoStartOn = prefs.autoStartOnBoot
        )
        if (!shouldStart) return
        Log.i(TAG, "auto-start: service down + network available — starting foreground service")
        JarvisStateRepository.addDiagnostic(
            "backstop", "BACKSTOP_AUTOSTART",
            "Service band thi, internet available — foreground service dobara start ho rahi hai."
        )
        tryStartForegroundService()
    }

    /**
     * True when this app's foreground service is currently running
     * AND foregrounded. ActivityManager.getRunningServices is
     * deprecated since API 26, but on API 26+ it still returns the
     * app's OWN services, which is exactly what this check needs.
     * 1.28.5 (NS-1): the `foreground` flag is the point — a
     * "zombie" service (alive but never promoted, e.g. its
     * onCreate startForeground was denied) appears in the running
     * list with foreground=false. Counting it as "running" made
     * tryAutoStartService no-op forever while the mic and the
     * notification were silently gone. A zombie counts as DOWN,
     * so the backstop delivers a start intent and the service's
     * onStartCommand re-promotes it.
     */
    private fun isForegroundServiceRunning(): Boolean {
        val am = applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        @Suppress("DEPRECATION")
        return am.getRunningServices(Int.MAX_VALUE)
            .any { it.service.className == JarvisForegroundService::class.java.name && it.foreground }
    }

    /** True when an active network with internet capability exists. */
    private fun isNetworkAvailable(): Boolean {
        val cm = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * 1.28.0 (Batch 8, §3): one guard tick. Read first, write only
     * on drift: the app-side checks ([ShizukuGuard.checkAppSide])
     * cost milliseconds; Shizuku is bound (and shell commands run)
     * ONLY when the setting/service is actually missing, via
     * [ShizukuManager.reapplyGuarded]. Zero incremental wake-ups —
     * this tick already existed. Markers (spec §3.5): GUARD_TICK
     * (every tick), GUARD_DRIFT (what was missing),
     * GUARD_REAPPLY / GUARD_SERVICE_RESTART (what was re-applied),
     * GUARD_PAUSED (anti-fight pause).
     */
    private suspend fun runGuardTick() {
        val ctx = applicationContext
        val prefs = JarvisPreferences(ctx)
        val now = System.currentTimeMillis()
        val check = ShizukuGuard.checkAppSide(ctx, prefs.guardPausedUntilMs, now)
        val drift = check.state != ShizukuGuard.GuardState.OK
        Log.i(
            TAG,
            "GUARD_TICK settingOn=${check.settingOn} " +
                "serviceRunning=${check.serviceRunning} state=${check.state}"
        )
        JarvisStateRepository.addDiagnostic(
            "shizuku", "GUARD_TICK",
            "settingOn=${check.settingOn} serviceRunning=${check.serviceRunning} " +
                "state=${check.state} drift=$drift guardOn=${prefs.shizukuGuardEnabled}"
        )
        if (!prefs.shizukuGuardEnabled) return
        val inputs = ShizukuGuard.GuardInputs(
            settingOn = check.settingOn,
            serviceRunning = check.serviceRunning,
            guardEnabled = true,
            nowMs = now,
            firstSeenOffMs = prefs.guardFirstSeenOffMs,
            lastReapplyMs = prefs.guardLastReapplyMs,
            pausedUntilMs = prefs.guardPausedUntilMs,
            serviceRestartAtMs = prefs.guardServiceRestartAtMs,
            // 1.65.0 (watchdog bootstrap) + 1.67.0 (S1.5/S1.6):
            // grant held (live read-back) names the app-side
            // executor; the attempt count bounds one episode to
            // 5 re-applies. A 1.65.0 grant holder who never had
            // watchdogEnabled set is migrated once in
            // reapplyFromGuard, so the toggle stays honest.
            grantHeld = WatchdogReapply.hasGrant(ctx),
            attemptCountThisEpisode = prefs.guardReapplyAttemptsThisEpisode
        )
        when (val decision = ShizukuGuard.decide(inputs)) {
            ShizukuGuard.GuardDecision.NoAction -> Unit
            ShizukuGuard.GuardDecision.ClearFirstSeen -> {
                prefs.guardFirstSeenOffMs = 0L
                // 1.67.0 (S1.6): the episode ended in recovery —
                // the next OFF sight starts a fresh episode.
                prefs.guardReapplyAttemptsThisEpisode = 0
            }
            is ShizukuGuard.GuardDecision.RecordFirstSeen -> {
                prefs.guardFirstSeenOffMs = decision.nowMs
                // 1.36.12 (D3): the old line promised "dobara ON
                // karunga" — false. The guard makes ONE restart
                // attempt, then gives up (ServiceAbsentUnrecoverable);
                // only a phone restart or a manual Settings toggle
                // can bring the service back. Say that.
                JarvisStateRepository.addDiagnostic(
                    "shizuku", "GUARD_DRIFT",
                    "Pehli baar OFF dekha (${check.state}) — agle tick par ek baar restart try karunga; " +
                        "uske baad bhi OFF raha to phone restart ya Settings se ON karna hoga."
                )
            }
            ShizukuGuard.GuardDecision.ReapplyAccessibility,
            ShizukuGuard.GuardDecision.ReapplyServiceRestart -> {
                val isServiceRestart =
                    decision == ShizukuGuard.GuardDecision.ReapplyServiceRestart
                reapplyFromGuard(prefs, now, isServiceRestart)
            }
            is ShizukuGuard.GuardDecision.Pause -> {
                prefs.guardPausedUntilMs = decision.untilMs
                prefs.guardFirstSeenOffMs = 0L
                // 1.67.0 (S1.6): a pause ends the episode too.
                prefs.guardReapplyAttemptsThisEpisode = 0
                JarvisStateRepository.addDiagnostic(
                    "shizuku", "GUARD_PAUSED",
                    ShizukuGuard.GUARD_PAUSED_NOTE
                )
            }
            ShizukuGuard.GuardDecision.EpisodeExhausted -> {
                // 1.67.0 (S1.6): 5 attempts spent in this episode
                // and the setting is still OFF/absent. End the
                // episode (fresh episode on the next OFF sight) and
                // tell the user once per day, naming the fix with
                // the Settings deep-link fallback (the tap opens the
                // app; the setup screen's Accessibility button is
                // the deep link itself).
                JarvisStateRepository.addDiagnostic(
                    "shizuku", "GUARD_EPISODE_EXHAUSTED",
                    "Guard ne is episode me 5 baar re-apply try kiya — Accessibility ab bhi OFF hai. " +
                        "Settings → Accessibility me Jarvis ko khud ON karo."
                )
                ChainFailureSurfacer.surface(
                    applicationContext,
                    ChainFailureSurfacer.KIND_WATCHDOG_EXHAUSTED,
                    "Accessibility guard haar gaya",
                    "Accessibility 5 baar try karke bhi ON nahi ho paya — Settings → Accessibility me Jarvis ko khud ON karo, phir guard dobara kaam karega."
                )
                prefs.guardFirstSeenOffMs = 0L
                prefs.guardReapplyAttemptsThisEpisode = 0
            }
            ShizukuGuard.GuardDecision.ServiceAbsentUnrecoverable -> {
                // 1.67.0 (S1.6): this end-state ends the episode too.
                prefs.guardReapplyAttemptsThisEpisode = 0
                JarvisStateRepository.addDiagnostic(
                    "shizuku", "GUARD_TICK",
                    "Accessibility ON hai, lekin service chal nahi rahi — phone restart " +
                        "karke dekho (guard dobara try nahi karega)."
                )
            }
        }
    }

    /**
     * Guard re-apply (called only on drift). When Shizuku is not
     * Ready the tick records the drift and retries next tick —
     * nothing is written blind. 1.67.0 (S1.5): when the watchdog
     * grant is held, the app-side [WatchdogReapply] runs instead
     * — same decisions, same notes, same caps, different
     * executor. On a full success the guard remembers the
     * re-apply time, clears the first-seen time, and posts the
     * visible re-enable note (notification + card line). On
     * partial failure the first-seen time is KEPT so the next
     * tick retries (the 1/hour rate cap still bounds successes).
     * 1.65.0 (watchdog bootstrap): when the WRITE_SECURE_SETTINGS
     * grant is held and the watchdog is ON, the re-apply runs
     * APP-SIDE via WatchdogReapply (no shell, works with Shizuku
     * DOWN). The Shizuku path below is the fallback. Every
     * attempt counts toward the 5-per-episode cap (1.67.0 S1.6),
     * whichever executor ran it.
     */
    private suspend fun reapplyFromGuard(
        prefs: JarvisPreferences,
        now: Long,
        isServiceRestart: Boolean
    ) {
        // 1.67.0 (S1.6): count the attempt before executing, so
        // even an attempt that throws mid-way spends one of the 5.
        prefs.guardReapplyAttemptsThisEpisode = prefs.guardReapplyAttemptsThisEpisode + 1
        // 1.67.0 migration: a grant verified under 1.65.0 (Phone
        // Control wizard) never set watchdogEnabled — adopt it
        // once so boot + toggle semantics match the live grant.
        // After this, turning the watchdog OFF in the UI really
        // does remove app-side self-healing.
        if (WatchdogReapply.hasGrant(applicationContext) &&
            !prefs.watchdogGrantVerified && !prefs.watchdogEnabled
        ) {
            prefs.watchdogGrantVerified = true
            prefs.watchdogEnabled = true
            JarvisStateRepository.addDiagnostic(
                "shizuku", "WATCHDOG_MIGRATED",
                "1.65.0 watchdog grant mila — watchdog ON kar diya (setup tab se band kar sakte ho)."
            )
        }
        if (prefs.watchdogEnabled && WatchdogReapply.hasGrant(applicationContext)) {
            val ok = WatchdogReapply.reapplyOwnService(applicationContext)
            val code = if (isServiceRestart) "GUARD_SERVICE_RESTART" else "GUARD_REAPPLY"
            JarvisStateRepository.addDiagnostic(
                "shizuku", code,
                "Guard re-apply (app-side, watchdog grant): ${if (ok) "OK — Jarvis Accessibility dobara ON" else "FAIL — agle tick par phir try karunga"}"
            )
            if (ok) {
                prefs.guardLastReapplyMs = now
                prefs.guardFirstSeenOffMs = 0L
                if (isServiceRestart) prefs.guardServiceRestartAtMs = now
            }
            return
        }
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) {
            JarvisStateRepository.addDiagnostic(
                "shizuku", "GUARD_DRIFT",
                "Guard re-apply karna tha, lekin Shizuku server down hai — " +
                    "agle tick par phir try karunga."
            )
            // 1.28.5 (NS-6): the guard silently failing every tick
            // is the same diagnostics-only hole — surface it once
            // per day with the fix named.
            ChainFailureSurfacer.surface(
                applicationContext,
                ChainFailureSurfacer.KIND_SHIZUKU_DOWN,
                "Shizuku server band hai",
                "Shizuku server band hai — Shizuku app kholo aur server start karo, " +
                    "warna Accessibility guard kaam nahi karega aur Jarvis screen nahi dekh payega."
            )
            return
        }
        val steps = ShizukuManager.reapplyGuarded(applicationContext)
        val okCount = steps.count { it.ok }
        val code = if (isServiceRestart) "GUARD_SERVICE_RESTART" else "GUARD_REAPPLY"
        JarvisStateRepository.addDiagnostic(
            "shizuku", code,
            "Guard re-apply: $okCount/${steps.size} steps OK " +
                "(${steps.joinToString("; ") { "${it.title}=${if (it.ok) "OK" else "FAIL"}" }})"
        )
        if (steps.isEmpty()) {
            // Nothing was missing by the time the shell ran (the
            // user re-enabled it by hand between check and re-apply)
            // — recovered, clear the first-seen time.
            prefs.guardFirstSeenOffMs = 0L
            return
        }
        if (steps.all { it.ok }) {
            prefs.guardLastReapplyMs = now
            prefs.guardFirstSeenOffMs = 0L
            if (isServiceRestart) prefs.guardServiceRestartAtMs = now
            ShizukuGuard.postReenableNote(applicationContext)
        }
    }

    /**
     * 1.65.0 (Phone Control): helper health on the 15-min tick.
     * Pings the helper and corrects the Phone Control store —
     * a helper that died since the last tick shows as down (the
     * tab never shows a stale "alive"). A restart is NOT
     * attempted here: the FGS re-attach (finishServiceInit)
     * owns restarts, and a worker-driven restart would fight
     * it. Best-effort; a ping failure is a diagnostic, never a
     * crash.
     */
    private fun runHelperHealthTick() {
        val ctx = applicationContext
        val phoneState = PhoneControlStore.load(ctx)
        if (!phoneState.paired) return
        val live = runCatching { HelperProcess.status() }.getOrNull()
        val alive = live?.state == HelperProcess.HelperState.ALIVE
        if (alive == phoneState.helperAlive &&
            (!alive || live?.displayId == phoneState.helperDisplayId)
        ) return
        PhoneControlStore.save(
            ctx,
            phoneState.copy(
                helperAlive = alive,
                helperDisplayId = live?.displayId ?: -1,
                helperTrusted = live?.trusted ?: false
            )
        )
        JarvisStateRepository.addDiagnostic(
            "phone-control", "HELPER_HEALTH",
            if (alive) "Helper alive hai (display ${live?.displayId}, ${if (live?.trusted == true) "trusted" else "DEGRADED"})."
            else "Helper down hai (15-min tick ne dekha) — Phone Control se restart karo."
        )
    }

    /**
     * 1.65.0 (Phone Seats): stale-seat reclaim on the 15-min
     * tick. The engine heartbeats its seat every sense round
     * (PhoneSeats.STALE_SEAT_MS = 15 min, engine-side); this
     * tick covers the case the engine itself is gone: when the
     * FGS is down, NO run can be executing, so any held seat
     * is a ghost — clear it (holder + queue) so the next run
     * is not stuck behind a dead holder. A live FGS means a
     * run may legitimately hold the seat — never cleared here.
     */
    private fun runSeatReclaimTick() {
        val ctx = applicationContext
        val phoneState = PhoneControlStore.load(ctx)
        if (phoneState.seatHolderLabel.isBlank() && phoneState.seatQueueLabels.isEmpty()) return
        if (isForegroundServiceRunning()) return
        PhoneControlStore.save(
            ctx,
            phoneState.copy(seatHolderLabel = "", seatQueueLabels = emptyList())
        )
        JarvisStateRepository.addDiagnostic(
            "phone-control", "SEAT_RECLAIM",
            "Seat reclaim hua — FGS down tha, holder '${phoneState.seatHolderLabel}' dead tha; seat khaali kar di."
        )
    }

    /**
     * 1.28.0 (Batch 8, §4.2): the PROOF-GATED shell FGS restart.
     * Ships DISABLED (`fgsShellRestartEnabled`, default false) —
     * nothing happens unless the user (or a later batch, after
     * phone proof P-K3) turns it on. Only called from the
     * BACKSTOP_DENIED path above.
     */
    private suspend fun tryShellFgsRestart() {
        val prefs = JarvisPreferences(applicationContext)
        if (!prefs.fgsShellRestartEnabled) return
        val ok = runCatching {
            if (ShizukuManager.state.value is ShizukuManager.ShizukuState.Ready) {
                ShizukuManager.restartForegroundServiceViaShell()
            } else {
                false
            }
        }.getOrDefault(false)
        Log.i(TAG, "FGS_RESTART_ATTEMPT ok=$ok")
        JarvisStateRepository.addDiagnostic(
            "shizuku", "FGS_RESTART_ATTEMPT",
            if (ok) {
                "Shell FGS restart OK — service dumpsys me dikh rahi hai."
            } else {
                "Shell FGS restart FAIL — service wapas nahi aayi (phone proof P-K3 dekho)."
            }
        )
    }

    /**
     * G13/A1 (1.30.0): claim due local jobs and hand each command
     * to the FGS via ACTION_TEXT_COMMAND. checkDueJobs() already
     * claimed them (at-most-once) — a denied FGS start here loses
     * that firing (diagnostic names the id so the user can re-say
     * it); it never double-fires.
     */
    private fun fireDueLocalJobs() {
        // 1.34.0 (B3, GEN-1): handoffs from earlier denied starts
        // retry FIRST, before fresh due jobs — a denied firing is
        // never silently lost. One handoff per tick (FIFO) so a
        // stuck queue cannot spam FGS starts.
        val handoff = BackstopWakePolicy.nextRetry(readHandoffs())
        if (handoff != null) {
            val ok = fireOneLocalJob(handoff.jobId, handoff.command)
            writeHandoffs(
                if (ok) BackstopWakePolicy.removeHandoff(readHandoffs(), handoff.jobId)
                else BackstopWakePolicy.addHandoff(readHandoffs(), handoff.jobId, handoff.command)
            )
        }
        val due = LocalScheduler.checkDueJobs(applicationContext)
        for (job in due) {
            fireOneLocalJob(job.id, job.command)
        }
    }

    /** Fire one due job at the FGS. Returns false when the FGS start was denied — the caller persists the handoff (B3). */
    private fun fireOneLocalJob(jobId: String, command: String): Boolean {
        val intent = Intent(applicationContext, JarvisForegroundService::class.java).apply {
            action = JarvisForegroundService.ACTION_TEXT_COMMAND
            putExtra(JarvisForegroundService.EXTRA_COMMAND_TEXT, command)
        }
        val started = runCatching {
            ContextCompat.startForegroundService(applicationContext, intent)
            true
        }.getOrDefault(false)
        if (!started) {
            // 1.34.0 (B3): the job was claimed (at-most-once) — a
            // denied start must NOT lose it. Persist the handoff;
            // the next tick retries it.
            writeHandoffs(
                BackstopWakePolicy.addHandoff(readHandoffs(), jobId, command)
            )
        }
        JarvisStateRepository.addDiagnostic(
            "scheduler",
            if (started) "LOCAL_JOB_FIRED" else "LOCAL_JOB_START_FAILED",
            "job=$jobId — " + if (started) {
                "command FGS ko bheja"
            } else {
                "FGS start deny hua — handoff save kiya, agle tick par retry hoga"
            }
        )
        return started
    }

    /**
     * A4 (1.30.0): trash cleanup — list JarvisTrash/ through the
     * Shizuku shell (the app's own File API cannot see it the same
     * way), plan with FilePower.planTrashCleanup (24 h + 200 MB,
     * oldest first), delete the planned files for real. Entries
     * whose names do not parse as trash names are never deleted
     * (the cleanup cannot age them). A missing trash dir (ls
     * fails) is a clean no-op — nothing was ever trashed.
     */
    private suspend fun runTrashCleanup() {
        val out = ShizukuManager.exec(
            FilePower.listCommand(FilePower.TRASH_DIR), 30_000
        ).getOrNull() ?: return
        val now = System.currentTimeMillis()
        val files = FilePower.parseLsOutput(out).mapNotNull { entry ->
            if (entry.name.contains('/')) return@mapNotNull null
            val trashedAt = FilePower.parseTrashFileName(entry.name) ?: return@mapNotNull null
            FilePower.TrashFile(entry.name, entry.sizeBytes, trashedAt)
        }
        val toDelete = FilePower.planTrashCleanup(files, now)
        for (file in toDelete) {
            val path = "${FilePower.TRASH_DIR}/${file.name}"
            val ok = ShizukuManager.exec(FilePower.deleteCommand(path), 30_000).isSuccess
            if (ok) {
                JarvisStateRepository.addDiagnostic(
                    "trash", "TRASH_CLEANED", "file=${file.name.take(80)}"
                )
            }
        }
    }

    /**
     * T-5 (1.30.0, backstop-tick half): when a plan has sat
     * BLOCKED for a long time (parked 6+ h by its oldest BLOCKED
     * step, else the plan's own updatedAtMs), post ONE re-ask
     * nudge — notification ONLY, via
     * ChainFailureSurfacer.notifyOnly (same once-per-day-per-kind
     * dedupe as surface(), no second chat line: the park itself
     * already posted one). The kind carries the plan id, so each
     * parked plan nudges at most once a day. AWAITING_USER
     * (captcha wait) is NOT nudged here: that wait has its own
     * 60 s countdown card. Plans with no usable timestamp are
     * never nudged (a nudge must prove the park is long, not
     * guess it).
     */
    private fun maybeNudgeBlockedPlan() {
        val plan = runCatching { AgentPlanStore.load(applicationContext) }.getOrNull() ?: return
        if (plan.completed) return
        val blocked = plan.steps.filter { it.state == PlanState.BLOCKED }
        if (blocked.isEmpty()) return
        val parkedAtMs = blocked.mapNotNull { it.updatedAtMs.takeIf { t -> t > 0L } }.minOrNull()
            ?: plan.updatedAtMs.takeIf { it > 0L } ?: return
        if (System.currentTimeMillis() - parkedAtMs < BLOCKED_NUDGE_AFTER_MS) return
        val goal = plan.goal.take(120)
        ChainFailureSurfacer.notifyOnly(
            applicationContext,
            "plan_parked_nudge_${plan.planId}",
            "Jarvis — kaam ruka hua hai",
            "Kaam ruka hua hai — $goal — lambe time se BLOCKED hai. " +
                "App kholo aur batao: aage badhaun ya chhod dun?"
        )
        JarvisStateRepository.addDiagnostic(
            "plan", "BLOCKED_NUDGE",
            "goal=${goal.take(80)} parkedMs=${System.currentTimeMillis() - parkedAtMs}"
        )
    }

    /**
     * 1.36.19 (L3/B1): backstop resume verification. The FGS writes
     * the resume timestamp (FGS_RESUME_RAN) when
     * resumePersistedPlanIfAny runs; this tick compares it with
     * the LAST tick. If the last tick saw pending work and a resume
     * ran since then, the FGS start worked (BACKSTOP_RESUME_OK).
     * If the last tick saw pending work but NO resume ran since,
     * the FGS start or the resume itself did not happen
     * (BACKSTOP_RESUME_MISS) — the next tick retries the start.
     * No verification when the last tick saw no pending work.
     * This tick's pending state is recorded for the next tick.
     *
     * 1.67.0 (S3.2/S3.3): the verdict is the pure
     * [BackstopResumePolicy] — a legitimately deferred resume
     * (S6d marker) records BACKSTOP_RESUME_DEFERRED, never a
     * MISS. On the 3rd consecutive MISS the worker escalates
     * once per day (KIND_RESUME_MISS) — the same notification
     * is the worker-alive "reopen Jarvis" prompt (S5.1).
     */
    private fun verifyResumeRan(pendingNow: Boolean) {
        val prefs = applicationContext.getSharedPreferences(
            BackstopResumeMarkers.PREFS, Context.MODE_PRIVATE
        )
        val lastTickMs = prefs.getLong(BackstopResumeMarkers.BACKSTOP_LAST_TICK_MS, 0L)
        val lastTickHadPending = prefs.getBoolean(BackstopResumeMarkers.BACKSTOP_LAST_TICK_HAD_PENDING, false)
        val resumeRanMs = prefs.getLong(BackstopResumeMarkers.FGS_RESUME_RAN_MS, 0L)
        val deferredMs = prefs.getLong(BackstopResumeMarkers.RESUME_DEFERRED_MS, 0L)
        val streak = prefs.getInt(BackstopResumeMarkers.BACKSTOP_MISS_STREAK, 0)
        val now = System.currentTimeMillis()
        val evaluation = BackstopResumePolicy.evaluate(
            lastTickHadPending = lastTickHadPending,
            lastTickMs = lastTickMs,
            resumeRanMs = resumeRanMs,
            deferredMs = deferredMs,
            streak = streak,
            nowMs = now
        )
        when (val outcome = evaluation.outcome) {
            BackstopResumePolicy.Outcome.NoPending -> Unit
            BackstopResumePolicy.Outcome.Ok -> {
                JarvisStateRepository.addDiagnostic(
                    "backstop", "BACKSTOP_RESUME_OK",
                    "Pichle tick ke pending kaam ke liye resume chala (resumeRanMs=$resumeRanMs, lastTickMs=$lastTickMs)."
                )
            }
            is BackstopResumePolicy.Outcome.Miss -> {
                JarvisStateRepository.addDiagnostic(
                    "backstop", "BACKSTOP_RESUME_MISS",
                    "Pichle tick par pending kaam tha, lekin uske baad koi resume nahi chala — FGS start ya resume nahi hua. Agle tick par dobara try hoga. (lagatar MISS: ${outcome.streak})"
                )
                if (outcome.streak >= BackstopResumePolicy.MISS_ESCALATION_STREAK) {
                    ChainFailureSurfacer.surface(
                        applicationContext,
                        ChainFailureSurfacer.KIND_RESUME_MISS,
                        "Jarvis dobara start nahi ho raha",
                        "Jarvis background me dobara start nahi ho pa raha — app kholo, Jarvis dobara start hoga. " +
                            "Battery exemption bhi check karo (Settings → Battery → Jarvis → Unrestricted), warna band hone ke baad Jarvis wapas nahi aayega."
                    )
                }
            }
            BackstopResumePolicy.Outcome.Deferred -> {
                JarvisStateRepository.addDiagnostic(
                    "backstop", "BACKSTOP_RESUME_DEFERRED",
                    "Pichle tick ka resume deferred tha (task chal raha tha) — MISS nahi mana. Pending kaam aage badh raha hai."
                )
            }
        }
        // The S6d marker is consumed once its interval is judged
        // (Deferred) or once it is stale (older than the last tick).
        val consumeDeferred = deferredMs > 0L &&
            (evaluation.outcome == BackstopResumePolicy.Outcome.Deferred || deferredMs <= lastTickMs)
        val edit = prefs.edit()
            .putLong(BackstopResumeMarkers.BACKSTOP_LAST_TICK_MS, now)
            .putBoolean(BackstopResumeMarkers.BACKSTOP_LAST_TICK_HAD_PENDING, pendingNow)
            .putInt(BackstopResumeMarkers.BACKSTOP_MISS_STREAK, evaluation.newStreak)
        if (consumeDeferred) edit.remove(BackstopResumeMarkers.RESUME_DEFERRED_MS)
        edit.apply()
    }

    /**
     * 1.36.19 (L4/A3): PARKED browser-task re-ask nudge — when a
     * browser task has been PARKED (waiting for the user: OTP /
     * need_info / gated step) for > 1h, post ONE notification
     * asking for the answer. Mirrors maybeNudgeBlockedPlan (6h,
     * plans): the kind carries the task id, so each parked task
     * nudges at most once a day (ChainFailureSurfacer.notifyOnly
     * dedupe). A task that has since resumed / completed / been
     * discarded is never nudged. The age is measured from the
     * last progress (updatedAtMs), not creation.
     */
    private fun maybeNudgeParkedBrowserTask() {
        val tasks = runCatching {
            BrowserTaskStore.decode(JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS))
        }.getOrDefault(emptyList())
        val now = System.currentTimeMillis()
        for (task in tasks) {
            if (task.discarded || task.status != "PARKED") continue
            val parkedAtMs = task.updatedAtMs.takeIf { it > 0L }
                ?: task.createdAtMs.takeIf { it > 0L } ?: continue
            if (now - parkedAtMs < PARKED_NUDGE_AFTER_MS) continue
            val goal = task.goal.take(120)
            ChainFailureSurfacer.notifyOnly(
                applicationContext,
                "browser_task_parked_nudge_${task.taskId}",
                "Jarvis — browser kaam ruka hua hai",
                "Browser kaam ruka hua hai — $goal — jawab ka intezaar hai. App kholo aur batao, phir aage badhunga."
            )
            JarvisStateRepository.addDiagnostic(
                "browser_tasks", "PARKED_TASK_NUDGE",
                "task=${task.taskId} goal=${goal.take(80)} parkedMs=${now - parkedAtMs}"
            )
        }
    }

    /** True when a persisted plan exists with unfinished steps (same rule as resumePersistedPlan) — or when unfinished browser tasks exist (1.34.0 multitask §3.2, A-F1 extension: the backstop also resumes pending browser tasks). */
    private fun hasPendingPlan(): Boolean {
        val plan = runCatching { AgentPlanStore.load(applicationContext) }.getOrNull()
        if (plan != null && !plan.completed) {
            val planPending = plan.steps.any {
                it.state == PlanState.PENDING || it.state == PlanState.RUNNING ||
                    it.state == PlanState.BLOCKED || it.state == PlanState.AWAITING_USER
            }
            if (planPending) return true
        }
        val tasks = runCatching {
            BrowserTaskStore.decode(JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS))
        }.getOrDefault(emptyList())
        return BrowserTaskStore.unfinishedForResumeCard(tasks).isNotEmpty()
    }
}

/** Scheduler for the backstop — enqueue once (KEEP), cancel never (except logout/uninstall paths, none today). */
object JarvisBackstop {
    fun enqueue(context: Context) {
        runCatching {
            // 1.34.0 (B1): the backstop only fires when a network
            // is connected — a tick with no network cannot start
            // the service or sync anything, so it no longer burns
            // a 15-min slot on a guaranteed no-op. Highest-value
            // one-line change in the wake-parity set.
            val request = PeriodicWorkRequestBuilder<JarvisBackstopWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(
                    JarvisBackstopWorker.UNIQUE_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
        }.onFailure { e ->
            Log.w("JarvisBackstop", "enqueue failed: ${e.message}")
        }
    }
}
