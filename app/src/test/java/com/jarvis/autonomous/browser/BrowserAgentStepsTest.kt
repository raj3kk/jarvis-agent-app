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

    // ---- 1.36.13 (vc 95): vision actions ----

    @Test
    fun `vision steps pass validation after goto`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("tap_xy") { put("x", 500); put("y", 300) },
            step("swipe") { put("x1", 500); put("y1", 700); put("x2", 500); put("y2", 300) },
            step("swipe") { put("direction", "up") },
            step("copy") { put("selector", "#result") },
            step("copy") { put("text", "hello") },
            step("paste") { put("selector", "#notes") },
            step("paste"),
            step("assert_text") { put("text", "Welcome") }
        )
        JarvisJobEngine.validateSteps(steps, requireGotoFirst = true, requireAssertion = true)
    }

    @Test
    fun `vision steps are in the ACTIONS set and do not replay on resume`() {
        for (a in listOf("tap_xy", "swipe", "copy", "paste")) {
            assertTrue("missing action $a", JarvisJobEngine.ACTIONS.contains(a))
            assertTrue("step $a must not replay", !JarvisJobEngine.replaysOnResume(a))
        }
    }

    @Test
    fun `tap_xy with out of range coordinates fails validation`() {
        val bad = listOf(
            step("tap_xy") { put("x", 1200); put("y", 300) },
            step("tap_xy") { put("x", 500); put("y", -1) },
            step("tap_xy")
        )
        for (s in bad) {
            val steps = job(step("goto") { put("url", "https://example.com") }, s)
            assertThrows(JarvisJobEngine.JobFailed::class.java) {
                JarvisJobEngine.validateSteps(steps)
            }
        }
    }

    @Test
    fun `swipe with no points and no direction fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("swipe")
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `swipe with same start and end fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("swipe") { put("x1", 500); put("y1", 500); put("x2", 500); put("y2", 500) }
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `swipe with bad direction fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("swipe") { put("direction", "diagonal") }
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    // ---- 1.36.16 (Audit 1 L4): pinch + long_press ----

    @Test
    fun `pinch and long_press steps pass validation after goto`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("pinch") { put("x", 500); put("y", 500); put("scale", 1.5) },
            step("pinch") { put("x", 500); put("y", 500); put("scale", 0.5) },
            step("long_press") { put("x", 500); put("y", 300) },
            step("assert_text") { put("text", "Welcome") }
        )
        JarvisJobEngine.validateSteps(steps, requireGotoFirst = true, requireAssertion = true)
    }

    @Test
    fun `pinch and long_press are in the ACTIONS set and do not replay on resume`() {
        for (a in listOf("pinch", "long_press")) {
            assertTrue("missing action $a", JarvisJobEngine.ACTIONS.contains(a))
            assertTrue("step $a must not replay", !JarvisJobEngine.replaysOnResume(a))
        }
    }

    @Test
    fun `pinch with bad scale fails validation`() {
        val bad = listOf(
            step("pinch") { put("x", 500); put("y", 500); put("scale", 1.0) },
            step("pinch") { put("x", 500); put("y", 500); put("scale", 0.1) },
            step("pinch") { put("x", 500); put("y", 500); put("scale", 5.0) },
            step("pinch") { put("x", 500); put("y", 500) },
            step("pinch") { put("x", 1200); put("y", 500); put("scale", 1.5) }
        )
        for (s in bad) {
            val steps = job(step("goto") { put("url", "https://example.com") }, s)
            assertThrows(JarvisJobEngine.JobFailed::class.java) {
                JarvisJobEngine.validateSteps(steps)
            }
        }
    }

    @Test
    fun `long_press with bad coordinates fails validation`() {
        val bad = listOf(
            step("long_press") { put("x", 500); put("y", -1) },
            step("long_press")
        )
        for (s in bad) {
            val steps = job(step("goto") { put("url", "https://example.com") }, s)
            assertThrows(JarvisJobEngine.JobFailed::class.java) {
                JarvisJobEngine.validateSteps(steps)
            }
        }
    }

    @Test
    fun `copy without selector or text fails validation`() {
        val steps = job(
            step("goto") { put("url", "https://example.com") },
            step("copy")
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }
}
