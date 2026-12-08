package com.jarvis.autonomous.service

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.34.0-PRO (vc 79) — Backstop wake-parity policy (B1–B4, design
 * §7 of BROWSER_BACKGROUND_NOACCESS_ROOTCAUSE_2026-12-07).
 *
 * Pure Kotlin + org.json — zero Android imports — so the decisions
 * unit-test on a plain JVM. The Android call sites live in
 * JarvisBackstopWorker / JarvisBackstop / BootCompletedReceiver;
 * this file owns the decisions and the durable handoff shape.
 *
 * - B1 — backstop `NetworkType.CONNECTED` constraint (WhopClip W2
 *   parity; one-line change in `JarvisBackstop.enqueue`). Highest
 *   value per line: net-return becomes a wake event.
 *   ([NETWORK_CONSTRAINT_CONNECTED] is the policy flag the enqueue
 *   call site honours; the test pins it true.)
 * - B2 — boot/update fallback to an expedited worker (WhopClip W3
 *   parity in `BootCompletedReceiver`): if `startForegroundService`
 *   throws / is denied, enqueue an expedited one-time
 *   `JarvisBackstopWorker` run. Covers the Android 12+ boot block.
 * - B3 — GEN-1 fix: never lose a due-job firing on a denied FGS
 *   start — queue the handoff (persist the intent) and retry it on
 *   the next tick / successful start instead of dropping it. The
 *   handoff list is a small JSON array in SharedPreferences
 *   ("jarvis_due_job_handoffs"); the worker retries the oldest
 *   first, then runs the normal due-check.
 * - B4 — foreground worker for the backstop (WhopClip W4 parity):
 *   REMOVED in 1.36.6 (see the 1.36.6 note below). The worker
 *   never promotes itself to foreground.
 *
 * 1.23.0 crash, re-checked (work/1.23.0/BUILD_NOTES.md): the
 * crasher was NOT setForeground itself — it was the
 * ForegroundInfo carrying `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`
 * (0x40000000) on SDK >= Q while WorkManager's
 * SystemForegroundService declares NO foregroundServiceType in
 * the manifest (0x00000000). The system checks
 * (0x40000000 & 0x00000000) != 0x40000000 → IllegalArgumentException
 * on the main thread, inside SystemForegroundService.startForeground
 * — NOT catchable by the worker's runCatching around the
 * setForegroundAsync call (the promotion happens asynchronously
 * inside the service). The fix then was removal.
 *
 * 1.36.6 (B4 withdrawn): the 1.34.0 re-introduction used the
 * untyped ForegroundInfo (type NONE = 0) on the theory that
 * "type 0 IS a subset of the manifest's 0, so no
 * IllegalArgumentException can fire". True about the OLD
 * subset check — and it tripped the NEW API-34 check instead:
 * starting an FGS with type NONE is prohibited on targetSdk
 * 34 (InvalidForegroundServiceTypeException, "Starting FGS
 * with type none ... has been prohibited"), thrown
 * asynchronously inside SystemForegroundService on the main
 * thread, uncatchable — and it killed the app at launch 4
 * times on 2026-12-08. No valid type exists for this
 * promotion (non-zero fails the subset check; zero fails
 * the none check), so the worker never promotes. The
 * WhopClip-parity claim is withdrawn: WhopClip ships the
 * same form on the same stack (work-runtime 2.9.0,
 * targetSdk 34), which proves it runs, not that it is safe.
 */
object BackstopWakePolicy {
    /** B1: the backstop request carries NetworkType.CONNECTED. */
    const val NETWORK_CONSTRAINT_CONNECTED = true

    /** B2: fall back to an expedited worker when the boot/update FGS start was denied. */
    fun shouldFallbackToExpeditedWorker(fgsStartThrew: Boolean, autoStartOn: Boolean): Boolean =
        fgsStartThrew && autoStartOn

    /**
     * 1.36.6: the backstop worker must NEVER promote itself to
     * foreground. On targetSdk 34 + WorkManager 2.9.0 (whose
     * SystemForegroundService declares NO foregroundServiceType)
     * no valid promotion type exists: any non-zero type fails
     * the subset check against the manifest's 0, and type 0
     * fails the API-34 none-prohibition — which crashed the app
     * at launch 4 times on 2026-12-08. The worker runs as a
     * plain periodic worker (1.23.0 form); B3 handoffs still
     * protect due jobs. The test pins this false.
     */
    const val WORKER_FOREGROUND_PROMOTION_ALLOWED = false

    // ---- B3: persisted due-job handoffs (GEN-1 fix) ----

    /** One lost firing: a due local job whose FGS handoff was denied. */
    data class DueJobHandoff(
        val jobId: String,
        val command: String,
        val firstFailedAtMs: Long,
        val attempts: Int = 1
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("jobId", jobId)
            put("command", command)
            put("firstFailedAtMs", firstFailedAtMs)
            put("attempts", attempts)
        }

        companion object {
            fun fromJson(obj: JSONObject?): DueJobHandoff? {
                if (obj == null) return null
                return try {
                    DueJobHandoff(
                        jobId = obj.optString("jobId", ""),
                        command = obj.optString("command", ""),
                        firstFailedAtMs = obj.optLong("firstFailedAtMs", 0L),
                        attempts = obj.optInt("attempts", 1)
                    ).takeIf { it.jobId.isNotBlank() && it.command.isNotBlank() }
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    /** Cap: handoffs older than this are dropped, never retried forever (7 days). */
    const val HANDOFF_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    fun encodeHandoffs(handoffs: List<DueJobHandoff>): String =
        JSONArray(handoffs.map { it.toJson() }).toString()

    fun decodeHandoffs(raw: String?): List<DueJobHandoff> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<DueJobHandoff>()
            for (i in 0 until arr.length()) {
                DueJobHandoff.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Add a failed handoff (dedupe by jobId — a re-failure bumps attempts, never duplicates). */
    fun addHandoff(
        existing: List<DueJobHandoff>,
        jobId: String,
        command: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<DueJobHandoff> {
        val prev = existing.firstOrNull { it.jobId == jobId }
        val updated = if (prev != null) {
            prev.copy(command = command, attempts = prev.attempts + 1)
        } else {
            DueJobHandoff(jobId, command, nowMs, 1)
        }
        return (existing.filterNot { it.jobId == jobId } + updated)
            .filter { nowMs - it.firstFailedAtMs <= HANDOFF_MAX_AGE_MS }
    }

    /** Oldest retryable handoff first (FIFO). Null when nothing is pending. */
    fun nextRetry(handoffs: List<DueJobHandoff>, nowMs: Long = System.currentTimeMillis()): DueJobHandoff? =
        handoffs.filter { nowMs - it.firstFailedAtMs <= HANDOFF_MAX_AGE_MS }
            .minByOrNull { it.firstFailedAtMs }

    /** Remove a handoff after a successful retry (or a successful FGS start). */
    fun removeHandoff(handoffs: List<DueJobHandoff>, jobId: String): List<DueJobHandoff> =
        handoffs.filterNot { it.jobId == jobId }
}
