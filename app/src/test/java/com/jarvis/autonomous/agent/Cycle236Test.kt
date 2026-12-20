package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.EkStrip236
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.MemoryMap
import com.jarvis.autonomous.live.LiveVoiceTap
import com.jarvis.autonomous.live.YouTubeBroadcastClient
import com.jarvis.autonomous.live.YouTubeOAuthPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.6 chaar lane pure policy. Phone proof naam se alag. */
class Cycle236Test {

    @Test fun youtubeScopeExpiryErrorBroadcast() {
        assertEquals(listOf(YouTubeOAuthPolicy.SCOPE_READONLY),
            YouTubeOAuthPolicy.KADAM_A)
        assertFalse(YouTubeOAuthPolicy.KADAM_B.any {
            it.endsWith("auth/youtube") })
        assertTrue(YouTubeOAuthPolicy.isValid(100_000L, 0L))
        assertFalse(YouTubeOAuthPolicy.isValid(1_000L, 5_000L))
        assertTrue(YouTubeOAuthPolicy.errorSach(401, "")
            .contains("dobara connect"))
        assertTrue(YouTubeOAuthPolicy.errorSach(403, "quotaExceeded")
            .contains("quota"))
        assertTrue(YouTubeOAuthPolicy.errorSach(403, "liveChatDisabled")
            .contains("chat band"))
        assertNull(YouTubeOAuthPolicy.BroadcastPlan("").validated())
        val plan = YouTubeOAuthPolicy.BroadcastPlan("Live").validated()!!
        assertEquals("unlisted", plan.privacy)
        assertTrue(plan.description.contains(YouTubeOAuthPolicy.AI_DISCLOSURE))
        val body = YouTubeBroadcastClient.broadcastBody(plan, "2026-12-20T00:00:00Z")
        assertTrue(body.contains("\"enableAutoStart\":false"))
        assertTrue(body.contains("\"enableMonitorStream\":false"))
        val active = YouTubeBroadcastClient.parseBroadcasts(
            """{"items":[{"id":"b1","snippet":{"liveChatId":"chat1"},"status":{"lifeCycleStatus":"live"}}]}""")
        assertEquals("chat1", YouTubeBroadcastClient.pickChatId(active, emptyList()))
        assertNull(YouTubeBroadcastClient.pickChatId(emptyList(), emptyList()))
        // no token par network nahi
        assertTrue(YouTubeBroadcastClient { null }.listBroadcasts("active")
            is YouTubeBroadcastClient.Result.NoToken)
    }

    @Test fun voiceTapOwnerMatch() {
        var got = 0
        val owner = Any()
        LiveVoiceTap.set(LiveVoiceTap.Listener { _, _, _ -> got++ }, owner)
        LiveVoiceTap.offer(byteArrayOf(1, 2))
        assertEquals(1, got)
        LiveVoiceTap.clear(Any())
        LiveVoiceTap.offer(byteArrayOf(1))
        assertEquals(2, got)
        LiveVoiceTap.clear(owner)
        LiveVoiceTap.offer(byteArrayOf(1))
        assertEquals(2, got)
    }

    @Test fun gestureFrameGameLoop() {
        val ok = listOf(
            GesturePlanPolicy.Stroke(listOf(100 to 100)),
            GesturePlanPolicy.Stroke(listOf(900 to 900), 0L, 500L))
        assertTrue(GesturePlanPolicy.validate(ok, false, false)
            is GesturePlanPolicy.Verdict.Go)
        assertTrue(GesturePlanPolicy.validate(
            List(5) { GesturePlanPolicy.Stroke(listOf(1 to 1)) },
            false, false) is GesturePlanPolicy.Verdict.Stop)
        assertTrue(GesturePlanPolicy.validate(
            listOf(GesturePlanPolicy.Stroke(listOf(1001 to 1))),
            false, false) is GesturePlanPolicy.Verdict.Stop)
        assertTrue(GesturePlanPolicy.validate(ok, true, false)
            is GesturePlanPolicy.Verdict.Stop)
        val segs = GesturePlanPolicy.reactiveSegments(
            listOf(0 to 0, 10 to 0, 20 to 0))
        assertEquals(segs[0].to, segs[1].from)
        assertFalse(segs.last().willContinue)

        val a = IntArray(100) { 0 }
        val b = IntArray(100) { 200 }
        assertEquals(FrameDiffPolicy.Verdict.BADLA,
            FrameDiffPolicy.verdict(a, a, b))
        assertEquals(FrameDiffPolicy.Verdict.WAHI,
            FrameDiffPolicy.verdict(a, a, a))
        assertEquals(FrameDiffPolicy.Verdict.ANIMATION,
            FrameDiffPolicy.verdict(a, b, b))
        assertTrue(GameLoopPolicy.budgetKhatm(60, 0) != null)
        assertTrue(GameLoopPolicy.isStuck(List(3) {
            "tap" to FrameDiffPolicy.Verdict.WAHI }))
        assertFalse(GameLoopPolicy.mayProceed(
            GameLoopPolicy.Phase.ACT, stopped = true))
        assertFalse(GameLoopPolicy.maySendFrame(
            5000, 0, true, consent = false, sensitive = false,
            frameBadla = true))
        assertTrue(GameLoopPolicy.maySendFrame(
            5000, 0, true, consent = true, sensitive = false,
            frameBadla = true))
        assertFalse(GameLoopPolicy.maySendFrame(
            1500, 1000, true, true, false, true))
    }

    @Test fun hitLabelParentBlankChildPay() {
        // Parent blank bada, baccha Pay chhota — Pay hi mile
        assertEquals("Pay", LiveHaathPolicy.hitLabel236(
            listOf("" to 100_000L, "Pay" to 1_000L,
                "Screen title" to 50_000L)))
        assertEquals("", LiveHaathPolicy.hitLabel236(
            listOf("" to 10L)))
        assertTrue(LiveHaathPolicy.sensitiveLabel("Pay"))
    }

    @Test fun ekStripRules() {
        val lane = EkStrip236.Entry.LaneTab("gemini", "login")
        val guest = EkStrip236.Entry.LaneTab("aimode", "guest")
        assertFalse(EkStrip236.rulesFor(lane).closeAllowed)
        assertFalse(EkStrip236.rulesFor(lane).evictAllowed)
        assertFalse(EkStrip236.rulesFor(lane).persistAllowed)
        assertEquals("login", EkStrip236.rulesFor(lane).profile)
        assertEquals("guest", EkStrip236.rulesFor(guest).profile)
        assertTrue(EkStrip236.navigateAllowed(lane,
            "https://gemini.google.com/app"))
        assertFalse(EkStrip236.navigateAllowed(lane,
            "https://example.com/"))
        assertFalse(EkStrip236.controlAllowed(lane, "close"))
        assertTrue(EkStrip236.controlAllowed(lane, "back"))
    }

    @Test fun approvalConsumeOnce() {
        ApprovalGate.resetForTest()
        val req = ApprovalGate.request(
            ApprovalGate.Kind.MONEY, "Paisa", "X", "bhejna",
            "do_task", "goal", nowMs = 1000L)
        // voice haan paisa par nahi, galat hash nahi
        assertFalse(ApprovalGate.approve(req.id, req.actionHash,
            ApprovalGate.Via.VOICE_HAAN, 2000L))
        assertFalse(ApprovalGate.approve(req.id, "galat",
            ApprovalGate.Via.SCREEN_TAP, 2000L))
        assertTrue(ApprovalGate.approve(req.id, req.actionHash,
            ApprovalGate.Via.SCREEN_TAP, 2000L))
        // dobara wahi approval kaam nahi
        assertFalse(ApprovalGate.approve(req.id, req.actionHash,
            ApprovalGate.Via.SCREEN_TAP, 2000L))
        assertFalse(ApprovalGate.confirmedTrueKaafiHai())
        val req2 = ApprovalGate.request(
            ApprovalGate.Kind.SEND, "Bhejo", "Y", "msg",
            "do_task", "goal2", nowMs = 1000L, ttlMs = 10L)
        assertNull(ApprovalGate.pending(nowMs = 5000L))
        ApprovalGate.stopAll()
        assertNull(ApprovalGate.pending())
        assertTrue(req2.id.isNotBlank())
    }

    @Test fun memoryMapToolRunUpkeep() {
        // har SEC_ covered (registry ya wajah)
        val secs = listOf(
            JarvisStore.SEC_CHAT, JarvisStore.SEC_FRIEND_MEMORIES,
            JarvisStore.SEC_MEMORY_FACTS_V2, JarvisStore.SEC_UPKEEP_236,
            JarvisStore.SEC_LEARNED_PATTERNS, JarvisStore.SEC_TASK_JOURNAL)
        assertTrue(secs.all { it in MemoryMap.coveredSections() })
        assertTrue(MemoryMap.REGISTRY
            .filter { it.layer == MemoryMap.Layer.TRAINED_PATTERN }
            .all { !it.personalAllowed })
        val fact = MemoryMap.FactRecord("chai pasand",
            MemoryMap.Source.USER_BOLA, 123L, "s1")
        assertEquals(fact, MemoryMap.FactRecord.decode(fact.encode()))
        assertTrue(MemoryMap.citationLine(
            MemoryMap.FactRecord.purana("purani baat"))
            .contains("samay record nahi"))

        assertEquals("mail", ToolSelectPolicy.selectCategory(
            "gmail mail bhejo"))
        assertNull(ToolSelectPolicy.selectCategory("kuch karo"))
        val tools = ToolRegistry.all()
        assertTrue(tools.all { it.argSpecs.isNotEmpty() || it.args.isEmpty() })
        val detail = ToolSelectPolicy.detailTools("mail bhejo", tools)
        assertTrue(detail.size < tools.size)
        assertEquals(tools.size,
            ToolSelectPolicy.detailTools("kuch karo", tools).size)

        val clean = AutomationStore.sanitizeRunDetail(
            "mail a@b.com phone +91 98765 43210 https://x.com token=abc123")
        assertFalse(clean.contains("a@b.com"))
        assertFalse(clean.contains("98765"))
        assertFalse(clean.contains("abc123"))
        assertTrue(UpkeepPolicy236.plan(0L, 0L, false).isEmpty())
        assertTrue(UpkeepPolicy236.plan(
            UpkeepPolicy236.DIN_MS + 1, 1L, true).isNotEmpty())
        assertTrue(UpkeepPolicy236.plan(
            1000L, 900L, true).isEmpty())
    }

    /** Checker F1/F5: seedha confirmed=true pehli call roka;
     * expired queue wala approve kabhi nahi; kaam ek baar. */
    @Test fun approvalF1F5Fix() {
        val hash = ApprovalGate.hashOf("do_task", "paisa bhejo")
        // Seedha confirmed=true, pending kuch nahi — phir bhi roko.
        assertEquals(ApprovalGate.Faisla236.CARD_BANAO_ROKO,
            ApprovalGate.faisla236(
                needsConfirm = true, confirmedFlag = true,
                approvalConsumedHash = null, actionHash = hash))
        // Galat hash ki haan bhi nahi chalegi.
        assertEquals(ApprovalGate.Faisla236.CARD_BANAO_ROKO,
            ApprovalGate.faisla236(true, true, "galat-hash", hash))
        // Sirf isi hash ki screen-tap haan chalegi.
        assertEquals(ApprovalGate.Faisla236.CHALAO,
            ApprovalGate.faisla236(true, false, hash, hash))
        assertEquals(ApprovalGate.Faisla236.CHALAO,
            ApprovalGate.faisla236(false, false, null, hash))

        ApprovalGate.resetForTest()
        val pehla = ApprovalGate.request(
            ApprovalGate.Kind.MONEY, "Paisa", "X", "bhejna",
            "do_task", "goal-a", nowMs = 1000L, ttlMs = 10L)
        val doosra = ApprovalGate.request(
            ApprovalGate.Kind.MONEY, "Paisa", "Y", "bhejna",
            "do_task", "goal-b", nowMs = 1000L, ttlMs = 10L)
        // Wahi kaam dobara = wahi card (nakal queue me nahi).
        val nakal = ApprovalGate.request(
            ApprovalGate.Kind.MONEY, "Paisa", "X", "bhejna",
            "do_task", "goal-a", nowMs = 1001L, ttlMs = 10L)
        assertEquals(pehla.id, nakal.id)
        // Dono expire — queue wala bhi approve kabhi nahi (F5).
        assertFalse(ApprovalGate.approve(doosra.id, doosra.actionHash,
            ApprovalGate.Via.SCREEN_TAP, nowMs = 5000L))
        assertNull(ApprovalGate.pending(nowMs = 5000L))

        // Bandha kaam ek hi baar uth-ta hai.
        ApprovalGate.resetForTest()
        val req = ApprovalGate.request(
            ApprovalGate.Kind.PUBLIC, "Post", "sab", "public hoga",
            "do_task", "post karo", nowMs = 1000L)
        ApprovalGate.registerWork(req.id) { "OK" }
        assertTrue(ApprovalGate.approve(req.id, req.actionHash,
            ApprovalGate.Via.SCREEN_TAP, nowMs = 2000L))
        assertTrue(ApprovalGate.takeWork(req.id) != null)
        assertNull(ApprovalGate.takeWork(req.id))
        ApprovalGate.resetForTest()
    }

    /** Checker F4: start RUNNING, finish wahi record terminal,
     * streak/auto-pause hisaab kayam, historyLine sach. */
    @Test fun automationStartFinish236() {
        val auto = AutomationStore.Automation(
            id = "a1", name = "Subah", kind =
                AutomationStore.AutomationKind.COMMAND,
            scheduleRaw = "08:00 daily", cronExpr = null,
            oneShotAtMs = null, command = "khabar", videoPrompt = "",
            videoDurationSec = 0, platforms = emptyList(), caption = "",
            schedulerJobId = null, enabled = true, createdAtMs = 1L,
            lastRunMs = null, runCount = 0, runs = emptyList(),
            lastError = null, failureStreak = 2)
        val started = AutomationStore.applyStartRun(
            listOf(auto), "a1", 10_000L).single()
        assertEquals(AutomationStore.RunOutcome.RUNNING,
            started.runs.single().outcome)
        assertTrue(AutomationStore.historyLine(started)
            .contains("RUNNING"))
        val finished = AutomationStore.applyFinishRun(
            listOf(started), "a1",
            AutomationStore.AutomationRun(
                10_000L, 11_000L, AutomationStore.RunOutcome.FAILED,
                "fail mail a@b.com")).single()
        // Wahi record update, doosra append nahi.
        assertEquals(1, finished.runs.size)
        assertEquals(AutomationStore.RunOutcome.FAILED,
            finished.runs.single().outcome)
        assertFalse(finished.runs.single().detail.contains("a@b.com"))
        // Streak 2->3 par auto-pause kayam.
        assertEquals(3, finished.failureStreak)
        assertFalse(finished.enabled)
        assertEquals(1, finished.runCount)
    }
}
