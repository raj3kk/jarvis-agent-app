package com.jarvis.autonomous.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.0 (F7) — the Gemini structured-output schema mirrors the
 * decision prompt's OUTPUT FORMAT field-for-field, and the
 * action enum is the SAME list the parser accepts
 * ([DecisionSchema.ACTIONS] is the parser's allowlist too, so
 * the two cannot drift). These tests pin the shape: if a field
 * is added to the prompt/parser, the schema must gain it here.
 */
class DecisionSchemaTest {

    private fun schema(): JSONObject = DecisionSchema.build()

    @Test
    fun schemaIsObjectWithRequiredCoreFields() {
        val s = schema()
        assertEquals("OBJECT", s.getString("type"))
        val required = s.getJSONArray("required")
        assertEquals(3, required.length())
        assertEquals("reply", required.getString(0))
        assertEquals("thought", required.getString(1))
        assertEquals("action", required.getString(2))
    }

    @Test
    fun schemaHasAllDecisionFields() {
        val props = schema().getJSONObject("properties")
        val expected = listOf(
            "reply", "thought", "action", "appName", "nodeId", "x", "y",
            "text", "pressEnter", "direction", "navTarget", "enableFlag",
            "volumePercent", "waitMs", "contact", "alarmHour", "alarmMinute",
            "memoryNote", "projectName", "fileName", "fileContent",
            "browserUrl", "browserSpeakSummary", "browserShowPage",
            // Samajhdar P1: distilled search query + intent label.
            "searchQuery", "intent",
            "pasteTarget", "askUser", "isCompleted", "taskRef",
            // 1.36.10: HEALTH_READ / UPI_HELPER / CHAT_EXPORT fields.
            "healthMetric", "healthPeriod", "upiAction", "upiPeriod",
            "upiPayee", "upiAmount", "exportFormat", "exportScope",
            // 1.36.16: EXECUTE_SKILL / FILE_* fields (SHOW_SCREEN
            // needs no extra field).
            "skillId", "skillArgs", "filePath", "fileDestPath", "fileQuery",
            // 1.36.18 (U9): FILE_READ chunked windows — the byte
            // offset of the next 64 KB window.
            "fileOffset",
            // 1.42.0: the five Skills P1 actions' fields.
            "routineOp", "routineName", "routineTrigger",
            "navDestination", "navMode", "imagePrompt",
            "translateText", "translateSource", "translateTarget",
            "smartHomeEntity", "smartHomeService", "smartHomeValue",
            // 1.52.0: AUTOMATION / FLOW_VIDEO / POST_SOCIAL fields.
            "automationOp", "automationName", "automationSchedule",
            "automationCommand", "videoPrompt", "videoDurationSec",
            "postPlatforms", "postCaption",
            // 1.65.0: OPU loop — the model's own risk declaration,
            // effect, delete scope, hand-off reason, delegated job,
            // rewritten plan checklist.
            "risk", "effect", "deleteScope",
            "handReason", "delegateTask", "planText",
            // Cafe 1: CAFE op/person/service/args.
            "cafeOp", "cafePerson", "cafeService", "cafeArgs",
            // 2.3.5: SWIPE dusra kinara.
            "endX", "endY"
        )
        assertEquals(expected.size, props.length())
        for (field in expected) {
            assertTrue("missing field $field", props.has(field))
        }
    }

    @Test
    fun schemaFieldTypesMatchParser() {
        val props = schema().getJSONObject("properties")
        assertEquals("STRING", props.getJSONObject("reply").getString("type"))
        assertEquals("STRING", props.getJSONObject("thought").getString("type"))
        assertEquals("STRING", props.getJSONObject("action").getString("type"))
        assertEquals("INTEGER", props.getJSONObject("nodeId").getString("type"))
        assertEquals("INTEGER", props.getJSONObject("x").getString("type"))
        assertEquals("INTEGER", props.getJSONObject("volumePercent").getString("type"))
        assertEquals("INTEGER", props.getJSONObject("waitMs").getString("type"))
        assertEquals("BOOLEAN", props.getJSONObject("pressEnter").getString("type"))
        assertEquals("BOOLEAN", props.getJSONObject("enableFlag").getString("type"))
        assertEquals("BOOLEAN", props.getJSONObject("askUser").getString("type"))
        assertEquals("BOOLEAN", props.getJSONObject("isCompleted").getString("type"))
        assertEquals("BOOLEAN", props.getJSONObject("browserShowPage").getString("type"))
        // Samajhdar P1: searchQuery + intent are strings.
        assertEquals("STRING", props.getJSONObject("searchQuery").getString("type"))
        assertEquals("STRING", props.getJSONObject("intent").getString("type"))
        // 1.36.7: RESUME_TASK's task reference is a string.
        assertEquals("STRING", props.getJSONObject("taskRef").getString("type"))
        // 1.36.10: the new skill-executor fields — strings, except
        // upiAmount (rupees), which is the schema's only NUMBER.
        assertEquals("STRING", props.getJSONObject("healthMetric").getString("type"))
        assertEquals("STRING", props.getJSONObject("healthPeriod").getString("type"))
        assertEquals("STRING", props.getJSONObject("upiAction").getString("type"))
        assertEquals("STRING", props.getJSONObject("upiPayee").getString("type"))
        assertEquals("NUMBER", props.getJSONObject("upiAmount").getString("type"))
        assertEquals("STRING", props.getJSONObject("exportFormat").getString("type"))
        assertEquals("STRING", props.getJSONObject("exportScope").getString("type"))
        // 1.36.16: the EXECUTE_SKILL / FILE_* fields are strings.
        assertEquals("STRING", props.getJSONObject("skillId").getString("type"))
        assertEquals("STRING", props.getJSONObject("skillArgs").getString("type"))
        assertEquals("STRING", props.getJSONObject("filePath").getString("type"))
        assertEquals("STRING", props.getJSONObject("fileDestPath").getString("type"))
        assertEquals("STRING", props.getJSONObject("fileQuery").getString("type"))
        // 1.42.0: the five Skills P1 actions' fields are strings.
        assertEquals("STRING", props.getJSONObject("routineOp").getString("type"))
        assertEquals("STRING", props.getJSONObject("routineName").getString("type"))
        assertEquals("STRING", props.getJSONObject("routineTrigger").getString("type"))
        assertEquals("STRING", props.getJSONObject("navDestination").getString("type"))
        assertEquals("STRING", props.getJSONObject("navMode").getString("type"))
        assertEquals("STRING", props.getJSONObject("imagePrompt").getString("type"))
        assertEquals("STRING", props.getJSONObject("translateText").getString("type"))
        assertEquals("STRING", props.getJSONObject("translateSource").getString("type"))
        assertEquals("STRING", props.getJSONObject("translateTarget").getString("type"))
        assertEquals("STRING", props.getJSONObject("smartHomeEntity").getString("type"))
        assertEquals("STRING", props.getJSONObject("smartHomeService").getString("type"))
        assertEquals("STRING", props.getJSONObject("smartHomeValue").getString("type"))
        // 1.52.0: the AUTOMATION / FLOW_VIDEO / POST_SOCIAL
        // fields — strings, except the clip length (INTEGER).
        assertEquals("STRING", props.getJSONObject("automationOp").getString("type"))
        assertEquals("STRING", props.getJSONObject("automationName").getString("type"))
        assertEquals("STRING", props.getJSONObject("automationSchedule").getString("type"))
        assertEquals("STRING", props.getJSONObject("automationCommand").getString("type"))
        assertEquals("STRING", props.getJSONObject("videoPrompt").getString("type"))
        assertEquals("INTEGER", props.getJSONObject("videoDurationSec").getString("type"))
        assertEquals("STRING", props.getJSONObject("postPlatforms").getString("type"))
        assertEquals("STRING", props.getJSONObject("postCaption").getString("type"))
        // 1.65.0: the OPU-loop fields are all strings.
        assertEquals("STRING", props.getJSONObject("risk").getString("type"))
        assertEquals("STRING", props.getJSONObject("effect").getString("type"))
        assertEquals("STRING", props.getJSONObject("deleteScope").getString("type"))
        assertEquals("STRING", props.getJSONObject("handReason").getString("type"))
        assertEquals("STRING", props.getJSONObject("delegateTask").getString("type"))
        assertEquals("STRING", props.getJSONObject("planText").getString("type"))
    }

    @Test
    fun actionEnumHasAll72ParserActions() {
        assertEquals(72, DecisionSchema.ACTIONS.size)
        assertEquals(72, DecisionSchema.ACTIONS.toSet().size) // no duplicates
        val expected = listOf(
            "NONE", "OPEN_APP", "YOUTUBE_SEARCH", "YOUTUBE_PLAY",
            "WHATSAPP_SEND", "OPEN_URL", "OPEN_BROWSER", "BROWSER_CLICK",
            "BROWSER_AGENT",
            "REPLY_NOTIFICATION", "TAP_NODE", "TAP_XY", "LONG_PRESS_XY",
            // 2.3.5: SWIPE (game directional swipe).
            "TYPE_TEXT", "SCROLL", "SWIPE", "MULTI_TAP", "JOYSTICK", "NAVIGATE", "MEDIA_CONTROL",
            "COPY_CLIPBOARD", "WAIT", "PASTE_CLIPBOARD", "FLASHLIGHT",
            "VOLUME", "CALL", "SET_ALARM", "SAVE_MEMORY",
            "CREATE_PROJECT", "WRITE_PROJECT_FILE", "RESUME_TASK",
            "READ_PROJECT", "LIST_PROJECTS", "PATCH_PROJECT_FILE",
            // 1.36.10: the missing skill executors.
            "HEALTH_READ", "UPI_HELPER", "CHAT_EXPORT",
            // 1.36.16: the generic skill executor + live screen +
            // the files-on-device actions.
            "EXECUTE_SKILL", "SHOW_SCREEN",
            "FILE_LIST", "FILE_READ", "FILE_WRITE", "FILE_COPY",
            "FILE_MOVE", "FILE_DELETE", "FILE_SEARCH", "FILE_INSTALL_APK",
            // 1.36.18 (U2): LEARN_SKILL + (P0 N1) WEATHER_NEWS.
            "LEARN_SKILL", "WEATHER_NEWS",
            // 1.42.0: the five Skills P1 dedicated actions.
            "ROUTINE", "NAVIGATE_MAPS", "GENERATE_IMAGE", "TRANSLATE",
            "SMART_HOME",
            // 1.48.0 (P2, N8/N9/N10): EXPENSE_TRACKER +
            // ANALYSE_DATA + CONTACTS.
            "EXPENSE_TRACKER", "ANALYSE_DATA", "CONTACTS",
            // 1.49.0 (P3): N11 package-tracking + N12 podcasts.
            "PACKAGE_TRACKING", "PODCAST_PLAY",
            // 1.52.0: AUTOMATION + FLOW_VIDEO + POST_SOCIAL.
            "AUTOMATION", "FLOW_VIDEO", "POST_SOCIAL",
            // 1.65.0: the OPU-loop actions (HAND_TO_USER parks the
            // run, DELEGATE hands a bounded job to the fast-model
            // sub-loop, UPDATE_PLAN rewrites the plan checklist).
            "HAND_TO_USER", "DELEGATE", "UPDATE_PLAN",
            // Samajhdar P3: the planner tab verbs.
            "TAB_OPEN", "TAB_SWITCH", "TAB_CLOSE", "TAB_LIST",
            // Cafe 1: CSC-on-phone dispatch.
            "CAFE",
            // Common-services top slice: the ServicePattern executor.
            "COMMON_SERVICE",
            // 1.95.0: scraping dispatch.
            "SCRAPE"
        )
        assertEquals(expected, DecisionSchema.ACTIONS)
        val enumJson = schema().getJSONObject("properties")
            .getJSONObject("action").getJSONArray("enum")
        assertEquals(72, enumJson.length())
        for (i in expected.indices) {
            assertEquals(expected[i], enumJson.getString(i))
        }
    }

    @Test
    fun buildReturnsFreshObjectEachTime() {
        val a = schema()
        val b = schema()
        assertTrue(a !== b)
        a.getJSONObject("properties").put("reply", JSONObject().put("type", "NUMBER"))
        assertEquals("STRING", b.getJSONObject("properties").getJSONObject("reply").getString("type"))
    }

    // ---- isSchemaRejection (top-level helper in LlmClient.kt) ----

    @Test
    fun schemaRejectionDetected() {
        assertTrue(
            isSchemaRejection(
                IllegalStateException(
                    "HTTP 400: {\"error\": {\"message\": \"Invalid JSON payload received. Unknown name \\\"responseSchema\\\" at 'generation_config'\"}}"
                )
            )
        )
        assertTrue(
            isSchemaRejection(
                IllegalStateException("HTTP 400: response_schema is not supported for this model")
            )
        )
    }

    @Test
    fun nonSchemaErrorsAreNotRejections() {
        assertFalse(isSchemaRejection(IllegalStateException("HTTP 429: quota exceeded")))
        assertFalse(isSchemaRejection(IllegalStateException("HTTP 401: API key not valid")))
        assertFalse(
            isSchemaRejection(
                IllegalStateException("HTTP 400: model gemini-9.9-flash not found")
            )
        )
        assertFalse(isSchemaRejection(IllegalStateException("Network error: timeout")))
        assertFalse(isSchemaRejection(IllegalStateException("")))
    }
}
