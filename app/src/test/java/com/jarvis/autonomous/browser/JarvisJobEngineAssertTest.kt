package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (P4.1) — a BROWSER_JOB must prove something: with
 * requireAssertion=true, validateSteps rejects a non-empty job
 * carrying no wait_text / assert_text step. The default (false)
 * keeps the validator's other-rule tests untouched — every real
 * BROWSER_JOB path (run() + the executor's upfront W1 check)
 * passes true. Pure JVM — no WebView.
 */
class JarvisJobEngineAssertTest {

    private fun steps(json: String): JSONArray = JSONArray(json)

    @Test
    fun `job with assert_text passes`() {
        JarvisJobEngine.validateSteps(
            steps(
                """[{"action":"goto","url":"https://example.com"},
                    {"action":"assert_text","text":"Hello"}]"""
            ),
            requireAssertion = true
        )
    }

    @Test
    fun `job with wait_text passes`() {
        JarvisJobEngine.validateSteps(
            steps(
                """[{"action":"goto","url":"https://example.com"},
                    {"action":"wait_text","text":"Hello"}]"""
            ),
            requireAssertion = true
        )
    }

    @Test
    fun `job with no assertion fails`() {
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(
                steps(
                    """[{"action":"goto","url":"https://example.com"},
                        {"action":"click_text","text":"Next"},
                        {"action":"screenshot"}]"""
                ),
                requireAssertion = true
            )
        }
        assertTrue(err.message!!.contains("wait_text or assert_text"))
    }

    @Test
    fun `empty job is exempt from the assertion rule`() {
        // Nothing to prove — an empty job still passes.
        JarvisJobEngine.validateSteps(JSONArray(), requireAssertion = true)
    }

    @Test
    fun `per-step error still wins over the assertion error`() {
        // A malformed step names its own problem, not the missing
        // assertion — the assertion check runs after per-step rules.
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(
                steps("""[{"action":"goto","url":"https://example.com"},{"action":"download"}]"""),
                requireAssertion = true
            )
        }
        assertTrue(err.message!!.contains("url or selector missing"))
    }

    @Test
    fun `goto-first error still wins over the assertion error`() {
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(
                steps("""[{"action":"click_text","text":"Next"}]"""),
                requireAssertion = true
            )
        }
        assertTrue(err.message!!.contains("step 0 must be goto"))
    }

    @Test
    fun `assertion rule is off by default`() {
        // The validator's existing tests call with defaults — a
        // no-assertion job still passes there.
        JarvisJobEngine.validateSteps(
            steps(
                """[{"action":"goto","url":"https://example.com"},
                    {"action":"click_text","text":"Next"}]"""
            )
        )
    }
}
