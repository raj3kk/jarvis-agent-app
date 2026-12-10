package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (c): batched steps tests.
 */
class BrowserBatchPolicyTest {

    private fun stepJson(action: String, extra: JSONObject.() -> Unit = {}): String =
        JSONObject().apply { put("action", action); extra() }.toString()

    private fun batchJson(vararg steps: String): String =
        JSONObject().apply {
            put("action", "batch")
            put("steps", JSONArray().apply { steps.forEach { put(JSONObject(it)) } })
        }.toString()

    @Test
    fun `valid batch parses`() {
        val steps = BrowserBatchPolicy.parseBatch(
            batchJson(
                stepJson("type") { put("selector", "#q"); put("text", "x") },
                stepJson("click_link") { put("text", "Search") }
            )
        )
        assertNotNull(steps)
        assertEquals(2, steps!!.size)
        assertEquals("type", steps[0].action)
    }

    @Test
    fun `batch with goto last parses`() {
        val steps = BrowserBatchPolicy.parseBatch(
            batchJson(
                stepJson("type") { put("selector", "#q"); put("text", "x") },
                stepJson("goto") { put("url", "https://example.com/") }
            )
        )
        assertNotNull(steps)
        assertEquals("goto", steps!![1].action)
    }

    @Test
    fun `goto not last is rejected`() {
        assertNull(
            BrowserBatchPolicy.parseBatch(
                batchJson(
                    stepJson("goto") { put("url", "https://example.com/") },
                    stepJson("click_link") { put("text", "x") }
                )
            )
        )
    }

    @Test
    fun `nested batch is rejected`() {
        assertNull(
            BrowserBatchPolicy.parseBatch(
                batchJson(stepJson("batch") { put("steps", JSONArray()) })
            )
        )
    }

    @Test
    fun `done and need_info inside a batch are rejected`() {
        assertNull(BrowserBatchPolicy.parseBatch(batchJson(stepJson("done") { put("result", "ok") })))
        assertNull(BrowserBatchPolicy.parseBatch(batchJson(stepJson("need_info") { put("question", "q?") })))
    }

    @Test
    fun `cookies_clear inside a batch is rejected`() {
        assertNull(
            BrowserBatchPolicy.parseBatch(
                batchJson(stepJson("cookies_clear") { put("url", "https://example.com/") })
            )
        )
    }

    @Test
    fun `more than 5 sub-steps is rejected`() {
        val many = (1..6).map { stepJson("extract") { put("key", "k$it"); put("code", "1") } }.toTypedArray()
        assertNull(BrowserBatchPolicy.parseBatch(batchJson(*many)))
    }

    @Test
    fun `empty batch is rejected`() {
        assertNull(BrowserBatchPolicy.parseBatch(batchJson()))
    }

    @Test
    fun `malformed sub-step rejects the whole batch`() {
        assertNull(
            BrowserBatchPolicy.parseBatch(
                batchJson(
                    stepJson("type") { put("selector", "#q"); put("text", "x") },
                    stepJson("type") { put("selector", "") } // missing text
                )
            )
        )
    }

    @Test
    fun `batch with a gated sub-step parks the whole batch`() {
        val steps = BrowserBatchPolicy.parseBatch(
            batchJson(
                stepJson("fill_form") {
                    put("fields", JSONArray().apply {
                        put(JSONObject().apply { put("match", "email"); put("value", "a@b.c") })
                    })
                    put("submit", true)
                }
            )
        )!!
        assertTrue(BrowserBatchPolicy.batchNeedsUser(steps, "buy the shoes now"))
        assertFalse(BrowserBatchPolicy.batchNeedsUser(steps, "newsletter signup"))
    }

    @Test
    fun `batch converts to job steps`() {
        val steps = BrowserBatchPolicy.parseBatch(
            batchJson(
                stepJson("type") { put("selector", "#q"); put("text", "x") },
                stepJson("click_link") { put("text", "Search") }
            )
        )!!
        val jobSteps = BrowserBatchPolicy.batchToJobSteps(steps)
        assertNotNull(jobSteps)
        assertEquals(2, jobSteps!!.length())
        assertEquals("type", jobSteps.getJSONObject(0).optString("action"))
    }

    @Test
    fun `describeBatch names the actions without URLs`() {
        val steps = BrowserBatchPolicy.parseBatch(
            batchJson(
                stepJson("type") { put("selector", "#q"); put("text", "x") },
                stepJson("goto") { put("url", "https://example.com/secret") }
            )
        )!!
        val label = BrowserBatchPolicy.describeBatch(steps)
        assertTrue(label.startsWith("batch (2 actions)"))
        assertFalse(label.contains("example.com"))
    }
}
