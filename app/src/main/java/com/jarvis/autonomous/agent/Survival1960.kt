package com.jarvis.autonomous.agent

/**
 * 1.96.0-PRO (vc161) — survive har condition (user 2026-12-12:
 * "fail hoga to kaise react karega, stuck ya jo-jo ho sakta
 * hai sab handle; kaam ruke nahi, har solution ke saath aage
 * badhe").
 *
 * Before this, survival lived in fragments (TaskJournal
 * resume, Backstop, BrowserTaskAutoResume, ChainFailure
 * Surfacer, TaskBudget) with no single condition -> solution
 * table, so some conditions (quota, site-block, wrong answer,
 * subagent stuck/dead, partial-work redo) had no clean ladder.
 *
 * This is that table, pure Kotlin: classify any failure into
 * one [Condition], then [decide] returns the next step of its
 * ladder — retry with backoff, switch route/model, degrade,
 * park (wait user / network / quota reset) with ONE clean
 * user line, auto-resume. Park is never a terminal fail; work
 * stops only on user stop or an unsafe step. Captcha stays
 * human-only (SL-4), OTP/password never in chat (SL-15),
 * payment always the user's, irreversible steps are never
 * auto-redone after a crash/partial run.
 */
object Survival1960 {

    enum class Condition {
        FAIL_GENERIC, STUCK_NO_PROGRESS, TIMEOUT, CRASH_PROCESS,
        NETWORK_GONE, QUOTA_EXHAUSTED, PERMISSION_MISSING,
        SITE_BLOCKED, CAPTCHA, LOGIN_WALL, OTP_NEEDED,
        PAYMENT_GATE, WRONG_ANSWER, EMPTY_ANSWER,
        SUBAGENT_STUCK, SUBAGENT_DEAD, PHONE_KILL, PHONE_RESTART,
        PARTIAL_WORK, MODEL_BUSY_429, MODEL_503, TOOL_ERROR,
        STORAGE_FULL, BATTERY_LOW, USER_PAUSE, DUPLICATE_LOOP
    }

    enum class NextAction {
        RETRY_BACKOFF, SWITCH_ROUTE, SWITCH_MODEL, DEGRADE_OFFLINE,
        PARK_WAIT_USER, PARK_WAIT_NETWORK, PARK_WAIT_RESET,
        RESUME_FROM_JOURNAL, ASK_USER_ONCE, HANDOFF_HUD,
        VERIFY_THEN_REDO, RESTART_SUBAGENT, DO_IT_SELF,
        STOP_SAFE
    }

    data class Decision(
        val condition: Condition,
        val action: NextAction,
        /** Wait before the next attempt (0 = now / parked). */
        val delayMs: Long,
        val attempt: Int,
        /** One clean Hinglish line for chat+speech, "" = silent
         *  (background retry the user need not hear about). */
        val userLine: String,
        /** Why parked, "" when not parked. */
        val parkReason: String,
        /** True when this must never end as terminal FAILED. */
        val neverTerminal: Boolean = true
    )

    /** Classify a failure from its text / HTTP code. */
    fun classify(text: String, httpCode: Int = 0): Condition {
        val t = text.lowercase()
        return when {
            httpCode == 429 || "429" in t || "rate limit" in t ||
                "too many requests" in t -> Condition.MODEL_BUSY_429
            httpCode == 503 || "503" in t || "high demand" in t ||
                "service unavailable" in t -> Condition.MODEL_503
            "quota" in t || "limit khatm" in t || "credits" in t &&
                "khatm" in t -> Condition.QUOTA_EXHAUSTED
            "captcha" in t -> Condition.CAPTCHA
            "otp" in t -> Condition.OTP_NEEDED
            "payment" in t || "pay karo" in t || "upi pin" in t ->
                Condition.PAYMENT_GATE
            "login" in t && ("wall" in t || "chahiye" in t || "karna" in t) ->
                Condition.LOGIN_WALL
            httpCode == 403 || "403" in t || "blocked" in t ||
                "access denied" in t -> Condition.SITE_BLOCKED
            "permission" in t || "accessibility band" in t ||
                "not granted" in t -> Condition.PERMISSION_MISSING
            "network" in t || "no internet" in t || "offline" in t ||
                "unknownhost" in t || "connection" in t && "fail" in t ->
                Condition.NETWORK_GONE
            "timeout" in t || "timed out" in t -> Condition.TIMEOUT
            "storage" in t || "no space" in t -> Condition.STORAGE_FULL
            "battery" in t && ("low" in t || "kam" in t) -> Condition.BATTERY_LOW
            "subagent" in t && ("stuck" in t || "atka" in t) ->
                Condition.SUBAGENT_STUCK
            "subagent" in t && ("dead" in t || "mara" in t || "fail" in t) ->
                Condition.SUBAGENT_DEAD
            "crash" in t || "process kill" in t -> Condition.CRASH_PROCESS
            "restart" in t || "reboot" in t -> Condition.PHONE_RESTART
            "partial" in t || "aadha" in t -> Condition.PARTIAL_WORK
            "empty" in t || "khaali jawab" in t -> Condition.EMPTY_ANSWER
            "galat" in t || "wrong" in t -> Condition.WRONG_ANSWER
            "stuck" in t || "atka" in t -> Condition.STUCK_NO_PROGRESS
            "duplicate" in t || "loop" in t -> Condition.DUPLICATE_LOOP
            "tool" in t && "fail" in t -> Condition.TOOL_ERROR
            "pause" in t || "ruko" in t && "user" in t -> Condition.USER_PAUSE
            else -> Condition.FAIL_GENERIC
        }
    }

    /** Exponential backoff with deterministic jitter, capped. */
    fun backoffMs(attempt: Int, seed: Long = 0L): Long {
        val base = when {
            attempt <= 0 -> 2_000L
            attempt == 1 -> 5_000L
            attempt == 2 -> 15_000L
            attempt == 3 -> 45_000L
            attempt == 4 -> 120_000L
            else -> 300_000L
        }
        val jitter = if (seed == 0L) 0L else (seed % 1000L).let { if (it < 0) -it else it }
        return base + jitter
    }

    /**
     * The ladder. [attempt] = failures so far for this step,
     * [hasProgress] = some work already done (keep it, resume
     * from there), [networkUp] / [userPresent] gate parking.
     * Early retries are silent (background); the user hears one
     * clean line when the route changes or work parks.
     */
    fun decide(
        condition: Condition,
        attempt: Int = 0,
        hasProgress: Boolean = false,
        networkUp: Boolean = true,
        userPresent: Boolean = true
    ): Decision {
        fun d(action: NextAction, delay: Long = 0L, line: String = "",
              park: String = "") =
            Decision(condition, action, delay, attempt, line, park)
        return when (condition) {
            Condition.USER_PAUSE ->
                d(NextAction.STOP_SAFE, line = "Theek hai bhai, kaam yahin rok diya — bolo to wahin se aage badha dunga.")
            Condition.CAPTCHA ->
                d(NextAction.HANDOFF_HUD,
                    line = "Bhai, captcha aa gaya hai — screen par ek baar tum solve kar do, phir main khud aage badh jaunga.",
                    park = "captcha-human-only")
            Condition.OTP_NEEDED ->
                d(NextAction.PARK_WAIT_USER,
                    line = "Bhai, OTP wala step aa gaya hai — page par khud daal do, chat me kabhi mat bhejo. Baaki kaam main sambhal lunga.",
                    park = "otp-user-entry")
            Condition.PAYMENT_GATE ->
                d(NextAction.PARK_WAIT_USER,
                    line = "Bhai, payment wala step tumhara hai — amount check karke khud pay kar do, uske baad main aage ka kaam kar dunga.",
                    park = "payment-user-only")
            Condition.LOGIN_WALL ->
                d(NextAction.HANDOFF_HUD,
                    line = "Bhai, login chahiye — login wala step tumhare saamne aayega, login kar do ya vault se bhar dunga, phir kaam aage badhega.",
                    park = "login-wall")
            Condition.PERMISSION_MISSING ->
                d(NextAction.ASK_USER_ONCE,
                    line = "Bhai, ek permission band hai isliye ye step atka hai — setting khol raha hoon, on kar do to main wahin se aage badh jaunga. Baaki kaam chal raha hai.",
                    park = "permission-missing")
            Condition.SITE_BLOCKED -> when {
                attempt < 1 -> d(NextAction.RETRY_BACKOFF, backoffMs(attempt))
                attempt < 2 -> d(NextAction.SWITCH_ROUTE,
                    line = "Bhai, site ne rok lagayi hai — doosre tareeke se koshish kar raha hoon, bypass nahi karunga.")
                else -> d(NextAction.HANDOFF_HUD,
                    line = "Bhai, site abhi khulne nahi de rahi — page tumhare saamne rakh diya hai, khul jaye to bolo, main wahin se aage badh jaunga.",
                    park = "site-blocked")
            }
            Condition.NETWORK_GONE -> when {
                !networkUp -> d(NextAction.PARK_WAIT_NETWORK,
                    line = "Bhai, internet gaya hai — kaam save kar liya hai, net aate hi main khud wahin se aage badh jaunga.",
                    park = "network-gone")
                attempt < 3 -> d(NextAction.RETRY_BACKOFF, backoffMs(attempt))
                else -> d(NextAction.DEGRADE_OFFLINE,
                    line = "Bhai, net kamzor hai — jo kaam bina net ho sakta hai wo kar raha hoon, baaki net aate hi pura kar dunga.",
                    park = "network-weak")
            }
            Condition.QUOTA_EXHAUSTED -> when {
                attempt < 1 -> d(NextAction.SWITCH_MODEL,
                    line = "Bhai, ek model ki limit khatm ho gayi — doosre se kaam aage badha raha hoon.")
                else -> d(NextAction.PARK_WAIT_RESET,
                    line = "Bhai, aaj ki AI limit khatm ho gayi hai — kaam save hai, limit reset hote hi main khud pura kar dunga. Bina AI wala kaam abhi bhi kar sakta hoon.",
                    park = "quota-reset")
            }
            Condition.MODEL_BUSY_429, Condition.MODEL_503,
            Condition.TIMEOUT, Condition.TOOL_ERROR,
            Condition.FAIL_GENERIC -> when {
                attempt < 2 -> d(NextAction.RETRY_BACKOFF, backoffMs(attempt))
                attempt < 4 -> d(NextAction.SWITCH_ROUTE,
                    line = "Bhai, ek tareeka atka hai — doosre tareeke se koshish kar raha hoon.")
                attempt < 6 -> d(NextAction.SWITCH_MODEL, backoffMs(attempt),
                    line = "Bhai, model busy hai — doosre model se kaam aage badha raha hoon.")
                else -> d(NextAction.PARK_WAIT_NETWORK, backoffMs(attempt),
                    line = "Bhai, ye step baar-baar atka hai — kaam save kar liya hai, thodi der me main khud dobara koshish karunga, tumhe dobara bolne ki zaroorat nahi.",
                    park = "retry-later")
            }
            Condition.STUCK_NO_PROGRESS -> when {
                attempt < 1 -> d(NextAction.RETRY_BACKOFF, 0L)
                attempt < 2 -> d(NextAction.SWITCH_ROUTE,
                    line = "Bhai, ek jagah atka tha — doosre tareeke se aage badh raha hoon.")
                else -> d(NextAction.PARK_WAIT_USER,
                    line = "Bhai, ye kaam ek jagah atka hai aur aage nahi badh raha — jo ho gaya hai wo save hai. Bolo to doosre tareeke se shuru karun ya yahin rok dun?",
                    park = "stuck-ask-user")
            }
            Condition.SUBAGENT_STUCK -> when {
                attempt < 1 -> d(NextAction.RETRY_BACKOFF, 0L)
                attempt < 2 -> d(NextAction.RESTART_SUBAGENT)
                else -> d(NextAction.DO_IT_SELF,
                    line = "Bhai, helper atka tha — ab main khud ye kaam kar raha hoon.")
            }
            Condition.SUBAGENT_DEAD -> when {
                attempt < 1 -> d(NextAction.RESTART_SUBAGENT)
                else -> d(NextAction.DO_IT_SELF,
                    line = "Bhai, helper band ho gaya tha — kaam main khud aage badha raha hoon, kuch ruka nahi hai.")
            }
            Condition.CRASH_PROCESS, Condition.PHONE_KILL,
            Condition.PHONE_RESTART, Condition.PARTIAL_WORK ->
                d(NextAction.RESUME_FROM_JOURNAL,
                    line = if (hasProgress)
                        "Bhai, beech me band ho gaya tha — jo kaam ho gaya tha wo save hai, wahin se aage badha raha hoon."
                    else "Bhai, beech me band ho gaya tha — kaam dobara shuru kar raha hoon.")
            Condition.WRONG_ANSWER -> when {
                attempt < 1 -> d(NextAction.VERIFY_THEN_REDO)
                attempt < 2 -> d(NextAction.SWITCH_ROUTE,
                    line = "Bhai, pichla jawab pakka nahi tha — dobara check karke sahi jawab la raha hoon.")
                else -> d(NextAction.ASK_USER_ONCE,
                    line = "Bhai, iska pakka jawab abhi nahi mil raha — jo mila hai wo bata raha hoon, pakka na samajhna. Aur detail do to dobara dhoondhta hoon.",
                    park = "wrong-answer-unverified")
            }
            Condition.EMPTY_ANSWER -> when {
                attempt < 2 -> d(NextAction.RETRY_BACKOFF, backoffMs(attempt))
                else -> d(NextAction.SWITCH_MODEL,
                    line = "Bhai, jawab khaali aa raha tha — doosre tareeke se la raha hoon.")
            }
            Condition.STORAGE_FULL ->
                d(NextAction.PARK_WAIT_USER,
                    line = "Bhai, phone ki jagah bhar gayi hai — kuch jagah khaali kar do, kaam save hai aur wahin se aage badhega.",
                    park = "storage-full")
            Condition.BATTERY_LOW ->
                d(NextAction.DEGRADE_OFFLINE,
                    line = "Bhai, battery kam hai — bhaari kaam rok kar halka kaam kar raha hoon, charge lagao to pura kaam aage badha dunga.",
                    park = "battery-low")
            Condition.DUPLICATE_LOOP ->
                d(NextAction.SWITCH_ROUTE,
                    line = "Bhai, wahi step dohra raha tha — rok kar doosre tareeke se aage badh raha hoon.")
        }
    }

    enum class StuckLevel { NONE, NUDGE, RESTART, SWITCH, PARK_ASK }

    /** Heartbeat ladder: no progress -> nudge/restart/switch/park. */
    fun stuckLevel(lastProgressMs: Long, nowMs: Long): StuckLevel {
        if (lastProgressMs <= 0L) return StuckLevel.NONE
        val idle = nowMs - lastProgressMs
        return when {
            idle < 60_000L -> StuckLevel.NONE
            idle < 180_000L -> StuckLevel.NUDGE
            idle < 300_000L -> StuckLevel.RESTART
            idle < 600_000L -> StuckLevel.SWITCH
            else -> StuckLevel.PARK_ASK
        }
    }

    enum class ResumeStep { SKIP_DONE, DO_PENDING, VERIFY_ASK_USER }

    /**
     * Partial-work resume: done steps never redo, pending steps
     * run, irreversible pending steps (payment/send/post) are
     * verified with the user first — never auto-redone.
     */
    fun resumePlan(
        doneSteps: List<String>,
        pendingSteps: List<String>,
        irreversibleSteps: Set<String>
    ): List<Pair<String, ResumeStep>> =
        doneSteps.map { it to ResumeStep.SKIP_DONE } +
            pendingSteps.map {
                it to if (it in irreversibleSteps) ResumeStep.VERIFY_ASK_USER
                else ResumeStep.DO_PENDING
            }

    /** DelegateSubLoop endReason -> survival decision (background). */
    fun forSubagentEnd(endReason: String, attempt: Int = 0): Decision? =
        when (endReason) {
            "REPORTED" -> null
            "CANCELLED" -> decide(Condition.USER_PAUSE, attempt)
            "MODEL_FAILED" -> decide(Condition.SUBAGENT_DEAD, attempt)
            "FAILURES" -> decide(Condition.SUBAGENT_STUCK, attempt)
            "STEP_LIMIT", "BUDGET" -> decide(Condition.PARTIAL_WORK, attempt, hasProgress = true)
            else -> decide(Condition.FAIL_GENERIC, attempt)
        }
}
