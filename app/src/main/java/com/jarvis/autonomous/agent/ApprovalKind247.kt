package com.jarvis.autonomous.agent

/** 2.4.7 R7 move-only: Engine se approval-kind pure helpers,
 * vyavhaar wahi. */
object ApprovalKind247 {
    fun kindLabel236(labels: String, paymentPrompt: Boolean) =
        if (paymentPrompt || Regex("\\b(pay|buy|payment|order|kharido|₹)\\b")
                .containsMatchIn(labels.lowercase()) || "₹" in labels)
            ApprovalGate.Kind.MONEY else ApprovalGate.Kind.DELETE

    fun amount236(argsJson: String, kisko: String): String? {
        val src = "$argsJson $kisko"
        return Regex("(?:₹|rs\\.?|rupaye?)\\s*([0-9][0-9,]{0,12})|" +
            "([0-9][0-9,]{0,12})\\s*(?:₹|rupaye?)",
            RegexOption.IGNORE_CASE).find(src)?.value?.take(24)
    }

    fun kindForGoal236(goal: String): ApprovalGate.Kind {
        val g = goal.lowercase()
        return when {
            Regex("\\b(paisa|payment|upi|pay|kharid|kharido|transfer|rupaye|buy|order)\\b").containsMatchIn(g) ->
                ApprovalGate.Kind.MONEY
            Regex("\\b(public|publish|post)\\b").containsMatchIn(g) ->
                ApprovalGate.Kind.PUBLIC
            Regex("\\b(delete|hatao|mitao)\\b").containsMatchIn(g) ->
                ApprovalGate.Kind.DELETE
            Regex("\\b(otp|password|pin|login)\\b").containsMatchIn(g) ->
                ApprovalGate.Kind.LOGIN
            else -> ApprovalGate.Kind.SEND
        }
    }

    fun hitLabelAt236(
        snap: com.jarvis.autonomous.service.ScreenSnapshot?, px: Int, py: Int,
    ): String = LiveHaathPolicy.hitLabel236(
        snap?.elements.orEmpty()
            .filter { px in it.bounds.left..it.bounds.right &&
                py in it.bounds.top..it.bounds.bottom }
            .map { (it.text.ifBlank { it.contentDesc }) to
                it.bounds.width().toLong() * it.bounds.height() })
}
