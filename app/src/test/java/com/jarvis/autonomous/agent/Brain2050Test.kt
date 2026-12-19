package com.jarvis.autonomous.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.5 Brain hybrid — routing/parse/mock-lane/AI-Studio-key policy. */
class Brain2050Test {

    @Test fun chatResearchImageVideoBrainLane() {
        for (w in listOf(BrainWork.CHAT, BrainWork.RESEARCH, BrainWork.DECIDE,
            BrainWork.LONGTERM, BrainWork.WEBSITE, BrainWork.CODE, BrainWork.DETAILS,
            BrainWork.IMAGE, BrainWork.VIDEO, BrainWork.LIVE_INFO, BrainWork.FILE)) {
            assertEquals("$w", BrainLane.BRAIN,
                BrainRouting.laneFor(w, brainEnabled = true, brainSelected = false, hasByokKey = true))
        }
    }

    @Test fun executorByokKeyHoTo() {
        assertEquals(BrainLane.BYOK,
            BrainRouting.laneFor(BrainWork.EXECUTOR, true, false, hasByokKey = true))
        assertEquals(BrainLane.BYOK,
            BrainRouting.laneFor(BrainWork.EXECUTOR, true, true, hasByokKey = true))
    }

    @Test fun keyNaHoBrainOnly() {
        assertEquals(BrainLane.BRAIN_ONLY,
            BrainRouting.laneFor(BrainWork.EXECUTOR, true, false, hasByokKey = false))
        assertNotNull(BrainRouting.brainOnlyLabel(hasByokKey = false, brainEnabled = true, brainSelected = false))
        assertNull(BrainRouting.brainOnlyLabel(hasByokKey = true, brainEnabled = true, brainSelected = false))
    }

    @Test fun brainOffToByok() {
        assertEquals(BrainLane.BYOK,
            BrainRouting.laneFor(BrainWork.CHAT, brainEnabled = false, brainSelected = false, hasByokKey = true))
        // Brain provider chuna hai to toggle off par bhi Brain lane
        assertEquals(BrainLane.BRAIN,
            BrainRouting.laneFor(BrainWork.CHAT, brainEnabled = false, brainSelected = true, hasByokKey = true))
    }

    @Test fun providerSahiJagah() {
        assertEquals("flow", BrainRouting.sdkProvider(BrainWork.VIDEO, BrainLaneProvider.AUTO))
        assertEquals("flow", BrainRouting.sdkProvider(BrainWork.VIDEO, BrainLaneProvider.CHATGPT))
        assertEquals("gemini", BrainRouting.sdkProvider(BrainWork.IMAGE, BrainLaneProvider.FLOW)) // image fix
        assertEquals("gemini", BrainRouting.sdkProvider(BrainWork.IMAGE, BrainLaneProvider.CHATGPT)) // 2.3.0 image fix
        assertEquals("gemini", BrainRouting.sdkProvider(BrainWork.IMAGE, BrainLaneProvider.AUTO))
        assertEquals("aimode", BrainRouting.sdkProvider(BrainWork.LIVE_INFO, BrainLaneProvider.AUTO))
        assertEquals("aimode", BrainRouting.sdkProvider(BrainWork.LIVE_INFO, BrainLaneProvider.GEMINI))
        assertEquals("chatgpt", BrainRouting.sdkProvider(BrainWork.CHAT, BrainLaneProvider.CHATGPT))
        assertEquals("gemini", BrainRouting.sdkProvider(BrainWork.CODE, BrainLaneProvider.GEMINI))
        assertEquals("auto", BrainRouting.sdkProvider(BrainWork.LONGTERM, BrainLaneProvider.AUTO))
        // Flow chat ke liye nahi — chat/research/code Gemini lane
        assertEquals("gemini", BrainRouting.sdkProvider(BrainWork.CHAT, BrainLaneProvider.FLOW))
        assertEquals("aimode", BrainRouting.sdkProvider(BrainWork.CHAT, BrainLaneProvider.AI_MODE))
    }

    @Test fun modeSahiJagah() {
        assertEquals("guest", BrainRouting.sdkMode(BrainWork.LIVE_INFO, BrainLaneProvider.AUTO, BrainMode.LOGIN))
        assertEquals("login", BrainRouting.sdkMode(BrainWork.CHAT, BrainLaneProvider.GEMINI, BrainMode.LOGIN))
        assertEquals("guest", BrainRouting.sdkMode(BrainWork.CHAT, BrainLaneProvider.CHATGPT, BrainMode.GUEST))
        assertEquals("login", BrainRouting.sdkMode(BrainWork.VIDEO, BrainLaneProvider.FLOW, BrainMode.LOGIN))
    }

    @Test fun flowGuestVideoImageHumanRequired() {
        assertNotNull(BrainRouting.preCheck(BrainWork.VIDEO, BrainLaneProvider.FLOW, BrainMode.GUEST))
        assertNotNull(BrainRouting.preCheck(BrainWork.IMAGE, BrainLaneProvider.FLOW, BrainMode.GUEST))
        assertNull(BrainRouting.preCheck(BrainWork.VIDEO, BrainLaneProvider.FLOW, BrainMode.LOGIN))
        assertNull(BrainRouting.preCheck(BrainWork.CHAT, BrainLaneProvider.GEMINI, BrainMode.GUEST))
    }

    @Test fun errorLineHinglishKabhiChupNahi() {
        assertTrue(BrainRouting.errorLine("human_required", "").contains("login", ignoreCase = true))
        assertTrue(BrainRouting.errorLine("quota_exceeded", "").contains("seema", ignoreCase = true))
        assertTrue(BrainRouting.errorLine("timeout", "").isNotBlank())
        assertTrue(BrainRouting.errorLine("kuch_bhi", "site band hai").contains("site band hai"))
        assertTrue(BrainRouting.errorLine("", "").isNotBlank())
    }

    @Test fun parseResultDeliveryFiles() {
        val r = mapOf<String, Any?>(
            "state" to "taiyaar",
            "delivery" to mapOf<String, Any?>(
                "text" to "Jawab hai",
                "media_items" to listOf(mapOf<String, Any?>(
                    "kind" to "image", "file_name" to "a.png",
                    "local_path" to "/data/a.png", "file_uri" to "content://x/1",
                    "mime" to "image/png", "size" to 123L
                ))
            )
        )
        val p = BrainRouting.parseResult(r)
        assertEquals("Jawab hai", p.text)
        assertEquals(1, p.files.size)
        assertEquals("a.png", p.files[0].fileName)
        assertEquals("/data/a.png", p.files[0].localPath)
    }

    @Test fun parseResultReplyFallback() {
        assertEquals("hi", BrainRouting.parseResult(mapOf("reply" to "hi")).text)
        assertEquals("", BrainRouting.parseResult(emptyMap()).text)
    }

    @Test fun promptPrefixLongtermWebsiteCodeDetails() {
        assertTrue(BrainRouting.promptPrefix(BrainWork.WEBSITE).contains("website", ignoreCase = true))
        assertTrue(BrainRouting.promptPrefix(BrainWork.CODE).contains("code", ignoreCase = true))
        assertTrue(BrainRouting.promptPrefix(BrainWork.LONGTERM).contains("plan", ignoreCase = true))
        assertTrue(BrainRouting.promptPrefix(BrainWork.DETAILS).contains("details", ignoreCase = true))
    }

    // ---- AI Studio key policy (key kabhi test/log me asli nahi) ----

    @Test fun aiStudioKeyExtract() {
        val fake = "AIza" + "A".repeat(35)
        assertEquals(fake, AiStudioKeyPolicy.extractKey("Your API key: $fake copy"))
        assertNull(AiStudioKeyPolicy.extractKey("key •••••••• masked hai"))
        assertNull(AiStudioKeyPolicy.extractKey("koi key nahi"))
    }

    @Test fun aiStudioSignInPehchan() {
        assertTrue(AiStudioKeyPolicy.isSignInPage("https://accounts.google.com/signin", ""))
        assertTrue(AiStudioKeyPolicy.isSignInPage("https://aistudio.google.com/apikey", "Sign in to continue"))
        assertTrue(!AiStudioKeyPolicy.isSignInPage("https://aistudio.google.com/apikey", "Create API key"))
    }

    @Test fun guestKeySachLine() {
        val line = AiStudioKeyPolicy.guestKeySachLine()
        assertTrue(line.contains("guest", ignoreCase = true))
        assertTrue(line.contains("signin", ignoreCase = true))
    }

    // ---- Mock lane (virtual test) ----

    private class FakeTransport(
        val behaviour: String
    ) : BrainTransport {
        var calls = 0
        var lastProvider = ""
        var lastMode = ""
        override fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback) {
            calls++; lastProvider = provider; lastMode = mode
            when (behaviour) {
                "ok" -> { cb.onPartial("aadha"); cb.onResult(mapOf("reply" to "pura jawab")) }
                "human" -> cb.onHumanRequired("login karo")
                "quota" -> cb.onError("quota_exceeded", "seema khatm")
                "never" -> Unit
                else -> cb.onError("provider_unavailable", "site down")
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
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) = chat("aimode", "guest", prompt, cb)
        override fun selfHelp(goal: String, cb: BrainCallback) =
            cb.onResult(mapOf("reply" to "CLICK: Create API key"))
        // Asal SDK dhacha record karo — nakli default success nahi (G-6).
        var lastProfileName = ""
        var lastProfilePrompt = ""
        var lastProfileKeys: Set<String> = emptySet()
        override fun analyze(fileName: String, bytes: ByteArray, question: String,
            cb: BrainCallback) = chat("analyze", fileName, question, cb)
        override fun section(provider: String, mode: String, section: String,
            cb: BrainCallback) = chat(provider, mode, section, cb)
        override fun flowSettings(settings: Map<String, Any?>, cb: BrainCallback) =
            chat("flow", "login", "settings", cb)
        override fun library(provider: String, mode: String, cb: BrainCallback) =
            chat(provider, mode, "library", cb)
        override fun command(command: String, confirmed: Boolean, cb: BrainCallback) =
            chat("command", confirmed.toString(), command, cb)
        override fun control(action: String, params: Map<String, Any?>,
            cb: BrainCallback) = chat("control", "guest", action, cb)
        override fun saveSettingProfile(profile: Map<String, Any?>, cb: BrainCallback) {
            lastProfileKeys = profile.keys
            chat("profile", "save", "save", cb)
        }
        override fun settingProfiles(cb: BrainCallback) =
            chat("profile", "list", "list", cb)
        override fun applySettingProfile(name: String, cb: BrainCallback) =
            chat("profile", "apply", name, cb)
        override fun chatWithSettingProfile(profileName: String, prompt: String,
            cb: BrainCallback) {
            lastProfileName = profileName; lastProfilePrompt = prompt
            chat("profile", "chat", prompt, cb)
        }
        override fun chatWithSettings(provider: String, mode: String, prompt: String,
            settings: Map<String, Any?>, cb: BrainCallback) =
            chat(provider, mode, prompt, cb)
    }

    @Test fun mockLaneSuccessPartial() = runBlocking {
        val fake = FakeTransport("ok")
        val adapter = BrainAdapter(fake, { BrainLaneProvider.CHATGPT }, { BrainMode.GUEST })
        val partials = mutableListOf<String>()
        val out = adapter.run(BrainWork.CHAT, "namaste") { partials.add(it) }
        assertTrue(out is BrainOutcome.Success)
        assertEquals("pura jawab", (out as BrainOutcome.Success).text)
        assertEquals("chatgpt", fake.lastProvider)
        assertEquals("guest", fake.lastMode)
        assertEquals(listOf("aadha"), partials)
    }

    @Test fun mockLaneHumanQuotaSaafFail() = runBlocking {
        val human = BrainAdapter(FakeTransport("human"), { BrainLaneProvider.AUTO }, { BrainMode.LOGIN })
            .run(BrainWork.CHAT, "hi")
        assertTrue(human is BrainOutcome.Failure)
        assertEquals("human_required", (human as BrainOutcome.Failure).code)
        val quota = BrainAdapter(FakeTransport("quota"), { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, timeoutOverrideMs = 5000)
            .run(BrainWork.RESEARCH, "hi")
        assertTrue(quota is BrainOutcome.Failure)
        assertTrue((quota as BrainOutcome.Failure).line.contains("seema", ignoreCase = true))
    }

    @Test fun mockLaneTimeoutSakht() = runBlocking {
        val adapter = BrainAdapter(FakeTransport("never"), { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, timeoutOverrideMs = 60)
        val out = adapter.run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals("timeout", (out as BrainOutcome.Failure).code)
    }

    @Test fun mockLaneFlowGuestVideoStrictUnavailable() = runBlocking {
        // 2.3.1 naam purana sach naya: video Flow fix hai, mode
        // Guest setting lane khaali nahi karegi — Flow login chalega.
        val fake = FakeTransport("ok")
        val out = BrainAdapter(fake, { BrainLaneProvider.FLOW }, { BrainMode.GUEST })
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Success)
        assertTrue(fake.calls > 0)
    }

    @Test fun mockWorkflowWebsiteCodeLongtermDetails() = runBlocking {
        for (w in listOf(BrainWork.WEBSITE, BrainWork.CODE,
            BrainWork.LONGTERM, BrainWork.DETAILS, BrainWork.RESEARCH,
            BrainWork.IMAGE, BrainWork.LIVE_INFO)) {
            val fake = FakeTransport("ok")
            val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.GUEST })
                .run(w, "kaam karo")
            assertTrue("$w", out is BrainOutcome.Success)
        }
        // 2.3.0 live research AI Mode guest fix, explicit se upar.
        val live = FakeTransport("ok")
        BrainAdapter(live, { BrainLaneProvider.GEMINI }, { BrainMode.AUTO })
            .run(BrainWork.LIVE_INFO, "mausam")
        assertEquals("aimode", live.lastProvider)
        assertEquals("guest", live.lastMode)
    }

    @Test fun mockWorkflowSdkSaareKaam() = runBlocking {
        val fake = FakeTransport("ok")
        val adapter = BrainAdapter(fake,
            { BrainLaneProvider.GEMINI }, { BrainMode.LOGIN })
        assertTrue(adapter.decide("lead", "ctx") is BrainOutcome.Success)
        assertTrue(adapter.library() is BrainOutcome.Success)
        assertTrue(adapter.section("new") is BrainOutcome.Success)
        assertTrue(adapter.flowSettings(mapOf("ratio" to "9:16")) is BrainOutcome.Success)
        assertTrue(adapter.selfHelp("atka hai") is BrainOutcome.Success)
        assertTrue(adapter.command("Gemini par mausam batao") is BrainOutcome.Success)
        assertTrue(adapter.control("library.list", emptyMap()) is BrainOutcome.Success)
        assertTrue(adapter.saveSettingProfile(mapOf(
            "name" to "x", "model_id" to "gemini", "profile" to "x",
            "requested_model" to "gemini", "strict" to true,
            "flow_settings" to mapOf("ratio" to "9:16"))) is BrainOutcome.Success)
        assertTrue(fake.lastProfileKeys.containsAll(
            setOf("name", "model_id", "profile", "requested_model", "strict", "flow_settings")))
        assertTrue(adapter.settingProfiles() is BrainOutcome.Success)
        assertTrue(adapter.applySettingProfile("x") is BrainOutcome.Success)
        // G-1: profile naam pehle, prompt baad me
        assertTrue(adapter.chatWithSettingProfile("x", "hi") is BrainOutcome.Success)
        assertEquals("x", fake.lastProfileName)
        assertEquals("hi", fake.lastProfilePrompt)
        assertTrue(adapter.analyze("a.pdf", byteArrayOf(1), "saar") is BrainOutcome.Success)
    }

    @Test fun mockLaneFileGuestExplicitStrict() = runBlocking {
        // Gemini+Guest file chal nahi sakta — bina bole guest upload nahi (G-9)
        val fake = FakeTransport("ok")
        val out = BrainAdapter(fake, { BrainLaneProvider.GEMINI }, { BrainMode.GUEST })
            .fileChat("saar batao", listOf("a.pdf" to byteArrayOf(1, 2)))
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(0, fake.calls)
        // 2.3.1 Auto file bina login: guest upload band, sach
        // human_required, koi lane nahi chalegi.
        val fake2 = FakeTransport("ok")
        val out2 = BrainAdapter(fake2, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .fileChat("saar batao", listOf("a.pdf" to byteArrayOf(1, 2)))
        assertTrue(out2 is BrainOutcome.Failure)
        assertEquals(0, fake2.calls)
    }
}
