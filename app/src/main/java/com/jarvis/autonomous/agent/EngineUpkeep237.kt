package com.jarvis.autonomous.agent

import android.content.Context
import com.jarvis.autonomous.cafe.CafeCaseStore
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.BrowserTaskStore
import com.jarvis.autonomous.data.ChatArchivePolicy
import com.jarvis.autonomous.data.FilePower
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.MemoryMap
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.data.SkillRunStore
import com.jarvis.autonomous.data.TaskJournalStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 2.3.7 L4 — engine kaatna pehla tukda: upkeep runner +
 * BLOCKED run report + gate record, JarvisAgentEngine se bahar.
 * Engine sirf hook lagata hai (report me exact line); asal kaam
 * yahi chalta hai. Network KABHI nahi (idle fetch 0), naya
 * periodic job nahi — trigger kaam-khatm / app-khulna hai
 * (UpkeepPolicy236 din me ek baar). Delete yahan nahi hota:
 * trash sirf plan ginati hai, asal delete backstop ka purana
 * rasta hai; baki prune wahi hain jo store save par pehle se
 * karte the (7-din terminal kagaz), personal yaad kabhi nahi.
 */
object EngineUpkeep237 {

    /** M5: upkeep + gate record ek hi lock — do caller ek
     * saath due dekh kar do baar nahi chalayenge, SEC_UPKEEP
     * section overwrite race me gateRecords nahi udenge. */
    private val lock = Any()

    data class Report(
        val atMs: Long,
        val counts: Map<String, Int>,
        val failedTasks: List<String>,
        val line: String,
    )

    private fun upkeepSection(): JSONObject =
        (JarvisStore.getSection(JarvisStore.SEC_UPKEEP_236) as? JSONObject)
            ?: JSONObject()

    fun lastUpkeepMs(): Long = upkeepSection().optLong("lastMs", 0L)

    /** Aakhri upkeep report line (UI/engine hook ke liye). */
    fun lastReportLine(): String? =
        upkeepSection().optString("report", "").takeIf { it.isNotBlank() }

    /**
     * Asal runner: due ho tabhi chale, har task asal store par,
     * report SEC_UPKEEP_236 me likhe (gateRecords bache rahein).
     * Due na ho to null — koi filler line nahi.
     */
    fun runIfDue(
        context: Context,
        kaamKhatmHua: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Report? = synchronized(lock) {
        val tasks = UpkeepPolicy236.plan(nowMs, lastUpkeepMs(), kaamKhatmHua)
        if (tasks.isEmpty()) return@synchronized null
        val counts = linkedMapOf<String, Int>()
        val failed = mutableListOf<String>()
        for (task in tasks) {
            val n = runCatching { runTask(context, task, nowMs) }
                .getOrElse { failed += task; 0 }
            counts[task] = n
        }
        var line = UpkeepPolicy236.reportLine(counts)
        if (failed.isNotEmpty()) {
            line += " Kuch safai nahi ho payi: ${failed.joinToString(", ")}."
        }
        val section = upkeepSection()
        section.put("lastMs", nowMs)
        section.put("report", line)
        section.put("counts", JSONObject(counts as Map<*, *>))
        JarvisStore.setSection(JarvisStore.SEC_UPKEEP_236, section)
        MusePattern235.StatusBus.publish("upkeep", line, atMs = nowMs)
        Report(nowMs, counts, failed, line)
    }

    private fun runTask(context: Context, task: String, nowMs: Long): Int =
        when (task) {
            "task_journal_prune" -> {
                val before = TaskJournalStore.load()
                val kept = TaskJournal.prune(before, nowMs)
                if (kept.size != before.size) TaskJournalStore.save(kept)
                before.size - kept.size
            }
            "skill_runs_prune" -> {
                val before = SkillRunStore.load()
                val kept = SkillRunRecord.prune(before, nowMs)
                if (kept.size != before.size) SkillRunStore.save(kept)
                before.size - kept.size
            }
            "trash_plan" -> {
                // Sirf plan ginati — asal delete backstop worker ka
                // purana 24h rasta hai, yahan delete kabhi nahi.
                val files = File(FilePower.TRASH_DIR).listFiles()
                    ?.filter { it.isFile }
                    ?.mapNotNull { f ->
                        FilePower.parseTrashFileName(f.name)?.let { at ->
                            FilePower.TrashFile(f.name, f.length(), at)
                        }
                    } ?: emptyList()
                FilePower.planTrashCleanup(files, nowMs).size
            }
            "browser_stale" -> {
                val before = BrowserTaskStore.decode(
                    JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS))
                val kept = before.filterNot { r ->
                    // Chal raha/atka kaam kabhi nahi — sirf terminal
                    // purana kagaz (7 din), resume sach bacha rahe.
                    r.status in setOf("DONE", "FAILED", "CANCELLED") &&
                        r.updatedAtMs > 0 &&
                        nowMs - r.updatedAtMs > 7L * 24 * 60 * 60 * 1000
                }
                if (kept.size != before.size) {
                    JarvisStore.setSection(
                        JarvisStore.SEC_BROWSER_TASKS,
                        BrowserTaskStore.encode(kept))
                }
                before.size - kept.size
            }
            "cafe_ttl" -> CafeCaseStore.purgeExpiredIdentifiers(context, nowMs)
            "memory_index_rebuild" ->
                (if (MemoryIndex(context).rebuildIfNeeded()) 1 else 0) +
                    MemoryMap.compactFacts()
            "archive_cap" -> {
                val arr = JarvisStore.getSection(
                    JarvisStore.SEC_CHAT_ARCHIVE) as? JSONArray
                    ?: return 0
                val trimmed = ChatArchivePolicy.trim(arr)
                if (trimmed.length() != arr.length()) {
                    JarvisStore.setSection(
                        JarvisStore.SEC_CHAT_ARCHIVE, trimmed)
                }
                arr.length() - trimmed.length()
            }
            else -> 0
        }

    // ---- ApprovalCard / gate record (text kabhi nahi, sirf hash) ----

    data class GateRecord(
        val atMs: Long,
        val kind: String,
        val tool: String,
        val actionHash: String,
        val via: String,
        val approved: Boolean,
    ) {
        fun encode(): String = listOf(
            atMs.toString(), kind, tool, actionHash.take(16), via,
            if (approved) "haan" else "na",
        ).joinToString("|")

        companion object {
            fun decode(raw: String): GateRecord? {
                val p = raw.split("|")
                if (p.size < 6) return null
                return GateRecord(
                    atMs = p[0].toLongOrNull() ?: return null,
                    kind = p[1], tool = p[2], actionHash = p[3],
                    via = p[4], approved = p[5] == "haan",
                )
            }
        }
    }

    /** Gate faisla record karo — title/kisko/raqam kabhi store
     * nahi, sirf kind/tool/hash/via/nateeja. Cap 50. */
    fun recordGateDecision(
        kind: String, tool: String, actionHash: String,
        via: String, approved: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = synchronized(lock) { runCatching {
        val section = upkeepSection()
        val arr = section.optJSONArray("gateRecords") ?: JSONArray()
        val kept = (0 until arr.length())
            .map { arr.optString(it) }.filter { it.isNotBlank() }
            .takeLast(49) +
            GateRecord(nowMs, kind, tool, actionHash, via, approved).encode()
        section.put("gateRecords", JSONArray(kept))
        JarvisStore.setSection(JarvisStore.SEC_UPKEEP_236, section)
    }.getOrDefault(false) }

    fun gateRecords(): List<GateRecord> {
        val arr = upkeepSection().optJSONArray("gateRecords")
            ?: return emptyList()
        return (0 until arr.length())
            .mapNotNull { GateRecord.decode(arr.optString(it)) }
    }
}

/**
 * 2.3.7 L4 — BLOCKED_USER_ACTION producer + run report.
 * Kaam user ke haath par atke (captcha/login/OTP/paise/approval)
 * to run-history me BLOCKED terminal likho, OK/FAILED ka jhooth
 * nahi. Detail AutomationStore sanitize karta hai (phone/email/
 * link/token mask) — password/OTP yahan kabhi aata hi nahi.
 */
object BlockedRun237 {

    // "pin" alag shabd se (shopping me nahi), "aapko" hata
    // (bahut chauda tha — galat BLOCKED record banta tha).
    private val USER_ACTION_WORDS = listOf(
        "captcha", "login", "log in", "otp", "password",
        "biometric", "approval", "approve", "permission",
        "paise", "payment", "pay karo", "khud karo",
        "user action", "hand_to_user", "session_expired",
        "session khatm", "sign in", "signin",
    )
    private val NOT_BLOCKED_WORDS = listOf(
        "mana kiya", "decline", "stop", "band karo", "cancel",
    )

    /** Pure: wajah user-ke-haath wali hai kya. Mana/STOP blocked
     * nahi hai (wo CANCELLED hai). */
    fun isUserAction(reason: String): Boolean {
        val r = reason.lowercase()
        if (NOT_BLOCKED_WORDS.any { it in r }) return false
        if (Regex("\\bpin\\b").containsMatchIn(r)) return true
        return USER_ACTION_WORDS.any { it in r }
    }

    /** Pure core: RUNNING record wahi BLOCKED terminal bane
     * (applyFinishRun streak/auto-pause hisaab same rakhta hai;
     * BLOCKED par streak nahi badhta — user ki galti nahi).
     * Race sach: engine async command ke turant baad OK likh deta
     * hai, plan park baad me hota hai — usi startedAt ka OK record
     * BLOCKED se badlo (runCount/streak same, dohra record nahi). */
    fun applyBlocked(
        existing: List<AutomationStore.Automation>,
        automationId: String,
        startedAtMs: Long,
        reason: String,
        nowMs: Long,
    ): List<AutomationStore.Automation> {
        val run = AutomationStore.AutomationRun(
            startedAtMs = startedAtMs,
            finishedAtMs = nowMs,
            outcome = AutomationStore.RunOutcome.BLOCKED_USER_ACTION,
            detail = AutomationStore.sanitizeRunDetail(reason.take(200)),
        )
        val auto = existing.firstOrNull { it.id == automationId }
            ?: return existing
        val okIdx = auto.runs.indexOfLast {
            it.outcome == AutomationStore.RunOutcome.OK &&
                it.startedAtMs == startedAtMs
        }
        val hasRunning = auto.runs.any {
            it.outcome == AutomationStore.RunOutcome.RUNNING &&
                it.startedAtMs == startedAtMs
        }
        if (!hasRunning && okIdx >= 0) {
            // CI 50603500917 root: premature OK ne failureStreak
            // 0 kar diya tha; BLOCKED safalta nahi hai, isliye
            // streak is record se pehle ke trailing FAILED
            // history se dobara ginno (OK-reset wapas). History
            // cap se bahar ka purana streak wapas nahi aa sakta
            // — seema naam se, jhootha number nahi banega.
            var streak = 0
            for (i in okIdx - 1 downTo 0) {
                when (auto.runs[i].outcome) {
                    AutomationStore.RunOutcome.FAILED -> streak++
                    AutomationStore.RunOutcome.OK -> break
                    // BLOCKED/RUNNING streak nahi badalte
                    // (applyFinishRun hisaab same).
                    else -> Unit
                }
            }
            return existing.map {
                if (it.id != automationId) it else it.copy(
                    runs = it.runs.toMutableList()
                        .also { runs -> runs[okIdx] = run },
                    lastError = run.detail,
                    failureStreak = streak,
                )
            }
        }
        return AutomationStore.applyFinishRun(existing, automationId, run)
    }

    /** Asal caller ke liye: BLOCKED terminal likho, report line
     * wapas do (history + resume sach). Automation na mile to null. */
    fun recordBlocked(
        context: Context,
        automationId: String,
        startedAtMs: Long,
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        val updated = applyBlocked(
            AutomationStore.list(context), automationId,
            startedAtMs, reason, nowMs)
        val auto = updated.firstOrNull { it.id == automationId }
            ?: return null
        AutomationStore.update(context, auto)
        MusePattern235.StatusBus.publish(
            "run", "BLOCKED: ${AutomationStore.historyLine(auto)}",
            agliChaal = AutomationStore.resumeLine(
                AutomationStore.RunOutcome.BLOCKED_USER_ACTION),
            atMs = nowMs)
        return AutomationStore.historyLine(auto)
    }

    /**
     * Executor park se producer: plan goal kisi automation ke
     * command se EXACT mile aur uska RUNNING run khula ho tabhi
     * BLOCKED likho — andaza kabhi nahi, do baar kabhi nahi.
     */
    fun recordBlockedForGoal(
        context: Context,
        goal: String,
        reason: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String? {
        if (!isUserAction(reason)) return null
        val auto = AutomationStore.list(context)
            .firstOrNull { it.command.trim() == goal.trim() }
            ?: return null
        // RUNNING khula ho, ya engine ka turant-likha OK (async
        // race) — dono me wahi run BLOCKED terminal bane. Pehle se
        // BLOCKED ho to do baar nahi.
        val last = auto.runs.lastOrNull() ?: return null
        if (last.outcome != AutomationStore.RunOutcome.RUNNING &&
            last.outcome != AutomationStore.RunOutcome.OK) return null
        return recordBlocked(context, auto.id, last.startedAtMs, reason, nowMs)
    }

    /** M2 pure guard: plan wahi command ka + is run ke baad
     * bana ho tabhi uska BLOCKED is run ka hai. Purana plan
     * (goal alag / samay pehle) kabhi nahi. */
    fun planIsRunKaHai(
        planGoal: String, planCreatedAtMs: Long,
        command: String, runStartedAtMs: Long,
    ): Boolean = command.isNotBlank() &&
        planGoal.trim() == command.trim() &&
        planCreatedAtMs >= runStartedAtMs

    /** Persisted plan me BLOCKED/AWAITING_USER step ki wajah,
     * warna null — sirf jab plan is command/run ka ho (M2).
     * Command/samay na mile to BLOCKED daava nahi (purana
     * plan galat history nahi banayega; asal park par
     * parkBlocked producer BLOCKED likhta hai). */
    fun planBlockedReason(
        context: Context,
        command: String = "",
        runStartedAtMs: Long = Long.MAX_VALUE,
    ): String? {
        val plan = runCatching { AgentPlanStore.load(context) }
            .getOrNull() ?: return null
        if (!planIsRunKaHai(plan.goal, plan.createdAtMs,
                command, runStartedAtMs)) return null
        val step = plan.steps.firstOrNull {
            it.state == PlanState.BLOCKED ||
                it.state == PlanState.AWAITING_USER
        } ?: return null
        return step.evidence.removePrefix("Blocked:").trim()
            .ifBlank { step.title }
    }

    /** Engine hook ek line: command ke baad outcome sach —
     * STOP=CANCELLED, is run ka plan atka=BLOCKED, warna OK
     * (async plan baad me park ho to producer OK ko BLOCKED
     * se badal deta hai — recordBlockedForGoal). */
    fun outcomeAfterCommand(
        context: Context,
        stopped: Boolean,
        command: String = "",
        runStartedAtMs: Long = Long.MAX_VALUE,
    ): AutomationStore.RunOutcome = when {
        stopped -> AutomationStore.RunOutcome.CANCELLED
        planBlockedReason(context, command, runStartedAtMs) != null ->
            AutomationStore.RunOutcome.BLOCKED_USER_ACTION
        else -> AutomationStore.RunOutcome.OK
    }
}

/**
 * 2.3.7 L4 — tool schema asal call-site (executor validation).
 * ArgSpec required arg detail me `key=` se mile tabhi plan chale;
 * prompt-format key registry se alag ho to wahi key jo handler
 * padhta hai (FILE_COPY path/dst, registry src/dst drift partial
 * naam se — ToolRegistry is lane ki file nahi).
 */
object ToolSchema237 {

    private val PROMPT_KEYS: Map<String, List<String>> = mapOf(
        "FILE_LIST" to listOf("path"),
        "FILE_READ" to listOf("path"),
        "FILE_WRITE" to listOf("path", "content"),
        "FILE_COPY" to listOf("path", "dst"),
        "FILE_MOVE" to listOf("path", "dst"),
        "FILE_DELETE" to listOf("path"),
        "FILE_SEARCH" to listOf("path", "query"),
        "FILE_INSTALL_APK" to listOf("path"),
        "HAND_TO_USER" to listOf("handReason"),
    )

    fun handles(kind: String): Boolean = kind in PROMPT_KEYS

    /** Missing required arg ka naam, warna null. HAND_TO_USER ka
     * reason bina key ke bhi chalega (detail hi wajah hai). */
    fun missingRequired(kind: String, detail: String): String? {
        val keys = PROMPT_KEYS[kind] ?: return null
        if (kind == "HAND_TO_USER") {
            return if (detail.isBlank()) "handReason" else null
        }
        // Schema sach: registry ArgSpec required ginati se kam
        // prompt-key kabhi nahi (drift dikhe to validation sakht).
        val specRequired = ToolRegistry.resolve(kind)
            ?.effectiveArgSpecs()?.count { it.required } ?: keys.size
        val checkKeys = if (specRequired <= keys.size) keys
            else keys + List(specRequired - keys.size) { "arg${it + 1}" }
        return checkKeys.firstOrNull { key ->
            !Regex("(?i)(?:^|[;\\s])$key=\\S").containsMatchIn(detail)
        }
    }

    /** Deferred detail line ek tool ki (gate diagnostic ke liye). */
    fun detailLine(kind: String): String =
        ToolRegistry.all().firstOrNull { it.name == kind }?.let {
            ToolSelectPolicy.describeDetail(it)
        } ?: "$kind: registry me nahi"
}
