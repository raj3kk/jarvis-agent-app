package com.jarvis.autonomous.agent

/**
 * 2.0.1-PRO (vc166) — live-info workflow (user 20:04 IST):
 * user koi cheez bolkar "iske baare me" bole to Jarvis pata
 * lagaye — scraping + AI Mode dono se, filter karke, apne
 * shabdon me, source ke saath bataye.
 * Jad gap: "X ke baare me batao" live-info trigger hi nahi hota
 * tha (sirf aaj/latest/bhav jaise shabd) — jawab training-data
 * se aata ya accessibility lecture ghus jata tha.
 * Pure Kotlin, JVM-tested. Engine route: AI Mode pehle, phir
 * Gemini grounding, phir hub search, phir scraping fallback —
 * har kadam source-stamped, copy-paste nahi.
 */
object LiveInfo2010 {

    private val ABOUT_MARKERS = listOf(
        "ke baare me", "ke bare me", "iske baare", "uske baare",
        "baare me batao", "baare me jaankari", "jaankari nikalo",
        "jankari nikalo", "details nikalo", "deep research",
        "research karo", "pata lagao", "pata karo iske",
        "kya hai ye", "ye kya hai"
    )

    private val NOT_ABOUT = listOf(
        "website banao", "site banao", "login karo", "login kro",
        "form bharo", "mera naam", "yaad hai", "kaise ho",
        "joke", "kahani sunao", "gaana", "video chalao"
    )

    fun isAboutRequest(text: String): Boolean {
        val g = text.lowercase().trim()
        if (g.length < 8) return false
        if (NOT_ABOUT.any { it in g }) return false
        return ABOUT_MARKERS.any { it in g }
    }

    /** Scraped/AI text filter: junk lines hatao, dedupe, cap. */
    fun filterLines(raw: String, maxLines: Int = 12): List<String> {
        val junk = listOf(
            "cookie", "sign in", "log in", "privacy policy",
            "terms of", "skip to content", "accept all",
            "subscribe", "advertisement", "all rights reserved"
        )
        val seen = mutableSetOf<String>()
        val out = mutableListOf<String>()
        for (line in raw.lines()) {
            val clean = line.replace(Regex("\\s+"), " ").trim()
            if (clean.length < 25) continue
            val low = clean.lowercase()
            if (junk.any { it in low }) continue
            val key = low.take(80)
            if (!seen.add(key)) continue
            out.add(clean.take(300))
            if (out.size >= maxLines) break
        }
        return out
    }
}
