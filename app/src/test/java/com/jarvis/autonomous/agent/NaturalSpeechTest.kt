package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NATURAL_SPEECH (version UNASSIGNED) — no start-ack, natural
 * Hinglish, result-first speech. Pure JVM tests.
 *
 * User order 2026-12-11: Jarvis must NOT say "ho raha hai" at the
 * start of a command; the whole system speaks like a natural human.
 */
class NaturalSpeechTest {

    // ---- ack-shaped filler is blocked ----

    @Test
    fun `only-ack lines are process lines`() {
        for (line in listOf(
            "Haan bhai, ho raha hai.",
            "Ho raha hai bhai.",
            "Plan ban raha hai.",
            "Kaam ho raha hai.",
            "Kaam chal raha hai.",
            "Theek hai bhai.",
            "Haan bhai.",
            "Theek hai bhai, ho raha hai.",
            "check karta hun",
            "Main check karta hun.",
            "check karke batata hun",
            "ruko batata hun",
            "dobara check karke bataunga"
        )) {
            assertTrue("must be blocked: $line", TalkerReplyPolicy.isThinkingOrProcessLine(line))
            assertEquals("must strip to nothing: $line", "", TalkerReplyPolicy.stripAckPrefix(line))
        }
    }

    @Test
    fun `genuine content survives the tightened filter`() {
        for (line in listOf(
            "Tumhara order abhi raste me hai, delivery ho rahi hai.",
            "Delivery ho rahi hai, kal tak aa jayega.",
            "Saat baje ka alarm laga diya hai.",
            "Theek hai, ruk gaya.",
            "Theek hai.",
            "Tumhara bhai kaam kar raha hai.",
            "2 minute ho gaye hain. Abhi GitHub push chal raha hai.",
            "Purane mails me bill dhoondh rahi hun — milte hi batati hun.",
            "Gmail me wo mail dhoondh ke batati hun."
        )) {
            assertFalse("must survive: $line", TalkerReplyPolicy.isThinkingOrProcessLine(line))
        }
    }

    @Test
    fun `ack opener is stripped, content is spoken`() {
        assertEquals(
            "Tumhara order kal aayega.",
            TalkerReplyPolicy.stripAckPrefix("Theek hai bhai, ho raha hai. Tumhara order kal aayega.")
        )
        assertEquals(
            "Tumhare email me 3 naye message hain.",
            TalkerReplyPolicy.stripAckPrefix(
                "Main check kar raha hoon. Tumhare email me 3 naye message hain."
            )
        )
        // Mid-answer genuine content is untouched.
        val answer = "Order nikal gaya hai. Delivery ho rahi hai, kal tak aa jayega."
        assertEquals(answer, TalkerReplyPolicy.stripAckPrefix(answer))
    }

    @Test
    fun `concrete promise stays, generic promise is filler`() {
        assertTrue(TalkerReplyPolicy.isConcretePromise("Purane mails me bill dhoondh rahi hun — milte hi batati hun."))
        assertFalse(TalkerReplyPolicy.isConcretePromise("check karke batata hun"))
        assertFalse(TalkerReplyPolicy.isConcretePromise("ruko batata hun"))
    }

    // ---- result speech: actual sentence, template fallback ----

    @Test
    fun `done speaks the result sentence not the template`() {
        val line = TalkerReplyPolicy.resultLine(
            ExecutorResult(
                commandId = "c1", status = ExecutorResultStatus.DONE,
                summary = "Saat baje ka alarm laga diya hai. Kal subah bajega."
            )
        )
        assertEquals("Saat baje ka alarm laga diya hai", line)
    }

    @Test
    fun `done with nothing speakable falls back to a varied template`() {
        val seen = mutableSetOf<String>()
        repeat(8) {
            val line = TalkerReplyPolicy.resultLine(
                ExecutorResult(
                    commandId = "c1", status = ExecutorResultStatus.DONE, summary = ""
                )
            )
            assertTrue(line.isNotBlank())
            assertFalse(TalkerReplyPolicy.isThinkingOrProcessLine(line))
            seen += line
        }
        assertTrue("templates must vary, saw: $seen", seen.size > 1)
    }

    @Test
    fun `failed speaks the reason sentence`() {
        val line = TalkerReplyPolicy.resultLine(
            ExecutorResult(
                commandId = "c1", status = ExecutorResultStatus.FAILED,
                summary = "WhatsApp login page par atka hai."
            )
        )
        assertEquals("WhatsApp login page par atka hai", line)
    }

    // ---- shuffle-bag + anti-repetition ----

    @Test
    fun `template bag never repeats until variants exhausted`() {
        val bag = NaturalSpeechPolicy.TemplateBag(listOf("a", "b", "c"), seed = 42L)
        val first = listOf(bag.next(), bag.next(), bag.next())
        assertEquals(setOf("a", "b", "c"), first.toSet())
        var previous = first.last()
        repeat(20) {
            val next = bag.next()
            assertFalse("bag repeated $next in a row", next == previous)
            previous = next
        }
    }

    @Test
    fun `spoken openers remember last twenty and hint`() {
        NaturalSpeechPolicy.SpokenOpeners.clear()
        assertEquals("", NaturalSpeechPolicy.SpokenOpeners.promptHint())
        NaturalSpeechPolicy.SpokenOpeners.record("Saat baje ka alarm laga diya hai.")
        NaturalSpeechPolicy.SpokenOpeners.record("Saat baje ka alarm laga diya hai.")
        assertEquals(listOf("saat baje ka"), NaturalSpeechPolicy.SpokenOpeners.recent())
        assertTrue(NaturalSpeechPolicy.SpokenOpeners.promptHint().contains("saat baje ka"))
        repeat(25) { NaturalSpeechPolicy.SpokenOpeners.record("Line number $it boli gayi.") }
        assertEquals(
            NaturalSpeechPolicy.SpokenOpeners.MAX_OPENERS,
            NaturalSpeechPolicy.SpokenOpeners.recent().size
        )
        NaturalSpeechPolicy.SpokenOpeners.clear()
    }

    @Test
    fun `prompt block bans the ack openers and carries examples`() {
        val block = NaturalSpeechPolicy.PROMPT_BLOCK
        for (banned in listOf("theek hai bhai", "ho raha hai", "check karta hun", "ruko")) {
            assertTrue("block must ban '$banned'", block.lowercase().contains(banned))
        }
        assertTrue(block.contains("Saat baje ka alarm laga diya hai")
            || block.contains("saat baje ka alarm laga diya hai"))
        assertTrue("few-shot exchanges present", block.count { it == '>' } >= 8)
    }

    // ---- SpeechTextShaper ----

    @Test
    fun `money verbalises in indian grouping`() {
        assertEquals(
            "Ek lakh pachaas hazaar rupaye bhej diye.",
            SpeechTextShaper.shape("₹1,50,000 bhej diye")
        )
        assertEquals(
            "Paanch sau rupaye lage.",
            SpeechTextShaper.shape("Rs. 500 lage")
        )
        assertEquals(
            "Dhai crore rupaye ka project hai.",
            SpeechTextShaper.shape("₹2.5 crore ka project hai")
        )
        assertEquals(
            "Dedh lakh log aaye.",
            SpeechTextShaper.shape("1.5 lakh log aaye")
        )
    }

    @Test
    fun `time verbalises only with a marker`() {
        assertEquals(
            "Kal saadhe saat baje uthna hai.",
            SpeechTextShaper.shape("Kal 7:30 baje uthna hai")
        )
        assertEquals(
            "Paune aath baje call hai.",
            SpeechTextShaper.shape("7:45 baje call hai")
        )
        assertEquals(
            "Sawa saat baje milte hain.",
            SpeechTextShaper.shape("7:15 baje milte hain")
        )
        // Bare ratio/score is left alone.
        assertEquals(
            "Score 7:30 par atka hai.",
            SpeechTextShaper.shape("Score 7:30 par atka hai")
        )
    }

    @Test
    fun `percent and punctuation shaping`() {
        assertEquals(
            "Battery pachaas percent hai.",
            SpeechTextShaper.shape("Battery 50% hai")
        )
        assertEquals(
            "Report ban gayi hai, Downloads me hai.",
            SpeechTextShaper.shape("**Report** ban gayi hai… Downloads me hai")
        )
    }

    @Test
    fun `shaper never rewrites plain digit runs`() {
        val line = "Number 9876543210 par OTP 482913 aaya hai."
        assertEquals(line, SpeechTextShaper.shape(line))
    }

    @Test
    fun `shaper is idempotent`() {
        val once = SpeechTextShaper.shape("₹1,50,000 kal 7:30 baje bhej dena, 50% advance hai")
        assertEquals(once, SpeechTextShaper.shape(once))
    }

    @Test
    fun `indian number words compose`() {
        assertEquals("ek lakh pachaas hazaar", SpeechTextShaper.indianNumberWords(150_000L))
        assertEquals("ek crore", SpeechTextShaper.indianNumberWords(10_000_000L))
        assertEquals(
            "ek crore teees lakh paintaalees hazaar chhah sau athhattar",
            SpeechTextShaper.indianNumberWords(12_345_678L)
        )
        assertEquals("", SpeechTextShaper.indianNumberWords(0L))
    }
}
