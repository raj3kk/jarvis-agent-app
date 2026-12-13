package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 2.0.4 VIRTUAL TEST (user order 2026-12-13 11:49 IST — purana
 * virtual-test-stop user ne khud badla): APK tabhi deliver jab
 * virtual test pass ho. App logic harness me asal scenario:
 * multi-turn context, Instagram flow logic, date/time, call
 * contact, plan-execute, resume-loop na aaye, speed/latency,
 * long-term memory restart ke baad, thinking shown (HUD).
 * Har scenario ka output print hota hai — report ka saboot.
 */
class VirtualTest2040Test {

    private fun log(s: String) = println("[VIRTUAL] $s")

    @Test fun scenarioMultiTurnContext() {
        // Turn1 user, Turn2 Jarvis sawaal, Turn3 jawab -> kaam
        var ctx = ContextKeeper2040.SectionContext("main")
        ctx = ContextKeeper2040.onNewGoal(ctx, "comedy sunao", "hasna hai")
        ctx = ContextKeeper2040.onJarvisQuestion(
            ctx, "Comedy sunani hai ya video chalau?")
        val res = ContextKeeper2040.resolveAnswer(ctx, "koi bhi comedy video")
        log("multi-turn: jawab -> ${res.actionText}")
        assertEquals("youtube par comedy video chalao", res.actionText)
        // Confirm ke baad 'kya karna hai?' nahi
        var c2 = ContextKeeper2040.onNewGoal(
            ContextKeeper2040.SectionContext("main"), "Instagram post karo")
        c2 = ContextKeeper2040.onJarvisQuestion(c2, "Ye photo post karun?")
        val r2 = ContextKeeper2040.resolveAnswer(c2, "hn kro")
        log("confirm: -> ${r2.actionText}")
        assertTrue(r2.actionText.contains("confirm"))
    }

    @Test fun scenarioInstagramFlowLogic() {
        // Simulated screen nodes: home -> create -> gallery -> share
        val home = listOf("" to "Home", "" to "Search",
            "" to "Create", "" to "Profile")
        val create = home.firstOrNull {
            Samajh2040.isCreateNode(it.first, it.second) }
        assertTrue(create != null)
        val editor = listOf("Next" to "", "Share" to "", "Caption" to "")
        assertTrue(editor.any { Samajh2040.isNextNode(it.first, it.second) })
        assertTrue(editor.any { Samajh2040.isShareNode(it.first, it.second) })
        assertEquals("com.instagram.android", Samajh2040.INSTAGRAM_PACKAGE)
        log("instagram: create/next/share node mile, caption=" +
            Samajh2040.defaultCaption(""))
    }

    @Test fun scenarioDateTimeCallContact() {
        val now = LocalDateTime.of(2026, 12, 13, 11, 49)
        assertEquals(Samajh2040.Kind.DATE,
            Samajh2040.classify("date kon sa hai"))
        val d = Samajh2040.dateTimeAnswer(Samajh2040.Kind.DATE, now)
        log("date: $d")
        assertTrue(d.contains("13 December 2026"))
        assertEquals(Samajh2040.Kind.CALL_CUT,
            Samajh2040.classify("call cut kro"))
        val names = listOf("Mummy 💝", "Home", "Raj Kumar")
        assertEquals("Mummy 💝", Samajh2040.matchContact("mummy/home a", names))
        log("contact: Mummy 💝 fuzzy match OK, call-cut alag route OK")
    }

    @Test fun scenarioPlanExecuteNaRuke() {
        // Plan print + retry-ask chat me nahi; authorization = execute
        assertEquals(null, ChatLoopGuard.shapeChatLine("Plan (rev 1): a b c"))
        assertEquals(null,
            ChatLoopGuard.shapeChatLine("Browsing ruk gaya, dobara koshish karun?"))
        assertTrue(Samajh2040.isFullAuthorization("tum khud se karo"))
        assertTrue(Samajh2040.isFullAuthorization("jo bole the wahi karo"))
        log("plan-execute: plan internal, puchhna band, khud execute")
    }

    @Test fun scenarioResumeLoopNaAaye() {
        // Purana store: fake You 100x + resume narration
        val lines = mutableListOf<Pair<String, String>>()
        repeat(100) {
            lines.add("You" to "flow99 p Kro login")
            lines.add("Jarvis" to "Resume kar raha hoon: flow99 p Kro login")
        }
        lines.add("You" to "comedy sunao")
        val purged = Samajh2040.purgeChatLines(lines)
        log("resume-loop: 201 line -> ${purged.size} line purge ke baad")
        assertEquals(1, purged.count { it.second == "flow99 p Kro login" })
        assertTrue(purged.none { it.second.startsWith("Resume") })
        assertFalse(Samajh2040.shouldResumeOn("hello"))
        assertFalse(Samajh2040.shouldResumeOn("kya hua"))
        // Duplicate jawab dedupe
        val now = 1_000_000L
        val map = mapOf(ChatLoopGuard.duplicateKey("Ek jawab.") to now)
        assertTrue(ChatLoopGuard.isDuplicate("ek jawab", map, now + 60_000))
        log("dedupe: wahi jawab 60s baad bhi duplicate (5min window)")
    }

    @Test fun scenarioLongTermMemoryRestart() {
        var ctx = ContextKeeper2040.SectionContext("s1")
        ctx = ContextKeeper2040.rememberFact(
            ctx, ContextKeeper2040.extractFact("yaad rakho mera gaon Purnea hai")!!)
        ctx = ContextKeeper2040.onNewGoal(ctx, "train dekho", "ghar jana hai")
        // Restart = encode -> decode (Store se wapas)
        val restored = ContextKeeper2040.decode(
            ContextKeeper2040.encode(ctx))!!
        assertTrue(restored.facts.any { it.contains("Purnea") })
        assertEquals("ghar jana hai", restored.why)
        log("memory restart: fact+kyun yaad, pack=" +
            ContextKeeper2040.contextPack(restored).replace("\n", " | "))
    }

    @Test fun scenarioThinkingShownHud() {
        val lines = Samajh2040.hudLines(
            "EXECUTING_STEP", "Instagram post kar raha hoon",
            listOf("Browser: page khol raha hai",
                "Research: jaankari dhoondh raha hai"))
        log("HUD live: ${lines.joinToString(" / ")}")
        assertEquals(3, lines.size)
        assertTrue(Samajh2040.hudLines("IDLE", "Ready", emptyList()).isEmpty())
    }

    @Test fun scenarioSpeedLatency() {
        val utterances = listOf(
            "date kon sa hai", "time kya hua hai", "kya hua",
            "comedy sunao", "call cut kro", "screen par kya show ho raha hai",
            "Instagram kholo post karo", "koi bhi comedy video")
        // Warmup + measure: deterministic route ka samay
        repeat(200) { utterances.forEach { Samajh2040.classify(it) } }
        val t0 = System.nanoTime()
        val n = 5000
        repeat(n) { utterances.forEach { Samajh2040.classify(it) } }
        val perCallUs = (System.nanoTime() - t0) / 1000.0 / (n * utterances.size)
        log("latency: classify %.1f us/call (LLM route 4000-5000ms budget se pehle)".format(perCallUs))
        assertTrue("classify slow: $perCallUs us", perCallUs < 1000.0)
        assertTrue(Samajh2040.TTS_RATE_PERCENT >= 20)
        assertTrue(Samajh2040.LLM_PER_MODEL_TIMEOUT_MS <= 5000L)
        assertTrue(Samajh2040.ROUTER_TIMEOUT_MS <= 4000L)
    }

    @Test fun scenarioTrainedPackSeekhaKaam() {
        // Training pack: 10 pattern, personal detail nahi,
        // har aam baat par sahi pattern match.
        assertEquals(10, TrainedPack2040.PATTERNS.size)
        assertFalse(TrainedPack2040.hasPersonalDetail())
        assertEquals("instagram-post",
            TrainedPack2040.match("Instagram par post karo")!!.id)
        assertEquals("date-time-local",
            TrainedPack2040.match("date batao")!!.id)
        assertEquals("khud-karo",
            TrainedPack2040.match("koi bhi chalega confirm")!!.id)
        log("trained pack: " + TrainedPack2040.PATTERNS.joinToString(", ") { it.id })
    }

    @Test fun scenarioClaimEvidence() {
        val fake = ChatLoopGuard.shapeChatLine("Video chala di hai.")
        log("bina-saboot claim -> $fake")
        assertTrue(fake!!.contains("confirm nahi"))
        val real = ChatLoopGuard.shapeChatLine(
            "Video chala diya — screen par pause button dikh raha hai.")
        assertTrue(real!!.contains("pause button"))
    }
}
