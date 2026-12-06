package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.32.0 (SPK-1..SPK-5) — deterministic speak turns, spoken-output
 * filter, tone-echo repair, address-name grounding.
 * Pure JVM tests: the policy is pure functions, no I/O of any kind.
 *
 * The user evidence under test (2026-12-06 19:48 IST): "10 sec baad
 * bolna" was misread as "stop turning on after 10 seconds" (action
 * NONE, waitMs 2000 default, replied at once); "warm bolo" made
 * Jarvis tell the USER to speak warmly; "Kushwaha ji" was
 * user-instructed (19:54 IST correction) — the address name comes
 * only from what the user tells Jarvis.
 */
class SpeakToneNameTest {

    // ---- SPK-1: delayed speak ------------------------------

    @Test
    fun delayedSpeakTenSeconds() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("10 sec baad bolna")
        assertTrue(action is TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak)
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals(10_000L, delayed.delayMs)
        assertEquals(TalkerReplyPolicy.DEFAULT_DELAYED_SPEAK_LINE, delayed.speakLine)
    }

    @Test
    fun delayedSpeakTwoMinutes() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("2 minute baad bolo")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals(120_000L, delayed.delayMs)
    }

    @Test
    fun delayedSpeakQuotedLine() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("10 sec baad 'good morning' bolo")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals(10_000L, delayed.delayMs)
        assertEquals("good morning", delayed.speakLine)
    }

    @Test
    fun delayedSpeakLineBeforeVerb() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("10 sec baad good morning bolo")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals("good morning", delayed.speakLine)
    }

    @Test
    fun delayedSpeakKiStripped() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("10 sec baad bolo ki main aa gaya")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals("main aa gaya", delayed.speakLine)
    }

    @Test
    fun delayedSpeakVagueThodiDer() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("thodi der baad bolo")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals(10_000L, delayed.delayMs)
    }

    @Test
    fun delayedSpeakDevanagari() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("१० सेकंड बाद बोलो")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals(10_000L, delayed.delayMs)
    }

    @Test
    fun delayedSpeakNeverMatchesReminder() {
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad yaad dilao"))
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad remind karo"))
    }

    @Test
    fun delayedSpeakNeverMatchesPlainWait() {
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("5 minute ruko"))
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad rukna"))
    }

    @Test
    fun delayedSpeakNeverMatchesQuestion() {
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad batao time kya hai"))
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad batao kya hua?"))
    }

    @Test
    fun delayedSpeakNeverMatchesMixedCommand() {
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad youtube kholo"))
        assertNull(TalkerReplyPolicy.parseDelayedSpeak("10 sec baad message bhej do"))
    }

    @Test
    fun delayedSpeakCappedAtTwoMinutes() {
        val action = TalkerReplyPolicy.parseDelayedSpeak("10 ghanta baad bolo")
        val delayed = action as TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        assertEquals(120_000L, delayed.delayMs)
    }

    // ---- SPK-4: speak exactly / repeat ---------------------

    @Test
    fun speakExactlyKushwahaJi() {
        val action = TalkerReplyPolicy.parseSpeakExactly("Kushwaha ji bolo")
        assertTrue(action is TalkerReplyPolicy.DeterministicSpeakAction.SpeakExactly)
        assertEquals(
            "Kushwaha ji",
            (action as TalkerReplyPolicy.DeterministicSpeakAction.SpeakExactly).line
        )
    }

    @Test
    fun speakExactlyLeadingVerb() {
        // 1.33.2 (R1): a leading echo verb only echoes a NAME-like
        // line — "bolo good morning" is a greeting, not an echo
        // (the planner greets naturally instead).
        val action = TalkerReplyPolicy.parseSpeakExactly("bolo Kushwaha ji")
        assertEquals(
            "Kushwaha ji",
            (action as TalkerReplyPolicy.DeterministicSpeakAction.SpeakExactly).line
        )
    }

    @Test
    fun speakExactlyLeadingVerbIgnoresNonNameLine() {
        // 1.33.2 (R1): "bolo good morning" must NOT echo — a
        // greeting is not a name, and the old parser echoed it.
        assertNull(TalkerReplyPolicy.parseSpeakExactly("bolo good morning"))
        assertNull(TalkerReplyPolicy.parseSpeakExactly("bolo time kya hai"))
    }

    @Test
    fun speakExactlyRepeatForms() {
        for (turn in listOf("ye bolo", "yeh bolo", "repeat karo", "dobara bolo", "phir se bolo")) {
            val action = TalkerReplyPolicy.parseSpeakExactly(turn)
            assertEquals(
                "$turn must be a repeat",
                TalkerReplyPolicy.DeterministicSpeakAction.RepeatLastSpoken, action
            )
        }
    }

    @Test
    fun speakExactlyNeverMatchesTone() {
        assertNull(TalkerReplyPolicy.parseSpeakExactly("warm bolo"))
        assertNull(TalkerReplyPolicy.parseSpeakExactly("warm tone me bolo"))
        assertNull(TalkerReplyPolicy.parseSpeakExactly("dheere bolo"))
    }

    @Test
    fun speakExactlyNeverMatchesCommand() {
        assertNull(TalkerReplyPolicy.parseSpeakExactly("youtube kholo bolo"))
        assertNull(TalkerReplyPolicy.parseSpeakExactly("bolo"))
    }

    // ---- SPK-5: address name -------------------------------

    @Test
    fun addressNameMujheBulao() {
        val action = TalkerReplyPolicy.parseAddressNameInstruction("mujhe Kushwaha ji bulao")
        assertEquals(
            "Kushwaha ji",
            (action as TalkerReplyPolicy.DeterministicSpeakAction.SetAddressName).name
        )
    }

    @Test
    fun addressNameMujheBolo() {
        val action = TalkerReplyPolicy.parseAddressNameInstruction("mujhe Priyadarshi bolo")
        assertEquals(
            "Priyadarshi",
            (action as TalkerReplyPolicy.DeterministicSpeakAction.SetAddressName).name
        )
    }

    @Test
    fun addressNameCallMe() {
        val action = TalkerReplyPolicy.parseAddressNameInstruction("call me Raj")
        assertEquals(
            "Raj",
            (action as TalkerReplyPolicy.DeterministicSpeakAction.SetAddressName).name
        )
    }

    @Test
    fun deterministicSpeakPrefersAddressOverEcho() {
        // "mujhe Kushwaha ji bolo" is an address instruction,
        // never an echo of "mujhe Kushwaha ji".
        val action = TalkerReplyPolicy.parseDeterministicSpeakTurn("mujhe Kushwaha ji bolo")
        assertTrue(action is TalkerReplyPolicy.DeterministicSpeakAction.SetAddressName)
        assertEquals(
            "Kushwaha ji",
            (action as TalkerReplyPolicy.DeterministicSpeakAction.SetAddressName).name
        )
    }

    @Test
    fun deterministicSpeakTurnRoutes() {
        assertTrue(
            TalkerReplyPolicy.parseDeterministicSpeakTurn("10 sec baad bolna")
                is TalkerReplyPolicy.DeterministicSpeakAction.DelayedSpeak
        )
        assertTrue(
            TalkerReplyPolicy.parseDeterministicSpeakTurn("Kushwaha ji bolo")
                is TalkerReplyPolicy.DeterministicSpeakAction.SpeakExactly
        )
        assertNull(TalkerReplyPolicy.parseDeterministicSpeakTurn("website banao"))
        assertNull(TalkerReplyPolicy.parseDeterministicSpeakTurn("kya haal hai"))
    }

    // ---- SPK-2: spoken-output filter ------------------------

    @Test
    fun internalLinesAreNeverSpeakable() {
        val internal = listOf(
            "GUARD_DRIFT detected — FGS restart",
            "SWARA_LATCHED, TTS_QUEUE_FULL",
            "API error: HTTP 500 from gemini",
            "Error code 403 — hub ne mana kar diya",
            "preview: http://localhost:8080/preview.html",
            "at com.jarvis.autonomous.agent.JarvisAgentEngine.runAutonomousLoop(JarvisAgentEngine.kt:5123)",
            "NullPointerException in LlmClient",
            "pairing token: abc123",
            "took 1234ms to load",
            "diagnostic: executor timed out",
            "{\"action\":\"WAIT\",\"waitMs\":2000}",
            "Shizuku server start karo ya Accessibility on karo",
            "FCM nudge sent, ws_key_error"
        )
        for (line in internal) {
            assertTrue(
                "must be internal (never spoken): $line",
                TalkerReplyPolicy.isInternalLine(line)
            )
            assertFalse(TalkerReplyPolicy.speakableLine(line))
        }
    }

    @Test
    fun normalLinesStaySpeakable() {
        val normal = listOf(
            "Haan bhai, bolo — main yahin hoon.",
            "Ho gaya bhai!",
            "Abhi ek kaam chal raha hai — uske baad tumhari baat ka jawab dunga.",
            "Bhai, jawab me error aa gaya — dobara bolo to phir se koshish karunga.",
            "Kushwaha ji",
            "Good morning bhai! Aaj kya karna hai?"
        )
        for (line in normal) {
            assertFalse(
                "must stay speakable: $line",
                TalkerReplyPolicy.isInternalLine(line)
            )
            assertTrue(TalkerReplyPolicy.speakableLine(line))
        }
    }

    // ---- SPK-3: tone-echo repair ----------------------------

    @Test
    fun toneEchoDropped() {
        // The repair also normalises trailing punctuation (a
        // removed clause leaves a stray comma/period behind).
        assertEquals(
            "Main sun raha hoon",
            TalkerReplyPolicy.fixToneEcho("Tum warm bolo, main sun raha hoon.")
        )
        assertEquals(
            "Haan bhai, sun raha hoon",
            TalkerReplyPolicy.fixToneEcho("Aap warm tone me bolo, haan bhai, sun raha hoon.")
        )
        assertEquals(
            "Theek hai",
            TalkerReplyPolicy.fixToneEcho("Warm tareeke se bolo, theek hai.")
        )
    }

    @Test
    fun toneEchoWholeReplyFallsBackToWarmAck() {
        assertEquals(
            TalkerReplyPolicy.TONE_ECHO_FALLBACK,
            TalkerReplyPolicy.fixToneEcho("Tum warm bolo.")
        )
        assertEquals(
            TalkerReplyPolicy.TONE_ECHO_FALLBACK,
            TalkerReplyPolicy.fixToneEcho("Aap gusse me mat bolo.")
        )
    }

    @Test
    fun toneEchoLeavesNormalReplyAlone() {
        assertEquals(
            "Bolo, kya karna hai?",
            TalkerReplyPolicy.fixToneEcho("Bolo, kya karna hai?")
        )
        assertEquals(
            "Haan bhai, website ban rahi hai",
            TalkerReplyPolicy.fixToneEcho("Haan bhai, website ban rahi hai.")
        )
    }

    // ---- SPK-5: name grounding ------------------------------

    @Test
    fun groundNameReplacesUngroundedSurname() {
        // The user's exact evidence (2026-12-06 19:48 IST) — when
        // Kushwaha is NOT the stored address name, it must never
        // be spoken as the address.
        val reply = "Are Kushwaha ji, aisi narazgi kyu? Main band nahi hone wali, batao kya help karu!"
        val grounded = TalkerReplyPolicy.groundNameInReply(reply, "")
        assertTrue(grounded.startsWith("Are bhai,"))
        assertFalse(grounded.contains("Kushwaha"))
    }

    @Test
    fun groundNameKeepsUserGivenName() {
        val reply = "Are Kushwaha ji, aisi narazgi kyu? Main band nahi hone wali, batao kya help karu!"
        val grounded = TalkerReplyPolicy.groundNameInReply(reply, "Kushwaha ji")
        assertTrue(grounded.contains("Kushwaha ji"))
    }

    @Test
    fun groundNameKeepsPriyadarshiAndBhai() {
        assertTrue(
            TalkerReplyPolicy.groundNameInReply("Are Priyadarshi ji, suno.", "")
                .contains("Priyadarshi ji")
        )
        assertTrue(
            TalkerReplyPolicy.groundNameInReply("Are bhai, suno.", "")
                .contains("bhai")
        )
    }

    @Test
    fun groundNameLeavesThirdPersonReferenceAlone() {
        val reply = "Rahul ji ko message bhej diya."
        assertEquals(reply, TalkerReplyPolicy.groundNameInReply(reply, ""))
        val afterSentence = "Theek hai. Rahul ji ko message bhej diya."
        assertEquals(afterSentence, TalkerReplyPolicy.groundNameInReply(afterSentence, ""))
    }

    @Test
    fun sanitizeReplyCombinesToneAndName() {
        // Tone echo + ungrounded name in one reply.
        val reply = "Are Kushwaha ji, tum warm bolo, main sun raha hoon."
        val clean = TalkerReplyPolicy.sanitizeReply(reply, "")
        assertFalse(clean.contains("Kushwaha"))
        assertFalse(clean.contains("warm bolo"))
        assertTrue(clean.startsWith("Are bhai,"))
    }
}
