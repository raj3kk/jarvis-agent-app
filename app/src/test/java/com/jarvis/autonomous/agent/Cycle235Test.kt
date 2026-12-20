package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.EkBrowser235
import com.jarvis.autonomous.live.LiveChatPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.3.5 — Live haath, login pakka, YouTube chat, ek browser
 * shareer, Muse-pattern bandhan. Pure policy test; phone
 * proof naam se alag (delivered != phone-verified).
 */
class Cycle235Test {

    @Test fun loginPakkaAurState() {
        assertTrue(SigninVerifyPolicy.pakka(
            "ChatGPT", "chatgpt.com",
            mapOf("accountBtn" to true, "composer" to true)))
        assertFalse(SigninVerifyPolicy.pakka(
            "ChatGPT", "chatgpt.com", mapOf("composer" to true)))
        assertTrue(SigninVerifyPolicy.shouldMarkLoggedIn(listOf("Gemini")))
        assertFalse(SigninVerifyPolicy.teenoPakka(listOf("Gemini")))
        assertEquals(setOf("Gemini", "ChatGPT"),
            SigninVerifyPolicy.decodeState(
                SigninVerifyPolicy.encodeState(
                    setOf("Gemini", "ChatGPT"), 1L)))
        assertTrue(SigninVerifyPolicy.clickPriority(
            "continue with google") <
            SigninVerifyPolicy.clickPriority("log in"))
        val diag = SigninVerifyPolicy.probeDiagLine(
            "Gemini", "gemini.google.com",
            mapOf("accountBtn" to true), "signin", "login", true)
        assertTrue(diag.startsWith("SIGNIN_PROBE"))
        assertFalse(diag.contains("password="))
    }

    @Test fun liveHaathRouteCoordGame() {
        assertEquals(LiveHaathPolicy.Route.PHONE,
            LiveHaathPolicy.routeDoTask("game khelo app kholo"))
        assertEquals(LiveHaathPolicy.Route.BROWSER,
            LiveHaathPolicy.routeDoTask("website par form bharo"))
        assertEquals(LiveHaathPolicy.Route.YOUTUBE_LIVE,
            LiveHaathPolicy.routeDoTask("youtube live jao"))
        assertEquals(540, LiveHaathPolicy.toPx(500, 1080))
        assertEquals(-1, LiveHaathPolicy.toPx(1001, 1080))
        assertTrue(LiveHaathPolicy.canvasTapAllowed(
            true, true, true, false))
        assertFalse(LiveHaathPolicy.canvasTapAllowed(
            false, true, true, false))
        assertFalse(LiveHaathPolicy.canvasTapAllowed(
            true, true, true, true))
        assertTrue(LiveHaathPolicy.interruptResult("tap_screen"))
        assertTrue(LiveHaathPolicy.sensitiveLabel("Buy ₹499"))
    }

    @Test fun youtubeChatShapeAurConfirm() {
        assertEquals(200, LiveChatPolicy.PAGE_SIZE)
        assertEquals("liveChat/messages", LiveChatPolicy.LIST_PATH)
        assertEquals(7000L, LiveChatPolicy.pollDelayMs(7000))
        assertEquals(5000L, LiveChatPolicy.pollDelayMs(100))
        assertEquals(30000L, LiveChatPolicy.pollDelayMs(999999))
        assertFalse(LiveChatPolicy.replySafe("dekho https://x.example"))
        assertFalse(LiveChatPolicy.replySafe("call 9876543210"))
        assertEquals(LiveChatPolicy.LiveTrigger.CONFIRM_DIALOG,
            LiveChatPolicy.liveTriggerDecision("start", true))
        assertEquals(LiveChatPolicy.LiveTrigger.STOP_NOW,
            LiveChatPolicy.liveTriggerDecision("stop", false))
    }

    @Test fun ekBrowserShareer() {
        assertEquals("Gemini (login tab)",
            EkBrowser235.laneTabName("gemini", "login"))
        assertEquals("AI Mode (guest tab)",
            EkBrowser235.laneTabName("aimode", "guest"))
        assertTrue(EkBrowser235.sachLine(3, 2).contains("Ek hi browser"))
        assertTrue(EkBrowser235.PARTIAL.contains("JobEngine"))
    }

    @Test fun musePatternBandhan() {
        assertEquals(MusePattern235.WindowDecision.HIJACK_BAND,
            MusePattern235.windowDecision("t1", null, true, true))
        assertEquals(MusePattern235.WindowDecision.CONTINUE_SAME,
            MusePattern235.windowDecision("t1", "t1", false, false))
        assertEquals("win-flow99-login",
            MusePattern235.windowId("Flow99 login!"))
        MusePattern235.StatusBus.clearForTest()
        assertTrue(MusePattern235.StatusBus.publish("live", "tap laga"))
        assertFalse(MusePattern235.StatusBus.publish("live", "tap laga"))
        assertTrue(MusePattern235.StatusBus.publish("live", "game chala"))
        assertFalse(MusePattern235.checkerTyped(emptyList()).pass)
        assertTrue(MusePattern235.checkerTyped(listOf(
            MusePattern235.TypedSaboot("test", "Cycle235", true))).pass)
        assertTrue(MusePattern235.deliveryLine(
            "2.3.5", 3, 5, true, false).contains("abhi delivered nahi"))
        assertTrue(MusePattern235.deliveryLine(
            "2.3.5", 5, 5, true, false).contains("phone-verified abhi nahi"))
        assertTrue(MusePattern235.raastaBadal(
            MusePattern235.Atka.BANDISH).contains("ruk kar"))
    }

    @Test fun rootFixVideoFileAwaaz() {
        // Video gate Flow ka: Flow pakka to baki adhoora bhi chalega.
        assertEquals(RootFix235.VideoGate.TRY_FLOW,
            RootFix235.videoGate(setOf("Flow"), false))
        assertEquals(RootFix235.VideoGate.TRY_FLOW,
            RootFix235.videoGate(emptySet(), true))
        assertEquals(RootFix235.VideoGate.LOGIN_CHAAHIYE,
            RootFix235.videoGate(setOf("Gemini"), false))
        assertTrue(RootFix235.videoLoginLine().contains("Flow"))
        // Brain Test human par 1-minute jhooth nahi.
        val human = RootFix235.brainTestFailLine(
            "human_required", "login line", 2, 0)
        assertTrue(human.contains("Ruka hai"))
        assertFalse(human.contains("1 minute"))
        assertTrue(RootFix235.brainTestFailLine(
            "timeout", "wajah", 61, 3).contains("61s me 3 try"))
        // File kachra: chrome saaf, asal jawab bache.
        assertEquals("File me kul 3 page hain bhai.",
            RootFix235.cleanChrome(
                "Skip to main content\nSign in\n" +
                    "File me kul 3 page hain bhai.\nSettings"))
        assertTrue(RootFix235.isChromeOnly(
            "Skip to main content\nNew chat\nHistory"))
        // Baseline purana jawab naya nahi; aage badha to naya hissa.
        assertEquals("", RootFix235.newReplyOnly(
            "Skip to main content\nPurana jawab", "Purana jawab"))
        assertEquals("Naya jawab",
            RootFix235.newReplyOnly(
                "Purana jawab\nNaya jawab", "Purana jawab"))
        assertEquals("Taza jawab",
            RootFix235.newReplyOnly("Taza jawab", "Purana jawab"))
        // Shown=spoken: transcript bina audio = Swara bolo.
        assertTrue(RootFix235.liveTurnNeedsSwara("jawab", 0L))
        assertFalse(RootFix235.liveTurnNeedsSwara("jawab", 3200L))
        assertFalse(RootFix235.liveTurnNeedsSwara("", 0L))
        // Terminal speak ek dobara, loop nahi.
        assertTrue(RootFix235.shouldRetrySpeak(true, false, false))
        assertFalse(RootFix235.shouldRetrySpeak(true, true, false))
        assertFalse(RootFix235.shouldRetrySpeak(false, false, false))
        assertFalse(RootFix235.shouldRetrySpeak(true, false, true))
    }

    @Test fun baatSdkBrowserSearchNahi() {
        // Baat/about/aaj-abhi akela live nahi — SDK reply.
        assertEquals(BaatRouting235.Route.BAAT_SDK,
            BaatRouting235.route("Bharat ke baare me batao"))
        assertEquals(BaatRouting235.Route.BAAT_SDK,
            BaatRouting235.route("aaj kaisa lag raha hai, baat karo"))
        assertEquals(BaatRouting235.Route.BAAT_SDK,
            BaatRouting235.route("abhi samjhayo ye kya hai"))
        assertFalse(BaatRouting235.isLiveResearch(
            "iske baare me batao"))
        // Asal taaza / saaf research = live research.
        assertTrue(BaatRouting235.isLiveResearch(
            "aaj ki khabar kya hai"))
        assertTrue(BaatRouting235.isLiveResearch(
            "Purnea mausam kaisa hai aaj"))
        assertTrue(BaatRouting235.isLiveResearch(
            "is par deep research karo"))
        assertTrue(BaatRouting235.isLiveResearch(
            "Patna train kitne baje hai"))
        // Media/browser kaam apne raste.
        assertEquals(BaatRouting235.Route.MEDIA,
            BaatRouting235.route("ek image banao billi ki"))
        assertEquals(BaatRouting235.Route.BROWSER_KAAM,
            BaatRouting235.route("website kholo aur login karo"))
    }

    @Test fun swipeSchemaMeHai() {
        assertTrue("SWIPE" in DecisionSchema.ACTIONS)
        assertEquals(70, DecisionSchema.ACTIONS.size)
    }
}
