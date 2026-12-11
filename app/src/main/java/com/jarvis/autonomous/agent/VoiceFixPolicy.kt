package com.jarvis.autonomous.agent

/**
 * 1.75.0 (VOICE_FIX) — pure policies behind the voice/intent/
 * long-horizon fix. Zero Android imports: every rule here is
 * unit-tested on a plain JVM (VoiceFixPolicyTest).
 *
 * Doctrine (user, 2026-12-11): relentless completion — Jarvis
 * reaches the FINAL result by whatever route, learns whatever
 * is needed, and escalates ONLY at safety gates (money/PIN,
 * OTP, captcha human-assist, delete/send confirm) or when
 * genuinely impossible with evidence of all routes tried.
 * Speaking: no start-ack filler, speak result/question/
 * blocker/confirmation, thinking shown not spoken, skills
 * silent.
 */

/** Terminal-turn never-silent guarantee (S1). */
object NeverSilentPolicy {
    /**
     * The spoken fallback when a terminal reply was entirely
     * filler-shaped and the filter blanked it. A question must
     * be HEARD (the turn parks waiting for its answer), so a
     * question sentence survives verbatim; anything else gets
     * a short confirmation — never a start-ack, never silence.
     */
    fun terminalFallback(sanitized: String): String {
        val text = sanitized.trim()
        if (text.contains('?')) {
            val question = text.split(Regex("(?<=[.!?])\\s+"))
                .lastOrNull { it.contains('?') }?.trim().orEmpty()
            if (question.isNotBlank()) return question
        }
        return "Baat samajh gaya bhai."
    }
}

/** Intent consumption + deterministic intent inference (I1/I5). */
object IntentRoutePolicy {
    enum class Route { TALK, EXECUTE, CLARIFY }

    data class Guess(val intent: String, val route: Route?, val confidence: Double)

    private val WORK_INTENTS = setOf(
        "web_lookup", "website_task", "phone_action", "message",
        "booking", "shopping", "form", "certificate", "lookup",
        "track", "download", "call", "reminder", "alarm", "task",
        "work", "execute", "search", "browser_task", "app_action"
    )
    private val CHAT_INTENTS = setOf(
        "chat", "question", "casual", "greeting", "opinion", "joke"
    )

    /** Samajhdar intent label -> route override, both ways. */
    fun routeForIntentLabel(label: String): Route? = when (label.trim().lowercase()) {
        in WORK_INTENTS -> Route.EXECUTE
        in CHAT_INTENTS -> Route.TALK
        else -> null
    }

    // Work without a listed verb: lookup/status/price shapes and
    // short imperatives the keyword router missed ("train ka
    // status?", "ye wala kaam nipta do").
    private val WORK_PATTERNS = listOf(
        Regex("""\b(status|price|rate|bhaav|daam|ticket|pnr|train|flight|bus)\b.*\?"""),
        Regex("""\b(kab|kahan|kitne|kitna)\b.*\b(aayegi|aayega|pahunchegi|milega|hai)\b"""),
        Regex("""\b(nipta|nibta|dekh lo|dekhlo|check kar|pata kar|bata do|batado|le aao|la do|lado|dila do|karwa do|ho jaye|karna hai|chahiye)\b"""),
        Regex("""\b(book|order|recharge|bill|payment status|balance)\b""")
    )
    // Chat WITH a verb: future/hypothetical/capability talk
    // ("kal kya karoge?", "tum kya kar sakte ho").
    private val CHAT_PATTERNS = listOf(
        Regex("""\b(kya karoge|kya kar sakte|kar sakte ho|kar paoge|tum kaun|tumhara naam|kaise ho|kya haal|bore ho|neend aa|mann nahi)\b"""),
        Regex("""\b(kal|parso|baad me)\b.*\b(kya|kaise)\b.*\?""")
    )
    private val AMBIGUOUS_SHORT = setOf(
        "ye wala", "woh wala", "uska kya", "us ka kya", "yeh", "woh", "wahi wala"
    )

    /**
     * Deterministic intent guess for one turn. Route null =
     * no override (keyword router decides). Low confidence on
     * a bare ambiguous fragment = CLARIFY (one spoken question
     * instead of a silent misroute).
     */
    fun infer(text: String): Guess {
        val lower = text.lowercase().trim()
        if (lower in AMBIGUOUS_SHORT) return Guess("ambiguous", Route.CLARIFY, 0.3)
        if (CHAT_PATTERNS.any { it.containsMatchIn(lower) }) {
            return Guess("chat", Route.TALK, 0.85)
        }
        if (WORK_PATTERNS.any { it.containsMatchIn(lower) }) {
            return Guess("web_lookup", Route.EXECUTE, 0.8)
        }
        return Guess("", null, 0.5)
    }

    fun clarifyingQuestion(text: String): String =
        "Bhai, '${text.trim().take(40)}' se kya matlab — thoda khul ke bolo, main turant karta hoon?"
}

/** Alternative-route ladder (L1/L4/L7) + safety-gate guard (T10). */
object ObstacleLadder {
    val ROUTES = listOf(
        "retry-with-change", "different-tool-or-skill", "browser",
        "search-or-ask-ai", "learn-pattern", "replan-with-evidence"
    )

    private val SAFETY_MARKERS = listOf(
        "payment", "pay karo", "pin", "otp", "captcha",
        "delete confirm", "permanent delete", "send confirm",
        "upi pin", "password enter"
    )

    /** True when the obstacle is a safety gate — the ladder
     *  must NEVER route around it; park and ask the user. */
    fun isSafetyGate(text: String): Boolean {
        val lower = text.lowercase()
        return SAFETY_MARKERS.any { lower.contains(it) }
    }

    /** Next untried route, or null when the ladder is exhausted. */
    fun nextRoute(tried: List<String>): String? =
        ROUTES.firstOrNull { it !in tried }

    /**
     * The instruction injected on a retry so the re-run is
     * NEVER identical: it names the failure evidence and the
     * route to take instead.
     */
    fun alternativeInstruction(attempt: Int, route: String, failureReason: String): String =
        "[ALTERNATIVE ROUTE attempt $attempt via $route: previous attempt failed: " +
            "${failureReason.take(200)}. Do NOT repeat the same method/selector/query. " +
            "Change the approach: different tool/skill, browser, search, or replan " +
            "with this evidence. Safety gates (money/PIN, OTP, captcha, delete/send " +
            "confirm) still park and ask — never route around them.]"

    /** Terminal evidence line: every route tried, named. */
    fun evidenceLine(goal: String, tried: List<String>, lastReason: String): String =
        "'${goal.take(80)}' poora nahi ho paya. Try kiye routes: " +
            (if (tried.isEmpty()) "koi nahi" else tried.joinToString(", ")) +
            ". Aakhri wajah: ${lastReason.take(200)}"
}

/** Context window: last 20 + extractive summary of older (I3). */
object ContextWindowPolicy {
    const val MAX_RECENT = 20

    fun window(lines: List<String>, maxRecent: Int = MAX_RECENT): List<String> {
        if (lines.size <= maxRecent) return lines
        val older = lines.dropLast(maxRecent)
        val recent = lines.takeLast(maxRecent)
        return listOf(summaryOf(older)) + recent
    }

    fun summaryOf(older: List<String>): String {
        val tail = older.takeLast(12).joinToString(" | ") { it.take(60) }
        return "Pehli baat-cheet ka saar (${older.size} purane message): $tail".take(700)
    }
}

/** Memory subsetting for the decision prompt (I2). */
object MemorySubsetPolicy {
    /**
     * Top-k memories by keyword overlap with the goal, capped
     * by chars. No overlap = the most recent few (standing
     * facts still ride), never the whole dump.
     */
    fun select(memories: List<String>, goal: String, capChars: Int = 2000): List<String> {
        if (memories.isEmpty()) return emptyList()
        val goalWords = goal.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }.toSet()
        val scored = memories.map { mem ->
            val words = mem.lowercase().split(Regex("[^a-z0-9]+")).toSet()
            mem to goalWords.count { it in words }
        }
        val ranked = if (scored.any { it.second > 0 }) {
            scored.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        } else {
            memories.takeLast(5)
        }
        val out = mutableListOf<String>()
        var used = 0
        for (mem in ranked) {
            if (used + mem.length > capChars && out.isNotEmpty()) break
            out += mem
            used += mem.length + 2
        }
        return out
    }
}

/** Transcript-gate decisions (V6). */
object TranscriptGatePolicy {
    /**
     * Locale after an empty recognizer session: hi-IN stays
     * primary — one empty session (routine silence) must NOT
     * flip Hinglish recognition to en-IN. Only 3 consecutive
     * empties earn ONE en-IN try; an empty en-IN session goes
     * straight back to hi-IN.
     */
    fun localeAfterEmpty(current: String, consecutiveEmpty: Int): String = when {
        current == "en-IN" -> "hi-IN"
        consecutiveEmpty >= 3 -> "en-IN"
        else -> "hi-IN"
    }

    /** A held tail-final feeds after short silence when it is
     *  non-echo (checked by caller) and nothing is speaking. */
    fun shouldFeedHeldTailFinal(isSpeaking: Boolean, ttsSuspended: Boolean): Boolean =
        !isSpeaking && !ttsSuspended
}

/**
 * SKILL.md text-only importer (R1): parse a vetted skill file
 * into name/description/body. Scripts are BLOCKED — any
 * script fence, shebang, or executable instruction rejects
 * the import. Marketplace bulk import stays rejected.
 */
object SkillMdImporter {
    data class Parsed(val name: String, val description: String, val body: String)
    sealed class Result {
        data class Ok(val skill: Parsed) : Result()
        data class Rejected(val reason: String) : Result()
    }

    private val SCRIPT_MARKERS = listOf(
        "```bash", "```sh", "```shell", "```python", "```javascript",
        "```js", "#!/", "curl ", "wget ", "chmod ", "rm -rf", "eval("
    )

    fun parse(text: String): Result {
        val lower = text.lowercase()
        SCRIPT_MARKERS.firstOrNull { lower.contains(it) }?.let {
            return Result.Rejected("script content blocked: $it")
        }
        var name = ""
        var description = ""
        var body = text.trim()
        if (body.startsWith("---")) {
            val end = body.indexOf("\n---", 3)
            if (end > 0) {
                val front = body.substring(3, end)
                front.lines().forEach { line ->
                    val parts = line.split(":", limit = 2)
                    if (parts.size == 2) {
                        when (parts[0].trim().lowercase()) {
                            "name" -> name = parts[1].trim().trim('"', '\'')
                            "description" -> description = parts[1].trim().trim('"', '\'')
                        }
                    }
                }
                body = body.substring(end + 4).trim()
            }
        }
        if (name.isBlank()) {
            name = body.lines().firstOrNull { it.startsWith("# ") }
                ?.removePrefix("# ")?.trim().orEmpty()
        }
        if (name.isBlank() || body.isBlank()) {
            return Result.Rejected("name/body missing")
        }
        return Result.Ok(
            Parsed(name.take(80), description.take(300), body.take(4000))
        )
    }
}

/** Curated superpowers patterns as silent playbooks (R1). */
object PlaybookPolicy {
    private val BRAINSTORM = "PLAYBOOK brainstorm: pehle 2-3 options socho, " +
        "har option ka fayda-nuksan ek line me, phir best chuno aur karo. " +
        "User se tabhi poochho jab choice uski ho."
    private val PLAN = "PLAYBOOK plan: kaam ko chhote steps me todo, har step " +
        "ka result verify karo, obstacle aaye to route badlo — rukna nahi hai."
    private val VERIFY = "PLAYBOOK verify: kaam ho gaya bolne se pehle evidence " +
        "check karo (screen/result dobara padho). Evidence nahi to ho gaya mat bolo."

    /** Playbook text for a goal, or "" — injected silently. */
    fun forGoal(goal: String): String {
        val lower = goal.lowercase()
        val parts = mutableListOf<String>()
        if (listOf("idea", "options", "brainstorm", "kya karun", "suggest").any { lower.contains(it) }) {
            parts += BRAINSTORM
        }
        if (listOf("plan", "steps", "poora kaam", "setup", "banao", "build").any { lower.contains(it) }) {
            parts += PLAN
        }
        if (listOf("check", "verify", "confirm", "sahi hai").any { lower.contains(it) }) {
            parts += VERIFY
        }
        return parts.joinToString("\n")
    }
}
