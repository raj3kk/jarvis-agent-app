package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.AiProvider

/**
 * 1.34.0-PRO (vc 79) — Model router (design §4, BROWSER_MULTITASK_DESIGN_2026-12-06).
 *
 * Pure function `(workKind, provider) -> model`, unit-testable with
 * zero Android imports (same pattern as TaskBudget). The router
 * switches models WITHIN the active provider's candidate chain ONLY
 * — the phone holds one active provider + one saved api_key, and
 * the hub Groq key is admin session-only, never on the phone (§4.1).
 * There is NO cross-provider switching in 1.34.0 (§4.3 rule 6):
 * when a provider switch would have helped, the caller posts one
 * chat line ([providerSwitchHint]) instead of silently having no
 * backup.
 *
 * Routing table (§4.2):
 * - fast (chat / trivial / search-answer ranking): Gemini
 *   gemini-3.5-flash-lite, Groq openai/gpt-oss-20b, OpenAI
 *   gpt-4o-mini, OpenRouter google/gemini-3.5-flash-lite.
 * - strong (multi-step browser plan / DOM extraction / next-step
 *   inference / pattern matching): Gemini gemini-3.8-flash, Groq
 *   openai/gpt-oss-120b, OpenAI gpt-4.1-mini, OpenRouter
 *   google/gemini-3.8-flash.
 * - streaming chat fallback stays the existing hardcoded
 *   gemini-3.1-flash-lite ([STREAMING_FALLBACK_MODEL]) — keep.
 *
 * Switch rules (§4.3): on 429/5xx/timeout the existing LlmClient
 * retry loop walks the provider's candidate chain (kept — the
 * router only changes WHICH model is tried first for the work
 * kind). On repeated strong-model failure for one work kind, fall
 * back to the fast model with a simpler prompt ([degradedModel]).
 * If all candidates fail, the task PARKS with the honest failure
 * line. Budget guard: strong calls count against the task budget
 * (20 calls/task) and extraction re-tries are capped at 2/step
 * ([EXTRACTION_RETRIES_PER_STEP], matches FIX_ATTEMPTS_PER_UNIT).
 */
enum class WorkKind {
    /** Chat / trivial / classification / status. */
    CHAT,
    /** Search-answer ranking + grounded composition. */
    SEARCH_RANK,
    /** Multi-step browser plan. */
    BROWSER_PLAN,
    /** DOM extraction / filtering. */
    DOM_EXTRACT,
    /** Next-step inference on resume. */
    NEXT_STEP,
    /** Pattern matching. */
    PATTERN_MATCH
}

object ModelRouter {
    /** Existing streaming-chat fallback model — hardcoded path, keep (§4.2). */
    const val STREAMING_FALLBACK_MODEL = "gemini-3.1-flash-lite"

    /** Extraction re-tries per step (§4.3 rule 5) — matches TaskBudget FIX_ATTEMPTS_PER_UNIT. */
    const val EXTRACTION_RETRIES_PER_STEP = 2

    /** Fast model per provider (§4.2). */
    fun fastModel(provider: AiProvider): String = when (provider) {
        AiProvider.GEMINI -> "gemini-3.5-flash-lite"
        AiProvider.GROQ -> "openai/gpt-oss-20b"
        AiProvider.OPENAI -> "gpt-4o-mini"
        AiProvider.OPENROUTER -> "google/gemini-3.5-flash-lite"
    }

    /** Strong model per provider (§4.2). */
    fun strongModel(provider: AiProvider): String = when (provider) {
        AiProvider.GEMINI -> "gemini-3.8-flash"
        AiProvider.GROQ -> "openai/gpt-oss-120b"
        AiProvider.OPENAI -> "gpt-4.1-mini"
        AiProvider.OPENROUTER -> "google/gemini-3.8-flash"
    }

    /** True when [kind] needs the strong model (§4.2). */
    fun needsStrongModel(kind: WorkKind): Boolean = when (kind) {
        WorkKind.CHAT, WorkKind.SEARCH_RANK -> false
        WorkKind.BROWSER_PLAN, WorkKind.DOM_EXTRACT,
        WorkKind.NEXT_STEP, WorkKind.PATTERN_MATCH -> true
    }

    /** The model for one call, chosen by work kind (§4.3 rule 1). */
    fun modelFor(kind: WorkKind, provider: AiProvider): String =
        if (needsStrongModel(kind)) strongModel(provider) else fastModel(provider)

    /**
     * Strong→fast degradation (§4.3 rule 3): on repeated failure
     * of the strong model for one work kind, use the fast model
     * with a simpler prompt. Degraded but never stalled. This is
     * the fast model for the SAME provider — never another
     * provider's model.
     */
    fun degradedModel(kind: WorkKind, provider: AiProvider): String =
        fastModel(provider)

    /** True when [model] is the strong model for [provider]. */
    fun isStrongModel(model: String, provider: AiProvider): Boolean =
        model.trim().removePrefix("models/") == strongModel(provider)

    /**
     * Full first-try candidate list for a call: the routed model
     * first, then the provider's configured fallbacks, deduped.
     * The LlmClient retry loop walks this list on 429/5xx/timeout
     * (§4.3 rule 2). [savedModelName] is prefs.modelName — the
     * user's saved override stays in the chain after the routed
     * model so a user-chosen model is never silently dropped.
     */
    fun candidateChain(
        kind: WorkKind,
        provider: AiProvider,
        savedModelName: String
    ): List<String> {
        val first = modelFor(kind, provider)
        return (listOf(first, savedModelName.trim().removePrefix("models/")) +
            provider.fallbackModels)
            .map { it.trim().removePrefix("models/") }
            .filter { it.isNotBlank() }
            .distinct()
    }

    /**
     * The one chat line when a provider switch would have helped
     * (§4.3 rule 6): names the missing backup key, never invents
     * a key or a provider. 1.34.0 has no per-provider key vault —
     * the user saves the Groq key in the AI Brain tab if they
     * want Groq as a live fallback.
     */
    fun providerSwitchHint(currentProvider: AiProvider): String =
        if (currentProvider == AiProvider.GROQ) {
            "Gemini key save karo to backup model milega."
        } else {
            "Groq key save karo to backup model milega."
        }
}
