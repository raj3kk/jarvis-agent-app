package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSurface1960Test {

    @Test fun internalNeverChatUserLineSurvives() {
        val s = ChatSurface1960.shape(
            "Plan: pehle subagent ko command dunga\n" +
                "{\"tool\":\"browser\",\"step\":3}\n" +
                "Bhai, train mil gayi hai, kal subah 6 baje ki hai."
        )
        assertEquals("Bhai, train mil gayi hai, kal subah 6 baje ki hai.", s.chatText)
        assertTrue(s.backgroundText.contains("subagent"))
        assertTrue(s.backgroundText.contains("tool"))
        assertEquals(s.chatText, s.spokenText)
    }

    @Test fun systemConversationSuppressed() {
        val s = ChatSurface1960.shape(
            "System: executor started\nStep 2: TAP_NODE batch\nGUARD_DRIFT detected"
        )
        assertNull(s.chatText)
        assertNull(s.spokenText)
        assertTrue(s.backgroundText.isNotBlank())
    }

    @Test fun spokenEqualsShownAckStrippedBoth() {
        val s = ChatSurface1960.shape("Ho raha hai, Bhai kaam ho gaya hai.")
        assertEquals("Bhai kaam ho gaya hai.", s.chatText)
        assertEquals(s.chatText, s.spokenText)
    }

    @Test fun ackOnlySuppressed() {
        assertNull(ChatSurface1960.shape("Ho raha hai.").chatText)
        assertNull(ChatSurface1960.shape("Soch raha hoon").chatText)
    }

    @Test fun detailListChatSpokenPointer() {
        val s = ChatSurface1960.shape(
            "Bhai, teen option mile hain.\n- Pehla ₹499\n- Doosra ₹699\n- Teesra ₹899"
        )
        assertTrue(s.chatText!!.contains("₹499"))
        assertFalse(s.spokenText!!.contains("₹499"))
        assertTrue(s.spokenText!!.contains("Detail chat me hai"))
    }

    @Test fun linkKeptInChatNotSpoken() {
        val s = ChatSurface1960.shape("Bhai, page ye raha.\nLink: https://flow99.in/login")
        assertTrue(s.chatText!!.contains("https://flow99.in/login"))
        assertFalse(s.spokenText!!.contains("https://"))
    }

    @Test fun longDumpCappedWithPointerNothingLost() {
        val long = (1..80).joinToString("\n") { "Bhai ye line number $it hai aur kaafi lambi hai samjhane ke liye." }
        val s = ChatSurface1960.shape(long)
        assertTrue(s.chatText!!.length <= ChatSurface1960.CHAT_MAX_CHARS + 90)
        assertTrue(s.chatText!!.contains(ChatSurface1960.DETAIL_POINTER))
        assertTrue(s.backgroundText.isNotBlank())
    }

    @Test fun classifyKinds() {
        assertEquals(ChatSurface1960.LineKind.INTERNAL,
            ChatSurface1960.classifyLine("subagent ko bola hai check kare"))
        assertEquals(ChatSurface1960.LineKind.INTERNAL,
            ChatSurface1960.classifyLine("{\"a\":1}"))
        assertEquals(ChatSurface1960.LineKind.DETAIL,
            ChatSurface1960.classifyLine("- ₹499 wala plan"))
        assertEquals(ChatSurface1960.LineKind.USER,
            ChatSurface1960.classifyLine("Bhai, ho gaya hai."))
    }

    @Test fun progressSummaryClean() {
        assertEquals("Website par kaam chal raha hai",
            ChatSurface1960.progressSummary("Browser step 4: querySelectorAll click"))
        assertEquals("Kaam chal raha hai",
            ChatSurface1960.progressSummary("GUARD_DRIFT ms=42"))
        assertEquals("Train dhoondh raha hai",
            ChatSurface1960.progressSummary("Train dhoondh raha hai"))
    }

    @Test fun ekMinuteSentenceNotMangled() {
        val s = ChatSurface1960.shape("Ek minute me train aa jayegi bhai.")
        assertEquals("Ek minute me train aa jayegi bhai.", s.chatText)
    }
}
