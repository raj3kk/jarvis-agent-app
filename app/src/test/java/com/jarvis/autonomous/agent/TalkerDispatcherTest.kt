package com.jarvis.autonomous.agent

import com.jarvis.autonomous.agent.TalkerDispatcher.TalkerDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.8.0 (I2) — Talker dispatcher tests.
 * Pure JVM tests: the dispatcher has zero Android imports.
 *
 * The agent-mode keyword list MUST stay in sync with
 * JarvisAgentEngine.isAgentModeCommand (frozen trigger: GitHub /
 * Supabase / Vercel / deploy / "agent mode") — these tests pin it.
 */
class TalkerDispatcherTest {

    @Test
    fun cancelWinsOverEverything() {
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("stop", false))
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("ruk ja", false))
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("ruko", false))
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("cancel", false))
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("bas kar", false))
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("cancel karo ye kaam", false))
        assertEquals(TalkerDecision.CANCEL_TASK, TalkerDispatcher.classify("ruk ja, bas", true))
    }

    @Test
    fun statusQueryOnlyWhileWorkRuns() {
        assertEquals(TalkerDecision.STATUS_QUERY, TalkerDispatcher.classify("ho gaya?", true))
        assertEquals(TalkerDecision.STATUS_QUERY, TalkerDispatcher.classify("website ban gayi?", true))
        assertEquals(TalkerDecision.STATUS_QUERY, TalkerDispatcher.classify("kitna hua", true))
        assertEquals(TalkerDecision.STATUS_QUERY, TalkerDispatcher.classify("status kya hai", true))
        assertEquals(TalkerDecision.STATUS_QUERY, TalkerDispatcher.classify("kab tak hoga", true))
        // Same words with no running work are chat, not status.
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("ho gaya?", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("status kya hai", false))
    }

    @Test
    fun agentModeKeywordsRouteToPlan() {
        assertEquals(TalkerDecision.EXECUTE_PLAN, TalkerDispatcher.classify("github par push karo", false))
        assertEquals(TalkerDecision.EXECUTE_PLAN, TalkerDispatcher.classify("supabase tables banao", false))
        assertEquals(TalkerDecision.EXECUTE_PLAN, TalkerDispatcher.classify("vercel par deploy karo", false))
        assertEquals(TalkerDecision.EXECUTE_PLAN, TalkerDispatcher.classify("deploy kar do", false))
        assertEquals(TalkerDecision.EXECUTE_PLAN, TalkerDispatcher.classify("agent mode on karo", false))
    }

    @Test
    fun workVerbsRouteToLoop() {
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("ek website banao", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("mere dukaan ke liye site banado", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("youtube kholo", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("kuch dhoondho", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("ye file save karo", false))
    }

    @Test
    fun questionsStayTalkEvenWithVerbs() {
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("youtube kaise chalate hain", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("website kya hai", false))
        // NOTE: "deploy ka matlab kya hai" is EXECUTE_PLAN, not TALK —
        // the frozen agent-mode trigger ("deploy") is checked before
        // question markers, by design. A question without a trigger
        // word stays TALK:
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("website ka matlab kya hai", false))
    }

    @Test
    fun kaiseWithWorkVerbRoutesToLoop() {
        // F11 (1.28.0): "kaise + work verb" is a command, not a question.
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("website kaise banao", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("youtube kaise chalao", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("ye kaam kaise karo", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("photo kaise download karo", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("kaise kholo whatsapp", false))
    }

    @Test
    fun pureKaiseKyunQuestionsStayTalk() {
        // F11 (1.28.0): pure "kaise … hai/hota hai", "kyun",
        // "matlab" and "samjhao" stay TALK — no work verb in them.
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("website kaise banti hai", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("youtube kaise chalta hai", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("ye kyun nahi ho raha", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("iska matlab kya hai", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("mujhe samjhao ye kaise hota hai", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("kaise ho", false))
    }

    @Test
    fun plainChatStaysTalk() {
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("namaste, kaisa hai", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("aaj mausam kaisa hai", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("tum kaun ho", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("   ", false))
    }

    @Test
    fun transliteratedMatchTextRoutesDevanagari() {
        // Devanagari "गीथब" with a transliterated match text routes
        // to PLAN; without it the Latin verb still lands on LOOP
        // (safe direction — work, not chat — just not the plan path).
        assertEquals(
            TalkerDecision.EXECUTE_PLAN,
            TalkerDispatcher.classify("गीथब पर push karo", false, "github par push karo")
        )
        assertEquals(
            TalkerDecision.EXECUTE_LOOP,
            TalkerDispatcher.classify("गीथब पर push karo", false)
        )
    }

    @Test
    fun isStatusQuestionDetectsPatterns() {
        assertTrue(TalkerDispatcher.isStatusQuestion("ho gaya?"))
        assertTrue(TalkerDispatcher.isStatusQuestion("kitna bacha hai"))
        assertFalse(TalkerDispatcher.isStatusQuestion("ek website banao"))
        assertFalse(TalkerDispatcher.isStatusQuestion("namaste"))
    }

    // ---- 1.9.0 (v2) — explain-once / memory turns ----

    @Test
    fun explainOnceExtractsInstructionAfterTrigger() {
        assertEquals(
            "aage se pehle preview check karo",
            TalkerDispatcher.extractInstruction("yaad rakhna, aage se pehle preview check karo")
        )
        assertEquals(
            "deploy se pehle build verify karo",
            TalkerDispatcher.extractInstruction("aage se deploy se pehle build verify karo")
        )
        assertEquals(
            "pehle mujhse poochhna",
            TalkerDispatcher.extractInstruction("hamesha pehle mujhse poochhna")
        )
        assertTrue(TalkerDispatcher.isExplainOnceTurn("yaad rakhna, aage se pehle preview check karo"))
        assertTrue(TalkerDispatcher.isExplainOnceTurn("note kar lo, message bhejne se pehle naam poochho"))
    }

    @Test
    fun bareTriggerIsNotAnInstruction() {
        assertNull(TalkerDispatcher.extractInstruction("yaad rakhna"))
        assertFalse(TalkerDispatcher.isExplainOnceTurn("yaad rakhna"))
        assertTrue(TalkerDispatcher.isBareExplainOnceTurn("yaad rakhna"))
        assertFalse(TalkerDispatcher.isBareExplainOnceTurn("yaad rakhna, aage se preview check karo"))
    }

    @Test
    fun hameshaNeedsKarnaOrPoochh() {
        // "hamesha aisa hota hai" is chat, not a teaching turn.
        assertNull(TalkerDispatcher.extractInstruction("hamesha aisa hota hai"))
        assertFalse(TalkerDispatcher.isExplainOnceTurn("hamesha aisa hota hai"))
        assertEquals(
            "pehle preview check karna",
            TalkerDispatcher.extractInstruction("hamesha pehle preview check karna")
        )
    }

    @Test
    fun overLongInstructionOffersDocumentPath() {
        val long = "yaad rakhna " + "x".repeat(281)
        assertNull(TalkerDispatcher.extractInstruction(long))
        assertTrue(TalkerDispatcher.isLongExplainOnceTurn(long))
        assertFalse(TalkerDispatcher.isLongExplainOnceTurn("yaad rakhna, preview check karo"))
    }

    @Test
    fun listAndForgetTurns() {
        assertTrue(TalkerDispatcher.isListMemoryTurn("kya yaad rakha hai?"))
        assertTrue(TalkerDispatcher.isListMemoryTurn("kya kya yaad hai"))
        // "kya yaad hai" anywhere in the turn is a list turn.
        assertTrue(TalkerDispatcher.isListMemoryTurn("kya yaad hai tumhe"))
        assertFalse(TalkerDispatcher.isListMemoryTurn("yaad hai kya tumhe"))
        assertTrue(TalkerDispatcher.isForgetTurn("wo instruction bhool jao"))
        assertTrue(TalkerDispatcher.isForgetTurn("ye mat yaad rakhna"))
        assertFalse(TalkerDispatcher.isForgetTurn("yaad rakhna, preview check karo"))
        assertTrue(TalkerDispatcher.isForgetPatternTurn("wo tareeka bhool jao"))
        assertTrue(TalkerDispatcher.isForgetPatternTurn("seekha hua tareeka bhool jao"))
        assertFalse(TalkerDispatcher.isForgetPatternTurn("wo instruction bhool jao"))
    }

    @Test
    fun disableAndReenableTurns() {
        assertTrue(TalkerDispatcher.isDisablePatternTurn("ye tareeka mat use karo"))
        assertTrue(TalkerDispatcher.isDisablePatternTurn("dobara mat use karna"))
        assertTrue(TalkerDispatcher.isPermanentDisableTurn("dobara mat use karna"))
        assertFalse(TalkerDispatcher.isPermanentDisableTurn("ye tareeka mat use karo"))
        assertFalse(TalkerDispatcher.isDisablePatternTurn("wo tareeka bhool jao"))
        assertTrue(TalkerDispatcher.isReenablePatternTurn("seekha hua phir se use karo"))
        assertFalse(TalkerDispatcher.isReenablePatternTurn("phir se banao"))
    }

    // ---- 1.28.5 (W4) — "purana plan wapas lao" ----

    @Test
    fun restoreBakPlanTurnDetectsPhrases() {
        assertTrue(TalkerDispatcher.isRestoreBakPlanTurn("purana plan wapas lao"))
        assertTrue(TalkerDispatcher.isRestoreBakPlanTurn("purana plan wapas chahiye"))
        assertTrue(TalkerDispatcher.isRestoreBakPlanTurn("old plan wapas lao"))
        assertTrue(TalkerDispatcher.isRestoreBakPlanTurn("pichla plan wapas lao"))
        assertTrue(TalkerDispatcher.isRestoreBakPlanTurn("pehla wala plan wapas lao"))
    }

    @Test
    fun restoreBakPlanTurnRejectsQuestionsAndChat() {
        // Question-shaped turns are chat, not a restore.
        assertFalse(TalkerDispatcher.isRestoreBakPlanTurn("purana plan wapas kya hota hai"))
        assertFalse(TalkerDispatcher.isRestoreBakPlanTurn("purana plan wapas lao kaise"))
        assertFalse(TalkerDispatcher.isRestoreBakPlanTurn("aaj ka plan kya hai"))
        assertFalse(TalkerDispatcher.isRestoreBakPlanTurn("ek website banao"))
        assertFalse(TalkerDispatcher.isRestoreBakPlanTurn("namaste"))
    }

    // ---- 1.30.0 (A1) — "mere kaam" ----

    @Test
    fun myWorkTurnDetectsPhrases() {
        assertTrue(TalkerDispatcher.isMyWorkTurn("mere kaam dikhao"))
        assertTrue(TalkerDispatcher.isMyWorkTurn("mere kaam kya hain"))
        assertTrue(TalkerDispatcher.isMyWorkTurn("mere scheduled kaam"))
        assertTrue(TalkerDispatcher.isMyWorkTurn("mere reminders"))
        assertTrue(TalkerDispatcher.isMyWorkTurn("mere alarms"))
        assertTrue(TalkerDispatcher.isMyWorkTurn("kaam ki list"))
        assertTrue(TalkerDispatcher.isMyWorkTurn("mere kaam"))
    }

    @Test
    fun myWorkTurnRejectsChat() {
        // NO question-marker guard here by design ("mere kaam kya
        // hain" IS the view request) — but turns without any
        // "mere kaam" phrase stay chat.
        assertFalse(TalkerDispatcher.isMyWorkTurn("aaj kaam kaisa chal raha hai"))
        assertFalse(TalkerDispatcher.isMyWorkTurn("kaam karo"))
        assertFalse(TalkerDispatcher.isMyWorkTurn("namaste"))
        assertFalse(TalkerDispatcher.isMyWorkTurn(""))
    }

    // ---- 1.36.12 (A1) — "kro" is "karo" ----

    @Test
    fun kroSpellingRoutesToExecuteLoop() {
        // PDF turns (2026-12-08): all carry "kro", none carries
        // "karo" — before this fix they classified TALK and the
        // streamer refused them ("main direct login toh nahi kar
        // sakti"). They must reach the loop / browser agent.
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("flow99 p setup kro login kr k", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("tum kr sahi apne browser se kro", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("flow99 setup kro pura", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("us website p ja k login kro to pura setup v kr dena", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("ye form bharo kro", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("krde", false))
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("karde jaldi", false))
        // "karo" still routes the same way (no behaviour change).
        assertEquals(TalkerDecision.EXECUTE_LOOP, TalkerDispatcher.classify("flow99 p setup karo login kar k", false))
        // Pure chat stays chat — "kro" is a verb, so a turn that is
        // ONLY the verb is work, but a greeting is still chat.
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("aur bhai kya haal hai?", false))
        assertEquals(TalkerDecision.TALK, TalkerDispatcher.classify("hello jarvis", false))
    }

    @Test
    fun bareAffirmationIsOnlyTheVerb() {
        // A bare "kro" names no new command — it is an answer ("do
        // it") to whatever is pending. A turn with an object is NOT
        // bare, even when it is affirmative.
        assertTrue(TalkerDispatcher.isBareAffirmation("kro"))
        assertTrue(TalkerDispatcher.isBareAffirmation("karo"))
        assertTrue(TalkerDispatcher.isBareAffirmation("kar do"))
        assertTrue(TalkerDispatcher.isBareAffirmation("krde"))
        assertTrue(TalkerDispatcher.isBareAffirmation("haan kro"))
        assertTrue(TalkerDispatcher.isBareAffirmation("haan"))
        assertFalse(TalkerDispatcher.isBareAffirmation("flow99 setup kro"))
        assertFalse(TalkerDispatcher.isBareAffirmation("tum kr sahi apne browser se kro"))
        assertFalse(TalkerDispatcher.isBareAffirmation("aur bhai kya haal hai?"))
        assertFalse(TalkerDispatcher.isBareAffirmation(""))
    }
}
