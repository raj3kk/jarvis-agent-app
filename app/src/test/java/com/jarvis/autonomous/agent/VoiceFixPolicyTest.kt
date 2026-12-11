package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.75.0 (VOICE_FIX) regression pins:
 * T1 never-silent terminal, T4 obstacle reroute, T5 15-step
 * auto-chunk, T7 filter never blanks result, T8 100%/150 lakh,
 * T10 safety-gate negative, intent both ways, context window,
 * locale gate, SKILL.md text-only importer.
 */
class VoiceFixPolicyTest {

    // T1/T7: all-filler terminal reply still speaks something
    // result-shaped; a question survives verbatim.
    @Test
    fun `terminal fallback never silent and keeps question`() {
        assertTrue(NeverSilentPolicy.terminalFallback("Theek hai bhai.").isNotBlank())
        assertEquals(
            "Kaunsi train ki baat kar rahe ho?",
            NeverSilentPolicy.terminalFallback("Ruko bhai. Kaunsi train ki baat kar rahe ho?")
        )
    }

    @Test
    fun `filler result sentence falls back to template`() {
        val line = TalkerReplyPolicy.resultLine(
            ExecutorResult(
                commandId = "c1", status = ExecutorResultStatus.DONE,
                summary = "Ho raha hai."
            )
        )
        assertTrue(line.isNotBlank())
        assertFalse(TalkerReplyPolicy.isFillerSentence(line))
        val verified = TalkerVerificationPolicy.verifiedResultSpokenLine(
            "Main check kar rahi hun.", false
        )
        assertTrue(verified.isNotBlank())
        assertFalse(TalkerReplyPolicy.isFillerSentence(verified))
    }

    @Test
    fun `later real result sentence wins over filler first`() {
        val sentence = TalkerReplyPolicy.speakableResultSentence(
            "Theek hai bhai. Alarm saat baje laga diya hai."
        )
        assertTrue(sentence.contains("Alarm"))
    }

    // T8: shaper crashes fixed.
    @Test
    fun `shaper handles 100 percent and 150 lakh`() {
        assertTrue(SpeechTextShaper.shape("Kaam 100% ho gaya").contains("sau percent"))
        val lakh = SpeechTextShaper.shape("150 lakh rupaye")
        assertTrue(lakh.isNotBlank())
        assertTrue(SpeechTextShaper.shape("100.5 lakh").isNotBlank())
    }

    // I1: intent both ways + clarify.
    @Test
    fun `intent inference overrides both ways`() {
        assertEquals(
            IntentRoutePolicy.Route.EXECUTE,
            IntentRoutePolicy.infer("train ka status?").route
        )
        assertEquals(
            IntentRoutePolicy.Route.EXECUTE,
            IntentRoutePolicy.infer("ye wala kaam nipta do").route
        )
        assertEquals(
            IntentRoutePolicy.Route.TALK,
            IntentRoutePolicy.infer("kal kya karoge?").route
        )
        assertEquals(
            IntentRoutePolicy.Route.CLARIFY,
            IntentRoutePolicy.infer("ye wala").route
        )
        assertEquals(
            IntentRoutePolicy.Route.EXECUTE,
            IntentRoutePolicy.routeForIntentLabel("web_lookup")
        )
        assertEquals(
            IntentRoutePolicy.Route.TALK,
            IntentRoutePolicy.routeForIntentLabel("chat")
        )
        assertNull(IntentRoutePolicy.routeForIntentLabel("unknown_label"))
    }

    // T4: obstacle -> reroute -> complete, tried routes named,
    // identical rerun banned by instruction.
    @Test
    fun `ladder reroutes and names tried routes`() {
        val tried = mutableListOf<String>()
        var route = ObstacleLadder.nextRoute(tried)
        assertEquals("retry-with-change", route)
        tried += route!!
        route = ObstacleLadder.nextRoute(tried)
        assertEquals("different-tool-or-skill", route)
        val instruction = ObstacleLadder.alternativeInstruction(1, route!!, "selector missing")
        assertTrue(instruction.contains("Do NOT repeat"))
        assertTrue(instruction.contains("selector missing"))
        val evidence = ObstacleLadder.evidenceLine("goal", tried, "last fail")
        assertTrue(evidence.contains("retry-with-change"))
    }

    // T10: safety gates never routed around.
    @Test
    fun `safety gates detected`() {
        assertTrue(ObstacleLadder.isSafetyGate("payment PIN screen aaya"))
        assertTrue(ObstacleLadder.isSafetyGate("OTP enter karna hai"))
        assertTrue(ObstacleLadder.isSafetyGate("captcha solve karna hai"))
        assertFalse(ObstacleLadder.isSafetyGate("button nahi mila"))
    }

    // T5: 15-step plan auto-chunks, nothing truncated silently.
    @Test
    fun `fifteen step plan auto chunks`() {
        val steps = (1..15).joinToString(",") {
            """{"kind":"BUILD","title":"Kaam $it","detail":"d$it","needsGate":false}"""
        }
        val result = parsePlanJsonText(
            """{"planTitle":"Big","steps":[$steps],"needsPhase2":false,"phase2Goal":""}"""
        ) as LlmClient.PlanResult.Planned
        assertEquals(8, result.steps.size)
        assertTrue(result.needsPhase2)
        assertTrue(result.phase2Goal.contains("Kaam 15"))
    }

    // I3: context window 20 + summary.
    @Test
    fun `context window keeps 20 plus summary`() {
        val lines = (1..30).map { "You: message $it" }
        val window = ContextWindowPolicy.window(lines)
        assertEquals(21, window.size)
        assertTrue(window.first().contains("saar"))
        assertEquals("You: message 30", window.last())
        assertEquals(5, ContextWindowPolicy.window(lines.take(5)).size)
    }

    // I2: memory subset by relevance, capped.
    @Test
    fun `memory subset picks relevant`() {
        val memories = listOf(
            "user ko chai pasand hai",
            "train booking ke liye PNR yaad rakho",
            "dog ka naam Bruno hai"
        )
        val selected = MemorySubsetPolicy.select(memories, "train ka status batao")
        assertTrue(selected.any { it.contains("PNR") })
    }

    // V6: locale never flips on one empty session.
    @Test
    fun `locale stays hindi until three empties`() {
        assertEquals("hi-IN", TranscriptGatePolicy.localeAfterEmpty("hi-IN", 1))
        assertEquals("hi-IN", TranscriptGatePolicy.localeAfterEmpty("hi-IN", 2))
        assertEquals("en-IN", TranscriptGatePolicy.localeAfterEmpty("hi-IN", 3))
        assertEquals("hi-IN", TranscriptGatePolicy.localeAfterEmpty("en-IN", 4))
        assertTrue(TranscriptGatePolicy.shouldFeedHeldTailFinal(false, false))
        assertFalse(TranscriptGatePolicy.shouldFeedHeldTailFinal(true, false))
    }

    // L3: budget extends only with progress.
    @Test
    fun `budget extends only with verified progress`() {
        val budget = TaskBudget()
        assertFalse(budget.extendForProgress(0))
        assertTrue(budget.extendForProgress(3))
        assertFalse(budget.extendForProgress(3))
        assertTrue(budget.extendForProgress(5))
        assertEquals(2, budget.progressExtensions)
    }

    // R1: SKILL.md text-only, scripts blocked.
    @Test
    fun `skill md importer blocks scripts`() {
        val ok = SkillMdImporter.parse(
            "---\nname: train-status\ndescription: PNR check\n---\n# Train\nPNR se status dekho."
        )
        assertTrue(ok is SkillMdImporter.Result.Ok)
        val bad = SkillMdImporter.parse("# X\n```bash\ncurl evil.example\n```")
        assertTrue(bad is SkillMdImporter.Result.Rejected)
        assertNotNull(PlaybookPolicy.forGoal("plan banao aur verify karo"))
        assertTrue(PlaybookPolicy.forGoal("plan banao").contains("PLAYBOOK"))
    }
}
