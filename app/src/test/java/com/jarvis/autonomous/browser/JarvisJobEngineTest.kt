package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.15.0-PRO (redesign R0) — unit tests for the Whop-style browser engine's
 * PURE parts (no WebView, no Android runtime — plain JUnit4 on the JVM,
 * same as DocContextPromptTest). The WebView-driving paths (goto/click/
 * type/extract/screenshot/upload) cannot run on the JVM and are covered
 * by the phone tests B-T1–B-T12, not here. A test that needs a WebView
 * would fail in CI with a stub — so there is deliberately none.
 */
class JarvisJobEngineTest {

    // ---- validateSteps ----

    @Test
    fun `valid steps pass validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"wait","ms":500},
            {"action":"wait_text","text":"Hello"},
            {"action":"assert_text","text":"Hello"},
            {"action":"click_text","text":"Next"},
            {"action":"type","selector":"input","text":"hi"},
            {"action":"js","code":"document.title"},
            {"action":"extract","key":"title","code":"document.title"},
            {"action":"screenshot","key":"frame.png"},
            {"action":"upload","selector":"input[type=file]"}
            ]"""
        )
        // Must not throw.
        JarvisJobEngine.validateSteps(steps)
    }

    // ---- 1.30.0 Batch 2 (G3/G5) — new actions validate ----

    @Test
    fun `new batch2 actions pass validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"download","url":"https://example.com/file.pdf"},
            {"action":"download","selector":"a.dl"},
            {"action":"download","url":"https://example.com/f.pdf","selector":"a.dl","key":"manual"},
            {"action":"scroll","y":800},
            {"action":"scroll","dy":-300},
            {"action":"scroll","selector":"#footer"},
            {"action":"scroll","to":"bottom"},
            {"action":"select","selector":"select#country","value":"IN"},
            {"action":"click_selector","selector":"button.icon-btn"},
            {"action":"check","selector":"input#agree"},
            {"action":"check","selector":"input#optout","checked":false}
            ]"""
        )
        // Must not throw.
        JarvisJobEngine.validateSteps(steps)
        assertTrue(JarvisJobEngine.ACTIONS.containsAll(
            listOf("download", "scroll", "select", "click_selector", "check")
        ))
    }

    @Test
    fun `download without url or selector fails validation`() {
        val steps = JSONArray(
            """[{"action":"goto","url":"https://example.com"},{"action":"download"}]"""
        )
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
        assertTrue(err.message!!.contains("url or selector missing"))
    }

    @Test
    fun `scroll without target fails validation`() {
        val steps = JSONArray(
            """[{"action":"goto","url":"https://example.com"},{"action":"scroll"}]"""
        )
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
        assertTrue(err.message!!.contains("y, dy, selector or to missing"))
    }

    @Test
    fun `select without selector or value fails validation`() {
        val noSelector = JSONArray(
            """[{"action":"goto","url":"https://example.com"},{"action":"select","value":"IN"}]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(noSelector)
        }
        val noValue = JSONArray(
            """[{"action":"goto","url":"https://example.com"},{"action":"select","selector":"select#country"}]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(noValue)
        }
    }

    @Test
    fun `click_selector without selector fails validation`() {
        val steps = JSONArray(
            """[{"action":"goto","url":"https://example.com"},{"action":"click_selector"}]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `check without selector fails validation`() {
        val steps = JSONArray(
            """[{"action":"goto","url":"https://example.com"},{"action":"check"}]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    // ---- 1.30.0 (E3) — js result emptiness ----

    @Test
    fun `isJsResultEmpty rejects blank undefined and error objects`() {
        assertTrue(JarvisJobEngine.isJsResultEmpty(""))
        assertTrue(JarvisJobEngine.isJsResultEmpty("   "))
        assertTrue(JarvisJobEngine.isJsResultEmpty("undefined"))
        assertTrue(JarvisJobEngine.isJsResultEmpty("{\"__err\":\"boom\"}"))
    }

    @Test
    fun `isJsResultEmpty accepts real values`() {
        assertTrue(!JarvisJobEngine.isJsResultEmpty("hello"))
        assertTrue(!JarvisJobEngine.isJsResultEmpty("0"))
        assertTrue(!JarvisJobEngine.isJsResultEmpty("false"))
        assertTrue(!JarvisJobEngine.isJsResultEmpty("{\"price\": 99}"))
    }

    // ---- 1.30.0 (W9) — resume replay rule ----

    @Test
    fun `replaysOnResume only replays goto`() {
        assertTrue(JarvisJobEngine.replaysOnResume("goto"))
        for (a in listOf(
            "wait", "wait_text", "assert_text", "click_text", "type",
            "js", "extract", "screenshot", "upload", "download",
            "scroll", "select", "click_selector", "check"
        )) {
            assertTrue(!JarvisJobEngine.replaysOnResume(a))
        }
    }

    // ---- 1.30.0 (E5) — timeouts present, not duplicated ----

    @Test
    fun `job timeout and wait cap constants are present`() {
        assertEquals(600_000L, JarvisJobEngine.JOB_TIMEOUT_MS)
        assertEquals(60_000L, JarvisJobEngine.MAX_WAIT_MS_PER_STEP)
    }

    @Test
    fun `empty steps pass validation`() {
        JarvisJobEngine.validateSteps(JSONArray())
    }

    // ---- 1.41.0 (vc 106) — SoM actions validate ----

    @Test
    fun `tap_element and list_elements pass validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"list_elements"},
            {"action":"tap_element","element":3},
            {"action":"tap_element","element":0}
            ]"""
        )
        // Must not throw.
        JarvisJobEngine.validateSteps(steps)
        assertTrue(
            JarvisJobEngine.ACTIONS.containsAll(
                listOf("tap_element", "list_elements")
            )
        )
    }

    @Test
    fun `tap_element without element fails validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"tap_element"}
            ]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `tap_element with negative element fails validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"tap_element","element":-1}
            ]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `unknown action fails validation`() {
        val steps = JSONArray("""[{"action":"teleport","url":"https://example.com"}]""")
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `goto without url fails validation`() {
        val steps = JSONArray("""[{"action":"goto"}]""")
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
        assertTrue(err.message!!.contains("url missing"))
    }

    @Test
    fun `click_text without text fails validation`() {
        val steps = JSONArray("""[{"action":"click_text"}]""")
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `type without selector fails validation`() {
        val steps = JSONArray("""[{"action":"type","text":"hi"}]""")
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `extract without key fails validation`() {
        val steps = JSONArray("""[{"action":"extract","code":"document.title"}]""")
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `non-object step fails validation`() {
        val steps = JSONArray("""["goto"]""")
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    // ---- resolveGotoUrl ----

    @Test
    fun `placeholder resolves from extracted values`() {
        val extracted = JSONObject().put("post_url", "https://example.com/p/123")
        val out = JarvisJobEngine.resolveGotoUrl(
            "https://example.com/view?u={{post_url}}", extracted
        )
        assertEquals("https://example.com/view?u=https://example.com/p/123", out)
    }

    @Test
    fun `url without placeholder is unchanged`() {
        val out = JarvisJobEngine.resolveGotoUrl(
            "https://example.com/", JSONObject()
        )
        assertEquals("https://example.com/", out)
    }

    @Test
    fun `unresolved placeholder fails closed`() {
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.resolveGotoUrl("https://example.com/{{missing}}", JSONObject())
        }
        assertTrue(err.message!!.contains("unresolved"))
    }

    @Test
    fun `first step must be goto for headless jobs`() {
        val steps = JSONArray("""[{"action":"click_text","text":"Next"}]""")
        val err = assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
        assertTrue(err.message!!.contains("step 0 must be goto"))
    }

    @Test
    fun `goto-first rule can be relaxed for foreground hosts`() {
        val steps = JSONArray("""[{"action":"click_text","text":"Next"}]""")
        // Must not throw — the R3 foreground host's page is already open.
        JarvisJobEngine.validateSteps(steps, requireGotoFirst = false)
    }

    // ---- resumeStartIndex (JarvisBrowserJobStore, pure) ----

    private fun jobSteps(): JSONArray = JSONArray(
        """[
        {"action":"goto","url":"https://example.com"},
        {"action":"click_text","text":"Next"},
        {"action":"extract","key":"title","code":"document.title"},
        {"action":"goto","url":"https://example.com/page2"},
        {"action":"extract","key":"heading","code":"document.title"}
        ]"""
    )

    @Test
    fun `resume fresh job starts at step 0`() {
        assertEquals(0, JarvisBrowserJobStore.resumeStartIndex(jobSteps(), emptySet()))
    }

    @Test
    fun `resume after first goto replays the goto`() {
        assertEquals(0, JarvisBrowserJobStore.resumeStartIndex(jobSteps(), setOf(0)))
    }

    @Test
    fun `resume after goto plus click replays from the goto`() {
        assertEquals(0, JarvisBrowserJobStore.resumeStartIndex(jobSteps(), setOf(0, 1)))
    }

    @Test
    fun `resume replays from the last completed goto`() {
        // Steps 0-3 done (goto, click, extract, goto) — the page is
        // page2, so resume re-runs step 3 (the goto), not step 0.
        assertEquals(3, JarvisBrowserJobStore.resumeStartIndex(jobSteps(), setOf(0, 1, 2, 3)))
    }

    @Test
    fun `resume with no completed goto returns first todo step`() {
        // No goto in the completed prefix (cannot happen for a headless
        // job — step 0 must be goto — but the pure rule degrades safely).
        val steps = JSONArray(
            """[{"action":"click_text","text":"Next"},{"action":"extract","key":"t","code":"document.title"}]"""
        )
        assertEquals(1, JarvisBrowserJobStore.resumeStartIndex(steps, setOf(0)))
    }

    @Test
    fun `resume with all steps complete returns steps length`() {
        assertEquals(5, JarvisBrowserJobStore.resumeStartIndex(jobSteps(), setOf(0, 1, 2, 3, 4)))
    }

    @Test
    fun `resume with a gap stops at the first missing step`() {
        // Completed {0, 2} cannot happen in a real run (steps run in
        // order) — the rule still degrades safely: first todo is 1,
        // last completed goto before it is 0.
        assertEquals(0, JarvisBrowserJobStore.resumeStartIndex(jobSteps(), setOf(0, 2)))
    }

    // ---- sanitizeFrameKey ----

    @Test
    fun `frame key strips unsafe chars`() {
        assertEquals("frame_1.png", JarvisJobEngine.sanitizeFrameKey("frame 1.png"))
        assertEquals("a_b_c", JarvisJobEngine.sanitizeFrameKey("a/b\\c"))
        assertEquals("frame-1_2.png", JarvisJobEngine.sanitizeFrameKey("frame-1_2.png"))
    }

    // ---- decodeJsResult ----

    @Test
    fun `decodeJsResult unquotes JSON strings`() {
        assertEquals("hello", JarvisJobEngine.decodeJsResult("\"hello\""))
        assertEquals("a b", JarvisJobEngine.decodeJsResult("\"a b\""))
    }

    @Test
    fun `decodeJsResult passes numbers and booleans through`() {
        assertEquals("123", JarvisJobEngine.decodeJsResult("123"))
        assertEquals("true", JarvisJobEngine.decodeJsResult("true"))
    }

    @Test
    fun `decodeJsResult maps null and blank to empty`() {
        assertEquals("", JarvisJobEngine.decodeJsResult("null"))
        assertEquals("", JarvisJobEngine.decodeJsResult(""))
        assertEquals("", JarvisJobEngine.decodeJsResult(null))
    }

    @Test
    fun `decodeJsResult keeps error objects as text`() {
        val out = JarvisJobEngine.decodeJsResult("{\"__err\":\"boom\"}")
        assertTrue(out.contains("boom"))
    }

    // ---- JarvisUploadBridge (pure JVM — CountDownLatch only) ----

    @Test
    fun `upload bridge unarmed await returns false immediately`() {
        JarvisUploadBridge.disarm()
        assertEquals(false, JarvisUploadBridge.awaitFile(100))
    }

    @Test
    fun `upload bridge signal unblocks await with true`() {
        JarvisUploadBridge.arm()
        Thread { Thread.sleep(50); JarvisUploadBridge.signal(true) }.start()
        assertEquals(true, JarvisUploadBridge.awaitFile(5000))
        JarvisUploadBridge.disarm()
    }

    @Test
    fun `upload bridge signal false unblocks await with false`() {
        JarvisUploadBridge.arm()
        Thread { Thread.sleep(50); JarvisUploadBridge.signal(false) }.start()
        assertEquals(false, JarvisUploadBridge.awaitFile(5000))
        JarvisUploadBridge.disarm()
    }

    @Test
    fun `upload bridge disarm clears armed state`() {
        JarvisUploadBridge.arm()
        assertTrue(JarvisUploadBridge.isArmed())
        JarvisUploadBridge.disarm()
        assertEquals(false, JarvisUploadBridge.isArmed())
    }

    // ---- 1.28.5 (E5) — wait cap ----

    @Test
    fun `capWaitMs passes short waits through`() {
        assertEquals(2000L, JarvisJobEngine.capWaitMs(2000L))
        assertEquals(60_000L, JarvisJobEngine.capWaitMs(60_000L))
        assertEquals(0L, JarvisJobEngine.capWaitMs(0L))
    }

    @Test
    fun `capWaitMs clamps long and negative waits`() {
        assertEquals(60_000L, JarvisJobEngine.capWaitMs(120_000L))
        assertEquals(60_000L, JarvisJobEngine.capWaitMs(Long.MAX_VALUE))
        assertEquals(0L, JarvisJobEngine.capWaitMs(-5L))
    }

    // ---- 1.28.5 (E2) — empty extract detection ----

    @Test
    fun `isExtractEmpty rejects blank and undefined`() {
        assertTrue(JarvisJobEngine.isExtractEmpty(""))
        assertTrue(JarvisJobEngine.isExtractEmpty("   "))
        assertTrue(JarvisJobEngine.isExtractEmpty("undefined"))
    }

    @Test
    fun `isExtractEmpty rejects JS error objects`() {
        assertTrue(JarvisJobEngine.isExtractEmpty("{\"__err\":\"boom\"}"))
    }

    @Test
    fun `isExtractEmpty accepts real values`() {
        assertTrue(!JarvisJobEngine.isExtractEmpty("hello"))
        assertTrue(!JarvisJobEngine.isExtractEmpty("0"))
        assertTrue(!JarvisJobEngine.isExtractEmpty("false"))
        assertTrue(!JarvisJobEngine.isExtractEmpty("{\"price\": 99}"))
    }

    // ---- 1.50.0 (vc 115) — upload_staged validation ----

    @Test
    fun `upload_staged with file passes validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"upload_staged","file":"form.pdf","selector":"input[type=file]"}
            ]"""
        )
        JarvisJobEngine.validateSteps(steps)
        assertTrue("upload_staged" in JarvisJobEngine.ACTIONS)
    }

    @Test
    fun `upload_staged without file fails validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"upload_staged"}
            ]"""
        )
        assertThrows(JarvisJobEngine.JobFailed::class.java) {
            JarvisJobEngine.validateSteps(steps)
        }
    }

    @Test
    fun `probe_virtual_display passes validation`() {
        val steps = JSONArray(
            """[
            {"action":"goto","url":"https://example.com"},
            {"action":"probe_virtual_display","key":"vd"}
            ]"""
        )
        JarvisJobEngine.validateSteps(steps)
        assertTrue("probe_virtual_display" in JarvisJobEngine.ACTIONS)
    }
}
