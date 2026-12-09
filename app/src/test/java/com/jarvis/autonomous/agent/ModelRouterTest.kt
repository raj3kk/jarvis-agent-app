package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.AiProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.34.0-PRO — ModelRouter tests (design §4.2 table + §4.3 rules).
 * M11 pins the strong→fast degradation shape here (the phone check
 * proves the live behaviour; this test pins the routing math).
 */
class ModelRouterTest {

    @Test
    fun `fast model per provider matches the routing table`() {
        assertEquals("gemini-3.5-flash-lite", ModelRouter.fastModel(AiProvider.GEMINI))
        assertEquals("openai/gpt-oss-20b", ModelRouter.fastModel(AiProvider.GROQ))
        assertEquals("gpt-4o-mini", ModelRouter.fastModel(AiProvider.OPENAI))
        assertEquals("google/gemini-3.5-flash-lite", ModelRouter.fastModel(AiProvider.OPENROUTER))
    }

    @Test
    fun `strong model per provider matches the routing table`() {
        assertEquals("gemini-3.8-flash", ModelRouter.strongModel(AiProvider.GEMINI))
        assertEquals("openai/gpt-oss-120b", ModelRouter.strongModel(AiProvider.GROQ))
        assertEquals("gpt-4.1-mini", ModelRouter.strongModel(AiProvider.OPENAI))
        assertEquals("google/gemini-3.8-flash", ModelRouter.strongModel(AiProvider.OPENROUTER))
    }

    @Test
    fun `chat and search ranking use the fast model`() {
        assertEquals("gemini-3.5-flash-lite", ModelRouter.modelFor(WorkKind.CHAT, AiProvider.GEMINI))
        assertEquals("gemini-3.5-flash-lite", ModelRouter.modelFor(WorkKind.SEARCH_RANK, AiProvider.GEMINI))
        assertEquals("openai/gpt-oss-20b", ModelRouter.modelFor(WorkKind.CHAT, AiProvider.GROQ))
        assertEquals("gpt-4o-mini", ModelRouter.modelFor(WorkKind.SEARCH_RANK, AiProvider.OPENAI))
    }

    @Test
    fun `browser plan extraction next-step and pattern matching use the strong model`() {
        assertEquals("gemini-3.8-flash", ModelRouter.modelFor(WorkKind.BROWSER_PLAN, AiProvider.GEMINI))
        assertEquals("gemini-3.8-flash", ModelRouter.modelFor(WorkKind.DOM_EXTRACT, AiProvider.GEMINI))
        assertEquals("gemini-3.8-flash", ModelRouter.modelFor(WorkKind.NEXT_STEP, AiProvider.GEMINI))
        assertEquals("gemini-3.8-flash", ModelRouter.modelFor(WorkKind.PATTERN_MATCH, AiProvider.GEMINI))
        assertEquals("openai/gpt-oss-120b", ModelRouter.modelFor(WorkKind.BROWSER_PLAN, AiProvider.GROQ))
        assertEquals("gpt-4.1-mini", ModelRouter.modelFor(WorkKind.DOM_EXTRACT, AiProvider.OPENAI))
    }

    @Test
    fun `strong to fast degradation stays inside the same provider`() {
        // M11: repeated strong-model failure degrades to fast, never stalls, never switches provider.
        assertEquals("gemini-3.5-flash-lite", ModelRouter.degradedModel(WorkKind.BROWSER_PLAN, AiProvider.GEMINI))
        assertEquals("openai/gpt-oss-20b", ModelRouter.degradedModel(WorkKind.DOM_EXTRACT, AiProvider.GROQ))
        assertEquals("gpt-4o-mini", ModelRouter.degradedModel(WorkKind.NEXT_STEP, AiProvider.OPENAI))
        // The degraded model is never the strong model.
        for (provider in AiProvider.values()) {
            assertFalse(ModelRouter.isStrongModel(ModelRouter.degradedModel(WorkKind.BROWSER_PLAN, provider), provider))
        }
    }

    @Test
    fun `isStrongModel recognises the strong model with and without models prefix`() {
        assertTrue(ModelRouter.isStrongModel("gemini-3.8-flash", AiProvider.GEMINI))
        assertTrue(ModelRouter.isStrongModel("models/gemini-3.8-flash", AiProvider.GEMINI))
        assertFalse(ModelRouter.isStrongModel("gemini-3.5-flash-lite", AiProvider.GEMINI))
        assertFalse(ModelRouter.isStrongModel("openai/gpt-oss-20b", AiProvider.GROQ))
        assertTrue(ModelRouter.isStrongModel("openai/gpt-oss-120b", AiProvider.GROQ))
    }

    @Test
    fun `candidate chain starts with the routed model then saved model then fallbacks`() {
        val chain = ModelRouter.candidateChain(WorkKind.BROWSER_PLAN, AiProvider.GEMINI, "gemini-3.5-flash-lite")
        assertEquals("gemini-3.8-flash", chain.first())
        assertTrue(chain.contains("gemini-3.5-flash-lite"))
        assertTrue(chain.contains("gemini-3.1-flash-lite"))
        assertEquals(chain.size, chain.distinct().size)
        // A chat call starts with the fast model.
        assertEquals(
            "gemini-3.5-flash-lite",
            ModelRouter.candidateChain(WorkKind.CHAT, AiProvider.GEMINI, "gemini-3.5-flash-lite").first()
        )
    }

    @Test
    fun `streaming fallback model is kept as gemini-3-1-flash-lite`() {
        assertEquals("gemini-3.1-flash-lite", ModelRouter.STREAMING_FALLBACK_MODEL)
    }

    @Test
    fun `extraction retries are capped at 2 per step`() {
        assertEquals(2, ModelRouter.EXTRACTION_RETRIES_PER_STEP)
        assertEquals(TaskBudgetDefaults.FIX_ATTEMPTS_PER_UNIT, ModelRouter.EXTRACTION_RETRIES_PER_STEP)
    }

    @Test
    fun `provider switch hint names the missing backup key, never invents one`() {
        assertEquals("Groq key save karo to backup model milega.", ModelRouter.providerSwitchHint(AiProvider.GEMINI))
        assertEquals("Groq key save karo to backup model milega.", ModelRouter.providerSwitchHint(AiProvider.OPENAI))
        assertEquals("Gemini key save karo to backup model milega.", ModelRouter.providerSwitchHint(AiProvider.GROQ))
    }

    // ---- 1.36.19 (S-D/S-E): per-model timeout + BROWSER_STEP ----

    @Test
    fun `browser step routes fast (per-round agent step, not the multi-step plan)`() {
        assertEquals("gemini-3.5-flash-lite", ModelRouter.modelFor(WorkKind.BROWSER_STEP, AiProvider.GEMINI))
        assertEquals("openai/gpt-oss-20b", ModelRouter.modelFor(WorkKind.BROWSER_STEP, AiProvider.GROQ))
        assertEquals("gpt-4o-mini", ModelRouter.modelFor(WorkKind.BROWSER_STEP, AiProvider.OPENAI))
        assertFalse(ModelRouter.needsStrongModel(WorkKind.BROWSER_STEP))
        // The multi-step PLAN stays strong.
        assertTrue(ModelRouter.needsStrongModel(WorkKind.BROWSER_PLAN))
    }

    @Test
    fun `per-model timeout is 8s for non-final candidates`() {
        assertEquals(8_000L, ModelRouter.PER_MODEL_TIMEOUT_MS)
        // 3 candidates, 30s chain left: candidates 0 and 1 get 8s.
        assertEquals(8_000L, ModelRouter.perModelTimeoutMs(0, 3, 30_000L))
        assertEquals(8_000L, ModelRouter.perModelTimeoutMs(1, 3, 30_000L))
    }

    @Test
    fun `last candidate gets the remaining chain time`() {
        // A slow-but-working tail must still be able to answer.
        assertEquals(30_000L, ModelRouter.perModelTimeoutMs(2, 3, 30_000L))
        assertEquals(5_000L, ModelRouter.perModelTimeoutMs(0, 1, 5_000L))
    }

    @Test
    fun `per-model timeout never exceeds the remaining chain time`() {
        // 3s left in the chain: a non-final candidate gets 3s, not 8s.
        assertEquals(3_000L, ModelRouter.perModelTimeoutMs(0, 3, 3_000L))
        assertEquals(0L, ModelRouter.perModelTimeoutMs(0, 3, 0L))
    }

    @Test
    fun `streaming hedge delay is 2_5 seconds (shared with the decideNextStep hedge)`() {
        assertEquals(2_500L, ModelRouter.HEDGE_DELAY_MS)
    }
}
