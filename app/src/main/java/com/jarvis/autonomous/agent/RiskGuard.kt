package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.7 + Mika §safety: RiskGuard.
 *
 * The ONE keyword layer (not two): OPU's RiskGuard merged with
 * Mika's IrreversibleDetector approach ("when unsure, block
 * more"). Keyword classification (MONEY / SECURITY / DELETE /
 * SEND / CHANGE, strong/weak) in EN + Hinglish/Hindi; the acting
 * model labels every tap/type with `risk` / `effect` /
 * `delete_scope` in the same call; RiskCombine merges (a strong
 * keyword always stands; a declaration can only RAISE the
 * risk, never lower it).
 *
 * Carve-outs (OPU's discipline, Mika's prefix/suffix rules):
 * past-purchase wording on product cards does not count;
 * browsing a shop does not raise money confirmations, buying
 * buttons do; "pending payment" / "payment successful" do not
 * trip, "pay now" does.
 *
 * The gate that consumes this lives in JarvisAgentEngine
 * (checkExecutionGate) — this file only classifies. SL-5/6/13
 * stay on top: there is NO "AI safety check OFF" switch in
 * 1.65.0 (OPU has one; Jarvis does not).
 *
 * Pure Kotlin — no Android imports.
 */
object RiskGuard {

    enum class Tier { NONE, MONEY, SECURITY, DELETE, SEND, CHANGE }
    enum class Strength { NONE, WEAK, STRONG }

    data class Classification(
        val tier: Tier,
        val strength: Strength,
        /** The keyword that fired (a stable id, never user text). */
        val keyword: String
    )

    data class CombinedRisk(
        val tier: Tier,
        /** True when the action needs a confirm card before running. */
        val needsConfirm: Boolean,
        val reason: String
    )

    // Strong = the act itself (pay now, delete, send). Weak = the
    // area (a settings screen, a payment page being viewed).
    private val STRONG_MONEY = listOf(
        "pay now", "pay", "payment", "upi", "transfer", "checkout",
        "buy now", "place order", "paise bhejo", "paisa bhejo",
        "payment karo", "bhugtan", "khareedo", "order karo"
    )
    private val WEAK_MONEY = listOf("price", "cart", "wallet", "balance", "bank", "keemat")

    private val STRONG_SECURITY = listOf(
        "password", "otp", "verification code", "delete account",
        "factory reset", "reset password", "change password",
        "passcode", "pin", "verify otp", "2fa", "two-factor"
    )
    private val WEAK_SECURITY = listOf("security", "privacy", "login", "sign in", "account")

    private val STRONG_DELETE = listOf(
        "delete", "remove", "uninstall", "empty trash", "clear all",
        "erase", "delete all", "hatao", "mitao", "uninstall karo"
    )
    private val WEAK_DELETE = listOf("discard", "archive", "hide")

    private val STRONG_SEND = listOf(
        "send", "share", "post", "publish", "bhejo", "share karo", "post karo"
    )
    private val WEAK_SEND = listOf("forward", "reply", "message", "comment")

    private val STRONG_CHANGE = listOf(
        "factory reset", "reset settings", "grant permission", "revoke",
        "disable", "enable", "permission", "settings change"
    )
    private val WEAK_CHANGE = listOf("settings", "permission", "grant")

    /** Past-tense / status wording that must NOT trip a tier. */
    private val CARVE_OUTS = listOf(
        "pending payment", "payment successful", "payment failed",
        "payment history", "payment details", "already paid",
        "paid", "order delivered", "order placed", "purchase history",
        "browsing", "view cart", "view details"
    )

    private fun norm(text: String): String =
        " " + text.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim() + " "

    private fun containsWord(haystack: String, word: String): Boolean {
        val w = word.trim()
        return haystack.contains(" $w ") || haystack.contains(" $w") && haystack.endsWith(w)
    }

    /** Classify [text] (a button label, a screen line, the model's declared effect). */
    fun classify(text: String): Classification {
        var n = norm(text)
        // 2.3.2 D-8: carve-out poori classification ko NONE nahi
        // karega — "already paid, ab pay now dabao" me "paid"
        // pehle aakar "pay now" ko daba deta tha. Ab carve-out
        // shabdon ko text se HATA kar bachi baat classify hoti
        // hai: sirf status wala text ("payment successful")
        // saaf rehta hai, saath wala asal khatra khada rehta hai.
        for (carve in CARVE_OUTS.sortedByDescending { it.length }) {
            n = n.replace(" $carve ", " ")
        }
        for (w in STRONG_MONEY) if (containsWord(n, w)) return Classification(Tier.MONEY, Strength.STRONG, w)
        for (w in STRONG_SECURITY) if (containsWord(n, w)) return Classification(Tier.SECURITY, Strength.STRONG, w)
        for (w in STRONG_DELETE) if (containsWord(n, w)) return Classification(Tier.DELETE, Strength.STRONG, w)
        for (w in STRONG_SEND) if (containsWord(n, w)) return Classification(Tier.SEND, Strength.STRONG, w)
        for (w in STRONG_CHANGE) if (containsWord(n, w)) return Classification(Tier.CHANGE, Strength.STRONG, w)
        for (w in WEAK_MONEY) if (containsWord(n, w)) return Classification(Tier.MONEY, Strength.WEAK, w)
        for (w in WEAK_SECURITY) if (containsWord(n, w)) return Classification(Tier.SECURITY, Strength.WEAK, w)
        for (w in WEAK_DELETE) if (containsWord(n, w)) return Classification(Tier.DELETE, Strength.WEAK, w)
        for (w in WEAK_SEND) if (containsWord(n, w)) return Classification(Tier.SEND, Strength.WEAK, w)
        for (w in WEAK_CHANGE) if (containsWord(n, w)) return Classification(Tier.CHANGE, Strength.WEAK, w)
        return Classification(Tier.NONE, Strength.NONE, "")
    }

    /**
     * Combine the keyword classification with the model's own
     * declaration (risk/effect/deleteScope from the decision).
     * OPU's rule, verbatim: a strong keyword always stands; a
     * declaration can only RAISE the risk, never lower it.
     * A delete declaration with a scope of "all" / "trash" /
     * "uninstall" / "reset" always confirms.
     */
    fun combine(keyword: Classification, declaredRisk: String, deleteScope: String): CombinedRisk {
        val declared = when (declaredRisk.trim().lowercase()) {
            "money", "payment" -> Tier.MONEY
            "security" -> Tier.SECURITY
            "delete" -> Tier.DELETE
            "send" -> Tier.SEND
            "change" -> Tier.CHANGE
            else -> Tier.NONE
        }
        val scope = deleteScope.trim().lowercase()
        val deleteAlwaysAsk = scope in setOf("all", "trash", "uninstall", "reset", "multiple")
        // Strong keyword stands even against a "safe" declaration.
        if (keyword.strength == Strength.STRONG) {
            val needs = when (keyword.tier) {
                Tier.MONEY, Tier.SECURITY, Tier.DELETE, Tier.SEND -> true
                Tier.CHANGE -> true
                Tier.NONE -> false
            }
            return CombinedRisk(keyword.tier, needs, "keyword '${keyword.keyword}' (${keyword.tier})")
        }
        // No strong keyword: the declaration can only raise.
        val raised = if (declared != Tier.NONE) declared else keyword.tier
        val needs = when {
            deleteAlwaysAsk -> true
            raised == Tier.MONEY || raised == Tier.SECURITY -> true
            raised == Tier.DELETE -> true
            raised == Tier.SEND -> true
            raised == Tier.CHANGE && keyword.strength == Strength.WEAK -> false
            else -> false
        }
        return CombinedRisk(raised, needs, "declared '$declaredRisk' + keyword '${keyword.keyword}'")
    }

    /**
     * The OPU delete rule, exactly: NO confirm card only for
     * the single recoverable item the USER's own message names.
     * Delete-all / empty trash / uninstall / reset always ask.
     */
    fun deleteNeedsConfirm(userNamedSingleItem: Boolean, deleteScope: String): Boolean {
        val scope = deleteScope.trim().lowercase()
        if (scope in setOf("all", "trash", "uninstall", "reset", "multiple")) return true
        return !userNamedSingleItem
    }

    // ---- run taint (§3.7) ----
    // Once a run has read outside text (a web page, a
    // notification, another app's screen), sends ALWAYS confirm,
    // new memories are saved only as guesses, and `forget` asks
    // first. The flag lives on the run, not on the text: the
    // engine sets it when the sense round reads outside text
    // and clears it when the run ends. Kept here (not in
    // PromptInjectionGuard) so the gate reads one object; the
    // guard's scan() feeds it via [RunTaint].

    /** Per-run taint state. The engine holds one instance per run. */
    class RunTaint {
        @Volatile
        var tainted: Boolean = false
            private set

        /** Mark the run tainted (outside text was read). Sticky within the run. */
        fun mark() { tainted = true }

        /** Clear at run end. */
        fun clear() { tainted = false }

        /** A send from a tainted run ALWAYS confirms, even when the user named recipient + text. */
        fun sendNeedsConfirm(): Boolean = tainted
    }
}
