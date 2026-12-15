package com.jarvis.autonomous.agent

/**
 * 2.0.6 — Brain.command workflow (guide S18) + decide sach (S7).
 * host_action_chahiye = phone ka kaam host karega; confirmation_chahiye
 * = sensitive, user ki haan par command(cmd, true). Dono state pehle
 * success maan kar khaali text ban jate the — ab saaf pehchan.
 */
object BrainCommandPolicy {

    data class HostAction(val action: String, val target: String)

    fun hostAction(result: Map<String, Any?>): HostAction? {
        val raw = result["host_action"] as? Map<*, *> ?: return null
        val action = (raw["action"] as? String)?.trim().orEmpty()
        val target = (raw["target"] as? String)?.trim().orEmpty()
        if (action.isBlank() && target.isBlank()) return null
        return HostAction(action, target)
    }

    fun isHostActionState(state: String): Boolean =
        state.trim().lowercase() in setOf("host_action_chahiye", "host_action")

    fun isConfirmationState(state: String): Boolean =
        state.trim().lowercase() in setOf("confirmation_chahiye", "confirmation")

    fun hostActionLine(host: HostAction): String =
        "Phone par ye kaam karna hai bhai: ${host.action}" +
            (if (host.target.isNotBlank()) " — ${host.target}" else "") + "."

    fun confirmationLine(text: String): String =
        (text.ifBlank { "Ye kaam sensitive hai bhai." }) +
            " Karun to 'haan karo' bolo, nahi to 'mat karo' bolo."

    /** Decide JSON {action,reason,needs_human}; na aaye to human_se_pucho sach. */
    data class Decision(val action: String, val reason: String, val needsHuman: Boolean)

    fun parseDecision(text: String): Decision {
        val t = text.trim()
        fun field(name: String): String =
            Regex("\"" + name + "\"\\s*:\\s*\"([^\"]*)\"").find(t)?.groupValues?.get(1)?.trim().orEmpty()
        val action = field("action")
        val reason = field("reason")
        val needsHuman = Regex("\"needs_human\"\\s*:\\s*true").containsMatchIn(t) ||
            action.equals("human_se_pucho", ignoreCase = true)
        if (action.isBlank()) {
            return Decision("human_se_pucho",
                "Faisla saaf nahi aaya, isliye tumse puchh raha hoon.", true)
        }
        return Decision(action, reason, needsHuman)
    }

    fun decisionLine(d: Decision): String =
        if (d.needsHuman || d.action == "human_se_pucho") {
            "Is par tumhara faisla chahiye bhai" +
                (if (d.reason.isNotBlank()) " — ${d.reason}" else "") + "."
        } else {
            "Faisla: ${d.action}" + (if (d.reason.isNotBlank()) " — ${d.reason}" else "") + "."
        }
}
