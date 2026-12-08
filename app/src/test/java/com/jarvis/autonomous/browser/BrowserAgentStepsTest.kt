package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.8-PRO (vc 90) — new JobEngine steps validation tests (pure JVM).
 *
 * Covers the five steps the autonomous browser agent adds:
 * list_links, click_link, fill_form, cookies_count, cookies_clear.
 * The steps themselves run against a live WebView / CookieManager
 * (Android-dependent) and are proven by PR CI + phone checks;
 * this file pins the validation contract (accept + reject) so a
 * malformed planner step fails fast with a named reason instead
 * of dying mid-run.
 */
class BrowserAgentStepsTest {

    private fun job(vararg steps: JSONObject): JSONArray {
        val arr = JSONArray()
        for (s in steps) arr.put(s)
        return arr
    }

    private fun step(action: String, block: JSONObject.() -> Unit = {}): JSONObject =
        JSONObject().apply { put("action", action); block() }

    @Test
    fun `new agent steps pass validation after goto`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("list_links"),
            step("click_link") { put("index", 2) },
            step("click_link") { put("text", "Login") },
            step("fill_form") {
                put(
                    "fields", JSONArray().apply {
                        put(JSONObject().apply { put("match", "email"); put("value", "a@b.c") })
                    }
                )
                put("submit", false)
            },
            step("cookies_count") { put("url", "https://example.com") },
            step("cookies_clear") { put("url", "https://example.com") },
            step("assert_text") { put("text", "Welcome") }
        )
        JarvisJobEngine.validateSteps(steps, requireGotoFirst = true, requireAssertion = true)
    }

    @Test
    fun `click_link without index or text fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("click_link")
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `fill_form without fields fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("fill_form")
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `fill_form with a field missing value fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("fill_form") {
                put(
                    "fields", JSONArray().apply {
                        put(JSONObject().apply { put("match", "email") })
                    }
                )
            }
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `cookies_count without url fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("cookies_count")
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `cookies_clear without url fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("cookies_clear")
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `new steps are in the ACTIONS set`() {
        for (a in listOf("list_links", "click_link", "fill_form", "cookies_count", "cookies_clear")) {
            assertTrue("missing action $a", JarvisJobEngine.ACTIONS.contains(a))
        }
    }

    @Test
    fun `fill_form step does not replay on resume (only goto does)`() {
        assertTrue(JarvisJobEngine.replaysOnResume("goto"))
        for (a in listOf("list_links", "click_link", "fill_form", "cookies_count", "cookies_clear")) {
            assertTrue("step $a must not replay", !JarvisJobEngine.replaysOnResume(a))
        }
    }
}
