package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.BrowserTaskRecord
import com.jarvis.autonomous.data.BrowserTaskStore
import com.jarvis.autonomous.data.TaskCenterQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.79.0 (vc144) — regression pins for every class in the
 * 2026-12-11 chat export (CHAT_ANALYSIS_2026-12-11.md).
 */
class ChatLoopGuardTest {

    // P2: greetings/chat never resumable; real short work is.
    @Test fun greetingNeverResumable() {
        for (g in listOf("हेलो जा वस", "hello jarvis", "ok", "hn", "nhi dikha",
            "kon sa video", "anumati h", "10 he", "j", "Patna kl ka", ""))
            assertTrue(g, ChatLoopGuard.isNonResumableGoal(g))
        for (g in listOf("hud hide kro", "login kro", "camera kholo",
            "flow99 setup kro pura", "torch on karo", "train ticket book karo"))
            assertFalse(g, ChatLoopGuard.isNonResumableGoal(g))
    }

    // P1: card expiry + notice-once + greeting excluded.
    @Test fun cardLifecycle() {
        val now = 100L * 24 * 3600 * 1000
        assertTrue(ChatLoopGuard.isCardEntryExpired("FAILED", now - 25L * 3600 * 1000, now))
        assertTrue(ChatLoopGuard.isCardEntryExpired("PARKED", now - 25L * 3600 * 1000, now))
        assertFalse(ChatLoopGuard.isCardEntryExpired("FAILED", now - 3600_000, now))
        assertFalse(ChatLoopGuard.isCardEntryExpired("RUNNING", 0L, now))
        val h = ChatLoopGuard.cardSetHash(listOf("b", "a"))
        assertEquals(h, ChatLoopGuard.cardSetHash(listOf("a", "b")))
        assertTrue(ChatLoopGuard.shouldPostCard(null, h))
        assertFalse(ChatLoopGuard.shouldPostCard(h, h))
        val tasks = listOf(
            BrowserTaskRecord(taskId = "old", goal = "flow99 setup kro pura", kind = "loop",
                status = "FAILED", stepIndex = 1, createdAtMs = 1, updatedAtMs = now - 48L * 3600 * 1000),
            BrowserTaskRecord(taskId = "greet", goal = "हेलो जा वस", kind = "loop",
                status = "PARKED", stepIndex = 1, createdAtMs = 2, updatedAtMs = now),
            BrowserTaskRecord(taskId = "fresh", goal = "whatsapp setup kro", kind = "loop",
                status = "PARKED", stepIndex = 1, createdAtMs = 3, updatedAtMs = now)
        )
        assertEquals(listOf("fresh"),
            BrowserTaskStore.unfinishedForResumeCard(tasks, now).map { it.taskId })
    }

    // P4: follow-up dedupe + bound + expiry; waiting expiry.
    @Test fun followUpBounded() {
        var q = TaskCenterQueue.Queue()
        val now = 10_000_000L
        repeat(30) { q = TaskCenterQueue.enqueue(q, "main", "ऐड य 10 य नह", "ui", now + it).first }
        assertEquals(1, q.items.size)
        repeat(10) { q = TaskCenterQueue.enqueue(q, "main", "kaam number $it karo", "ui", now + 100 + it).first }
        assertTrue(q.items.size <= ChatLoopGuard.FOLLOW_UP_MAX)
        val stale = TaskCenterQueue.enqueue(q, "main", "naya kaam karo", "ui",
            now + ChatLoopGuard.FOLLOW_UP_EXPIRY_MS + 1000).first
        assertEquals(listOf("naya kaam karo"), stale.items.map { it.goal })
        assertTrue(ChatLoopGuard.isWaitingRunExpired(now, now + 31L * 60 * 1000))
        assertFalse(ChatLoopGuard.isWaitingRunExpired(now, now + 60_000))
    }

    // P5: dependency map.
    @Test fun dependencyMap() {
        for (g in listOf("torch on karo", "Time bata do", "7542866133 no. p Call kro",
            "hud hide kro", "battery kitna hai", "volume badhao"))
            assertFalse(g, ChatLoopGuard.goalNeedsScreen(g))
        for (g in listOf("screen par kya dikh raha hai", "whatsapp kholo aur message bhejo",
            "camera kholo photo dekho"))
            assertTrue(g, ChatLoopGuard.goalNeedsScreen(g))
    }

    // P6/P7/P9: surface shaping.
    @Test fun surfaceShaping() {
        assertEquals(ChatLoopGuard.BUSY_LINE, ChatLoopGuard.shapeChatLine(
            "API error: HTTP 503: This model is currently experiencing high demand."))
        assertEquals(ChatLoopGuard.BUSY_LINE,
            ChatLoopGuard.shapeChatLine("Bhai, kaam poora nahi ho paya — API error: timeout Dobara bolo"))
        assertEquals(ChatLoopGuard.VAULT_LINE, ChatLoopGuard.shapeChatLine(
            "Bhai, flow99 par login ke liye password ya OTP chahiye — vo batao"))
        assertEquals(ChatLoopGuard.VAULT_LINE, ChatLoopGuard.shapeChatLine(
            "password aapne pehle hi de diya tha to ab bas OTP bhej do"))
        assertTrue(ChatLoopGuard.shapeChatLine(
            "Ruk gaya — kiya: Step 1: BROWSER_AGENT('x') -> y. Dekha: com.jarvis.autonomous. Bahari actions: 0.")
            ?.contains("com.jarvis") == false)
        assertTrue(ChatLoopGuard.shapeChatLine("Kaam ruk gaya — question not spoken")
            ?.contains("question not spoken") == false)
        assertNull(ChatLoopGuard.shapeChatLine("Ho raha hai bhai."))
        assertNull(ChatLoopGuard.shapeChatLine("Pehla model busy hai — doosra try kar raha hoon."))
        assertEquals("Bhai, ho gaya.", ChatLoopGuard.shapeChatLine("Bhai, ho gaya."))
    }

    // P10 + loop-breaker windows.
    @Test fun duplicateWindows() {
        val now = 5_000_000L
        val notice = "Pehle wale kaam ka jawab chahiye ('x') — ye follow-up queue me daal diya, jawab aate hi karunga."
        assertTrue(ChatLoopGuard.isDuplicate(notice, mapOf(notice to now - 60_000), now))
        assertFalse(ChatLoopGuard.isDuplicate(notice, mapOf(notice to now - 11L * 60 * 1000), now))
        val card = "Adhure kaam (Force Stop / kill ke baad):\n1. flow99 — FAILED"
        assertTrue(ChatLoopGuard.isDuplicate(card, mapOf(card to now - 3600_000), now))
        val save = "1000236567.jpg — Memory me save ho gaya"
        assertTrue(ChatLoopGuard.isDuplicate(save, mapOf(save to now - 1000), now))
    }

    // P0 pin (policy level): a user line is never shaped/suppressed
    // by the Jarvis-line guard — shaping applies to Jarvis sender
    // only (wired in JarvisStateRepository.addChatMessage), and the
    // entry post uses a fresh turn id (engine). This pins that
    // user text shapes to itself if it ever passed through.
    @Test fun userLineUntouched() {
        assertEquals("flow99 p login kro", ChatLoopGuard.shapeChatLine("flow99 p login kro"))
    }

    // Section isolation: A ka context/task B me leak nahi.
    @Test fun sectionIsolation() {
        assertTrue(SectionMemoryPolicy.entryInSection("sec-a", "sec-a"))
        assertFalse(SectionMemoryPolicy.entryInSection("sec-a", "sec-b"))
        assertTrue(SectionMemoryPolicy.taskInSection("sec-a", "sec-a"))
        assertFalse(SectionMemoryPolicy.taskInSection("sec-a", "sec-b"))
        // Legacy blank maps at migration, new section saaf.
        assertTrue(SectionMemoryPolicy.taskInSection("", "sec-b"))
        assertEquals("sec-a", SectionMemoryPolicy.queueKey("sec-a"))
        assertEquals("main", SectionMemoryPolicy.queueKey(""))
        // Follow-up queue section-scoped: A ka item B me nahi.
        var q = TaskCenterQueue.Queue()
        q = TaskCenterQueue.enqueue(q, "sec-a", "flow99 setup karo", "ui", 1000L).first
        assertEquals(1, q.pendingFor("sec-a").size)
        assertEquals(0, q.pendingFor("sec-b").size)
        // Global sirf explicit fact; baaki section me.
        assertTrue(SectionMemoryPolicy.isGlobalFact("mera naam Priyadarshi hai, hamesha yaad rakho"))
        assertFalse(SectionMemoryPolicy.isGlobalFact("flow99 setup adha reh gaya"))
        assertEquals(SectionMemoryPolicy.GLOBAL_SAVE_LINE,
            SectionMemoryPolicy.saveLineFor("mujhe hamesha bhai bulao"))
        assertEquals(SectionMemoryPolicy.SECTION_SAVE_LINE,
            SectionMemoryPolicy.saveLineFor("is project ka naam Flow99 hai"))
    }
}
