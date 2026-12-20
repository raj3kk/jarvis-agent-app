package com.jarvis.autonomous.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.3.3 Lane-3 — long-task checkpoint/resume, stuck-20s asal
 * beech-rok retry/helper, parallel baant, idle fetch 0.
 * Plan CEO_PLAN_AGLA_RELEASE §3. Mock=live nahi: adapter test
 * fake transport par asal wiring naapta hai, phone proof alag.
 */
class Cycle233PolicyTest {

    // ---- 1. Long-task checkpoint/resume policy ----

    @Test fun checkpointEncodeDecodeRoundTrip() {
        val cp = LongTask233.Checkpoint(
            goal = "Bihar scholarship list banao", chunk = 2,
            doneSummary = "3 scheme ho gayi", remaining = "baki scheme",
            atMs = 1_000L)
        val back = LongTask233.decode(LongTask233.encode(cp))
        assertEquals(cp, back)
        assertNull(LongTask233.decode(null))
        assertNull(LongTask233.decode("kharab"))
        assertTrue(LongTask233.fresh(cp, 1_000L + 60_000L))
        assertFalse(LongTask233.fresh(cp, 1_000L + 3 * 3600_000L))
    }

    @Test fun resumeSirfLambaKaamPartialCatchParCapKeSaath() {
        assertTrue(LongTask233.shouldResume(
            BrainWork.RESEARCH, "partial_catch_timeout", chunk = 1))
        assertTrue(LongTask233.shouldResume(
            BrainWork.WEBSITE, "partial_catch_stuck_cancelled", chunk = 3))
        // Cap paar = aur tukda nahi, sach rukna.
        assertFalse(LongTask233.shouldResume(
            BrainWork.RESEARCH, "partial_catch_timeout",
            chunk = LongTask233.MAX_CHUNKS + 1))
        // Chhota kaam / pura jawab = resume nahi.
        assertFalse(LongTask233.shouldResume(
            BrainWork.CHAT, "partial_catch_timeout", chunk = 1))
        assertFalse(LongTask233.shouldResume(
            BrainWork.RESEARCH, "taiyaar", chunk = 1))
        assertFalse(LongTask233.eligible(BrainWork.IMAGE))
        assertFalse(LongTask233.eligible(BrainWork.VIDEO))
    }

    @Test fun resumePromptAurMergeSach() {
        val cp = LongTask233.Checkpoint(
            "goal x", 1, "pehla hissa ho gaya", "dusra hissa", 5L)
        val p = LongTask233.resumePrompt(cp)
        assertTrue(p.contains("goal x"))
        assertTrue(p.contains("pehla hissa ho gaya"))
        assertTrue(p.contains("dusra hissa"))
        assertTrue(LongTask233.chunkStatusLine(2).contains("tukda 2"))
        val merged = LongTask233.merge("pehla hissa.", "dusra hissa.")
        assertTrue(merged.contains("pehla hissa."))
        assertTrue(merged.contains("dusra hissa."))
        // Wahi text dobara aaye to dohra nahi.
        assertEquals("pehla hissa.",
            LongTask233.merge("pehla hissa.", "pehla hissa."))
    }

    // ---- 2. Stuck-20s policy ----

    @Test fun stuckSignalKeBaad20sBinaSignal20sMedia60s() {
        assertEquals(20_000L,
            StuckRetry233.silenceLimitMs(BrainWork.CHAT, signalAaya = true))
        // 2.3.4 L3: bina-signal bhi 20s — cold 60s gap band,
        // beech-rok + dusra raasta. 10s par sach status ek baar,
        // media par status nahi (cancel 60s, line jhooth hogi).
        assertEquals(20_000L,
            StuckRetry233.silenceLimitMs(BrainWork.CHAT, signalAaya = false))
        assertTrue(StuckRetry233.shouldCancel(
            BrainWork.CHAT, silenceMs = 20_000L,
            signalAaya = false, attemptTimeoutMs = 90_000L))
        assertTrue(StuckRetry233.shouldBinaSignalStatus(
            BrainWork.CHAT, 10_000L, signalAaya = false,
            alreadySent = false))
        assertFalse(StuckRetry233.shouldBinaSignalStatus(
            BrainWork.CHAT, 10_000L, signalAaya = true,
            alreadySent = false))
        assertFalse(StuckRetry233.shouldBinaSignalStatus(
            BrainWork.CHAT, 15_000L, signalAaya = false,
            alreadySent = true))
        assertFalse(StuckRetry233.shouldBinaSignalStatus(
            BrainWork.IMAGE, 15_000L, signalAaya = false,
            alreadySent = false))
        assertTrue(StuckRetry233.binaSignalStatusLine(10_000L)
            .contains("10"))
        // Image/video generation me partial nahi aata — 60s sach.
        assertEquals(60_000L,
            StuckRetry233.silenceLimitMs(BrainWork.IMAGE, signalAaya = true))
        assertEquals(60_000L,
            StuckRetry233.silenceLimitMs(BrainWork.VIDEO, signalAaya = true))
        assertTrue(StuckRetry233.shouldCancel(
            BrainWork.RESEARCH, silenceMs = 20_000L,
            signalAaya = true, attemptTimeoutMs = 110_000L))
        assertFalse(StuckRetry233.shouldCancel(
            BrainWork.RESEARCH, silenceMs = 19_999L,
            signalAaya = true, attemptTimeoutMs = 110_000L))
        // Chhota attempt timeout khud sambhalega, watchdog nahi.
        assertFalse(StuckRetry233.shouldCancel(
            BrainWork.CHAT, silenceMs = 25_000L,
            signalAaya = true, attemptTimeoutMs = 10_000L))
    }

    @Test fun stuckKadamCapAurSachLine() {
        assertEquals(StuckRetry233.Kadam.HELPER_SALAH_PHIR_RETRY,
            StuckRetry233.aglaKadam(1, BrainWork.CHAT))
        assertEquals(StuckRetry233.Kadam.RETRY_ALT,
            StuckRetry233.aglaKadam(2, BrainWork.CHAT))
        assertEquals(StuckRetry233.Kadam.SACH_BLOCKER,
            StuckRetry233.aglaKadam(3, BrainWork.CHAT))
        val line = StuckRetry233.cancelLine(21_000L)
        assertTrue(line.contains("21"))
        assertTrue(line.contains("rok", ignoreCase = true))
    }

    // ---- 3. Parallel baant policy ----

    @Test fun baantCapDedupeKhaaliHatao() {
        val t = ParallelBaant233.baant(
            listOf("  pehla ", "", "pehla", "dusra", "teesra", "chautha"))
        assertEquals(ParallelBaant233.MAX_PARALLEL, t.size)
        assertEquals(listOf("pehla", "dusra", "teesra"), t.map { it.label })
        assertEquals(listOf(1, 2, 3), t.map { it.id })
        assertTrue(ParallelBaant233.baant(emptyList()).isEmpty())
    }

    @Test fun teamParallel234CapBatchAurSachStatus() {
        // 2.3.4 L3: cap batch, partial sach naam se.
        assertEquals(listOf(0..2, 3..4), TeamParallel234.batches(5))
        assertEquals(emptyList<IntRange>(), TeamParallel234.batches(0))
        assertTrue(TeamParallel234.statusLine("Research", true, 1, 3)
            .contains("(1/3)"))
        assertTrue(TeamParallel234.statusLine("Research", false, 3, 3)
            .contains("nahi hua"))
        assertTrue(BrowserParallelPolicy.cancelledLine(
            BrowserParallelPolicy.FanOutTask("price dekho",
                "https://example.com")).contains("baki"))
    }

    @Test fun checkerJodPartialSachNaamSe() {
        val jod = ParallelBaant233.checkerJod(listOf(
            ParallelBaant233.TukdaResult(1, "pehla", true, "jawab ek"),
            ParallelBaant233.TukdaResult(2, "dusra", false, "quota seema"),
            ParallelBaant233.TukdaResult(3, "teesra", true, "jawab teen")))
        assertFalse(jod.sabOk)
        assertTrue(jod.line.contains("dusra"))
        assertTrue(jod.merged.contains("jawab ek"))
        assertTrue(jod.merged.contains("jawab teen"))
        assertFalse(jod.merged.contains("quota seema"))
        val sab = ParallelBaant233.checkerJod(listOf(
            ParallelBaant233.TukdaResult(1, "pehla", true, "jawab ek")))
        assertTrue(sab.sabOk)
        // Ek cancel = baki zinda, naam se.
        assertEquals(listOf(1, 3),
            ParallelBaant233.survivors(2, listOf(1, 2, 3)))
    }

    // ---- 4. Idle fetch 0 policy ----

    @Test fun idleWatchdogTickBandKaamParChale() {
        // Page pura load (progress 100) = idle, 1s poll band.
        assertEquals(0L, IdleFetch233.browserWatchdogTickMs(
            progress = 100, loadStarted = true,
            alreadyReloaded = false, stalledShown = false))
        // Load chal raha = kaam, poll chale (idle nahi).
        assertEquals(1_000L, IdleFetch233.browserWatchdogTickMs(
            progress = 40, loadStarted = true,
            alreadyReloaded = false, stalledShown = false))
        // Fresh tab load shuru hi nahi = stall pakadna hai, chale.
        assertEquals(1_000L, IdleFetch233.browserWatchdogTickMs(
            progress = 0, loadStarted = false,
            alreadyReloaded = false, stalledShown = false))
        // Reload ho chuka + stall error dikh chuka = aur poll bekaar.
        assertEquals(0L, IdleFetch233.browserWatchdogTickMs(
            progress = 0, loadStarted = true,
            alreadyReloaded = true, stalledShown = true))
        assertFalse(IdleFetch233.pollChale(workRunning = false))
        assertTrue(IdleFetch233.pollChale(workRunning = true))
    }

    @Test fun hubPingHisaabSachLine() {
        val line = IdleFetch233.hubPingSachLine(
            connected = true, intervalMs = 60_000L)
        assertTrue(line.contains("60"))
        assertTrue(line.contains("ping", ignoreCase = true))
        assertTrue(IdleFetch233.hubPingSachLine(false, 60_000L)
            .contains("band", ignoreCase = true))
    }

    // ---- Queue parallel asal wiring ----

    @Test fun queueParallelEkFailBakiZinda() = runBlocking {
        val results = BrainWorkQueue.enqueueParallel(listOf(
            "pehla" to suspend { delay(50); "jawab ek" },
            "dusra" to suspend { throw IllegalStateException("quota seema") },
            "teesra" to suspend { "jawab teen" }))
        assertEquals(3, results.size)
        assertTrue(results[0].ok)
        assertFalse(results[1].ok)
        assertTrue(results[1].text.contains("quota"))
        assertTrue(results[2].ok)
        // Khatm ke baad registry saaf — idle me kuch atka nahi.
        assertTrue(BrainWorkQueue.snapshot().isEmpty())
    }

    @Test fun queueParallelEkCancelBakiNaMare() = runBlocking {
        val job = async {
            BrainWorkQueue.enqueueParallel(listOf(
                "lamba" to suspend { delay(5_000); "der wala" },
                "chhota" to suspend { delay(50); "turant jawab" }))
        }
        // Lamba tukda registry me aane do, phir sirf use roko.
        var lambaId = -1L
        repeat(50) {
            val e = BrainWorkQueue.snapshot()
                .firstOrNull { it.label == "lamba" }
            if (e != null) { lambaId = e.id; return@repeat }
            delay(20)
        }
        assertTrue(lambaId > 0)
        val t0 = System.currentTimeMillis()
        assertTrue(BrainWorkQueue.cancel(lambaId))
        val results = job.await()
        assertTrue(System.currentTimeMillis() - t0 < 3_000)
        assertFalse(results[0].ok)
        assertTrue(results[1].ok)
        assertEquals("turant jawab", results[1].text)
    }

    // ---- Adapter asal wiring: stuck beech-rok + helper + retry ----

    private class StuckTransport : BrainTransport {
        var calls = 0
        var helperCalls = 0
        override fun chat(provider: String, mode: String,
            prompt: String, cb: BrainCallback) {
            calls++
            if (calls == 1) {
                cb.onPartial("aadha jawab likh raha hai bhai, aage ka hissa")
                // Phir khamoshi — atka attempt.
            } else {
                cb.onResult(mapOf("reply" to "dusre raaste se pura jawab"))
            }
        }
        override fun selfHelp(goal: String, cb: BrainCallback) {
            helperCalls++
            cb.onResult(mapOf("reply" to "dusra rasta lo"))
        }
        override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) =
            chat(provider, mode, prompt, cb)
        override fun video(prompt: String, cb: BrainCallback) = chat("flow", "login", prompt, cb)
        override fun decide(trigger: String, context: String, cb: BrainCallback) =
            chat("auto", "guest", trigger, cb)
        override fun chatWithFiles(provider: String, mode: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) = chat(provider, mode, prompt, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat("aimode", "guest", prompt, cb)
    }

    @Test fun adapterStuckBeechRokHelperRetry() = runBlocking {
        val fake = StuckTransport()
        val lines = mutableListOf<String>()
        val t0 = System.currentTimeMillis()
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, timeoutOverrideMs = 10_000,
            stuckLimitOverrideMs = 300, watchdogTickMs = 50)
            .run(BrainWork.CHAT, "sawal", onProgress = { lines.add(it) })
        val elapsed = System.currentTimeMillis() - t0
        assertTrue(out is BrainOutcome.Success)
        assertEquals("dusre raaste se pura jawab",
            (out as BrainOutcome.Success).text)
        // Attempt timeout (5s) tak atka nahi — beech me roka.
        assertTrue("elapsed=$elapsed", elapsed < 4_000)
        assertTrue(fake.calls >= 2)
        assertEquals(1, fake.helperCalls)
        assertTrue(lines.any { it.contains("atka", ignoreCase = true) })
    }

    // ---- Adapter asal wiring: long-task tukda resume ----

    private class ChunkTransport : BrainTransport {
        var calls = 0
        var resumePromptSeen = ""
        override fun chat(provider: String, mode: String,
            prompt: String, cb: BrainCallback) {
            calls++
            if (prompt.contains("TUKDA-RESUME")) {
                resumePromptSeen = prompt
                cb.onResult(mapOf("reply" to "dusra hissa pura ho gaya bhai."))
            } else {
                cb.onPartial("pehla hissa: teen scheme ki jaankari mil gayi hai.")
                // Budget paar khamoshi — partial catch hoga.
            }
        }
        override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) =
            chat(provider, mode, prompt, cb)
        override fun video(prompt: String, cb: BrainCallback) = chat("flow", "login", prompt, cb)
        override fun decide(trigger: String, context: String, cb: BrainCallback) =
            chat("auto", "guest", trigger, cb)
        override fun chatWithFiles(provider: String, mode: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) = chat(provider, mode, prompt, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat("aimode", "guest", prompt, cb)
    }

    @Test fun adapterLongTaskTukdaResumeMerge() = runBlocking {
        val fake = ChunkTransport()
        val lines = mutableListOf<String>()
        val checkpoints = mutableListOf<TaskCheckpoint232.Checkpoint?>()
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, timeoutOverrideMs = 600,
            onCheckpoint = { checkpoints.add(it) })
            .run(BrainWork.RESEARCH, "scholarship list banao",
                onProgress = { lines.add(it) })
        assertTrue(out is BrainOutcome.Success)
        val text = (out as BrainOutcome.Success).text
        assertTrue(text.contains("pehla hissa"))
        assertTrue(text.contains("dusra hissa pura"))
        assertTrue(fake.resumePromptSeen.contains("pehla hissa"))
        assertTrue(lines.any { it.contains("tukda", ignoreCase = true) })
        // Checkpoint tukde par likha gaya (process mare to card).
        assertTrue(checkpoints.any { it != null })
    }

    @Test fun adapterParallelBaantCheckerJod() = runBlocking {
        val fake = object : BrainTransport {
            override fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback) {
                if (prompt.contains("failwala")) cb.onError("quota_exceeded", "seema khatm")
                else cb.onResult(mapOf("reply" to "jawab: " + prompt.take(20)))
            }
            override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) =
                chat(provider, mode, prompt, cb)
            override fun video(prompt: String, cb: BrainCallback) = chat("flow", "login", prompt, cb)
            override fun decide(trigger: String, context: String, cb: BrainCallback) =
                chat("auto", "guest", trigger, cb)
            override fun chatWithFiles(provider: String, mode: String, prompt: String,
                files: List<Pair<String, ByteArray>>, cb: BrainCallback) = chat(provider, mode, prompt, cb)
            override fun chatWithFilesGuest(prompt: String,
                files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
                chat("aimode", "guest", prompt, cb)
        }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, timeoutOverrideMs = 5_000)
            .runParallel(BrainWork.DETAILS,
                listOf("pehla sawal", "failwala sawal", "teesra sawal"))
        // Partial sach: safal hissa mila, fail naam se, sab-ok daava nahi.
        assertTrue(out is BrainOutcome.Success)
        val s = out as BrainOutcome.Success
        assertEquals("parallel_partial", s.state)
        assertTrue(s.text.contains("jawab"))
        assertTrue(s.settingsReport.contains("failwala"))
    }
}
