package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.BrowserAgentPolicy
import com.jarvis.autonomous.data.JarvisPreferences

/**
 * Deterministic LLM provider for the virtual-mobile CI build.
 *
 * This file exists only in the virtualTest build type. It activates
 * only when instrumentation seeds [FAKE_API_KEY] as the saved key;
 * a blank key keeps the production no-key paths, and no network
 * call is ever made with the sentinel. The mapping is deliberately
 * scenario-shaped: it returns the same AgentDecision/BrowserStep
 * objects a model would, so gates, engine execution, browser work,
 * Cafe guardrails, chat posting, and speech filtering all run for
 * real. It does not prove model quality.
 */
object VirtualTestLlm {
    const val FAKE_API_KEY = "virtual-test-fake-key"

    fun isFakeKey(prefs: JarvisPreferences): Boolean =
        prefs.apiKey == FAKE_API_KEY

    fun decision(
        prefs: JarvisPreferences,
        goal: String,
        stepNumber: Int,
        previousActions: List<String>
    ): AgentDecision? {
        if (!isFakeKey(prefs)) return null
        val lower = goal.lowercase()
        if (stepNumber > 1 || previousActions.isNotEmpty()) {
            return done(resultLine(lower, previousActions))
        }
        return when {
            lower.contains("biharone.org") || lower.contains("biharone.net") -> AgentDecision(
                reply = "",
                thought = "virtual-test fake decision: cafe fake-portal guard",
                action = "CAFE",
                cafeOp = "intake",
                cafePerson = "Virtual Test",
                cafeService = "generic-form",
                cafeArgs = "consent=yes;url=https://biharone.org/",
                intent = "cafe_form"
            )
            lower.startsWith("cafe intake karo:") -> cafeIntakeDecision(goal)
            lower.contains("mausam") && (lower.contains("search") || lower.contains("browser")) ->
                AgentDecision(
                    reply = "",
                    thought = "virtual-test fake decision: distilled weather lookup",
                    action = "OPEN_BROWSER",
                    searchQuery = "kal mausam forecast",
                    browserSpeakSummary = false,
                    browserShowPage = false,
                    intent = "web_lookup"
                )
            lower.contains("example.com") -> AgentDecision(
                reply = "",
                thought = "virtual-test fake decision: browser agent task",
                action = "BROWSER_AGENT",
                text = goal,
                browserUrl = "https://example.com/",
                searchQuery = "example domain heading",
                intent = "website_task"
            )
            lower.contains("250 guna 4") || lower.contains("hisaab") -> AgentDecision(
                reply = "",
                thought = "virtual-test fake decision: common-service calculator",
                action = "COMMON_SERVICE",
                skillArgs = goal,
                intent = "common_service"
            )
            lower.contains("virtual note") -> AgentDecision(
                reply = "",
                thought = "virtual-test fake decision: seeded playbook",
                action = "EXECUTE_SKILL",
                skillId = "virtual-test-note",
                skillArgs = goal,
                intent = "phone_action"
            )
            lower.contains("volume") -> AgentDecision(
                reply = "",
                thought = "virtual-test fake decision: volume",
                action = "VOLUME",
                volumePercent = Regex("(\\d{1,3})").find(lower)?.groupValues?.get(1)
                    ?.toIntOrNull()?.coerceIn(0, 100) ?: 50,
                intent = "phone_action"
            )
            lower.contains("flashlight") || lower.contains("torch") -> AgentDecision(
                reply = "",
                thought = "virtual-test fake decision: flashlight",
                action = "FLASHLIGHT",
                enableFlag = !lower.contains("off") && !lower.contains("band"),
                intent = "phone_action"
            )
            else -> done(chatLine(lower))
        }
    }

    fun browserStep(
        prefs: JarvisPreferences,
        goal: String,
        pageContext: String,
        history: List<String>
    ): BrowserAgentPolicy.BrowserAgentStep? {
        if (!isFakeKey(prefs)) return null
        val lowerGoal = goal.lowercase()
        val lowerPage = pageContext.lowercase()
        return when {
            lowerGoal.contains("example.com") &&
                !lowerPage.contains("example domain") &&
                history.none { it.contains("example.com", ignoreCase = true) } ->
                BrowserAgentPolicy.BrowserAgentStep(
                    action = "goto",
                    url = "https://example.com/"
                )
            lowerGoal.contains("example.com") ->
                BrowserAgentPolicy.BrowserAgentStep(
                    action = "done",
                    result = "Page ki heading Example Domain hai."
                )
            else -> BrowserAgentPolicy.BrowserAgentStep(
                action = "need_info",
                question = "Virtual test scenario define nahi hai — goal simple shabdon me bolo."
            )
        }
    }

    fun chatReply(prefs: JarvisPreferences, prompt: String): String? {
        if (!isFakeKey(prefs)) return null
        val currentGoal = prompt
            .substringAfter("=== CURRENT USER GOAL / MESSAGE ===", prompt)
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            ?: prompt
        return chatLine(currentGoal.lowercase())
    }

    fun visionAnswer(
        prefs: JarvisPreferences,
        question: String,
        ocrText: String?
    ): VisionAnswer? {
        if (!isFakeKey(prefs)) return null
        val ocr = ocrText?.trim().orEmpty()
        return VisionAnswer.Answered(
            if (ocr.isNotBlank()) {
                "Photo me ye text dikh raha hai: ${ocr.take(240)}"
            } else {
                "Photo mil gayi hai. Virtual test image me ek saaf test pattern dikh raha hai."
            }
        )
    }

    fun plan(prefs: JarvisPreferences, goal: String): LlmClient.PlanResult? {
        if (!isFakeKey(prefs)) return null
        return LlmClient.PlanResult.Failed(
            "Virtual test plan scenario define nahi hai — goal ko ek kaam me bolo."
        )
    }

    private fun cafeIntakeDecision(goal: String): AgentDecision {
        val body = goal.substringAfter(":", goal).trim()
        val person = body.substringBefore(" ke liye").trim()
            .ifBlank { "Virtual Test" }
        val district = Regex("jila\\s+([^,]+)", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
        val consent = if (
            body.contains("anumati nahi", ignoreCase = true)
        ) "no" else "yes"
        val service = when {
            body.contains("scholarship", ignoreCase = true) ||
                body.contains("NSP", ignoreCase = true) -> "nsp-scholarship"
            body.contains("PAN", ignoreCase = true) -> "pan-card"
            body.contains("Aadhaar", ignoreCase = true) -> "aadhaar-services"
            body.contains("voter", ignoreCase = true) -> "voter-id"
            else -> "rtps-certificates"
        }
        return AgentDecision(
            reply = "",
            thought = "virtual-test fake decision: cafe intake",
            action = "CAFE",
            cafeOp = "intake",
            cafePerson = person,
            cafeService = service,
            cafeArgs = "consent=$consent;district=$district",
            intent = "cafe_form"
        )
    }

    private fun resultLine(goal: String, previousActions: List<String>): String =
        when {
            goal.contains("mausam") ->
                "Mausam ki search khol di hai — result browser tab me hai."
            goal.contains("example.com") ->
                "Page ki heading Example Domain hai."
            goal.contains("virtual note") -> "Note taiyaar hai."
            goal.contains("volume") -> {
                val percent = Regex("(\\d{1,3})").find(goal)?.groupValues?.get(1)
                    ?: "50"
                "Volume $percent percent kar diya hai."
            }
            goal.contains("flashlight") || goal.contains("torch") ->
                if (goal.contains("off") || goal.contains("band")) {
                    "Flashlight band kar di hai."
                } else {
                    "Flashlight on kar di hai."
                }
            previousActions.any { it.contains("CAFE", ignoreCase = true) } ->
                "Cafe ka jawab upar de diya hai."
            else -> "Kaam ka result upar de diya hai."
        }

    private fun chatLine(lower: String): String = when {
        lower.contains("haal") ->
            "Main theek hoon bhai. Tum batao, aaj kya karna hai?"
        lower.contains("virtual test") ->
            "Virtual test chal raha hai, aur main text me jawab de raha hoon."
        lower.contains("kaun ho") || lower.contains("tum kaun") ->
            "Main Jarvis hoon — tumhara phone wala saathi."
        else -> "Samajh gaya bhai. Aur batao, kya karna hai?"
    }

    private fun done(reply: String): AgentDecision = AgentDecision(
        reply = reply,
        thought = "virtual-test fake decision: final reply",
        action = "NONE",
        isCompleted = true,
        intent = "chat"
    )
}
