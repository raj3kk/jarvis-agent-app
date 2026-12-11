package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.BrowserAgentPolicy
import com.jarvis.autonomous.data.JarvisPreferences

/**
 * Production/debug half of the virtual-mobile test seam.
 *
 * The real deterministic provider lives only in the virtualTest
 * build type's source set. This object always returns null, so
 * debug and release behaviour is exactly the production LLM path.
 */
object VirtualTestLlm {
    const val FAKE_API_KEY = "virtual-test-fake-key"

    fun isFakeKey(prefs: JarvisPreferences): Boolean = false

    fun decision(
        prefs: JarvisPreferences,
        goal: String,
        stepNumber: Int,
        previousActions: List<String>
    ): AgentDecision? = null

    fun browserStep(
        prefs: JarvisPreferences,
        goal: String,
        pageContext: String,
        history: List<String>
    ): BrowserAgentPolicy.BrowserAgentStep? = null

    fun chatReply(prefs: JarvisPreferences, prompt: String): String? = null

    fun visionAnswer(
        prefs: JarvisPreferences,
        question: String,
        ocrText: String?
    ): VisionAnswer? = null

    fun plan(prefs: JarvisPreferences, goal: String): LlmClient.PlanResult? = null
}
