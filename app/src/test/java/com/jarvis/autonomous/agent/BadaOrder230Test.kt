package com.jarvis.autonomous.agent

import com.jarvis.autonomous.voice.GeminiLivePolicy
import org.junit.Assert.*
import org.junit.Test

/** 2.3.0 bada order — signin jad, fix routing, SDK, Live default. */
class BadaOrder230Test {

    // ---- Signin jad: labs.google ----
    @Test fun flowLabsGooglePakka() {
        val probe = mapOf("accountBtn" to true, "composer" to true)
        assertTrue(SigninVerifyPolicy.pakka("Flow", "labs.google", probe))
        assertTrue(SigninVerifyPolicy.hostAllowed("flow", "labs.google"))
    }

    @Test fun geminiAurChatgptHost() {
        val probe = mapOf("accountBtn" to true, "signedIn" to true)
        assertTrue(SigninVerifyPolicy.pakka("Gemini", "gemini.google.com", probe))
        assertTrue(SigninVerifyPolicy.pakka("ChatGPT", "chatgpt.com", probe))
        assertFalse(SigninVerifyPolicy.pakka("Gemini", "labs.google", probe))
        assertFalse(SigninVerifyPolicy.pakka("Flow", "gemini.google.com", probe))
        assertFalse(SigninVerifyPolicy.pakka("Gemini", "accounts.google.com", probe))
    }

    @Test fun guestComposerPakkaNahi() {
        // Guest ChatGPT/Gemini par composer hota hai — pakka nahi.
        val guest = mapOf("composer" to true)
        assertFalse(SigninVerifyPolicy.pakka("ChatGPT", "chatgpt.com", guest))
        assertFalse(SigninVerifyPolicy.pakka("Gemini", "gemini.google.com", guest))
        val guest2 = mapOf("composer" to true, "signedIn" to true)
        assertFalse(SigninVerifyPolicy.pakka("ChatGPT", "chatgpt.com", guest2))
    }

    @Test fun signInButtonHoToPakkaNahi() {
        val probe = mapOf(
            "accountBtn" to true, "composer" to true, "signInButton" to true)
        assertFalse(SigninVerifyPolicy.pakka("Gemini", "gemini.google.com", probe))
        val form = mapOf(
            "accountBtn" to true, "composer" to true, "password" to true)
        assertFalse(SigninVerifyPolicy.pakka("Gemini", "gemini.google.com", form))
    }

    @Test fun markSirfTeenoPar() {
        // 2.3.5 policy badli (Audit A Jad 5): loggedIn =
        // Gemini pakka; teeno ka sach teenoPakka alag. Purana
        // 3/3 niyam asal session ko "login nahi" dikhata tha.
        assertTrue(SigninVerifyPolicy.shouldMarkLoggedIn(listOf("Gemini")))
        assertTrue(SigninVerifyPolicy.shouldMarkLoggedIn(
            listOf("Gemini", "Flow")))
        assertFalse(SigninVerifyPolicy.shouldMarkLoggedIn(listOf("Flow")))
        assertFalse(SigninVerifyPolicy.teenoPakka(listOf("Gemini", "Flow")))
        assertTrue(SigninVerifyPolicy.teenoPakka(
            listOf("Gemini", "Flow", "ChatGPT")))
        assertTrue(SigninVerifyPolicy.isPartial(listOf("Gemini")))
        assertEquals("Flow", SigninVerifyPolicy.nextProvider(listOf("Gemini")))
        assertNull(SigninVerifyPolicy.nextProvider(
            listOf("Gemini", "Flow", "ChatGPT")))
    }

    @Test fun signInClickTextHindiBhi() {
        assertTrue(SigninVerifyPolicy.isSignInClickText("Sign in"))
        assertTrue(SigninVerifyPolicy.isSignInClickText("Continue with Google"))
        assertTrue(SigninVerifyPolicy.isSignInClickText("साइन इन करें"))
        assertTrue(SigninVerifyPolicy.isSignInClickText("Google se sign in"))
        assertFalse(SigninVerifyPolicy.isSignInClickText("Generate image"))
        assertFalse(SigninVerifyPolicy.isSignInClickText(""))
    }

    // ---- Fix routing ----
    @Test fun routingPakki() {
        assertEquals("gemini", FixedRoutingPolicy.fixedProvider(BrainWork.IMAGE))
        assertEquals("flow", FixedRoutingPolicy.fixedProvider(BrainWork.VIDEO))
        assertEquals("aimode", FixedRoutingPolicy.fixedProvider(BrainWork.LIVE_INFO))
        assertNull(FixedRoutingPolicy.fixedProvider(BrainWork.CHAT))
    }

    @Test fun searchResultSirfTeeno() {
        assertTrue(FixedRoutingPolicy.searchResultAllowed(BrainWork.IMAGE))
        assertTrue(FixedRoutingPolicy.searchResultAllowed(BrainWork.VIDEO))
        assertTrue(FixedRoutingPolicy.searchResultAllowed(BrainWork.LIVE_INFO))
        assertFalse(FixedRoutingPolicy.searchResultAllowed(BrainWork.CHAT))
        assertFalse(FixedRoutingPolicy.searchResultAllowed(BrainWork.CODE))
        assertFalse(FixedRoutingPolicy.searchResultAllowed(BrainWork.FILE))
    }

    @Test fun sdkSirfText() {
        assertTrue(FixedRoutingPolicy.sdkAllowed(BrainWork.CHAT))
        assertTrue(FixedRoutingPolicy.sdkAllowed(BrainWork.CODE))
        assertFalse(FixedRoutingPolicy.sdkAllowed(BrainWork.IMAGE))
        assertFalse(FixedRoutingPolicy.sdkAllowed(BrainWork.VIDEO))
        assertFalse(FixedRoutingPolicy.sdkAllowed(BrainWork.LIVE_INFO))
        assertFalse(FixedRoutingPolicy.sdkAllowed(BrainWork.FILE))
    }

    @Test fun brainAutoPlanFixRouting() {
        val health = BrainHealth()
        fun plan(work: BrainWork, loggedIn: Boolean = true) = BrainAuto.plan(
            work, BrainLaneProvider.AUTO, BrainMode.AUTO, loggedIn, health, 0L)
        assertTrue(plan(BrainWork.IMAGE).all { it.provider == "gemini" })
        assertTrue(plan(BrainWork.IMAGE).isNotEmpty())
        assertTrue(plan(BrainWork.VIDEO).all { it.provider == "flow" })
        assertTrue(plan(BrainWork.LIVE_INFO).all { it.provider == "aimode" })
        assertTrue(plan(BrainWork.LIVE_INFO, loggedIn = false)
            .all { it.provider == "aimode" && it.mode == "guest" })
        // Text chat: SDK guest pehla rasta.
        assertEquals("geminisdk", plan(BrainWork.CHAT).first().provider)
        assertEquals("guest", plan(BrainWork.CHAT).first().mode)
        // Bina login bhi SDK chat chale.
        assertEquals("geminisdk",
            plan(BrainWork.CHAT, loggedIn = false).first().provider)
    }

    @Test fun explicitChoiceFixSeUparNahi() {
        val health = BrainHealth()
        val img = BrainAuto.plan(BrainWork.IMAGE, BrainLaneProvider.CHATGPT,
            BrainMode.AUTO, true, health, 0L)
        assertTrue(img.all { it.provider == "gemini" })
        val live = BrainAuto.plan(BrainWork.LIVE_INFO, BrainLaneProvider.GEMINI,
            BrainMode.AUTO, true, health, 0L)
        assertTrue(live.all { it.provider == "aimode" })
        assertTrue(FixedRoutingPolicy.choiceSachLine(BrainWork.IMAGE, "chatgpt")
            .contains("Gemini"))
        assertEquals("", FixedRoutingPolicy.choiceSachLine(BrainWork.IMAGE, "gemini"))
    }

    @Test fun completionAlternativeLaneKeAndar() {
        val steps = FixedRoutingPolicy.completionSteps(BrainWork.IMAGE)
        assertEquals(FixedRoutingPolicy.CompletionStep.RETRY_SAME_LANE, steps.first())
        assertEquals(FixedRoutingPolicy.CompletionStep.SACH_BLOCKER, steps.last())
        assertTrue(FixedRoutingPolicy.blockerLine(BrainWork.LIVE_INFO, "timeout")
            .contains("live bol ke nahi"))
        assertFalse(FixedRoutingPolicy.sawalZaruri(false, false))
        assertTrue(FixedRoutingPolicy.sawalZaruri(true, false))
        assertTrue(FixedRoutingPolicy.sawalZaruri(false, true))
    }

    // ---- SDK policy ----
    @Test fun sdkModelDefault() {
        assertEquals("gemini-3.6-flash", GeminiSdkPolicy.modelFor(BrainWork.CHAT))
        assertEquals("gemini-flash-lite", GeminiSdkPolicy.modelFor(BrainWork.DECIDE))
        assertEquals(GeminiSdkPolicy.THINKING_LITE_MODEL,
            GeminiSdkPolicy.modelFor(BrainWork.CHAT, userAskedDeep = true))
        assertTrue(GeminiSdkPolicy.modelLabel(GeminiSdkPolicy.PRO_MODEL)
            .contains("Flash jawab"))
        assertEquals(8, GeminiSdkPolicy.MODELS.size)
        assertTrue(GeminiSdkPolicy.queueFull(3))
        assertFalse(GeminiSdkPolicy.queueFull(2))
        assertTrue(GeminiSdkPolicy.shouldNewChat("a", "b"))
        assertFalse(GeminiSdkPolicy.shouldNewChat("a", "a"))
        assertEquals(GeminiSdkPolicy.FailKind.CAPTCHA,
            GeminiSdkPolicy.classifyError("captcha aaya"))
        assertFalse(GeminiSdkPolicy.fallbackKhud(GeminiSdkPolicy.FailKind.CAPTCHA))
        assertTrue(GeminiSdkPolicy.fallbackKhud(GeminiSdkPolicy.FailKind.RATE_LIMIT))
    }

    // ---- Live default ----
    @Test fun liveDefaultPath() {
        assertEquals(GeminiLivePolicy.VoicePath.LIVE,
            GeminiLivePolicy.voicePath(true, true, true, true))
        // Mic khud kabhi nahi: user ne shuru nahi kiya to Live nahi.
        assertEquals(GeminiLivePolicy.VoicePath.SWARA_FALLBACK,
            GeminiLivePolicy.voicePath(true, true, false, true))
        assertEquals(GeminiLivePolicy.VoicePath.SWARA_FALLBACK,
            GeminiLivePolicy.voicePath(false, true, true, true))
        assertEquals("gemini-4-live", GeminiLivePolicy.modelFor(
            GeminiLivePolicy.Mode.LIVE))
        assertEquals("gemini-4-live-translate", GeminiLivePolicy.modelFor(
            GeminiLivePolicy.Mode.TRANSLATE))
        assertFalse(GeminiLivePolicy.toolsAllowed(GeminiLivePolicy.Mode.TRANSLATE))
        assertTrue(GeminiLivePolicy.fallbackLine("net").contains("Swara"))
        assertTrue(GeminiLivePolicy.isCommandTool("browser_task"))
        assertTrue(GeminiLivePolicy.needsConfirm(
            "do_task", "{\"goal\":\"upi payment karo\"}"))
        assertEquals(GeminiLivePolicy.ErrorKind.PROJECT_PERMISSION,
            GeminiLivePolicy.classifyError(403, "permission denied"))
        assertEquals(GeminiLivePolicy.ErrorKind.KEY_GALAT,
            GeminiLivePolicy.classifyError(401, "invalid api key"))
        assertFalse(GeminiLivePolicy.AFFECTIVE_DEFAULT)
        assertFalse(GeminiLivePolicy.CONTINUOUS_CAMERA_DEFAULT)
    }

    // ---- Supervisor jod 21:36 ----
    @Test fun supervisorIdleFetchZero() {
        assertFalse(WorkSupervisorPolicy.shouldTick(workRunning = false))
        assertTrue(WorkSupervisorPolicy.shouldTick(workRunning = true))
        assertEquals(1000L, WorkSupervisorPolicy.TICK_MS)
        assertFalse(WorkSupervisorPolicy.isStuck(true, 1000L, 5000L))
        assertTrue(WorkSupervisorPolicy.isStuck(true, 1000L, 25000L))
        assertFalse(WorkSupervisorPolicy.isStuck(false, 1000L, 99999L))
        assertEquals(WorkSupervisorPolicy.Solution.HELPER_SALAH,
            WorkSupervisorPolicy.nextSolution(1, BrainWork.IMAGE))
        assertEquals(WorkSupervisorPolicy.Solution.RETRY_SAME_LANE,
            WorkSupervisorPolicy.nextSolution(3, BrainWork.IMAGE))
        assertEquals(WorkSupervisorPolicy.Solution.ALT_RASTA,
            WorkSupervisorPolicy.nextSolution(3, BrainWork.CHAT))
        assertTrue(WorkSupervisorPolicy.statusLine(
            BrainWork.CHAT, 30000L, stuck = true).contains("solution"))
        assertFalse(WorkSupervisorPolicy.accessAllowed("upi", true, false))
        assertTrue(WorkSupervisorPolicy.accessAllowed("upi", true, true))
        assertTrue(WorkSupervisorPolicy.accessAllowed("browser", false, false))
    }
}
