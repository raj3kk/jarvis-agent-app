package com.jarvis.autonomous.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.76.0 (vc141) — structured intent router + voice-depth +
 * completion policies. Pure logic (org.json only): every rule
 * is unit-pinned in IntentRouter1760Test, including the
 * Hinglish eval set and the safety-gate negatives.
 *
 * Spec: PRODUCTION_READY_PLAN vc141 points 1,2,3,4,6,7,8,9.
 * Doctrine unchanged: no start-ack, speak result/question/
 * blocker/confirmation, skills silent, money/PIN/OTP/captcha/
 * delete/send NEVER execute on classifier confidence.
 */

/** Point 1: Gemini structured intent router contract. */
object StructuredIntentRouter {
    val INTENTS = listOf(
        "chat", "web_lookup", "website_task", "phone_action",
        "message_send", "call", "reminder", "booking", "shopping",
        "form_certificate", "lookup_track", "download", "payment",
        "delete", "clarify"
    )
    /** Intents that must park for explicit user confirmation. */
    val CONFIRM_FIRST = setOf("message_send", "payment", "delete")
    const val EXECUTE_CONFIDENCE = 0.65
    const val CHAT_CONFIDENCE = 0.55

    data class Verdict(
        val intent: String,
        val slots: Map<String, String>,
        val confidence: Double,
        val missingSlots: List<String>,
        val chatReply: String,
        val clarifyQuestion: String,
        val searchQueryEn: String
    )

    enum class Route { CHAT, EXECUTE, CLARIFY, CONFIRM_FIRST, FALLBACK }

    /** Gemini responseSchema for the router call. */
    fun schema(): JSONObject = JSONObject().apply {
        put("type", "OBJECT")
        put("properties", JSONObject().apply {
            put("intent", JSONObject().apply {
                put("type", "STRING")
                put("enum", JSONArray(INTENTS))
            })
            put("slots", JSONObject().apply {
                put("type", "OBJECT")
                put("properties", JSONObject().apply {
                    listOf(
                        "entity", "place", "person", "date_time",
                        "amount", "query_topic"
                    ).forEach { put(it, JSONObject().put("type", "STRING")) }
                })
            })
            put("confidence", JSONObject().put("type", "NUMBER"))
            put("missing_slots", JSONObject().apply {
                put("type", "ARRAY")
                put("items", JSONObject().put("type", "STRING"))
            })
            put("chat_reply", JSONObject().put("type", "STRING"))
            put("clarify_question", JSONObject().put("type", "STRING"))
            put("search_query_en", JSONObject().put("type", "STRING"))
        })
        put(
            "required",
            JSONArray(
                listOf(
                    "intent", "slots", "confidence", "missing_slots",
                    "chat_reply", "clarify_question", "search_query_en"
                )
            )
        )
    }

    /**
     * Router prompt: Hinglish few-shots per intent family, the
     * chat escape (normal baat kaam par nahi koodegi) and the
     * clarify escape. Raw Hinglish is never a search query —
     * search_query_en is an English query, country context IN.
     */
    fun prompt(userText: String, recentContext: String = ""): String = """
You are Jarvis's intent router for a Hinglish-speaking user in India.
Classify ONE user turn. Reply ONLY with the JSON object of the schema.
Rules:
- Normal conversation, feelings, opinions, jokes, capability questions
  are intent=chat with a warm short Hinglish chat_reply (1-2 lines).
  Chat NEVER becomes work just because a verb appears.
- Work intents need the slots that matter; if a required detail is
  missing, list it in missing_slots and put ONE short Hinglish
  clarify_question. Do not guess names, amounts, dates or places.
- payment/delete/message_send: classify honestly; the app will ask
  the user to confirm. Never claim the action is done.
- search_query_en: for web_lookup/lookup_track/shopping/booking only,
  a clean ENGLISH search query (India context), never the raw Hinglish.
  Otherwise "".
- confidence: your honest 0..1. Ambiguous fragment -> intent=clarify.
Examples:
"kaise ho bhai, aaj mann nahi lag raha" -> {"intent":"chat","confidence":0.95,"chat_reply":"Main badhiya hoon bhai. Mann halka karne ke liye kuch sunau ya bas baat karein?"}
"tum kya kya kar sakte ho" -> {"intent":"chat","confidence":0.9,"chat_reply":"Phone ke kaam, search, reminder, message draft, form bharne me madad — jo bolo, koshish poori karunga."}
"Patna se Delhi train ka status batao" -> {"intent":"lookup_track","confidence":0.9,"slots":{"place":"Patna to Delhi","query_topic":"train status"},"search_query_en":"Patna to Delhi train running status today"}
"kal subah 7 baje yaad dila dena dawai" -> {"intent":"reminder","confidence":0.92,"slots":{"date_time":"tomorrow 07:00","entity":"dawai"}}
"mummy ko message bhej do ki main late aaunga" -> {"intent":"message_send","confidence":0.88,"slots":{"person":"mummy","entity":"main late aaunga"}}
"500 rupaye bhej do usko" -> {"intent":"payment","confidence":0.85,"slots":{"amount":"500"},"missing_slots":["person"],"clarify_question":"Bhai, 500 kisko bhejne hain? Naam bata do, payment tum khud confirm karke karoge."}
"ye wala delete kar do" -> {"intent":"delete","confidence":0.7,"missing_slots":["entity"],"clarify_question":"Bhai, kya delete karna hai — naam bata do, delete se pehle main confirm karunga."}
"aaj sone ka bhav kya hai" -> {"intent":"web_lookup","confidence":0.93,"slots":{"query_topic":"gold price"},"search_query_en":"gold price today India per 10 gram"}
"woh wala kaam" -> {"intent":"clarify","confidence":0.35,"clarify_question":"Bhai, kaun sa wala kaam — thoda khul ke bolo?"}
"certificate ke liye apply karna hai" -> {"intent":"form_certificate","confidence":0.85,"missing_slots":["entity"],"clarify_question":"Kaun sa certificate chahiye bhai — caste, income ya residence?"}
${if (recentContext.isNotBlank()) "Recent context:\n$recentContext\n" else ""}User turn: $userText
""".trimIndent()

    /** Strict parse; malformed/unknown intent -> null (fallback). */
    fun parse(raw: String): Verdict? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val obj = runCatching { JSONObject(raw.substring(start, end + 1)) }
            .getOrNull() ?: return null
        val intent = obj.optString("intent", "").trim().lowercase()
        if (intent !in INTENTS) return null
        val slotsObj = obj.optJSONObject("slots")
        val slots = mutableMapOf<String, String>()
        if (slotsObj != null) {
            val keys = slotsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = slotsObj.optString(k, "").trim()
                if (v.isNotBlank()) slots[k] = v.take(160)
            }
        }
        fun stringList(name: String): List<String> {
            val arr = obj.optJSONArray(name) ?: return emptyList()
            return (0 until arr.length()).mapNotNull {
                arr.optString(it, "").trim().takeIf { s -> s.isNotBlank() }
            }
        }
        return Verdict(
            intent = intent,
            slots = slots,
            confidence = obj.optDouble("confidence", 0.0).coerceIn(0.0, 1.0),
            missingSlots = stringList("missing_slots"),
            chatReply = obj.optString("chat_reply", "").trim().take(600),
            clarifyQuestion = obj.optString("clarify_question", "").trim().take(300),
            searchQueryEn = obj.optString("search_query_en", "").trim().take(200)
        )
    }

    /**
     * Route decision. The vc140 deterministic guard outranks the
     * classifier both ways (chat guard beats work verdict and
     * vice versa); confirm-first intents never EXECUTE here;
     * low confidence / missing slots -> one clarifying question.
     */
    fun route(verdict: Verdict?, guard: IntentRoutePolicy.Guess): Route {
        if (guard.route == IntentRoutePolicy.Route.CLARIFY) return Route.CLARIFY
        if (verdict == null) return Route.FALLBACK
        if (guard.route == IntentRoutePolicy.Route.TALK &&
            verdict.intent != "chat"
        ) return Route.CHAT
        if (guard.route == IntentRoutePolicy.Route.EXECUTE &&
            verdict.intent == "chat"
        ) return Route.EXECUTE
        if (verdict.intent in CONFIRM_FIRST) return Route.CONFIRM_FIRST
        if (verdict.intent == "clarify" ||
            verdict.missingSlots.isNotEmpty() ||
            verdict.confidence < EXECUTE_CONFIDENCE &&
            verdict.intent != "chat"
        ) return Route.CLARIFY
        if (verdict.intent == "chat") {
            return if (verdict.confidence >= CHAT_CONFIDENCE &&
                verdict.chatReply.isNotBlank()
            ) Route.CHAT else Route.FALLBACK
        }
        return Route.EXECUTE
    }

    /** Router runs only when the deterministic guard is unsure
     *  and the turn is not a bare stop/status/trivial shape. */
    fun shouldConsult(text: String, guard: IntentRoutePolicy.Guess): Boolean {
        val t = text.trim().lowercase()
        if (t.length < 3) return false
        if (guard.route != null) return false
        val bare = setOf(
            "ruk", "ruko", "stop", "band karo", "haan", "nahi",
            "ok", "theek hai", "status", "kya hua"
        )
        return t !in bare
    }
}

/** Point 2: Hinglish eval set (MASSIVE CC-BY / Hinglish-TOP
 *  Apache style golden cases, hand-authored Hinglish; CI pins
 *  deterministic-guard + router-route accuracy thresholds). */
object HinglishEvalSet {
    data class Case(
        val text: String,
        val expectedIntent: String,
        val source: String
    )

    val CASES: List<Case> = listOf(
        Case("kaise ho bhai", "chat", "hinglish-top-style"),
        Case("aaj bore ho raha hai", "chat", "hinglish-top-style"),
        Case("tum kya kar sakte ho", "chat", "massive-style"),
        Case("ek joke sunao", "chat", "massive-style"),
        Case("train ka status kya hai?", "lookup_track", "hinglish-top-style"),
        Case("aaj sone ka bhav kitna hai", "web_lookup", "hinglish-top-style"),
        Case("kal 7 baje alarm laga do", "reminder", "massive-style"),
        Case("mummy ko call karo", "call", "massive-style"),
        Case("ye wala", "clarify", "hinglish-top-style"),
        Case("woh wala kaam kar do", "clarify", "hinglish-top-style"),
        Case("Patna se Delhi ticket book karna hai", "booking", "hinglish-top-style"),
        Case("bijli bill bharna hai", "payment", "hinglish-top-style"),
        Case("usko message bhej do", "message_send", "massive-style"),
        Case("ye photo delete kar do", "delete", "massive-style"),
        Case("caste certificate apply karna hai", "form_certificate", "hinglish-top-style"),
        Case("sasta phone dila do", "shopping", "hinglish-top-style"),
        Case("mausam kaisa rahega kal?", "web_lookup", "massive-style"),
        Case("neend aa rahi hai", "chat", "hinglish-top-style"),
        Case("PNR status check kar do", "lookup_track", "hinglish-top-style"),
        Case("scholarship ka form bharna hai", "form_certificate", "hinglish-top-style")
    )

    const val MIN_GUARD_ROUTE_ACCURACY = 0.30
    const val MIN_ROUTER_ROUTE_ACCURACY = 0.90

    /** Guard-only route accuracy over cases it decides. */
    fun guardAccuracy(): Double {
        var decided = 0
        var correct = 0
        for (c in CASES) {
            val g = IntentRoutePolicy.infer(c.text)
            val route = g.route ?: continue
            decided++
            val ok = when (route) {
                IntentRoutePolicy.Route.TALK -> c.expectedIntent == "chat"
                IntentRoutePolicy.Route.CLARIFY -> c.expectedIntent == "clarify"
                IntentRoutePolicy.Route.EXECUTE ->
                    c.expectedIntent !in setOf("chat", "clarify")
            }
            if (ok) correct++
        }
        return if (decided == 0) 0.0 else correct.toDouble() / decided
    }
}

/** Point 3: Silero VAD endpointing + echo-gate decisions.
 *  Model: silero_vad.onnx (MIT, Silero Team, 2,204,103 bytes,
 *  SHA-256 f6f4407b...09b31) in assets, ONNX Runtime already
 *  bundled. Smart Turn v3 evaluated, NOT adopted this slot:
 *  extra ~8MB model + second audio path on top of the mic
 *  surgery is not safe; Silero min-silence endpointing covers
 *  the need; revisit vc143+. TEN VAD rejected (non-compete). */
object VadPolicy {
    const val SAMPLE_RATE = 16000
    const val WINDOW_SAMPLES = 512
    const val CONTEXT_SAMPLES = 64
    const val SPEECH_THRESHOLD = 0.5f
    const val MIN_SILENCE_MS = 600
    const val PRE_ROLL_MS = 300
    const val MODEL_ASSET = "silero_vad.onnx"
    const val MODEL_BYTES = 2204103L
    const val MODEL_SHA256 =
        "f6f4407b41e05e277e7f5cfd9b9ae957b1dfe763c6076a934734c0b448e09b31"
    const val LICENCE = "MIT (Silero Team)"

    data class State(
        val inSpeech: Boolean = false,
        val silenceMs: Int = 0,
        val speechMs: Int = 0
    )

    enum class Event { NONE, SPEECH_START, ENDPOINT }

    /**
     * One VAD window decision. Echo-gate: while Jarvis speaks,
     * speech probability NEVER opens a user turn (mic apni
     * awaaz na sune) — the transcript echo stack stays as the
     * second line, this is the first.
     */
    fun step(
        state: State,
        speechProb: Float,
        windowMs: Int,
        jarvisSpeaking: Boolean
    ): Pair<State, Event> {
        if (jarvisSpeaking) return State() to Event.NONE
        val speech = speechProb >= SPEECH_THRESHOLD
        return if (speech) {
            val next = State(
                inSpeech = true, silenceMs = 0,
                speechMs = state.speechMs + windowMs
            )
            next to if (state.inSpeech) Event.NONE else Event.SPEECH_START
        } else if (state.inSpeech) {
            val silence = state.silenceMs + windowMs
            if (silence >= MIN_SILENCE_MS) {
                State() to Event.ENDPOINT
            } else {
                state.copy(silenceMs = silence) to Event.NONE
            }
        } else {
            state to Event.NONE
        }
    }
}

/** Point 4: Gemini audio STT fallback trigger + disclosure. */
object SttFallbackPolicy {
    const val DISCLOSURE =
        "Awaaz samajh na aaye to chhoti audio clip tumhari apni " +
            "Gemini key se transcribe hoti hai. Free tier par " +
            "Google data ko service sudharne ke liye istemal kar " +
            "sakta hai — ye sirf tab hota hai jab phone ka " +
            "recognizer khaali lautta hai."
    const val MAX_AUDIO_SECONDS = 30

    /** Fallback ONLY on recognizer-empty with real audio and a
     *  BYOK Gemini key; never when a partial was salvaged. */
    fun shouldFallback(
        recognizerText: String,
        salvagedPartial: String,
        audioBytes: Int,
        hasGeminiKey: Boolean,
        jarvisSpeaking: Boolean
    ): Boolean =
        recognizerText.isBlank() && salvagedPartial.isBlank() &&
            audioBytes > 0 && hasGeminiKey && !jarvisSpeaking
}

/** Point 6: top-10 skills Hinglish trigger + NOT-for + eval.
 *  Mirrors hub catalogue descriptions (migration 0045). */
object TopSkillDescriptions {
    data class SkillDesc(
        val id: String,
        val hinglishTrigger: String,
        val notFor: String,
        val evalUtterance: String
    )

    val TOP10: List<SkillDesc> = listOf(
        SkillDesc("cat-email-management", "email check karo, mail ka jawab likho", "WhatsApp/SMS message ke liye nahi", "mera email check karo"),
        SkillDesc("cat-scheduling", "kal meeting laga do, free kab hoon", "alarm/reminder ke liye nahi", "kal 5 baje meeting laga do"),
        SkillDesc("cat-web-research", "internet par khojo, jaankari nikalo", "phone ke andar ki file ke liye nahi", "is topic par research karo"),
        SkillDesc("cat-documents", "document banao, letter likho", "photo edit ke liye nahi", "ek application letter banao"),
        SkillDesc("cat-place-discovery", "paas me achha khana/dukaan batao", "online shopping ke liye nahi", "paas me achha restaurant batao"),
        SkillDesc("cat-trip-planning", "yatra ka plan banao, ghumne jana hai", "ticket payment ke liye nahi", "Delhi ghumne ka plan banao"),
        SkillDesc("cat-shopping", "ye cheez kharidni hai, daam compare karo", "bill/payment karne ke liye nahi", "sasta wala phone dikhao kharidna hai"),
        SkillDesc("cat-messaging", "message likho/bhejo kisi ko", "email ke liye nahi", "Rahul ko message likho"),
        SkillDesc("cat-meeting-follow-up", "meeting ke baad ke kaam/note", "nayi meeting lagane ke liye nahi", "meeting ke notes se kaam nikalo"),
        SkillDesc("cat-knowledge-organization", "notes sambhalo, jaankari jodo", "web search ke liye nahi", "mere notes ko sahi se rakho")
    )

    /** Silent skills-context block (never announced). */
    fun contextBlock(): String = TOP10.joinToString("\n") {
        "SKILL ${it.id}: jab user bole \"${it.hinglishTrigger}\" — NOT-for: ${it.notFor}."
    }
}

/** Point 6b: skill outcome logging (start). No personal data:
 *  skill id + outcome + error class only. */
object SkillOutcomeLog {
    data class Outcome(
        val skillId: String,
        val ok: Boolean,
        val errorClass: String,
        val atMs: Long
    )

    fun line(o: Outcome): String =
        "skill=${o.skillId.take(60)} ok=${o.ok} err=${o.errorClass.take(40)} at=${o.atMs}"

    fun failureRate(outcomes: List<Outcome>, skillId: String): Double {
        val mine = outcomes.filter { it.skillId == skillId }
        if (mine.isEmpty()) return 0.0
        return mine.count { !it.ok }.toDouble() / mine.size
    }
}

/** Point 7: error taxonomy -> ladder rung + stall detector. */
object ErrorTaxonomy {
    enum class ErrorClass {
        TRANSIENT_NETWORK, RATE_LIMIT, AUTH_EXPIRED,
        ELEMENT_NOT_FOUND, PAGE_CHANGED, BLOCKED_CAPTCHA,
        PERMISSION_MISSING, QUOTA_EXHAUSTED, INVALID_INPUT,
        SAFETY_GATE, UNKNOWN
    }

    fun classify(message: String): ErrorClass {
        val m = message.lowercase()
        return when {
            ObstacleLadder.isSafetyGate(m) ||
                "safety" in m && "gate" in m -> ErrorClass.SAFETY_GATE
            "captcha" in m -> ErrorClass.BLOCKED_CAPTCHA
            "429" in m || "rate limit" in m || "too many" in m ->
                ErrorClass.RATE_LIMIT
            "quota" in m || "exhausted" in m -> ErrorClass.QUOTA_EXHAUSTED
            "401" in m || "403" in m || "unauthorized" in m ||
                "login" in m && "expire" in m -> ErrorClass.AUTH_EXPIRED
            "permission" in m || "not granted" in m ->
                ErrorClass.PERMISSION_MISSING
            "element" in m && "not found" in m ||
                "no such" in m -> ErrorClass.ELEMENT_NOT_FOUND
            "page changed" in m || "stale" in m -> ErrorClass.PAGE_CHANGED
            "timeout" in m || "network" in m || "offline" in m ||
                "connection" in m -> ErrorClass.TRANSIENT_NETWORK
            "invalid" in m || "bad request" in m || "400" in m ->
                ErrorClass.INVALID_INPUT
            else -> ErrorClass.UNKNOWN
        }
    }

    /** Deterministic ladder rung per class; null = park+ask
     *  (safety/captcha/permission never route around). */
    fun ladderRung(errorClass: ErrorClass): String? = when (errorClass) {
        ErrorClass.TRANSIENT_NETWORK -> "retry-with-change"
        ErrorClass.RATE_LIMIT -> "different-tool-or-skill"
        ErrorClass.QUOTA_EXHAUSTED -> "different-tool-or-skill"
        ErrorClass.AUTH_EXPIRED -> "browser"
        ErrorClass.ELEMENT_NOT_FOUND -> "browser"
        ErrorClass.PAGE_CHANGED -> "search-or-ask-ai"
        ErrorClass.INVALID_INPUT -> "replan-with-evidence"
        ErrorClass.UNKNOWN -> "learn-pattern"
        ErrorClass.BLOCKED_CAPTCHA -> null
        ErrorClass.PERMISSION_MISSING -> null
        ErrorClass.SAFETY_GATE -> null
    }
}

object StallDetector {
    /** Progress hash: same screen+step signature twice = stall. */
    fun progressHash(signature: String): Int = signature.hashCode()

    fun isStalled(recentHashes: List<Int>, sameStepAttempts: Int): Boolean {
        if (sameStepAttempts >= 3) return true
        if (recentHashes.size < 2) return false
        return recentHashes.takeLast(2).let { it[0] == it[1] }
    }

    /** Reroute instruction on stall — never identical rerun,
     *  never around a safety gate. */
    fun rerouteInstruction(errorClass: ErrorTaxonomy.ErrorClass): String? {
        val rung = ErrorTaxonomy.ladderRung(errorClass) ?: return null
        return ObstacleLadder.alternativeInstruction(
            attempt = 2, route = rung,
            failureReason = "stall detected (${errorClass.name.lowercase()})"
        )
    }
}

/** Point 8 (app side): hub search query hygiene. Raw Hinglish
 *  never searched; English query + country IN; keyless layer
 *  labelled honestly, never as full web search. */
object HubSearchPolicy {
    val PROVIDER_ORDER = listOf("exa", "tavily", "keyless", "unavailable")
    const val KEYLESS_LABEL =
        "Ye seemit jaankari hai (instant answer/Wikipedia) — poori web search nahi hai."
    const val UNAVAILABLE_LINE =
        "Live search abhi uplabdh nahi hai bhai — key setup baaki hai. " +
            "Main andaze se jawab nahi dunga."

    private val HINGLISH_MARKERS = listOf(
        "kya hai", "batao", "kitna", "kaise", "kab ", "kahan",
        "chahiye", "kar do", "aaj ka", "mera", "mujhe"
    )

    fun looksRawHinglish(query: String): Boolean {
        val q = query.lowercase()
        return HINGLISH_MARKERS.any { it in q }
    }

    /** Accept only a clean English query for the hub. */
    fun acceptQuery(queryEn: String): String? {
        val q = queryEn.trim()
        if (q.length < 3 || q.length > 200) return null
        if (looksRawHinglish(q)) return null
        return q
    }

    fun honestLabel(provider: String, coverage: String): String = when {
        provider == "keyless" -> KEYLESS_LABEL
        coverage == "limited" -> KEYLESS_LABEL
        else -> ""
    }
}

/**
 * Claude-style working loop (user 2026-12-11 ~20:04 IST):
 * samjho -> (zaroorat ho to ek sawal) -> plan -> karo ->
 * verify -> report. Plan chat me VISIBLE, spoken process
 * filler kabhi nahi. Trivial/chat par koi ceremony nahi.
 */
object ClaudeStyleLoop {
    data class PlanArtefact(
        val goal: String,
        val intent: String,
        val steps: List<String>,
        val doneBar: List<String>,
        val revision: Int = 1
    ) {
        fun chatCard(): String = buildString {
            append("Plan (rev $revision): $goal\n")
            steps.forEachIndexed { i, step ->
                append("${i + 1}. $step\n")
            }
            append("Done tab: " + doneBar.joinToString("; "))
        }
    }

    /** Trivial/chat turns get no plan ceremony. */
    fun isTrivial(verdict: StructuredIntentRouter.Verdict): Boolean =
        verdict.intent == "chat" || verdict.intent == "clarify"

    /**
     * Exactly one clarifying question when genuinely ambiguous
     * or a work-changing detail is missing; clear requests
     * proceed without asking (autonomy stands). Safety gates
     * always confirm — that is the gated path, not this.
     */
    fun clarifyingQuestion(
        verdict: StructuredIntentRouter.Verdict
    ): String? = when {
        verdict.intent in StructuredIntentRouter.CONFIRM_FIRST -> null
        verdict.missingSlots.isNotEmpty() ->
            verdict.clarifyQuestion.ifBlank {
                "Bhai, ${verdict.missingSlots.first()} bata do — " +
                    "phir main poora plan bana ke karta hoon."
            }
        verdict.confidence < StructuredIntentRouter.EXECUTE_CONFIDENCE &&
            verdict.intent != "chat" ->
            verdict.clarifyQuestion.ifBlank {
                "Bhai, thoda khul ke bolo — kya karna hai exactly?"
            }
        else -> null
    }

    /** Plan depth task size ke hisaab se. */
    fun planFor(
        goal: String,
        verdict: StructuredIntentRouter.Verdict
    ): PlanArtefact? {
        if (isTrivial(verdict)) return null
        val steps = when (verdict.intent) {
            "web_lookup", "lookup_track" -> listOf(
                "Live jaankari khojo (AI Mode pehle, fallback baad me)",
                "Source + date ke saath jawab apne shabdon me do"
            )
            "form_certificate" -> listOf(
                "Sahi portal/form pehchano",
                "Details bharo, OTP/captcha/payment par ruko",
                "Submit se pehle confirm, phir receipt/status batao"
            )
            "booking", "shopping" -> listOf(
                "Options khojo aur compare karo",
                "Best option wajah ke saath batao",
                "Payment/booking final step tumse confirm karke"
            )
            "reminder" -> listOf("Reminder set karo", "Confirm karke batao")
            "call" -> listOf("Contact pehchano", "Call lagao")
            // 1.91.0: login gets the REAL plan (site, page first,
            // evidence, method) — the export's generic skeleton
            // (generic skeleton steps) on a flow99 login
            // told the user nothing. Any other intent with no
            // specific steps gets NO plan card at all instead of
            // the template: work first, ceremony never.
            else -> {
                val site = SearchQueryPolicy.knownSiteIn(goal)
                if (site != null && goal.lowercase().contains("login")) {
                    val host = site.second.removePrefix("https://")
                        .removePrefix("www.").substringBefore("/")
                    ActiveTask1910.planSteps(
                        ActiveTask1910.ActiveTask(
                            site = site.first, host = host,
                            startUrl = site.second, action = "login",
                            step = "open-page",
                            method = if (goal.lowercase().contains("otp")) "otp" else ""
                        )
                    )
                } else {
                    return null
                }
            }
        }
        val doneBar = listOf(
            "asal kaam ka evidence mila",
            "result chat me source/status ke saath",
            "safety gate aaya to park + sawal, route-around nahi"
        )
        return PlanArtefact(goal.take(120), verdict.intent, steps, doneBar)
    }

    /** Obstacle -> replan with evidence, artefact updated. */
    fun replan(
        plan: PlanArtefact,
        obstacle: String,
        errorClass: ErrorTaxonomy.ErrorClass
    ): PlanArtefact? {
        val rung = ErrorTaxonomy.ladderRung(errorClass) ?: return null
        return plan.copy(
            steps = plan.steps + "Replan ($rung): ${obstacle.take(120)}",
            revision = plan.revision + 1
        )
    }

    /** Done only after verify vs done-bar (separate verifier
     *  evidence flags, executor khud ko grade nahi karta). */
    fun verifyDone(
        plan: PlanArtefact,
        evidencePresent: Boolean,
        resultReported: Boolean,
        safetyGateRespected: Boolean
    ): Boolean =
        evidencePresent && resultReported && safetyGateRespected &&
            plan.doneBar.isNotEmpty()
}
