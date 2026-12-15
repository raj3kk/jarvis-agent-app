package com.jarvis.autonomous.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.6 training pack + guide-fix + HUD signin policy test. */
class BrainTrain2060Test {

    @Test fun classifyKaam() {
        assertEquals(BrainWork.VIDEO, BrainTrainPolicy.classify("ek video banao billi ki"))
        assertEquals(BrainWork.EXECUTOR, BrainTrainPolicy.classify("video chalao"))
        assertEquals(BrainWork.IMAGE, BrainTrainPolicy.classify("photo banao pahad ki"))
        assertFalse(BrainTrainPolicy.classify("meri photo bhejo") == BrainWork.IMAGE)
        assertEquals(BrainWork.LIVE_INFO, BrainTrainPolicy.classify("aaj sone ka bhav"))
        assertEquals(BrainWork.WEBSITE, BrainTrainPolicy.classify("website banao chai ki dukaan ki"))
        assertEquals(BrainWork.CODE, BrainTrainPolicy.classify("ye code fix karo"))
        assertEquals(BrainWork.LONGTERM, BrainTrainPolicy.classify("6 mahine ka business plan"))
        assertEquals(BrainWork.FILE, BrainTrainPolicy.classify("isme kya likha hai", hasFile = true))
        assertEquals(BrainWork.CHAT, BrainTrainPolicy.classify("kuch bhi bolo"))
        assertTrue(BrainTrainPolicy.isLocalClockAsk("date kya hai"))
    }

    @Test fun loginThrottle() {
        val now = 100_000_000L
        assertFalse(BrainTrainPolicy.shouldAskLogin(BrainWork.CHAT, false, 0, now))
        assertFalse(BrainTrainPolicy.shouldAskLogin(
            BrainWork.CHAT, true, now - 3_600_000L, now))
        assertTrue(BrainTrainPolicy.shouldAskLogin(
            BrainWork.VIDEO, true, now - 3_600_000L, now, userAskedLoginWork = true))
        assertTrue(BrainTrainPolicy.shouldAskLogin(BrainWork.CHAT, true, 0, now))
    }

    @Test fun selfHelpNiyam() {
        assertTrue(BrainTrainPolicy.selfHelpAllowed(
            BrainTrainPolicy.SelfHelpKind.BROWSER_STUCK, false))
        assertFalse(BrainTrainPolicy.selfHelpAllowed(
            BrainTrainPolicy.SelfHelpKind.BROWSER_STUCK, true))
        assertFalse(BrainTrainPolicy.selfHelpAllowed(
            BrainTrainPolicy.SelfHelpKind.CHAT_FAIL, false))
        assertFalse(BrainTrainPolicy.selfHelpAllowed(
            BrainTrainPolicy.SelfHelpKind.LOGIN_OTP_CAPTCHA, false))
    }

    @Test fun redactSuraksha() {
        val r = BrainTrainPolicy.redactForBrain(
            "mera password abc123 hai, otp 456789, number 9876543210, mail a@b.com")
        assertTrue(r.hadSecret)
        assertFalse(r.text.contains("abc123"))
        assertFalse(r.text.contains("456789"))
        assertFalse(r.text.contains("9876543210"))
        assertFalse(r.text.contains("a@b.com"))
        // DETAILS me diya text kaam hai — phone rehta hai, password nahi
        val d = BrainTrainPolicy.redactForBrain(
            "number 9876543210 password xyz", BrainWork.DETAILS)
        assertTrue(d.text.contains("9876543210"))
        assertFalse(d.text.contains("xyz"))
        // selfHelp goal redact
        val g = BrainTrainPolicy.redactForBrain("page atka, mail a@b.com")
        assertFalse(g.text.contains("a@b.com"))
    }

    @Test fun userLineSafeAurWajah() {
        for (code in listOf("quota_exceeded", "timeout", "human_required",
            "provider_unavailable", "lane_busy", "empty", "bad_request",
            "kill_switch", "strict_unavailable")) {
            val line = BrainAuto.finalLine(BrainWork.CHAT, code, "Gemini guest quota")
            assertTrue("$code: $line", BrainTrainPolicy.userLineSafe(line))
            assertTrue(line.contains("Wajah"))
        }
        assertFalse(BrainTrainPolicy.userLineSafe("Gemini se jawab aaya"))
    }

    @Test fun patternPack() {
        assertEquals(14, BrainTrainingPack2060.PATTERNS.size)
        assertFalse(BrainTrainingPack2060.hasPersonalDetail())
        assertFalse(TrainedPack2040.hasPersonalDetail())
        assertEquals("brain-video-sach",
            BrainTrainingPack2060.match("video banao billi ki")?.id)
        assertEquals("brain-login-ek-kadam",
            BrainTrainingPack2060.match("login karo")?.id)
        // Chhota trigger galat match nahi
        assertTrue(BrainTrainingPack2060.PATTERNS.all {
            p -> p.triggers.all { it.length >= 4 } })
    }

    @Test fun commandHostConfirmation() {
        val host = BrainRouting.parseResult(mapOf(
            "state" to "host_action_chahiye",
            "host_action" to mapOf("action" to "open_app", "target" to "YouTube")))
        assertEquals("open_app", host.hostAction?.action)
        assertTrue(host.text.contains("YouTube"))
        val confirm = BrainRouting.parseResult(mapOf(
            "state" to "confirmation_chahiye", "reply" to "Delete karun?"))
        assertTrue(confirm.text.contains("haan karo"))
        val mismatch = BrainRouting.parseResult(mapOf(
            "state" to "done",
            "delivery" to mapOf("text" to "taiyaar", "mismatch" to true,
                "wajah" to "2 ki jagah 1 file aayi",
                "media_items" to listOf(
                    mapOf("file_name" to "a.mp4", "local_path" to "/x/a.mp4")))))
        assertEquals(1, mismatch.files.size)
        assertTrue(mismatch.countMismatch.contains("1 file"))
    }

    @Test fun decideSach() {
        val ok = BrainCommandPolicy.parseDecision(
            """{"action":"reply","reason":"lead garam hai","needs_human":false}""")
        assertEquals("reply", ok.action)
        assertFalse(ok.needsHuman)
        val bad = BrainCommandPolicy.parseDecision("koi json nahi")
        assertEquals("human_se_pucho", bad.action)
        assertTrue(bad.needsHuman)
    }

    @Test fun signinPolicy() {
        assertTrue(BrainSigninPolicy.originAllowed("accounts.google.com"))
        assertFalse(BrainSigninPolicy.originAllowed("evil.example.com"))
        assertEquals(BrainSigninPolicy.PageState.CAPTCHA,
            BrainSigninPolicy.classify(mapOf("captcha" to true), "accounts.google.com"))
        assertEquals(BrainSigninPolicy.PageState.OTP,
            BrainSigninPolicy.classify(mapOf("otp" to true), "accounts.google.com"))
        assertEquals(BrainSigninPolicy.PageState.PASSWORD,
            BrainSigninPolicy.classify(mapOf("password" to true), "accounts.google.com"))
        assertTrue(BrainSigninPolicy.consentLine().contains("save nahi"))
        val chars = "secret".toCharArray()
        BrainSigninPolicy.wipe(chars)
        assertTrue(chars.all { it == '\u0000' })
    }

    private class SlowTransport : BrainTransport {
        var calls = 0
        override fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback) {
            calls++
            Thread {
                Thread.sleep(200)
                cb.onProgress("kaam chal raha hai")
                cb.onPartial("aadha jawab. ")
                cb.onResult(mapOf("reply" to "pura jawab."))
            }.start()
        }
        override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) =
            chat(provider, mode, prompt, cb)
        override fun video(prompt: String, cb: BrainCallback) = chat("flow", "login", prompt, cb)
        override fun decide(trigger: String, context: String, cb: BrainCallback) =
            chat("auto", "guest", trigger, cb)
        override fun chatWithFiles(provider: String, mode: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat(provider, mode, prompt, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat("aimode", "guest", prompt, cb)
    }

    @Test fun progressPartialAataHai() = runBlocking {
        val progress = mutableListOf<String>()
        val partials = mutableListOf<String>()
        val out = BrainAdapter(SlowTransport(), { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }).run(BrainWork.CHAT, "hi",
            onPartial = { partials.add(it) }, onProgress = { progress.add(it) })
        assertTrue(out is BrainOutcome.Success)
        assertTrue(progress.isNotEmpty())
        assertTrue(partials.isNotEmpty())
    }

    @Test fun dedupeWahiKaamEkBaar() = runBlocking {
        val fake = SlowTransport()
        val adapter = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
        val a = async { adapter.run(BrainWork.IMAGE, "billi ki photo") }
        val b = async { adapter.run(BrainWork.IMAGE, "billi ki photo") }
        assertTrue(a.await() is BrainOutcome.Success)
        assertTrue(b.await() is BrainOutcome.Success)
        assertEquals(1, fake.calls)
        delay(10)
    }

    @Test fun retryWaitGuide() {
        assertEquals(10_000L, BrainAuto.retryWaitMs("quota_exceeded"))
        assertEquals(0L, BrainAuto.retryWaitMs("human_required"))
        assertEquals(0L, BrainAuto.retryWaitMs("kill_switch"))
        assertTrue(BrainAuto.stopAfter("bad_request"))
    }
}
