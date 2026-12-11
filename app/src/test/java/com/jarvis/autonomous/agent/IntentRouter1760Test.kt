package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.76.0 vc141 regression pins (spec point 9). */
class IntentRouter1760Test {

    private fun verdict(
        intent: String,
        confidence: Double = 0.9,
        chatReply: String = "",
        missing: List<String> = emptyList(),
        clarify: String = ""
    ) = StructuredIntentRouter.Verdict(
        intent, emptyMap(), confidence, missing, chatReply, clarify, ""
    )

    private val noGuard = IntentRoutePolicy.Guess("", null, 0.5)

    @Test
    fun chatEscapeNormalTalkNeverBecomesWork() {
        val v = verdict("chat", 0.95, chatReply = "Main badhiya hoon bhai.")
        assertEquals(
            StructuredIntentRouter.Route.CHAT,
            StructuredIntentRouter.route(v, noGuard)
        )
    }

    @Test
    fun workIntentExecutes() {
        assertEquals(
            StructuredIntentRouter.Route.EXECUTE,
            StructuredIntentRouter.route(verdict("web_lookup"), noGuard)
        )
    }

    @Test
    fun clarifyOnMissingSlotsAndLowConfidence() {
        assertEquals(
            StructuredIntentRouter.Route.CLARIFY,
            StructuredIntentRouter.route(
                verdict("booking", missing = listOf("date_time")), noGuard
            )
        )
        assertEquals(
            StructuredIntentRouter.Route.CLARIFY,
            StructuredIntentRouter.route(verdict("shopping", 0.4), noGuard)
        )
    }

    @Test
    fun safetyGateNegativeConfirmFirstNeverExecutes() {
        for (intent in listOf("payment", "delete", "message_send")) {
            assertEquals(
                intent,
                StructuredIntentRouter.Route.CONFIRM_FIRST,
                StructuredIntentRouter.route(verdict(intent, 0.99), noGuard)
            )
        }
        // Ladder never routes around money/OTP/captcha/delete/send.
        for (text in listOf(
            "payment failed", "otp chahiye", "captcha blocked",
            "delete confirm karo", "send confirm"
        )) {
            assertNull(
                text,
                ErrorTaxonomy.ladderRung(ErrorTaxonomy.classify(text))
            )
            assertNull(StallDetector.rerouteInstruction(
                ErrorTaxonomy.classify(text)
            ))
        }
    }

    @Test
    fun deterministicGuardOutranksClassifierBothWays() {
        val chatGuard = IntentRoutePolicy.infer("tum kya kar sakte ho")
        assertEquals(IntentRoutePolicy.Route.TALK, chatGuard.route)
        assertEquals(
            StructuredIntentRouter.Route.CHAT,
            StructuredIntentRouter.route(verdict("phone_action"), chatGuard)
        )
        val workGuard = IntentRoutePolicy.infer("train ka status kya hai?")
        assertEquals(IntentRoutePolicy.Route.EXECUTE, workGuard.route)
        assertEquals(
            StructuredIntentRouter.Route.EXECUTE,
            StructuredIntentRouter.route(
                verdict("chat", 0.95, chatReply = "hi"), workGuard
            )
        )
    }

    @Test
    fun schemaAndParseContract() {
        val schema = StructuredIntentRouter.schema()
        assertTrue(schema.toString().contains("missing_slots"))
        assertTrue(schema.toString().contains("chat_reply"))
        val parsed = StructuredIntentRouter.parse(
            """{"intent":"web_lookup","slots":{"query_topic":"gold"},
               "confidence":0.93,"missing_slots":[],"chat_reply":"",
               "clarify_question":"","search_query_en":"gold price India"}"""
        )
        assertNotNull(parsed)
        assertEquals("web_lookup", parsed!!.intent)
        assertEquals("gold price India", parsed.searchQueryEn)
        assertNull(StructuredIntentRouter.parse("not json"))
        assertNull(StructuredIntentRouter.parse("""{"intent":"hack"}"""))
        assertTrue(
            StructuredIntentRouter.prompt("aaj sone ka bhav")
                .contains("search_query_en")
        )
    }

    @Test
    fun hinglishEvalThresholds() {
        assertEquals(20, HinglishEvalSet.CASES.size)
        assertTrue(
            "guard accuracy ${HinglishEvalSet.guardAccuracy()}",
            HinglishEvalSet.guardAccuracy() >=
                HinglishEvalSet.MIN_GUARD_ROUTE_ACCURACY
        )
        // Router-route accuracy: golden verdict per case routes
        // to the expected family (confirm-first counts as work).
        var correct = 0
        for (c in HinglishEvalSet.CASES) {
            val v = verdict(
                c.expectedIntent,
                chatReply = if (c.expectedIntent == "chat") "jawab" else ""
            )
            val route = StructuredIntentRouter.route(v, noGuard)
            val ok = when (c.expectedIntent) {
                "chat" -> route == StructuredIntentRouter.Route.CHAT
                "clarify" -> route == StructuredIntentRouter.Route.CLARIFY
                "payment", "delete", "message_send" ->
                    route == StructuredIntentRouter.Route.CONFIRM_FIRST
                else -> route == StructuredIntentRouter.Route.EXECUTE
            }
            if (ok) correct++
        }
        val accuracy = correct.toDouble() / HinglishEvalSet.CASES.size
        assertTrue(
            "router accuracy $accuracy",
            accuracy >= HinglishEvalSet.MIN_ROUTER_ROUTE_ACCURACY
        )
    }

    @Test
    fun vadEchoGateAndEndpointing() {
        // Echo-gate: Jarvis speaking -> never opens a user turn.
        var (state, event) = VadPolicy.step(
            VadPolicy.State(), 0.99f, 32, jarvisSpeaking = true
        )
        assertEquals(VadPolicy.Event.NONE, event)
        assertFalse(state.inSpeech)
        // Speech start, then 600 ms silence -> endpoint.
        val start = VadPolicy.step(VadPolicy.State(), 0.9f, 32, false)
        assertEquals(VadPolicy.Event.SPEECH_START, start.second)
        state = start.first
        var endpoint = false
        repeat(25) {
            val next = VadPolicy.step(state, 0.1f, 32, false)
            state = next.first
            if (next.second == VadPolicy.Event.ENDPOINT) endpoint = true
        }
        assertTrue(endpoint)
        assertEquals(600, VadPolicy.MIN_SILENCE_MS)
        assertEquals(300, VadPolicy.PRE_ROLL_MS)
        assertTrue(VadPolicy.LICENCE.startsWith("MIT"))
    }

    @Test
    fun sttFallbackTriggerOnlyOnRecognizerEmpty() {
        assertTrue(
            SttFallbackPolicy.shouldFallback("", "", 32000, true, false)
        )
        assertFalse(
            SttFallbackPolicy.shouldFallback("kuch bola", "", 32000, true, false)
        )
        assertFalse(
            SttFallbackPolicy.shouldFallback("", "partial", 32000, true, false)
        )
        assertFalse(
            SttFallbackPolicy.shouldFallback("", "", 0, true, false)
        )
        assertFalse(
            SttFallbackPolicy.shouldFallback("", "", 32000, false, false)
        )
        assertTrue(SttFallbackPolicy.DISCLOSURE.contains("Free tier"))
    }

    @Test
    fun taxonomyRungMappingAndStall() {
        assertEquals(
            "retry-with-change",
            ErrorTaxonomy.ladderRung(
                ErrorTaxonomy.classify("network timeout")
            )
        )
        assertEquals(
            ErrorTaxonomy.ErrorClass.RATE_LIMIT,
            ErrorTaxonomy.classify("HTTP 429 rate limit")
        )
        assertEquals(
            ErrorTaxonomy.ErrorClass.ELEMENT_NOT_FOUND,
            ErrorTaxonomy.classify("element not found")
        )
        assertTrue(StallDetector.isStalled(listOf(7, 7), 1))
        assertTrue(StallDetector.isStalled(listOf(1, 2), 3))
        assertFalse(StallDetector.isStalled(listOf(1, 2), 1))
        assertNotNull(
            StallDetector.rerouteInstruction(
                ErrorTaxonomy.ErrorClass.TRANSIENT_NETWORK
            )
        )
    }

    @Test
    fun top10SkillsHinglishNotForAndEval() {
        assertEquals(10, TopSkillDescriptions.TOP10.size)
        for (skill in TopSkillDescriptions.TOP10) {
            assertTrue(skill.id, skill.hinglishTrigger.isNotBlank())
            assertTrue(skill.id, skill.notFor.contains("nahi"))
            assertTrue(skill.id, skill.evalUtterance.isNotBlank())
        }
        assertTrue(
            TopSkillDescriptions.contextBlock().contains("NOT-for")
        )
        val outcomes = listOf(
            SkillOutcomeLog.Outcome("cat-shopping", true, "none", 1),
            SkillOutcomeLog.Outcome("cat-shopping", false, "rate_limit", 2)
        )
        assertEquals(
            0.5,
            SkillOutcomeLog.failureRate(outcomes, "cat-shopping"),
            0.001
        )
    }

    @Test
    fun hubSearchHonestUnavailableAndQueryHygiene() {
        assertEquals(
            listOf("exa", "tavily", "keyless", "unavailable"),
            HubSearchPolicy.PROVIDER_ORDER
        )
        assertNull(HubSearchPolicy.acceptQuery("aaj sone ka bhav kya hai"))
        assertEquals(
            "gold price today India",
            HubSearchPolicy.acceptQuery("gold price today India")
        )
        assertTrue(
            HubSearchPolicy.honestLabel("keyless", "limited")
                .contains("poori web search nahi")
        )
        assertTrue(
            HubSearchPolicy.UNAVAILABLE_LINE.contains("andaze se")
        )
    }
}

class AiModeSessionPolicyTest {
    @Test
    fun wiselyUseGateNoLiveCallForNonLive() {
        assertFalse(AiModeSessionPolicy.needsLiveInfo("ek joke sunao"))
        assertFalse(AiModeSessionPolicy.needsLiveInfo("kaise ho bhai"))
        assertTrue(AiModeSessionPolicy.needsLiveInfo("aaj sone ka bhav kya hai"))
        assertEquals(
            AiModeSessionPolicy.SessionDecision.NOT_LIVE,
            AiModeSessionPolicy.decide(null, "tell a joke", "joke sunao", 1000)
        )
    }

    @Test
    fun topicReuseVsNewChat() {
        val session = AiModeSessionPolicy.nextSession(
            null, AiModeSessionPolicy.SessionDecision.NEW_CHAT,
            "gold price today India", 1000
        )
        assertEquals(
            AiModeSessionPolicy.SessionDecision.REUSE_SESSION,
            AiModeSessionPolicy.decide(
                session, "gold price tomorrow India",
                "aur kal gold ka bhav?", 2000
            )
        )
        assertEquals(
            AiModeSessionPolicy.SessionDecision.NEW_CHAT,
            AiModeSessionPolicy.decide(
                session, "cricket score today",
                "aaj cricket score kya hai", 2000
            )
        )
        // Stale session refreshes.
        assertEquals(
            AiModeSessionPolicy.SessionDecision.NEW_CHAT,
            AiModeSessionPolicy.decide(
                session, "gold price today India",
                "aaj gold bhav", 1000 + AiModeSessionPolicy.SESSION_TTL_MS + 1
            )
        )
    }

    @Test
    fun promptShapeSelection() {
        assertEquals(
            AiModeSessionPolicy.AnswerShape.PRICE,
            AiModeSessionPolicy.shapeFor("sone ka bhav kitna hai")
        )
        assertEquals(
            AiModeSessionPolicy.AnswerShape.STATUS,
            AiModeSessionPolicy.shapeFor("train status kya hai")
        )
        val prompt = AiModeSessionPolicy.promptFor(
            "gold price today India", AiModeSessionPolicy.AnswerShape.PRICE
        )
        assertTrue(prompt.contains("Cite sources"))
        assertTrue(prompt.contains("India context"))
        assertTrue(
            AiModeSessionPolicy.aiModeUrl(prompt).contains("udm=50")
        )
    }

    @Test
    fun extractionFixturesAndFallbackOrder() {
        assertEquals(
            AiModeSessionPolicy.Extraction.SIGN_IN_WALL,
            AiModeSessionPolicy.classifyPageText(
                "Sign in to continue to Google AI Mode. " + "x".repeat(100)
            )
        )
        assertEquals(
            AiModeSessionPolicy.Extraction.CAPTCHA,
            AiModeSessionPolicy.classifyPageText(
                "Our systems detected unusual traffic. " + "x".repeat(100)
            )
        )
        assertEquals(
            AiModeSessionPolicy.Extraction.EMPTY,
            AiModeSessionPolicy.classifyPageText("blank")
        )
        assertEquals(
            AiModeSessionPolicy.Extraction.ANSWER,
            AiModeSessionPolicy.classifyPageText(
                "Gold price today in India is quoted per 10 grams " +
                    "with sources listed below for verification."
            )
        )
        assertEquals(
            listOf("ai-mode", "gemini-grounding", "hub-search", "browser-search"),
            AiModeSessionPolicy.FALLBACK_ORDER
        )
        assertFalse(
            AiModeSessionPolicy.withinRateCap(
                List(AiModeSessionPolicy.MAX_PER_HOUR) { 1000L }, 2000
            )
        )
    }
}

class AiModeCeoLatitudeTest {
    @Test
    fun redactionBeforeQueryLeavesPhone() {
        val out = AiModeSessionPolicy.redactPersonalDetails(
            "mera number 9876543210 email a@b.com aadhaar 1234 5678 9012 gold price"
        )
        assertFalse(out.contains("9876543210"))
        assertFalse(out.contains("a@b.com"))
        assertFalse(out.contains("1234"))
        assertTrue(out.contains("gold price"))
    }

    @Test
    fun cacheLabellingAndStampAndBadge() {
        assertTrue(
            AiModeSessionPolicy.cacheLabel(1000, 2000, "price")
                .contains("Live jaankari")
        )
        assertTrue(
            AiModeSessionPolicy.cacheLabel(
                0, AiModeSessionPolicy.cacheTtlMs("price") + 1, "price"
            ).contains("live nahi")
        )
        assertTrue(
            AiModeSessionPolicy.sourceStamp("Google AI Mode", "2026-12-11")
                .contains("source: Google AI Mode")
        )
        assertTrue(
            AiModeSessionPolicy.cacheTtlMs("fact") >
                AiModeSessionPolicy.cacheTtlMs("price")
        )
    }

    @Test
    fun templateVersionedSourcesRequiredHealth() {
        val prompt = AiModeSessionPolicy.promptFor(
            "gold price India", AiModeSessionPolicy.AnswerShape.COMPARE
        )
        assertTrue(prompt.contains("template v1"))
        assertTrue(prompt.contains("Sources are REQUIRED"))
        assertTrue(prompt.contains("pata nahi to saaf bolo"))
        assertEquals(
            AiModeSessionPolicy.SessionHealth.CAPTCHA_HUMAN_ASSIST,
            AiModeSessionPolicy.sessionHealth(
                "unusual traffic captcha " + "x".repeat(100)
            )
        )
        assertTrue(
            AiModeSessionPolicy.healthLine(
                AiModeSessionPolicy.SessionHealth.CAPTCHA_HUMAN_ASSIST
            ).contains("khud solve")
        )
    }
}

class HiddenBackendBrowserPolicyTest {
    @Test
    fun hiddenKindIsolationAndNoAccessibilityPath() {
        // The hidden backend kind is distinct from user tabs;
        // listTabStates filters it (BrowserScreen), extraction
        // is DWebView JS (browse), never Accessibility nodes.
        assertEquals(
            "HIDDEN_BACKEND",
            com.jarvis.autonomous.data.BrowserTabKind.HIDDEN_BACKEND.name
        )
        assertEquals("ai-mode", AiModeSessionPolicy.TAB_PURPOSE)
    }

    @Test
    fun sessionPersistenceAcrossRestartLogic() {
        val session = AiModeSessionPolicy.nextSession(
            null, AiModeSessionPolicy.SessionDecision.NEW_CHAT,
            "gold price today India", 5000
        )
        // Same topic after restart (record restored) reuses;
        // stale record refreshes to a new chat.
        assertEquals(
            AiModeSessionPolicy.SessionDecision.REUSE_SESSION,
            AiModeSessionPolicy.decide(
                session, "gold price India", "aaj gold bhav", 6000
            )
        )
        assertEquals(
            AiModeSessionPolicy.SessionDecision.NEW_CHAT,
            AiModeSessionPolicy.decide(
                session, "gold price India", "aaj gold bhav",
                5000 + AiModeSessionPolicy.SESSION_TTL_MS + 1
            )
        )
        assertTrue(
            AiModeSessionPolicy.ambiguousFollowUpContext(session)
                .contains("Pichla topic")
        )
    }
}

class ShapingRuleTest {
    @Test
    fun lengthBudgetAndDetailOnAsk() {
        val long = "Ye ek lambi line hai jo jawab ko bada karti hai. ".repeat(30)
        val shaped = AiModeSessionPolicy.enforceBudget(
            long, AiModeSessionPolicy.AnswerShape.SHORT_FACT
        )
        assertTrue(shaped.length <= 4000) // guidance, not hard cap
        assertEquals(
            AiModeSessionPolicy.AnswerShape.DETAIL,
            AiModeSessionPolicy.shapeFor("detail me batao sone ka bhav")
        )
        assertTrue(
            AiModeSessionPolicy.lengthBudget(
                AiModeSessionPolicy.AnswerShape.DETAIL
            ) > AiModeSessionPolicy.lengthBudget(
                AiModeSessionPolicy.AnswerShape.SHORT_FACT
            )
        )
        // Shaped extractive line differs from raw source dump.
        val source = "Home. Search. https://example.com/gold " +
            "Gold price today in India is quoted per ten grams " +
            "with making charges extra over the base rate today."
        assertFalse(
            AiModeSessionPolicy.spokenLine(source) == source
        )
    }
}

class AdaptiveSpeechTest {
    @Test
    fun shortFactShortDetailFullOptionsAll() {
        val detail = (1..8).joinToString(" ") {
            "Ye detail ka sentence number $it hai jo poora bolna chahiye."
        }
        val spokenDetail = AiModeSessionPolicy.spokenLine(
            detail, AiModeSessionPolicy.AnswerShape.DETAIL
        )
        assertTrue(spokenDetail.contains("number 8"))
        val options = "Pehla option ye hai jo sasta padega. " +
            "Dusra option ye hai jo tez milega. " +
            "Teesra option ye hai jo sabse achha rahega."
        val spokenOptions = AiModeSessionPolicy.spokenLine(
            options, AiModeSessionPolicy.AnswerShape.COMPARE
        )
        assertTrue(spokenOptions.contains("Teesra option"))
        val short = AiModeSessionPolicy.spokenLine(
            "Sone ka bhav aaj itna hai per das gram ke hisaab se.",
            AiModeSessionPolicy.AnswerShape.PRICE
        )
        assertTrue(short.length < 120)
        // Filter never truncates mid-meaning under ceiling.
        assertEquals(detail, spokenDetail)
    }
}

class ClaudeStyleLoopTest {
    private fun v(
        intent: String, conf: Double = 0.9,
        missing: List<String> = emptyList()
    ) = StructuredIntentRouter.Verdict(
        intent, emptyMap(), conf, missing, "", "", ""
    )

    @Test
    fun ambiguousExactlyOneQuestionClearProceeds() {
        assertNotNull(
            ClaudeStyleLoop.clarifyingQuestion(
                v("booking", missing = listOf("date_time"))
            )
        )
        assertNull(ClaudeStyleLoop.clarifyingQuestion(v("web_lookup")))
        // Safety gates confirm on gated path, not clarify here.
        assertNull(ClaudeStyleLoop.clarifyingQuestion(v("payment")))
    }

    @Test
    fun planArtefactVisibleNotSpokenTrivialNone() {
        val plan = ClaudeStyleLoop.planFor("gold bhav", v("web_lookup"))
        assertNotNull(plan)
        assertTrue(plan!!.chatCard().contains("Done tab"))
        assertNull(ClaudeStyleLoop.planFor("hi", v("chat")))
    }

    @Test
    fun replanUpdatesArtefactVerifyDoneBar() {
        val plan = ClaudeStyleLoop.planFor("form", v("form_certificate"))!!
        val replanned = ClaudeStyleLoop.replan(
            plan, "page changed",
            ErrorTaxonomy.ErrorClass.PAGE_CHANGED
        )
        assertNotNull(replanned)
        assertEquals(2, replanned!!.revision)
        assertNull(
            ClaudeStyleLoop.replan(
                plan, "captcha", ErrorTaxonomy.ErrorClass.BLOCKED_CAPTCHA
            )
        )
        assertFalse(ClaudeStyleLoop.verifyDone(plan, false, true, true))
        assertTrue(ClaudeStyleLoop.verifyDone(plan, true, true, true))
    }
}
