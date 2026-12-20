package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * 1.86.0-PRO (vc151) — Voice + research depth.
 *
 * A2 voice latency + barge-in: first-audio measure (turn-end ->
 * first-token -> first-audio, p50/p95, budget 3s) + optimise plan
 * (pehla chunk chhota, filler band, prewarm) + tap / voice-activity
 * interrupt. Mic apni awaaz KABHI nahi sunega: echo/overlap guard
 * har voice barge-in par laagu — Jarvis ki boli se milta transcript
 * interrupt nahi karega.
 * A3 regional language: 2 nayi bhasha — Bengali (bn-IN) + Marathi
 * (mr-IN) — detect (script + marker shabd) / prompt / TTS voice /
 * recognizer locale / eval set. Hinglish (hi-IN) pehle jaisa.
 * C9 deep research: plan -> 3 parallel worker angles (quota cap)
 * -> source table -> cited report. Citation fetch kiye bina
 * KABHI nahi: bina fetched source wala claim report me nahi jayega.
 * C15 cross-tab attach + compare: sirf user attach kare tabhi;
 * sensitive (bank/login/OTP) tab compare payload me kabhi nahi.
 * C19 file hosting expiring links: default 7 din expiry, token
 * sirf hash store, revoke kabhi bhi; hub half server PR me.
 *
 * SL-1..17 + speaking rules: paisa/PIN/OTP/captcha auto nahi;
 * bolna sirf result/sawal/blocker/confirm — link/raw data nahi.
 */
object VoiceResearch {

    // ---------- A2: latency measure + optimise ----------

    const val FIRST_AUDIO_BUDGET_MS = 3000L

    data class LatencySample(
        val turnEndMs: Long,
        val firstTokenMs: Long,
        val firstAudioMs: Long
    ) {
        val valid: Boolean get() =
            turnEndMs > 0 && firstTokenMs >= turnEndMs && firstAudioMs >= firstTokenMs
        val firstTokenAfterMs: Long get() = firstTokenMs - turnEndMs
        val firstAudioAfterMs: Long get() = firstAudioMs - turnEndMs
    }

    data class LatencyStats(
        val count: Int,
        val p50FirstAudioMs: Long,
        val p95FirstAudioMs: Long,
        val withinBudget: Boolean
    )

    private fun percentile(sorted: List<Long>, pct: Int): Long {
        if (sorted.isEmpty()) return 0L
        val idx = ((pct / 100.0) * sorted.size).toInt().coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }

    fun latencyStats(samples: List<LatencySample>): LatencyStats {
        val valid = samples.filter { it.valid }.map { it.firstAudioAfterMs }.sorted()
        if (valid.isEmpty()) return LatencyStats(0, 0, 0, false)
        val p95 = percentile(valid, 95)
        return LatencyStats(valid.size, percentile(valid, 50), p95, p95 <= FIRST_AUDIO_BUDGET_MS)
    }

    data class LatencyPlan(
        val firstChunkMaxChars: Int,
        val speakFiller: Boolean,
        val prewarmTts: Boolean,
        val reason: String
    )

    /**
     * Optimise: p95 budget se upar ho to pehla chunk aur chhota
     * (jaldi awaaz), filler ("ho raha hai") band, TTS prewarm.
     * Data na ho to safe default — filler kabhi nahi (speaking rule).
     */
    fun latencyPlan(stats: LatencyStats): LatencyPlan = when {
        stats.count == 0 -> LatencyPlan(90, false, true, "Abhi measure nahi hua — safe chhota pehla chunk.")
        stats.p95FirstAudioMs > FIRST_AUDIO_BUDGET_MS ->
            LatencyPlan(60, false, true, "Pehli awaaz dheere hai — pehla chunk chhota, filler band, TTS pehle taiyaar.")
        else -> LatencyPlan(120, false, false, "Pehli awaaz budget ke andar hai.")
    }

    /** Bolne ke liye pehla tukda: pehla vakya, cap ke andar kata hua. */
    fun firstChunk(text: String, maxChars: Int): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.length <= maxChars) return clean
        val sentenceEnd = clean.indexOfFirst { it == '.' || it == '!' || it == '?' || it == '।' }
        if (sentenceEnd in 10 until maxChars) return clean.substring(0, sentenceEnd + 1)
        val cut = clean.lastIndexOf(' ', maxChars)
        return clean.substring(0, if (cut > 20) cut else maxChars).trim()
    }

    // ---------- A2: barge-in (tap / voice-activity), own-voice guard ----------

    enum class BargeSource { TAP, VOICE_ACTIVITY, KEYWORD }

    data class BargeDecision(val interrupt: Boolean, val source: BargeSource?, val reason: String)

    private val STOP_KEYWORDS = setOf(
        "ruk", "ruko", "ruk ja", "bas", "chup", "stop", "band karo",
        "thamo", "থামো", "বন্ধ করো", "थांब", "थांबा", "बंद कर"
    )

    private fun tokens(text: String): Set<String> =
        text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }.toSet()

    /** Transcript ka kitna hissa Jarvis ki apni boli se milta hai (0..1). */
    fun ownVoiceOverlap(transcript: String, ownSpeech: String): Double {
        val heard = tokens(transcript)
        if (heard.isEmpty()) return 0.0
        val own = tokens(ownSpeech)
        if (own.isEmpty()) return 0.0
        return heard.count { it in own }.toDouble() / heard.size
    }

    /**
     * Barge-in faisla. Tap = user ka haath, hamesha interrupt.
     * Awaaz se: energy threshold + echo guard. Apni awaaz se milta
     * transcript (overlap >= 0.6 ya echo similarity >= 0.6) KABHI
     * interrupt nahi karega — mic apni awaaz nahi sunega.
     */
    fun bargeInDecision(
        isSpeaking: Boolean,
        tap: Boolean,
        vadEnergyDb: Double?,
        echoSimilarity: Double,
        transcript: String,
        ownSpeech: String
    ): BargeDecision {
        if (!isSpeaking) return BargeDecision(false, null, "Jarvis bol hi nahi raha.")
        if (tap) return BargeDecision(true, BargeSource.TAP, "Tap se roka gaya.")
        val heard = transcript.trim().lowercase()
        val overlap = ownVoiceOverlap(transcript, ownSpeech)
        if (overlap >= 0.6 || echoSimilarity >= 0.6) {
            return BargeDecision(false, null, "Ye Jarvis ki apni awaaz lagti hai — interrupt nahi.")
        }
        val isKeyword = STOP_KEYWORDS.any { heard == it || heard.startsWith("$it ") }
        if (isKeyword) return BargeDecision(true, BargeSource.KEYWORD, "Rukne ka shabd suna.")
        if (vadEnergyDb != null && vadEnergyDb >= -25.0 && heard.length >= 3) {
            return BargeDecision(true, BargeSource.VOICE_ACTIVITY, "User bolne laga — Jarvis chup.")
        }
        return BargeDecision(false, null, "Awaaz saaf user ki nahi lagi.")
    }

    // ---------- A3: regional language (bn-IN + mr-IN nayi) ----------

    data class LangProfile(
        val code: String,
        val name: String,
        val recognizerLocale: String,
        val ttsVoice: String,
        val promptInstruction: String,
        val fallback: String
    )

    val LANGUAGES = listOf(
        LangProfile(
            "hi-IN", "Hinglish / Hindi", "hi-IN", "hi-IN-SwaraNeural",
            "Jawab natural Hinglish me do, jaise dost baat karta hai.", "en-IN"
        ),
        LangProfile(
            "bn-IN", "Bengali (বাংলা)", "bn-IN", "bn-IN-TanishaaNeural",
            "ব্যবহারকারী বাংলায় বলছেন। উত্তর সহজ বাংলায় দাও, সংখ্যা আর নাম ঠিক রাখো।", "hi-IN"
        ),
        LangProfile(
            "mr-IN", "Marathi (मराठी)", "mr-IN", "mr-IN-AarohiNeural",
            "वापरकर्ता मराठीत बोलत आहे. उत्तर सोप्या मराठीत द्या, आकडे आणि नावं बरोबर ठेवा.", "hi-IN"
        ),
        LangProfile(
            "en-IN", "English (India)", "en-IN", "en-IN-NeerjaNeural",
            "Reply in simple Indian English.", "hi-IN"
        )
    )

    fun languageByCode(code: String): LangProfile =
        LANGUAGES.firstOrNull { it.code == code } ?: LANGUAGES[0]

    private val BENGALI_ROMAN = listOf("ami", "tumi", "kemon", "dhonnobad", "bhalo", "kothay", "chao", "hobe")
    private val MARATHI_MARKERS = listOf("आहे", "नाही", "मला", "तुम्ही", "काय", "कसे", "धन्यवाद", "हवे", "करा", "सांगा")
    private val HINDI_MARKERS = listOf("है", "नहीं", "मुझे", "आप", "क्या", "कैसे", "धन्यवाद", "चाहिए", "करो", "बताओ")
    private val MARATHI_ROMAN = listOf("mala", "tumhi", "kasa aahat", "aahe", "pahije", "sanga")

    /** Bhasha pehchan: script pehle, phir marker shabd. Galat pehchan par fallback hi-IN. */
    fun detectLanguage(text: String): LangProfile {
        val t = text.trim()
        if (t.isEmpty()) return languageByCode("hi-IN")
        if (t.any { it.code in 0x0980..0x09FF }) return languageByCode("bn-IN")
        val lower = t.lowercase()
        val hasDevanagari = t.any { it.code in 0x0900..0x097F }
        if (hasDevanagari) {
            val mr = MARATHI_MARKERS.count { t.contains(it) }
            val hi = HINDI_MARKERS.count { t.contains(it) }
            return languageByCode(if (mr > hi) "mr-IN" else "hi-IN")
        }
        if (BENGALI_ROMAN.count { Regex("\\b$it\\b").containsMatchIn(lower) } >= 2) return languageByCode("bn-IN")
        if (MARATHI_ROMAN.count { lower.contains(it) } >= 2) return languageByCode("mr-IN")
        return languageByCode("hi-IN")
    }

    data class EvalCase(val phrase: String, val expectedCode: String)

    /** Har bhasha ka eval set — phone par command->jawab isi se napenge. */
    val EVAL_SET = listOf(
        EvalCase("আমি কাল সকালে ট্রেনের সময় জানতে চাই", "bn-IN"),
        EvalCase("তুমি কেমন আছো, আজকের খবর বলো", "bn-IN"),
        EvalCase("ami kemon achi tumi bolo", "bn-IN"),
        EvalCase("मला उद्या सकाळी ट्रेनची वेळ सांगा", "mr-IN"),
        EvalCase("तुम्ही कसे आहात, आजची बातमी सांगा", "mr-IN"),
        EvalCase("mala pahije tumhi sanga", "mr-IN"),
        EvalCase("मुझे कल सुबह ट्रेन का समय बताओ", "hi-IN"),
        EvalCase("kal subah train ka time batao", "hi-IN")
    )

    fun runLanguageEval(): Pair<Int, Int> {
        val passed = EVAL_SET.count { detectLanguage(it.phrase).code == it.expectedCode }
        return passed to EVAL_SET.size
    }

    /** Bolne ka adaptive roop: sirf result, link/raw data kabhi nahi. */
    fun spokenLine(text: String, lang: LangProfile): String {
        val noLinks = text.replace(Regex("https?://\\S+"), "").replace(Regex("\\s+"), " ").trim()
        return firstChunk(noLinks, 220)
    }

    // ---------- C9: deep research, cited report ----------

    data class ResearchWorker(val angle: String, val query: String)
    data class ResearchPlan(val topic: String, val workers: List<ResearchWorker>, val maxSources: Int)

    const val MAX_RESEARCH_WORKERS = 3
    const val MAX_RESEARCH_SOURCES = 12

    /** Plan: 3 parallel angles, quota cap ke saath. Zyada worker kabhi nahi. */
    fun planResearch(topic: String): ResearchPlan? {
        val clean = topic.trim().take(300)
        if (clean.length < 3) return null
        if (TriageTrust.containsOtp(clean)) return null
        return ResearchPlan(
            topic = clean,
            workers = listOf(
                ResearchWorker("Asli tathya", "$clean official jaankari tathya"),
                ResearchWorker("Taza halat", "$clean latest update khabar"),
                ResearchWorker("Tulna aur vikalp", "$clean tulna vikalp fayda nuksan")
            ).take(MAX_RESEARCH_WORKERS),
            maxSources = MAX_RESEARCH_SOURCES
        )
    }

    data class Source(
        val url: String,
        val title: String,
        val fetchedAtMs: Long,
        val excerpt: String
    ) {
        val fetched: Boolean get() =
            fetchedAtMs > 0 && (url.startsWith("https://") || url.startsWith("http://")) && excerpt.isNotBlank()
    }

    data class Claim(val text: String, val sourceIndex: Int)

    data class ResearchReport(
        val topic: String,
        val summary: String,
        val claims: List<Claim>,
        val sources: List<Source>,
        val createdAtMs: Long
    )

    /**
     * Citation gate: har claim ke peeche FETCHED source hona
     * chahiye. Bina fetch kiye citation = report reject.
     */
    fun validateReport(report: ResearchReport): List<String> {
        val problems = mutableListOf<String>()
        if (report.topic.isBlank()) problems.add("Topic khaali hai.")
        if (report.sources.isEmpty()) problems.add("Koi source fetch nahi hua.")
        if (report.sources.size > MAX_RESEARCH_SOURCES) problems.add("Source cap se zyada hain.")
        report.sources.forEachIndexed { i, s ->
            if (!s.fetched) problems.add("Source ${i + 1} fetch nahi hua — citation nahi ban sakta.")
        }
        if (report.claims.isEmpty()) problems.add("Koi claim nahi hai.")
        report.claims.forEachIndexed { i, c ->
            if (c.sourceIndex !in report.sources.indices) {
                problems.add("Claim ${i + 1} ka citation gayab hai.")
            } else if (!report.sources[c.sourceIndex].fetched) {
                problems.add("Claim ${i + 1} bina fetch kiye source par hai.")
            }
        }
        return problems
    }

    /** Cited report: upar Hinglish summary, neeche source table. */
    fun renderReport(report: ResearchReport): String {
        val problems = validateReport(report)
        if (problems.isNotEmpty()) return "Report taiyaar nahi: " + problems.joinToString(" ")
        val sb = StringBuilder()
        sb.append("# ").append(report.topic).append("\n\n")
        sb.append(report.summary.trim()).append("\n\n")
        report.claims.forEach { c ->
            sb.append("- ").append(c.text.trim()).append(" [").append(c.sourceIndex + 1).append("]\n")
        }
        sb.append("\n## Sources\n")
        report.sources.forEachIndexed { i, s ->
            sb.append(i + 1).append(". ").append(s.title.ifBlank { s.url })
                .append(" — ").append(s.url).append("\n")
        }
        return sb.toString()
    }

    /** Jarvis ko bhejne wala command — fetch pehle, citation baad me. */
    fun researchCommand(plan: ResearchPlan): String =
        "Deep research karo: ${plan.topic}. Teen angle se parallel khojo " +
            "(${plan.workers.joinToString(", ") { it.angle }}), zyada se zyada " +
            "${plan.maxSources} source. Har baat ke peeche fetch kiya hua source " +
            "citation ke saath do — bina fetch kiye koi citation mat banao. " +
            "Upar chhoti Hinglish summary, neeche source list."

    // ---------- C15: cross-tab attach + compare ----------

    data class TabAttach(
        val tabId: String,
        val title: String,
        val url: String,
        val excerpt: String,
        val userAttached: Boolean
    )

    private val SENSITIVE_RE = Regex(
        "(bank|login|otp|password|account|payment|upi|wallet|signin|sign-in)", RegexOption.IGNORE_CASE
    )

    fun isSensitiveTab(tab: TabAttach): Boolean =
        SENSITIVE_RE.containsMatchIn(tab.url) || SENSITIVE_RE.containsMatchIn(tab.title)

    /** Query params hatao — personal token/id compare me kabhi nahi. */
    fun cleanUrl(url: String): String = url.substringBefore('?').substringBefore('#').take(300)

    fun hostOf(url: String): String =
        cleanUrl(url).removePrefix("https://").removePrefix("http://").substringBefore('/')

    data class CompareResult(val ok: Boolean, val reason: String, val rows: List<String>, val command: String)

    /**
     * Compare sirf user-attach kiye 2-3 tab ka. Sensitive tab
     * hamesha bahar — personal tab leak nahi hoga.
     */
    fun compareTabs(tabs: List<TabAttach>): CompareResult {
        val attached = tabs.filter { it.userAttached }
        if (attached.size < 2) return CompareResult(false, "Compare ke liye khud 2 tab attach karo.", emptyList(), "")
        if (attached.size > 3) return CompareResult(false, "Ek baar me zyada se zyada 3 tab compare honge.", emptyList(), "")
        val sensitive = attached.filter { isSensitiveTab(it) }
        if (sensitive.isNotEmpty()) {
            return CompareResult(false, "Sensitive tab (bank/login/OTP) compare me kabhi nahi jayega.", emptyList(), "")
        }
        val rows = attached.map { tab ->
            "${tab.title.ifBlank { hostOf(tab.url) }} (${hostOf(tab.url)}): ${tab.excerpt.trim().take(240)}"
        }
        val command = "In ${attached.size} page ka compare karo, fark saaf batao:\n" +
            attached.joinToString("\n") { "- ${it.title} ${cleanUrl(it.url)}\n  ${it.excerpt.trim().take(600)}" }
        return CompareResult(true, "Compare taiyaar hai.", rows, command)
    }

    // ---------- C19: file hosting expiring links + revoke ----------

    const val DEFAULT_LINK_DAYS = 7
    const val MAX_LINK_DAYS = 30
    // 2.3.2 A-P0-4: ye khulne wala link NAHI hai — sirf phone
    // par rakha access-code (token hash) hai. Hosting ka faisla
    // user pending hai, public kuch nahi; token ko link bolna
    // jhooth tha. Asal share ke liye file khud bhejo.
    const val LINK_WARNING =
        "Sach baat: ye khulne wala link nahi hai bhai — sirf is " +
            "phone par rakha access-code hai, kisi ko bhejne se " +
            "file nahi khulegi. File bhejni ho to file khud share " +
            "karo. Code 7 din me khud band ho jata hai, pehle bhi " +
            "band kar sakte ho."

    data class FileLink(
        val id: String,
        val fileName: String,
        val tokenHash: String,
        val createdAtMs: Long,
        val expiresAtMs: Long,
        val revokedAtMs: Long = 0L
    ) {
        fun usable(nowMs: Long): Boolean = revokedAtMs == 0L && nowMs < expiresAtMs
        fun state(nowMs: Long): String = when {
            revokedAtMs != 0L -> "revoked"
            nowMs >= expiresAtMs -> "expired"
            else -> "active"
        }
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun generateLinkToken(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return "jfl_" + bytes.joinToString("") { "%02x".format(it) }
    }

    /** Naya link: token caller ko EK baar, store sirf hash. Expiry 1..30 din, default 7. */
    fun newFileLink(fileName: String, token: String, days: Int, nowMs: Long): FileLink {
        val safeDays = days.coerceIn(1, MAX_LINK_DAYS)
        return FileLink(
            id = "fl_" + UUID.randomUUID().toString().take(8),
            fileName = fileName.trim().take(160).ifBlank { "file" },
            tokenHash = sha256Hex(token),
            createdAtMs = nowMs,
            expiresAtMs = nowMs + safeDays * 24L * 60 * 60 * 1000
        )
    }

    fun verifyLinkToken(link: FileLink, presentedToken: String, nowMs: Long): Boolean {
        if (!link.usable(nowMs) || presentedToken.isBlank()) return false
        val presented = sha256Hex(presentedToken).toByteArray()
        val stored = link.tokenHash.toByteArray()
        if (presented.size != stored.size) return false
        var diff = 0
        for (i in presented.indices) diff = diff or (presented[i].toInt() xor stored[i].toInt())
        return diff == 0
    }

    fun revokeLink(link: FileLink, nowMs: Long): FileLink =
        if (link.revokedAtMs == 0L) link.copy(revokedAtMs = nowMs) else link

    // ---------- Store (on-device prefs) ----------

    private const val PREFS = "jarvis_voice_research"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun recordLatency(context: Context, sample: LatencySample) {
        if (!sample.valid) return
        val all = (listLatency(context) + sample).takeLast(100)
        val arr = JSONArray()
        for (s in all) arr.put(JSONObject().apply {
            put("t", s.turnEndMs); put("k", s.firstTokenMs); put("a", s.firstAudioMs)
        })
        prefs(context).edit().putString("latency", arr.toString()).commit()
    }

    fun listLatency(context: Context): List<LatencySample> {
        val raw = prefs(context).getString("latency", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            LatencySample(o.optLong("t"), o.optLong("k"), o.optLong("a")).takeIf { it.valid }
        }
    }

    fun saveLanguage(context: Context, code: String) {
        prefs(context).edit().putString("language", languageByCode(code).code).commit()
    }

    fun loadLanguage(context: Context): LangProfile =
        languageByCode(prefs(context).getString("language", "hi-IN") ?: "hi-IN")

    fun listFileLinks(context: Context): List<FileLink> {
        val raw = prefs(context).getString("file_links", null) ?: return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            FileLink(
                o.optString("id"), o.optString("fileName"), o.optString("tokenHash"),
                o.optLong("createdAtMs"), o.optLong("expiresAtMs"), o.optLong("revokedAtMs")
            ).takeIf { it.id.isNotBlank() }
        }
    }

    fun saveFileLink(context: Context, link: FileLink) {
        val all = (listOf(link) + listFileLinks(context).filter { it.id != link.id }).take(50)
        val arr = JSONArray()
        for (l in all) arr.put(JSONObject().apply {
            put("id", l.id); put("fileName", l.fileName); put("tokenHash", l.tokenHash)
            put("createdAtMs", l.createdAtMs); put("expiresAtMs", l.expiresAtMs)
            put("revokedAtMs", l.revokedAtMs)
        })
        prefs(context).edit().putString("file_links", arr.toString()).commit()
    }
}
