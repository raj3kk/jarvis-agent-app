package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.4 Context Keeper: multi-turn, isolation, restart yaad. */
class ContextKeeper2040Test {

    @Test fun multiTurnSawaalJawabKaamPura() {
        var ctx = ContextKeeper2040.SectionContext("s1")
        ctx = ContextKeeper2040.onNewGoal(ctx, "comedy sunao", "hasna hai")
        ctx = ContextKeeper2040.onJarvisQuestion(
            ctx, "Comedy sunani hai ya video chalau?")
        // User ka jawab usi sawaal ka hai — 'kis liye' kabhi nahi
        assertTrue(ContextKeeper2040.isAnswerToPending(ctx, "koi bhi comedy video"))
        val res = ContextKeeper2040.resolveAnswer(ctx, "koi bhi comedy video")
        assertEquals("youtube par comedy video chalao", res.actionText)
        assertTrue(res.context.pendingQuestion.isBlank())
        // Confirm ke baad bhi wahi jod
        var c2 = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("s1"), "Instagram post karo")
        c2 = ContextKeeper2040.onJarvisQuestion(c2, "Ye photo post karun?")
        val r2 = ContextKeeper2040.resolveAnswer(c2, "confirm karta hun")
        assertTrue(r2.actionText.contains("confirm"))
        assertFalse(r2.actionText.contains("kis liye bole"))
    }

    @Test fun jawabGoalSeJudaRahe() {
        var ctx = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("s1"),
            "flow99 login karo", "dashboard dekhna hai")
        ctx = ContextKeeper2040.onJarvisQuestion(ctx, "OTP wala tareeka use karun?")
        val res = ContextKeeper2040.resolveAnswer(ctx, "hn kro")
        assertTrue(res.actionText.contains("flow99 login"))
        assertTrue(res.actionText.contains("hn kro"))
        assertTrue(res.actionText.contains("bina dobara puche"))
    }

    @Test fun sectionIsolation() {
        var a = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("A"), "train dekho")
        a = ContextKeeper2040.onJarvisQuestion(a, "Kal ka ya aaj ka?")
        val b = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("B"), "mausam batao")
        val all = ContextKeeper2040.decodeAll(
            ContextKeeper2040.encodeAll(mapOf("A" to a, "B" to b)))
        assertEquals("Kal ka ya aaj ka?", all["A"]!!.pendingQuestion)
        assertTrue(all["B"]!!.pendingQuestion.isBlank())
        assertEquals("mausam batao", all["B"]!!.currentGoal)
        assertFalse(ContextKeeper2040.isAnswerToPending(b, "kal ka"))
    }

    @Test fun restartKeBaadYaad() {
        var ctx = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("s9"),
            "scholarship form bharo", "paisa chahiye")
        ctx = ContextKeeper2040.rememberFact(ctx, "mera naam Priyadarshi hai")
        ctx = ContextKeeper2040.onJarvisQuestion(ctx, "Kaun si class me ho?")
        val restored = ContextKeeper2040.decode(
            ContextKeeper2040.encode(ctx))!!
        assertEquals("scholarship form bharo", restored.currentGoal)
        assertEquals("paisa chahiye", restored.why)
        assertEquals("Kaun si class me ho?", restored.pendingQuestion)
        assertTrue(restored.facts.any { it.contains("Priyadarshi") })
        val pack = ContextKeeper2040.contextPack(restored)
        assertTrue(pack.contains("Chal raha kaam"))
        assertTrue(pack.contains("pending sawaal"))
        assertTrue(pack.contains("Priyadarshi"))
    }

    @Test fun longTermFactExtractRecall() {
        assertTrue(ContextKeeper2040.extractFact(
            "yaad rakho mera gaon Purnea hai")!!.contains("Purnea"))
        assertTrue(ContextKeeper2040.extractFact(
            "mujhe comedy pasand hai") != null)
        var ctx = ContextKeeper2040.SectionContext("s1")
        ctx = ContextKeeper2040.rememberFact(ctx, "mujhe comedy pasand hai")
        ctx = ContextKeeper2040.rememberFact(ctx, "mera gaon Purnea hai")
        assertTrue(ContextKeeper2040.recall(ctx, "comedy chalao")
            .any { it.contains("comedy") })
    }

    @Test fun nayaTopicPendingKoHaraaye() {
        var ctx = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("s1"), "video chalao")
        ctx = ContextKeeper2040.onJarvisQuestion(ctx, "Kaun sa video?")
        assertFalse(ContextKeeper2040.isAnswerToPending(
            ctx, "ye chhod do, train dekho"))
    }
}
