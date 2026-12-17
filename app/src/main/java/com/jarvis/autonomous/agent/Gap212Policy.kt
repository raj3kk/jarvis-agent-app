package com.jarvis.autonomous.agent

/**
 * 2.1.2-PRO vc177 — baki-gap pura (cross-check 2026-12-16,
 * user order 2026-12-17 "kuch baki hai to karo pura").
 * Pure policy — zero Android imports, unit-test JVM par.
 *
 * 1) Captcha auto-solve code rasta band: opt-in ho ya na ho,
 *    silent ho ya dikhta — Jarvis captcha kabhi khud solve
 *    nahi karega. Captcha visible HUD/card me user khud
 *    solve karega, session yaad rahega. (D6/D92/D139/D141/
 *    D175 — document/safety line.)
 * 2) Ek-kaam cancel (D182): queue me khada kaam cancel;
 *    chalta kaam rokne ki seema saaf — SDK me per-job cancel
 *    nahi hai, killAll hi hai jo saari Brain lane band karta
 *    hai, isliye chalta kaam rokna matlab baaki Brain kaam
 *    bhi rukega. Ye baat user ko pehle saaf boli jayegi.
 * 3) Bade-akshar bujurg mode (D164): pakka mode, poori UI
 *    ke akshar bade, type karna zaruri nahi (bol kar kaam).
 * 4) Quota-khatm / account-restrict (D173): pehchan code +
 *    wajah dono se, saaf line + dusra rasta kaam-anusar.
 */
object Gap212Policy {

    // ---- 1) Captcha: kabhi auto-solve nahi ----
    fun captchaAutoSolveAllowed(): Boolean = false

    fun captchaLine(site: String): String =
        "Captcha aaya hai bhai — $site par ye tum khud solve " +
            "karoge, main captcha kabhi khud solve nahi karta. " +
            "Card/HUD me dikha raha hoon; ek baar solve kar do, " +
            "session yaad rahega aur kaam wahi se aage badhega."

    // ---- 3) Bade-akshar bujurg mode ----
    const val BADE_AKSHAR_SCALE: Float = 1.35f

    fun fontScale(badeAksharOn: Boolean): Float =
        if (badeAksharOn) BADE_AKSHAR_SCALE else 1.0f

    fun badeAksharLine(on: Boolean): String = if (on)
        "Bade-akshar mode ON hai bhai — poori screen ke akshar " +
            "bade dikhenge, type karna zaruri nahi, bol kar bhi " +
            "kaam hoga."
    else
        "Bade-akshar mode band hai bhai — akshar aam size ke " +
            "dikhenge."

    // ---- 2) Ek-kaam cancel: line + seema saaf ----
    fun cancelLine(running: Boolean): String = if (running)
        "Chalta kaam rok raha hoon bhai. Sach seema: apne system me " +
            "ek kaam alag se cancel nahi hota, killAll hi hai — " +
            "isliye saari Brain lane band hongi aur dusra Brain " +
            "kaam bhi ruk jayega. Dobara bolne par naya kaam " +
            "shuru hoga."
    else
        "queue me khada kaam cancel kar diya bhai — chalta " +
            "kaam waise hi chalega, ye wala nahi chalega."

    fun cancelledFailureLine(label: String): String =
        "Kaam roka gaya bhai ($label) — tumne rokne ko kaha " +
            "tha, isliye band kar diya. Dobara chahiye to phir " +
            "bolo, naya shuru kar dunga."

    // ---- 4) Quota / restrict pehchan ----
    enum class FailKind { QUOTA, RESTRICT, OTHER }

    fun classify(code: String, wajah: String): FailKind {
        val c = code.trim().lowercase()
        val w = wajah.lowercase()
        val hay = "$c $w"
        val restrict = listOf(
            "account_restricted", "account restricted",
            "restricted", "suspended", "unusual activity",
            "verify your identity", "account disabled",
            "temporarily blocked", "access blocked"
        ).any { hay.contains(it) }
        if (restrict) return FailKind.RESTRICT
        val quota = listOf(
            "quota", "rate limit", "rate_limit", "too many requests",
            "limit reached", "usage limit", "credits exhausted",
            "out of credits", "daily limit"
        ).any { hay.contains(it) }
        if (quota) return FailKind.QUOTA
        return FailKind.OTHER
    }

    /** Dusra rasta kaam-anusar — jo user sach me kar sakta hai. */
    fun dusraRasta(work: BrainWork, kind: FailKind): String =
        when (kind) {
            FailKind.QUOTA -> when (work) {
                BrainWork.VIDEO, BrainWork.IMAGE ->
                    "Dusra rasta: kuch ghante baad dobara bolo " +
                        "(muft seema phir khulti hai), ya AI Brain " +
                        "me apni API key daal do to ye kaam key " +
                        "wale raste se turant hoga."
                else ->
                    "Dusra rasta: thodi der baad dobara bolo, ya " +
                        "AI Brain me apni API key daal do — phir " +
                        "jawab key wale raste se turant milega, " +
                        "muft seema ka intezaar nahi."
            }
            FailKind.RESTRICT ->
                "Dusra rasta: is account par baar-baar try nahi " +
                    "karunga (aur bigad sakta hai). Browser me " +
                    "account khol kar jo jaanch maange wo khud " +
                    "pura karo, ya dusra account signin karo, ya " +
                    "AI Brain me apni API key daal do."
            FailKind.OTHER -> ""
        }

    fun quotaRestrictLine(work: BrainWork, kind: FailKind): String =
        when (kind) {
            FailKind.QUOTA ->
                "Abhi muft seema (quota) khatm ho gayi hai bhai — " +
                    "ye meri galti nahi, free account ki seema hai. " +
                    dusraRasta(work, kind)
            FailKind.RESTRICT ->
                "Account par rok (restrict) lagi lagti hai bhai — " +
                    "site ne is account ko kuch der ke liye roka " +
                    "hai. " + dusraRasta(work, kind)
            FailKind.OTHER -> ""
        }
}
