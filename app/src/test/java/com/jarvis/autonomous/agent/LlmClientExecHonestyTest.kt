package com.jarvis.autonomous.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (E11 / E13 / T-7) — execution-honesty pure helpers in
 * LlmClient: WAIT duration parsing, prioritised screen-tree
 * truncation, and plan phasing. Pure JVM — no client instance
 * (top-level internals, same pattern as splitStreamSentences).
 */
class LlmClientExecHonestyTest {

    // ---- E11: parseWaitMs ----

    @Test
    fun `waitMs defaults to 2000 when missing`() {
        assertEquals(2000, parseWaitMs(JSONObject()))
    }

    @Test
    fun `waitMs passes through inside the cap`() {
        assertEquals(5000, parseWaitMs(JSONObject().put("waitMs", 5000)))
        assertEquals(120000, parseWaitMs(JSONObject().put("waitMs", 120000)))
        assertEquals(100, parseWaitMs(JSONObject().put("waitMs", 100)))
    }

    @Test
    fun `waitMs above the 120s cap throws instead of coercing`() {
        assertThrows(DecisionParseException::class.java) {
            parseWaitMs(JSONObject().put("waitMs", 300000))
        }
    }

    @Test
    fun `waitMs below 100ms throws`() {
        assertThrows(DecisionParseException::class.java) {
            parseWaitMs(JSONObject().put("waitMs", 0))
        }
        assertThrows(DecisionParseException::class.java) {
            parseWaitMs(JSONObject().put("waitMs", -500))
        }
    }

    // ---- E13: trimScreenTree ----

    // Short header on purpose: the real two-line header is ~100
    // chars, which leaves almost no budget headroom in a small
    // test tree — the function's header handling is covered by
    // the header test below with the same shape.
    private fun tree(vararg nodes: String): String = buildString {
        appendLine("PKG com.example.app")
        appendLine("Nodes:")
        nodes.forEach { appendLine(it) }
    }

    @Test
    fun `short tree comes back unchanged`() {
        val t = tree("""[1] TextView | text="Hi"  | [CLICKABLE] | (10, 20)""")
        assertEquals(t, trimScreenTree(t))
    }

    @Test
    fun `clickable and text nodes survive truncation, filler drops first`() {
        val t = tree(
            """[1] TextView | text="Buy now"  | [CLICKABLE] | (10, 20)""",
            """[2] View |  | [] | (0, 0)""",
            """[3] View |  | [] | (0, 0)""",
            """[4] Button | text="Pay"  | [CLICKABLE] | (30, 40)""",
            """[5] View |  | [] | (0, 0)""",
            """[6] EditText | text="Name"  | [EDITABLE_INPUT] | (50, 60)""",
            """[7] View |  | [] | (0, 0)""",
            """[8] View |  | [] | (0, 0)""",
            """[9] View |  | [] | (0, 0)"""
        )
        val out = trimScreenTree(t, maxChars = 300)
        assertTrue("clickable node kept", out.contains("Buy now"))
        assertTrue("tail clickable node kept", out.contains("Pay"))
        assertTrue("editable node kept", out.contains("Name"))
        // First filler fits, the other five drop (budget math:
        // header 27 + priority 164 = 191, +26 = 217 fits once).
        assertTrue("first filler kept", out.contains("[2] View"))
        assertTrue("later filler dropped", !out.contains("[3] View"))
        assertTrue("last filler dropped", !out.contains("[5] View"))
        assertTrue("notice names dropped nodes", out.contains("+ 5 more nodes"))
        assertTrue("notice names total", out.contains("9 total"))
    }

    @Test
    fun `kept nodes stay in original order`() {
        val t = tree(
            """[1] TextView | text="First"  | [CLICKABLE] | (10, 20)""",
            """[2] View |  | [] | (0, 0)""",
            """[3] TextView | text="Second"  | [CLICKABLE] | (30, 40)""",
            """[4] View |  | [] | (0, 0)""",
            """[5] TextView | text="Third"  | [CLICKABLE] | (50, 60)""",
            """[6] View |  | [] | (0, 0)""",
            """[7] View |  | [] | (0, 0)"""
        )
        val out = trimScreenTree(t, maxChars = 280)
        val i1 = out.indexOf("First")
        val i3 = out.indexOf("Third")
        assertTrue(i1 >= 0 && i3 > i1)
        assertTrue(out.contains("Second"))
    }

    @Test
    fun `header lines survive truncation`() {
        val t = tree(
            """[1] TextView | text="First"  | [CLICKABLE] | (10, 20)""",
            """[2] View |  | [] | (0, 0)""",
            """[3] TextView | text="Second"  | [CLICKABLE] | (30, 40)"""
        )
        val out = trimScreenTree(t, maxChars = 120)
        assertTrue(out.contains("PKG com.example.app"))
        assertTrue(out.contains("Nodes:"))
    }

    @Test
    fun `tree without node lines falls back to a plain cut with notice`() {
        val long = "plain text ".repeat(500)
        val out = trimScreenTree(long, maxChars = 100)
        assertTrue(out.length <= 140)
        assertTrue(out.contains("truncated"))
    }

    // ---- T-7: parsePlanJsonText phasing ----

    private fun planJson(stepCount: Int, needsPhase2: Boolean = false, phase2Goal: String = ""): String {
        val steps = (1..stepCount).joinToString(",") {
            """{"kind":"BUILD","title":"Kaam $it","detail":"project=p$it; site $it","needsGate":false}"""
        }
        return """{"planTitle":"Big","steps":[$steps],"needsPhase2":$needsPhase2,"phase2Goal":"$phase2Goal"}"""
    }

    @Test
    fun `eight steps pass through unphased`() {
        val result = parsePlanJsonText(planJson(8))
        val planned = result as LlmClient.PlanResult.Planned
        assertEquals(8, planned.steps.size)
        assertFalse(planned.needsPhase2)
    }

    @Test
    fun `planner-phased plan keeps its phase-2 goal`() {
        val result = parsePlanJsonText(planJson(6, needsPhase2 = true, phase2Goal = "Deploy karo"))
        val planned = result as LlmClient.PlanResult.Planned
        assertEquals(6, planned.steps.size)
        assertTrue(planned.needsPhase2)
        assertEquals("Deploy karo", planned.phase2Goal)
    }

    @Test
    fun `more than eight steps phases instead of failing`() {
        val result = parsePlanJsonText(planJson(10))
        val planned = result as LlmClient.PlanResult.Planned
        assertEquals(8, planned.steps.size)
        assertEquals("Kaam 1", planned.steps.first().title)
        assertEquals("Kaam 8", planned.steps.last().title)
        assertTrue(planned.needsPhase2)
        // The dropped steps are named, never silently truncated.
        assertTrue(planned.phase2Goal.contains("Kaam 9"))
        assertTrue(planned.phase2Goal.contains("Kaam 10"))
    }

    @Test
    fun `more than eight steps with planner phasing uses the planner goal`() {
        val result = parsePlanJsonText(planJson(10, needsPhase2 = true, phase2Goal = "Baaki deploy"))
        val planned = result as LlmClient.PlanResult.Planned
        assertEquals(8, planned.steps.size)
        assertTrue(planned.needsPhase2)
        assertEquals("Baaki deploy", planned.phase2Goal)
    }

    @Test
    fun `phasing with a blank goal is dropped`() {
        val result = parsePlanJsonText(planJson(4, needsPhase2 = true, phase2Goal = ""))
        val planned = result as LlmClient.PlanResult.Planned
        assertFalse(planned.needsPhase2)
        assertEquals("", planned.phase2Goal)
    }

    @Test
    fun `needInfo still works`() {
        val result = parsePlanJsonText("""{"needInfo":"Kis ko mail bhejna hai?"}""")
        val need = result as LlmClient.PlanResult.NeedInfo
        assertEquals("Kis ko mail bhejna hai?", need.question)
    }

    @Test
    fun `unknown kind still throws`() {
        assertThrows(LlmClient.PlanParseException::class.java) {
            parsePlanJsonText(
                """{"planTitle":"X","steps":[{"kind":"NOPE","title":"T","detail":""}]}"""
            )
        }
    }

    @Test
    fun `withAttempts stamps the count on every result kind`() {
        val planned = (parsePlanJsonText(planJson(2)) as LlmClient.PlanResult.Planned)
            .withAttempts(2) as LlmClient.PlanResult.Planned
        assertEquals(2, planned.attempts)
        val failed = LlmClient.PlanResult.Failed("x").withAttempts(1) as LlmClient.PlanResult.Failed
        assertEquals(1, failed.attempts)
    }

    // ---- 1.36.16 (Audit 1 L3): OpenAI-compatible vision content ----

    @Test
    fun `openAiUserContent without an image is plain text`() {
        val content = openAiUserContent("do the thing", null)
        assertEquals("do the thing", content)
        assertEquals("do the thing", openAiUserContent("do the thing", ""))
        assertEquals("do the thing", openAiUserContent("do the thing", "   "))
    }

    @Test
    fun `openAiUserContent with an image is a multipart text plus image_url array`() {
        val content = openAiUserContent("do the thing", "abcd1234")
        assertTrue(content is org.json.JSONArray)
        val arr = content as org.json.JSONArray
        assertEquals(2, arr.length())
        assertEquals("text", arr.getJSONObject(0).getString("type"))
        assertEquals("do the thing", arr.getJSONObject(0).getString("text"))
        assertEquals("image_url", arr.getJSONObject(1).getString("type"))
        assertEquals(
            "data:image/jpeg;base64,abcd1234",
            arr.getJSONObject(1).getJSONObject("image_url").getString("url")
        )
    }
}
