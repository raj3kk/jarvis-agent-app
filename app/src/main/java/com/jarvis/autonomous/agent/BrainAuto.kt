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
        // 2.3.0: text kaam SDK guest lane pehle (live streaming
        // partial, bina login), fail par Gemini browser lane.
        BrainWork.CHAT, BrainWork.DECIDE, BrainWork.EXECUTOR ->
            listOf("geminisdk", "gemini", "chatgpt")
        BrainWork.RESEARCH, BrainWork.DETAILS ->
            listOf("geminisdk", "gemini", "chatgpt")
        BrainWork.CODE, BrainWork.WEBSITE, BrainWork.LONGTERM ->
            listOf("geminisdk", "chatgpt", "gemini")
        // 2.3.0 routing pakki: live research AI Mode guest fix,
        // image Gemini fix, video Flow fix — fallback usi lane me.
        BrainWork.LIVE_INFO -> listOf("aimode")
        BrainWork.IMAGE -> listOf("gemini")
        BrainWork.VIDEO -> listOf("flow")
        // 2.3.1 guest-file band: AI Mode guest file upload hota hi
        // nahi tha, bina-file jawab Success ban jata tha (chup galat).
        // File sirf login lane (asal upload) — gemini phir chatgpt.
        BrainWork.FILE -> listOf("gemini", "chatgpt")
    }

    /** User ki explicit choice ko us provider ke roop me pehchano. */
    private fun choiceProvider(work: BrainWork, choice: BrainLaneProvider): String? =
        when (choice) {
            BrainLaneProvider.AUTO -> null
            BrainLaneProvider.CHATGPT -> "chatgpt"
            BrainLaneProvider.GEMINI -> "gemini"
            BrainLaneProvider.FLOW -> "flow" // strict: chat par chup-chaap Gemini nahi
            BrainLaneProvider.AI_MODE -> "aimode"
        }

    /** Provider par chal sakne wala mode — jo chal hi nahi sakta wo nahi. */
    private fun capableModes(work: BrainWork, provider: String): List<String> = when (provider) {
        "aimode" -> listOf("guest")
        "geminisdk" -> listOf("guest")
        "flow" -> listOf("login")
        else -> when {
            work == BrainWork.FILE -> listOf("login")
            work == BrainWork.IMAGE && provider == "chatgpt" -> listOf("login")
            else -> listOf("login", "guest")
        }
    }

    /**
     * Pura attempt kram. 2.0.6 guide-fix (G-8/G-9): user ne provider
     * ya mode khud chuna hai to wahi STRICT — bina bole dusra
     * provider/mode kabhi nahi, file bina bole guest par kabhi nahi.
     * Explicit combo chal hi na sake (Flow guest, Gemini guest file)
     * to khaali plan = adapter saaf unavailable wajah dega.
     * Auto (dono Auto) me hi khud switch + backup chalega.
     */
    fun plan(
        work: BrainWork,
        choice: BrainLaneProvider,
        mode: BrainMode,
        loggedIn: Boolean,
        health: BrainHealth,
        nowMs: Long
    ): List<BrainAttempt> {
        // 2.3.0: fix routing explicit choice se upar hai.
        val explicitProvider = FixedRoutingPolicy.fixedProvider(work)
            ?: choiceProvider(work, choice)
        // 2.3.1: fix kaam par mode setting lane ko khaali nahi
        // karegi — live hamesha guest, video hamesha login.
        val explicitMode = if (FixedRoutingPolicy.isFixed(work)) null
        else when (mode) {
            BrainMode.LOGIN -> "login"
            BrainMode.GUEST -> "guest"
            BrainMode.AUTO -> null
        }
        val attempts: List<BrainAttempt> = if (explicitProvider != null || explicitMode != null) {
            // Strict: sirf chuna provider (ya kaam ke provider) + chuna mode.
            val providers = if (explicitProvider != null) listOf(explicitProvider)
                else providersFor(work).filter { p ->
                    // Mode strict + provider Auto: file login me aimode guest
                    // kabhi nahi (privacy G-9); live guest me login provider nahi.
                    explicitMode == null || explicitMode in capableModes(work, p)
                }
            providers.flatMap { p ->
                val modes = capableModes(work, p).filter { m ->
                    explicitMode == null || m == explicitMode
                }
                // Provider strict + mode Auto: session hisaab se pehla mode,
                // dusra mode backup NAHI (strict ka matlab ek hi rasta,
                // video lane_busy retry chhod kar).
                val chosen = when {
                    explicitProvider != null && explicitMode == null ->
                        listOf(when {
                            loggedIn && "login" in modes -> "login"
                            // Fix lane bina login: guest pehle (image),
                            // login-only (video) par login hi sach hai.
                            !loggedIn && "guest" in modes -> "guest"
                            else -> modes.firstOrNull()
                        }).filterNotNull()
                    else -> modes.take(1)
                }
                chosen.map { BrainAttempt(p, it) }
            }.distinct()
        } else {
            // Pura Auto: kaam-anusar kram, pehle pasandeeda mode, phir backup.
            val providers = providersFor(work)
            fun autoModes(p: String): List<String> {
                val capable = capableModes(work, p)
                return when {
                    capable.size == 1 -> capable
                    work == BrainWork.LIVE_INFO -> listOf("guest")
                    loggedIn -> listOf("login", "guest")
                    else -> listOf("guest", "login")
                }
            }
            val firstModes = providers.mapNotNull { p ->
                autoModes(p).firstOrNull()?.let { BrainAttempt(p, it) }
            }
            val altModes = providers.flatMap { p ->
                autoModes(p).drop(1).map { BrainAttempt(p, it) }
            }
            // 2.0.7 J3: session hai hi nahi to login lane pakka
            // HUMAN_SIGNIN ("password sirf tum daloge") dekar rukta
            // hai — auto me login attempt rakho hi mat. Login-only
            // kaam (video) par plan khaali -> adapter HUD popup
            // wala human_required dega. Explicit strict alag hai.
            (firstModes + altModes).distinct()
                .filter { loggedIn || it.mode != "login" }
        }
        var result = attempts
        if (FixedRoutingPolicy.isFixed(work) && result.isNotEmpty()) {
            // Fix lane me hi ek retry — dusra provider hai hi nahi.
            result = result + result
        }
        val available = result.filter { health.cooldownUntil(it) <= nowMs }
        val cooling = result.filter { health.cooldownUntil(it) > nowMs }
            .sortedBy { health.cooldownUntil(it) }
        return available + cooling
    }

    /** Guide R6: in code par retry band — human/kill/bad_request par ruko. */
    fun stopAfter(code: String): Boolean =
        code.trim().lowercase() in setOf(
            "human_required", "login_chahiye", "login_required",
            "kill_switch", "bad_request")

    /** Guide R6: retry se pehle 10s ruko (idempotency dedupe adapter me). */
    fun retryWaitMs(code: String): Long =
        if (stopAfter(code)) 0L else 10_000L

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
        // 2.1.2 D173: account restrict par lamba cooldown —
        // baar-baar try account aur bigaad sakta hai.
        "account_restricted", "restricted" -> 24 * 60 * 60_000L
        "human_required", "login_chahiye", "login_required" -> 30 * 60_000L
        "timeout", "provider_unavailable", "unavailable", "failed", "empty" ->
            10 * 60_000L
        "lane_busy" -> 2 * 60_000L
        else -> 0L // bad_request/kill_switch: provider ki galti nahi
    }

    /** Kul samay budget — saare attempt milakar isse zyada nahi. */
    fun totalBudgetMs(work: BrainWork): Long = when (work) {
        // 2.0.7 J6: thandi guest lane dheemi hai (emulator guest
        // 97s saboot) — chat/research ko zyada samay do.
        BrainWork.CHAT, BrainWork.EXECUTOR -> 180_000L
        BrainWork.DECIDE -> 120_000L
        BrainWork.RESEARCH, BrainWork.DETAILS, BrainWork.LIVE_INFO -> 240_000L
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
            BrainWork.CHAT, BrainWork.EXECUTOR -> 90_000L
            BrainWork.DECIDE -> 50_000L
            BrainWork.RESEARCH, BrainWork.DETAILS -> 110_000L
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
        val w = BrainTrainPolicy.sanitizeWajah(wajah)
        // 2.1.2 D173: quota/restrict pehchan code+wajah dono
        // se — saaf line + dusra rasta, wajah chhupa nahi.
        val kind = Gap212Policy.classify(code, wajah)
        if (kind != Gap212Policy.FailKind.OTHER) {
            val base = Gap212Policy.quotaRestrictLine(work, kind)
            return if (w.isNotBlank() && !base.contains(w))
                "$base Wajah: $w" else base
        }
        val base = when (code.trim().lowercase()) {
            "human_required", "login_chahiye", "login_required" ->
                if (work == BrainWork.VIDEO) {
                    "Video ke liye login chahiye bhai — pura browser khulega, " +
                        "Google page par khud login karo (main password padhta/" +
                        "save karta hi nahi), ek signin se teeno automatic jud " +
                        "jayenge aur video khud bana dunga."
                } else {
                    "Is kaam ke liye login chahiye bhai — pura browser khulega, " +
                        "Google page par khud login karo (main password padhta/" +
                        "save karta hi nahi), ek signin se teeno automatic jud " +
                        "jayenge, phir kaam khud pura kar dunga."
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
            "unavailable", "strict_unavailable" ->
                "Tumne jo provider/mode chuna hai wo is kaam par chal nahi sakta bhai — " +
                    "bina bole dusra rasta nahi chalaya. Settings me Auto kar do ya " +
                    "dusri choice chuno."
            else ->
                "Abhi jawab nahi aa paya bhai — thodi der baad dobara bolo, " +
                    "main khud phir koshish karunga."
        }
        // Guide S25: wajah saaf, chhupao mat (provider naam hata kar).
        return if (w.isNotBlank() && !base.contains(w)) "$base Wajah: $w" else base
    }
}
