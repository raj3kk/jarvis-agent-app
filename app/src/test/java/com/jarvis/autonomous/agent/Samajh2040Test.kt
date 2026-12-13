package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * 2.0.4-PRO (vc169) samajh+speed+HUD jad-fix.
 * Saboot: chat PDF 2026-12-13 1142 line-by-line.
 */
class Samajh2040Test {

    // 1) Resume purge / fake You
    @Test fun purgeSectionsMeAdhureWaleHain() {
        assertTrue(Samajh2040.PURGE_SECTIONS.contains("browser_tasks"))
        assertTrue(Samajh2040.PURGE_SECTIONS.contains("agent_plan"))
        assertTrue(Samajh2040.PURGE_SECTIONS.contains("loop_task"))
        assertTrue(Samajh2040.PURGE_SECTIONS.contains("run_inbox"))
        assertFalse(Samajh2040.PURGE_SECTIONS.contains("chat"))
        assertFalse(Samajh2040.PURGE_SECTIONS.contains("friend_memories"))
    }

    @Test fun chatPurgeFakeYouRepeatAurProcessHataye() {
        val lines = listOf(
            "You" to "flow99 p Kro login",
            "Jarvis" to "Resume kar raha hoon: flow99 p Kro login",
            "You" to "flow99 p Kro login",
            "You" to "flow99 p Kro login",
            "Jarvis" to "Plan (rev 1): login karo",
            "You" to "comedy sunao",
            "Jarvis" to "Pehla kaam rok diya, naya shuru",
            "Jarvis" to "Ek joke sunata hoon"
        )
        val out = Samajh2040.purgeChatLines(lines)
        assertEquals(1, out.count { it.second == "flow99 p Kro login" })
        assertTrue(out.none { it.second.startsWith("Resume kar raha") })
        assertTrue(out.none { it.second.startsWith("Plan (rev") })
        assertTrue(out.none { it.second.startsWith("Pehla kaam rok") })
        assertTrue(out.any { it.second == "comedy sunao" })
    }

    @Test fun greetingStatusResumeNahi() {
        assertFalse(Samajh2040.shouldResumeOn("hello jarvis"))
        assertFalse(Samajh2040.shouldResumeOn("kya hua"))
        assertFalse(Samajh2040.shouldResumeOn("comedy sunao"))
        assertTrue(Samajh2040.shouldResumeOn("adhure kaam resume karo"))
    }

    // 2+3) Plan/confirm loop
    @Test fun puraAuthorizationPehchano() {
        for (t in listOf("koi bhi comedy video chalao", "hn kro", "haan karo",
            "confirm karta hun", "jo bole the wahi karo", "tum khud se karo",
            "khud chun lo", "koi bhi chalega", "theek hai karo")) {
            assertTrue(t, Samajh2040.isFullAuthorization(t))
        }
        assertFalse(Samajh2040.isFullAuthorization("nahi karo"))
        assertFalse(Samajh2040.isFullAuthorization("comedy kya hoti hai"))
    }

    @Test fun retryAskAurPlanNarrationChatMeNahi() {
        assertNull(ChatLoopGuard.shapeChatLine("Browsing ruk gaya, dobara koshish karun?"))
        assertNull(ChatLoopGuard.shapeChatLine("Plan (rev 2): pehle ye phir wo"))
        assertNull(ChatLoopGuard.shapeChatLine("dobara koshish karun?"))
    }

    // 4) Claim evidence + date local
    @Test fun binaSabootClaimImaandaarLineBane() {
        val out = ChatLoopGuard.shapeChatLine("Instagram khol diya hai, post kar rahi hun.")
        assertTrue(out!!.contains("confirm nahi"))
        val out2 = ChatLoopGuard.shapeChatLine("Video chala di hai.")
        assertTrue(out2!!.contains("confirm nahi"))
        // Evidence wala claim pass
        val ok = ChatLoopGuard.shapeChatLine(
            "Video chal raha hai — screen par pause button dikh raha hai (com.google.android.youtube).")
        assertTrue(ok!!.contains("pause button"))
    }

    @Test fun dateTimeDayLocalClockSe() {
        val now = LocalDateTime.of(2026, 12, 13, 11, 43)
        assertEquals(Samajh2040.Kind.DATE, Samajh2040.classify("date kon sa hai"))
        assertEquals(Samajh2040.Kind.DATE, Samajh2040.classify("aaj kaun si tarikh hai"))
        assertEquals(Samajh2040.Kind.TIME, Samajh2040.classify("time kya hua hai"))
        assertEquals(Samajh2040.Kind.DAY, Samajh2040.classify("aaj kaun sa din hai"))
        val d = Samajh2040.dateTimeAnswer(Samajh2040.Kind.DATE, now)
        assertTrue(d, d.contains("13") && d.contains("2026"))
        assertFalse(d.contains("2025"))
        val t = Samajh2040.dateTimeAnswer(Samajh2040.Kind.TIME, now)
        assertTrue(t, t.contains("11") && t.contains("43"))
        val day = Samajh2040.dateTimeAnswer(Samajh2040.Kind.DAY, now)
        assertTrue(day, day.contains("Sunday") || day.contains("Ravivaar"))
    }

    // 5) Samajh pre-route
    @Test fun intentClassify() {
        assertEquals(Samajh2040.Kind.SCREEN, Samajh2040.classify("screen par kya show ho raha hai"))
        assertEquals(Samajh2040.Kind.STATUS, Samajh2040.classify("kya hua"))
        assertEquals(Samajh2040.Kind.CALL_CUT, Samajh2040.classify("call cut kro"))
        assertEquals(Samajh2040.Kind.CALL_CUT, Samajh2040.classify("phone kaat do"))
        assertEquals(Samajh2040.Kind.JOKE, Samajh2040.classify("comedy sunao"))
        assertEquals(Samajh2040.Kind.JOKE, Samajh2040.classify("ek joke sunao"))
        assertEquals(Samajh2040.Kind.STORY, Samajh2040.classify("kahani sunao"))
        assertEquals(Samajh2040.Kind.INSTAGRAM_POST,
            Samajh2040.classify("Instagram kholo post karo"))
        assertEquals(Samajh2040.Kind.NONE, Samajh2040.classify("train me safar pasand hai"))
        // raw status-sawaal search nahi banta
        assertTrue(Samajh2040.neverRawSearch("to kya karna hai abhi flow99 login"))
    }

    @Test fun contactFuzzyEmojiPartial() {
        val names = listOf("Mummy 💝", "Home", "Raj Kumar", "Papa Ji")
        assertEquals("Mummy 💝", Samajh2040.matchContact("Mummy", names))
        assertEquals("Mummy 💝", Samajh2040.matchContact("mummy/home a", names))
        assertEquals("Raj Kumar", Samajh2040.matchContact("raj", names))
        assertNull(Samajh2040.matchContact("xyzqq", names))
    }

    @Test fun multiStepSequenceSplit() {
        val steps = Samajh2040.splitSequence(
            "YouTube kholo video chalao phir back phir mummy ko call karo")
        assertEquals(3, steps.size)
        assertTrue(steps[0].contains("YouTube", true))
        assertTrue(steps[2].contains("mummy", true))
        assertEquals(1, Samajh2040.splitSequence("comedy sunao").size)
    }

    @Test fun screenDescribeSummary() {
        val s = Samajh2040.screenSummary(
            "com.instagram.android", listOf("Home", "Search", "Create", "Profile", ""))
        assertTrue(s, s.contains("Instagram"))
        assertTrue(s, s.contains("Create"))
        val empty = Samajh2040.screenSummary("unknown", emptyList())
        assertTrue(empty.contains("nahi dekh"))
    }

    // 6) Instagram
    @Test fun instagramPlanCaptionNode() {
        assertEquals("com.instagram.android", Samajh2040.INSTAGRAM_PACKAGE)
        assertTrue(Samajh2040.isCreateNode("Create", ""))
        assertTrue(Samajh2040.isCreateNode("", "New post"))
        assertFalse(Samajh2040.isCreateNode("Profile", ""))
        assertTrue(Samajh2040.isShareNode("Share", ""))
        assertTrue(Samajh2040.defaultCaption("").isNotBlank())
    }

    // 7) Duplicate + gender + mic
    @Test fun genderEkPersonaMicErrorChatMeNahi() {
        assertEquals("Main kar raha hoon.", Samajh2040.normalizePersona("Main kar rahi hun."))
        assertNull(ChatLoopGuard.shapeChatLine("Sun nahi paya, dobara bolo."))
        assertTrue(ChatLoopGuard.duplicateWindowMs("Koi bhi jawab") >= 5 * 60 * 1000L)
        assertEquals(ChatLoopGuard.duplicateKey("Kar raha hoon."),
            ChatLoopGuard.duplicateKey("kar raha hoon"))
    }

    // 8) Accessibility ek line
    @Test fun accessibilityEkChhotiLine() {
        val out = ChatLoopGuard.shapeChatLine(
            "Accessibility service band hai isliye screen nahi dekh sakta, " +
                "settings me jaakar on karo phir main sab kar dunga lambi warning")
        assertEquals(ResumeGate2010.ACCESSIBILITY_LINE, out)
        assertTrue(ResumeGate2010.ACCESSIBILITY_LINE.length < 180)
    }

    // 9) Speed constants + chhota jawab pehle
    @Test fun speedConstants() {
        assertTrue(Samajh2040.TTS_RATE_PERCENT >= 20)
        assertTrue(Samajh2040.LLM_PER_MODEL_TIMEOUT_MS <= 5_000L)
        assertTrue(Samajh2040.ROUTER_TIMEOUT_MS <= 4_000L)
        val short = Samajh2040.shortFirst("Pehli baat ye hai. Dusri lambi detail yahan hai. Teesri bhi.")
        assertTrue(short.startsWith("Pehli baat"))
        assertTrue(short.length < 120)
    }

    // 10) HUD live status
    @Test fun hudLiveStatusFormat() {
        val idle = Samajh2040.hudLines("IDLE", "Ready", emptyList())
        assertTrue(idle.isEmpty())
        val busy = Samajh2040.hudLines(
            "WORKING", "Instagram post kar raha hoon",
            listOf("Browser: page khol raha hai", "Research: jaankari dhoondh raha hai"))
        assertEquals(3, busy.size)
        assertTrue(busy[0].contains("Instagram"))
        assertTrue(busy[1].contains("Browser"))
    }

    @Test fun jokeSeedhaSunaoKhaliNahi() {
        assertTrue(Samajh2040.jokeFor(0).isNotBlank())
        assertTrue(Samajh2040.storyFor(0).length > 80)
    }
}
