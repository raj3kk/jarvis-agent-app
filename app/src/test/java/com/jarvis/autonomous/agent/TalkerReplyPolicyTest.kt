package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.8.0 (I2) — Talker reply-policy tests.
 * Pure JVM tests: the policy is pure functions, no I/O of any kind.
 *
 * The hard rule under test: only a DONE result may say "ho gaya".
 * Acks, timeouts, failures and blocks must never claim completion.
 */
class TalkerReplyPolicyTest {

    private fun command(workKind: ExecutorWorkKind = ExecutorWorkKind.LOOP, goal: String = "website banao") =
        ExecutorCommand(workKind = workKind, goal = goal)

    private fun result(status: ExecutorResultStatus, summary: String = "kaam ka natija", isLate: Boolean = false) =
        ExecutorResult(commandId = "c1", status = status, summary = summary, isLate = isLate)

    @Test
    fun noStartAckExistsAndAckShapeIsBlocked() {
        // NATURAL_SPEECH (user order 2026-12-11): there is NO
        // start-ack any more — ackFor/talkAckLine are deleted, and
        // the old ack wording is blocked by the process filter if
        // the model ever produces it.
        for (ack in listOf(
            "Haan bhai, ho raha hai.", "Ho raha hai bhai.",
            "Plan ban raha hai.", "Kaam ho raha hai."
        )) {
            assertTrue("ack shape must be blocked: $ack",
                TalkerReplyPolicy.isThinkingOrProcessLine(ack))
        }
    }

    @Test
    fun statusLineWithNoCommandSaysNothingRunning() {
        val line = TalkerReplyPolicy.statusLine(null, null, 0L)
        assertTrue(line.contains("koi kaam nahi chal raha"))
    }

    @Test
    fun statusLineNeverRepeatsGoalButChatLineDoes() {
        // 1.27.0 (R1): the spoken status never names the goal;
        // the chat variant does (chat is where the goal lives).
        val cmd = command(goal = "dukaan ki website")
        val fresh = TalkerReplyPolicy.statusLine(cmd, null, 20_000L)
        assertFalse("spoken status must never repeat the goal: $fresh", fresh.contains("dukaan ki website"))
        assertTrue(fresh.contains("Abhi-abhi shuru hua hai"))
        val older = TalkerReplyPolicy.statusLine(cmd, "GitHub push chal raha hai", 150_000L)
        assertFalse("spoken status must never repeat the goal: $older", older.contains("dukaan ki website"))
        assertTrue(older.contains("2 minute ho gaye hain"))
        assertTrue(older.contains("GitHub push chal raha hai"))
        val chat = TalkerReplyPolicy.statusChatLine(cmd, "GitHub push chal raha hai", 150_000L)
        assertTrue("chat status names the goal", chat.contains("dukaan ki website"))
        assertTrue(chat.contains("GitHub push chal raha hai"))
    }

    @Test
    fun statusLineNeverInventsAnActivity() {
        val cmd = command()
        val line = TalkerReplyPolicy.statusLine(cmd, "   ", 65_000L)
        assertFalse(line.contains("Step"))
        assertTrue(line.contains("Ek minute ho gaya hai"))
    }

    @Test
    fun doneResultSpeaksTheResultSentence() {
        // NATURAL_SPEECH: the spoken DONE line is the actual
        // result sentence (implicit confirmation); the template
        // is only the fallback when nothing speakable exists.
        // URLs/JSON/paths still never reach TTS (extractor).
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.DONE, "Project ban gaya."))
        assertEquals("Project ban gaya", line)
        val chat = TalkerReplyPolicy.resultChatLine(result(ExecutorResultStatus.DONE, "Project ban gaya."))
        assertTrue("chat DONE carries the summary", chat.contains("Project ban gaya."))
        val fallback = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.DONE, ""))
        assertTrue("fallback template is a completion line: $fallback",
            fallback.contains("Ho gaya") || fallback.contains("Kar diya"))
    }

    @Test
    fun failedResultSpeaksTheReason() {
        // NATURAL_SPEECH: FAILED speaks the reason sentence; the
        // varied template is only the fallback.
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.FAILED, "validation fail ho gaya."))
        assertEquals("validation fail ho gaya", line)
        val chat = TalkerReplyPolicy.resultChatLine(result(ExecutorResultStatus.FAILED, "validation fail ho gaya."))
        assertTrue("chat failure carries the summary", chat.contains("validation fail ho gaya."))
        val fallback = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.FAILED, ""))
        assertFalse("failure fallback must never claim completion: $fallback",
            fallback.contains("Ho gaya"))
        assertTrue(fallback.lowercase().contains("nahi ho paya"))
    }

    @Test
    fun blockedResultSpeaksWhatIsNeeded() {
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.BLOCKED, "jawab nahi aaya."))
        assertEquals("jawab nahi aaya", line)
        val fallback = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.BLOCKED, ""))
        assertTrue(fallback.contains("ruk gaya"))
        assertTrue(fallback.contains("Batao to aage badhaun."))
        val chat = TalkerReplyPolicy.resultChatLine(result(ExecutorResultStatus.BLOCKED, "jawab nahi aaya."))
        assertTrue("chat block carries the summary", chat.contains("jawab nahi aaya."))
    }

    @Test
    fun declinedResultIsShortAndNeverReAsks() {
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.DECLINED))
        assertTrue("short stopped line: $line",
            line in setOf("Ruk gaya.", "Theek hai, rok diya.", "Band kar diya hai."))
    }

    @Test
    fun timeoutResultKeepsWorkRunning() {
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.TIMEOUT))
        assertFalse(line.contains("Ho gaya"))
        assertTrue(line.contains("chalu hai"))
        assertTrue(line.contains("ho jayega to khud bata dungi."))
    }

    @Test
    fun cancelledBlankSummaryUsesShortStoppedLine() {
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.CANCELLED, ""))
        assertTrue("short stopped line: $line",
            line in setOf("Ruk gaya.", "Theek hai, rok diya.", "Band kar diya hai."))
    }

    @Test
    fun cancelledSupersedeSummaryIsChatOnly() {
        // 1.28.0 (F5/F22): the supersede line is fixed and never
        // names the new goal; the spoken CANCELLED line is always
        // the fixed line; the supersede summary lives in chat only.
        val supersede = TalkerReplyPolicy.supersededLine()
        assertFalse("supersede line must never name the goal", supersede.contains("nayi website"))
        assertTrue(supersede.contains("Pehla kaam rok diya"))
        val spoken = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.CANCELLED, supersede))
        assertTrue("spoken cancelled is the short stopped line: $spoken",
            spoken in setOf("Ruk gaya.", "Theek hai, rok diya.", "Band kar diya hai."))
        val chat = TalkerReplyPolicy.resultChatLine(result(ExecutorResultStatus.CANCELLED, supersede))
        assertEquals(supersede, chat)
    }

    @Test
    fun lateResultIsMarkedAsFollowUp() {
        val line = TalkerReplyPolicy.resultLine(result(ExecutorResultStatus.DONE, "Project ban gaya.", isLate = true))
        assertEquals("Der se hi sahi — Project ban gaya", line)
    }

    @Test
    fun busyLineNeverRepeatsGoalButChatLineDoes() {
        // 1.27.0 (R1): the spoken busy line never names the running
        // goal; the chat variant does.
        val line = TalkerReplyPolicy.busyLine()
        assertFalse("spoken busy line must never repeat the goal: $line", line.contains("dukaan ki website"))
        assertFalse("busy line is a blocker, not filler: $line",
            TalkerReplyPolicy.isThinkingOrProcessLine(line))
        val chat = TalkerReplyPolicy.busyChatLine("dukaan ki website")
        assertTrue("chat busy line names the running goal", chat.contains("dukaan ki website"))
    }

    @Test
    fun invalidCommandLineNamesFirstError() {
        val line = TalkerReplyPolicy.invalidCommandLine(listOf("MISSING_GOAL", "TIMEOUT_OUT_OF_RANGE: 1"))
        assertTrue(line.contains("MISSING_GOAL"))
    }

    @Test
    fun latencyBudgetsAreOrdered() {
        // Status answers are templated (fast). NATURAL_SPEECH:
        // the ack budget is gone with the ack itself.
        assertEquals(300L, TalkerReplyPolicy.TALKER_STATUS_TARGET_MS)
    }

    // ---- 1.9.0 (v2) — status from structured progress ----

    private fun planProgress(etaSeconds: Long = 90L, emittedAtMs: Long = 0L) = ExecutorProgress(
        commandId = "c1", stepIndex = 2, stepTotal = 5, stepLabel = "GitHub push",
        progressFraction = 0.4, etaSeconds = etaSeconds, emittedAtMs = emittedAtMs
    )

    private fun loopProgress(emittedAtMs: Long = 0L) = ExecutorProgress(
        commandId = "c1", stepIndex = 3, stepTotal = 0, stepLabel = "WhatsApp bhejna",
        progressFraction = -1.0, etaSeconds = -1L, emittedAtMs = emittedAtMs
    )

    @Test
    fun statusLineWithProgressNamesActivityAndEta() {
        val line = TalkerReplyPolicy.statusLine(
            command(), planProgress(), 120_000L, stalled = false, nowMs = 60_000L
        )
        // R1 (no-step): the label is named in plain words — never a
        // "Step N/M" count.
        assertTrue(line.contains("GitHub push"))
        assertFalse(line.contains("Step "))
        assertTrue(line.contains("lagbhag 1 minute aur"))
        assertTrue(line.contains("2 minute ho gaye hain"))
        // 1.27.0 (R1): the spoken progress status never names the goal.
        assertFalse("spoken status must never repeat the goal: $line", line.contains("website banao"))
        val chat = TalkerReplyPolicy.statusChatLine(
            command(), planProgress(), 120_000L, stalled = false, nowMs = 60_000L
        )
        assertTrue("chat status names the goal", chat.contains("website banao"))
        assertTrue(chat.contains("GitHub push"))
    }

    @Test
    fun statusLineWithLoopProgressNeverCarriesEtaOrNextStep() {
        val line = TalkerReplyPolicy.statusLine(
            command(), loopProgress(), 120_000L, stalled = false, nowMs = 60_000L
        )
        assertTrue(line.contains("WhatsApp bhejna"))
        assertFalse(line.contains("lagbhag"))
        assertFalse(line.contains("Step "))
        val progress = TalkerReplyPolicy.progressLine(loopProgress(), "Kuch aur")
        assertFalse("loops never invent a next activity", progress.contains("aage:"))
        assertEquals("⏳ $progress", TalkerReplyPolicy.progressChatLine(loopProgress(), "Kuch aur"))
    }

    @Test
    fun statusLineWithStaleProgressDegradesToElapsedOnly() {
        val stale = planProgress(emittedAtMs = 0L)
        val line = TalkerReplyPolicy.statusLine(
            command(), stale, 600_000L, stalled = true, nowMs = 600_000L
        )
        assertFalse("stale activity label must not be quoted", line.contains("GitHub push"))
        assertTrue(line.contains("10 minute ho gaye hain"))
        assertTrue(line.contains("Paanch minute se kaam wahin atka lag raha hai"))
    }

    @Test
    fun statusLineWithNoProgressDegradesToElapsedOnly() {
        val line = TalkerReplyPolicy.statusLine(command(), null, 60_000L, stalled = false, nowMs = 60_000L)
        assertTrue(line.contains("Ek minute ho gaya hai"))
        assertFalse(line.contains("Step "))
    }

    @Test
    fun progressLineVerbsAndNextStep() {
        val start = planProgress().copy(phase = "START")
        assertTrue(TalkerReplyPolicy.progressLine(start, "Supabase tables").contains("shuru hua"))
        assertTrue(TalkerReplyPolicy.progressLine(start, "Supabase tables").contains("aage: Supabase tables"))
        val done = planProgress().copy(phase = "DONE", stepIndex = 5)
        val doneLine = TalkerReplyPolicy.progressLine(done, "")
        // An activity "ho gaya" is fine — only a terminal DONE may
        // claim the whole task; the last unit names no next activity.
        assertTrue(doneLine.contains("ho gaya"))
        assertTrue(doneLine.contains("bas, khatm hone wala hai"))
        val mid = planProgress().copy(phase = "")
        assertTrue(TalkerReplyPolicy.progressLine(mid, "Supabase tables").contains("chal raha hai"))
    }

    // ---- 1.28.0 (F15/F3 + F10) — TALK ack + trivial fast path ----

    @Test
    fun trivialRepliesAreSpeakable() {
        // NATURAL_SPEECH: every trivial reply passes the process
        // filter by design (the old "sun raha hoon" reply was
        // silently swallowed by it).
        for (turn in listOf("haan", "theek hai", "shukriya", "kya haal hai")) {
            val reply = TalkerReplyPolicy.trivialReplyFor(turn)!!
            assertFalse("trivial reply must be speakable: $reply",
                TalkerReplyPolicy.isThinkingOrProcessLine(reply))
        }
    }

    @Test
    fun trivialRepliesMatchExactOnly() {
        assertEquals("Haan, bolo — kya karna hai?", TalkerReplyPolicy.trivialReplyFor("haan"))
        assertEquals("Theek hai.", TalkerReplyPolicy.trivialReplyFor("theek hai"))
        val thanks = TalkerReplyPolicy.trivialReplyFor("shukriya")!!
        assertTrue(thanks.lowercase().contains("koi baat nahi") || thanks.contains("Khushi hui"))
        assertTrue(TalkerReplyPolicy.trivialReplyFor("good morning")!!.contains("Good morning"))
        assertTrue(TalkerReplyPolicy.trivialReplyFor("kya haal hai")!!.contains("Sab badhiya"))
        // Exact-match only: longer turns, questions and work never match.
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("haan ji"))
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("haan, youtube kholo"))
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("shukriya, ab whatsapp bhejo"))
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("kya haal hai batao"))
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("youtube kholo"))
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor(""))
    }

    @Test
    fun trivialReplyTrimsWhitespace() {
        assertEquals("Theek hai.", TalkerReplyPolicy.trivialReplyFor("  theek hai  "))
    }

    // ---- 1.33.2 (J2/J3/J4) ----

    @Test
    fun trivialGreetingsAnswerLocally() {
        // 1.33.2 (J2): the recording's "hii" cost a 60 s cloud
        // round-trip and blocked the next turn. Greetings are
        // trivial — answered locally, no LLM call, no busy line.
        for (greeting in listOf("hii", "hi", "hello", "hey", "namaste")) {
            val reply = TalkerReplyPolicy.trivialReplyFor(greeting)
            assertTrue("'$greeting' must have a trivial reply", reply != null)
            assertTrue(reply!!.contains("kya karna hai") || reply.contains("kya plan hai"))
        }
        // Exact-match only: a greeting with more words is not trivial.
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("hii bhai"))
        assertEquals(null, TalkerReplyPolicy.trivialReplyFor("hello, kya haal hai"))
    }

    @Test
    fun offersBrowserSearchDetectsModelOffer() {
        // 1.33.2 (J3): the offer detector drives the cross-turn
        // approval — the next turn's "kro" answers THIS offer.
        assertTrue(
            TalkerReplyPolicy.offersBrowserSearch(
                "Par bhai, abhi iska koi official details nahi mil raha, " +
                    "tu bole toh browser pe direct search karke check karun?"
            )
        )
        assertTrue(TalkerReplyPolicy.offersBrowserSearch("Browser pe search karke dekhun?"))
        assertFalse(TalkerReplyPolicy.offersBrowserSearch("Browser khula hua hai."))
        assertFalse(TalkerReplyPolicy.offersBrowserSearch("Search karke batao"))
        assertFalse(TalkerReplyPolicy.offersBrowserSearch("Kya karna hai?"))
    }

    @Test
    fun looksLikeJsonSyntaxDetectsDecisionFragments() {
        // 1.33.2 (J1, layer 3): the speaker latch skips JSON
        // fragments — the recording's raw JSON was READ ALOUD.
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax("\"reply\": \"Hii bhai!\""))
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax("{ \"thought\": \"user wants\""))
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax("\"action\": \"NONE\""))
        assertFalse(TalkerReplyPolicy.looksLikeJsonSyntax("Hii bhai! Batao, kya karna hai?"))
        assertFalse(TalkerReplyPolicy.looksLikeJsonSyntax("Flow99 WhatsApp automation ke kaam aata hai."))
    }

    // ---- Samajhdar P4: silent skills (speak backstop) ----

    @Test
    fun skillPrefixStripsAndResultSurvives() {
        assertEquals(
            "Kaam ho gaya",
            TalkerReplyPolicy.stripSkillAnnouncements("Skill: Health Connect — Kaam ho gaya")
        )
        assertEquals(
            "Mausam saaf hai.",
            TalkerReplyPolicy.stripSkillAnnouncements("⏳ Skill: Weather — Mausam saaf hai.")
        )
    }

    @Test
    fun catalogSkillIdsNeverReachSpeech() {
        assertEquals(
            "se ho gaya bhai.",
            TalkerReplyPolicy.stripSkillAnnouncements("'cat-task-control' se ho gaya bhai.")
        )
        assertFalse(
            TalkerReplyPolicy.stripSkillAnnouncements("cat-email-management chal gaya, mail bhej diya.")
                .contains("cat-")
        )
    }

    @Test
    fun firstPersonSkillNarrationDropsWholeSentence() {
        assertEquals(
            "Mail bhej diya.",
            TalkerReplyPolicy.stripSkillAnnouncements(
                "Main email skill use kar raha hoon. Mail bhej diya."
            )
        )
        assertEquals(
            "",
            TalkerReplyPolicy.stripSkillAnnouncements(
                "'Health Connect' skill ke instructions follow kar raha hoon."
            )
        )
    }

    @Test
    fun plainAnswerAboutSkillsTabSurvives() {
        // No first-person mechanism verb — a genuine answer about
        // the tab is not an announcement.
        assertEquals(
            "Skills tab me sab dikhega.",
            TalkerReplyPolicy.stripSkillAnnouncements("Skills tab me sab dikhega.")
        )
        assertEquals(
            "Ho gaya bhai, parcel kal aayega.",
            TalkerReplyPolicy.stripSkillAnnouncements("Ho gaya bhai, parcel kal aayega.")
        )
    }

    @Test
    fun pureSkillAnnouncementIsInternalLine() {
        assertTrue(
            TalkerReplyPolicy.isInternalLine("Main weather skill use kar raha hoon.")
        )
        assertFalse(
            TalkerReplyPolicy.isInternalLine("Skill: Weather — Mausam saaf hai.")
        )
        assertFalse(TalkerReplyPolicy.isInternalLine("Mausam saaf hai."))
    }

    @Test
    fun sanitizeReplySilencesAnnouncementOnlyReply() {
        assertEquals(
            "",
            TalkerReplyPolicy.sanitizeReply(
                "Main ek skill use kar raha hoon.", ""
            )
        )
        // (fixToneEcho drops the trailing period — existing
        // sanitizer behaviour, not the skill strip.)
        assertEquals(
            "Ho gaya bhai",
            TalkerReplyPolicy.sanitizeReply("Skill: X — Ho gaya bhai.", "")
        )
    }

    @Test
    fun micStatusChatLineIsAlwaysNull() {
        // 1.33.2 (J4): the mic status line NEVER reaches chat.
        // The null return IS the policy — pinned so a future
        // "helpful" chat post cannot come back.
        assertEquals(null, TalkerReplyPolicy.micStatusChatLine("SYSTEM", "System mic ready + network OK"))
        assertEquals(null, TalkerReplyPolicy.micStatusChatLine("SYSTEM", "Sun raha hoon"))
    }
}
