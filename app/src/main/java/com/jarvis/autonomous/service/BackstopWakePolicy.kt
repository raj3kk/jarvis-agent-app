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
 *   `setForeground` in `JarvisBackstopWorker.doWork` before handing
 *   jobs to the FGS — in the SAFE form only. The 1.23.0 crash
 *   context was re-checked FIRST (see below); the safe form is
 *   the one WhopClip ships: an UNTYPED ForegroundInfo
 *   (2-arg constructor, type defaults to NONE = 0).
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
 * inside the service). The fix then was removal. The safe
 * re-introduction is the untyped ForegroundInfo: type 0 IS a
 * subset of the manifest's 0, so no IllegalArgumentException can
 * fire on that check. WhopClip's PollWorker ships exactly this
 * (`ForegroundInfo(PollService.NOTIF_ID, notif)`, 2-arg) in
 * production. B4 therefore uses the 2-arg constructor and NEVER
 * passes a foregroundServiceType. The call stays inside
 * runCatching as belt-and-braces (it guards the async-call side,
 * not the promotion side — the promotion side is guarded by the
 * untyped ForegroundInfo itself).
 */
object BackstopWakePolicy {
    /** B1: the backstop request carries NetworkType.CONNECTED. */
    const val NETWORK_CONSTRAINT_CONNECTED = true

    /** B2: fall back to an expedited worker when the boot/update FGS start was denied. */
    fun shouldFallbackToExpeditedWorker(fgsStartThrew: Boolean, autoStartOn: Boolean): Boolean =
        fgsStartThrew && autoStartOn

    /**
     * B4 safe form: the ForegroundInfo type passed to
     * setForeground. 0 = FOREGROUND_SERVICE_TYPE_NONE (the 2-arg
     * ForegroundInfo constructor default). NEVER SPECIAL_USE
     * (0x40000000) — that is the 1.23.0 launch crash (see the
     * file docstring). The test pins this to 0.
     */
    const val FOREGROUND_INFO_TYPE_SAFE = 0

    fun foregroundInfoType(): Int = FOREGROUND_INFO_TYPE_SAFE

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
