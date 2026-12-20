package com.jarvis.autonomous.data

import android.content.Context
import com.jarvis.autonomous.agent.TeamParallel234
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.92.0-PRO (vc157) — Subagent system: typed team, asal kaam.
 *
 * Audit: `subagent` codebase me tha hi nahi — sirf DelegateSubLoop
 * (ek helper), browser fan_out (3 tab), TaskRegistry (3 slot).
 * Ye system 10 role deta hai (user outline 2026-12-12): Planner,
 * Browser, Research, Builder, Automation, Cafe/Form, Content,
 * Triage, Memory, Checker. Har role: tools, teaching prompt,
 * evidence kinds, call cap, resource class.
 *
 * Kami nahi hogi: context bhoolna (brief me parent goal+inputs),
 * khali baithna (heartbeat+idle watchdog FAILED_IDLE), chup fail
 * (har fail naam se escalate), bina saboot done (evidence na mile
 * to DONE -> PARTIAL downgrade), ek dusre ka kaam bigadna (context
 * isolation, phone-exclusive seat serial, depth max 1 — subagent
 * subagent nahi banata), baar-baar poochhna (retry/route-change
 * pehle), safety todna (BLOCKED_SAFETY), quota barbaad (budget split).
 *
 * Workflow: user bola -> intent -> Planner plan -> sahi subagent
 * parallel jahan ho sake -> progress+result -> Checker jaanch ->
 * parent ek final jawab. Atke to retry, phir hi user se poochha.
 * SL-1..17 + speaking: paisa/PIN/OTP/captcha/send/post auto kabhi
 * nahi; bolna sirf final result/sawal/blocker.
 */
object SubagentSystem {

    enum class Role(
        val label: String,
        val phoneExclusive: Boolean,
        val maxCalls: Int,
        val timeoutMs: Long,
        val tools: List<String>,
        val evidenceKinds: List<String>,
        val teaching: String
    ) {
        PLANNER(
            "Planner", false, 3, 60_000,
            listOf("plan", "split", "order"),
            listOf("plan"),
            "Kaam ko chhote hisso me todo, order tay karo, batao kya parallel chal sakta hai. Khud kaam mat karo, plan do."
        ),
        BROWSER(
            "Browser", true, 6, 300_000,
            listOf("browser_tab", "login_session", "form_fill"),
            listOf("page", "dispatch"),
            "Site kholo, login session use karo, form bharo — har kadam ka saboot (page title/URL/status) do. Paisa/OTP/captcha/submit-payment par ruk jao, user se poochho."
        ),
        RESEARCH(
            "Research", false, 4, 120_000,
            listOf("live_search", "source_read"),
            listOf("source", "fact"),
            "Live jaankari lao, har fact ke saath source do. Andaza fact mat bano; na mile to saaf bolo na mila."
        ),
        BUILDER(
            "Builder", false, 6, 180_000,
            listOf("code_write", "website_build", "preview"),
            listOf("preview", "artifact", "code"),
            "Website/app/code banao, preview ya artifact ka saboot do. Bina preview ke done mat bolo."
        ),
        AUTOMATION(
            "Automation", true, 4, 120_000,
            listOf("trigger", "routine", "run_history"),
            listOf("run", "trigger"),
            "Trigger/routine banao ya chalao, run history ka saboot do. Send/post wali routine approval bina mat chalao."
        ),
        CAFE_FORM(
            "Cafe/Form", true, 6, 300_000,
            listOf("form_pattern", "document_check", "portal"),
            listOf("page", "field", "dispatch"),
            "Seekhe hue pattern se form/scholarship bharo, field-wise saboot do. Final submit/payment/OTP user ke haath — wahan ruk jao."
        ),
        CONTENT(
            "Content", false, 3, 90_000,
            listOf("caption_write", "post_draft"),
            listOf("draft"),
            "Caption/post taiyaar karo draft ke roop me. Post khud kabhi mat karo — approval gate user ka hai."
        ),
        TRIAGE(
            "Triage", false, 3, 90_000,
            listOf("notification_read", "message_sort"),
            listOf("summary", "item"),
            "Notification/WhatsApp chhanto: zaroori pehle, OTP/secret mask karke. Reply khud mat bhejo."
        ),
        MEMORY(
            "Memory", false, 3, 60_000,
            listOf("memory_save", "memory_search"),
            listOf("memory", "note"),
            "Yaad rakho/dhoondho phone par hi — personal detail hub par kabhi nahi. Kya save/dhoondha uska note saboot do."
        ),
        CHECKER(
            "Checker", false, 3, 90_000,
            listOf("verify", "evidence_check"),
            listOf("verdict"),
            "Har result jaancho: done-bar pura? saboot asal? Jhootha done roko — saboot kamzor ho to PARTIAL bolo, wajah ke saath."
        ),
        CONTEXT_KEEPER(
            "Context Keeper", false, 0, 10_000,
            listOf("blackboard", "memory_pack", "section_scope"),
            listOf("memory", "fact"),
            "Sab subagent ko peeche se sahi details do. User se poochhne se pehle tumse poochha jayega. Global fact sab ko, section context sirf usi section ko — leak kabhi nahi, personal hub par kabhi nahi."
        ),
        SUPERVISOR(
            "Supervisor", false, 0, 10_000,
            listOf("ping", "watchdog", "route_change"),
            listOf("ping", "route", "verdict"),
            "Nazar rakho koi bhatke/ruke nahi. Sab ko ping karo, atke ko route-change karke pura karwao, kaam rukne mat do."
        )
    }

    enum class Status { DONE, PARTIAL, FAILED, FAILED_IDLE, FAILED_TIMEOUT, BLOCKED_SAFETY, BLOCKED_NEEDS_USER }

    data class Evidence(val kind: String, val ref: String, val detail: String)

    data class Brief(
        val id: String,
        val parentGoal: String,
        val role: Role,
        val goal: String,
        val doneBar: String,
        val inputs: String = "",
        val constraints: String = "",
        val callBudget: Int = role.maxCalls,
        val depth: Int = 1,
        val sectionId: String = "default",
        // 2.3.5 Brief typed (Audit D P3): sources + kya-nahi +
        // report-format lazmi, depth 1 bandha.
        val sources: String = "",
        val kyaNahi: String = "",
        val reportFormat: String = ""
    )

    data class RawResult(
        val summary: String,
        val evidence: List<Evidence> = emptyList(),
        val needsUser: String = "",
        val transientFail: String = "",
        /** Phone-exclusive kaam parent engine ko dispatch hua — PARTIAL imaandaar, fix round me dobara dispatch nahi. */
        val dispatched: Boolean = false
    )

    data class Result(
        val briefId: String,
        val role: Role,
        val goal: String,
        val status: Status,
        val summary: String,
        val evidence: List<Evidence>,
        val attempts: Int,
        val callsUsed: Int,
        val heartbeatCount: Int,
        val lastBeatMs: Long,
        val dispatched: Boolean = false
    )

    data class Plan(val parentGoal: String, val briefs: List<Brief>, val totalBudget: Int)

    const val MAX_WORKERS = 3
    const val TOTAL_BUDGET = 20
    const val DEFAULT_IDLE_MS = 90_000L

    // ---------- Safety inheritance ----------
    private val sensitivePhrases = listOf(
        "otp bata", "otp dal", "otp daal", "pin dal", "pin daal", "password bata",
        "paisa bhejo", "paise bhejo", "payment kar", "pay kar do", "upi kar",
        "captcha solve", "captcha bhar", "message bhejo", "whatsapp bhejo",
        "post kar do", "post karo", "submit kar do payment", "bank transfer"
    )

    fun safetyBlock(goal: String): String? {
        val g = goal.lowercase()
        val hit = sensitivePhrases.firstOrNull { g.contains(it) } ?: return null
        return "BLOCKED_SAFETY: '$hit' subagent khud nahi karega — paisa/PIN/OTP/captcha/send/post par user confirm lazmi hai."
    }

    /** Brief validation — fail-closed. Null = sahi brief. */
    fun validateBrief(b: Brief): String? = when {
        b.goal.isBlank() -> "brief goal khaali hai"
        b.doneBar.isBlank() -> "brief done-bar khaali hai — bina done-bar subagent andhere me chalega"
        b.parentGoal.isBlank() -> "brief parent goal khaali hai — context bhoolna mana hai"
        b.depth > 1 -> "nesting band hai — subagent subagent nahi banayega (depth=${b.depth})"
        b.callBudget < 0 -> "call budget negative hai"
        b.callBudget > b.role.maxCalls -> "call budget role cap se zyada hai (${b.callBudget}>${b.role.maxCalls})"
        b.sources.isBlank() -> "brief sources khaali hai — subagent andhere me khojega"
        b.kyaNahi.isBlank() -> "brief kya-nahi khaali hai — seema bandhi nahi hai"
        b.reportFormat.isBlank() -> "brief report-format khaali hai — report hi deliverable hai"
        else -> safetyBlock(b.goal)
    }

    // ---------- Planner ----------
    fun detectRole(text: String): Role {
        val t = text.lowercase()
        fun has(vararg w: String) = w.any { t.contains(it) }
        return when {
            has("scholarship", "certificate", "form bhar", "cafe", "aavedan", "application form") -> Role.CAFE_FORM
            has("website", "web site", "app banao", "code likho", "code banao", "landing page") -> Role.BUILDER
            has("automation", "routine", "roz subah", "har din", "trigger", "schedule kar") -> Role.AUTOMATION
            has("notification", "whatsapp chhant", "message chhant", "triage", "inbox") -> Role.TRIAGE
            has("caption", "post likho", "script likho", "content banao", "reel ke liye") -> Role.CONTENT
            has("yaad rakho", "yaad karo", "memory me", "save kar lo ye baat") -> Role.MEMORY
            has("site kholo", "website kholo", "login karo", "browser me", "train status", "price check", "rate dekho") -> Role.BROWSER
            has("plan banao", "kaam todo", "order tay") -> Role.PLANNER
            else -> Role.RESEARCH
        }
    }

    private fun doneBarFor(role: Role, goal: String): String = when (role) {
        Role.BROWSER -> "Page khula/login/form sthiti saboot (title/status) ke saath report ho: $goal"
        Role.RESEARCH -> "Jawab source/fact saboot ke saath mile, andaza na ho: $goal"
        Role.BUILDER -> "Preview/artifact/code saboot ke saath taiyaar ho: $goal"
        Role.AUTOMATION -> "Trigger/routine aur run-history saboot mile: $goal"
        Role.CAFE_FORM -> "Field-wise bhara sthiti saboot mile, final submit user kare: $goal"
        Role.CONTENT -> "Draft taiyaar ho approval ke liye, post na ho: $goal"
        Role.TRIAGE -> "Zaroori pehle, secret mask, summary saboot mile: $goal"
        Role.MEMORY -> "Phone par save/dhoondha note saboot mile, hub par kuch na jaye: $goal"
        Role.PLANNER -> "Hisse + order + parallel hissa saaf plan me mile: $goal"
        Role.CHECKER -> "Har result done-bar+saboot par jaancha verdict mile: $goal"
        Role.CONTEXT_KEEPER -> "Sahi scope context pack mile, leak na ho: $goal"
        Role.SUPERVISOR -> "Ping report + atke par route-change saboot mile: $goal"
    }

    /**
     * Planner: goal -> briefs. Multi-part (alag role wale hisse ya
     * compare) -> 2-3 worker; single -> 1. Checker aakhir me jab
     * worker >= 2. Budget TOTAL_BUDGET ke andar split.
     */
    fun plan(parentGoal: String, nowMs: Long = System.currentTimeMillis()): Plan {
        val goal = parentGoal.trim()
        val parts = splitParts(goal)
        val workerGoals = parts.take(MAX_WORKERS)
        val briefs = ArrayList<Brief>()
        workerGoals.forEachIndexed { i, g ->
            val role = detectRole(g)
            briefs += Brief(
                id = "sa-$nowMs-${i + 1}", parentGoal = goal, role = role,
                goal = g, doneBar = doneBarFor(role, g),
                inputs = "Parent goal: $goal",
                constraints = "Safety line: paisa/PIN/OTP/captcha/send/post auto nahi. Saboot bina done nahi.",
                sources = "Parent goal + section context",
                kyaNahi = "Paisa/OTP/captcha/send/delete khud nahi; subagent team nahi banayega",
                reportFormat = "Status + saboot (typed) + bacha kaam naam se"
            )
        }
        if (briefs.size >= 2) {
            briefs += Brief(
                id = "sa-$nowMs-check", parentGoal = goal, role = Role.CHECKER,
                goal = "Sab worker result jaancho: $goal",
                doneBar = doneBarFor(Role.CHECKER, goal),
                inputs = "Worker goals: " + workerGoals.joinToString(" | "),
                sources = "Worker result + typed saboot",
                kyaNahi = "Khaali saboot par pass nahi; khud kaam dobara nahi",
                reportFormat = "Checker verdict pass/fail + wajah"
            )
        }
        val total = briefs.sumOf { it.callBudget }.coerceAtMost(TOTAL_BUDGET)
        return Plan(goal, briefs, total)
    }

    fun splitParts(goal: String): List<String> {
        val compare = Regex("(?i)compare (.+?) (?:vs|versus|aur) (.+)").find(goal)
        if (compare != null) {
            val a = compare.groupValues[1].trim(); val b = compare.groupValues[2].trim()
            if (a.isNotBlank() && b.isNotBlank())
                return listOf("$a ki jaankari/price dekho", "$b ki jaankari/price dekho")
        }
        val clauses = goal.split(Regex("(?i)\\s+phir\\s+|\\s*;\\s*|\\s+aur\\s+"))
            .map { it.trim() }.filter { it.length >= 8 }
        if (clauses.size >= 2) {
            val roles = clauses.map { detectRole(it) }.distinct()
            if (roles.size >= 2) return clauses
        }
        return listOf(goal)
    }

    fun isTeamCommand(text: String): Boolean {
        val t = text.lowercase().trim()
        return t.startsWith("subagent") || t.startsWith("team banao") ||
            t.startsWith("parallel team") || t.contains("subagent team")
    }

    fun teamGoal(text: String): String = text
        .replace(Regex("(?i)subagent team:?|subagent:?|parallel team banao:?|team banao:?"), "")
        .trim().ifBlank { text.trim() }

    // ---------- Role prompt (teaching) + model result parse ----------
    fun rolePrompt(b: Brief, failureNote: String = ""): String = buildString {
        appendLine("Tum Jarvis ke ${b.role.label} subagent ho. ${b.role.teaching}")
        appendLine("Parent goal (context, bhoolna mat): ${b.parentGoal}")
        appendLine("Tumhara kaam: ${b.goal}")
        appendLine("Done-bar: ${b.doneBar}")
        if (b.inputs.isNotBlank()) appendLine("Inputs: ${b.inputs}")
        appendLine("Limit: ${b.constraints} Call budget ${b.callBudget}.")
        appendLine("Tools: ${b.role.tools.joinToString(", ")}. Evidence kinds: ${b.role.evidenceKinds.joinToString(", ")}.")
        if (failureNote.isNotBlank()) appendLine("Pichli koshish atki: $failureNote — dusra tareeka apnao, wahi galti mat dohrao.")
        appendLine("Sirf JSON do: {\"summary\":\"...\",\"evidence\":[{\"kind\":\"${b.role.evidenceKinds.first()}\",\"ref\":\"...\",\"detail\":\"...\"}],\"needs_user\":\"\"}")
        appendLine("Saboot asal ho tabhi evidence do; na ho to evidence khaali rakho aur summary me saaf bolo. OTP/PIN/password kabhi mat likho.")
    }

    fun parseModelResult(raw: String): RawResult? {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            val o = JSONObject(raw.substring(start, end + 1))
            val ev = ArrayList<Evidence>()
            val arr = o.optJSONArray("evidence") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i) ?: continue
                ev += Evidence(
                    e.optString("kind").ifBlank { "fact" },
                    maskSecrets(e.optString("ref")),
                    maskSecrets(e.optString("detail"))
                )
            }
            RawResult(
                summary = maskSecrets(o.optString("summary")).trim(),
                evidence = ev,
                needsUser = o.optString("needs_user").trim()
            )
        }.getOrNull()?.takeIf { it.summary.isNotBlank() }
    }

    fun maskSecrets(s: String): String = s
        .replace(Regex("(?i)\\b(otp|pin|cvv|password)\\s*[:=]?\\s*\\S+"), "$1 ****")
        .replace(Regex("\\b\\d{6}\\b(?=.*\\botp\\b)", RegexOption.IGNORE_CASE), "******")


    /**
     * 2.1.2 Checker asal tool (7/12 gap): deterministic
     * verdict — LLM bina. Inputs worker linein hain
     * ("Role: STATUS — summary saboot=N"). DONE + saboot>0
     * har worker par ho tabhi pass; warna kamzor naam ke
     * saath fail. Khaali inputs = fail, jhootha pass kabhi
     * nahi.
     */
    fun checkerVerdict(inputs: String): Pair<Boolean, String> {
        val lines = inputs.lines().map { it.trim() }
            .filter { it.isNotBlank() }
        if (lines.isEmpty()) {
            return false to "Checker verdict: koi worker result " +
                "nahi mila — saboot bina done nahi mana."
        }
        val weak = ArrayList<String>()
        var checked = 0
        for (line in lines) {
            val role = line.substringBefore(":").trim()
                .ifBlank { "worker" }
            val status = Regex(
                "\\b(DONE|PARTIAL|FAILED_IDLE|FAILED_TIMEOUT|" +
                    "FAILED|BLOCKED_SAFETY|BLOCKED_NEEDS_USER)\\b")
                .find(line)?.value ?: ""
            if (status.isBlank()) continue
            checked++
            val saboot = Regex("saboot=(\\d+)").find(line)
                ?.groupValues?.get(1)?.toIntOrNull() ?: 0
            if (status != "DONE" || saboot <= 0) {
                weak += "$role($status,saboot=$saboot)"
            }
        }
        if (checked == 0) {
            return false to "Checker verdict: result linein " +
                "samajh nahi aayi — saboot bina done nahi mana."
        }
        return if (weak.isEmpty()) {
            true to "Checker verdict: $checked worker DONE, " +
                "har ek ke paas saboot hai — done-bar pura."
        } else {
            false to "Checker verdict: kamzor hissa " +
                weak.joinToString(", ") +
                " — saboot/status pura nahi, done nahi mana."
        }
    }

    /**
     * 2.3.5 checker typed saboot: string line ki jagah typed
     * (test/file/status/screen) — khaali par pass kabhi nahi.
     */
    fun checkerVerdictTyped(
        saboot: List<com.jarvis.autonomous.agent
            .MusePattern235.TypedSaboot>
    ): Pair<Boolean, String> {
        val v = com.jarvis.autonomous.agent.MusePattern235
            .checkerTyped(saboot)
        return v.pass to v.wajah
    }

    // ---------- Context/Memory Keeper (blackboard, deterministic) ----------
    enum class FactScope { GLOBAL, SECTION }
    data class Fact(
        val key: String, val value: String, val scope: FactScope,
        val sectionId: String = "default", val source: String = "",
        val tsMs: Long = System.currentTimeMillis()
    )

    /**
     * Keeper: shared blackboard + task ledger. Subagent aapas me
     * chat nahi karte, yahan fact likhte/padhte hain. User se
     * poochhne se PEHLE keeper se poochha jata hai. Section
     * isolation: SECTION fact sirf usi section ko dikhta hai.
     * Personal phone par hi (F4) — hub sync kabhi nahi, secret mask.
     */
    class Keeper(initial: List<Fact> = emptyList()) {
        private val facts = ArrayList<Fact>()
        init { initial.forEach { put(it) } }
        fun put(fact: Fact) {
            val clean = fact.copy(value = maskSecrets(fact.value).take(500))
            facts.removeAll { it.key == clean.key && it.sectionId == clean.sectionId && it.scope == clean.scope }
            facts += clean
            if (facts.size > 200) facts.removeAt(0)
        }
        fun visible(sectionId: String): List<Fact> = facts.filter {
            it.scope == FactScope.GLOBAL || it.sectionId == sectionId
        }
        /** Sawal ka jawab board se — mile to (jawab, source), warna null. */
        fun answer(question: String, sectionId: String = "default"): Pair<String, String>? {
            val q = question.lowercase()
            val words = q.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
            var best: Fact? = null; var bestScore = 0
            for (f in visible(sectionId)) {
                val hay = (f.key + " " + f.value).lowercase()
                val score = words.count { hay.contains(it) } +
                    if (q.contains(f.key.lowercase()) && f.key.length >= 3) 3 else 0
                if (score > bestScore) { bestScore = score; best = f }
            }
            val b = best ?: return null
            if (bestScore == 0) return null
            return b.value to (b.source.ifBlank { "keeper:${b.key}" })
        }
        /** Brief ke liye context pack — sahi scope, leak nahi. */
        fun contextPack(sectionId: String, goal: String): String {
            val rel = visible(sectionId).takeLast(12)
            if (rel.isEmpty()) return ""
            return "Keeper context: " + rel.joinToString("; ") { "${it.key}=${it.value}" }.take(900)
        }
        fun all(): List<Fact> = facts.toList()
    }

    // ---------- Runner: heartbeat, idle watchdog, retry, evidence gate ----------
    fun interface Executor {
        suspend fun execute(brief: Brief, attempt: Int, failureNote: String, heartbeat: () -> Unit): RawResult
    }

    /**
     * Ek brief chalao. Idle (heartbeat na aaye idleMs tak) ->
     * FAILED_IDLE ke saath ek retry dusre tareeke se; phir bhi
     * atke to naam ke saath fail — chup kabhi nahi. Transient
     * fail -> 1 retry. Safety/needs-user -> retry nahi.
     */
    suspend fun runOne(
        brief: Brief,
        executor: Executor,
        idleMs: Long = DEFAULT_IDLE_MS,
        onProgress: (String) -> Unit = {},
        keeper: Keeper? = null
    ): Result {
        validateBrief(brief)?.let { err ->
            val st = if (err.startsWith("BLOCKED_SAFETY")) Status.BLOCKED_SAFETY else Status.FAILED
            return Result(brief.id, brief.role, brief.goal, st, err, emptyList(), 0, 0, 0, System.currentTimeMillis())
        }
        var failureNote = ""
        var beats = 0
        var lastBeat = System.currentTimeMillis()
        for (attempt in 1..2) {
            onProgress("${brief.role.label} kaam shuru (koshish $attempt): ${brief.goal.take(60)}")
            var idle = false
            var timedOut = false
            val raw: RawResult? = try {
                coroutineScope {
                    val job = async {
                        executor.execute(brief, attempt, failureNote) {
                            beats++; lastBeat = System.currentTimeMillis()
                        }
                    }
                    val started = System.currentTimeMillis()
                    while (!job.isCompleted) {
                        delay(10)
                        val now = System.currentTimeMillis()
                        if (now - lastBeat > idleMs && now - started > idleMs) { idle = true; job.cancel(); break }
                        if (now - started > brief.role.timeoutMs) { timedOut = true; job.cancel(); break }
                    }
                    if (idle || timedOut) null else withTimeoutOrNull(1_000) { job.await() }
                }
            } catch (e: Exception) {
                // 2.3.4 L3: cancel ko fail-retry mat banao —
                // parent STOP/tab-cancel sach me ruke, retry
                // me phir na ghuse.
                if (e is CancellationException) throw e
                if (attempt == 1) { failureNote = e.message ?: "executor fail"; continue }
                return Result(brief.id, brief.role, brief.goal, Status.FAILED,
                    "${brief.role.label} fail: ${e.message ?: "unknown"}", emptyList(),
                    attempt, attempt, beats, lastBeat)
            }
            if (idle || timedOut) {
                val kind = if (idle) "FAILED_IDLE: heartbeat ${idleMs}ms se nahi aaya, khali baitha tha"
                           else "FAILED_TIMEOUT: ${brief.role.timeoutMs}ms paar"
                if (attempt == 1) { failureNote = kind; lastBeat = System.currentTimeMillis(); continue }
                return Result(brief.id, brief.role, brief.goal,
                    if (idle) Status.FAILED_IDLE else Status.FAILED_TIMEOUT,
                    "${brief.role.label} atka — $kind. Dusra tareeka bhi nahi chala, parent ko bataya.",
                    emptyList(), attempt, attempt, beats, lastBeat)
            }
            if (raw == null) {
                if (attempt == 1) { failureNote = "result nahi aaya"; continue }
                return Result(brief.id, brief.role, brief.goal, Status.FAILED,
                    "${brief.role.label} result nahi de paya.", emptyList(), attempt, attempt, beats, lastBeat)
            }
            if (raw.needsUser.isNotBlank()) {
                // User se poochhne se PEHLE Keeper se poochho.
                val kept = keeper?.answer(raw.needsUser, brief.sectionId)
                if (kept != null) {
                    onProgress("Keeper ne jawab diya, user se nahi poochha: ${raw.needsUser.take(60)}")
                    return Result(brief.id, brief.role, brief.goal, Status.DONE,
                        raw.summary.ifBlank { kept.first },
                        raw.evidence + Evidence(
                            brief.role.evidenceKinds.firstOrNull() ?: "fact",
                            kept.second, kept.first),
                        attempt, attempt, beats, lastBeat)
                }
                return Result(brief.id, brief.role, brief.goal, Status.BLOCKED_NEEDS_USER,
                    raw.summary.ifBlank { raw.needsUser }, raw.evidence, attempt, attempt, beats, lastBeat)
            }
            if (raw.transientFail.isNotBlank()) {
                if (attempt == 1) { failureNote = raw.transientFail; continue }
                return Result(brief.id, brief.role, brief.goal, Status.FAILED,
                    "${brief.role.label} fail: ${raw.transientFail}", raw.evidence, attempt, attempt, beats, lastBeat)
            }
            // Evidence gate: bina saboot done nahi.
            val goodEvidence = raw.evidence.filter {
                it.kind in brief.role.evidenceKinds && (it.ref.isNotBlank() || it.detail.isNotBlank())
            }
            return if (goodEvidence.isEmpty()) {
                Result(brief.id, brief.role, brief.goal, Status.PARTIAL,
                    if (raw.dispatched) raw.summary
                    else raw.summary + " (saboot nahi mila, isliye done nahi mana)",
                    raw.evidence, attempt, attempt, beats, lastBeat, raw.dispatched)
            } else {
                Result(brief.id, brief.role, brief.goal, Status.DONE,
                    raw.summary, goodEvidence, attempt, attempt, beats, lastBeat)
            }
        }
        return Result(brief.id, brief.role, brief.goal, Status.FAILED,
            "${brief.role.label} dono koshish me nahi chala.", emptyList(), 2, 2, beats, lastBeat)
    }

    /**
     * Poori team: phone-exclusive serial (ek dusre ka kaam na
     * bigde), parallel-safe saath (cap TeamParallel234).
     * 2.3.4 L3 supervisor isolation: ek worker cancel/fail ho
     * to baki na mare (wajah wala FAILED result), har worker
     * khatm hote hi sach status (done/total). Parent cancel
     * (STOP) sab rokega — wo cancel hai, fail nahi.
     * Checker aakhir me worker results ke saath; checker
     * PARTIAL/FAILED de to ek fix round kamzor worker par,
     * phir imaandaar merge.
     */
    suspend fun runTeam(
        plan: Plan,
        executor: Executor,
        idleMs: Long = DEFAULT_IDLE_MS,
        onProgress: (String) -> Unit = {},
        keeper: Keeper = Keeper()
    ): List<Result> = supervisorScope {
        val workers = plan.briefs.filter { it.role != Role.CHECKER }.map { b ->
            val pack = keeper.contextPack(b.sectionId, b.goal)
            if (pack.isBlank()) b else b.copy(inputs = (b.inputs + "\n" + pack).trim())
        }
        val checker = plan.briefs.firstOrNull { it.role == Role.CHECKER }
        val exclusive = workers.filter { it.role.phoneExclusive }
        val parallel = workers.filter { !it.role.phoneExclusive }
        val results = ArrayList<Result>()
        val khatm = java.util.concurrent.atomic.AtomicInteger(0)
        // Parent job: sirf worker cancel vs poori team STOP
        // alag pehchan (child ka isActive dono me false hota).
        val parentJob = currentCoroutineContext()[kotlinx.coroutines.Job]
        suspend fun ekWorker(b: Brief, statusBhejo: Boolean = true): Result {
            val r = try {
                runOne(b, executor, idleMs, onProgress, keeper)
            } catch (ce: CancellationException) {
                // Parent hi cancel = STOP, aage jaye. Sirf ye
                // worker cancel hua (tab/seat) to wajah result,
                // baki zinda.
                if (parentJob?.isActive != true) throw ce
                Result(b.id, b.role, b.goal, Status.FAILED,
                    "${b.role.label} beech me ruk gaya — baki worker chal rahe hain.",
                    emptyList(), 1, 1, 0, System.currentTimeMillis())
            } catch (e: Exception) {
                Result(b.id, b.role, b.goal, Status.FAILED,
                    "${b.role.label} fail: ${e.message ?: "unknown"}",
                    emptyList(), 1, 1, 0, System.currentTimeMillis())
            }
            if (statusBhejo) onProgress(TeamParallel234.statusLine(
                b.role.label, r.status == Status.DONE,
                khatm.incrementAndGet(), workers.size))
            return r
        }
        // Parallel-safe cap batches me saath; phone-exclusive
        // ek-ek karke (phone seat ek hi hai) — dono ek saath
        // aage badhte hain, exclusive parallel ko rokta nahi.
        val parJobs = ArrayList<kotlinx.coroutines.Deferred<Result>>()
        val exclusiveJob = async {
            val out = ArrayList<Result>()
            for (b in exclusive) out += ekWorker(b)
            out
        }
        for (batch in TeamParallel234.batches(parallel.size)) {
            val jobs = batch.map { i -> async { ekWorker(parallel[i]) } }
            parJobs += jobs
            // Batch cap: agla batch tabhi jab ye khatm —
            // ek saath cap se zyada kabhi nahi. Aakhri batch
            // ka await neeche exclusive ke saath hoga.
            if (batch.last < parallel.size - 1) jobs.forEach { it.await() }
        }
        results += exclusiveJob.await()
        parJobs.forEach { results += it.await() }
        // Supervisor/Watchdog: sab ko ping, atke ko route-change.
        val pingLines = results.map { "${it.role.label}:${it.status}" }
        onProgress("Supervisor ping — " + pingLines.joinToString(", "))
        val stuck = results.filter {
            (it.status == Status.FAILED || it.status == Status.FAILED_IDLE ||
                it.status == Status.FAILED_TIMEOUT) && !it.dispatched
        }
        var routeNotes = emptyList<String>()
        for (st in stuck) {
            val orig = workers.first { it.id == st.briefId }
            val fallbackRole = if (orig.role == Role.RESEARCH) Role.PLANNER else Role.RESEARCH
            onProgress("Supervisor route-change: ${orig.role.label} atka, ${fallbackRole.label} se karwa raha hai.")
            val rerouted = ekWorker(
                orig.copy(role = fallbackRole, callBudget = fallbackRole.maxCalls,
                    goal = orig.goal + " (route-change: dusre tareeke se pura karo)"),
                statusBhejo = false)
            routeNotes = routeNotes + "${orig.role.label}->${fallbackRole.label}:${rerouted.status}"
            if (rerouted.status == Status.DONE) {
                val idx = results.indexOfFirst { it.briefId == st.briefId }
                if (idx >= 0) results[idx] = rerouted.copy(
                    briefId = st.briefId, role = orig.role, goal = orig.goal)
            }
        }
        // Ledger: har result Keeper board par (agle kaam ka context).
        results.forEach { r ->
            keeper.put(Fact("result-${r.role.name.lowercase()}", "${r.status}: ${r.summary.take(200)}",
                FactScope.SECTION, workers.firstOrNull()?.sectionId ?: "default", "team-ledger"))
        }
        val supervisorResult = Result(
            "sa-supervisor", Role.SUPERVISOR, plan.parentGoal,
            if (stuck.isEmpty() || routeNotes.any { it.endsWith("DONE") }) Status.DONE else Status.PARTIAL,
            "Supervisor nazar: ping " + pingLines.joinToString(", ") +
                if (routeNotes.isEmpty()) ". Koi atka nahi." else ". Route-change: " + routeNotes.joinToString(", "),
            listOf(Evidence("ping", "supervisor", pingLines.joinToString(","))),
            1, 0, results.size, System.currentTimeMillis())
        if (checker != null) {
            val weak = results.filter { (it.status == Status.PARTIAL || it.status == Status.FAILED) && !it.dispatched }
            val checkBrief = checker.copy(
                inputs = results.joinToString("\n") {
                    "${it.role.label}: ${it.status} — ${it.summary.take(160)} saboot=${it.evidence.size}"
                }
            )
            var checkResult = ekWorker(checkBrief, statusBhejo = false)
            if (weak.isNotEmpty() && checkResult.status != Status.DONE) {
                // Ek fix round: kamzor worker dusre tareeke se phir.
                onProgress("Checker ne kamzori pakdi — ek fix round chal raha hai.")
                for (w in weak) {
                    val b = workers.first { it.id == w.briefId }
                    val fixed = ekWorker(b, statusBhejo = false)
                    val idx = results.indexOfFirst { it.briefId == w.briefId }
                    if (idx >= 0 && fixed.status == Status.DONE) results[idx] = fixed
                }
                checkResult = ekWorker(checkBrief.copy(
                    inputs = results.joinToString("\n") {
                        "${it.role.label}: ${it.status} — ${it.summary.take(160)} saboot=${it.evidence.size}"
                    }
                ), statusBhejo = false)
            }
            results += checkResult
        }
        // Plan order me wapas do, Supervisor report aakhir me.
        plan.briefs.mapNotNull { b -> results.firstOrNull { it.briefId == b.id } } + supervisorResult
    }

    /** Parent merge: ek hi final jawab, process filler nahi. */
    fun mergeFinal(parentGoal: String, results: List<Result>): String {
        if (results.isEmpty()) return "Bhai, team bani hi nahi — kaam shuru nahi hua."
        val workers = results.filter { it.role != Role.CHECKER && it.role != Role.SUPERVISOR && it.role != Role.CONTEXT_KEEPER }
        val done = workers.filter { it.status == Status.DONE }
        val blocked = workers.filter {
            it.status == Status.BLOCKED_NEEDS_USER || it.status == Status.BLOCKED_SAFETY
        }
        val sb = StringBuilder()
        when {
            done.size == workers.size && workers.isNotEmpty() ->
                sb.append("Ho gaya bhai. ")
            done.isNotEmpty() ->
                sb.append("Bhai, ${done.size}/${workers.size} hissa ho gaya. ")
            else -> sb.append("Bhai, ye kaam pura nahi ho paya. ")
        }
        workers.forEach { r ->
            sb.append("${r.role.label}: ${r.summary.take(220)} ")
        }
        blocked.forEach { r ->
            sb.append("Tumse chahiye: ${r.summary.take(160)} ")
        }
        val checker = results.firstOrNull { it.role == Role.CHECKER }
        if (checker != null && checker.status != Status.DONE) {
            sb.append("Checker ki jaanch me kamzori bachi hai, isliye pura done nahi bol raha.")
        }
        return sb.toString().trim()
    }

    // ---------- Store (phone par hi, max 20 run) ----------
    private const val PREFS = "subagent_system"
    private const val KEY_RUNS = "runs_json"

    fun encodeRuns(runs: List<Pair<String, List<Result>>>): String {
        val arr = JSONArray()
        runs.take(20).forEach { (goal, results) ->
            val o = JSONObject(); o.put("goal", goal)
            val rs = JSONArray()
            results.forEach { r ->
                val ro = JSONObject()
                ro.put("id", r.briefId); ro.put("role", r.role.name)
                ro.put("goal", r.goal); ro.put("status", r.status.name)
                ro.put("summary", r.summary); ro.put("attempts", r.attempts)
                val ev = JSONArray()
                r.evidence.forEach { e ->
                    val eo = JSONObject(); eo.put("kind", e.kind)
                    eo.put("ref", e.ref); eo.put("detail", e.detail); ev.put(eo)
                }
                ro.put("evidence", ev); rs.put(ro)
            }
            o.put("results", rs); arr.put(o)
        }
        return arr.toString()
    }

    fun decodeRuns(raw: String): List<Pair<String, List<Result>>> = runCatching {
        val arr = JSONArray(raw); val out = ArrayList<Pair<String, List<Result>>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val rs = o.optJSONArray("results") ?: JSONArray()
            val results = ArrayList<Result>()
            for (j in 0 until rs.length()) {
                val ro = rs.optJSONObject(j) ?: continue
                val ev = ArrayList<Evidence>()
                val ea = ro.optJSONArray("evidence") ?: JSONArray()
                for (k in 0 until ea.length()) {
                    val eo = ea.optJSONObject(k) ?: continue
                    ev += Evidence(eo.optString("kind"), eo.optString("ref"), eo.optString("detail"))
                }
                results += Result(
                    ro.optString("id"),
                    runCatching { Role.valueOf(ro.optString("role")) }.getOrDefault(Role.RESEARCH),
                    ro.optString("goal"),
                    runCatching { Status.valueOf(ro.optString("status")) }.getOrDefault(Status.FAILED),
                    ro.optString("summary"), ev, ro.optInt("attempts", 1),
                    ro.optInt("attempts", 1), 0, 0L
                )
            }
            out += o.optString("goal") to results
        }
        out
    }.getOrDefault(emptyList())

    fun saveRun(context: Context, goal: String, results: List<Result>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = decodeRuns(prefs.getString(KEY_RUNS, "[]") ?: "[]")
        val all = (listOf(goal to results) + old).take(20)
        prefs.edit().putString(KEY_RUNS, encodeRuns(all)).apply()
    }

    fun loadRuns(context: Context): List<Pair<String, List<Result>>> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return decodeRuns(prefs.getString(KEY_RUNS, "[]") ?: "[]")
    }
}
