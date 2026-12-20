package com.jarvis.autonomous.agent

/**
 * 2.3.2 D-7/D-2: safety gate sirf model ka text padhta tha —
 * TAP_NODE/TAP_XY par asal button ka label gate ko dikhta hi
 * nahi tha. Model text me "pay" na likhe aur risk=safe bol de,
 * to "Pay Now" button bina confirm dab sakta tha. Ab gate
 * asal label (node text/contentDesc, ya XY ke neeche wala
 * element) bhi classify karta hai — strong keyword label se
 * bhi khada hota hai, declaration use ghata nahi sakti.
 * Pure Kotlin — label nikaalna engine/accessibility ka kaam.
 */
object GateLabel232 {

    /**
     * Decision text + asal button label, dono classify karke
     * sabse tez (strong pehle) classification model declaration
     * se combine hoti hai.
     */
    fun combinedRisk(
        decisionText: String,
        appName: String,
        contact: String,
        buttonLabel: String,
        declaredRisk: String,
        deleteScope: String
    ): RiskGuard.CombinedRisk {
        val fromDecision = RiskGuard.classify(
            "$decisionText $appName $contact")
        val fromLabel = if (buttonLabel.isBlank()) fromDecision
            else RiskGuard.classify(buttonLabel)
        val keyword = when {
            fromLabel.strength == RiskGuard.Strength.STRONG -> fromLabel
            fromDecision.strength == RiskGuard.Strength.STRONG ->
                fromDecision
            fromLabel.strength == RiskGuard.Strength.WEAK -> fromLabel
            else -> fromDecision
        }
        return RiskGuard.combine(keyword, declaredRisk, deleteScope)
    }

    /**
     * Hamesha-confirm wale action (gate ka seedha hisaab,
     * D-2 direct test ke liye ek jagah). Pref/mode se band
     * nahi hote.
     */
    fun isSensitiveAction(action: String): Boolean = action in setOf(
        "WHATSAPP_SEND", "REPLY_NOTIFICATION", "CALL",
        "FILE_WRITE", "FILE_COPY", "FILE_MOVE", "FILE_DELETE",
        "FILE_INSTALL_APK", "SMART_HOME"
    )
}
