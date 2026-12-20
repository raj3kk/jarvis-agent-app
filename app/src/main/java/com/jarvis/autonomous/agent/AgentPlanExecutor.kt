package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.JarvisJobEngine
import com.jarvis.autonomous.ui.JarvisBackgroundBrowser
import com.jarvis.autonomous.ui.JarvisBrowserHost
import com.jarvis.autonomous.data.AgentPlan
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.BackstopResumeMarkers
import com.jarvis.autonomous.data.TaskJournalStore
import com.jarvis.autonomous.data.BrowserTaskRecord
import com.jarvis.autonomous.data.BrowserTaskStore
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.AgentSecrets
import com.jarvis.autonomous.data.FilePower
import com.jarvis.autonomous.data.HubGithubClient
import com.jarvis.autonomous.data.ChatSummary
import com.jarvis.autonomous.data.DocContextPrompt
import com.jarvis.autonomous.data.GoogleClient
import com.jarvis.autonomous.data.JarvisEventLog
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LearnedStep
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.data.MemoryMap
import com.jarvis.autonomous.data.PlanRecall
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.data.PhoneControlStore
import com.jarvis.autonomous.data.PlanStep
import com.jarvis.autonomous.data.PlanTrajectoryEntry
import com.jarvis.autonomous.data.ProjectPreviewServer
import com.jarvis.autonomous.data.ProjectStore
import com.jarvis.autonomous.data.ShellAutomation
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.ChainFailureSurfacer
import com.jarvis.autonomous.shizuku.ShizukuManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 1.4.21 Agent Mode — planner + executor. Owned by
 * [JarvisAgentEngine] (same ownership shape as llmClient /
 * learnedRoutineStore / memoryIndex) and run as the engine's
 * activeTaskJob, so the Live task-gate, announce suppression and
 * voice-stop gates key off isTaskRunning() unchanged. No
 * WorkManager, no second service, no new background component.
 * Pehle-Jaanch §3 is the design authority.
 *
 * Rules enforced here (not in prompts): a unit is DONE only when
 * its §3d evidence check passes — the LLM's word alone is never
 * evidence; isCompleted from a decision NEVER ends a plan; a plan
 * ends only when every unit is DONE, or terminally BLOCKED/FAILED
 * after asking. Silent progress (§3e): NO speaks for progress —
 * speaks ONLY for the final completion summary, ask-user
 * questions, and plan-ending failures. Chat lines only for
 * completions, failures, asks. AgentRunState is NOT extended.
 *
 * R1 (1.16.0-PRO) — NO-STEP REWIRE (REDESIGN_PLAN.md §9.1, user
 * re-confirmed 2026-11-23): the user NEVER sees a step — no lists,
 * no counts, no per-unit confirmations, no "step" word in any chat
 * line, spoken line, state label, or card. Internal work units
 * stay internal (the PlanStep model keeps its name — it never
 * surfaces). The ONLY mid-task stops are the 5 hard gates
 * (otp / login / payment / biometric / destructive_confirm) + the
 * 15-min watchdog. Every other mid-task clarification becomes a
 * PARK: the task stops, the Talker tells the user plainly what is
 * needed, the Executor waits — never a mid-task ask-stop. The
 * Executor NEVER speaks to the user directly; results go only via
 * the bus to the Talker.
 *
 * R1 — N3 BUDGET (REDESIGN_PLAN.md §9.3): per-task budget replaces
 * step-count stopping. TaskBudget: 10 work units default / 20 hard,
 * max 2 fix attempts per unit, 15-min watchdog, 20 LLM calls
 * default / 40 hard — PLAN DEFAULTS, NEEDS THE USER'S WORD (see
 * TaskBudget.kt). The loop runs until DONE (verified) or budget
 * exhausted or watchdog — never after N steps. The hub's
 * 5-calls/turn cap does NOT apply to the phone path (LlmClient
 * calls Gemini/Groq directly, BYOK).
 *
 * R1 — GITHUB VIA HUB (REDESIGN_PLAN.md §4.1): pushToGithub and
 * every direct api.github.com call are GONE. GitHub goes through
 * HubGithubClient (device-signed hub routes, admin token on the
 * hub). github_not_configured / 503 parks with a plain-words
 * message, never a crash. Supabase/Vercel direct calls STAY
 * (user's own projects).
 */
/**
 * 2.4.5 Lane C — lambe-step profile/timeout kinara
 * (pure faisla, executeStepTimed asal caller hai).
 * Jad (audit): remaining watchdog khatm hone par bhi
 * coerceAtLeast(1_000) se step 1 second CHAL jata tha —
 * gate ka intezaar samay kha jaye ya extension-retry
 * timeout ke baad aaye, aadha side-effect (send/push)
 * ho ke Failed "atak gaya" jhooth banta tha, retry par
 * dobara chal sakta tha. Lambe kind (browser job,
 * delegate, deploy) minute-14 par shuru ho to 1 minute
 * me beech se kata, Failed + fix-retry wahi kata kaam
 * dobara chalata tha. Ab: watchdog khatm = step shuru
 * hi nahi (Blocked park, continuable); lambe kind ko
 * profile se kam samay bacha ho to shuru hi nahi (park,
 * aadha kata kaam nahi); beech me timeout = Failed
 * sach line aadha-hua-sakta-hai ke saath.
 * Partial naam se: blocking call (OkHttp execute)
 * cancellation nahi sunta — apne readTimeout (45s) tak
 * peeche chal sakta hai; wall-clock watchdog hai
 * (TaskBudget), ghadi badle to kinara wahi rahega.
 * Stuck-check heartbeat step ke andar nahi hai —
 * timeout hi ek jaanch hai, ye partial hai.
 */
object LambeStep245 {

    enum class Faisla { SHURU, WATCHDOG_KHATM, LAMBE_KAM_SAMAY }

    /** Lambe kind ka kam-se-kam profile samay (ms).
     *  Aam kind 0 — unpar floor nahi, purana vyavhaar. */
    fun profileMinMs(kind: String): Long = when (kind) {
        "BROWSER_JOB", "DELEGATE", "HIDDEN_DISPLAY_RUN" ->
            90_000L
        "VERCEL_DEPLOY" -> 60_000L
        "GITHUB_PUSH", "SUPABASE_TABLES", "DRIVE_UPLOAD" ->
            45_000L
        "BUILD" -> 30_000L
        else -> 0L
    }

    /** Asal floor: profile, par kul watchdog ke teesre
     *  hisse se zyada kabhi nahi — chhota watchdog ho to
     *  lambe step hamesha park na ho jaye. */
    fun floorMs(kind: String, watchdogTotalMs: Long): Long =
        minOf(profileMinMs(kind),
            (watchdogTotalMs / 3L).coerceAtLeast(0L))

    fun remainingMs(
        watchdogMinutes: Int, startedAtMs: Long, nowMs: Long
    ): Long = watchdogMinutes * 60_000L - (nowMs - startedAtMs)

    fun faisla(
        kind: String, remainingMs: Long,
        watchdogTotalMs: Long
    ): Faisla = when {
        remainingMs <= 0L -> Faisla.WATCHDOG_KHATM
        remainingMs < floorMs(kind, watchdogTotalMs) ->
            Faisla.LAMBE_KAM_SAMAY
        else -> Faisla.SHURU
    }

    fun watchdogKhatmLine(
        title: String, watchdogMinutes: Int
    ): String =
        "'$title' shuru hi nahi kiya bhai — " +
            "$watchdogMinutes minute ka samay pehle hi " +
            "khatm ho chuka tha, aadha kaam chalana sahi " +
            "nahi. Dobara bolo to wahi se aage badhunga."

    fun lambeKamSamayLine(
        title: String, kind: String,
        remainingMs: Long, floorMs: Long
    ): String =
        "'$title' abhi shuru nahi kiya bhai — ye lambe " +
            "wala kaam hai ($kind), kam se kam " +
            "${floorMs / 1000}s chahiye par sirf " +
            "${remainingMs / 1000}s bacha hai; beech me " +
            "katne se aadha kaam bigad sakta tha. Dobara " +
            "bolo to pure samay ke saath chalega."

    fun timeoutLine(title: String, watchdogMinutes: Int): String =
        "Step ka time khatm ho gaya (watchdog " +
            "$watchdogMinutes min) — '$title' beech me " +
            "kata gaya bhai, kaam aadha hua ho sakta " +
            "hai; dobara chalane se pehle haalat jaanch " +
            "lena."
}

class AgentPlanExecutor(private val engine: JarvisAgentEngine) {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    // 1.4.22 (item 5a): detail of the last Supabase column
    // mismatch, set by verifySupabaseTablesNow alongside the
    // SUPABASE_VERIFY_COLUMNS diagnostic so the caller can put
    // the table + missing columns in the Failed message. Reset
    // at the start of every verify call (never stale).
    private var lastSupabaseVerifyMismatch: String? = null

    // 1.9.0 (v2): the plan that last reached finishPlan — the
    // Talker verification gate reads it for fixMissingRefs
    // (re-run only the failed steps) and for pattern extraction
    // (learn only from VERIFIED DONE). Set in finishPlan only.
    internal var lastFinishedPlan: AgentPlan? = null
        private set

    // R1 (N3): the running task's budget — created in startNewPlan
    // (or restored from the persisted plan on resume), snapshotted
    // into agent_plan.json on every saveAndPublish.
    private var taskBudget: TaskBudget? = null

    // 1.31.0 (T-7): a phased plan's phase 2, waiting for phase 1
    // to finish. [goal] is the phase-2 goal text; [enqueued] is
    // whether it also sits in the P2.3 queue (persisted — survives
    // a kill; the in-memory half only carries the chain itself).
    // Set in startNewPlan, consumed exactly once in finishPlan
    // (chain on allDone, drop otherwise), cleared whenever a
    // different goal supersedes the plan.
    private data class Phase2Pending(val goal: String, val enqueued: Boolean)
    private var pendingPhase2: Phase2Pending? = null

    // 1.31.0 (P5.4): step kinds that already produced a
    // T-NO-HANDLER MissingCapability in THIS plan run. A second
    // occurrence for the SAME kind routes straight to escalation
    // E1 (capability missing) instead of burning the extension
    // loop + fix retries on a handler that does not exist.
    // Cleared at every runPlan start (per-run, like
    // extendedAfterExtension — which is run-local).
    private val noHandlerKindsSeen = mutableSetOf<String>()

    // F1 (1.28.0): steps already asked for their registry gate,
    // keyed "planId/stepId" — a CONFIRM step is asked once per plan
    // (a fix retry must not re-ask), while SENSITIVE re-asks every
    // time (shouldAskForStep returns true regardless of alreadyAsked).
    // Keyed by planId so a resumed plan does not re-ask a step it
    // already asked for; entries for finished plans are tiny and
    // never pruned (≤8 per plan).
    private val gateAskedSteps = mutableSetOf<String>()

    // 1.30.0 (W8): mutating kinds are NON-RESUMABLE — a step of
    // one of these kinds that was RUNNING at kill time is demoted
    // to BLOCKED on resume (the user decides whether to re-run),
    // never blindly re-executed. Everything else (reads, BUILD
    // overwrites, NOTIFY) demotes to PENDING with
    // verify-before-re-run.
    private val MUTATING_NON_RESUMABLE_KINDS = setOf(
        "GMAIL_SEND", "SHELL_TAP", "SHELL_TYPE", "SHELL_APP", "SHELL_SETTING",
        "BROWSER_JOB", "DRIVE_UPLOAD", "CALENDAR_CREATE", "GITHUB_PUSH",
        "VERCEL_DEPLOY", "SUPABASE_TABLES", "SCHEDULE_CREATE"
    )

    // ---- Outcomes ----

    private sealed interface StepOutcome {
        /** `refs` are the typed evidence refs (DESIGN §4.2) this
         *  step proved — the Talker re-reads them before saying
         *  "ho gaya". Empty when the step has no re-checkable
         *  artifact. */
        data class Done(val evidence: String, val refs: List<EvidenceRef> = emptyList()) : StepOutcome
        data class Failed(val reason: String) : StepOutcome
        /** Question already asked (missing info) or gate paused — park as BLOCKED. */
        data class Blocked(val reason: String) : StepOutcome
        /** Decline (incl. gate ABORT_TASK) — abortPlan already ran
         *  inside the step; runPlan must just stop, never park/re-ask. */
        data object Aborted : StepOutcome
        /** 1.30.0 (E10): the step ran fine but fetched NOTHING
         *  (empty inbox, file with no readable content). A distinct
         *  outcome — NOT Done — so finishPlan never counts it as a
         *  completed unit, and the summary says plainly that
         *  nothing was found. */
        data class Empty(val evidence: String) : StepOutcome
    }

    private sealed interface AskResult {
        data class Answered(val answer: String) : AskResult
        data object Declined : AskResult
        data object NoReply : AskResult
    }

    private sealed interface GateResult {
        data object Allow : GateResult
        data object Abort : GateResult
        data class Pause(val reason: String) : GateResult
        data class Block(val reason: String) : GateResult
    }

    // R1: direct GitHub push is GONE (hub proxy now) — the result
    // type lived here only for pushToGithub. Deleted with it.

    // ---- Entry points ----

    /** Fresh agent-mode task from a user goal (called from the
     *  engine's handleUserCommand plan branch, already inside
     *  activeTaskJob).
     *
     *  1.9.0 (v2, DESIGN §5.4): [learnedHint] / [instructionHint]
     *  are guidance, never orders — they prepend ONE hint line to
     *  the planner prompt. The planner may still ask the user when
     *  a value is genuinely missing.
     *  M-I-2 (1.14.0): [docContext] is the I1 recall output
     *  ([DocumentText.buildDocContext] — max 3 docs, snippets
     *  ≤400 chars, labelled). It rides the planner prompt as
     *  context only, via [DocContextPrompt.planGoalWithDocs];
     *  blank means no recall and the prompt is byte-identical to
     *  the pre-I2 version. */
    suspend fun startNewPlan(
        goal: String,
        learnedHint: String = "",
        instructionHint: String = "",
        docContext: String = ""
    ) {
        val context = engine.planContext()
        // 1.31.0 (T-7): a previous plan's pending phase 2 belongs
        // to a superseded goal — drop it (queued copy included)
        // so it never auto-starts after an unrelated plan. The
        // phase-2 chain clears pending BEFORE calling startNewPlan,
        // and resume never comes through here, so this only fires
        // for a genuinely abandoned phase 1.
        dropPendingPhase2IfAbandoned()
        // R1 (N3): fresh per-task budget — the planNext call below
        // is this task's first LLM call.
        taskBudget = TaskBudget()
        // F12 (1.28.0, audit 2026-11-30): .bak variant — an
        // unfinished plan is NEVER silently lost. Before the new plan
        // overwrites the store, the old plan is copied one-deep to
        // filesDir/agent_plan.bak (raw file, so it survives whether
        // the live plan sits in agent_plan.json or the Jarvis Store)
        // and the chat line says so, offering the old plan back.
        // Chosen over ask-once: startNewPlan runs right after the
        // user issued a new command, and blocking that command on a
        // voice reply (or dropping it on NoReply) is worse than
        // preserving the old plan with a plain-words note.
        // 1.28.5 (W4): the restore path exists now — see
        // restoreBakPlan ("purana plan wapas lao").
        val existing = AgentPlanStore.load(context)
        if (existing != null && !existing.completed &&
            existing.steps.any { it.state == PlanState.PENDING || it.state == PlanState.RUNNING || it.state == PlanState.BLOCKED || it.state == PlanState.AWAITING_USER }
        ) {
            // 1.28.5 (W4): the write goes through AgentPlanStore
            // (shared with restoreBakPlan) — same one-deep file,
            // same PLAN_BAK_FAIL diagnostic on failure.
            AgentPlanStore.saveBak(context, existing)
            // 1.30.0 (G15): the overwritten plan also gets a
            // version record (outcome "superseded") — the .bak is
            // one-deep, versions keep the last 3 per goal.
            AgentPlanStore.saveVersion(
                context, existing, "superseded",
                "replaced by new plan '${goal.take(60)}'"
            )
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Puraana adhoora plan '${existing.goal.take(60)}' replace ho raha hai — uska backup save kar diya hai. Purana plan wapas chahiye to bolo."
            )
            engine.planPersistChat()
        }
        // 1.8.0: the Talker already posted this turn's "You" line
        // with the ack — postYouLineOnce dedupes it (no-op when the
        // plan was NOT started by the Talker).
        engine.planPostYouLineOnce(goal)
        engine.planPersistChat()
        JarvisStateRepository.setCurrentGoal(goal)
        JarvisStateRepository.setAgentState(AgentRunState.THINKING, "Plan bana raha hoon…")
        if (!engine.planIsOnline()) {
            engine.planSpeak("Internet nahi hai — plan banane ke liye online hona zaroori hai. Net aane par dobara bolo.")
            // 1.8.0: BLOCKED, chat-only — the line above was spoken.
            engine.planReportExecutorResult(
                ExecutorResultStatus.BLOCKED,
                "Internet nahi hai — plan banane ke liye online hona zaroori hai.",
                "plan start offline", speakResult = false
            )
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Offline — plan nahi bana")
            JarvisStateRepository.setCurrentGoal("")
            return
        }
        val recentChat = ContextWindowPolicy.window(
            JarvisStateRepository.sectionChatLines()
        )
        // 1.9.0 (v2, DESIGN §5.4): learned guidance reaches the
        // planner as ONE hint line in the prompt (hint — zaroori
        // nahi). The stored plan goal stays the user's own words.
        // M-I-2 (1.14.0): recalled doc context rides the same way,
        // via DocContextPrompt (blank = no recall, prompt unchanged).
        val planGoal = DocContextPrompt.planGoalWithDocs(goal, learnedHint, instructionHint, docContext)
        // 1.31.0 (P3.5): the last plan version for this goal rides
        // the planner prompt — the next plan sees the previous
        // outcome and failures instead of starting from zero.
        // Pure + blank when nothing matches, so a first-time goal
        // leaves the prompt unchanged.
        val recallBlock = PlanRecall.recallBlockForGoal(goal, AgentPlanStore.loadVersions(context))
        when (val result = engine.planLlm().planNext(
            planGoal,
            engine.planAnsweredClarifications().toList(),
            recentChat,
            // 1.30.0 (S2/T-1): installed-skills text + phone
            // context ride the planner prompt (engine-supplied).
            skillsContext = engine.planSkillsContext(goal),
            contextBlock = engine.planContextBlock(goal) + if (recallBlock.isNotBlank()) "\n$recallBlock" else "",
            offerInventory = engine.offerInventoryText()
        )) {
            is LlmClient.PlanResult.NeedInfo -> {
                // G2 (1.30.0): the planner needs ONE missing detail
                // before it can plan — ask the user, park the
                // question with the goal, and let the answer
                // re-trigger planning (engine.planParkQuestion).
                // The detail is never invented, the plan is never
                // half-built on a guess.
                val question = result.question
                JarvisStateRepository.addChatMessage("Jarvis", question)
                engine.planPersistChat()
                engine.planParkQuestion(question, goal)
                engine.planSpeak(question)
                engine.planReportExecutorResult(
                    ExecutorResultStatus.BLOCKED,
                    question.take(300),
                    "planner needInfo", speakResult = false, chatResult = false
                )
                JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Paused — sawal ka jawab chahiye")
                JarvisStateRepository.setCurrentGoal("")
            }
            is LlmClient.PlanResult.Failed -> {
                JarvisStateRepository.addChatMessage("Jarvis", result.reason)
                engine.planPersistChat()
                engine.planSpeak(result.reason)
                // 1.8.0: FAILED, unannounced — the reason is already
                // fully in chat AND spoken above.
                engine.planReportExecutorResult(
                    ExecutorResultStatus.FAILED,
                    result.reason.take(300),
                    "planNext failed", speakResult = false, chatResult = false
                )
                JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Plan nahi bana")
                JarvisStateRepository.setCurrentGoal("")
            }
            is LlmClient.PlanResult.Planned -> {
                // W1 (1.30.0): validate EVERY step's detail BEFORE
                // any step runs — a bad step anywhere rejects the
                // whole plan upfront (no half-done work, no pushed
                // commit for a doomed plan).
                val invalid = validatePlanDetails(result.steps)
                if (invalid != null) {
                    val line = "Plan nahi bana — $invalid. Goal dobara simple shabdon me bolo."
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    engine.planPersistChat()
                    engine.planSpeak(line)
                    engine.planReportExecutorResult(
                        ExecutorResultStatus.FAILED,
                        line.take(300), "plan validation failed", speakResult = false, chatResult = false
                    )
                    JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Plan nahi bana")
                    JarvisStateRepository.setCurrentGoal("")
                    return
                }
                // 1.31.0 (P4.3): the planner call counts against
                // the task LLM budget — REAL attempts, not the old
                // F29 worst case (12 calls per planNext). One
                // attempt charges one call (the common case: the
                // first candidate answers) and one attempt on the
                // meter; a candidate-fallback inside one attempt
                // is not separately metered.
                repeat(result.attempts) {
                    taskBudget?.noteLlmCall()
                    taskBudget?.noteLlmAttempt()
                }
                JarvisStateRepository.addDiagnostic(
                    "plan", "PLAN_LLM_ATTEMPTS",
                    "planNext attempts=${result.attempts}; ${taskBudget?.countersLine() ?: ""}"
                )
                // 1.31.0 (T-7): phase the plan when the goal needs
                // more — phase 2 chains through the P2.3 queue so
                // it survives a kill; the in-memory half carries
                // the phase-1 outcome context at chain time. A
                // full queue keeps phase 2 in memory only (a kill
                // then loses it — diagnosed, never silent).
                if (result.needsPhase2 && result.phase2Goal.isNotBlank()) {
                    val enqueued = queuePlanGoal(result.phase2Goal)
                    pendingPhase2 = Phase2Pending(result.phase2Goal, enqueued)
                    if (!enqueued) {
                        JarvisStateRepository.addDiagnostic(
                            "plan", "PHASE2_QUEUE_FULL",
                            "Phase-2 goal queue me nahi gaya (queue full) — sirf memory me hai; kill hua to phase 2 kho jayega."
                        )
                    }
                }
                val now = System.currentTimeMillis()
                val steps = result.steps.mapIndexed { i, draft ->
                    PlanStep(
                        id = "s${i + 1}",
                        kind = draft.kind,
                        title = draft.title,
                        detail = draft.detail,
                        needsGate = draft.needsGate
                    )
                }
                val plan = AgentPlan(
                    planId = UUID.randomUUID().toString(),
                    goal = goal,
                    createdAtMs = now,
                    updatedAtMs = now,
                    currentStepId = null,
                    answeredClarifications = engine.planAnsweredClarifications().toList(),
                    steps = steps,
                    budget = taskBudget?.snapshot(),
                    // 1.81.0 plan stamp: birth section.
                    sectionId = JarvisStateRepository.currentSectionId()
                )
                AgentPlanStore.save(context, plan)
                publish(plan)
                // R1 (no-step): NO unit list, NO count in chat —
                // the user hears plain words only.
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    if (result.needsPhase2 && result.phase2Goal.isNotBlank()) {
                        "Plan ban gaya — bada kaam hai, isliye pehla hissa karke baaki kaam apne aap shuru karunga."
                    } else {
                        "Plan ban gaya — ab kaam shuru kar raha hoon."
                    }
                )
                engine.planPersistChat()
                runPlan(plan)
            }
        }
    }

    /**
     * P2.3 (1.30.0): queue one plan goal (max 2 waiting). Called
     * by the engine when a plan is already running — the new
     * command chains instead of superseding ("ye karke ye karna").
     * 1.34.0 (GEN-2): when the queue is full the goal SPILLS into
     * `browser_tasks` instead of being dropped — the caller then
     * sees true (spilled, resumable from the "adhure kaam" card).
     * Returns false only when the queue is full AND the spill
     * failed — the caller then supersedes instead.
     */
    fun queuePlanGoal(goal: String): Boolean {
        val queued = AgentPlanStore.enqueuePlanGoal(engine.planContext(), goal)
        if (queued) return true
        return AgentPlanStore.spillPlanGoalToBrowserTasks(goal)
    }

    /**
     * P2.3 (1.30.0): start the next queued goal after a terminal
     * finish. Called from finishPlan only — never on a user
     * decline / abort, never on a park. The new plan chains
     * inside the current job (startNewPlan → runPlan, same
     * coroutine), never a fresh launch. No-op when empty.
     */
    private suspend fun dequeueAndStartNext() {
        val next = AgentPlanStore.dequeuePlanGoal(engine.planContext()) ?: return
        JarvisStateRepository.addChatMessage(
            "Jarvis",
            "Queue wala kaam shuru kar raha hoon — '${next.take(60)}'."
        )
        engine.planPersistChat()
        startNewPlan(next)
    }

    /**
     * W1 (1.30.0): validate EVERY step's detail BEFORE runPlan
     * runs any step — using the executors' own parsers (the same
     * parseDetailValue/parseDetailRest each executor runs, plus
     * JarvisJobEngine.validateSteps for BROWSER_JOB). A plan with
     * a bad step 4 used to run BUILD + GitHub push first and only
     * then fail: half-done work + a pushed commit for a doomed
     * plan. Now the whole plan is rejected upfront with the first
     * problem named. Returns the problem, or null when every step
     * parses. A "?" sentinel is missing, never a value.
     */
    private fun validatePlanDetails(drafts: List<LlmClient.PlanStepDraft>): String? {
        for ((i, draft) in drafts.withIndex()) {
            val n = i + 1
            val detail = draft.detail
            val problem: String? = when (draft.kind) {
                "BUILD" -> {
                    val project = parseDetailValue(detail, "project")?.takeUnless { it == "?" }
                        ?: engine.planLastBuildProject().takeIf { it.isNotBlank() }
                    if (project.isNullOrBlank()) "kaam $n (BUILD): project= naam nahi diya gaya" else null
                }
                "GITHUB_PUSH" -> {
                    val repo = parseDetailValue(detail, "repo")?.takeUnless { it == "?" }
                    if (repo.isNullOrBlank()) "kaam $n (GITHUB_PUSH): repo= naam nahi diya gaya" else null
                }
                "SUPABASE_TABLES", "VERCEL_DEPLOY" -> {
                    val project = parseDetailValue(detail, "project")?.takeUnless { it == "?" }
                    if (project.isNullOrBlank()) "kaam $n (${draft.kind}): project= naam nahi diya gaya" else null
                }
                "HTTP_CHECK" -> {
                    val url = parseDetailValue(detail, "url")
                    when {
                        url.isNullOrBlank() -> "kaam $n (HTTP_CHECK): url= nahi diya gaya"
                        !url.startsWith("http://") && !url.startsWith("https://") ->
                            "kaam $n (HTTP_CHECK): url http(s) se shuru nahi hota: $url"
                        else -> null
                    }
                }
                "GMAIL_SEND" -> {
                    val to = parseDetailValue(detail, "to")
                    when {
                        to.isNullOrBlank() -> "kaam $n (GMAIL_SEND): to= (email) nahi diya gaya"
                        !to.contains("@") -> "kaam $n (GMAIL_SEND): to= email nahi lagta: $to"
                        else -> null
                    }
                }
                "GMAIL_READ" -> null
                "DRIVE_READ" -> {
                    if (parseDetailValue(detail, "file_id").isNullOrBlank()) {
                        "kaam $n (DRIVE_READ): file_id nahi diya gaya"
                    } else null
                }
                "DRIVE_UPLOAD" -> {
                    when {
                        parseDetailValue(detail, "name").isNullOrBlank() ->
                            "kaam $n (DRIVE_UPLOAD): name nahi diya gaya"
                        parseDetailRest(detail, "content_base64").isNullOrBlank() ->
                            "kaam $n (DRIVE_UPLOAD): content_base64 nahi diya gaya"
                        else -> null
                    }
                }
                "CALENDAR_LIST" -> null
                "CALENDAR_CREATE" -> {
                    when {
                        parseDetailRest(detail, "summary").isNullOrBlank() ->
                            "kaam $n (CALENDAR_CREATE): summary nahi diya gaya"
                        parseDetailValue(detail, "start").isNullOrBlank() ->
                            "kaam $n (CALENDAR_CREATE): start nahi diya gaya"
                        parseDetailValue(detail, "end").isNullOrBlank() ->
                            "kaam $n (CALENDAR_CREATE): end nahi diya gaya"
                        else -> null
                    }
                }
                "BROWSER_JOB" -> {
                    val stepsJson = parseDetailRest(detail, "steps")
                    if (stepsJson == null) {
                        "kaam $n (BROWSER_JOB): steps=<JSON array> nahi diya gaya"
                    } else {
                        val steps = runCatching { JSONArray(stepsJson) }.getOrNull()
                        if (steps == null) {
                            "kaam $n (BROWSER_JOB): steps JSON parse nahi hua"
                        } else {
                            // 1.31.0 (P4.1): a BROWSER_JOB that never
                            // asserts anything proves nothing — the
                            // job must carry at least one wait_text /
                            // assert_text (checked here upfront AND
                            // in the job runner itself).
                            runCatching {
                                JarvisJobEngine.validateSteps(steps, requireAssertion = true)
                            }
                                .exceptionOrNull()?.let { e ->
                                    "kaam $n (BROWSER_JOB): ${e.message ?: "steps galat hain"}"
                                }
                        }
                    }
                }
                "SHELL_TAP" -> {
                    val x = parseDetailValue(detail, "x")?.toIntOrNull()
                    val y = parseDetailValue(detail, "y")?.toIntOrNull()
                    if (x == null || y == null) "kaam $n (SHELL_TAP): x aur y (numbers) chahiye" else null
                }
                "SHELL_TYPE" -> {
                    if (parseDetailRest(detail, "text").isNullOrBlank()) {
                        "kaam $n (SHELL_TYPE): text nahi diya gaya"
                    } else null
                }
                "SHELL_SCREENSHOT" -> null
                "SHELL_APP" -> {
                    val action = parseDetailValue(detail, "action")?.lowercase()
                    val pkg = parseDetailValue(detail, "package")
                    when {
                        action.isNullOrBlank() -> "kaam $n (SHELL_APP): action nahi diya gaya"
                        action !in setOf("launch", "install", "enable", "disable", "uninstall", "clear", "force-stop") ->
                            "kaam $n (SHELL_APP): action galat hai: $action"
                        pkg.isNullOrBlank() -> "kaam $n (SHELL_APP): package nahi diya gaya"
                        !ShellAutomation.isValidPackage(pkg) -> "kaam $n (SHELL_APP): package galat hai: $pkg"
                        else -> null
                    }
                }
                "SHELL_SETTING" -> {
                    if (parseDetailValue(detail, "setting").isNullOrBlank()) {
                        "kaam $n (SHELL_SETTING): setting nahi diya gaya"
                    } else null
                }
                "NOTIFY" -> {
                    if (parseDetailRest(detail, "text").isNullOrBlank()) {
                        "kaam $n (NOTIFY): text nahi diya gaya"
                    } else null
                }
                "SCHEDULE_CREATE" -> {
                    when {
                        parseDetailRest(detail, "command").isNullOrBlank() ->
                            "kaam $n (SCHEDULE_CREATE): command nahi diya gaya"
                        parseDetailValue(detail, "cron").isNullOrBlank() &&
                            parseDetailValue(detail, "when").isNullOrBlank() ->
                            "kaam $n (SCHEDULE_CREATE): cron= ya when= chahiye"
                        else -> null
                    }
                }
                "SCHEDULE_LIST" -> null
                // 2.3.7 L4: FILE_*/HAND_TO_USER pehle validation me
                // the hi nahi — planner ye kind deta to poora plan
                // "unknown kind" se reject hota, dispatch hote hue
                // bhi. Ab ArgSpec schema se required arg check.
                else -> if (ToolSchema237.handles(draft.kind)) {
                    ToolSchema237.missingRequired(draft.kind, detail)
                        ?.let { "kaam $n (${draft.kind}): $it= nahi diya gaya" }
                } else "kaam $n: kind unknown hai: ${draft.kind}"
            }
            if (problem != null) return problem
        }
        return null
    }

    /** 1.28.5 (W4): "purana plan wapas lao" — restore the one-deep
     *  .bak plan that startNewPlan saved when it overwrote an
     *  unfinished plan. The chat line in startNewPlan promises
     *  exactly this; before this fix saying it did nothing.
     *  Swap semantics: when the LIVE plan is also unfinished it
     *  goes to .bak first, so restoring never silently loses it
     *  — a second "wapas lao" swaps back. When the live plan is
     *  done/absent the .bak is consumed (deleted). Refuses while
     *  a task runs (never clobber a running plan) and when there
     *  is no unfinished backup. Resumes through the normal path
     *  (verify-before-re-run + NS-2 deadline extension). */
    suspend fun restoreBakPlan() {
        val context = engine.planContext()
        if (engine.isTaskRunning()) {
            val line = "Abhi ek kaam chal raha hai — pehle use rukne do, phir purana plan wapas launga."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            engine.planPersistChat()
            runCatching { engine.planSpeak(line) }
            return
        }
        val bak = AgentPlanStore.loadBak(context)
        if (bak == null || bak.completed || bak.steps.none {
                it.state == PlanState.PENDING || it.state == PlanState.RUNNING ||
                    it.state == PlanState.BLOCKED || it.state == PlanState.AWAITING_USER
            }
        ) {
            val line = "Koi purana adhoora plan backup me nahi hai."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            engine.planPersistChat()
            runCatching { engine.planSpeak(line) }
            return
        }
        val live = AgentPlanStore.load(context)
        val liveUnfinished = live != null && !live.completed && live.planId != bak.planId &&
            live.steps.any {
                it.state == PlanState.PENDING || it.state == PlanState.RUNNING ||
                    it.state == PlanState.BLOCKED || it.state == PlanState.AWAITING_USER
            }
        if (liveUnfinished) {
            // The swap must not lose the live plan: if its backup
            // write fails, abort the restore (honest line) instead
            // of overwriting it.
            if (!AgentPlanStore.saveBak(context, live)) {
                val line = "Purana plan wapas nahi la paya — backup save nahi ho paya."
                JarvisStateRepository.addChatMessage("Jarvis", line)
                engine.planPersistChat()
                runCatching { engine.planSpeak(line) }
                return
            }
        } else {
            AgentPlanStore.clearBak(context)
        }
        AgentPlanStore.save(context, bak)
        publish(bak)
        val line = "Purana plan wapas la raha hoon — '${bak.goal.take(60)}'."
        JarvisStateRepository.addChatMessage("Jarvis", line)
        engine.planPersistChat()
        runCatching { engine.planSpeak(line) }
        resumePersistedPlan()
    }

    /** Resume after service recreation / app kill (called from
     *  FGS onCreate via engine.resumePersistedPlanIfAny). Silent
     *  when there is nothing resumable. 1.36.19 (L3/B1): returns
     *  true when a plan was actually resumed — the FGS counts it
     *  into the FGS_RESUME_RAN diagnostic. */
    suspend fun resumePersistedPlan(): Boolean {
        val context = engine.planContext()
        val loaded = AgentPlanStore.load(context) ?: return false
        if (engine.isTaskRunning()) {
            // 1.67.0 (S6d): the plan side used to silently no-op
            // here — no diagnostic, no marker — so a deferred
            // resume was invisible. Now it is visible: a
            // RESUME_DEFERRED diagnostic (goal + running goal) and
            // the BackstopResumeMarkers marker, so the backstop
            // tick (S3.3) never counts this interval as a MISS.
            // The retry itself already exists (the FGS 60 s
            // stall-resume tick re-runs this when the engine goes
            // idle) — this fix is visibility, not a second queue.
            // (The load moved above the running check so the
            // diagnostic can name the deferred plan's goal.)
            val runningGoal = JarvisStateRepository.currentGoal.value.take(60)
            JarvisStateRepository.addDiagnostic(
                "plan", "RESUME_DEFERRED",
                "Plan resume deferred — task chal raha hai (plan goal='${loaded.goal.take(60)}', running='$runningGoal'). Record rehta hai; engine khali hote hi dobara try hoga."
            )
            BackstopResumeMarkers.markDeferred(context)
            return false
        }
        if (loaded.completed) return false
        if (loaded.steps.none {
                it.state == PlanState.PENDING || it.state == PlanState.RUNNING || it.state == PlanState.BLOCKED ||
                    it.state == PlanState.AWAITING_USER
            }
        ) return false
        // answeredClarifications are restored into the engine list
        // (capped 12, as today) so the resumed plan never re-asks.
        engine.planRestoreClarifications(loaded.answeredClarifications)
        // R1 (N3): restore the task budget from the persisted plan
        // — counters continue. 1.28.5 (NS-2): the deadline DOES
        // extend, by the dead interval (now - updatedAtMs) — the
        // time Jarvis was dead. A kill at minute 5 + revive at
        // minute 15+ used to leave ~0 min, so the resumed plan
        // instantly failed "15 minute ho gaye". updatedAtMs is
        // refreshed on every step save (updateStep), so it is the
        // last-live time; 0 (very old plans) means no extension.
        val nowMs = System.currentTimeMillis()
        val deadMs = if (loaded.updatedAtMs > 0) (nowMs - loaded.updatedAtMs).coerceAtLeast(0L) else 0L
        taskBudget = loaded.budget?.let { TaskBudget.restore(it, deadMs) } ?: TaskBudget(
            startedAtMs = loaded.createdAtMs + deadMs
        )
        if (deadMs > 0) {
            JarvisStateRepository.addDiagnostic(
                "plan", "RESUME_DEADLINE_EXTENDED",
                "Plan resume: deadline ${deadMs / 1000}s badhaya (Jarvis ${deadMs / 1000}s band tha) — '${loaded.goal.take(60)}'."
            )
        }
        // A RUNNING (or captcha-waiting AWAITING_USER) step is
        // demoted — never blindly re-run. 1.30.0 (W8): a RUNNING
        // MUTATING step (send / tap / type / submit / install /
        // push / deploy / upload / create) is demoted to BLOCKED,
        // not PENDING — re-executing it blindly would duplicate
        // the side effect (double email, double submit, double
        // install). The BLOCKED branch asks the user once on
        // resume whether to re-run it. Read-only steps (and BUILD,
        // which overwrites the same files) demote to PENDING as
        // before, with verify-before-re-run.
        var plan = loaded
        val running = plan.steps.firstOrNull { it.state == PlanState.RUNNING || it.state == PlanState.AWAITING_USER }
        if (running != null) {
            val mutating = running.state == PlanState.RUNNING &&
                running.kind in MUTATING_NON_RESUMABLE_KINDS
            val note = if (running.state == PlanState.AWAITING_USER) {
                "captcha wait ke dauraan ruk gaya — verifying before re-running"
            } else if (mutating) {
                "Blocked: '${running.title}' beech me ruk gaya tha (${running.kind}) — dobara chalane se duplicate ho sakta hai (double email/submit/install). Dobara chalau ya chhod dun?"
            } else {
                "interrupted by kill — verifying before re-running"
            }
            plan = updateStep(plan, running.id) {
                it.copy(
                    state = if (mutating) PlanState.BLOCKED else PlanState.PENDING,
                    evidence = if (mutating) {
                        note
                    } else {
                        (it.evidence + " | $note").trim().trimStart('|').trim()
                    }
                )
            }.copy(currentStepId = null)
            AgentPlanStore.save(context, plan)
        }
        publish(plan)
        // 1.67.0 (S6d): a resume that actually runs clears the
        // deferred marker — the deferral is resolved.
        BackstopResumeMarkers.clearDeferred(context)
        // Launch as the engine's activeTaskJob (same pattern as a
        // new task) so isTaskRunning() is true while it runs.
        engine.planLaunch { runPlan(plan) }
        return true
    }

    // ---- Main loop ----

    private suspend fun runPlan(plan: AgentPlan) {
        var current = plan
        // R2.7: a fresh run starts with a clean trajectory — entries
        // from an earlier run (e.g. a step whose outcome led straight
        // to finishPlan without an updateStep) never leak into this plan.
        runTrajectory.clear()
        // 2.3.9 A6: purana UPDATE_PLAN rewrite naye run me kabhi nahi.
        pendingPlanRewrite239 = null
        // R1 (N3): budget for this run — restored on resume, fresh
        // on a new plan. The loop runs until DONE (verified) or
        // budget exhausted or watchdog — never after N steps.
        if (taskBudget == null) {
            taskBudget = plan.budget?.let { TaskBudget.restore(it) } ?: TaskBudget()
        }
        val budget = taskBudget!!
        // 1.11.0-PRO (self-extension): units already retried once
        // via the self-extension loop — the loop never retries the
        // original unit more than once (DESIGN §2.5). R1: the
        // retry itself is now counted in the budget (max 2 fix
        // attempts per unit), the set only guards the extension.
        val extendedAfterExtension = mutableSetOf<String>()
        // 1.31.0 (P5.4): per-run repeat tracking for T-NO-HANDLER
        // (see the Failed branch below) — a second occurrence of
        // the SAME kind escalates E1 instead of re-trying.
        noHandlerKindsSeen.clear()
        // 1.9.0 (v2, DESIGN §4.2): typed evidence refs collected
        // from DONE steps — finishPlan attaches them to the DONE
        // claim so the Talker can re-read them.
        val collectedRefs = ArrayList<EvidenceRef>()
        // 1.9.0 (v2, DESIGN §3.2): per-step durations for the ETA
        // (elapsedPerStep × remainingSteps, plans only).
        val stepDurationsMs = ArrayList<Long>()
        try {
            JarvisStateRepository.setCurrentGoal(current.goal)
            publish(current)
            var idx = 0
            while (idx < current.steps.size) {
                // R1 (N3): watchdog — the 15-min stop. 1.36.19 (C3):
                // a ceiling hit WITH progress (some steps DONE)
                // finishes as CONTINUABLE, not FAILED — the plan
                // stays resumable (the current step is NOT marked
                // FAILED; it was interrupted by the ceiling, and
                // the resume demotes a RUNNING step). No progress
                // keeps the old terminal FAILED path.
                if (budget.watchdogExpired()) {
                    val hasProgress = current.steps.any { it.state == PlanState.DONE }
                    if (!hasProgress) {
                        current = updateStep(current, current.steps[idx].id) {
                            it.copy(
                                state = PlanState.FAILED,
                                evidence = "15 minute ho gaye — kaam samay par poora nahi ho paya."
                            )
                        }
                        saveAndPublish(current)
                    }
                    finishPlan(current, allDone = false, continuable = hasProgress)
                    return
                }
                // R1 (N3): hard work-unit budget — a plan longer
                // than 20 units cannot exist (planner caps at 8),
                // so this fires only on pathological re-runs.
                // 1.36.19 (C3): same continuable rule as the
                // watchdog above.
                if (budget.workUnitsDone >= TaskBudgetDefaults.WORK_UNITS_HARD) {
                    finishPlan(
                        current, allDone = false,
                        continuable = current.steps.any { it.state == PlanState.DONE }
                    )
                    return
                }
                val step = current.steps[idx]
                when (step.state) {
                    PlanState.DONE, PlanState.SKIPPED, PlanState.EMPTY -> {
                        idx++
                        continue
                    }
                    PlanState.FAILED -> {
                        // 1.4.22 (item 5c): a FAILED step in a
                        // non-completed plan means the process was
                        // killed between the FAILED save and
                        // finishPlan — never silently re-run it.
                        // finishPlan surfaces the stored failure
                        // evidence in its summary + planSpeak.
                        finishPlan(current, allDone = false)
                        return
                    }
                    PlanState.BLOCKED -> {
                        // Resume path: the PARKED question is asked
                        // ONCE — only because the user re-engaged
                        // (new command / service recreation), never
                        // mid-task. A mid-task clarification PARKS;
                        // it is never asked while the task runs.
                        val question = blockedQuestion(step)
                        when (val ans = askUserOnce(question)) {
                            is AskResult.Answered -> {
                                if (engine.planIsDecline(ans.answer)) {
                                    abortPlan(current, step, "user declined")
                                    return
                                }
                                engine.planRecordClarification("Q: $question -> A: ${ans.answer}")
                                // 1.30.0 (W5): a user re-engagement is
                                // a fresh engagement — the fix budget
                                // restarts for this step (fix counter
                                // cleared, attempts back to 0), so an
                                // explicit "dobara try karo" is never
                                // refused by a stale cap.
                                budget.resetFixAttempts(step.id)
                                current = updateStep(current, step.id) {
                                    it.copy(state = PlanState.PENDING, attempts = 0)
                                }
                                saveAndPublish(current)
                                continue
                            }
                            is AskResult.Declined -> {
                                abortPlan(current, step, "user declined")
                                return
                            }
                            is AskResult.NoReply -> {
                                parkBlocked(current, step, question)
                                return
                            }
                        }
                    }
                    else -> Unit
                }
                // Verify-before-re-run for an interrupted step: if
                // the check proves it actually completed, mark it
                // DONE and advance — never re-execute a DONE step.
                // (Both demote notes count: kill-interrupt and the
                // 3c captcha-wait demote.)
                if (step.evidence.contains("interrupted by kill") ||
                    step.evidence.contains("captcha wait ke dauraan ruk gaya")
                ) {
                    when (val verified = verifyStep(step, current)) {
                        is StepOutcome.Done -> {
                            current = updateStep(current, step.id) {
                                it.copy(state = PlanState.DONE, evidence = verified.evidence)
                            }
                            saveAndPublish(current)
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                "✓ ${step.title} — ${verified.evidence.take(150)} (kill se pehle ho gaya tha, dobara nahi chalaya)"
                            )
                            engine.planPersistChat()
                            idx++
                            continue
                        }
                        else -> Unit // not complete — execute it (attempts + 1 below)
                    }
                }
                // 1.30.0 (W5): PlanStep.attempts IS read now — a step
                // that already ran 1 + 2 fix times never runs a 4th
                // time. Terminal Failed (not a park — parking would
                // loop on the next resume, since the cap would fire
                // again). A user re-engagement resets the count in
                // the BLOCKED branch above, so this only fires for
                // retries the user never asked for.
                if (current.steps[idx].attempts >= 1 + TaskBudgetDefaults.FIX_ATTEMPTS_PER_UNIT) {
                    current = updateStep(current, step.id) {
                        it.copy(
                            state = PlanState.FAILED,
                            evidence = "'${step.title}' 2 baar fix ho chuka hai — aur retry nahi karunga."
                        )
                    }
                    saveAndPublish(current)
                    budget.noteStepFailed()
                    finishPlan(current, allDone = false)
                    return
                }
                // Mark RUNNING before executing (write point 2).
                current = updateStep(current, step.id) {
                    it.copy(state = PlanState.RUNNING, attempts = it.attempts + 1)
                }.copy(currentStepId = step.id)
                saveAndPublish(current)
                // R1 (no-step): plain-words status only — no count,
                // no "step" word. The Talker speaks this at most
                // once per 30 s (progress policy).
                JarvisStateRepository.setAgentState(
                    AgentRunState.EXECUTING_STEP,
                    "Abhi ${step.title} kar raha hoon…"
                )
                // Gate: the step's ToolRegistry gate is enforced here
                // (see gateStep) before it executes.
                when (val gate = gateStep(current.steps[idx], current.planId)) {
                    is GateResult.Abort -> {
                        abortPlan(current, step, "gate decline")
                        return
                    }
                    is GateResult.Pause -> {
                        parkBlocked(current, step, gate.reason)
                        return
                    }
                    is GateResult.Block -> {
                        current = updateStep(current, step.id) {
                            it.copy(state = PlanState.FAILED, evidence = gate.reason)
                        }
                        saveAndPublish(current)
                        finishPlan(current, allDone = false)
                        return
                    }
                    is GateResult.Allow -> Unit
                }
                JarvisStateRepository.setAgentState(
                    AgentRunState.EXECUTING_STEP,
                    "Abhi ${step.title} kar raha hoon…"
                )
                // 1.9.0 (v2, DESIGN §3.2): plan step START milestone
                // (best-effort — a dropped line is invisible, a
                // crashed plan is not). ETA from the average finished
                // step duration; -1 while no step has finished yet.
                val stepStartMs = System.currentTimeMillis()
                emitPlanProgress(
                    current, idx, phase = "START",
                    etaSeconds = planEtaSeconds(stepDurationsMs, current.steps.size - idx)
                )
                when (val outcome = executeStepTimed(current.steps[idx], current, budget)) {
                    is StepOutcome.Done -> {
                        stepDurationsMs.add(System.currentTimeMillis() - stepStartMs)
                        // R1 (N3): one finished work unit against
                        // the task budget.
                        budget.noteWorkUnitDone()
                        // 1.30.0 (W5): execution counters.
                        budget.noteStepExecuted()
                        if (step.kind == "BUILD") budget.noteFileWritten()
                        current = updateStep(current, step.id) {
                            it.copy(state = PlanState.DONE, evidence = outcome.evidence)
                        }
                        // 2.3.9 A6 UPDATE_PLAN asal splice: bache
                        // PENDING step naye checklist se badlo;
                        // ho chuke/atke step kabhi nahi udte.
                        if (step.kind == "UPDATE_PLAN") pendingPlanRewrite239?.let { naye ->
                            pendingPlanRewrite239 = null
                            val rakhe = current.steps.drop(idx + 1)
                                .filter { it.state != PlanState.PENDING }
                            current = current.copy(
                                steps = current.steps.take(idx + 1) + rakhe + naye
                            )
                        }
                        saveAndPublish(current)
                        JarvisStateRepository.addChatMessage(
                            "Jarvis",
                            "✓ ${step.title} — ${outcome.evidence.take(200)}"
                        )
                        engine.planPersistChat()
                        JarvisStateRepository.addLog(
                            "Plan unit ${idx + 1} ${step.kind} DONE ${outcome.evidence.take(120)}"
                        )
                        collectedRefs.addAll(outcome.refs)
                        // 1.9.0 (v2): step DONE milestone.
                        emitPlanProgress(
                            current, idx, phase = "DONE",
                            etaSeconds = planEtaSeconds(stepDurationsMs, current.steps.size - idx - 1)
                        )
                        idx++
                    }
                    is StepOutcome.Failed -> {
                        // 1.30.0 (W5): execution counters.
                        budget.noteStepFailed()
                        // 1.30.0 (W7): visual proof — capture a
                        // screenshot now (failure state) and carry
                        // its path in every downstream reason line
                        // (extension, escalate, park).
                        val failure = runCatching { captureFailureScreenshot(current) }.getOrNull()
                            ?.let { shot -> StepOutcome.Failed(outcome.reason + " | screenshot: $shot") }
                            ?: outcome
                        // Shared failure record — the detector, the
                        // extension loop and the escalation packet
                        // below all read the SAME failure (one
                        // reason, one kind), never three copies.
                        val execFailure = ExecutorFailure(
                            stepKind = step.kind,
                            action = step.kind,
                            reason = failure.reason,
                            goalText = "",
                            planId = current.planId
                        )
                        // 1.31.0 (P5.4): a REPEATED T-NO-HANDLER for
                        // the SAME kind is not a fixable failure —
                        // no handler exists, so the extension loop
                        // would only re-research the same gap and
                        // the fix retries would only re-run a step
                        // that cannot succeed. On the 2nd occurrence
                        // in this run, route straight to escalation
                        // E1 (capability missing) and park — the
                        // packet names the missing kind. The 1st
                        // occurrence records the kind and takes the
                        // normal path (extension loop, then fixes).
                        if (SelfExtensionDetector.isNoHandlerMissing(
                                SelfExtensionDetector.detect(execFailure)
                            )
                        ) {
                            if (step.kind in noHandlerKindsSeen) {
                                val need =
                                    "'${step.title}' ke liye '${step.kind}' capability missing hai " +
                                        "(T-NO-HANDLER — is kind ka handler/code nahi hai). " +
                                        "Is capability ka handler/code chahiye."
                                val escalated = escalateToMain(
                                    plan = current,
                                    triedKinds = listOf(step.kind),
                                    error = buildEscalationEvidence(
                                        step, failure.reason, budget.fixAttemptsUsed(step.id)
                                    ),
                                    need = need
                                )
                                if (escalated) {
                                    current = current.copy(
                                        escalatedAtMs = System.currentTimeMillis(),
                                        escalationNeed = need
                                    )
                                    saveAndPublish(current)
                                }
                                parkBlocked(
                                    current, step,
                                    if (escalated) {
                                        "'${step.title}' nahi ho paya — '${step.kind}' capability missing hai, iska handler nahi hai. Main ko bhej diya hai — fix banega to bataunga."
                                    } else {
                                        "'${step.title}' nahi ho paya — '${step.kind}' capability missing hai, iska handler nahi hai. Main ko bhejne me nakaam raha (offline ho sakta hai) — dobara bolo to phir koshish karunga."
                                    }
                                )
                                return
                            }
                            noHandlerKindsSeen.add(step.kind)
                        }
                        // 1.11.0-PRO (self-extension, DESIGN §1 trigger
                        // point): after a unit Failed — BEFORE
                        // parkBlocked/finishPlan decides — try the
                        // loop once for a missing capability. The
                        // loop runs inside this same job, under the
                        // same timeout; it never launches its own
                        // scope. Goal text is NEVER passed (S8): the
                        // detector works from step kind/action/reason
                        // only, so goalText stays "".
                        // 1.30.0 (W5): the extension attempt is NOT
                        // a fix attempt — extension and fix have
                        // SEPARATE counters. The extension runs at
                        // most once per step (extendedAfterExtension);
                        // the fix budget below counts only real
                        // re-executions (max 2 per unit).
                        if (step.id !in extendedAfterExtension) {
                            var retryOutcome: StepOutcome? = null
                            val extOutcome = engine.planMaybeExtend(
                                failure = execFailure,
                                runId = current.planId,
                                hasRealInput = true,
                                retryOriginal = {
                                    // W3: the retry is timed too — a
                                    // hung retry must not outlive the
                                    // watchdog either.
                                    retryOutcome = executeStepTimed(current.steps[idx], current, budget)
                                    retryOutcome is StepOutcome.Done
                                },
                                stepRunner = { skillStep ->
                                    engine.planExecuteLearnedStep(
                                        LearnedStep(
                                            action = skillStep.action,
                                            target = skillStep.target,
                                            input = skillStep.input
                                        )
                                    )
                                }
                            )
                            when (extOutcome) {
                                is SelfExtensionLoop.LoopOutcome.ExtendedAndVerified -> {
                                    extendedAfterExtension.add(step.id)
                                    val done = retryOutcome as? StepOutcome.Done
                                    if (done != null) {
                                        // V3 passed: the retried step
                                        // is DONE — same bookkeeping
                                        // as the normal Done branch.
                                        stepDurationsMs.add(
                                            System.currentTimeMillis() - stepStartMs
                                        )
                                        current = updateStep(current, step.id) {
                                            it.copy(state = PlanState.DONE, evidence = done.evidence)
                                        }
                                        saveAndPublish(current)
                                        JarvisStateRepository.addChatMessage(
                                            "Jarvis",
                                            "✓ ${step.title} — ${done.evidence.take(200)}"
                                        )
                                        engine.planPersistChat()
                                        collectedRefs.addAll(done.refs)
                                        emitPlanProgress(
                                            current, idx, phase = "DONE",
                                            etaSeconds = planEtaSeconds(stepDurationsMs, current.steps.size - idx - 1)
                                        )
                                        idx++
                                        continue
                                    }
                                    // Retry reported success but left
                                    // no Done outcome — fall through
                                    // to the existing ask flow below.
                                }
                                is SelfExtensionLoop.LoopOutcome.ProposalFiled -> {
                                    // CODE skill: original step stays
                                    // BLOCKED, user told honestly
                                    // (the loop already posted its
                                    // line; parkBlocked reports it).
                                    parkBlocked(current, step, extOutcome.userLine)
                                    return
                                }
                                is SelfExtensionLoop.LoopOutcome.UserItem,
                                is SelfExtensionLoop.LoopOutcome.GiveUp -> Unit
                            }
                        }
                        // R1 (no-step): NO "dobara koshish karun?"
                        // ask — a mid-task ask is a stop, and
                        // mid-task stops are gone. CFD: one more fix
                        // attempt (max 2 per unit), else PARK +
                        // escalate to Main (§4.3).
                        if (ObstacleLadder.isSafetyGate(failure.reason)) {
                            // 1.75.0 (VOICE_FIX L7/T10): safety
                            // gate — park and ask, ladder never
                            // routes around it.
                            parkBlocked(
                                current, step,
                                "'${step.title}' par safety gate hai (${failure.reason.take(150)}) — tumhari permission chahiye, bolo to aage badhaun."
                            )
                            return
                        }
                        if (budget.noteFixAttempt(step.id)) {
                            // 1.75.0 (VOICE_FIX L1): re-run is
                            // NEVER identical — failure evidence
                            // + alternative-route instruction
                            // ride in the step detail.
                            val attempt = budget.fixAttemptsUsed(step.id)
                            val route = ObstacleLadder.ROUTES
                                .getOrElse(attempt) { "replan-with-evidence" }
                            current = updateStep(current, step.id) {
                                it.copy(
                                    state = PlanState.PENDING,
                                    detail = it.detail + "\n" +
                                        ObstacleLadder.alternativeInstruction(
                                            attempt, route, failure.reason
                                        )
                                )
                            }
                            saveAndPublish(current)
                            // Same idx — re-run via a different route.
                        } else {
                            // 1.28.5 (E7): the park message must be
                            // honest — escalateToMain returns whether
                            // the packet actually reached Main. A
                            // failed escalate used to tell the user
                            // "Main ko bhej diya hai" for a fix that
                            // was never sent.
                            val need = "'${step.title}' 2 baar fix nahi ho paya — is kaam ke liye code/capability chahiye."
                            // 1.31.0 (P4.2): the escalation packet
                            // carries the failed verification
                            // evidence (kind, expected vs observed,
                            // fix attempts) — Main must not repeat
                            // the same check blind. Fix attempts
                            // stay 2/unit (noteFixAttempt above +
                            // the W5 attempts cap): never a third
                            // blind retry.
                            val escalated = escalateToMain(
                                plan = current,
                                triedKinds = listOf(step.kind),
                                error = buildEscalationEvidence(
                                    step, failure.reason, budget.fixAttemptsUsed(step.id)
                                ),
                                need = need
                            )
                            // 1.30.0 (G14): a successful escalate is
                            // RECORDED on the plan (when + what) —
                            // the Talker / "mere kaam" view can say
                            // "Main ko bheja hua hai". The round-trip
                            // (hub job-status route → resume offer)
                            // is server-side owed; until it exists,
                            // this record + the Talker line is the
                            // whole feature — no silent auto-resume.
                            if (escalated) {
                                current = current.copy(
                                    escalatedAtMs = System.currentTimeMillis(),
                                    escalationNeed = need
                                )
                                saveAndPublish(current)
                            }
                            parkBlocked(
                                current, step,
                                if (escalated) {
                                    "'${step.title}' nahi ho paya (${failure.reason.take(150)}). Main ko bhej diya hai — fix banega to bataunga."
                                } else {
                                    "'${step.title}' nahi ho paya (${failure.reason.take(150)}). Main ko bhejne me nakaam raha (offline ho sakta hai) — dobara bolo to phir koshish karunga."
                                }
                            )
                            return
                        }
                    }
                    is StepOutcome.Empty -> {
                        // 1.75.0 (VOICE_FIX L1): Empty is
                        // FAILURE, not progress — retry once via
                        // a different route (changed detail),
                        // then park with tried-routes evidence.
                        // Never silently advance past it.
                        if (budget.noteFixAttempt(step.id)) {
                            val attempt = budget.fixAttemptsUsed(step.id)
                            val route = ObstacleLadder.ROUTES
                                .getOrElse(attempt) { "search-or-ask-ai" }
                            current = updateStep(current, step.id) {
                                it.copy(
                                    state = PlanState.PENDING,
                                    detail = it.detail + "\n" +
                                        ObstacleLadder.alternativeInstruction(
                                            attempt, route,
                                            "empty result: ${outcome.evidence}"
                                        )
                                )
                            }
                            saveAndPublish(current)
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                "○ ${step.title} — kuch nahi mila, dusre route se koshish kar raha hoon."
                            )
                            engine.planPersistChat()
                            // Same idx — re-run via a different route.
                        } else {
                            current = updateStep(current, step.id) {
                                it.copy(state = PlanState.EMPTY, evidence = outcome.evidence)
                            }
                            saveAndPublish(current)
                            parkBlocked(
                                current, step,
                                ObstacleLadder.evidenceLine(
                                    step.title,
                                    ObstacleLadder.ROUTES.take(2),
                                    "empty result: ${outcome.evidence}"
                                )
                            )
                            return
                        }
                    }
                    is StepOutcome.Blocked -> {
                        // The question was already asked inside the
                        // step (missing info / gate pause) — park.
                        parkBlocked(current, step, outcome.reason)
                        return
                    }
                    is StepOutcome.Aborted -> {
                        // Decline: abortPlan already ran inside the
                        // step (plan terminal, user told). Just stop.
                        return
                    }
                }
            }
            finishPlan(current, allDone = true, refs = collectedRefs)
        } catch (ce: CancellationException) {
            // User stop / new task / service destroy: demote the
            // RUNNING step to PENDING so the plan stays resumable.
            demoteRunningStep(current)
            throw ce
        } catch (e: Exception) {
            JarvisStateRepository.addLog("Plan executor error: ${e.message}")
            JarvisStateRepository.addDiagnostic(
                "plan", "EXECUTOR_ERROR",
                "Plan executor error: ${e.javaClass.simpleName}: ${(e.message ?: "").take(150)}"
            )
            demoteRunningStep(current)
            JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Plan error — stopped")
            JarvisStateRepository.setCurrentGoal("")
            // 1.28.5 (E8): the plan used to die with a generic
            // spoken line while the actual reason lived only in
            // diagnostics. The spoken line stays generic, but chat
            // carries the sanitised reason (150 chars, as the
            // diagnostic does) so the user learns why it stopped.
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Plan me error aa gaya (${(e.message ?: e.javaClass.simpleName).take(150)}) — dobara bolo to phir se koshish karunga."
            )
            engine.planPersistChat()
            runCatching {
                engine.planSpeak("Plan me ek error aa gaya, isliye ruk gaya — dobara bolo to phir se koshish karunga.")
            }
        }
    }

    // ---- Terminal paths ----

    /** 1.9.0 (v2, DESIGN §3.2): plan step milestone emission.
     *  Best-effort — never throws into the plan. */
    private fun emitPlanProgress(
        plan: AgentPlan,
        idx: Int,
        phase: String,
        etaSeconds: Long
    ) {
        val commandId = engine.planActiveCommandId() ?: return
        val step = plan.steps.getOrNull(idx) ?: return
        val total = plan.steps.size
        val fraction = when (phase) {
            "DONE" -> (idx + 1).toDouble() / total.toDouble()
            else -> idx.toDouble() / total.toDouble()
        }
        val nextLabel = if (idx + 1 < total) plan.steps[idx + 1].title else ""
        runCatching {
            engine.planReportProgress(
                ExecutorProgress(
                    commandId = commandId,
                    stepIndex = idx + 1,
                    stepTotal = total,
                    stepLabel = step.title,
                    detail = "${step.kind} ${plan.goal.take(60)}",
                    progressFraction = fraction,
                    etaSeconds = etaSeconds,
                    isMilestone = true,
                    phase = phase,
                    nextLabel = nextLabel
                    // Samajhdar P4: skillName no longer populated
                    // (skills are silent) — wire default "".
                )
            )
        }
    }

    /** ETA hint: average finished-step duration × remaining steps, in seconds (-1 when unknown). */
    private fun planEtaSeconds(finishedDurationsMs: List<Long>, remainingSteps: Int): Long {
        if (finishedDurationsMs.isEmpty() || remainingSteps <= 0) return -1L
        val avgMs = finishedDurationsMs.sum() / finishedDurationsMs.size
        return (avgMs * remainingSteps) / 1000L
    }

    /** ONE summary speak (replaces "Aur kya karna hai?") + chat
     *  lines + memory index. A plan ends only here (or via
     *  abort/park): every step DONE, or terminally BLOCKED/FAILED
     *  after asking.
     *
     *  1.9.0 (v2, DESIGN §4.5): the speak MOVES behind the
     *  verification gate for DONE. finishPlan posts the summary to
     *  chat (the plan's own log), persists the plan, then reports
     *  DONE with chatResult=true, speakResult=false and the typed
     *  refs — and lets the engine verify and speak. FAILED keeps
     *  speaking its own summary (it is not verified). */
    private suspend fun finishPlan(
        plan: AgentPlan,
        allDone: Boolean,
        refs: List<EvidenceRef> = emptyList(),
        // 1.36.19 (C3): a ceiling hit (watchdog / work-unit budget)
        // WITH progress (some steps DONE) finishes as CONTINUABLE,
        // not FAILED. The plan stays resumable (completed=false,
        // unstarted steps stay PENDING — the persisted plan IS the
        // resume source, via resumePersistedPlan) and the outcome
        // is BLOCKED (paused, not failed). A fresh budget is saved
        // so the resumed chunk gets a fresh 15-min window — the
        // exhausted budget would make the resume hit the watchdog
        // again instantly.
        continuable: Boolean = false
    ) {
        // 1.28.5 (W2): a non-DONE finish used to strand unstarted
        // steps as PENDING inside a completed plan — never
        // resumable, never named, so the user re-said everything
        // and done steps re-ran. Mark them SKIPPED (as abortPlan
        // does) and name them in the summary, so the plan ends in
        // an honest state and the user knows exactly what did not
        // run. The plan stays terminal (completed=true).
        // 1.36.19 (C3): a CONTINUABLE plan keeps its unstarted
        // steps PENDING — they are the resume, not a loss.
        val now = System.currentTimeMillis()
        val justSkipped = if (!allDone && !continuable) {
            plan.steps.filter { it.state == PlanState.PENDING || it.state == PlanState.RUNNING }
        } else emptyList()
        // 1.30.0 (W5): execution counters.
        justSkipped.forEach { taskBudget?.noteStepSkipped() }
        val effectivePlan = if (justSkipped.isNotEmpty()) {
            plan.copy(
                steps = plan.steps.map {
                    if (it.state == PlanState.PENDING || it.state == PlanState.RUNNING) {
                        it.copy(state = PlanState.SKIPPED, updatedAtMs = now)
                    } else it
                }
            )
        } else plan
        lastFinishedPlan = effectivePlan
        val context = engine.planContext()
        val done = effectivePlan.steps.filter { it.state == PlanState.DONE }
        val failed = effectivePlan.steps.filter { it.state == PlanState.FAILED || it.state == PlanState.BLOCKED }
        // 1.30.0 (E10): EMPTY steps are never counted as done —
        // they are named separately in the summary, honestly.
        val empty = effectivePlan.steps.filter { it.state == PlanState.EMPTY }
        val summary = buildString {
            if (allDone) {
                append("Plan poora ho gaya — ")
                append(done.joinToString("; ") { "${it.title}: ${it.evidence.take(120)}" })
                if (empty.isNotEmpty()) append(" Kuch nahi mila: ${empty.joinToString(", ") { it.title }}.")
            } else if (continuable) {
                // 1.36.19 (C3): the plan continues — the done steps
                // are named, the remaining steps are named, and the
                // user hears that the work goes on (not that it failed).
                append("Plan ka pehla hissa ho gaya — ")
                append("Ho gaya: ${done.joinToString(", ") { it.title }}. ")
                val remaining = effectivePlan.steps.filter { it.state == PlanState.PENDING || it.state == PlanState.RUNNING }
                if (remaining.isNotEmpty()) append("Baaki: ${remaining.joinToString(", ") { it.title }} — aage continue kar raha hoon. ")
                if (empty.isNotEmpty()) append("Kuch nahi mila: ${empty.joinToString(", ") { it.title }}. ")
            } else {
                append("Plan ruk gaya — ")
                failed.forEach { append("${it.title} nahi hua (${it.evidence.take(120)}). ") }
                if (done.isNotEmpty()) append("Ho gaya: ${done.joinToString(", ") { it.title }}. ")
                if (empty.isNotEmpty()) append("Kuch nahi mila: ${empty.joinToString(", ") { it.title }}. ")
                if (justSkipped.isNotEmpty()) append("Shuru nahi hue: ${justSkipped.joinToString(", ") { it.title }}. ")
                append("Jo kaam ruka hai uske liye upar wali detail dekho, phir dobara bolo.")
            }
        }
        JarvisStateRepository.addChatMessage("Jarvis", summary)
        engine.planPersistChat()
        runCatching {
            engine.planMemoryIndex().indexTurn(
                System.currentTimeMillis().toString(),
                ChatSummary.summarize(effectivePlan.goal, summary),
                // 1.81.0: summary lands in the plan's own section.
                effectivePlan.sectionId.ifBlank {
                    JarvisStateRepository.currentSectionId()
                }
            )
        }
        // 1.36.19 (C3): a CONTINUABLE plan is saved NOT completed
        // (resumePersistedPlan only resumes non-completed plans)
        // with a FRESH budget snapshot — the resumed chunk gets a
        // fresh 15-min window. The journal records the continuation
        // (kind PLAN, chunkIndex, done-step count) for the Work tab.
        if (continuable) {
            taskBudget = TaskBudget()
            runCatching {
                val dayKey = TaskJournal.dayKeyFor(now)
                val id = TaskJournal.entryId(TaskKind.PLAN, effectivePlan.goal, dayKey)
                val existing = TaskJournalStore.load().firstOrNull { it.id == id }
                TaskJournalStore.upsert(
                    JournalEntry(
                        id = id,
                        kind = TaskKind.PLAN,
                        goal = effectivePlan.goal,
                        chunkIndex = (existing?.chunkIndex ?: 0) + 1,
                        status = JournalStatus.QUEUED,
                        stepIndex = done.size,
                        trajectory = done.map { it.title },
                        llmCallsUsed = 0,
                        workUnitsDone = 0,
                        skillId = "",
                        remainingSkillSteps = emptyList(),
                        browserTaskId = "",
                        browserUrl = "",
                        createdAtMs = existing?.createdAtMs ?: now,
                        updatedAtMs = now,
                        dayKey = dayKey
                    )
                )
            }
        }
        val completedPlan = effectivePlan.copy(
            completed = !continuable,
            currentStepId = null,
            updatedAtMs = System.currentTimeMillis(),
            budget = taskBudget?.snapshot()
        )
        AgentPlanStore.save(context, completedPlan)
        publish(completedPlan)
        JarvisStateRepository.setAgentState(
            AgentRunState.IDLE,
            if (allDone) "Plan complete" else if (continuable) "Plan continue ho raha hai" else "Plan stopped"
        )
        JarvisStateRepository.setCurrentGoal("")
        engine.planClearTaskState()
        if (allDone) {
            // 1.9.0 (v2): DONE is chat-posted, NOT spoken here —
            // the verification gate speaks the verdict. Typed refs
            // travel on the result for the Talker's re-read.
            engine.planReportExecutorResult(
                ExecutorResultStatus.DONE,
                summary.take(300),
                "plan complete",
                speakResult = false, chatResult = true,
                evidenceJson = EvidenceRefs.toJson(refs)
            )
        } else if (continuable) {
            // 1.36.19 (C3): BLOCKED, not FAILED — the plan is
            // paused mid-work and resumes from the persisted plan
            // (backstop / FGS start). The summary is spoken here
            // (the gate does not speak for a non-DONE outcome).
            engine.planReportExecutorResult(
                ExecutorResultStatus.BLOCKED,
                summary.take(300),
                "plan continuable: ${done.size} steps done, ${effectivePlan.steps.size - done.size} remaining",
                speakResult = false, chatResult = false
            )
            engine.planSpeak(summary)
        } else {
            // FAILED is not verified — the summary is spoken here,
            // exactly as v1 did.
            engine.planReportExecutorResult(
                ExecutorResultStatus.FAILED,
                summary.take(300),
                "plan stopped: ${failed.joinToString(", ") { it.title }}",
                speakResult = false, chatResult = false
            )
            engine.planSpeak(summary)
        }
        // 1.30.0 (G15): a terminal transition records one version
        // (goal + steps + outcome + why it changed).
        AgentPlanStore.saveVersion(
            context, completedPlan,
            if (allDone) "done" else if (continuable) "continuable" else "stopped",
            summary.take(300)
        )
        // 2.3.7 L4: StatusBus ek sach + upkeep runner ka asal
        // kaam-khatm trigger (din me ek baar, report chat me).
        MusePattern235.StatusBus.publish(
            "plan",
            if (allDone) "Kaam poora: ${effectivePlan.goal.take(80)}"
            else if (continuable) "Kaam jaari: ${effectivePlan.goal.take(80)}"
            else "Kaam ruka: ${effectivePlan.goal.take(80)}")
        upkeepAfterKaam(context)
        // 1.36.19 (C3): a CONTINUABLE plan resumes (backstop / FGS
        // start) — it does NOT chain phase 2 or start the next
        // queued goal now. Those run when the plan actually
        // finishes (the normal finishPlan path on the resume).
        if (continuable) return
        // 1.31.0 (T-7): a phased plan chains its phase 2 FIRST
        // (with the phase-1 outcome as context) — ahead of any
        // user-queued goal. A failed / stopped phase 1 drops its
        // phase 2 instead (queued copy included): the rest of the
        // goal cannot run on a half-done phase 1.
        // 1.30.0 (P2.3): chain the next queued goal, if any — the
        // new plan runs inside this same job, never a fresh launch.
        if (allDone && pendingPhase2 != null) {
            chainPhase2IfPending(effectivePlan)
        } else {
            dropPendingPhase2IfAbandoned()
            dequeueAndStartNext()
        }
    }

    /** Drain the P2.3 queue, dropping every entry equal to [goal]
     *  and re-enqueuing the rest in order. Returns true when at
     *  least one entry was dropped. The queue holds at most 2
     *  entries, so the drain is trivial — and a user goal queued
     *  ahead of the phase-2 entry is never lost or reordered. */
    private fun drainQueuedGoal(goal: String): Boolean {
        val context = engine.planContext()
        val kept = ArrayList<String>()
        var dropped = false
        while (true) {
            val g = AgentPlanStore.dequeuePlanGoal(context) ?: break
            if (g == goal) dropped = true else kept.add(g)
        }
        kept.forEach { AgentPlanStore.enqueuePlanGoal(context, it) }
        return dropped
    }

    /**
     * 1.31.0 (T-7): drop a pending phase 2 — called when its
     * phase 1 did NOT finish (failed / stopped / superseded) and
     * when a new goal supersedes the plan in startNewPlan.
     * The queued copy goes with it (drain above). No-op when
     * nothing pends.
     */
    private fun dropPendingPhase2IfAbandoned() {
        val pending = pendingPhase2 ?: return
        pendingPhase2 = null
        if (pending.enqueued) drainQueuedGoal(pending.goal)
        JarvisStateRepository.addDiagnostic(
            "plan", "PHASE2_DROPPED",
            "Phase 1 poora nahi hua — phase-2 goal drop kar diya: '${pending.goal.take(80)}'."
        )
    }

    /**
     * 1.31.0 (T-7): chain a phased plan's phase 2 after a DONE
     * phase 1. The queued copy (if any) is extracted by the same
     * drain, so it cannot fire twice; the phase-2 goal is then
     * started with the phase-1 outcome (DONE steps + evidence,
     * capped) as context — no user re-ask. Runs inside this same
     * job (startNewPlan → runPlan). The phase-2 plan's own
     * finishPlan dequeues any remaining user-queued goals
     * afterwards. A phase-2 plan that is itself phased chains
     * phase 3 the same way.
     */
    private suspend fun chainPhase2IfPending(finishedPlan: AgentPlan) {
        val pending = pendingPhase2 ?: return
        pendingPhase2 = null
        if (pending.enqueued && !drainQueuedGoal(pending.goal)) {
            JarvisStateRepository.addDiagnostic(
                "plan", "PHASE2_QUEUE_MISSING",
                "Phase-2 goal queue me nahi mila (pehle hi nikal gaya?) — memory wali copy se chain kar raha hoon."
            )
        }
        val outcome = finishedPlan.steps.filter { it.state == PlanState.DONE }
            .joinToString("; ") { "${it.title}: ${it.evidence.take(120)}" }
            .take(600)
        val goal = buildString {
            append(pending.goal)
            if (outcome.isNotBlank()) append("\n\nPhase 1 ka result: $outcome")
        }
        JarvisStateRepository.addChatMessage(
            "Jarvis",
            "Pehla hissa poora hua — ab baaki kaam shuru kar raha hoon."
        )
        engine.planPersistChat()
        startNewPlan(goal)
    }

    /** Decline aborts the WHOLE plan (not just the step): the
     *  current step is BLOCKED, the rest SKIPPED, the plan is
     *  terminal (never auto-resumed — only a fresh user command
     *  starts a new one). */
    private suspend fun abortPlan(plan: AgentPlan, step: PlanStep, reason: String) {
        val context = engine.planContext()
        var p = updateStep(plan, step.id) {
            it.copy(state = PlanState.BLOCKED, evidence = "Blocked: $reason")
        }
        val now = System.currentTimeMillis()
        p = p.copy(
            steps = p.steps.map {
                if (it.state == PlanState.PENDING || it.state == PlanState.RUNNING) {
                    it.copy(state = PlanState.SKIPPED, updatedAtMs = now)
                } else it
            },
            completed = true,
            currentStepId = null,
            updatedAtMs = now,
            budget = taskBudget?.snapshot()
        )
        AgentPlanStore.save(context, p)
        publish(p)
        // 1.30.0 (G15): a terminal transition records one version.
        // No dequeue here (P2.3): the user declined — a queued goal
        // must NOT auto-start after a stop.
        AgentPlanStore.saveVersion(context, p, "aborted", reason)
        JarvisStateRepository.addChatMessage("Jarvis", "Theek hai, plan rok diya — '${step.title}': $reason.")
        engine.planPersistChat()
        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Plan stopped by user")
        JarvisStateRepository.setCurrentGoal("")
        engine.planClearTaskState()
        // 1.8.0: DECLINED, unannounced — already fully in chat AND
        // spoken below.
        engine.planReportExecutorResult(
            ExecutorResultStatus.DECLINED,
            "User ne plan rok diya — '${step.title}': $reason",
            "plan aborted", speakResult = false, chatResult = false
        )
        engine.planSpeak("Theek hai, plan rok diya.")
    }

    /** No reply to a question: the plan stays BLOCKED and
     *  persisted (resumable — the next service recreation re-asks
     *  once). No speak here: the question was already spoken. */
    private suspend fun parkBlocked(plan: AgentPlan, step: PlanStep, reason: String) {
        val context = engine.planContext()
        val p = updateStep(plan, step.id) {
            it.copy(state = PlanState.BLOCKED, evidence = "Blocked: ${reason.take(300)}")
        }.copy(
            currentStepId = null,
            updatedAtMs = System.currentTimeMillis(),
            budget = taskBudget?.snapshot()
        )
        AgentPlanStore.save(context, p)
        publish(p)
        // 1.8.0: BLOCKED, fully announced — nothing was spoken for
        // this park (the question was already spoken), so the
        // Talker must tell the user the plan is waiting.
        engine.planReportExecutorResult(
            ExecutorResultStatus.BLOCKED,
            reason.take(300),
            "plan parked BLOCKED"
        )
        JarvisStateRepository.setAgentState(AgentRunState.IDLE, "Plan blocked — ${reason.take(80)}")
        JarvisStateRepository.setCurrentGoal("")
        engine.planClearTaskState()
        // 2.3.7 L4 BLOCKED producer asal caller: automation ka
        // RUNNING run khula ho to run-history me BLOCKED terminal
        // (OK ka jhooth nahi) + report; provenance fact citation
        // ke saath; StatusBus ek sach. Sab best-effort — park ka
        // asal kaam inpar atke nahi.
        runCatching {
            BlockedRun237.recordBlockedForGoal(context, plan.goal, reason)
        }
        runCatching {
            val citation = MemoryMap.recordBlockedKaam(
                plan.goal, reason, plan.sectionId)
            JarvisStateRepository.addDiagnostic(
                "memory", "BLOCKED_FACT", citation.take(200))
        }
        MusePattern235.StatusBus.publish(
            "plan", "Kaam atka: ${reason.take(120)}",
            agliChaal = "user ka haath chahiye")
        upkeepAfterKaam(context)
        // 1.30.0 (T-5): a parked plan NOTIFIES, not just a chat
        // line — a BLOCKED plan used to wait silently for days.
        // notifyOnly dedupes once per day per plan (the chat line
        // above already landed via planReportExecutorResult); the
        // backstop tick re-nudges on app-open via the same helper.
        ChainFailureSurfacer.notifyOnly(
            context,
            "plan_parked_${plan.planId}",
            "Jarvis — kaam ruka hua hai",
            "Plan '${plan.goal.take(60)}' ruk gaya: ${reason.take(150)}"
        )
    }

    /**
     * 1.31.0 (P4.2): the failed-verification evidence block for an
     * escalation packet — step kind, what the step was supposed to
     * do (expected: title + detail), what actually happened
     * (observed: the failure reason, which already carries the
     * step's own evidence text — e.g. the SHELL_SETTING read-back
     * mismatch — plus the W7 failure screenshot path), and how many
     * fix attempts were spent. Main reads this instead of
     * re-running the same check blind. Kept well under the
     * escalate() 5000-char error cap. No user content beyond the
     * step's own title/detail (the plan goal is never in here).
     */
    private fun buildEscalationEvidence(
        step: PlanStep,
        failureReason: String,
        fixAttemptsUsed: Int
    ): String = buildString {
        append("kind=${step.kind}")
        append("\nexpected: ${step.title} — ${step.detail.take(300)}")
        append("\nobserved: ${failureReason.take(800)}")
        append("\nfix attempts used: $fixAttemptsUsed/${TaskBudgetDefaults.FIX_ATTEMPTS_PER_UNIT}")
    }.take(2000)

    /** R1 (§4.3): best-effort escalation to the Main Executor.
     *  Never throws, never blocks the park — a failed escalate is
     *  just a diagnostic; the PARK itself is the user-visible
     *  outcome. Packet carries goal + tried kinds + error only —
     *  never the user's personal content. 1.28.5 (E7): returns
     *  whether the packet actually reached Main, so the caller
     *  can tell the user honestly instead of always claiming
     *  "Main ko bhej diya hai". */
    private suspend fun escalateToMain(
        plan: AgentPlan,
        triedKinds: List<String>,
        error: String,
        need: String
    ): Boolean {
        return runCatching {
            val result = HubGithubClient.escalate(
                engine.planContext(),
                goal = plan.goal,
                tried = triedKinds,
                error = error,
                need = need
            )
            if (result is HubGithubClient.EscalateResult.Err) {
                JarvisStateRepository.addDiagnostic(
                    "plan", "ESCALATE_FAIL",
                    "Main ko escalate nahi ho paya: ${result.message.take(120)}"
                )
            }
            result is HubGithubClient.EscalateResult.Ok
        }.getOrDefault(false)
    }

    /** Cancellation demotion: RUNNING -> PENDING (attempts kept).
     *  Saves ONLY when the file still holds this plan — a newer
     *  plan may already have overwritten it. */
    private fun demoteRunningStep(plan: AgentPlan) {
        val context = engine.planContext()
        val running = plan.steps.firstOrNull { it.state == PlanState.RUNNING } ?: return
        val onDisk = AgentPlanStore.load(context)
        if (onDisk?.planId != plan.planId) return
        val demoted = updateStep(plan, running.id) {
            it.copy(
                state = PlanState.PENDING,
                evidence = (it.evidence + " | interrupted by kill — verifying before re-running")
                    .trim().trimStart('|').trim()
            )
        }.copy(currentStepId = null, updatedAtMs = System.currentTimeMillis())
        AgentPlanStore.save(context, demoted)
        publish(demoted)
    }

    // ---- Ask / gate ----

    /** R1 (no-step): the ONLY voice-ask primitive left in the
     *  executor. Called ONLY from (a) a hard gate (gateStep /
     *  destructive overwrite confirm) and (b) the PARK-resume path
     *  after the user re-engages. NEVER called mid-task for a
     *  clarification — those PARK (Blocked + Talker tells the
     *  user) instead of asking. One spoken question via askUserVoice
     *  (B-M8: never wait on an unspoken question). Sets
     *  WAITING_USER_REPLY while asking. */
    private suspend fun askUserOnce(question: String): AskResult {
        JarvisStateRepository.setAgentState(
            AgentRunState.WAITING_USER_REPLY,
            "Waiting for your voice answer..."
        )
        JarvisStateRepository.addChatMessage("Jarvis", question)
        engine.planPersistChat()
        val reply = engine.planAsk(question)
        if (reply.isNullOrBlank()) return AskResult.NoReply
        JarvisStateRepository.addChatMessage("You", reply)
        engine.planPersistChat()
        if (engine.planIsDecline(reply)) return AskResult.Declined
        return AskResult.Answered(reply)
    }

    /**
     * F1 (1.28.0): ToolRegistry gates are enforced here — the
     * planner's needsGate flag alone NEVER decides. The engine's
     * checkExecutionGate still runs first (pay/send-like wording);
     * then the registry gate decides via the pure
     * [ToolRegistry.shouldAskForStep]: SENSITIVE always asks (a
     * GMAIL_SEND / SUPABASE_TABLES step with needsGate=false still
     * asks), CONFIRM asks once per plan step (gateAskedSteps), SAFE
     * asks only when the planner flagged needsGate. The destructive
     * SHELL_APP hard-block stays in executeShellApp as the model
     * (a CONFIRM ask there is not enough for uninstall/clear/disable
     * without needsGate).
     */
    /** 2.3.7 L4 upkeep asal trigger: kaam khatm/atka — din me
     * ek baar safai, report sirf chat line (bolna filler nahi).
     * Best-effort: upkeep fail ho to kaam ka nateeja na badle. */
    private fun upkeepAfterKaam(context: Context) {
        runCatching {
            EngineUpkeep237.runIfDue(context, kaamKhatmHua = true)
                ?.let { report ->
                    JarvisStateRepository.addChatMessage("Jarvis", report.line)
                    engine.planPersistChat()
                }
        }
    }

    private suspend fun gateStep(step: PlanStep, planId: String): GateResult {
        val payLike = PAY_WORDS.any {
            step.detail.lowercase().contains(it) || step.title.lowercase().contains(it)
        }
        val synthetic = AgentDecision(
            reply = "",
            thought = "plan gate",
            action = if (payLike) "TYPE_TEXT" else "NONE",
            text = step.detail.ifBlank { step.title }
        )
        val (outcome, reason) = engine.planCheckGate(synthetic)
        when (outcome) {
            JarvisAgentEngine.GateOutcome.ABORT_TASK -> return GateResult.Abort
            JarvisAgentEngine.GateOutcome.PAUSE_TASK -> return GateResult.Pause("gate question nahi boli ja saki: $reason")
            JarvisAgentEngine.GateOutcome.BLOCK_STEP -> return GateResult.Block("Gate ne kaam block kiya: $reason")
            JarvisAgentEngine.GateOutcome.ALLOW -> Unit
        }
        val gate = ToolRegistry.resolve(step.kind)?.gate ?: ToolRegistry.GateLevel.SAFE
        val askedKey = "$planId/${step.id}"
        if (!ToolRegistry.shouldAskForStep(gate, step.needsGate, askedKey in gateAskedSteps)) {
            return GateResult.Allow
        }
        gateAskedSteps.add(askedKey)
        // 2.3.7 L4: deferred tool detail diagnostic me (schema
        // asal call-site) — user ko step/schema kabhi nahi dikhta.
        JarvisStateRepository.addDiagnostic(
            "plan", "GATE_TOOL", ToolSchema237.detailLine(step.kind).take(200))
        val result = when (val ans = askUserOnce(
            "'${step.title}' sensitive hai — ${step.detail.take(120)}. Kar dun?"
        )) {
            is AskResult.Answered -> if (engine.planIsDecline(ans.answer)) GateResult.Abort else GateResult.Allow
            is AskResult.Declined -> GateResult.Abort
            is AskResult.NoReply -> GateResult.Pause("sensitive kaam ka sawal poocha, jawab nahi aaya")
        }
        // 2.3.7 L4 gate record: faisla hash ke saath record,
        // title/detail text kabhi store nahi.
        runCatching {
            EngineUpkeep237.recordGateDecision(
                kind = gate.name, tool = step.kind,
                actionHash = ApprovalGate.hashOf(
                    step.kind, step.title + "|" + step.detail),
                via = "PLAN_ASK",
                approved = result == GateResult.Allow)
            // 2.3.9 A6: wahi record BrainSettingsCard gate UI
            // me dikhta hai — diagnostic me user-line ka roop
            // (hash/text kabhi nahi).
            EngineUpkeep237.gateRecords().lastOrNull()?.let { rec ->
                JarvisStateRepository.addDiagnostic(
                    "plan", "GATE_RECORD",
                    GateRecordUi239.line(rec, "abhi").take(200))
            }
        }
        return result
    }

    // ---- Step dispatch (R2.7: ToolRegistry resolve + trajectory) ----

    // R2.7: per-run trajectory, appended by executeStep and merged
    // into the persisted plan by updateStep (the post-execution
    // choke point). Cleared at every runPlan start so entries never
    // leak across plans. Tool name + outcome + verdict only — no
    // args, no content (mini-swe shape).
    private val runTrajectory = ArrayList<PlanTrajectoryEntry>()

    // 2.3.9 A6: UPDATE_PLAN ke naye step — handler yahan rakhta
    // hai, runPlan ka Done branch bache PENDING step in se
    // badal kar save karta hai (handler ke paas loop ka
    // `current` nahi hai; sirf store likhna loop overwrite kar
    // deta, isliye ye ek-haath wala rasta hai). Ek baar kharch.
    private var pendingPlanRewrite239: List<PlanStep>? = null

    /**
     * W3 (1.30.0): one step never runs past the remaining watchdog
     * — a hung step used to run forever (the watchdog was checked
     * only between steps). The timeout cancels the step and fails
     * it honestly; the Failed branch then parks or escalates like
     * any other failure. The bound is the REMAINING watchdog, so a
     * step started at minute 14 gets ~1 min, never a fresh 15.
     */
    private suspend fun executeStepTimed(step: PlanStep, plan: AgentPlan, budget: TaskBudget): StepOutcome {
        // 2.4.5 Lane C: 1-second grace wala purana rasta
        // band — watchdog khatm/lambe-kind kam samay par
        // step shuru hi nahi, Blocked park (continuable,
        // fix-attempt nahi jalega, extension-retry bhi
        // dobara nahi chalayega). Faisla LambeStep245.
        val watchdogTotalMs = budget.watchdogMinutes * 60_000L
        val remainingMs = LambeStep245.remainingMs(
            budget.watchdogMinutes, budget.startedAtMs,
            System.currentTimeMillis())
        // Park par fresh budget snapshot: warna resume par
        // remaining wahi kam/khatm bachta aur wahi park
        // loop banta (continuable finishPlan wala hi
        // precedent — fresh 15-min window, user ke
        // dobara bolne par hi resume hota hai).
        if (LambeStep245.faisla(
                step.kind, remainingMs, watchdogTotalMs) !=
            LambeStep245.Faisla.SHURU) {
            taskBudget = TaskBudget()
        }
        when (LambeStep245.faisla(
            step.kind, remainingMs, watchdogTotalMs)) {
            LambeStep245.Faisla.WATCHDOG_KHATM ->
                return StepOutcome.Blocked(
                    LambeStep245.watchdogKhatmLine(
                        step.title, budget.watchdogMinutes))
            LambeStep245.Faisla.LAMBE_KAM_SAMAY ->
                return StepOutcome.Blocked(
                    LambeStep245.lambeKamSamayLine(
                        step.title, step.kind, remainingMs,
                        LambeStep245.floorMs(
                            step.kind, watchdogTotalMs)))
            LambeStep245.Faisla.SHURU -> Unit
        }
        return withTimeoutOrNull(remainingMs) { executeStep(step, plan) }
            ?: StepOutcome.Failed(
                LambeStep245.timeoutLine(
                    step.title, budget.watchdogMinutes)
            )
    }

    /**
     * W7 (1.30.0): visual proof for a failed step — one screenshot
     * via Shizuku screencap (the same command SHELL_SCREENSHOT
     * uses). Best-effort: null when Shizuku is down or the write
     * fails; a failure is never hidden behind a screenshot error.
     */
    private suspend fun captureFailureScreenshot(plan: AgentPlan): String? {
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) return null
        val path = "/sdcard/Jarvis/screenshots/plan-${plan.planId.take(8)}-${System.currentTimeMillis()}.png"
        return runCatching {
            val r = ShizukuManager.exec(ShellAutomation.screenshotCommand(path), 30_000)
            if (r.isSuccess) path else null
        }.getOrNull()
    }

    private suspend fun executeStep(step: PlanStep, plan: AgentPlan): StepOutcome {
        // R2.7: resolve through the registry first. An unknown kind
        // fails with the T-NO-HANDLER marker (the self-extension
        // detector keys on it) instead of silently doing nothing.
        val tool = ToolRegistry.resolve(step.kind)
        if (tool == null) {
            val outcome = StepOutcome.Failed("Unknown kaam kind: ${step.kind} (T-NO-HANDLER)")
            recordStepOutcome(step, outcome)
            return outcome
        }
        // 1.30.0 (W5): execution counters — one network/shell call
        // counted per step execution (diagnostic granularity: a
        // multi-call step counts once, so the counters describe
        // what ran, never a billing-grade call count).
        when (step.kind) {
            "SHELL_TAP", "SHELL_TYPE", "SHELL_SCREENSHOT", "SHELL_APP", "SHELL_SETTING" ->
                taskBudget?.noteShellCall()
            // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the FILE_* plan
            // tools run through the Shizuku shell too.
            "FILE_LIST", "FILE_READ", "FILE_WRITE", "FILE_COPY",
            "FILE_MOVE", "FILE_DELETE", "FILE_SEARCH", "FILE_INSTALL_APK" ->
                taskBudget?.noteShellCall()
            "HTTP_CHECK", "GMAIL_SEND", "GMAIL_READ", "DRIVE_READ", "DRIVE_UPLOAD",
            "CALENDAR_LIST", "CALENDAR_CREATE", "GITHUB_PUSH", "SUPABASE_TABLES",
            "VERCEL_DEPLOY", "BROWSER_JOB", "SCHEDULE_CREATE", "SCHEDULE_LIST" ->
                taskBudget?.noteNetworkCall()
        }
        val outcome = when (step.kind) {
            "BUILD" -> executeBuild(step, plan)
            "GITHUB_PUSH" -> executeGithubPush(step, plan)
            "SUPABASE_TABLES" -> executeSupabaseTables(step, plan)
            "VERCEL_DEPLOY" -> executeVercelDeploy(step, plan)
            "HTTP_CHECK" -> executeHttpCheck(step)
            // Track E #27: Gmail/Drive via the hub's direct Google
            // OAuth (no tokens on the phone — hub calls Google).
            "GMAIL_SEND" -> executeGmailSend(step)
            "GMAIL_READ" -> executeGmailRead(step)
            "DRIVE_READ" -> executeDriveRead(step)
            // 1.30.0 (G1): the planner can now emit these — they
            // were in the registry's blind spot (prompt named 6).
            "CALENDAR_LIST" -> executeCalendarList(step)
            "CALENDAR_CREATE" -> executeCalendarCreate(step)
            "DRIVE_UPLOAD" -> executeDriveUpload(step)
            "NOTIFY" -> executeNotify(step)
            "SCHEDULE_CREATE" -> executeScheduleCreate(step)
            "SCHEDULE_LIST" -> executeScheduleList(step)
            // 1.15.0 (R0 Whop browser): headless WebView job — the
            // JobEngine drives a page by steps (goto/click/type/
            // extract/screenshot). Session/captcha/foreground failures
            // park as BLOCKED (user help needed), everything else Failed.
            "BROWSER_JOB" -> executeBrowserJob(step)
            // 1.26.0 (power features — spec §5.3): shell-first phone
            // automation (AccessibilityService is the fallback).
            "SHELL_TAP" -> executeShellTap(step)
            "SHELL_TYPE" -> executeShellType(step)
            "SHELL_SCREENSHOT" -> executeShellScreenshot(step)
            "SHELL_APP" -> executeShellApp(step)
            "SHELL_SETTING" -> executeShellSetting(step)
            // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the files-on-device
            // plan tools — one runner (FileToolRunner) shared with
            // the planner actions, so the two can never drift. The
            // gate (gateStep, via ToolRegistry) already asked for
            // CONFIRM / SENSITIVE kinds before this runs.
            "FILE_LIST", "FILE_READ", "FILE_WRITE", "FILE_COPY",
            "FILE_MOVE", "FILE_DELETE", "FILE_SEARCH", "FILE_INSTALL_APK" ->
                executeFile(step)
            // 2.3.7 L4: HAND_TO_USER plan me asal park — login/
            // captcha/OTP/paise par kaam user ke haath, BLOCKED
            // producer yahi se (parkBlocked run-history likhta hai).
            "HAND_TO_USER" -> StepOutcome.Blocked(
                parseDetailRest(step.detail, "handReason")
                    ?: step.detail.ifBlank {
                        "Ye kaam aapko khud karna hai bhai."
                    })
            // 2.3.9 A6: teen bache handler asal kaam ke saath
            // (PlanHandler239 logic; paisa/send/delete par
            // confirm gate, sach status — caller-dead nahi).
            "DELEGATE" -> executeDelegate239(step)
            "UPDATE_PLAN" -> executeUpdatePlan239(step, plan)
            "HIDDEN_DISPLAY_RUN" -> executeHiddenDisplay239(step)
            // Unreachable after the registry resolve above (kept as a
            // safety net — see the T-NO-HANDLER comment there).
            else -> StepOutcome.Failed("Unknown kaam kind: ${step.kind} (T-NO-HANDLER)")
        }
        recordStepOutcome(step, outcome)
        return outcome
    }

    // ---- 2.3.9 A6: DELEGATE / UPDATE_PLAN / HIDDEN_DISPLAY_RUN ----

    /**
     * 2.3.9 checker B2/M1: risky plan kaam (paisa/send/delete/
     * public/live) ka confirm SCREEN-TAP ApprovalCard se hi —
     * voice haan akela kabhi nahi (purana askUserOnce voice-ask
     * in do handler se hata). Card par kaam ka sach summary;
     * bandha kaam sirf waiter kholta hai, asal kaam handler
     * haan ke baad khud chalata hai. Reject/expire/STOP = false
     * (ApprovalGate waiter). Gate record host likhta hai
     * (ApprovalCardHost236, SCREEN_TAP) — yahan nakal nahi.
     */
    private suspend fun screenTapConfirm239(
        risky: String, title: String, kisko: String,
        kyaHoga: String, tool: String, canonical: String,
    ): Boolean {
        val kind = ApprovalGate.Kind.valueOf(
            PlanHandler239.cardKindNaam(risky))
        val req = ApprovalGate.request(
            kind = kind, title = title,
            // Checker minor: goal me password/URL-token ho to
            // card par nahi — cardSaaf query/token/mask karta hai.
            kisko = PlanHandler239.cardSaaf(kisko).take(900),
            kyaHoga = kyaHoga, tool = tool, canonicalArgs = canonical)
        val waiter = ApprovalGate.waiter(req.id)
        ApprovalGate.registerWork(req.id) {
            waiter.complete(true)
            "Haan mil gayi bhai — bandha kaam aage badha raha hun."
        }
        runCatching {
            val ctx = engine.planContext()
            val intent = android.content.Intent(
                ctx, com.jarvis.autonomous.ui.MainActivity::class.java
            ).addFlags(
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ctx.startActivity(intent)
        }
        JarvisStateRepository.addChatMessage(
            "Jarvis",
            "$risky wala kaam hai bhai — screen par ApprovalCard " +
                "me 'Haan, karo' tap karo, tabhi chalega. " +
                "Voice haan akela nahi chalega.")
        engine.planPersistChat()
        val haan = withTimeoutOrNull(5 * 60_000L + 5_000L) {
            waiter.await()
        } ?: false
        if (!haan) runCatching { ApprovalGate.reject(req.id) }
        return haan
    }

    /**
     * DELEGATE plan handler: bounded sub-task engine ke asal
     * sub-loop ko (planExecuteDecision — wahi gate/RiskGuard
     * har sub-act par). Paisa/send/delete/public sub-task par
     * pehle screen-tap ApprovalCard confirm (checker M1) —
     * voice haan akela kabhi nahi. Shabd-soochi choot jaye to
     * bhi sub-loop ke asal act par ApprovalCard bachav hai
     * (JarvisAgentEngine) — ye partial sach naam se hai.
     * Nateeja sach: REPORTED hi Done, budget/disabled/fail
     * Failed naam se (PlanHandler239).
     */
    private suspend fun executeDelegate239(step: PlanStep): StepOutcome {
        val task = PlanHandler239.delegateTask(step.detail, step.title)
        if (task.isBlank()) {
            return StepOutcome.Failed("DELEGATE me sub-task hi nahi diya gaya bhai.")
        }
        val risky = PlanHandler239.riskyWajah(task)
        if (risky != null) {
            val approved = screenTapConfirm239(
                risky = risky,
                title = "Sub-task confirm karo bhai",
                kisko = task.take(300),
                kyaHoga = "Ye $risky wala sub-task screen tap ki " +
                    "haan ke baad ek hi baar chalega; voice/model " +
                    "haan akela kaafi nahi.",
                tool = "DELEGATE", canonical = task)
            if (!approved) {
                return StepOutcome.Blocked(
                    "Screen-tap haan nahi mili bhai (mana/expire/STOP) — " +
                        "$risky wala sub-task nahi chalaya."
                )
            }
        }
        val decision = AgentDecision(
            reply = "", thought = "plan delegate",
            action = "DELEGATE", delegateTask = task.take(500)
        )
        val (gateOutcome, gateReason) = engine.planCheckGate(decision)
        if (gateOutcome != JarvisAgentEngine.GateOutcome.ALLOW) {
            return StepOutcome.Blocked(
                "Gate ne sub-task roka bhai: $gateReason — bina gate paar kiye nahi chalaya."
            )
        }
        val summary = engine.planExecuteDecision(decision)
        val (ok, line) = PlanHandler239.delegateSach(summary)
        return if (ok) StepOutcome.Done(line) else StepOutcome.Failed(line)
    }

    /**
     * UPDATE_PLAN plan handler: nayi checklist asal step bane
     * (KIND: prefix registry kind, saadi line bounded DELEGATE;
     * risky line needsGate). Splice runPlan Done branch karta
     * hai (pendingPlanRewrite239) — ho chuke step kabhi nahi
     * udte, bache PENDING hi badalte hain. Registry gate
     * CONFIRM hai, gateStep pehle poochh chuka hota hai.
     */
    private fun executeUpdatePlan239(step: PlanStep, plan: AgentPlan): StepOutcome {
        val planText = PlanHandler239.detailRest(step.detail, "planText")
            ?: step.detail
        val items = PlanHandler239.planItems(planText)
        if (items.isEmpty()) {
            return StepOutcome.Failed("UPDATE_PLAN me nayi checklist hi nahi di gayi bhai — plan waisa hi rakha.")
        }
        val now = System.currentTimeMillis()
        val naye = PlanHandler239.nayeSteps(
            items,
            ToolRegistry.all().map { it.name }.toSet(),
            "upd-${plan.planId.take(8)}-$now",
            now
        )
        pendingPlanRewrite239 = naye
        return StepOutcome.Done(
            "Plan badal diya bhai — bacha kaam ab ${naye.size} hisse me hai: " +
                naye.joinToString("; ") { it.title.take(60) }.take(300)
        )
    }

    /**
     * HIDDEN_DISPLAY_RUN plan handler: confirm gate registry
     * CONFIRM (gateStep poochh chuka; gate gayab ho to
     * fail-closed park). Helper/display sach jaanch
     * (PlanHandler239.hiddenFaisla) — band ho to park, main
     * screen par chupke kabhi nahi. Browser steps hon to asal
     * run virtual-display wale background tab par (tab ka
     * displayId + host dono verify; headless fallback ko
     * hidden kabhi nahi kahenge). Sirf goal/app ho to partial
     * sach park. 2.3.9 checker B2 + RE-GATE B2-bacha: steps
     * me koi bhi ACT step (click/tap/type/js/fill/upload/
     * ajnabi — PlanHandler239.hiddenActHai) ho to shabd mile
     * ya na mile pehle screen-tap ApprovalCard HAMESHA (steps
     * ka sach summary card par, type/fill value kabhi nahi)
     * — voice haan akela kabhi nahi; downstream bachav
     * hidden ke liye hai hi nahi (JarvisJobEngine me
     * ApprovalCard nahi), isliye card yahi lagta hai. Sirf
     * padhna/goto steps hon (aur risky shabd bhi na ho) to
     * card nahi, par sach line chat me jaati hai.
     * Captcha/login par tab saamne (foreground Browser) la
     * kar Blocked — user visible solve kare, auto-solve
     * kabhi nahi; saamne na la paye to partial sach park,
     * tab rakha rehta hai. Kaam khatm/fail par hidden tab
     * band (leak nahi). STOP: executeStepTimed watchdog +
     * maujooda STOP rasta job ko cancel karta hai.
     */
    private suspend fun executeHiddenDisplay239(step: PlanStep): StepOutcome {
        val gate = ToolRegistry.resolve("HIDDEN_DISPLAY_RUN")?.gate
        if (gate == null || gate == ToolRegistry.GateLevel.SAFE) {
            return StepOutcome.Blocked(
                "Hidden display ka confirm gate nahi mila bhai — bina confirm nahi chalaya."
            )
        }
        val goal = PlanHandler239.detailRest(step.detail, "goal")
            ?: step.title
        val app = parseDetailValue(step.detail, "app").orEmpty()
        val stepsJson = PlanHandler239.detailRest(step.detail, "steps")
        val ctx = engine.planContext()
        val phone = PhoneControlStore.load(ctx)
        val faisla = PlanHandler239.hiddenFaisla(
            helperAlive = phone.helperAlive,
            helperDisplayId = phone.helperDisplayId,
            paused = phone.paused,
            helperTrusted = phone.helperTrusted,
            hasBrowserSteps = !stepsJson.isNullOrBlank(),
            goal = goal, app = app
        )
        val displayId = when (faisla) {
            is PlanHandler239.HiddenFaisla.Park ->
                return StepOutcome.Blocked(faisla.wajah)
            is PlanHandler239.HiddenFaisla.Chalao -> faisla.displayId
        }
        val steps = runCatching { JSONArray(stepsJson) }.getOrNull()
            ?: return StepOutcome.Failed("HIDDEN_DISPLAY_RUN steps JSON parse nahi hua bhai.")
        // Checker RE-GATE-3 minor: khaali steps [] par tab khol
        // kar 0-step Done jhoothi safalta thi — sach Failed.
        if (steps.length() == 0) {
            return StepOutcome.Failed(
                "Hidden display steps khaali hain bhai — koi step " +
                    "diya hi nahi, kaam hua nahi kahunga.")
        }
        // Checker B2 + RE-GATE B2-bacha: act step ho to
        // screen-tap card HAMESHA — risky shabd mile ya na
        // mile ("Confirm" click + OTP type jaisa kaam shabd-
        // soochi se choot sakta hai, card nahi chootega).
        // Scan goal+steps par (value sirf scan me, card par
        // kabhi nahi — summary me action/nishana hi).
        // RE-GATE-3 B2-bacha2: goto URL ke tukde me logout/
        // confirm/pay/delete jaisa shabd ho to bhi card —
        // goto ka GET server-haal badal sakta hai.
        val risky = PlanHandler239.riskyWajah(
            goal + " " + stepsJson.orEmpty())
            ?: PlanHandler239.riskyUrlWajah(stepsJson.orEmpty())
        val actions = (0 until steps.length()).map { i ->
            steps.optJSONObject(i)?.optString("action").orEmpty()
        }
        val actHai = PlanHandler239.hiddenActHai(actions)
        if (actHai || risky != null) {
            val wajah = risky ?: "hidden act step"
            val jode = (0 until steps.length()).map { i ->
                val s = steps.optJSONObject(i)
                val action = s?.optString("action").orEmpty()
                    .ifBlank { "step" }
                val nishana = when (action) {
                    "goto" -> s?.optString("url").orEmpty()
                    // Asal click action naam; text = button ka
                    // label hi (type ka text value hota hai,
                    // wo kabhi nahi — neeche else selector hi).
                    "click_text", "click_link", "click_selector",
                    "tap_element" -> s?.optString("text").orEmpty()
                        .ifBlank { s?.optString("selector").orEmpty() }
                    // type/fill_form/js/paste: value/code card
                    // par kabhi nahi, sirf selector.
                    else -> s?.optString("selector").orEmpty()
                }
                action to nishana
            }
            val approved = screenTapConfirm239(
                risky = wajah,
                title = "Hidden display kaam confirm karo bhai",
                kisko = goal.take(200),
                kyaHoga = "Peeche (hidden display) ye steps " +
                    "chalenge:\n" +
                    PlanHandler239.stepsSummary(jode) +
                    "\nScreen tap ki haan ke baad ek hi baar; " +
                    "voice haan akela nahi.",
                tool = "HIDDEN_DISPLAY_RUN",
                canonical = goal + "|" + stepsJson.orEmpty())
            if (!approved) {
                return StepOutcome.Blocked(
                    "Screen-tap haan nahi mili bhai (mana/expire/STOP) — " +
                        "hidden display par $wajah wala kaam nahi chalaya.")
            }
        } else {
            // Sirf padhna/goto: card nahi chalega, par sach
            // line jaayegi — chupke bina bataye nahi.
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Hidden display par sirf padhna/goto steps " +
                    "hain bhai (koi click/type/js/extract act " +
                    "step nahi, aur goto URL me logout/confirm/" +
                    "pay/delete jaisa shabd bhi nahi), isliye " +
                    "screen-tap card nahi lagaya — page khulega " +
                    "aur padha jayega, koi act step nahi chalega.")
            engine.planPersistChat()
        }
        val tab = JarvisBackgroundBrowser.acquireBackgroundTab(
            ctx, "hidden-" + step.id, displayId = displayId, goal = goal
        ) ?: return StepOutcome.Blocked(
            "Hidden display par jagah nahi mili bhai (tab seema) — main screen par nahi chalaya."
        )
        if (tab.displayId != displayId || tab.virtualDisplayHost == null) {
            runCatching {
                withContext(Dispatchers.Main) {
                    JarvisBackgroundBrowser.closeTab(tab.id)
                }
            }
            return StepOutcome.Blocked(
                "Hidden display wala tab asal me peeche nahi laga bhai " +
                    "(display ${tab.displayId}) — headless ko hidden kah kar kaam nahi chalaya."
            )
        }
        val job = JSONObject().apply {
            put("id", step.id)
            put("steps", steps)
            put("user_turn", engine.currentUserTurnText())
        }
        var tabRakhna = false
        return try {
            val result = JarvisJobEngine(ctx).run(job, externalWebView = tab.webView)
            val finalUrl = result.optString("finalUrl", "")
            StepOutcome.Done(
                "Hidden display (display $displayId) par kaam ho gaya bhai — " +
                    "${result.optInt("steps", steps.length())} steps" +
                    if (finalUrl.isNotBlank()) "; final URL: $finalUrl" else ""
            )
        } catch (e: JarvisJobEngine.JobFailed) {
            val msg = e.message ?: "hidden display job fail hua"
            val lower = msg.lowercase()
            if (lower.contains("session_expired") || lower.contains("captcha") ||
                lower.contains("needs_foreground") || lower.contains("login")
            ) {
                // Checker B2: captcha/login VISIBLE — tab
                // saamne lao taaki user khud solve kare.
                // Auto-solve kabhi nahi. Saamne na la paye to
                // partial sach park, tab rakha (band nahi).
                tabRakhna = true
                val saamne = runCatching {
                    withContext(Dispatchers.Main) {
                        val url = tab.webView.url.orEmpty()
                        val host = JarvisBrowserHost.current
                        if (host == null || url.isBlank()) {
                            false
                        } else {
                            runCatching {
                                tab.virtualDisplayHost?.release()
                            }
                            JarvisBackgroundBrowser.switchTab(tab.id)
                            host.showLoadedPage(url)
                            val intent = android.content.Intent(
                                ctx,
                                com.jarvis.autonomous.ui
                                    .MainActivity::class.java
                            ).addFlags(
                                android.content.Intent
                                    .FLAG_ACTIVITY_NEW_TASK or
                                    android.content.Intent
                                    .FLAG_ACTIVITY_SINGLE_TOP)
                            ctx.startActivity(intent)
                            true
                        }
                    }
                }.getOrDefault(false)
                runCatching {
                    JarvisBackgroundBrowser
                        .releaseTaskBinding("hidden-" + step.id)
                }
                if (saamne) {
                    StepOutcome.Blocked(
                        "$msg — captcha/login wala tab saamne " +
                            "khol diya hai bhai, Browser me khud " +
                            "solve karo (auto-solve kabhi nahi " +
                            "karunga), phir dobara bolo.")
                } else {
                    StepOutcome.Blocked(
                        "$msg — partial sach bhai: captcha/login " +
                            "wala tab saamne nahi la paya (app UI " +
                            "band ya page URL nahi mila), tab " +
                            "peeche rakha hai — Jarvis khol kar " +
                            "Browser tab me khud solve karo, " +
                            "auto-solve kabhi nahi hoga.")
                }
            } else {
                StepOutcome.Failed(msg.take(300))
            }
        } catch (e: Exception) {
            StepOutcome.Failed(
                "Hidden display kaam fail: ${(e.message ?: e.javaClass.simpleName).take(200)}"
            )
        } finally {
            // Checker minor: hidden tab leak band — captcha/
            // login par rakha tab chhod kar har haal me band.
            if (!tabRakhna) {
                runCatching {
                    withContext(NonCancellable + Dispatchers.Main) {
                        JarvisBackgroundBrowser.closeTab(tab.id)
                    }
                }
            }
        }
    }

    /**
     * R3.6: run ONE registry tool from Live mode (Gemini Live
     * function call). The kind is gate-checked through ToolRegistry:
     * only GateLevel.SAFE executes here; CONFIRM / SENSITIVE kinds
     * are REFUSED with an error string (PARK — same as the R1
     * no-step rule; the 5 hard gates never run from live mode).
     * The step is synthetic (no plan, no persistence — the result
     * goes back to the model as the function response, and the
     * engine logs one line). Returns evidence on success, or an
     * "ERROR: ..." string the model can speak.
     */
    suspend fun executeLiveTool(kind: String, detail: String): String {
        val tool = ToolRegistry.resolve(kind)
            ?: return "ERROR: unknown tool '$kind'"
        if (tool.gate != ToolRegistry.GateLevel.SAFE) {
            return "ERROR: '$kind' live mode se nahi chal sakta (gate: ${tool.gate}) — iske liye normal command do."
        }
        val step = PlanStep(
            id = "live-${System.currentTimeMillis()}",
            kind = kind, title = "live:$kind", detail = detail
        )
        return when (val outcome = when (kind) {
            "HTTP_CHECK" -> executeHttpCheck(step)
            "GMAIL_READ" -> executeGmailRead(step)
            "DRIVE_READ" -> executeDriveRead(step)
            // 1.30.0 (G1): the new SAFE kinds run from live mode too.
            "CALENDAR_LIST" -> executeCalendarList(step)
            "SCHEDULE_LIST" -> executeScheduleList(step)
            "NOTIFY" -> executeNotify(step)
            // 1.26.0: the SAFE shell kinds run from live mode too
            // (SHELL_APP/SHELL_SETTING are CONFIRM — refused above).
            "SHELL_TAP" -> executeShellTap(step)
            "SHELL_TYPE" -> executeShellType(step)
            "SHELL_SCREENSHOT" -> executeShellScreenshot(step)
            // 2.3.9 A6: DELEGATE handler hai, par live se nahi —
            // risky sub-task ka confirm voice-ask live me nahi
            // ghusega; normal command/plan se chalega (sach).
            "DELEGATE" -> StepOutcome.Failed(
                "DELEGATE live mode se nahi chal sakta bhai — normal command do, plan se sub-task chalega."
            )
            else -> StepOutcome.Failed("Unknown kaam kind: $kind (T-NO-HANDLER)")
        }) {
            is StepOutcome.Done -> outcome.evidence
            is StepOutcome.Failed -> "ERROR: ${outcome.reason}"
            is StepOutcome.Blocked -> "ERROR (blocked): ${outcome.reason}"
            is StepOutcome.Aborted -> "ERROR: aborted"
            // 1.30.0 (E10): an empty fetch is a truthful answer,
            // not an error — the model gets the evidence text.
            is StepOutcome.Empty -> outcome.evidence
        }
    }

    /**
     * R2.2 + R2.7: one executed step -> one trajectory line (tool +
     * outcome + verdict, no args/content) and one event-log line
     * (kind + result + verdict + short screen meaning, sanitised).
     * The trajectory is merged into the persisted plan by updateStep;
     * the event log is on-device only.
     */
    private fun recordStepOutcome(step: PlanStep, outcome: StepOutcome) {
        val (result, detail) = when (outcome) {
            is StepOutcome.Done -> "DONE" to outcome.evidence
            is StepOutcome.Failed -> "FAILED" to outcome.reason
            is StepOutcome.Blocked -> "BLOCKED" to outcome.reason
            // Decline / gate abort — abortPlan already ran inside the
            // step; there is no reason string to carry.
            is StepOutcome.Aborted -> "ABORTED" to "declined"
            // 1.30.0 (E10): an empty fetch is its own outcome —
            // the trajectory says EMPTY, never DONE.
            is StepOutcome.Empty -> "EMPTY" to outcome.evidence
        }
        runTrajectory.add(
            PlanTrajectoryEntry(
                tool = step.kind,
                outcome = result,
                verdict = detail.take(120),
                tsMs = System.currentTimeMillis()
            )
        )
        val screenMeaning = when (outcome) {
            is StepOutcome.Done -> "${step.kind} ho gaya — ${detail.take(200)}"
            is StepOutcome.Failed -> "${step.kind} fail hua — ${detail.take(200)}"
            is StepOutcome.Blocked -> "${step.kind} ruka — ${detail.take(200)}"
            is StepOutcome.Aborted -> "${step.kind} ruka — user ne mana kiya"
            is StepOutcome.Empty -> "${step.kind} kuch nahi mila — ${detail.take(200)}"
        }
        JarvisEventLog.log(
            engine.planCurrentTurnId().ifBlank { "resume" },
            step.kind, result, detail.take(120), screenMeaning
        )
    }

    // ---- BUILD (existing builder loop, reused) ----

    private suspend fun executeBuild(step: PlanStep, plan: AgentPlan): StepOutcome {
        val context = engine.planContext()
        // MINOR-2: "?" is the planner's unknown-name sentinel, not a
        // name — treat it as missing. R1 (no-step): a missing name
        // is a PARK, never a mid-task ask — the Talker tells the
        // user, the Executor waits for the name.
        var projectName = parseDetailValue(step.detail, "project")?.takeUnless { it == "?" }
        if (projectName.isNullOrBlank()) projectName = engine.planLastBuildProject().takeIf { it.isNotBlank() }
        if (projectName.isNullOrBlank()) {
            return StepOutcome.Blocked("Website ka naam chahiye — naam bolo to aage badhaunga.")
        }
        projectName = ProjectStore.sanitizeProjectName(projectName!!)
        // Garbar rule (§3g.2): building into an existing non-empty
        // project overwrites index.html by design, so the executor
        // asks first even if the planner forgot needsGate.
        // R1: this ask STAYS — overwriting is a destructive_confirm
        // hard gate, one of the 5 allowed stops.
        val existingProject = ProjectStore.listProjects(context).firstOrNull { it.name == projectName }
        if (existingProject != null && existingProject.files.isNotEmpty()) {
            when (val ans = askUserOnce(
                "Project '$projectName' pehle se hai (${existingProject.files.size} files). Upar se dobara banau?"
            )) {
                is AskResult.Answered -> {
                    if (!engine.planIsYes(ans.answer)) {
                        // MINOR-1: a "no" to the overwrite question is
                        // a decline — abort the plan, do not park it.
                        abortPlan(plan, step, "User ne existing project overwrite karne se mana kar diya.")
                        return StepOutcome.Aborted
                    }
                }
                is AskResult.Declined -> {
                    abortPlan(plan, step, "User ne existing project overwrite karne se mana kar diya.")
                    return StepOutcome.Aborted
                }
                is AskResult.NoReply -> return StepOutcome.Blocked("Existing project overwrite ka sawal poocha, jawab nahi aaya.")
            }
        }
        // Drive the EXISTING builder loop: decideNextStep +
        // executeDecisionAction, same validation + one-repair
        // discipline as runAutonomousLoop (§5c / A-M10). The
        // WebsiteBuildSpec checklist is already in the system
        // prompt (step 5) — referenced, never copied.
        val previousActions = mutableListOf<String>()
        var repairUsed = false
        var parseRetries = 0
        var rateLimitRetries = 0
        // R1 (N3): the build loop is budget-gated, not step-counted.
        // Every decideNextStep call is one LLM call against the task
        // budget (20 default / 40 hard); the watchdog is the time
        // bound. The loop runs until DONE (verified) or budget
        // exhausted — never "N steps me complete nahi hua".
        val budget = taskBudget ?: TaskBudget()
        var stepNo = 1
        var goal = "${plan.goal} (Project: $projectName — ${step.detail})"
        while (true) {
            if (!engine.planIsOnline()) return StepOutcome.Failed("Internet chala gaya — build ruk gaya.")
            if (budget.watchdogExpired()) {
                return StepOutcome.Failed("15 minute ho gaye — build samay par poora nahi ho paya.")
            }
            if (!budget.noteLlmCall()) {
                return StepOutcome.Failed("Kaam ka budget khatam ho gaya — build poora nahi ho paya. Dobara bolo to phir se koshish karunga.")
            }
            val decision = engine.planLlm().decideNextStep(
                userGoal = goal,
                stepNumber = stepNo,
                previousActions = previousActions,
                answeredClarifications = engine.planAnsweredClarifications(),
                recentChat = emptyList(),
                recentNotifications = emptyList(),
                screenTree = "Agent Mode build — no live screen snapshot; build from the goal only.",
                hasSensitivePaymentScreen = false
            )
            when (decision.decisionKind) {
                "ERROR" -> return StepOutcome.Failed("Builder error: ${decision.reply.take(200)}")
                "PARSE_ERROR" -> {
                    if (parseRetries < 1) {
                        parseRetries++
                        delay(2000L)
                        continue
                    }
                    return StepOutcome.Failed("Builder ka jawab baar-baar adhoora aaya.")
                }
                "RATE_LIMITED" -> {
                    if (rateLimitRetries < 2) {
                        rateLimitRetries++
                        delay(5000L)
                        continue
                    }
                    return StepOutcome.Failed("Rate limit baar-baar lag gaya.")
                }
            }
            // R1 (no-step): a mid-task question from the builder is
            // a PARK, never a voice-wait — the Talker tells the user
            // the question, the Executor waits for the answer.
            if (decision.askUser) {
                return StepOutcome.Blocked(
                    "Build ke liye ek sawal hai: ${decision.reply.ifBlank { "batao?" }.take(200)} — batao to aage badhaunga."
                )
            }
            if (decision.action != "NONE") {
                val (gateOutcome, gateReason) = engine.planCheckGate(decision)
                if (gateOutcome != JarvisAgentEngine.GateOutcome.ALLOW) {
                    if (gateOutcome == JarvisAgentEngine.GateOutcome.ABORT_TASK) {
                        // MINOR-1: a gate ABORT_TASK is the user
                        // declining the gate confirmation — abort the
                        // plan, never Failed (which would re-ask
                        // "dobara koshish karun?").
                        abortPlan(plan, step, "Build gate ne roka: $gateReason")
                        return StepOutcome.Aborted
                    }
                    return StepOutcome.Failed("Build gate ne roka: $gateReason")
                }
                engine.planExecuteDecision(decision)
                previousActions.add("Step $stepNo: ${decision.action}")
            }
            if (decision.action in listOf(
                    "CREATE_PROJECT", "WRITE_PROJECT_FILE",
                    "PATCH_PROJECT_FILE")) {
                val v = engine.planLastBuildValidation()
                // 2.1.0 F-15: intermediate missing par ekmatra
                // repair kharch nahi hoga.
                if (v != null && !v.ok &&
                    com.jarvis.autonomous.data.ProjectBundle2100.shouldRepair(
                        decision.isCompleted, v.missingFiles,
                        v.emptyFiles, v.invalidRefs)) {
                    if (!repairUsed) {
                        repairUsed = true
                        val detail = (v.missingFiles.map { "$it missing" } +
                            v.emptyFiles.map { "$it khaali" } +
                            v.invalidRefs).joinToString(", ")
                        goal = "${plan.goal} (Repair: $detail dobara likhna hai)"
                        stepNo++
                        continue
                    }
                    return StepOutcome.Failed(
                        "Build validation fail: ${(v.missingFiles + v.emptyFiles + v.invalidRefs).joinToString(", ").take(200)}"
                    )
                }
            }
            if (decision.action == "WRITE_PROJECT_FILE" && !engine.planLastBuildWritten()) {
                return StepOutcome.Failed("File likh nahi payi — project ya file ka naam galat ho sakta hai.")
            }
            if (decision.isCompleted) {
                val v = engine.planLastBuildValidation()
                if (v?.ok == true && engine.planLastBuildWritten()) {
                    val builtProject = engine.planLastBuildProject().ifBlank { projectName }
                    return verifyBuildPreview(builtProject)
                }
                return StepOutcome.Failed("Build complete bola gaya par validation/write OK nahi hai.")
            }
            delay(engine.planPrefs().stepDelayMs)
            stepNo++
        }
        // Unreachable in practice (the loop exits only via the
        // returns above) — kept so the function always returns.
        return StepOutcome.Failed("Build poora nahi ho paya.")
    }

    /** BUILD evidence: validation OK + written + preview GET 200. */
    private suspend fun verifyBuildPreview(projectName: String): StepOutcome {
        val context = engine.planContext()
        val v = ProjectStore.validateProject(context, projectName)
        if (!v.ok) {
            return StepOutcome.Failed(
                "Build validation fail: ${(v.missingFiles + v.emptyFiles + v.invalidRefs).joinToString(", ").take(200)}"
            )
        }
        val (_, ready) = ProjectPreviewServer.ensureRunningReady(context)
        if (!ready) return StepOutcome.Failed("Preview server start nahi hua.")
        val code = httpGetStatus(ProjectStore.localhostUrl(projectName))
        if (code == 200) ProjectStore.requestPreview(projectName)
        if (code != 200) return StepOutcome.Failed("Preview GET HTTP $code — preview nahi khula.")
        val files = ProjectStore.listProjects(context)
            .firstOrNull { it.name == projectName }?.files ?: emptyList()
        // 1.9.0 (v2, DESIGN §4.2): typed refs — the Talker re-reads
        // the file list + preview instead of trusting this string.
        val refs = listOf(
            EvidenceRef(
                EvidenceKind.FILE_LIST, "project:$projectName", "files_present",
                files.joinToString(",")
            ),
            EvidenceRef(
                EvidenceKind.PREVIEW_HTTP, "preview:$projectName", "http_200",
                ProjectStore.localhostUrl(projectName)
            )
        )
        return StepOutcome.Done(
            "validation OK; files: ${files.joinToString(", ").take(200)}; preview ${ProjectStore.localhostUrl(projectName)}",
            refs = refs
        )
    }

    // ---- GITHUB_PUSH (via hub proxy — NO direct GitHub call) ----
    //
    // R1 (1.16.0-PRO, REDESIGN_PLAN.md §4.1): the phone holds no
    // GitHub token and calls api.github.com NEVER. The push goes
    // through HubGithubClient (POST /api/github/pr-request,
    // device-signed); the hub pushes with the ADMIN token. The hub
    // creates the repo when missing (private, user-given name only
    // — never invented). github_not_configured / 503 PARKS with a
    // plain-words message — never a crash, never a silent fail.

    private suspend fun executeGithubPush(step: PlanStep, plan: AgentPlan): StepOutcome {
        val context = engine.planContext()
        // MINOR-2: "repo=?" is the planner's unknown-name sentinel,
        // not a name. R1 (no-step): a missing name is a PARK, never
        // a mid-task ask — the Talker tells the user, the Executor
        // waits for the name.
        var repo = parseDetailValue(step.detail, "repo")?.takeUnless { it == "?" }
        if (repo.isNullOrBlank()) repo = resolveRepoFromClarifications(plan)
        if (repo.isNullOrBlank()) {
            return StepOutcome.Blocked("GitHub repo ka naam chahiye — naam bolo to aage badhaunga. (Naya repo banega to wahi naam use hoga.)")
        }
        repo = sanitizeRepoName(repo!!)
        // MINOR-2: blank-after-sanitize is still "missing" — park so
        // the resume path re-asks, never Failed("Repo naam khaali hai.").
        if (repo.isBlank()) return StepOutcome.Blocked("Repo naam khaali hai — naam batao to phir se koshish karunga.")
        val projectName = resolveProjectName(step, plan)
            ?: return StepOutcome.Blocked("Project naam nahi mila — pehle BUILD kaam complete hona chahiye.")
        val project = ProjectStore.listProjects(context).firstOrNull { it.name == projectName }
            ?: return StepOutcome.Failed("Project '$projectName' phone par nahi mila.")
        val files = project.files.filter { ProjectStore.readFile(context, projectName, it).isNotBlank() }
        if (files.isEmpty()) return StepOutcome.Failed("Project '$projectName' me koi file nahi mili.")
        return withContext(Dispatchers.IO) {
            val contents = files.associateWith { ProjectStore.readFile(context, projectName, it) }
            when (val result = HubGithubClient.pushProject(context, repo, projectName, contents)) {
                is HubGithubClient.PushResult.Ok -> {
                    // Full SHA in evidence (verify-before-re-run needs
                    // it for the tree fetch); display sites truncate.
                    // 1.9.0 (v2): typed GITHUB_COMMIT ref for the Talker.
                    StepOutcome.Done(
                        "commit ${result.sha}; repo https://github.com/${result.owner}/${result.repo}; branch ${result.branch}",
                        refs = listOf(
                            EvidenceRef(
                                EvidenceKind.GITHUB_COMMIT,
                                "github:${result.owner}/${result.repo}",
                                "commit_in_tree",
                                result.sha
                            )
                        )
                    )
                }
                is HubGithubClient.PushResult.NotConfigured -> StepOutcome.Blocked(
                    "GitHub hub par set nahi hai — admin ko hub me GitHub token lagana hoga. Tab tak GitHub push nahi ho payega."
                )
                is HubGithubClient.PushResult.Err -> StepOutcome.Failed(
                    "GitHub push fail: ${result.message.take(200)}"
                )
            }
        }
    }

    // ---- SUPABASE_TABLES (Management API, SQL from built schema.sql) ----

    private suspend fun executeSupabaseTables(step: PlanStep, plan: AgentPlan): StepOutcome {
        val context = engine.planContext()
        val projectName = resolveProjectName(step, plan)
            ?: return StepOutcome.Blocked("Project naam nahi mila — pehle BUILD kaam complete hona chahiye.")
        val schema = ProjectStore.readFile(context, projectName, "backend/schema.sql")
        if (schema.isBlank()) {
            return StepOutcome.Failed("backend/schema.sql nahi mila — BUILD kaam me backend files bane hone chahiye.")
        }
        // 1.4.22 (item 5a): expected schema is table -> columns,
        // not just table names — verification compares column sets.
        val expected = parseSchemaColumns(schema)
        if (expected.isEmpty()) {
            return StepOutcome.Failed("schema.sql me koi CREATE TABLE nahi mila — schema invent nahi kar sakta.")
        }
        return withContext(Dispatchers.IO) {
            // 1.4.22 (item 5b): token reads are blocking keystore /
            // disk I/O — they happen on IO, never on Main.
            val token = AgentSecrets.get(context, AgentSecrets.KEY_SUPABASE_PAT)
            if (token.isBlank()) {
                return@withContext StepOutcome.Blocked(
                    "Supabase PAT saved nahi hai — AI Brain > Agent Mode me Supabase PAT daalo."
                )
            }
            val ref = AgentSecrets.get(context, AgentSecrets.KEY_SUPABASE_PROJECT_REF)
            if (ref.isBlank()) {
                return@withContext StepOutcome.Blocked(
                    "Supabase project ref khaali hai — AI Brain > Agent Mode me project ref daalo (Project Settings se)."
                )
            }
            try {
                // One retry per statement, network/5xx only — a
                // 4xx is the true answer (bad SQL / bad scope).
                for (stmt in splitSqlStatements(schema)) {
                    withOneRetryOnNetworkOr5xx {
                        val (code, body) = supabaseQuery(token, ref, stmt)
                        requireOk(code, body, "Supabase SQL")
                    }
                }
                val verified = verifySupabaseTablesNow(token, ref, expected)
                if (verified == null) {
                    val detail = lastSupabaseVerifyMismatch
                        ?: "tables missing/empty: ${expected.keys.joinToString(", ")}"
                    return@withContext StepOutcome.Failed(
                        "Supabase verify fail: $detail. BUILD dobara chalao ya schema.sql check karo."
                    )
                }
                // 1.9.0 (v2): typed SUPABASE_TABLES ref for the Talker.
                val tablesValue = expected.entries.joinToString(";") { (table, cols) ->
                    "$table:${cols.joinToString(",")}"
                }
                StepOutcome.Done(
                    "tables: ${expected.keys.joinToString(", ")} (project $ref)",
                    refs = listOf(
                        EvidenceRef(
                            EvidenceKind.SUPABASE_TABLES, "supabase:$ref",
                            "columns_present", tablesValue
                        )
                    )
                )
            } catch (e: IllegalStateException) {
                StepOutcome.Failed("Supabase ${e.message?.take(200)}")
            } catch (e: IOException) {
                StepOutcome.Failed("Supabase network error: ${(e.message ?: "").take(150)}")
            } catch (e: Exception) {
                StepOutcome.Failed("Supabase error: ${(e.message ?: "").take(150)}")
            }
        }
    }

    /** Runs the verification query; returns the per-table live
     *  column sets, or null when it cannot be confirmed.
     *  1.4.22 (item 5a): exact set equality per table against the
     *  expected schema — a missing/extra column is a mismatch,
     *  logged as SUPABASE_VERIFY_COLUMNS (table + column names
     *  only, no data) and returned as null ("cannot confirm"). */
    private fun verifySupabaseTablesNow(
        token: String,
        ref: String,
        expected: Map<String, Set<String>>
    ): Map<String, Set<String>>? {
        lastSupabaseVerifyMismatch = null
        return try {
            withOneRetryOnNetworkOr5xx {
                val inList = expected.keys.joinToString(",") { "'$it'" }
                val sql = "SELECT table_name, column_name FROM information_schema.columns " +
                    "WHERE table_schema = 'public' AND table_name IN ($inList)"
                val (code, body) = supabaseQuery(token, ref, sql)
                requireOk(code, body, "Supabase verify")
                val live = parseInformationSchemaColumns(body)
                for ((table, expectedCols) in expected) {
                    val liveCols = live[table] ?: emptySet()
                    if (liveCols != expectedCols) {
                        val missing = (expectedCols - liveCols).sorted()
                        val extra = (liveCols - expectedCols).sorted()
                        val detail = buildString {
                            append("$table ke columns schema se match nahi karte (missing: ${missing.joinToString(", ").ifBlank { "—" }}")
                            if (extra.isNotEmpty()) append("; extra: ${extra.joinToString(", ")}")
                            append(")")
                        }
                        lastSupabaseVerifyMismatch = detail
                        JarvisStateRepository.addDiagnostic(
                            "supabase", "SUPABASE_VERIFY_COLUMNS", detail
                        )
                        return@withOneRetryOnNetworkOr5xx null
                    }
                }
                live
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun supabaseQuery(token: String, ref: String, sql: String): Pair<Int, String> {
        return httpPostJson(
            "https://api.supabase.com/v1/projects/$ref/database/query",
            token,
            JSONObject().apply { put("query", sql) }.toString(),
            "application/json"
        )
    }

    /** Live column sets per table (table + column names
     *  lowercased — Postgres folds unquoted identifiers; the
     *  builder emits lowercase).
     *  1.4.22 (item 5a): was per-table row counts only. */
    private fun parseInformationSchemaColumns(body: String): Map<String, Set<String>> {
        val columns = mutableMapOf<String, MutableSet<String>>()
        fun absorb(arr: JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val t = obj.optString("table_name", "").lowercase()
                val c = obj.optString("column_name", "").lowercase()
                if (t.isNotBlank() && c.isNotBlank()) {
                    columns.getOrPut(t) { mutableSetOf() }.add(c)
                }
            }
        }
        runCatching {
            val trimmed = body.trim()
            if (trimmed.startsWith("[")) {
                absorb(JSONArray(trimmed))
            } else if (trimmed.startsWith("{")) {
                val obj = JSONObject(trimmed)
                absorb(obj.optJSONArray("data"))
                absorb(obj.optJSONArray("rows"))
                absorb(obj.optJSONArray("result"))
            }
        }
        return columns
    }

    // ---- VERCEL_DEPLOY (REST API, project linked to the GitHub repo) ----

    private suspend fun executeVercelDeploy(step: PlanStep, plan: AgentPlan): StepOutcome {
        val context = engine.planContext()
        val pushStep = plan.steps.firstOrNull { it.kind == "GITHUB_PUSH" }
        if (pushStep == null || pushStep.state != PlanState.DONE) {
            return StepOutcome.Failed("GitHub push pehle complete hona chahiye — Vercel deploy uske bina nahi ho sakta.")
        }
        val (owner, repo) = parseGithubRepo(pushStep)
            ?: return StepOutcome.Failed("GitHub push ka repo nahi mila — push ki evidence check karo.")
        val branch = parseEvidenceValue(pushStep.evidence, "branch") ?: "main"
        val projectName = resolveProjectName(step, plan) ?: repo
        val vercelName = sanitizeVercelName(projectName)
        return withContext(Dispatchers.IO) {
            // 1.4.22 (item 5b): token read is blocking keystore /
            // disk I/O — it happens on IO, never on Main.
            val token = AgentSecrets.get(context, AgentSecrets.KEY_VERCEL_TOKEN)
            if (token.isBlank()) {
                return@withContext StepOutcome.Blocked(
                    "Vercel token saved nahi hai — AI Brain > Agent Mode me Vercel token daalo (Settings → Tokens)."
                )
            }
            try {
                // 1. Create (or confirm) the Vercel project linked
                // to the GitHub repo.
                val createPayload = JSONObject().apply {
                    put("name", vercelName)
                    put("gitRepository", JSONObject().apply {
                        put("type", "github")
                        put("repo", "$owner/$repo")
                    })
                }.toString()
                val (createCode, createBody) = httpPostJson(
                    "https://api.vercel.com/v9/projects", token, createPayload, "application/json"
                )
                if (createCode == 402) {
                    return@withContext StepOutcome.Failed(
                        "Vercel free-tier limit (HTTP 402) — deploy ruk gaya. Vercel dashboard me usage/limits check karo; upgrade bina tumhari permission ke nahi hoga."
                    )
                }
                if (createCode == 409) {
                    val (getCode, getBody) = httpGet(
                        "https://api.vercel.com/v9/projects/$vercelName",
                        mapOf("Authorization" to "Bearer $token")
                    )
                    requireOk(getCode, getBody, "Vercel project check")
                } else {
                    requireOk(createCode, createBody, "Vercel create project")
                }
                // 2. GitHub repo id (needed for gitSource) — R1:
                // via the hub proxy, never a direct GitHub call and
                // never a phone-side token.
                val repoId = when (val fetch = HubGithubClient.fetch(
                    context, owner, repo, "repos/$owner/$repo"
                )) {
                    is HubGithubClient.FetchResult.Ok -> fetch.body.optLong("id", 0)
                    is HubGithubClient.FetchResult.NotConfigured -> {
                        return@withContext StepOutcome.Failed(
                            "GitHub hub par set nahi hai — admin ko hub me GitHub token lagana hoga. Tab tak Vercel deploy nahi ho payega."
                        )
                    }
                    is HubGithubClient.FetchResult.Err -> {
                        return@withContext StepOutcome.Failed(
                            "GitHub repo id nahi mila (hub: ${fetch.message.take(150)})."
                        )
                    }
                }
                if (repoId == 0L) {
                    return@withContext StepOutcome.Failed("GitHub repo id nahi mila.")
                }
                // 3. Create the deployment from the repo.
                val depPayload = JSONObject().apply {
                    put("name", vercelName)
                    put("gitSource", JSONObject().apply {
                        put("type", "github")
                        put("repoId", repoId)
                        put("ref", branch)
                    })
                }.toString()
                val (depCode, depBody) = httpPostJson(
                    "https://api.vercel.com/v13/deployments", token, depPayload, "application/json"
                )
                if (depCode == 402) {
                    return@withContext StepOutcome.Failed(
                        "Vercel free-tier limit (HTTP 402) — deployment create nahi hua."
                    )
                }
                val depJson = JSONObject(requireOk(depCode, depBody, "Vercel create deployment"))
                val deploymentId = depJson.optString("id", "")
                var deploymentUrl = depJson.optString("url", "")
                if (deploymentId.isBlank() || deploymentUrl.isBlank()) {
                    return@withContext StepOutcome.Failed("Vercel deployment response me id/url nahi mila.")
                }
                // 4. Bounded poll: every 15 s, max 10 min (40 polls),
                // then BLOCKED-ask. Never an infinite poll.
                repeat(40) {
                    delay(15_000L)
                    val (pollCode, pollBody) = try {
                        httpGet(
                            "https://api.vercel.com/v13/deployments/$deploymentId",
                            mapOf("Authorization" to "Bearer $token")
                        )
                    } catch (e: IOException) {
                        return@repeat // transient network blip — next tick retries
                    }
                    if (pollCode == 402) {
                        return@withContext StepOutcome.Failed(
                            "Vercel free-tier limit (HTTP 402) — deploy ruk gaya."
                        )
                    }
                    if (pollCode !in 200..299) {
                        return@withContext StepOutcome.Failed(
                            "Vercel deploy status check fail: HTTP $pollCode."
                        )
                    }
                    val pollJson = JSONObject(pollBody)
                    val state = pollJson.optString("state", "")
                    deploymentUrl = pollJson.optString("url", deploymentUrl)
                    when (state) {
                        "READY" -> {
                            val liveCode = httpGetStatus("https://$deploymentUrl")
                            if (liveCode != 200) {
                                return@withContext StepOutcome.Failed(
                                    "Vercel deploy READY hai par live URL HTTP $liveCode de raha hai — deploy verify nahi hua."
                                )
                            }
                            // 1.9.0 (v2): typed VERCEL_DEPLOY ref for the Talker.
                            return@withContext StepOutcome.Done(
                                "READY; url=https://$deploymentUrl; id=$deploymentId",
                                refs = listOf(
                                    EvidenceRef(
                                        EvidenceKind.VERCEL_DEPLOY,
                                        "vercel:$deploymentId",
                                        "deployment_ready",
                                        "https://$deploymentUrl"
                                    )
                                )
                            )
                        }
                        "ERROR", "CANCELED" -> {
                            return@withContext StepOutcome.Failed(
                                "Vercel deploy state: $state — Vercel dashboard me build logs dekho."
                            )
                        }
                        else -> Unit // BUILDING / QUEUED — keep polling
                    }
                }
                StepOutcome.Failed("Vercel deploy 10 min me READY nahi hua — Vercel dashboard me status check karo.")
            } catch (e: IllegalStateException) {
                StepOutcome.Failed("Vercel ${e.message?.take(200)}")
            } catch (e: IOException) {
                StepOutcome.Failed("Vercel network error: ${(e.message ?: "").take(150)}")
            } catch (e: Exception) {
                StepOutcome.Failed("Vercel error: ${(e.message ?: "").take(150)}")
            }
        }
    }

    // ---- Google steps (Track E #27) ----
    //
    // Detail format (parseDetailValue = no spaces; parseDetailRest =
    // rest-of-string up to ';'):
    //   GMAIL_SEND: "to=a@b.com; subject=Hi there; body=hello world"
    //     (body LAST — it may contain spaces; ';' ends it)
    //   GMAIL_READ: "q=from:x subject:y; max=5"
    //   DRIVE_READ: "file_id=<drive file id>"
    // GMAIL_SEND is a mutating send: gateStep runs before
    // executeStep for every step, and the ToolRegistry SENSITIVE
    // gate (F1) asks regardless of the step's wording or needsGate —
    // PAY_WORDS is only the engine gate's extra net, not the
    // enforcement. No Google token lives on the phone; every call
    // is hub-signed (GoogleClient).
    // No Google account -> Blocked with the exact AI Brain path
    // (same wording discipline as the GitHub PAT Blocked message).

    private suspend fun executeGmailSend(step: PlanStep): StepOutcome {
        val to = parseDetailValue(step.detail, "to")
            ?: return StepOutcome.Failed("GMAIL_SEND me to= (email) nahi diya gaya.")
        val subject = parseDetailRest(step.detail, "subject").orEmpty()
        val body = parseDetailRest(step.detail, "body").orEmpty()
        val context = engine.planContext()
        return when (val r = GoogleClient.gmailSend(context, to, subject, body)) {
            is GoogleClient.SendResult.Ok -> StepOutcome.Done("Gmail sent (id ${r.messageId}) to $to")
            is GoogleClient.SendResult.Err -> {
                if (r.message.contains("connect nahi hai")) StepOutcome.Blocked(r.message)
                else StepOutcome.Failed(r.message.take(200))
            }
        }
    }

    private suspend fun executeGmailRead(step: PlanStep): StepOutcome {
        val q = parseDetailRest(step.detail, "q")
        val max = parseDetailValue(step.detail, "max")?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        val context = engine.planContext()
        return when (val r = GoogleClient.gmailRead(context, q, max)) {
            is GoogleClient.ReadResult.Ok -> {
                if (r.messages.isEmpty()) {
                    // 1.30.0 (E10): an empty inbox is EMPTY, never
                    // Done — the plan must not claim a fetch
                    // completed while delivering nothing.
                    StepOutcome.Empty("Gmail: koi message nahi mila" + if (!q.isNullOrBlank()) " (q=$q)" else "")
                } else {
                    val evidence = r.messages.joinToString("; ") { "'${it.subject}' (${it.from})" }.take(500)
                    StepOutcome.Done("Gmail: ${r.messages.size} message — $evidence")
                }
            }
            is GoogleClient.ReadResult.Err -> {
                if (r.message.contains("connect nahi hai")) StepOutcome.Blocked(r.message)
                else StepOutcome.Failed(r.message.take(200))
            }
        }
    }

    private suspend fun executeDriveRead(step: PlanStep): StepOutcome {
        val fileId = parseDetailValue(step.detail, "file_id")
            ?: return StepOutcome.Failed("DRIVE_READ me file_id nahi diya gaya.")
        val context = engine.planContext()
        return when (val r = GoogleClient.driveRead(context, fileId)) {
            is GoogleClient.DriveResult.Ok -> {
                val note = r.file.contentNote
                if (note != null) {
                    // 1.30.0 (E10): a file with no readable content
                    // is EMPTY, never Done.
                    StepOutcome.Empty("Drive: '${r.file.name}' (${r.file.mimeType}) — content nahi mila: $note")
                } else {
                    val preview = (r.file.text.orEmpty()).take(500)
                    StepOutcome.Done("Drive: '${r.file.name}' (${r.file.mimeType}) — $preview")
                }
            }
            is GoogleClient.DriveResult.Err -> {
                if (r.message.contains("connect nahi hai")) StepOutcome.Blocked(r.message)
                else StepOutcome.Failed(r.message.take(200))
            }
        }
    }

    // ---- Calendar / Drive upload / Notify / Schedule (1.30.0, G1) ----
    //
    // Same hub-OAuth shape as the Gmail/Drive reads above (no tokens
    // on the phone). CALENDAR_CREATE / DRIVE_UPLOAD / SCHEDULE_CREATE
    // are mutating, so they sit behind the registry CONFIRM gate
    // (gateStep runs before executeStep) — never silent. SCHEDULE_*
    // runs through LocalScheduler (AlarmManager, infra work) — the
    // hub cron-jobs path is deliberately NOT used here: a hub job
    // cannot wake the phone without the NS-4 payload decision.

    private suspend fun executeCalendarList(step: PlanStep): StepOutcome {
        val max = parseDetailValue(step.detail, "max_results")?.toIntOrNull()?.coerceIn(1, 20) ?: 10
        val context = engine.planContext()
        return when (val r = GoogleClient.calendarList(context, max)) {
            is GoogleClient.CalendarListResult.Ok -> {
                if (r.events.isEmpty()) {
                    StepOutcome.Empty("Calendar: aane wale koi event nahi mila")
                } else {
                    val evidence = r.events.joinToString("; ") { "'${it.summary}' (${it.start})" }.take(500)
                    StepOutcome.Done("Calendar: ${r.events.size} event — $evidence")
                }
            }
            is GoogleClient.CalendarListResult.Err -> {
                if (r.message.contains("connect nahi hai")) StepOutcome.Blocked(r.message)
                else StepOutcome.Failed(r.message.take(200))
            }
        }
    }

    private suspend fun executeCalendarCreate(step: PlanStep): StepOutcome {
        val summary = parseDetailRest(step.detail, "summary")
            ?: return StepOutcome.Failed("CALENDAR_CREATE me summary chahiye (summary=...).")
        val start = parseDetailValue(step.detail, "start")
            ?: return StepOutcome.Failed("CALENDAR_CREATE me start chahiye (RFC 3339).")
        val end = parseDetailValue(step.detail, "end")
            ?: return StepOutcome.Failed("CALENDAR_CREATE me end chahiye (RFC 3339).")
        val description = parseDetailRest(step.detail, "description")
        val context = engine.planContext()
        return when (val r = GoogleClient.calendarCreate(context, summary, start, end, description)) {
            is GoogleClient.CalendarCreateResult.Ok ->
                StepOutcome.Done("Calendar event ban gaya: '${r.event.summary}' (${r.event.start})")
            is GoogleClient.CalendarCreateResult.Err -> {
                if (r.message.contains("connect nahi hai")) StepOutcome.Blocked(r.message)
                else StepOutcome.Failed(r.message.take(200))
            }
        }
    }

    private suspend fun executeDriveUpload(step: PlanStep): StepOutcome {
        val name = parseDetailValue(step.detail, "name")
            ?: return StepOutcome.Failed("DRIVE_UPLOAD me name chahiye (name=...).")
        val mimeType = parseDetailValue(step.detail, "mime_type") ?: "application/octet-stream"
        val contentB64 = parseDetailRest(step.detail, "content_base64")
            ?: return StepOutcome.Failed("DRIVE_UPLOAD me content_base64 chahiye.")
        val content = runCatching { Base64.decode(contentB64, Base64.DEFAULT) }.getOrNull()
            ?: return StepOutcome.Failed("DRIVE_UPLOAD content_base64 decode nahi hua.")
        val context = engine.planContext()
        return when (val r = GoogleClient.driveUpload(context, name, mimeType, content)) {
            is GoogleClient.DriveUploadResult.Ok ->
                StepOutcome.Done("Drive par upload ho gaya: '${r.file.name}' (id ${r.file.id})")
            is GoogleClient.DriveUploadResult.Err -> {
                if (r.message.contains("connect nahi hai")) StepOutcome.Blocked(r.message)
                else StepOutcome.Failed(r.message.take(200))
            }
        }
    }

    private suspend fun executeNotify(step: PlanStep): StepOutcome {
        val title = parseDetailRest(step.detail, "title") ?: "Jarvis"
        val text = parseDetailRest(step.detail, "text")
            ?: return StepOutcome.Failed("NOTIFY me text chahiye (text=...).")
        val context = engine.planContext()
        // Unique kind per call — a NOTIFY step posts every time,
        // never deduped like a chain-failure notice.
        ChainFailureSurfacer.notifyOnly(context, "notify_${System.currentTimeMillis()}", title, text)
        return StepOutcome.Done("Notification dikhayi: $text")
    }

    private suspend fun executeScheduleCreate(step: PlanStep): StepOutcome {
        val command = parseDetailRest(step.detail, "command")
            ?: return StepOutcome.Failed("SCHEDULE_CREATE me command chahiye (command=...).")
        val label = parseDetailRest(step.detail, "label") ?: command.take(60)
        val context = engine.planContext()
        val cron = parseDetailValue(step.detail, "cron")
        if (!cron.isNullOrBlank()) {
            return when (val r = LocalScheduler.createCron(context, command, cron, label)) {
                is LocalScheduler.ScheduleResult.Ok -> StepOutcome.Done(
                    "Schedule ho gaya: '$label' (cron $cron)" + exactAlarmSuffix(context)
                )
                is LocalScheduler.ScheduleResult.Err -> StepOutcome.Failed(r.message.take(200))
            }
        }
        val whenRaw = parseDetailValue(step.detail, "when")
            ?: return StepOutcome.Failed("SCHEDULE_CREATE me cron= ya when= (ISO time) chahiye.")
        val triggerAtMs = parseIsoTimeMs(whenRaw)
            ?: return StepOutcome.Failed("SCHEDULE_CREATE when= time samajh nahi aaya: $whenRaw")
        if (triggerAtMs <= System.currentTimeMillis()) {
            return StepOutcome.Failed("SCHEDULE_CREATE when= beeta hua time hai — aane wala time do.")
        }
        return when (val r = LocalScheduler.createOneShot(context, command, triggerAtMs, label)) {
            is LocalScheduler.ScheduleResult.Ok -> StepOutcome.Done(
                "Schedule ho gaya: '$label' ($whenRaw)" + exactAlarmSuffix(context)
            )
            is LocalScheduler.ScheduleResult.Err -> StepOutcome.Failed(r.message.take(200))
        }
    }

    /**
     * 1.30.1: honest line appended to a schedule-creation result
     * when exact alarms are NOT granted — the user grants it with
     * one tap in Settings → Alarms & reminders, and without it
     * the alarm is inexact (the backstop due-check is the
     * catch-up). Empty when exact alarms are available, so the
     * success line stays clean for granted users.
     */
    private fun exactAlarmSuffix(context: Context): String {
        val line = LocalScheduler.exactAlarmGuidance(
            LocalScheduler.canScheduleExactAlarms(context)
        )
        return if (line.isEmpty()) "" else " $line"
    }

    private suspend fun executeScheduleList(step: PlanStep): StepOutcome {
        val context = engine.planContext()
        val jobs = runCatching { LocalScheduler.listScheduled(context) }.getOrDefault(emptyList())
        if (jobs.isEmpty()) return StepOutcome.Empty("Koi scheduled kaam nahi hai")
        val evidence = jobs.joinToString("; ") { job ->
            "'${job.label}' (${if (job.cronExpr != null) "cron ${job.cronExpr}" else "ek baar"})"
        }.take(500)
        return StepOutcome.Done("Scheduled kaam: ${jobs.size} — $evidence")
    }

    /** ISO-8601 time ("2026-12-06T09:00:00+05:30" or "...Z", or a
     *  local "2026-12-06T09:00:00") to epoch ms. Null when it does
     *  not parse — the caller fails honestly instead of guessing. */
    private fun parseIsoTimeMs(raw: String): Long? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        runCatching { return Instant.parse(trimmed).toEpochMilli() }.getOrNull()?.let { return it }
        return runCatching {
            LocalDateTime.parse(trimmed).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    // ---- HTTP_CHECK ----

    private suspend fun executeHttpCheck(step: PlanStep): StepOutcome {
        val url = parseDetailValue(step.detail, "url")
            ?: return StepOutcome.Failed("HTTP_CHECK me url nahi diya gaya.")
        val marker = parseDetailRest(step.detail, "marker")
        return httpCheck(url, marker)
    }

    // ---- SHELL_* (1.26.0 power features — spec §5.3) ----
    //
    // Shell first, AccessibilityService as fallback — shell is
    // faster and works even when Accessibility is off, and the
    // fallback keeps a tap/type working when Shizuku dies mid-run.
    // Shizuku not Ready is BLOCKED (the plan parks so the user can
    // start the server), never a terminal Failed — except when the
    // Accessibility fallback already did the work.

    /**
     * 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the files-on-device plan
     * tools. One method for all eight kinds — the runner
     * (FileToolRunner) owns the shell work, the safety checks and
     * the user-facing line; this method only maps the plan step's
     * detail ("k=v k=v") to the runner's arguments and the
     * runner's Result to a StepOutcome. `content` / `query` are
     * read with parseDetailRest (they may contain spaces);
     * paths use parseDetailValue. A failed run is Failed (the
     * runner's reason names the cause); a success is Done with
     * the runner's line as evidence. The gate (CONFIRM once per
     * step, SENSITIVE every time) already ran in gateStep.
     */
    private suspend fun executeFile(step: PlanStep): StepOutcome {
        val kind = step.kind
        val path = parseDetailValue(step.detail, "path")
        val dst = parseDetailValue(step.detail, "dst")
            ?: parseDetailValue(step.detail, "dest")
        val result: Result<String> = when (kind) {
            "FILE_LIST" -> {
                if (path.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_LIST me path chahiye (path=/sdcard/...).")
                }
                FileToolRunner.list(path)
            }
            "FILE_READ" -> {
                if (path.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_READ me path chahiye (path=/sdcard/...).")
                }
                FileToolRunner.read(path)
            }
            "FILE_WRITE" -> {
                val content = parseDetailRest(step.detail, "content")
                if (path.isNullOrBlank() || content.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_WRITE me path aur content chahiye (path=... content=...).")
                }
                FileToolRunner.write(path, content)
            }
            "FILE_COPY" -> {
                if (path.isNullOrBlank() || dst.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_COPY me path (source) aur dst chahiye.")
                }
                FileToolRunner.copy(path, dst)
            }
            "FILE_MOVE" -> {
                if (path.isNullOrBlank() || dst.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_MOVE me path (source) aur dst chahiye.")
                }
                FileToolRunner.move(path, dst)
            }
            "FILE_DELETE" -> {
                if (path.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_DELETE me path chahiye (path=/sdcard/...).")
                }
                FileToolRunner.delete(path)
            }
            "FILE_SEARCH" -> {
                val query = parseDetailRest(step.detail, "query")
                if (path.isNullOrBlank() || query.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_SEARCH me path (dir) aur query chahiye.")
                }
                FileToolRunner.search(path, query)
            }
            else -> { // FILE_INSTALL_APK
                if (path.isNullOrBlank()) {
                    return StepOutcome.Failed("FILE_INSTALL_APK me path chahiye (path=/sdcard/...apk).")
                }
                FileToolRunner.installApk(path)
            }
        }
        return result.fold(
            onSuccess = { StepOutcome.Done(it) },
            onFailure = { StepOutcome.Failed(it.message ?: "$kind fail hua.") }
        )
    }

    private suspend fun executeShellTap(step: PlanStep): StepOutcome {
        val x = parseDetailValue(step.detail, "x")?.toIntOrNull()
        val y = parseDetailValue(step.detail, "y")?.toIntOrNull()
        if (x == null || y == null) {
            return StepOutcome.Failed("SHELL_TAP me x aur y chahiye (x=123 y=456).")
        }
        // F13 (1.28.0): `input tap` exits 0 even when the coordinates
        // hit nothing — exit 0 is NOT evidence. Snapshot the screen
        // BEFORE the tap so the post-tap screen can prove it changed.
        val acc = JarvisAccessibilityService.instance
        val preHash = snapshotScreenHash(acc)
        var via: String? = null
        if (ShizukuManager.state.value is ShizukuManager.ShizukuState.Ready) {
            val r = ShizukuManager.exec(ShellAutomation.tapCommand(x, y))
            if (r.isSuccess) via = "shell"
        }
        if (via == null && acc != null && runCatching { acc.tapCoordinates(x, y) }.getOrDefault(false)) {
            via = "Accessibility"
        }
        if (via == null) {
            return StepOutcome.Blocked(
                "Tap nahi hua — Shizuku ready nahi hai aur Accessibility bhi nahi chal raha. " +
                    "Shizuku server start karo ya Accessibility on karo, phir dobara try karo."
            )
        }
        // F13: post-action verify — the screen must have changed.
        // No observation at all is an honest BLOCKED (never DONE);
        // an unchanged screen is FAILED (retry may land the tap).
        // StepOutcome has no AMBIGUOUS — BLOCKED is the honest
        // "may have worked, unproven" outcome (park + user confirms).
        delay(300L)
        val postHash = snapshotScreenHash(acc)
        return when {
            preHash == null || postHash == null -> StepOutcome.Blocked(
                "Tap ($x,$y) $via se chala par screen verify nahi ho paya — " +
                    "Accessibility band hai aur shell dump nahi mila. Phone par dekh kar batao, tap laga ya nahi."
            )
            preHash != postHash -> StepOutcome.Done("tap ($x,$y) — screen badla")
            else -> StepOutcome.Failed(
                "Tap ($x,$y) chala par screen nahi badla — galat jagah tap hua ho sakta hai ya app respond nahi kar raha."
            )
        }
    }

    /**
     * F13 (1.28.0): one fingerprint of the current screen for tap
     * verification. Accessibility snapshot when available (cheap,
     * in-process — the same formatted-tree hash the engine's
     * tapActionWithVerify uses); else a shell UI dump via Shizuku
     * (parsed nodes, so volatile dump metadata cannot fake a
     * change). Null when neither observation is reachable — the
     * caller must then park honestly, never claim DONE.
     */
    private suspend fun snapshotScreenHash(acc: JarvisAccessibilityService?): Int? {
        val snap = runCatching { acc?.captureScreenSnapshot() }.getOrNull()
        if (snap != null) return snap.formattedTree.hashCode()
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) return null
        if (ShizukuManager.exec(ShellAutomation.dumpUiCommand()).isFailure) return null
        val xml = ShizukuManager.exec(ShellAutomation.readUiDumpCommand()).getOrNull() ?: return null
        return ShellAutomation.parseUiDump(xml).hashCode()
    }

    private suspend fun executeShellType(step: PlanStep): StepOutcome {
        val text = parseDetailRest(step.detail, "text")
            ?: return StepOutcome.Failed("SHELL_TYPE me text chahiye (text=...).")
        // E9 (1.30.0): `input text` exits 0 with no field focused —
        // exit 0 is NOT evidence (F13 fixed TAP/SETTING, not TYPE).
        // The typed text must be verified on screen (the LOOP
        // TYPE_TEXT probe pattern) before Done is claimed.
        var via: String? = null
        if (ShizukuManager.state.value is ShizukuManager.ShizukuState.Ready) {
            val r = ShizukuManager.exec(ShellAutomation.typeCommand(text))
            if (r.isSuccess) via = "shell"
        }
        val acc = JarvisAccessibilityService.instance
        if (via == null && acc != null && runCatching { acc.typeText(null, text, pressEnter = false) }.getOrDefault(false)) {
            via = "Accessibility"
        }
        if (via == null) {
            return StepOutcome.Blocked(
                "Type nahi hua — Shizuku ready nahi hai aur Accessibility bhi nahi chal raha. " +
                    "Shizuku server start karo ya Accessibility on karo, phir dobara try karo."
            )
        }
        delay(300L)
        return when (val seen = verifyTypedTextOnScreen(text, acc)) {
            true -> StepOutcome.Done("typed ${text.length} chars ($via) — screen par dikh raha hai")
            false -> StepOutcome.Failed(
                "Type ($via) chala par text screen par nahi dikha — galat field focus ho sakti hai ya type fail hua."
            )
            null -> StepOutcome.Blocked(
                "Type ($via) chala par screen verify nahi ho paya — Accessibility band hai aur shell dump nahi mila. " +
                    "Phone par dekh kar batao, text type hua ya nahi."
            )
        }
    }

    /**
     * E9 (1.30.0): the LOOP TYPE_TEXT probe, for plan steps. True =
     * the typed text (or its first 20 chars — fields truncate long
     * input) is visible in an editable non-password field; false =
     * an editable field is on screen but does not carry the text;
     * null = no observation at all (never DONE on null). No editable
     * field on screen means the input already submitted / the
     * screen navigated — that cannot disprove the type, so it
     * returns true, exactly like the loop's probe. Accessibility
     * snapshot first; shell UI dump (EditText nodes) as fallback.
     */
    private suspend fun verifyTypedTextOnScreen(text: String, acc: JarvisAccessibilityService?): Boolean? {
        val probe = text.trim().take(20)
        if (probe.isBlank()) return true
        val snap = runCatching { acc?.captureScreenSnapshot() }.getOrNull()
        if (snap != null) {
            val editableFields = snap.elements.filter { it.isEditable && !it.isPassword }
            if (editableFields.isEmpty()) return true
            return editableFields.any {
                it.text.contains(probe, ignoreCase = true) ||
                    it.contentDesc.contains(probe, ignoreCase = true)
            }
        }
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) return null
        if (ShizukuManager.exec(ShellAutomation.dumpUiCommand()).isFailure) return null
        val xml = ShizukuManager.exec(ShellAutomation.readUiDumpCommand()).getOrNull() ?: return null
        val nodes = ShellAutomation.parseUiDump(xml)
        val editFields = nodes.filter { it.className.contains("EditText") }
        if (editFields.isEmpty()) return true
        return editFields.any {
            it.text.contains(probe, ignoreCase = true) ||
                it.contentDesc.contains(probe, ignoreCase = true)
        }
    }

    private suspend fun executeShellScreenshot(step: PlanStep): StepOutcome {
        val path = parseDetailValue(step.detail, "path")
            ?: "/sdcard/Jarvis/screenshots/jarvis-${System.currentTimeMillis()}.png"
        if (!FilePower.isWritablePath(path)) {
            return StepOutcome.Failed("SHELL_SCREENSHOT path likhne layak nahi hai: $path")
        }
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) {
            return StepOutcome.Blocked(
                "Screenshot ke liye Shizuku chahiye — Shizuku server start karo, phir dobara try karo."
            )
        }
        val r = ShizukuManager.exec(ShellAutomation.screenshotCommand(path), 30_000)
        return r.fold(
            onSuccess = { StepOutcome.Done("screenshot: $path") },
            onFailure = { e -> StepOutcome.Failed("Screenshot nahi hua: ${e.message?.take(150)}") }
        )
    }

    private suspend fun executeShellApp(step: PlanStep): StepOutcome {
        val action = parseDetailValue(step.detail, "action")?.lowercase()
            ?: return StepOutcome.Failed("SHELL_APP me action chahiye (launch/install/enable/disable/uninstall/clear/force-stop).")
        val pkg = parseDetailValue(step.detail, "package")
            ?: return StepOutcome.Failed("SHELL_APP me package chahiye (package=com.example.app).")
        if (!ShellAutomation.isValidPackage(pkg)) {
            return StepOutcome.Failed("SHELL_APP package galat hai: $pkg")
        }
        // §6 rule 6: destructive app actions are NEVER silent — if
        // the step did not go through the gate (needsGate=false),
        // park as Blocked instead of running them.
        val destructive = action in setOf("uninstall", "clear", "disable")
        if (destructive && !step.needsGate) {
            return StepOutcome.Blocked(
                "'$action $pkg' destructive hai — bina confirmation ke nahi karunga. " +
                    "Confirm karo to phir se chalao."
            )
        }
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) {
            // Launch has an Accessibility fallback (it just opens the
            // app — no shell needed). Every other app action needs
            // the shell, so those park as Blocked.
            if (action == "launch") {
                val acc = JarvisAccessibilityService.instance
                if (acc != null && runCatching { acc.launchApp(pkg) }.getOrDefault(false)) {
                    return StepOutcome.Done("launch $pkg (Accessibility se)")
                }
            }
            return StepOutcome.Blocked(
                "App action ke liye Shizuku chahiye — Shizuku server start karo, phir dobara try karo."
            )
        }
        val cmd = when (action) {
            "launch" -> ShellAutomation.launchAppCommand(pkg)
            "install" -> {
                val apk = parseDetailValue(step.detail, "apk_path")
                    ?: return StepOutcome.Failed("SHELL_APP install me apk_path chahiye.")
                // An APK can only come from shared storage or the
                // staging dir — never from a blocked/private path.
                if (FilePower.isBlockedPath(apk) ||
                    !(apk.startsWith("/sdcard") || apk.startsWith("/data/local/tmp"))
                ) {
                    return StepOutcome.Failed("SHELL_APP apk_path allowed nahi hai: $apk")
                }
                ShellAutomation.installAppCommand(apk)
            }
            "enable" -> ShellAutomation.enableAppCommand(pkg)
            "disable" -> ShellAutomation.disableAppCommand(pkg)
            "uninstall" -> ShellAutomation.uninstallAppCommand(pkg)
            "clear" -> ShellAutomation.clearAppCommand(pkg)
            "force-stop" -> ShellAutomation.forceStopAppCommand(pkg)
            else -> return StepOutcome.Failed("SHELL_APP action galat hai: $action")
        }
        val r = ShizukuManager.exec(cmd, 60_000)
        return r.fold(
            onSuccess = { StepOutcome.Done("$action $pkg") },
            onFailure = { e -> StepOutcome.Failed("$action $pkg fail hua: ${e.message?.take(200)}") }
        )
    }

    private suspend fun executeShellSetting(step: PlanStep): StepOutcome {
        val setting = parseDetailValue(step.detail, "setting")?.lowercase()
            ?: return StepOutcome.Failed("SHELL_SETTING me setting chahiye (brightness/volume/night/power_saver/dnd/wifi/data/bluetooth/airplane).")
        val value = parseDetailValue(step.detail, "value")
            ?: return StepOutcome.Failed("SHELL_SETTING me value chahiye.")
        // F13 (1.28.0): every setting carries its read-back — the
        // `settings get` command plus the exact value it must return.
        // The `cmd`/`svc` routes have no return value of their own
        // (and `settings put` exits 0 regardless of effect), so the
        // read-back is the only evidence the setting changed.
        // Mappings are the platform keys each route persists
        // (brightness/volume are the system settings the shell routes
        // write); dnd / night / volume mappings are best-known and
        // phone-unproven — a mismatch there fails honestly instead of
        // claiming DONE.
        val on = value.equals("on", ignoreCase = true)
        val (cmd, readback) = when (setting) {
            "brightness" -> {
                val pct = value.toIntOrNull()
                    ?: return StepOutcome.Failed("brightness value 0-100 hona chahiye: $value")
                ShellAutomation.brightnessCommand(pct) to
                    ("settings get system screen_brightness" to (pct.coerceIn(0, 100) * 255 / 100).toString())
            }
            "volume" -> {
                val level = value.toIntOrNull()
                    ?: return StepOutcome.Failed("volume value 0-15 hona chahiye: $value")
                ShellAutomation.volumeCommand(3, level) to
                    ("settings get system volume_music" to level.coerceIn(0, 15).toString())
            }
            "night" -> ShellAutomation.nightModeCommand(on) to
                ("settings get secure ui_night_mode" to if (on) "1" else "2")
            "power_saver" -> ShellAutomation.powerSaverCommand(on) to
                ("settings get global low_power" to if (on) "1" else "0")
            "dnd" -> ShellAutomation.dndCommand(on) to
                ("settings get global zen_mode" to if (on) "1" else "0")
            "wifi" -> ShellAutomation.wifiCommand(on) to
                ("settings get global wifi_on" to if (on) "1" else "0")
            "data" -> ShellAutomation.mobileDataCommand(on) to
                ("settings get global mobile_data" to if (on) "1" else "0")
            "bluetooth" -> ShellAutomation.bluetoothCommand(on) to
                ("settings get global bluetooth_on" to if (on) "1" else "0")
            "airplane" -> ShellAutomation.airplaneModeCommand(on) to
                ("settings get global airplane_mode_on" to if (on) "1" else "0")
            else -> return StepOutcome.Failed("SHELL_SETTING setting galat hai: $setting")
        }
        if (ShizukuManager.state.value !is ShizukuManager.ShizukuState.Ready) {
            return StepOutcome.Blocked(
                "Setting badalne ke liye Shizuku chahiye — Shizuku server start karo, phir dobara try karo."
            )
        }
        val r = ShizukuManager.exec(cmd)
        if (r.isFailure) {
            return StepOutcome.Failed("$setting=$value fail hua: ${r.exceptionOrNull()?.message?.take(200)}")
        }
        // F13: read-back verify — exit 0 is not evidence. Settle
        // briefly, then read the live value and compare. A mismatch
        // is FAILED (the setting did not take; retry may fix it). A
        // missing/unreadable read-back is BLOCKED, never DONE —
        // StepOutcome has no AMBIGUOUS, and BLOCKED parks honestly
        // (user confirms on the phone) instead of claiming success.
        delay(300L)
        val (getCmd, expected) = readback
        val actual = ShizukuManager.exec(getCmd).getOrNull()?.trim()
        return when {
            actual == null -> StepOutcome.Blocked(
                "$setting=$value lagaya par verify nahi ho paya (read-back nahi mila) — " +
                    "phone par check karke batao, setting lagi ya nahi."
            )
            actual == expected -> StepOutcome.Done("$setting=$value (read-back OK)")
            else -> StepOutcome.Failed(
                "$setting=$value lagaya par setting badli nahi — read-back '$actual' mila, '$expected' chahiye tha."
            )
        }
    }

    // ---- BROWSER_JOB (1.15.0 R0 Whop browser) ----

    /**
     * Headless WebView job, driven by the step array in the detail:
     * `steps=<JSON array>` (each step: {"action":"goto"|"click_text"|
     * "type"|"extract"|"screenshot"|"wait"|"wait_text"|"assert_text"|
     * "js"|"upload", ...}). Optional `login_url=<url>` (+
     * `login_cookies=<a,b>` names) makes the engine fail fast with
     * session_expired when the user is not logged in — the user then
     * logs in once in the Browser tab and the plan resumes.
     *
     * Outcome mapping (honest): session/captcha/foreground failures
     * are BLOCKED — the executor cannot fix them alone, the user (or
     * a foreground host in R3) must. A job that ran but proved nothing
     * is Failed, never Done. Done evidence carries the final URL and
     * the first extract, truncated.
     */
    private suspend fun executeBrowserJob(step: PlanStep): StepOutcome {
        val stepsJson = parseDetailRest(step.detail, "steps")
            ?: return StepOutcome.Failed("BROWSER_JOB me steps nahi diye gaye (steps=<JSON array>).")
        val steps = runCatching { JSONArray(stepsJson) }.getOrNull()
            ?: return StepOutcome.Failed("BROWSER_JOB steps JSON parse nahi hua.")
        val job = JSONObject().apply {
            put("id", step.id)
            put("steps", steps)
            put("user_turn", engine.currentUserTurnText())
            parseDetailValue(step.detail, "login_url")?.let { put("login_url", it) }
            parseDetailRest(step.detail, "login_cookies")?.let { raw ->
                val names = raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
                if (names.isNotEmpty()) put("login_cookies", JSONArray(names))
            }
        }
        return try {
            val jobEngine = JarvisJobEngine(engine.planContext())
            // R3.4: when the Browser tab is VISIBLE, the JobEngine
            // drives the ACTIVE tab's DWebView — the user watches
            // Jarvis work live in the Browser tab. When the tab is
            // NOT visible, the JobEngine drives the task's OWN
            // background tab (1.34.0 multitask §1.1) — never the
            // headless one-off WebView, so the job's page, scroll
            // and cookies survive in the tab pool and the job is
            // resumable (§3). Falls back to headless only when no
            // live slot is free.
            val ctx = engine.planContext()
            val taskId = "job-" + step.id
            val stepTexts = (0 until steps.length()).mapNotNull { i ->
                steps.optJSONObject(i)?.let { s ->
                    (s.optString("action", "") + " " + s.optString("url", s.optString("text", ""))).trim().take(120)
                }
            }
            var bgTabId: String? = null
            val external = if (engine.isBrowserTabVisibleNow()) {
                JarvisBackgroundBrowser.activeTabDWebView(ctx)
            } else {
                val bgTab = JarvisBackgroundBrowser.acquireBackgroundTab(ctx, taskId, goal = step.detail)
                bgTabId = bgTab?.id
                bgTab?.webView
            }
            // NOTE: onStep must be a NAMED argument — a trailing
            // lambda would bind to onFrame ((String) -> Unit), not
            // onStep ((Int, String) -> Unit).
            val result = jobEngine.run(
                job, externalWebView = external,
                onStep = { idx, action ->
                    // 1.34.0 (multitask §3.1): auto-save after EVERY
                    // completed step — resume starts at stepIndex + 1,
                    // never step 0 (M8).
                    engine.saveBrowserTaskRecord(
                        BrowserTaskRecord(
                            taskId = taskId, goal = step.detail.take(80),
                            kind = "browser_job", status = "RUNNING",
                            tabId = bgTabId, stepIndex = idx,
                            steps = stepTexts, lastResult = action.take(200)
                        )
                    )
                }
            )
            val finalUrl = result.optString("finalUrl", "")
            val extract = result.optJSONObject("extract")?.toString()?.take(300) ?: ""
            // 1.30.0 (W7): the JobEngine's screenshot frames are
            // visual proof — their local paths ride the Done
            // evidence (and the chat line) so a finished job can
            // be re-checked from the frames.
            val framesArr = result.optJSONArray("frames")
            val frames = (0 until (framesArr?.length() ?: 0))
                .mapNotNull { framesArr?.optString(it)?.takeIf { s -> s.isNotBlank() } }
            StepOutcome.Done(
                "Browser job OK — ${result.optInt("steps", steps.length())} steps" +
                    if (finalUrl.isNotBlank()) "; final URL: $finalUrl" else "" +
                    if (extract.isNotBlank()) "; extract: $extract" else "" +
                    if (frames.isNotEmpty()) "; frames: ${frames.joinToString(", ").take(300)}" else ""
            )
        } catch (e: JarvisJobEngine.JobFailed) {
            val msg = e.message ?: "browser job fail hua"
            val lower = msg.lowercase()
            if (lower.contains("session_expired") || lower.contains("captcha") ||
                lower.contains("needs_foreground") || lower.contains("login")
            ) {
                StepOutcome.Blocked(msg.take(300))
            } else {
                StepOutcome.Failed(msg.take(300))
            }
        } catch (e: Exception) {
            StepOutcome.Failed("Browser job fail: ${(e.message ?: e.javaClass.simpleName).take(200)}")
        }
    }

    private suspend fun httpCheck(url: String, marker: String?): StepOutcome {
        return try {
            val (code, body) = withContext(Dispatchers.IO) { httpGet(url) }
            if (code != 200) return StepOutcome.Failed("HTTP $code — $url")
            if (!marker.isNullOrBlank() && !body.contains(marker)) {
                return StepOutcome.Failed("Marker '$marker' nahi mila (HTTP 200).")
            }
            StepOutcome.Done("HTTP 200" + if (!marker.isNullOrBlank()) "; marker found: $marker" else "")
        } catch (e: Exception) {
            StepOutcome.Failed("HTTP check fail: ${(e.message ?: "").take(150)}")
        }
    }

    // ---- Verify-before-re-run (§3c.4) ----

    /** Returns Done when live state proves the step completed,
     *  null otherwise (caller then executes it). */
    private suspend fun verifyStep(step: PlanStep, plan: AgentPlan): StepOutcome? {
        return when (step.kind) {
            "BUILD" -> {
                val project = resolveProjectName(step, plan) ?: return null
                when (val v = verifyBuildPreview(project)) {
                    is StepOutcome.Done -> v
                    else -> null
                }
            }
            "GITHUB_PUSH" -> verifyGithubPush(step, plan)
            "SUPABASE_TABLES" -> verifySupabaseTables(step, plan)
            "VERCEL_DEPLOY" -> verifyVercelDeploy(step, plan)
            "HTTP_CHECK" -> {
                val url = parseDetailValue(step.detail, "url") ?: return null
                val marker = parseDetailRest(step.detail, "marker")
                when (val r = httpCheck(url, marker)) {
                    is StepOutcome.Done -> r
                    else -> null
                }
            }
            // Track E #27: GMAIL_READ re-checks live (query returns
            // >=1 message). GMAIL_SEND / DRIVE_READ are not
            // re-verifiable without side effects — null, like the
            // other mutating steps.
            "GMAIL_READ" -> {
                val context = engine.planContext()
                val q = parseDetailRest(step.detail, "q")
                val max = parseDetailValue(step.detail, "max")?.toIntOrNull()?.coerceIn(1, 10) ?: 5
                when (val r = GoogleClient.gmailRead(context, q, max)) {
                    is GoogleClient.ReadResult.Ok ->
                        if (r.messages.isNotEmpty()) StepOutcome.Done("Gmail: ${r.messages.size} message mil gaye") else null
                    is GoogleClient.ReadResult.Err -> null
                }
            }
            else -> null
        }
    }

    private suspend fun verifyGithubPush(step: PlanStep, plan: AgentPlan): StepOutcome? {
        return withContext(Dispatchers.IO) {
            try {
                // R1: verify via the hub proxy — no phone-side token,
                // no direct GitHub call. NotConfigured / Err = cannot
                // verify (null) — the caller then executes the push,
                // which parks with the plain-words message.
                val sha = parseEvidenceValue(step.evidence, "commit") ?: return@withContext null
                val (owner, repo) = parseGithubRepo(step) ?: return@withContext null
                val projectName = resolveProjectName(step, plan) ?: return@withContext null
                val expected = ProjectStore.listProjects(engine.planContext())
                    .firstOrNull { it.name == projectName }?.files ?: return@withContext null
                val fetch = HubGithubClient.fetch(
                    engine.planContext(), owner, repo,
                    "repos/$owner/$repo/git/trees/$sha?recursive=1"
                )
                val body = when (fetch) {
                    is HubGithubClient.FetchResult.Ok -> fetch.body
                    else -> return@withContext null
                }
                val present = mutableSetOf<String>()
                val treeArr = body.optJSONArray("tree")
                if (treeArr != null) {
                    for (i in 0 until treeArr.length()) {
                        treeArr.optJSONObject(i)?.optString("path", "")
                            ?.takeIf { it.isNotBlank() }?.let { present.add(it) }
                    }
                }
                if (expected.all { it in present }) {
                    StepOutcome.Done("verified after kill: commit ${sha.take(12)}; repo https://github.com/$owner/$repo")
                } else null
            } catch (e: Exception) {
                null
            }
        }
    }

    private suspend fun verifySupabaseTables(step: PlanStep, plan: AgentPlan): StepOutcome? {
        return withContext(Dispatchers.IO) {
            try {
                val context = engine.planContext()
                val token = AgentSecrets.get(context, AgentSecrets.KEY_SUPABASE_PAT)
                val ref = AgentSecrets.get(context, AgentSecrets.KEY_SUPABASE_PROJECT_REF)
                if (token.isBlank() || ref.isBlank()) return@withContext null
                val projectName = resolveProjectName(step, plan) ?: return@withContext null
                val schema = ProjectStore.readFile(context, projectName, "backend/schema.sql")
                if (schema.isBlank()) return@withContext null
                val expected = parseSchemaColumns(schema)
                if (expected.isEmpty()) return@withContext null
                val counts = verifySupabaseTablesNow(token, ref, expected) ?: return@withContext null
                if (counts.isEmpty()) return@withContext null
                StepOutcome.Done("verified after kill: tables: ${expected.keys.joinToString(", ")} (project $ref)")
            } catch (e: Exception) {
                null
            }
        }
    }

    private suspend fun verifyVercelDeploy(step: PlanStep, plan: AgentPlan): StepOutcome? {
        return withContext(Dispatchers.IO) {
            try {
                val token = AgentSecrets.get(engine.planContext(), AgentSecrets.KEY_VERCEL_TOKEN)
                if (token.isBlank()) return@withContext null
                val deploymentId = parseEvidenceValue(step.evidence, "id") ?: return@withContext null
                val url = parseEvidenceValue(step.evidence, "url") ?: return@withContext null
                val (code, body) = httpGet(
                    "https://api.vercel.com/v13/deployments/$deploymentId",
                    mapOf("Authorization" to "Bearer $token")
                )
                if (code !in 200..299) return@withContext null
                if (JSONObject(body).optString("state", "") != "READY") return@withContext null
                val liveCode = httpGetStatus(url)
                if (liveCode != 200) return@withContext null
                StepOutcome.Done("verified after kill: READY; url=$url; id=$deploymentId")
            } catch (e: Exception) {
                null
            }
        }
    }

    // ---- 1.9.0 (v2) Talker verification: fix + typed re-reads ----

    /**
     * FIX_REQUEST handler (DESIGN §4.6): re-run ONLY the step(s)
     * that own the failed refs, using the existing `executeStep`
     * for that step kind, then re-run that step's `verify*` via the
     * step's own Done outcome (which carries fresh refs). It does
     * not re-run unrelated DONE steps and never re-asks an answered
     * question (the `answeredClarifications` list still applies —
     * executeStep reads it through the engine). A step whose fix
     * outcome is Failed / Blocked / Aborted leaves its ref(s) in
     * STILL_MISSING. Runs on the engine's fix job (bounded by
     * min(5 min, remaining time) by the caller).
     */
    suspend fun fixMissingRefs(
        missingRefs: List<String>,
        commandId: String,
        attempt: Int
    ): ExecutorFixResult {
        val plan = lastFinishedPlan
            ?: return ExecutorFixResult(
                commandId = commandId,
                attempt = attempt,
                status = FixResultStatus.STILL_MISSING,
                missingRefs = missingRefs,
                detail = "no finished plan to fix"
            )
        var current = plan
        val stillMissing = ArrayList<String>()
        val freshRefs = ArrayList<EvidenceRef>()
        val fixedLabels = ArrayList<String>()
        for (refId in missingRefs) {
            val stepKind = when {
                refId.startsWith("preview_http:") || refId.startsWith("file_list:") -> "BUILD"
                refId.startsWith("github_commit:") -> "GITHUB_PUSH"
                refId.startsWith("supabase_tables:") -> "SUPABASE_TABLES"
                refId.startsWith("vercel_deploy:") -> "VERCEL_DEPLOY"
                else -> null
            }
            if (stepKind == null) {
                stillMissing.add(refId)
                continue
            }
            val step = current.steps.firstOrNull { it.kind == stepKind }
            if (step == null) {
                stillMissing.add(refId)
                continue
            }
            // 1.28.5 (W6): the fix re-run used to bypass the gate
            // and the budget entirely — a Talker-verification fix
            // re-ran GITHUB_PUSH / SUPABASE_TABLES / VERCEL_DEPLOY
            // with zero confirmation and zero watchdog, each Vercel
            // fix burning a fresh deploy against the 100/day cap.
            // Route it through both: an expired watchdog or an
            // exhausted work-unit budget leaves the ref
            // STILL_MISSING, and a gate decline (Abort/Pause/Block)
            // does the same — never a blind re-run.
            val fixBudget = taskBudget
            if (fixBudget != null &&
                (fixBudget.watchdogExpired() || fixBudget.workUnitsDone >= TaskBudgetDefaults.WORK_UNITS_HARD)
            ) {
                JarvisStateRepository.addDiagnostic(
                    "plan", "FIX_BUDGET_STOP",
                    "Fix re-run roka — budget khatm ('${step.title}')."
                )
                stillMissing.add(refId)
                continue
            }
            when (val gate = gateStep(step, current.planId)) {
                is GateResult.Allow -> Unit
                else -> {
                    JarvisStateRepository.addDiagnostic(
                        "plan", "FIX_GATE_STOP",
                        "Fix re-run roka — gate ne mana kiya ('${step.title}': ${gate::class.simpleName})."
                    )
                    stillMissing.add(refId)
                    continue
                }
            }
            val outcome = runCatching { executeStep(step, current) }.getOrElse { e ->
                StepOutcome.Failed(
                    "fix error: ${(e.message ?: e.javaClass.simpleName).take(100)}"
                )
            }
            when (outcome) {
                is StepOutcome.Done -> {
                    fixBudget?.noteWorkUnitDone()
                    current = updateStep(current, step.id) {
                        it.copy(state = PlanState.DONE, evidence = outcome.evidence)
                    }
                    saveAndPublish(current)
                    freshRefs.addAll(outcome.refs)
                    fixedLabels.add(step.title)
                }
                else -> stillMissing.add(refId)
            }
        }
        lastFinishedPlan = current
        return if (stillMissing.isEmpty()) {
            ExecutorFixResult(
                commandId = commandId,
                attempt = attempt,
                status = FixResultStatus.FIXED,
                freshEvidenceJson = EvidenceRefs.toJson(
                    freshRefs.distinctBy { it.kind to it.ref }
                ),
                detail = "fixed: ${fixedLabels.joinToString(", ")}".take(200)
            )
        } else {
            ExecutorFixResult(
                commandId = commandId,
                attempt = attempt,
                status = FixResultStatus.STILL_MISSING,
                missingRefs = stillMissing,
                detail = "still missing: ${stillMissing.size} ref(s)"
            )
        }
    }

    /** Files of the last finished plan's BUILD project (the expected
     *  set for the GitHub tree re-read). Empty when unknown — the
     *  typed check then proves only that the commit exists. */
    internal fun planBuildProjectFiles(): List<String> {
        val plan = lastFinishedPlan ?: return emptyList()
        val project = resolveProjectName(
            plan.steps.firstOrNull { it.kind == "BUILD" } ?: return emptyList(), plan
        ) ?: return emptyList()
        return ProjectStore.listProjects(engine.planContext())
            .firstOrNull { it.name == project }?.files ?: emptyList()
    }

    /**
     * Typed GitHub re-read (DESIGN §4.3): the same live tree fetch
     * `verifyGithubPush` performs, driven by typed ref fields
     * instead of regex-parsed free text. R1: via the hub proxy —
     * no phone-side token, no direct GitHub call. The regex path
     * stays for the kill-resume flow.
     */
    internal suspend fun verifyGithubCommitTyped(
        owner: String,
        repo: String,
        sha: String,
        expectedFiles: List<String>
    ): TalkerVerificationPolicy.RefOutcome {
        return withContext(Dispatchers.IO) {
            try {
                val fetch = HubGithubClient.fetch(
                    engine.planContext(), owner, repo,
                    "repos/$owner/$repo/git/trees/$sha?recursive=1"
                )
                if (fetch is HubGithubClient.FetchResult.NotConfigured) {
                    return@withContext TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                }
                if (fetch is HubGithubClient.FetchResult.Err) {
                    return@withContext TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                }
                fetch as HubGithubClient.FetchResult.Ok
                if (fetch.status == 404) {
                    return@withContext TalkerVerificationPolicy.RefOutcome.FAILED
                }
                if (expectedFiles.isEmpty()) return@withContext TalkerVerificationPolicy.RefOutcome.PASSED
                val body = fetch.body
                val present = mutableSetOf<String>()
                val treeArr = body.optJSONArray("tree")
                if (treeArr != null) {
                    for (i in 0 until treeArr.length()) {
                        treeArr.optJSONObject(i)?.optString("path", "")
                            ?.takeIf { it.isNotBlank() }?.let { present.add(it) }
                    }
                }
                if (expectedFiles.all { it in present }) {
                    TalkerVerificationPolicy.RefOutcome.PASSED
                } else {
                    TalkerVerificationPolicy.RefOutcome.FAILED
                }
            } catch (e: Exception) {
                TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
            }
        }
    }

    /**
     * Typed Supabase re-read (DESIGN §4.3): `verifySupabaseTablesNow`
     * against the typed expected columns. A null result WITH a
     * recorded column mismatch is a positive failure; a null result
     * WITHOUT one (network / auth) is UNCHECKABLE.
     */
    internal suspend fun verifySupabaseTablesTyped(
        projectRef: String,
        expected: Map<String, Set<String>>
    ): TalkerVerificationPolicy.RefOutcome {
        return withContext(Dispatchers.IO) {
            try {
                val token = AgentSecrets.get(engine.planContext(), AgentSecrets.KEY_SUPABASE_PAT)
                if (token.isBlank()) return@withContext TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                val verified = verifySupabaseTablesNow(token, projectRef, expected)
                if (verified != null) return@withContext TalkerVerificationPolicy.RefOutcome.PASSED
                if (lastSupabaseVerifyMismatch != null) {
                    TalkerVerificationPolicy.RefOutcome.FAILED
                } else {
                    TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                }
            } catch (e: Exception) {
                TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
            }
        }
    }

    /** Typed Vercel re-read (DESIGN §4.3): deployment READY + live URL 200. */
    internal suspend fun verifyVercelDeployTyped(
        deploymentId: String,
        url: String
    ): TalkerVerificationPolicy.RefOutcome {
        return withContext(Dispatchers.IO) {
            try {
                val token = AgentSecrets.get(engine.planContext(), AgentSecrets.KEY_VERCEL_TOKEN)
                if (token.isBlank()) return@withContext TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                val (code, body) = httpGet(
                    "https://api.vercel.com/v13/deployments/$deploymentId",
                    mapOf("Authorization" to "Bearer $token")
                )
                if (code == 404) return@withContext TalkerVerificationPolicy.RefOutcome.FAILED
                if (code !in 200..299) return@withContext TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                val state = JSONObject(body).optString("state", "")
                if (state != "READY") {
                    return@withContext if (state == "ERROR" || state == "CANCELED") {
                        TalkerVerificationPolicy.RefOutcome.FAILED
                    } else {
                        TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                    }
                }
                when (httpGetStatus(url)) {
                    200 -> TalkerVerificationPolicy.RefOutcome.PASSED
                    -1 -> TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
                    else -> TalkerVerificationPolicy.RefOutcome.FAILED
                }
            } catch (e: Exception) {
                TalkerVerificationPolicy.RefOutcome.UNCHECKABLE
            }
        }
    }

    // ---- Name resolution helpers ----

    /** "key=value" (single token) from a step detail string. */
    private fun parseDetailValue(detail: String, key: String): String? {
        val regex = Regex("""(?i)(?:^|[;\s])$key=([^\s;]+)""")
        return regex.find(detail)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    /** "key=<rest of string>" (may contain spaces) from a detail string. */
    private fun parseDetailRest(detail: String, key: String): String? {
        val idx = detail.indexOf("$key=", ignoreCase = true)
        if (idx < 0) return null
        val rest = detail.substring(idx + key.length + 1)
        val end = rest.indexOf(';')
        return (if (end >= 0) rest.substring(0, end) else rest).trim().takeIf { it.isNotBlank() }
    }

    /** "key value" or "key=value" from a step evidence string. */
    private fun parseEvidenceValue(evidence: String, key: String): String? {
        val regex = Regex("""(?i)(?:^|;\s*)$key[= ]([^;]+)""")
        return regex.find(evidence)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun blockedQuestion(step: PlanStep): String {
        val ev = step.evidence.trim()
        if (ev.startsWith("Blocked:")) {
            return ev.removePrefix("Blocked:").trim()
                .takeIf { it.isNotBlank() } ?: "'${step.title}' ruka hua hai — aage badhau?"
        }
        return "'${step.title}' ruka hua hai — aage badhau?"
    }

    /** Project name: this step's detail, else the plan's BUILD
     *  step detail, else the last built project. MINOR-2: a "?"
     *  sentinel is missing, never the invented "jarvis-project"
     *  default that sanitizeProjectName falls back to. */
    private fun resolveProjectName(step: PlanStep, plan: AgentPlan): String? {
        parseDetailValue(step.detail, "project")?.takeUnless { it == "?" }?.let { return ProjectStore.sanitizeProjectName(it) }
        plan.steps.firstOrNull { it.kind == "BUILD" }?.let { buildStep ->
            parseDetailValue(buildStep.detail, "project")?.takeUnless { it == "?" }?.let {
                return ProjectStore.sanitizeProjectName(it)
            }
        }
        return engine.planLastBuildProject().takeIf { it.isNotBlank() }
    }

    /** Repo name from answered clarifications — ONLY when the
     *  answer was given to the repo-name question, or the entry
     *  carries an explicit "repo=<name>". MAJOR-1: a bare
     *  single-token answer to ANY other question (a "haan" to a
     *  retry/overwrite ask, a project name given for BUILD) is
     *  NOT a repo name — accepting it would create a private repo
     *  with an invented name, without asking. Such entries fall
     *  through (null) so the caller asks for the repo name. */
    private fun resolveRepoFromClarifications(plan: AgentPlan): String? {
        for (entry in plan.answeredClarifications.asReversed()) {
            parseDetailValue(entry, "repo")?.let { raw ->
                val name = sanitizeRepoName(raw)
                if (name.isNotBlank()) return name
            }
            val question = entry.substringBefore("-> A:", "").trim()
            if (!question.contains("repo", ignoreCase = true)) continue
            val answer = entry.substringAfter("-> A: ", "").trim()
            if (answer.isBlank() || answer == "?") continue
            if (!answer.matches(Regex("[A-Za-z0-9._-]+")) || answer.length !in 2..100) continue
            val name = sanitizeRepoName(answer)
            if (name.isNotBlank()) return name
        }
        return null
    }

    private fun parseGithubRepo(step: PlanStep): Pair<String, String>? {
        val regex = Regex("""github\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)""")
        val match = regex.find(step.evidence) ?: return null
        return match.groupValues[1] to match.groupValues[2].trimEnd('/')
    }

    private fun sanitizeRepoName(raw: String): String {
        return raw.trim().lowercase()
            .replace(Regex("[^a-z0-9._-]+"), "-")
            .trim('-', '.')
            .take(100)
    }

    private fun sanitizeVercelName(raw: String): String {
        val clean = raw.trim().lowercase()
            .replace(Regex("[^a-z0-9-]+"), "-")
            .trim('-')
            .take(60)
        return clean.ifBlank { "jarvis-site" }
    }

    /** 1.4.22 (item 5a): expected schema as table -> column set,
     *  parsed from the CREATE TABLE blocks. Per block, the
     *  parenthesised body is split on top-level commas; the first
     *  identifier of each part is a column, except constraint
     *  lines (PRIMARY KEY / FOREIGN KEY / UNIQUE / CHECK /
     *  CONSTRAINT), which are skipped. Quotes/backticks are
     *  stripped and both sides lowercased (Postgres folds
     *  unquoted identifiers; builder-generated schemas are
     *  lowercase). 1.4.25 (step 2d): the head regex also accepts
     *  an optional schema qualifier (`public.users` — the bare
     *  name is still captured, matching the
     *  `table_schema = 'public'` verify query); `--` comments
     *  outside string literals are stripped before the depth
     *  scan. NOTED LIMITATION (false-match, not false-mismatch):
     *  a quoted mixed-case identifier folds to lowercase on both
     *  sides, so verification passes while the real identifier
     *  differs in case — a SUPABASE_VERIFY_CASEFOLD diagnostic
     *  (table + column names only, no values) is logged whenever
     *  a quoted identifier was folded. */

    /** 1.4.25 (step 2d): strip `--` line comments that sit OUTSIDE
     *  string literals, before the depth scan in
     *  [parseSchemaColumns]. A `)`/`(` or an apostrophe inside a
     *  comment must not move the paren depth or the quote state
     *  (the old scan had no comment handling, so a comment
     *  paren could truncate or skip a table). Length-preserving
     *  (comment chars become spaces, newlines kept) so head-match
     *  indices still line up with the input. `splitSqlStatements`
     *  is NOT touched — it already strips whole `--` lines for
     *  execution. */
    private fun stripSqlLineComments(schema: String): String {
        val out = StringBuilder(schema.length)
        var i = 0
        var inSingleQuote = false
        while (i < schema.length) {
            val ch = schema[i]
            if (inSingleQuote) {
                out.append(ch)
                if (ch == '\'') inSingleQuote = false
                i++
            } else if (ch == '\'') {
                inSingleQuote = true
                out.append(ch)
                i++
            } else if (ch == '-' && i + 1 < schema.length && schema[i + 1] == '-') {
                // Line comment to end of line; the newline itself is
                // kept (appended by the next loop pass) so line
                // structure — and every index — is preserved.
                while (i < schema.length && schema[i] != '\n') {
                    out.append(' ')
                    i++
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private fun parseSchemaColumns(schema: String): Map<String, Set<String>> {
        // 1.4.25 (step 2d): scan the comment-stripped copy — a `)`/`(`
        // or an apostrophe inside a `--` comment must not move the
        // paren depth or the quote state. Same length as the input,
        // so every head-match index still lines up.
        val code = stripSqlLineComments(schema)
        val result = mutableMapOf<String, Set<String>>()
        val headRegex = Regex("""(?i)CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?(?:["`]?[A-Za-z_][A-Za-z0-9_]*["`]?\.)?["`]?([A-Za-z_][A-Za-z0-9_]*)["`]?\s*\(""")
        for (match in headRegex.findAll(code)) {
            val rawTable = match.groupValues[1]
            val table = rawTable.lowercase()
            // 1.4.25 (step 2d): a quoted mixed-case table name was
            // folded to lowercase for the case-folded comparison
            // (see the KDoc limitation) — log it, names only.
            // Quoted-but-already-lowercase folds to itself, so it
            // logs nothing.
            val headText = match.value.trimEnd().removeSuffix("(").trimEnd()
            if ((headText.endsWith("\"$rawTable\"") || headText.endsWith("`$rawTable`")) &&
                rawTable != table
            ) {
                JarvisStateRepository.addDiagnostic(
                    "supabase", "SUPABASE_VERIFY_CASEFOLD",
                    "table=$rawTable folded to lowercase for verification"
                )
            }
            var depth = 1
            var i = match.range.last + 1
            val bodyStart = i
            var bodyEnd = -1
            var inSingleQuote = false
            while (i < code.length) {
                val ch = code[i]
                if (ch == '\'') inSingleQuote = !inSingleQuote
                if (!inSingleQuote) {
                    if (ch == '(') depth++
                    if (ch == ')') {
                        depth--
                        if (depth == 0) { bodyEnd = i; break }
                    }
                }
                i++
            }
            if (bodyEnd < 0) continue
            val body = code.substring(bodyStart, bodyEnd)
            val columns = mutableSetOf<String>()
            var partStart = 0
            var d = 0
            var q = false
            fun flushPart(end: Int) {
                val part = body.substring(partStart, end).trim()
                if (part.isNotEmpty()) {
                    val first = Regex("""^["`]?([A-Za-z_][A-Za-z0-9_]*)""")
                        .find(part)?.groupValues?.get(1)
                    if (first != null &&
                        first.uppercase() !in setOf("PRIMARY", "FOREIGN", "UNIQUE", "CHECK", "CONSTRAINT")
                    ) {
                        // 1.4.25 (step 2d): same fold diagnostic for
                        // a quoted mixed-case column (names only).
                        if ((part.startsWith("\"") || part.startsWith("`")) &&
                            first != first.lowercase()
                        ) {
                            JarvisStateRepository.addDiagnostic(
                                "supabase", "SUPABASE_VERIFY_CASEFOLD",
                                "table=$table column=$first folded to lowercase for verification"
                            )
                        }
                        columns.add(first.lowercase())
                    }
                }
                partStart = end + 1
            }
            var j = 0
            while (j < body.length) {
                val ch = body[j]
                if (ch == '\'') q = !q
                if (!q) {
                    if (ch == '(') d++
                    if (ch == ')') d--
                    if (ch == ',' && d == 0) flushPart(j)
                }
                j++
            }
            flushPart(body.length)
            if (columns.isNotEmpty()) result[table] = columns
        }
        return result
    }

    private fun splitSqlStatements(schema: String): List<String> {
        return schema.split(";").map { stmt ->
            stmt.lines().filter { !it.trim().startsWith("--") }.joinToString("\n").trim()
        }.filter { it.isNotBlank() }
    }

    // ---- Plan bookkeeping ----

    private fun publish(plan: AgentPlan) {
        JarvisStateRepository.setPlanState(plan.toView())
    }

    private fun saveAndPublish(plan: AgentPlan) {
        // R1 (N3): every save carries the current budget snapshot
        // so agent_plan.json always holds the live budget state.
        val withBudget = taskBudget?.let { plan.copy(budget = it.snapshot()) } ?: plan
        AgentPlanStore.save(engine.planContext(), withBudget)
        publish(withBudget)
    }

    private fun updateStep(plan: AgentPlan, stepId: String, transform: (PlanStep) -> PlanStep): AgentPlan {
        val now = System.currentTimeMillis()
        // R2.7: merge any pending trajectory lines into the plan copy
        // (deduped) so the persisted plan carries the mini-swe
        // trajectory. This is the post-execution choke point — every
        // executed step flows through here before its save.
        // 1.30.0 (G15/P2.4): the trajectory APPENDS across runs
        // (plan.trajectory survives runPlan's fresh start) — capped
        // at the last 50 entries so a long-lived plan never grows
        // the file without bound.
        val mergedTrajectory = if (runTrajectory.isEmpty()) {
            plan.trajectory
        } else {
            (plan.trajectory + runTrajectory).distinct().takeLast(50)
        }
        runTrajectory.clear()
        return plan.copy(
            steps = plan.steps.map { if (it.id == stepId) transform(it).copy(updatedAtMs = now) else it },
            updatedAtMs = now,
            trajectory = mergedTrajectory
        )
    }

    // ---- HTTP primitives (blocking — callers run them on IO) ----

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        httpClient.newCall(builder.build()).execute().use { resp ->
            return resp.code to (resp.body?.string().orEmpty())
        }
    }

    private fun httpPostJson(
        url: String,
        token: String?,
        json: String,
        accept: String
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(url)
            .addHeader("Accept", accept)
            .post(json.toRequestBody("application/json".toMediaType()))
        if (token != null) builder.addHeader("Authorization", "Bearer $token")
        httpClient.newCall(builder.build()).execute().use { resp ->
            return resp.code to (resp.body?.string().orEmpty())
        }
    }

    private suspend fun httpGetStatus(url: String): Int {
        return withContext(Dispatchers.IO) {
            try {
                httpGet(url).first
            } catch (e: Exception) {
                -1
            }
        }
    }

    /** 2xx = body; anything else throws IllegalStateException
     *  ("HTTP <code>: ...") — the same fail-fast shape LlmClient
     *  uses, so the retry helper can classify it. */
    private fun requireOk(code: Int, body: String, what: String): String {
        if (code in 200..299) return body
        throw IllegalStateException("HTTP $code: ${body.take(300)} ($what)")
    }

    private fun isRetryableHttpError(e: IllegalStateException): Boolean {
        return (e.message ?: "").trim().startsWith("HTTP 5")
    }

    /** One retry on network failure / HTTP 5xx only. A 4xx is the
     *  true answer — never retried (blind replays of mutating
     *  calls after an unknown outcome are how duplicates happen). */
    private fun <T> withOneRetryOnNetworkOr5xx(block: () -> T): T {
        try {
            return block()
        } catch (e: IOException) {
            // network failure — one retry below
        } catch (e: IllegalStateException) {
            if (!isRetryableHttpError(e)) throw e
            // 5xx — one retry below
        }
        return block()
    }

    companion object {
        /** Same pay/send vocabulary as the engine gate
         *  (PAY_SEND_KEYWORDS) — a plan step whose wording matches
         *  is routed through the gate's sensitive path. */
        private val PAY_WORDS = listOf(
            "pay", "payment", "upi", "checkout", "place order",
            "confirm order", "buy now", "send", "bhej"
        )
        // 1.31.0 (P4.3): the F29 worst-case constant (12 calls per
        // planNext) is DELETED — planNext now reports its real
        // attempt count (PlanResult.attempts) and the executor
        // charges that instead. A first-try success spends 1
        // call; the other 11 were counted, never spent.
    }
}
