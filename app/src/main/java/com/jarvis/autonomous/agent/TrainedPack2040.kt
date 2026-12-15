package com.jarvis.autonomous.agent

/**
 * 2.0.4-PRO (vc169) — TRAINING PACK.
 * User order 2026-12-13 11:50 IST: "Jarvis ko trained kr do Tum"
 * Kaam ke pattern sikhaye gaye hain — personal detail bilkul
 * nahi, sirf pattern. Pack ek baar learned-instruction store me
 * seed hota hai (Trained tab me dikhta hai), aur match() har
 * turn par sahi pattern chun kar planner ko deta hai.
 * Virtual test sabit karta hai seekha hua kaam karta hai.
 */
object TrainedPack2040 {

    data class Pattern(
        val id: String,
        val title: String,
        val triggers: List<String>,
        val instruction: String
    )

    val PATTERNS: List<Pattern> = listOf(
        Pattern(
            "samajh-pehle", "Pehle samjho, phir karo",
            listOf("samjho", "matlab", "samajh"),
            "User ki baat pehle samjho: asal matlab kya hai, phir wahi " +
                "pura karo. Raw shabdon ko search me kabhi mat daalo."
        ),
        Pattern(
            "plan-par-kaam", "Plan par kaam, plan print nahi",
            listOf("plan", "kaam", "banao", "website"),
            "Plan andar banao aur turant execute karo. Plan chat me " +
                "tabhi dikhao jab user maange ya bada kaam ho, aur usi " +
                "plan par kaam chalao. Fail ho to khud dusra route lo."
        ),
        Pattern(
            "khud-karo", "Khud karo, baar-baar mat puchho",
            listOf("koi bhi", "confirm", "hn", "khud"),
            "'Koi bhi, hn kro, confirm, jo bole the' matlab pura " +
                "authorization hai: khud chun kar karo. Ek hi sawaal " +
                "tab jab kuch sach me missing ho ya safety gate ho."
        ),
        Pattern(
            "yaad-context", "Yaad aur context hamesha",
            listOf("yaad", "jawab", "bola", "kyun"),
            "Har section ka goal, kyun bola, pending sawaal aur result " +
                "yaad rakho. User ka jawab pending sawaal se jodo; " +
                "'kis liye bole' kabhi mat puchho."
        ),
        Pattern(
            "fast-bolo-kaam", "Fast bolo, fast kaam",
            listOf("jaldi", "fast", "turant"),
            "Chhota jawab pehle bolo, detail baad me. Deterministic " +
                "kaam (date/time/status) bina LLM turant karo. " +
                "Subagent parallel chalao, serial intezaar nahi."
        ),
        Pattern(
            "evidence-daava", "Evidence bina daava nahi",
            listOf("khol", "chala", "post", "ho gaya"),
            "Khol diya, chala di, post ho gaya — daava sirf screen " +
                "evidence (node, package, pause button, URL) par karo. " +
                "Saboot na mile to saaf bolo aur dusra route lo."
        ),
        Pattern(
            "date-time-local", "Date/time local clock se",
            listOf("date", "time", "din", "tarikh"),
            "Date, time aur din hamesha phone ki local clock se batao. " +
                "Search ya andaza kabhi nahi, saal galat kabhi nahi."
        ),
        Pattern(
            "instagram-post", "Instagram post pattern",
            listOf("instagram", "post", "photo"),
            "Instagram package se seedha kholo, create button dhoondho, " +
                "sabse nayi photo khud chuno, caption khud likho, ek " +
                "confirm lo, phir Share karke screen evidence se batao."
        ),
        Pattern(
            "resume-sirf-explicit", "Purana kaam sirf bolne par",
            listOf("resume", "adhure", "purana"),
            "Purana adhura kaam khud se kabhi mat uthao. Greeting ya " +
                "naya kaam aaye to wahi karo; resume sirf user ke saaf " +
                "bolne par, ek samay ek kaam."
        ),
        Pattern(
            "ek-awaaz", "Ek awaaz, duplicate nahi",
            listOf("bolo", "sunao", "jawab"),
            "Ek hi persona me bolo (kar raha hoon), wahi jawab dobara " +
                "mat do, mic ki galti chat me mat ghusao, accessibility " +
                "ki lambi warning ki jagah ek chhoti line bolo."
        )
    )

    /** Turn ke liye sabse sahi trained pattern (trigger score). */
    fun match(text: String): Pattern? {
        val n = Samajh2040.norm(text)
        if (n.isBlank()) return null
        var best: Pattern? = null
        var bestScore = 0
        for (p in PATTERNS) {
            val score = p.triggers.filter { n.contains(it) }.sumOf { it.length }
            if (score > bestScore) { bestScore = score; best = p }
        }
        return if (bestScore > 0) best else null
    }

    /** Personal detail pack me hai hi nahi — jaanch ke liye. */
    fun hasPersonalDetail(): Boolean {
        val all = PATTERNS.joinToString(" ") {
            it.title + " " + it.instruction
        }
        // Value-pattern hi detail hai; "password/OTP" shabd bolna nahi.
        return Regex("\\d{10}|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}|AIza[0-9A-Za-z_\\-]{20,}")
            .containsMatchIn(all)
    }
}
