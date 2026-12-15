package com.jarvis.autonomous.agent

/**
 * 2.0.6-PRO (vc171) — Auto provider engine (pure, unit-tested).
 *
 * User order 2026-12-15: "auto provider or kaam ke anusar khud se
 * switch ho user ko kch ptaa na chle". Kaam dekh kar provider+mode
 * ka kram yahan banta hai; pehla fail/quota/timeout/human par
 * BrainAdapter khud agla rasta chalata hai — user ko sirf jawab
 * milta hai, switching kabhi dikhti nahi. Settings choice sirf
 * "pehla pasandeeda" hai, default Auto; fail par backup khud.
 * Health/cooldown yaad rehta hai (prefs me persist) taaki atke
 * provider par baar-baar na jaye.
 */
data class BrainAttempt(val provider: String, val mode: String) {
    val key: String get() = "$provider|$mode"
}

/** Provider+mode ki sehat — cooldown ant samay + aakhri wajah code. */
class BrainHealth {
    private val cooldowns = mutableMapOf<String, Long>()
    private val codes = mutableMapOf<String, String>()

    @Synchronized
    fun cooldownUntil(attempt: BrainAttempt): Long = cooldowns[attempt.key] ?: 0L

    @Synchronized
    fun record(attempt: BrainAttempt, failureCode: String?, nowMs: Long) {
        if (failureCode == null) {
            cooldowns.remove(attempt.key)
            codes.remove(attempt.key)
            return
        }
        val cd = BrainAuto.cooldownMs(failureCode)
        if (cd > 0) {
            cooldowns[attempt.key] = nowMs + cd
            codes[attempt.key] = failureCode
        }
    }

    @Synchronized
    fun serialize(): String = cooldowns.entries.joinToString(";") { (k, until) ->
        "$k|$until|${codes[k] ?: ""}"
    }

    companion object {
        fun parse(raw: String): BrainHealth {
            val h = BrainHealth()
            if (raw.isBlank()) return h
            raw.split(";").forEach { part ->
                val f = part.split("|")
                if (f.size >= 3) {
                    val until = f[2].toLongOrNull() ?: return@forEach
                    val key = "${f[0]}|${f[1]}"
                    h.cooldowns[key] = until
                    if (f.size >= 4 && f[3].isNotBlank()) h.codes[key] = f[3]
                }
            }
            return h
        }
    }
}

object BrainAuto {

    /** Kaam ke anusar provider kram (pehla sabse sahi jagah). */
    private fun providersFor(work: BrainWork): List<String> = when (work) {
        BrainWork.CHAT, BrainWork.DECIDE, BrainWork.EXECUTOR ->
            listOf("gemini", "chatgpt")
        BrainWork.RESEARCH, BrainWork.DETAILS ->
            listOf("gemini", "chatgpt", "aimode")
        BrainWork.CODE, BrainWork.WEBSITE, BrainWork.LONGTERM ->
            listOf("chatgpt", "gemini")
        BrainWork.LIVE_INFO -> listOf("aimode", "gemini", "chatgpt")
        BrainWork.IMAGE -> listOf("gemini", "flow", "chatgpt")
        BrainWork.VIDEO -> listOf("flow")
        BrainWork.FILE -> listOf("aimode", "gemini", "chatgpt")
    }

    /** User ki explicit choice ko us provider ke roop me pehchano. */
    private fun choiceProvider(work: BrainWork, choice: BrainLaneProvider): String? =
        when (choice) {
            BrainLaneProvider.AUTO -> null
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.GEMINI -> "gemini"
            BrainLaneProvider.FLOW ->
                if (work == BrainWork.IMAGE || work == BrainWork.VIDEO) "flow" else "gemini"
            BrainLaneProvider.AI_MODE -> "aimode"
        }

    /** Ek provider ke mode kram — jo mode us provider par chal hi nahi sakta wo nahi. */
    private fun modesFor(
        work: BrainWork,
        provider: String,
        mode: BrainMode,
        loggedIn: Boolean
    ): List<String> = when (provider) {
        "aimode" -> listOf("guest") // AI Mode guest hi sahi jagah hai
        "flow" -> listOf("login") // Flow guest me chalta hi nahi
        else -> when {
            work == BrainWork.FILE -> listOf("login") // file guest sirf AI Mode
            work == BrainWork.IMAGE && provider == "chatgpt" -> listOf("login")
            work == BrainWork.LIVE_INFO -> listOf("guest")
            mode == BrainMode.LOGIN -> listOf("login", "guest")
            mode == BrainMode.GUEST -> listOf("guest", "login")
            loggedIn -> listOf("login", "guest") // AUTO + session hai
            else -> listOf("guest", "login") // AUTO + session nahi
        }
    }

    /**
     * Pura attempt kram: pehle har provider ka pasandeeda mode
     * (provider switch pehle), phir dusre mode backup. Cooldown
     * wala peeche; sab cooldown ho to sabse pehle khulne wala
     * pehle — rasta kabhi khaali nahi.
     */
    fun plan(
        work: BrainWork,
        choice: BrainLaneProvider,
        mode: BrainMode,
        loggedIn: Boolean,
        health: BrainHealth,
        nowMs: Long
    ): List<BrainAttempt> {
        var providers = providersFor(work)
        // Live-info/file ki sahi jagah AI Mode guest hi hai — wahan
        // explicit choice bhi kram nahi badalti (2.0.5 niyam waisa hi).
        val choiceApplies = work != BrainWork.LIVE_INFO && work != BrainWork.FILE
        (if (choiceApplies) choiceProvider(work, choice) else null)?.let { preferred ->
            if (preferred in providers) {
                // Flow-image guest: pehle chalne wala rasta, Flow login backup
                val flowGuestImage = work == BrainWork.IMAGE &&
                    preferred == "flow" && mode == BrainMode.GUEST && !loggedIn
                if (!flowGuestImage) {
                    providers = listOf(preferred) + providers.filter { it != preferred }
                }
            }
        }
        val firstModes = providers.mapNotNull { p ->
            modesFor(work, p, mode, loggedIn).firstOrNull()?.let { BrainAttempt(p, it) }
        }
        val altModes = providers.flatMap { p ->
            modesFor(work, p, mode, loggedIn).drop(1).map { BrainAttempt(p, it) }
        }
        var attempts = (firstModes + altModes).distinct()
        if (work == BrainWork.VIDEO) {
            // Video ka dusra provider hai hi nahi — lane_busy par ek retry
            attempts = attempts + attempts
        }
        val available = attempts.filter { health.cooldownUntil(it) <= nowMs }
        val cooling = attempts.filter { health.cooldownUntil(it) > nowMs }
            .sortedBy { health.cooldownUntil(it) }
        return available + cooling
    }

    /**
     * Fail ke baad bache raste ka kram badlo: login/human atke to
     * usi provider ka guest pehle; quota/timeout par dusra provider
     * pehle (kram waisa hi rehta hai).
     */
    fun reorderAfter(
        remaining: List<BrainAttempt>,
        failed: BrainAttempt,
        code: String
    ): List<BrainAttempt> {
        val c = code.trim().lowercase()
        if (c !in setOf("human_required", "login_chahiye", "login_required")) {
            return remaining
        }
        val sameProviderAlt = remaining.filter {
            it.provider == failed.provider && it.mode != failed.mode
        }
        return sameProviderAlt + remaining.filter { it !in sameProviderAlt }
    }

    /** Atke provider ko kitni der peeche rakho. */
    fun cooldownMs(code: String): Long = when (code.trim().lowercase()) {
        "quota_exceeded", "quota" -> 6 * 60 * 60_000L // muft seema, ghanton ki baat
        "human_required", "login_chahiye", "login_required" -> 30 * 60_000L
        "timeout", "provider_unavailable", "unavailable", "failed", "empty" ->
            10 * 60_000L
        "lane_busy" -> 2 * 60_000L
        else -> 0L // bad_request/kill_switch: provider ki galti nahi
    }

    /** Kul samay budget — saare attempt milakar isse zyada nahi. */
    fun totalBudgetMs(work: BrainWork): Long = when (work) {
        BrainWork.CHAT, BrainWork.DECIDE, BrainWork.EXECUTOR -> 120_000L
        BrainWork.RESEARCH, BrainWork.DETAILS, BrainWork.LIVE_INFO -> 180_000L
        BrainWork.LONGTERM, BrainWork.WEBSITE, BrainWork.CODE -> 300_000L
        BrainWork.IMAGE, BrainWork.FILE -> 360_000L
        BrainWork.VIDEO -> 600_000L
    }

    /**
     * Ek attempt ka cap — pehla atke to dusre ke liye samay bache.
     * Aakhri attempt ko bacha hua pura samay milta hai (adapter
     * remaining aur last flag dekh kar deta hai).
     */
    fun attemptTimeoutMs(work: BrainWork, remainingMs: Long, lastAttempt: Boolean = false): Long {
        if (lastAttempt) return remainingMs
        val cap = when (work) {
            BrainWork.CHAT, BrainWork.DECIDE, BrainWork.EXECUTOR -> 50_000L
            BrainWork.RESEARCH, BrainWork.DETAILS -> 70_000L
            BrainWork.LIVE_INFO -> 60_000L
            BrainWork.LONGTERM, BrainWork.WEBSITE, BrainWork.CODE -> 150_000L
            BrainWork.IMAGE -> 180_000L
            BrainWork.FILE -> 150_000L
            BrainWork.VIDEO -> 600_000L
        }
        // Budget chhota ho (test/override) to cap uska aadha — fallback bache
        val half = (remainingMs / 2).coerceAtLeast(1L)
        return minOf(cap, remainingMs, if (remainingMs < cap * 2) half else remainingMs)
            .coerceAtLeast(1L)
    }

    /**
     * Sab raste fail tabhi ye ek line — provider naam nahi,
     * "dusra chuno" nahi; sirf jo user sach me kar sakta hai wahi.
     */
    fun finalLine(work: BrainWork, code: String, wajah: String): String {
        val w = wajah.trim()
        return when (code.trim().lowercase()) {
            "human_required", "login_chahiye", "login_required" ->
                if (work == BrainWork.VIDEO) {
                    "Video ke liye login chahiye bhai — Settings me Brain login " +
                        "dabakar khud sign in karo (password/OTP/captcha tum khud " +
                        "doge), phir dobara bolo, video ban jayegi."
                } else {
                    "Is kaam ke liye login chahiye bhai — Settings me Brain login " +
                        "dabakar khud sign in karo (password/OTP/captcha tum khud " +
                        "doge), phir dobara bolo."
                }
            "quota_exceeded", "quota" ->
                "Abhi muft seema (quota) khatm ho gayi hai bhai — kuch der baad " +
                    "dobara bolo, main khud phir koshish karunga. Tez aur pakka " +
                    "kaam chahiye to AI Brain me apni API key daal do."
            "timeout" ->
                "Jawab aane me bahut der lag gayi bhai — dobara bolo, main khud " +
                    "dusre raste se koshish karunga."
            "lane_busy" ->
                "Abhi ek kaam chal raha hai bhai — thodi der ruk kar dobara bolo."
            "kill_switch" ->
                "Brain band kiya gaya hai bhai — Settings me Brain ON karke dobara bolo."
            "bad_request" ->
                "Kaam samajh nahi aaya bhai — simple shabdon me dobara bolo."
            "empty" ->
                "Jawab khaali aaya bhai — dobara bolo, main phir koshish karunga."
            else ->
                "Abhi jawab nahi aa paya bhai — thodi der baad dobara bolo, " +
                    "main khud phir koshish karunga." +
                    if (w.isNotBlank() && w.length <= 120) " ($w)" else ""
        }
    }
}
