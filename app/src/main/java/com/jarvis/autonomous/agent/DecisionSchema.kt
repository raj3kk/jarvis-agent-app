package com.jarvis.autonomous.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.36.0 (F7) — Gemini structured output for the decision call.
 *
 * The decision prompt ([LlmClient.buildSystemPrompt]) already
 * asks for a JSON object, and the non-streaming Gemini call
 * already sets responseMimeType=application/json — but a MIME
 * type alone is only a strong hint: the model can still emit a
 * malformed object, a second merged object, or prose around
 * the JSON (leak paths L1–L4 in the 2026-12-07 JSON-leak
 * investigation). responseSchema turns the hint into a
 * CONTRACT: Gemini validates the output against this schema
 * before returning it, so the reply is a single well-formed
 * object with exactly these fields.
 *
 * The schema MIRRORS the prompt's OUTPUT FORMAT field-for-field
 * (same names, same types, same action enum as
 * [LlmClient.parseDecisionJson]'s knownActions allowlist — 56
 * values). If a field is ever added to the prompt or the
 * parser, it MUST be added here too, or the model will be
 * forbidden from emitting it and the parser's optString/optInt
 * defaults will silently fill it in. The unit test
 * (DecisionSchemaTest) fails the build if the action enum
 * drifts from the parser's allowlist.
 *
 * The schema is HARDENING, not the mechanism: the F1–F6 guards
 * (strict brace-scan parsing, per-action validation, the
 * stream lenient parser, the API-error sanitizer) stay exactly
 * as they are and still own malformed input. The schema only
 * applies to the Gemini decision path ([LlmClient.decideNextStep]
 * -> callGeminiApi); the streaming prose call, the live-search
 * call and the research call never carry a schema, and
 * non-Gemini providers (Groq/OpenAI-compatible) are untouched.
 * If a model rejects the schema (400), the decision call
 * retries that model ONCE without it (see
 * LlmClient.callGeminiDecisionApi) instead of failing the turn.
 */
object DecisionSchema {

    /** The 72 actions parseDecisionJson accepts (exact strings). */
    val ACTIONS: List<String> = listOf(
        "NONE", "OPEN_APP", "YOUTUBE_SEARCH", "YOUTUBE_PLAY",
        "WHATSAPP_SEND", "OPEN_URL", "OPEN_BROWSER", "BROWSER_CLICK",
        "BROWSER_AGENT",
        "REPLY_NOTIFICATION", "TAP_NODE", "TAP_XY", "LONG_PRESS_XY",
        "TYPE_TEXT", "SCROLL", "SWIPE", "MULTI_TAP", "JOYSTICK", "NAVIGATE", "MEDIA_CONTROL",
        "COPY_CLIPBOARD", "WAIT", "PASTE_CLIPBOARD", "FLASHLIGHT",
        "VOLUME", "CALL", "SET_ALARM", "SAVE_MEMORY",
        "CREATE_PROJECT", "WRITE_PROJECT_FILE", "RESUME_TASK",
        // 2.1.0 F-16: edit ke liye READ raasta + patch.
        "READ_PROJECT", "LIST_PROJECTS", "PATCH_PROJECT_FILE",
        // 1.36.10 (audit 0031 §3 gaps 5, 8): the missing skill
        // executors — HEALTH_READ (cat-health-connect),
        // UPI_HELPER (cat-upi-helper), CHAT_EXPORT (chat export
        // as an agent skill).
        "HEALTH_READ", "UPI_HELPER", "CHAT_EXPORT",
        // 1.36.16 (Audit 1 D1/D3 + Audit 3 S3-2/S3-5): the
        // generic skill-step executor (EXECUTE_SKILL runs any
        // installed skill's manifest steps) and the live-screen
        // read action (SHOW_SCREEN reads the current screen via
        // OCR and describes it — cat-live-screen).
        "EXECUTE_SKILL", "SHOW_SCREEN",
        // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the files-on-device
        // actions (cat-files-on-device) — the planner-action half
        // of the FILE_* plan tools. Writes/deletes/installs are
        // gated by confirmation in the engine (checkExecutionGate);
        // deletes go to the trash (24 h undo), never rm -rf.
        "FILE_LIST", "FILE_READ", "FILE_WRITE", "FILE_COPY",
        "FILE_MOVE", "FILE_DELETE", "FILE_SEARCH", "FILE_INSTALL_APK",
        // 1.36.18 (Unrestricted U2): LEARN_SKILL — the planner
        // action for learning a new capability on demand ("ye
        // kaam nahi aata to seekh lo"): the engine hands the
        // capability (skillArgs, user's words) to
        // SelfExtensionLoop.maybeExtend, which researches,
        // installs and verifies a skill for it. The model must
        // emit this INSTEAD of refusing with "I can't / no
        // option" (see prompt rule 11 + RefusalDetector).
        "LEARN_SKILL",
        // 1.36.18 (P0, N1 weather-news): WEATHER_NEWS — the
        // cat-weather-news executor. The city rides `skillArgs`
        // (blank = the saved city, or ask when none is saved);
        // the engine fetches Open-Meteo + news RSS determin-
        // istically — the model has no HTTP tool, so a playbook-
        // only weather skill could only hallucinate.
        "WEATHER_NEWS",
        // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4): the five new
        // dedicated skill actions. ROUTINE (cat-saved-routines,
        // upgraded in place) creates/lists/runs/stops/deletes a
        // user routine; NAVIGATE_MAPS (cat-navigation) opens
        // Google Maps directions; GENERATE_IMAGE
        // (cat-image-generation) makes an image from a prompt via
        // the tenant's own Gemini key; TRANSLATE (cat-translation)
        // translates on-device via ML Kit; SMART_HOME
        // (cat-smart-home) drives a connected Home Assistant
        // instance (dormant until connected). The planner-action
        // half — the catalogue manifests name these same actions
        // as their steps, so the generic executor runs them too.
        "ROUTINE", "NAVIGATE_MAPS", "GENERATE_IMAGE", "TRANSLATE",
        "SMART_HOME",
        // 1.48.0 (P2, N8/N9/N10): EXPENSE_TRACKER — the
        // cat-expense-tracker executor (bank-SMS ledger +
        // manual voice log, read-only insights, never moves
        // money; the query rides `skillArgs`); ANALYSE_DATA —
        // the cat-data-analysis executor (deterministic on-device
        // CSV summary; the file rides `filePath`, the question
        // rides `skillArgs`); CONTACTS — the
        // cat-contacts-relationships executor (name lookup,
        // upcoming birthdays, per-contact notes; the query rides
        // `skillArgs`). All three are pre-installed via the
        // 1.36.18 seed — no second seed.
        "EXPENSE_TRACKER", "ANALYSE_DATA", "CONTACTS",
        // 1.49.0 (P3, N11 package-tracking): PACKAGE_TRACKING —
        // the cat-package-tracking executor. The AWB (or blank =
        // scan shipment SMS) rides `skillArgs`; the engine
        // parses SMS deterministically — the model has no inbox
        // tool, so a playbook-only tracking skill could only
        // hallucinate a status.
        "PACKAGE_TRACKING",
        // 1.49.0 (P3, N12 podcasts-audiobooks): PODCAST_PLAY —
        // the cat-podcasts-audiobooks executor. The show name
        // (or blank = resume the last podcast) rides `skillArgs`;
        // playback rides MediaSession + the platform media-search
        // intent — no account, no key.
        "PODCAST_PLAY",
        // 1.52.0 (Automation + Flow→post): AUTOMATION manages
        // the durable Automation entity (create / list / enable
        // / disable / delete / run — `automationOp` +
        // `automationName` + `automationSchedule` +
        // `automationCommand`); FLOW_VIDEO generates a clip with
        // Google Flow / Veo in the browser (`videoPrompt` +
        // `videoDurationSec`); POST_SOCIAL posts a video file to
        // Instagram / YouTube / Facebook (`postPlatforms` +
        // `postCaption`, the video rides `filePath`). POST_SOCIAL
        // is a public act — the engine gate asks first (SL-13)
        // unless every platform has a durable 'Allow all time'
        // grant; FLOW_VIDEO never publishes, it only generates.
        "AUTOMATION", "FLOW_VIDEO", "POST_SOCIAL",
        // 1.65.0 (Phone Control — OPU loop): HAND_TO_USER parks
        // the run with the exact reason (`handReason`) and hands
        // the phone back (login wall, captcha, OTP, payment —
        // the model NEVER guesses past these); DELEGATE hands a
        // concrete repetitive job (`delegateTask`) to the bounded
        // fast-model sub-loop (max 10 calls from the parent
        // budget, max 12 steps); UPDATE_PLAN rewrites the plan
        // checklist (`planText`, one item per line). Every
        // decision also declares its own risk (`risk`:
        // safe|money|security|delete|send|change), its effect in
        // plain words (`effect`), and — for deletes — its scope
        // (`deleteScope`: single|all|trash|uninstall|reset).
        // RiskGuard combines the declared risk with the keyword
        // classification: a strong keyword always stands, a
        // declaration can only raise, never lower.
        "HAND_TO_USER", "DELEGATE", "UPDATE_PLAN",
        // Samajhdar P3 (tabs): the planner's tab verbs. TAB_OPEN
        // (browserUrl + purpose in text), TAB_SWITCH / TAB_CLOSE
        // (text = tab id, purpose words, or host), TAB_LIST (the
        // inventory summary feeds the next decision round). The
        // executor enforces the close rules (never the user's
        // active foreground tab or a mid-task tab without a gate).
        "TAB_OPEN", "TAB_SWITCH", "TAB_CLOSE", "TAB_LIST",
        // Cafe 1 (CSC-on-phone): CAFE dispatches intake/tracker/
        // park/resume/ack/delete-person to cafe/CafeEngine
        // (`cafeOp` + `cafePerson` + `cafeService` + `cafeArgs`).
        "CAFE",
        // Common-services top slice: COMMON_SERVICE — the
        // deterministic ServicePattern executor (train/PNR,
        // parcel, vehicle, bills, prices, cricket, currency,
        // AQI, calculator/unit/EMI). The user's words ride
        // `skillArgs`; intent + entities are extracted in code
        // (CommonServicePolicy), never improvised by the planner.
        "COMMON_SERVICE",
        // 1.95.0 (vc160): SCRAPE — internet se data/details
        // nikaalna (article/structured/table/list/sitemap/RSS/
        // price-compare/crawl). Robots respect, captcha/login
        // bypass kabhi nahi (SL-4).
        "SCRAPE"
    )

    private fun stringProp(): JSONObject = JSONObject().put("type", "STRING")
    private fun intProp(): JSONObject = JSONObject().put("type", "INTEGER")
    private fun boolProp(): JSONObject = JSONObject().put("type", "BOOLEAN")
    private fun numberProp(): JSONObject = JSONObject().put("type", "NUMBER")

    /**
     * Builds the Gemini response_schema for the decision object.
     * A fresh JSONObject on every call (the caller puts it into
     * the request body; nothing mutates it afterwards).
     */
    fun build(): JSONObject {
        val properties = JSONObject().apply {
            put("reply", stringProp())
            put("thought", stringProp())
            put("action", JSONObject().apply {
                put("type", "STRING")
                put("enum", JSONArray(ACTIONS))
            })
            put("appName", stringProp())
            put("nodeId", intProp())
            put("x", intProp())
            put("y", intProp())
            put("endX", intProp())
            put("endY", intProp())
            put("text", stringProp())
            put("pressEnter", boolProp())
            put("direction", stringProp())
            put("navTarget", stringProp())
            put("enableFlag", boolProp())
            put("volumePercent", intProp())
            put("waitMs", intProp())
            put("contact", stringProp())
            put("alarmHour", intProp())
            put("alarmMinute", intProp())
            put("memoryNote", stringProp())
            put("projectName", stringProp())
            put("fileName", stringProp())
            put("fileContent", stringProp())
            put("browserUrl", stringProp())
            put("browserSpeakSummary", boolProp())
            put("browserShowPage", boolProp())
            // Samajhdar P1 (intent filtering): the distilled
            // lookup query (keywords only, never the user's whole
            // sentence) + the one-line intent label. Mirrors
            // AgentDecision.searchQuery / .intent, the prompt
            // OUTPUT FORMAT and both parsers — the 4-place move.
            put("searchQuery", stringProp())
            put("intent", stringProp())
            put("pasteTarget", stringProp())
            put("askUser", boolProp())
            put("isCompleted", boolProp())
            // 1.36.7 (Work tab, audit 0031 §3 gap #3): the planner
            // RESUME action's task reference — task goal text or
            // task id (resolved by WorkTaskPolicy.resolveTaskRef).
            put("taskRef", stringProp())
            // 1.36.10 (audit 0031 §3 gaps 5, 8): HEALTH_READ metric
            // (sleep|steps|workout|summary) × period
            // (today|yesterday|week); UPI_HELPER action
            // (spending|pay) × period (today|week|month) + payee +
            // amount (rupees, NUMBER — the only NUMBER field);
            // CHAT_EXPORT format (PDF|Text|JSON|Markdown) ×
            // scope (all|current section). The allowed set lives
            // in ChatExportFormat (data/ChatExport.kt) — the
            // engine gate and the lenient parser both read it.
            put("healthMetric", stringProp())
            put("healthPeriod", stringProp())
            put("upiAction", stringProp())
            put("upiPeriod", stringProp())
            put("upiPayee", stringProp())
            put("upiAmount", numberProp())
            put("exportFormat", stringProp())
            put("exportScope", stringProp())
            // 1.36.16 (Audit 1 D1/D2/D3 + Audit 3 S3-2/S3-4/S3-5):
            // EXECUTE_SKILL identifies the installed skill
            // (`skillId` = catalog id, e.g. "cat-task-control")
            // and carries its free-text arguments (`skillArgs`);
            // the FILE_* actions identify the device path
            // (`filePath`), the destination for copy/move
            // (`fileDestPath`) and the search query (`fileQuery`).
            // The write content reuses the existing `fileContent`
            // prop (shared with WRITE_PROJECT_FILE). SHOW_SCREEN
            // needs no extra field — it reads whatever is on
            // screen now.
            put("skillId", stringProp())
            put("skillArgs", stringProp())
            put("filePath", stringProp())
            put("fileDestPath", stringProp())
            put("fileQuery", stringProp())
            // 1.36.18 (U9): FILE_READ byte offset for big files
            // (files over 1 MB read in 64 KB windows — the read
            // result names the next offset).
            put("fileOffset", intProp())
            // 1.42.0 (Skills P1 — N5/N3/N6/N7/N4): ROUTINE op
            // (create|list|run|stop|delete) + the routine's name +
            // its trigger in the user's words ("07:00 daily",
            // "location 25.6,85.1 200 enter", "battery-low"); the
            // command the routine runs reuses `text`. NAVIGATE_MAPS
            // destination + mode (driving|walking|transit|
            // bicycling). GENERATE_IMAGE prompt. TRANSLATE text +
            // source/target language tags ("auto"|"hi"|"en"|...).
            // SMART_HOME entity (e.g. "light.living_room") +
            // service (turn_on|turn_off|toggle|set_temperature)
            // + value (temperature/brightness, free text).
            put("routineOp", stringProp())
            put("routineName", stringProp())
            put("routineTrigger", stringProp())
            put("navDestination", stringProp())
            put("navMode", stringProp())
            put("imagePrompt", stringProp())
            put("translateText", stringProp())
            put("translateSource", stringProp())
            put("translateTarget", stringProp())
            put("smartHomeEntity", stringProp())
            put("smartHomeService", stringProp())
            put("smartHomeValue", stringProp())
            // 1.52.0 (Automation + Flow→post): AUTOMATION's op
            // (create|list|enable|disable|delete|run) + name +
            // schedule (user's words, e.g. "08:00 daily") +
            // command (the work to run); FLOW_VIDEO's prompt +
            // clip length (4/6/8 s); POST_SOCIAL's platforms
            // (comma list: instagram,youtube,facebook) + caption
            // (the video itself rides the shared `filePath` prop).
            put("automationOp", stringProp())
            put("automationName", stringProp())
            put("automationSchedule", stringProp())
            put("automationCommand", stringProp())
            put("videoPrompt", stringProp())
            put("videoDurationSec", intProp())
            put("postPlatforms", stringProp())
            put("postCaption", stringProp())
            // 1.65.0 (OPU loop — RiskGuard + hand-off): the
            // model's own risk declaration (`risk`:
            // safe|money|security|delete|send|change), its effect
            // in plain words (`effect`), the delete scope
            // (`deleteScope`: single|all|trash|uninstall|reset),
            // the hand-off reason (`handReason`), the delegated
            // job (`delegateTask`), and the rewritten plan
            // checklist (`planText`, one item per line).
            put("risk", stringProp())
            put("effect", stringProp())
            put("deleteScope", stringProp())
            put("handReason", stringProp())
            put("delegateTask", stringProp())
            put("planText", stringProp())
            put("cafeOp", stringProp())
            put("cafePerson", stringProp())
            put("cafeService", stringProp())
            put("cafeArgs", stringProp())
        }
        return JSONObject().apply {
            put("type", "OBJECT")
            put("properties", properties)
            put("required", JSONArray(listOf("reply", "thought", "action")))
        }
    }
}
