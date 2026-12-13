package com.jarvis.autonomous.agent

/**
 * 2.0.4-PRO (vc169) — Context Keeper asal me.
 * User 2026-12-13 11:46 IST: "kuch bolo to samajh ke pura kare,
 * zarurat par hi puchhe. Abhi sawaal karta hai, jawab do to
 * puchta hai kis liye/kyun bole — context carry nahi, memory
 * nahi samajhta, long-term bhul jata hai."
 *
 * Har chat section ka sara kuch yaad: kya kar raha hai, kya
 * karega, kya hua, user ka sawaal kya, user ne kyun bola.
 * Pending-question slot: Jarvis ne jo puchha, user ka agla
 * jawab USI ka jawab hai — 'kis liye bole' kabhi nahi.
 * Long-term facts persist + recall. Section isolation pakki.
 * Pure Kotlin, encode/decode restart-proof (Store me string).
 */
object ContextKeeper2040 {

    data class SectionContext(
        val sectionId: String,
        val currentGoal: String = "",
        val why: String = "",
        val pendingQuestion: String = "",
        val pendingForGoal: String = "",
        val lastUserAsk: String = "",
        val lastResult: String = "",
        val nextStep: String = "",
        val facts: List<String> = emptyList(),
        val updatedAtMs: Long = 0L
    )

    /** User ne naya kaam bola: goal+kyun yaad, purana pending saaf. */
    fun onNewGoal(
        ctx: SectionContext, goal: String, why: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): SectionContext = ctx.copy(
        currentGoal = goal.trim(),
        why = why.trim().ifBlank { ctx.why },
        pendingQuestion = "", pendingForGoal = "",
        lastUserAsk = goal.trim(), updatedAtMs = nowMs
    )

    /** Jarvis ne sawaal puchha: pending slot me bandho. */
    fun onJarvisQuestion(
        ctx: SectionContext, question: String,
        nowMs: Long = System.currentTimeMillis()
    ): SectionContext = ctx.copy(
        pendingQuestion = question.trim(),
        pendingForGoal = ctx.currentGoal.ifBlank { ctx.lastUserAsk },
        nextStep = "user ke jawab ka intezaar: ${question.trim()}",
        updatedAtMs = nowMs
    )

    fun onResult(
        ctx: SectionContext, result: String,
        nowMs: Long = System.currentTimeMillis()
    ): SectionContext = ctx.copy(
        lastResult = result.trim().take(300),
        pendingQuestion = "", pendingForGoal = "",
        nextStep = "", updatedAtMs = nowMs
    )

    /**
     * Kya ye turn pending sawaal ka jawab hai? Default HAAN —
     * sirf saaf naya-topic marker ('ab dusra kaam', 'ye chhod
     * do, ...') par naya kaam. 'Kis liye bole' wala haal namumkin.
     */
    fun isAnswerToPending(ctx: SectionContext, text: String): Boolean {
        if (ctx.pendingQuestion.isBlank()) return false
        val n = Samajh2040.norm(text)
        if (n.isBlank()) return false
        val newTopic = listOf(
            "ab dusra kaam", "dusra kaam karo", "ye chhod do",
            "ye chhoddo", "naya kaam", "topic badlo", "wo rehne do"
        )
        if (newTopic.any { n.contains(it) }) return false
        // Status/date/time/screen/call-cut apna route hai,
        // pending ka jawab nahi (user beech me haal puchh sakta hai).
        if (Samajh2040.classify(text) in setOf(
                Samajh2040.Kind.STATUS, Samajh2040.Kind.DATE,
                Samajh2040.Kind.TIME, Samajh2040.Kind.DAY,
                Samajh2040.Kind.SCREEN, Samajh2040.Kind.CALL_CUT)
        ) return false
        return true
    }

    data class Resolution(
        val actionText: String,
        val context: SectionContext
    )

    /**
     * Jawab ko chal rahe kaam se jodo: action text = asal goal +
     * user ka jawab + 'bina dobara puche pura karo'. Comedy/video
     * jaisi aam baat canonical banti hai taaki deterministic
     * route seedha chale (puchhna dobara nahi).
     */
    fun resolveAnswer(
        ctx: SectionContext, answer: String,
        nowMs: Long = System.currentTimeMillis()
    ): Resolution {
        val goal = ctx.pendingForGoal.ifBlank { ctx.currentGoal }
            .ifBlank { ctx.lastUserAsk }
        val a = answer.trim()
        val g = Samajh2040.norm(goal)
        val action = when {
            // 'koi bhi comedy video' / 'hn kro' -> seedha video
            (g.contains("comedy") || g.contains("video")) &&
                (Samajh2040.isFullAuthorization(a) ||
                    Samajh2040.norm(a).contains("video") ||
                    Samajh2040.norm(a) in setOf("hn", "haan", "ha", "ok"))
                -> "youtube par comedy video chalao"
            g.contains("instagram") && Samajh2040.isFullAuthorization(a) ->
                "Instagram kholo post karo confirm hai"
            goal.isBlank() -> a
            else -> "$goal — user ka jawab: $a. " +
                "Ye jawab upar wale sawaal ka hai, kis liye/kyun " +
                "kabhi mat puchho; khud chun kar bina dobara puche pura karo."
        }
        return Resolution(
            action,
            ctx.copy(
                pendingQuestion = "", pendingForGoal = "",
                lastUserAsk = a, nextStep = action,
                updatedAtMs = nowMs
            )
        )
    }

    // ---- Long-term facts ----
    private val FACT_PATTERNS = listOf(
        Regex("(?i)yaad rakho[: ]+(.+)"),
        Regex("(?i)mera naam (.+) hai"),
        Regex("(?i)mujhe (.+) pasand hai"),
        Regex("(?i)meri (.+) hai"),
        Regex("(?i)main (.+) me rehta"),
        Regex("(?i)main (.+) mein rehta")
    )

    /** 'yaad rakho / mera naam / mujhe pasand' -> long-term fact. */
    fun extractFact(text: String): String? {
        val t = text.trim()
        for (p in FACT_PATTERNS) {
            val m = p.find(t) ?: continue
            val fact = t.take(160)
            if (m.groupValues.getOrNull(1)?.isNotBlank() == true) return fact
        }
        return null
    }

    fun rememberFact(
        ctx: SectionContext, fact: String,
        nowMs: Long = System.currentTimeMillis()
    ): SectionContext {
        val f = fact.trim()
        if (f.isBlank() || ctx.facts.any { Samajh2040.norm(it) == Samajh2040.norm(f) })
            return ctx
        return ctx.copy(
            facts = (ctx.facts + f).takeLast(50), updatedAtMs = nowMs)
    }

    /** Query se sambandhit facts (recall), na mile to haal ke facts. */
    fun recall(ctx: SectionContext, query: String): List<String> {
        val q = Samajh2040.norm(query).split(" ")
            .filter { it.length >= 3 }.toSet()
        val hits = ctx.facts.filter { fact ->
            val f = Samajh2040.norm(fact)
            q.any { f.contains(it) }
        }
        return if (hits.isNotEmpty()) hits else ctx.facts.takeLast(5)
    }

    /**
     * Context pack: LLM + har subagent ko yahi supply hota hai —
     * kya kar raha, kyun, kya hua, pending sawaal, facts.
     */
    fun contextPack(ctx: SectionContext): String {
        val lines = mutableListOf<String>()
        if (ctx.currentGoal.isNotBlank())
            lines.add("Chal raha kaam: ${ctx.currentGoal}")
        if (ctx.why.isNotBlank()) lines.add("User ne kyun bola: ${ctx.why}")
        if (ctx.lastUserAsk.isNotBlank())
            lines.add("User ka aakhri sawaal/baat: ${ctx.lastUserAsk}")
        if (ctx.pendingQuestion.isNotBlank())
            lines.add("Jarvis ka pending sawaal (user ka agla jawab isi ka hai): ${ctx.pendingQuestion}")
        if (ctx.lastResult.isNotBlank())
            lines.add("Kya hua (aakhri result): ${ctx.lastResult}")
        if (ctx.nextStep.isNotBlank())
            lines.add("Agla kadam: ${ctx.nextStep}")
        recall(ctx, ctx.currentGoal + " " + ctx.lastUserAsk)
            .forEach { lines.add("Yaad (long-term): $it") }
        return lines.joinToString("\n")
    }

    // ---- Persist (restart-proof, section isolation) ----
    private fun esc(s: String): String =
        s.replace("\\", "\\\\").replace("\n", "\\n").replace("|", "\\p")
    private fun unesc(s: String): String =
        s.replace("\\p", "|").replace("\\n", "\n").replace("\\\\", "\\")

    fun encode(ctx: SectionContext): String = listOf(
        esc(ctx.sectionId), esc(ctx.currentGoal), esc(ctx.why),
        esc(ctx.pendingQuestion), esc(ctx.pendingForGoal),
        esc(ctx.lastUserAsk), esc(ctx.lastResult), esc(ctx.nextStep),
        ctx.facts.joinToString(";;") { esc(it) },
        ctx.updatedAtMs.toString()
    ).joinToString("|")

    fun decode(raw: String): SectionContext? {
        val p = raw.split("|")
        if (p.size < 10) return null
        return SectionContext(
            sectionId = unesc(p[0]), currentGoal = unesc(p[1]),
            why = unesc(p[2]), pendingQuestion = unesc(p[3]),
            pendingForGoal = unesc(p[4]), lastUserAsk = unesc(p[5]),
            lastResult = unesc(p[6]), nextStep = unesc(p[7]),
            facts = if (p[8].isBlank()) emptyList()
                else p[8].split(";;").map { unesc(it) },
            updatedAtMs = p[9].toLongOrNull() ?: 0L
        )
    }

    /** Saare section ek string me (Store section ke andar). */
    fun encodeAll(map: Map<String, SectionContext>): String =
        map.values.joinToString("\n") { encode(it) }

    fun decodeAll(raw: String): Map<String, SectionContext> =
        raw.lines().mapNotNull { decode(it) }
            .associateBy { it.sectionId }
}
