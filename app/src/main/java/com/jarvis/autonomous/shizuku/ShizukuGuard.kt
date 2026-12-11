package com.jarvis.autonomous.shizuku

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationCompat
import com.jarvis.autonomous.R
import com.jarvis.autonomous.service.JarvisAccessibilityService

/**
 * 1.28.0 (Batch 8 — Shizuku Always-On guard, spec §3).
 *
 * The guard keeps Jarvis's Accessibility service enabled WITHOUT
 * fighting the user when *he* turns it off on purpose. Two layers:
 *
 * 1. [decide] — PURE decision logic, unit-testable, no Android API:
 *    the two-tick rule (first sight of OFF only records the time,
 *    re-apply only if still OFF at the next tick), the anti-fight
 *    rule (OFF again within 24 h of a guard re-apply → the guard
 *    pauses itself for 24 h), and the 1/hour rate cap.
 * 2. [checkAppSide] — the thin Android wrapper: the setting string
 *    + [AccessibilityManager.getEnabledAccessibilityServiceList]
 *    (+ the service's own `instance`, same as MainActivity's
 *    `isAccessibilityServiceEnabled`). App-side only — NEVER shell,
 *    so the parent can call it from `MainActivity.onResume`.
 *
 * The shell WRITE (re-apply) lives in
 * [ShizukuManager.reapplyGuarded]; the 15-min watchdog tick that
 * calls [decide] and acts on it lives in
 * [JarvisBackstopWorker][com.jarvis.autonomous.service.JarvisBackstopWorker].
 * This file never binds Shizuku and never runs a shell command.
 */
object ShizukuGuard {

    /** One re-apply per hour at most, even if the service keeps dying. */
    const val REAPPLY_MIN_INTERVAL_MS = 3_600_000L

    /** OFF again this soon after a guard re-apply = the user fighting the guard. */
    const val ANTI_FIGHT_WINDOW_MS = 24L * 3_600_000L

    /** How long the guard pauses itself after an anti-fight trigger. */
    const val PAUSE_MS = 24L * 3_600_000L

    /** Max re-apply attempts per guard episode (1.67.0 S1.6). */
    const val MAX_REAPPLY_ATTEMPTS_PER_EPISODE = 5

    /** Notification id for the visible re-enable note (§3.3). */
    const val GUARD_NOTE_NOTIFICATION_ID = 9001

    /** Visible re-enable note, in Hinglish (§3.3 — exact wording). */
    const val GUARD_REENABLE_NOTE =
        "Accessibility band ho gaya tha — Guard ne dobara ON kar diya. " +
            "Band rakhna ho to Guard band karo."

    /** Visible paused note, in Hinglish (§3.3 — exact wording). */
    const val GUARD_PAUSED_NOTE =
        "Tumne do baar band kiya — Guard 24 ghante ke liye ruk gaya hai. " +
            "Dobara ON karna ho to Guard ON karo."

    enum class GuardState {
        /** Setting ON and the service is running. */
        OK,

        /** The setting no longer lists Jarvis. */
        SETTING_OFF,

        /** Setting ON but the service is not in the enabled list. */
        SERVICE_ABSENT,

        /** Anti-fight pause (the user turned it off twice). */
        PAUSED
    }

    /** Everything [decide] needs — all plain values, no Android types. */
    data class GuardInputs(
        val settingOn: Boolean,
        val serviceRunning: Boolean,
        val guardEnabled: Boolean,
        val nowMs: Long,
        /** 0 = OFF never seen (or cleared after recovery). */
        val firstSeenOffMs: Long,
        /** 0 = the guard never re-applied. */
        val lastReapplyMs: Long,
        /** 0 = not paused. */
        val pausedUntilMs: Long,
        /** 0 = no §3.4 service-restart re-apply yet. */
        val serviceRestartAtMs: Long,
        // 1.65.0 (watchdog bootstrap) + 1.67.0 (S1.5): true when
        // the app holds the WRITE_SECURE_SETTINGS grant (verified
        // by read-back). The DECISION is transport-agnostic — the
        // grant selects the EXECUTOR in the worker (app-side
        // WatchdogReapply, works with Shizuku DOWN, vs the Shizuku
        // shell path), not whether to re-apply.
        val grantHeld: Boolean = false,
        /**
         * 1.67.0 (S1.6): re-apply attempts already made in this
         * episode. At [MAX_REAPPLY_ATTEMPTS_PER_EPISODE] the guard
         * stops and returns [GuardDecision.EpisodeExhausted]
         * instead of another re-apply.
         */
        val attemptCountThisEpisode: Int = 0
    )

    sealed interface GuardDecision {
        /** Nothing to do (and nothing to remember). */
        data object NoAction : GuardDecision

        /** Back to OK — clear the recorded first-seen-OFF time. */
        data object ClearFirstSeen : GuardDecision

        /** First sight of OFF/absent — record the time, write nothing. */
        data class RecordFirstSeen(val nowMs: Long) : GuardDecision

        /** Second consecutive tick still OFF — re-apply the setting. */
        data object ReapplyAccessibility : GuardDecision

        /** Setting ON but service absent for two ticks — re-apply the setting (§3.4). */
        data object ReapplyServiceRestart : GuardDecision

        /** The user turned it off again within 24 h of a re-apply — pause. */
        data class Pause(val untilMs: Long) : GuardDecision

        /**
         * 1.67.0 (S1.6): this episode already spent its
         * [MAX_REAPPLY_ATTEMPTS_PER_EPISODE] re-apply attempts
         * and the setting is still OFF/absent. The worker ends
         * the episode (posts the once-per-day
         * `KIND_WATCHDOG_EXHAUSTED` notice with the Settings
         * deep-link fallback) and starts a fresh episode on the
         * next OFF sight — it never tight-loops.
         */
        data object EpisodeExhausted : GuardDecision

        /** Service still absent after a §3.4 restart re-apply — stop retrying (§3.4). */
        data object ServiceAbsentUnrecoverable : GuardDecision
    }

    /**
     * The pure guard decision (§3.3 + §3.4). Order matters:
     * disabled/paused first, then the happy path, then the OFF
     * path (anti-fight → two-tick → rate cap → re-apply), then the
     * service-absent path (already-restarted → two-tick → rate cap
     * → restart re-apply). Never writes anything itself — the
     * caller persists what the decision names.
     */
    fun decide(i: GuardInputs): GuardDecision {
        if (!i.guardEnabled) return GuardDecision.NoAction
        if (i.pausedUntilMs > 0L && i.nowMs < i.pausedUntilMs) {
            return GuardDecision.NoAction
        }
        if (i.settingOn && i.serviceRunning) {
            return if (i.firstSeenOffMs != 0L) GuardDecision.ClearFirstSeen
            else GuardDecision.NoAction
        }
        if (!i.settingOn) {
            // Anti-fight: the OFF state was first seen after a guard
            // re-apply, less than 24 h later — the user is turning
            // it off on purpose. Pause instead of re-applying.
            if (i.lastReapplyMs > 0L && i.firstSeenOffMs > i.lastReapplyMs &&
                i.firstSeenOffMs - i.lastReapplyMs < ANTI_FIGHT_WINDOW_MS
            ) {
                return GuardDecision.Pause(i.nowMs + PAUSE_MS)
            }
            // Two-tick rule: first sight only records the time.
            if (i.firstSeenOffMs == 0L) return GuardDecision.RecordFirstSeen(i.nowMs)
            // Rate cap: at most one re-apply per hour.
            if (i.lastReapplyMs > 0L && i.nowMs - i.lastReapplyMs < REAPPLY_MIN_INTERVAL_MS) {
                return GuardDecision.NoAction
            }
            // 1.67.0 (S1.6): episode cap — 5 attempts spent, still
            // OFF. No tight retry loop; the worker ends the episode.
            if (i.attemptCountThisEpisode >= MAX_REAPPLY_ATTEMPTS_PER_EPISODE) {
                return GuardDecision.EpisodeExhausted
            }
            return GuardDecision.ReapplyAccessibility
        }
        // Setting ON but the service is absent (§3.4): Android
        // normally restarts a bound accessibility service by
        // itself, so the guard only re-applies the setting after
        // two consecutive ticks — and if the service STILL does
        // not come back after that one restart re-apply, it stops
        // retrying (no infinite loop). A LATER absence is a new
        // episode (firstSeenOffMs > serviceRestartAtMs) and may
        // re-apply again.
        if (i.serviceRestartAtMs > 0L && i.firstSeenOffMs != 0L &&
            i.serviceRestartAtMs >= i.firstSeenOffMs
        ) {
            return GuardDecision.ServiceAbsentUnrecoverable
        }
        if (i.firstSeenOffMs == 0L) return GuardDecision.RecordFirstSeen(i.nowMs)
        if (i.lastReapplyMs > 0L && i.nowMs - i.lastReapplyMs < REAPPLY_MIN_INTERVAL_MS) {
            return GuardDecision.NoAction
        }
        // 1.67.0 (S1.6): episode cap — same rule as the OFF path.
        if (i.attemptCountThisEpisode >= MAX_REAPPLY_ATTEMPTS_PER_EPISODE) {
            return GuardDecision.EpisodeExhausted
        }
        return GuardDecision.ReapplyServiceRestart
    }

    /** App-side check result (no shell, no prefs writes). */
    data class GuardCheck(
        val state: GuardState,
        val settingOn: Boolean,
        val serviceRunning: Boolean
    )

    /**
     * The ONE public entry point for the parent to call from
     * `MainActivity.onResume`: app-side check only, no shell, no
     * writes. [pausedUntilMs] is optional — pass the guard pref
     * when the caller has it; without it the state is never PAUSED.
     */
    fun checkAppSide(
        context: Context,
        pausedUntilMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): GuardCheck {
        val expectedComponent =
            "${context.packageName}/${JarvisAccessibilityService::class.java.canonicalName}"
        // Same reading as MainActivity.isAccessibilityServiceEnabled:
        // the setting string contains the component, OR the service
        // instance is alive.
        val enabledServices = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull()
        val settingOn = (enabledServices?.contains(expectedComponent, ignoreCase = true) == true) ||
            JarvisAccessibilityService.instance != null
        val serviceRunning = runCatching {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
                as? AccessibilityManager
            val listed = am?.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK
            ).orEmpty().any { it.id.equals(expectedComponent, ignoreCase = true) }
            listed || JarvisAccessibilityService.instance != null
        }.getOrDefault(JarvisAccessibilityService.instance != null)
        val state = when {
            pausedUntilMs > 0L && nowMs < pausedUntilMs -> GuardState.PAUSED
            !settingOn -> GuardState.SETTING_OFF
            !serviceRunning -> GuardState.SERVICE_ABSENT
            else -> GuardState.OK
        }
        return GuardCheck(state, settingOn, serviceRunning)
    }

    /**
     * The visible re-enable note (§3.3): a notification on its own
     * channel (the foreground service owns its channel; the guard
     * must not depend on the service running to post this) + the
     * Shizuku card line, which the card renders from
     * `guardLastReapplyMs`. Best-effort: without
     * POST_NOTIFICATIONS the post throws and is swallowed — the
     * card line + the GUARD_REAPPLY diagnostic still record it.
     */
    fun postReenableNote(context: Context) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    "jarvis_guard_channel",
                    "Jarvis Guard",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Accessibility guard ne dobara ON kiya — visible note"
                }
                nm.createNotificationChannel(channel)
            }
            val notification = NotificationCompat.Builder(context, "jarvis_guard_channel")
                .setSmallIcon(R.drawable.ic_jarvis_core)
                .setContentTitle("Jarvis Guard")
                .setContentText(GUARD_REENABLE_NOTE)
                .setStyle(NotificationCompat.BigTextStyle().bigText(GUARD_REENABLE_NOTE))
                .setAutoCancel(true)
                .build()
            nm.notify(GUARD_NOTE_NOTIFICATION_ID, notification)
        }
    }
}
