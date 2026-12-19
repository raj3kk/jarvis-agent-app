package com.jarvis.autonomous.agent

import com.jarvis.autonomous.voice.GeminiLivePolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** 2.3.1 miss-fix — policy + asal wiring (adapter plan/retry/mode/file). */
class MissFix231Test {

    // ---- HUD clear / status jama nahi ----
    @Test fun hudStatusEkHiAurClear() {
        var lines = listOf("Helper: salah de raha hai")
        lines = MissFix231Policy.hudUpdate(lines, "Image ban rahi hai 5s")
        lines = MissFix231Policy.hudUpdate(lines, "Image ban rahi hai 6s")
        assertEquals(2, lines.size)
        assertTrue(lines.last().contains("6s"))
        lines = MissFix231Policy.hudUpdate(lines, "")
        assertEquals(listOf("Helper: salah de raha hai"), lines)
    }

    // ---- Media finish text bina ----
    @Test fun mediaFinishTextBina() {
        assertTrue(MissFix231Policy.mediaFinishReady(
            "image", listOf("blob:https://x/1"), 2, false))
        assertFalse(MissFix231Policy.mediaFinishReady(
            "image", listOf("blob:https://x/1"), 1, false))
        assertFalse(MissFix231Policy.mediaFinishReady(
            "image", listOf("https://x/a.png"), 3, true))
        assertEquals(listOf("https://x/new.png"),
            MissFix231Policy.newMediaUrls(
                listOf("https://x/old.png"),
                listOf("https://x/old.png", "https://x/new.png")))
    }

    // ---- Helper salah action ----
    @Test fun helperSalahDuplicateResendBand() {
        assertEquals(MissFix231Policy.HelperAction.NO_RESEND,
            MissFix231Policy.helperAction("page dheere load ho raha hai"))
        assertEquals(MissFix231Policy.HelperAction.RESEND_ONCE,
            MissFix231Policy.helperAction("prompt dobara bhejo"))
        assertEquals(MissFix231Policy.HelperAction.CLOSE_POPUPS,
            MissFix231Policy.helperAction("cookie popup band karo"))
        assertEquals(MissFix231Policy.HelperAction.WAIT,
            MissFix231Policy.helperAction("thodi der rukho"))
    }

    // ---- Live default / key jhooth / confirm shabd ----
    @Test fun liveDefaultSessionStopSeNahiMarta() {
        assertTrue(MissFix231Policy.liveDefaultAfterSessionStop(true))
        assertFalse(MissFix231Policy.liveDefaultAfterSessionStop(false))
    }

    @Test fun keyLineSach() {
        assertTrue(MissFix231Policy.keySuccessLine(
            MissFix231Policy.KeyState.PURANI_VERIFY, false)
            .contains("Pehle wali"))
        assertFalse(MissFix231Policy.keySuccessLine(
            MissFix231Policy.KeyState.PURANI_VERIFY, false)
            .contains("khud ban ke"))
        assertTrue(MissFix231Policy.keySuccessLine(
            MissFix231Policy.KeyState.NAYI_BANI, false)
            .contains("khud ban ke"))
    }

    @Test fun needsConfirmShabdSeema() {
        assertFalse(GeminiLivePolicy.needsConfirm(
            "browser_task", """{"goal":"sendwich ki recipe dhoondho"}"""))
        assertTrue(GeminiLivePolicy.needsConfirm(
            "do_task", """{"goal":"paisa send karo"}"""))
    }

    // ---- SDK captcha/model ----
    @Test fun sdkCaptchaEkRetryAurDeep() {
        assertTrue(MissFix231Policy.captchaRetryAllowed(0))
        assertFalse(MissFix231Policy.captchaRetryAllowed(1))
        assertTrue(MissFix231Policy.deepAsked("deep think karke batao"))
        assertEquals(GeminiSdkPolicy.THINKING_LITE_MODEL,
            GeminiSdkPolicy.modelFor(BrainWork.CHAT, true))
        assertEquals(GeminiSdkPolicy.FAST_MODEL,
            GeminiSdkPolicy.modelFor(BrainWork.DECIDE))
        // 403 permission captcha nahi hai
        assertEquals(GeminiSdkPolicy.FailKind.OTHER,
            GeminiSdkPolicy.classifyError("403 permission denied"))
    }

    // ---- Settings / memory / transcript ----
    @Test fun settingsParseAurSuffix() {
        val m = MissFix231Policy.parseSettingsRaw("ratio=9:16;count=x1")
        assertEquals("9:16", m["ratio"])
        assertTrue(MissFix231Policy.flowSettingsPromptSuffix(m)
            .contains("ratio: 9:16"))
        assertTrue(MissFix231Policy.patternLine("gemini", "image", 1, 20)
            .contains("image"))
        assertEquals("haan bhai theek hai",
            MissFix231Policy.transcriptJoin("haan bhai", "theek hai"))
    }

    // ---- Routing kinare: mode-strict fix lane khaali nahi ----
    @Test fun modeStrictFixLaneKhaaliNahi() {
        val live = BrainAuto.plan(BrainWork.LIVE_INFO,
            BrainLaneProvider.AUTO, BrainMode.LOGIN, true,
            BrainHealth(), 1_000_000L)
        assertTrue(live.isNotEmpty() &&
            live.all { it.provider == "aimode" && it.mode == "guest" })
        val video = BrainAuto.plan(BrainWork.VIDEO,
            BrainLaneProvider.AUTO, BrainMode.GUEST, true,
            BrainHealth(), 1_000_000L)
        assertTrue(video.isNotEmpty() &&
            video.all { it.provider == "flow" && it.mode == "login" })
    }

    // ---- Guest-file: plan me aimode nahi, login lane pehle ----
    @Test fun filePlanGuestNahi() {
        val p = BrainAuto.plan(BrainWork.FILE, BrainLaneProvider.AUTO,
            BrainMode.AUTO, true, BrainHealth(), 1_000_000L)
        assertTrue(p.isNotEmpty())
        assertFalse(p.any { it.provider == "aimode" })
        assertTrue(p.all { it.mode == "login" })
    }

    private class MockTransport(
        val onChat: (String, BrainCallback) -> Unit = { _, cb ->
            cb.onResult(mapOf("state" to "done", "reply" to "chat jawab"))
        },
        val onImage: (BrainCallback) -> Unit = { cb ->
            cb.onResult(mapOf("state" to "done", "reply" to "image bani"))
        }
    ) : BrainTransport {
        var chatCalls = 0; var imageCalls = 0; var videoCalls = 0
        override fun chat(provider: String, mode: String,
            prompt: String, cb: BrainCallback) { chatCalls++; onChat(provider, cb) }
        override fun image(provider: String, mode: String,
            prompt: String, cb: BrainCallback) { imageCalls++; onImage(cb) }
        override fun video(prompt: String, cb: BrainCallback) {
            videoCalls++
            cb.onResult(mapOf("state" to "done", "reply" to "video bana"))
        }
        override fun decide(trigger: String, context: String, cb: BrainCallback) =
            cb.onResult(mapOf("state" to "done", "reply" to "{}"))
        override fun chatWithFiles(provider: String, mode: String,
            prompt: String, files: List<Pair<String, ByteArray>>,
            cb: BrainCallback) =
            cb.onResult(mapOf("state" to "done", "reply" to "file jawab $provider"))
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            cb.onResult(mapOf("state" to "done", "reply" to "guest file jawab"))
    }

    private fun adapter(t: BrainTransport) = BrainAdapter(
        t, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
        timeoutOverrideMs = 5_000L, loggedIn = { true },
        statusTickMs = 0L, sleeper = { })

    // ---- bad_request image ko chat nahi banata ----
    @Test fun badRequestImageChatNahiBanta() = runBlocking {
        var first = true
        val t = MockTransport(onImage = { cb ->
            if (first) { first = false; cb.onError("bad_request", "bura") }
            else cb.onResult(mapOf("state" to "done", "reply" to "image bani"))
        })
        val longPrompt = "ek poster banao " + "x".repeat(200)
        val out = adapter(t).run(BrainWork.IMAGE, longPrompt)
        assertTrue(out is BrainOutcome.Success)
        assertEquals(0, t.chatCalls)
        assertTrue(t.imageCalls >= 2)
    }

    // ---- Fix-lane retry asal chalta hai (skip nahi) ----
    @Test fun fixLaneRetryAsalChalta() = runBlocking {
        var calls = 0
        val t = MockTransport(onImage = { cb ->
            calls++
            if (calls == 1) cb.onError("timeout", "der")
            else cb.onResult(mapOf("state" to "done", "reply" to "image bani"))
        })
        val out = adapter(t).run(BrainWork.IMAGE, "poster banao")
        assertTrue(out is BrainOutcome.Success)
        assertEquals(2, calls)
    }

    // ---- Supervisor solution kram execute hota hai ----
    @Test fun supervisorSolutionKram() {
        assertEquals(WorkSupervisorPolicy.Solution.HELPER_SALAH,
            WorkSupervisorPolicy.nextSolution(1, BrainWork.CHAT))
        assertEquals(WorkSupervisorPolicy.Solution.RETRY_SAME_LANE,
            WorkSupervisorPolicy.nextSolution(2, BrainWork.IMAGE))
        assertEquals(WorkSupervisorPolicy.Solution.SACH_BLOCKER,
            WorkSupervisorPolicy.nextSolution(4, BrainWork.CHAT))
    }
}
