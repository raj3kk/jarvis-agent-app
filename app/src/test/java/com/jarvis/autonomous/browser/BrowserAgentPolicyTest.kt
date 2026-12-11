package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.8-PRO (vc 90) — BrowserAgentPolicy unit tests (pure JVM).
 */
class BrowserAgentPolicyTest {

    @Test
    fun shouldSpeak_progressNeverResultAlways() {
        assertFalse(BrowserAgentPolicy.shouldSpeak(BrowserAgentPolicy.SpeakPhase.PROGRESS))
        assertTrue(BrowserAgentPolicy.shouldSpeak(BrowserAgentPolicy.SpeakPhase.RESULT))
        assertTrue(BrowserAgentPolicy.shouldSpeak(BrowserAgentPolicy.SpeakPhase.NEED_INFO))
        assertTrue(BrowserAgentPolicy.shouldSpeak(BrowserAgentPolicy.SpeakPhase.BLOCKER))
        assertTrue(BrowserAgentPolicy.shouldSpeak(BrowserAgentPolicy.SpeakPhase.CONFIRM))
    }

    @Test
    fun isMechanicLine_urlIsMechanicPlainResultIsNot() {
        assertTrue(BrowserAgentPolicy.isMechanicLine("https://example.com/login"))
        assertTrue(BrowserAgentPolicy.isMechanicLine("Link khola: https://example.com"))
        assertTrue(BrowserAgentPolicy.isMechanicLine("{\"action\":\"goto\"}"))
        assertFalse(BrowserAgentPolicy.isMechanicLine("Form bhar diya, login ho gaya."))
        assertFalse(BrowserAgentPolicy.isMechanicLine("Kaam ho gaya bhai."))
    }

    @Test
    fun isPaymentText_detects() {
        assertTrue(BrowserAgentPolicy.isPaymentText("Pay karo"))
        assertTrue(BrowserAgentPolicy.isPaymentText("card details bharo"))
        assertTrue(BrowserAgentPolicy.isPaymentText("UPI se payment"))
        assertFalse(BrowserAgentPolicy.isPaymentText("Form bharo"))
        assertFalse(BrowserAgentPolicy.isPaymentText("Login karo"))
    }

    // 1.36.18 (U7): narrowed payment keywords — "price",
    // "amount" and "order" describe DATA, not a payment action,
    // and must not block a fill/submit. Word boundaries keep
    // "repayment" / "display" from matching "pay".
    @Test
    fun isPaymentText_narrowedWordsDoNotBlock() {
        assertFalse(BrowserAgentPolicy.isPaymentText("Price kya hai?"))
        assertFalse(BrowserAgentPolicy.isPaymentText("Total amount dikhao"))
        assertFalse(BrowserAgentPolicy.isPaymentText("Order status check karo"))
        assertFalse(BrowserAgentPolicy.isPaymentText("repayment schedule"))
        assertFalse(BrowserAgentPolicy.isPaymentText("display price"))
        assertTrue(BrowserAgentPolicy.isPaymentText("paisa bhejo"))
        assertTrue(BrowserAgentPolicy.isPaymentText("checkout karo"))
        assertTrue(BrowserAgentPolicy.isPaymentText("bill bharo"))
        assertTrue(BrowserAgentPolicy.isPaymentText("CVV daalo"))
    }

    @Test
    fun isOtpField_detects() {
        val otp = InventoryField("Enter OTP", "otp", "text", "6-digit code", "otp")
        assertTrue(BrowserAgentPolicy.isOtpField(otp))
        val code = InventoryField("Verification code", "code", "text", "", "")
        assertTrue(BrowserAgentPolicy.isOtpField(code))
        val email = InventoryField("Email address", "email", "email", "", "")
        assertFalse(BrowserAgentPolicy.isOtpField(email))
    }

    @Test
    fun hasOtpField_scansForms() {
        val inv = PageInventory(
            url = "https://x", title = "",
            forms = listOf(
                InventoryForm(0, "", listOf(InventoryField("Enter OTP", "otp", "text", "", "")), "")
            )
        )
        assertTrue(BrowserAgentPolicy.hasOtpField(inv))
        assertTrue(BrowserAgentPolicy.requiresUserForPage(inv))
        val noOtp = PageInventory(url = "https://x", title = "", forms = emptyList())
        assertFalse(BrowserAgentPolicy.hasOtpField(noOtp))
    }

    @Test
    fun hasOtpField_ignoresHiddenFields() {
        // 1.36.11: a hidden field NAMED for an OTP (a CSRF
        // token / session field named e.g. "otp_token") is not
        // an OTP a human would type — the agent must not park
        // the page for it.
        val inv = PageInventory(
            url = "https://x", title = "",
            forms = listOf(
                InventoryForm(
                    0, "",
                    listOf(
                        InventoryField("", "otp_token", "hidden", "", "otp_token", hidden = true),
                        InventoryField("Email", "email", "email", "", "")
                    ),
                    ""
                )
            )
        )
        assertFalse(BrowserAgentPolicy.hasOtpField(inv))
        assertFalse(BrowserAgentPolicy.requiresUserForPage(inv))
    }

    @Test
    fun requiresUserForStep_paymentSubmitNeedsUserPlainFillDoesNot() {
        val pay = BrowserAgentPolicy.BrowserAgentStep(
            action = "fill_form",
            fields = listOf(BrowserAgentPolicy.FieldValue("card", "4111")),
            submit = true
        )
        assertTrue(BrowserAgentPolicy.requiresUserForStep(pay, "checkout"))
        val plain = BrowserAgentPolicy.BrowserAgentStep(
            action = "fill_form",
            fields = listOf(BrowserAgentPolicy.FieldValue("email", "a@b.c")),
            submit = true
        )
        assertFalse(BrowserAgentPolicy.requiresUserForStep(plain, "login"))
        val noSubmit = BrowserAgentPolicy.BrowserAgentStep(
            action = "fill_form",
            fields = listOf(BrowserAgentPolicy.FieldValue("card", "4111")),
            submit = false
        )
        assertFalse(BrowserAgentPolicy.requiresUserForStep(noSubmit, "checkout"))
    }

    @Test
    fun parseStep_validActions() {
        val goto = BrowserAgentPolicy.parseStep("""{"action":"goto","url":"https://example.com"}""")
        assertNotNull(goto)
        assertEquals("https://example.com", goto!!.url)
        val click = BrowserAgentPolicy.parseStep("""{"action":"click_link","index":2}""")
        assertNotNull(click)
        assertEquals(2, click!!.linkIndex)
        val clickText = BrowserAgentPolicy.parseStep("""{"action":"click_link","text":"Login"}""")
        assertNotNull(clickText)
        assertEquals("Login", clickText!!.linkText)
        val fill = BrowserAgentPolicy.parseStep(
            """{"action":"fill_form","fields":[{"match":"email","value":"a@b.c"}],"submit":true}"""
        )
        assertNotNull(fill)
        assertEquals(1, fill!!.fields.size)
        assertTrue(fill.submit)
        val done = BrowserAgentPolicy.parseStep("""{"action":"done","result":"Form bhar diya."}""")
        assertNotNull(done)
        assertEquals("Form bhar diya.", done!!.result)
        val need = BrowserAgentPolicy.parseStep("""{"action":"need_info","question":"Konsa email use karun?"}""")
        assertNotNull(need)
        val cookies = BrowserAgentPolicy.parseStep("""{"action":"cookies_count","url":"https://example.com"}""")
        assertNotNull(cookies)
        val clear = BrowserAgentPolicy.parseStep("""{"action":"cookies_clear","url":"https://example.com"}""")
        assertNotNull(clear)
    }

    @Test
    fun parseStep_rejectsUnknownAndIncomplete() {
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"fly_to_moon"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"goto"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"click_link"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"fill_form","fields":[]}"""))
        // Samajhdar P2: blank value parses (FieldStore resolves
        // it); a blank match is still rejected.
        assertNotNull(BrowserAgentPolicy.parseStep("""{"action":"fill_form","fields":[{"match":"email","value":""}]}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"fill_form","fields":[{"match":"","value":"x"}]}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"done"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"need_info"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{not json"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"type","selector":"#x"}"""))
    }

    @Test
    fun stepToJobJson_convertsEngineSteps() {
        val click = BrowserAgentPolicy.BrowserAgentStep(action = "click_link", linkIndex = 3)
        val job = BrowserAgentPolicy.stepToJobJson(click)
        assertNotNull(job)
        assertEquals("click_link", job!!.optString("action"))
        assertEquals(3, job.optInt("index"))
        val fill = BrowserAgentPolicy.BrowserAgentStep(
            action = "fill_form",
            fields = listOf(BrowserAgentPolicy.FieldValue("email", "a@b.c")),
            submit = true
        )
        val fillJob = BrowserAgentPolicy.stepToJobJson(fill)
        assertNotNull(fillJob)
        assertEquals("fill_form", fillJob!!.optString("action"))
        assertTrue(fillJob.optBoolean("submit"))
        assertEquals(1, fillJob.optJSONArray("fields")!!.length())
        // Terminal steps have no engine step.
        assertNull(BrowserAgentPolicy.stepToJobJson(BrowserAgentPolicy.BrowserAgentStep(action = "done", result = "ok")))
        assertNull(BrowserAgentPolicy.stepToJobJson(BrowserAgentPolicy.BrowserAgentStep(action = "need_info", question = "q?")))
    }

    // ---- 1.36.13 (vc 95): vision actions ----

    @Test
    fun parseStep_visionActionsValid() {
        val tap = BrowserAgentPolicy.parseStep("""{"action":"tap_xy","x":500,"y":300}""")
        assertNotNull(tap)
        assertEquals(500, tap!!.x)
        assertEquals(300, tap.y)
        // Edge coordinates are valid.
        assertNotNull(BrowserAgentPolicy.parseStep("""{"action":"tap_xy","x":0,"y":1000}"""))
        val swipePoints = BrowserAgentPolicy.parseStep(
            """{"action":"swipe","x1":500,"y1":700,"x2":500,"y2":300}"""
        )
        assertNotNull(swipePoints)
        assertEquals(500, swipePoints!!.x)
        assertEquals(700, swipePoints.y)
        assertEquals(500, swipePoints.x2)
        assertEquals(300, swipePoints.y2)
        val swipeDir = BrowserAgentPolicy.parseStep("""{"action":"swipe","direction":"up"}""")
        assertNotNull(swipeDir)
        assertEquals("up", swipeDir!!.direction)
        val copySel = BrowserAgentPolicy.parseStep("""{"action":"copy","selector":"#result"}""")
        assertNotNull(copySel)
        assertEquals("#result", copySel!!.selector)
        val copyText = BrowserAgentPolicy.parseStep("""{"action":"copy","text":"hello"}""")
        assertNotNull(copyText)
        assertEquals("hello", copyText!!.text)
        val pasteSel = BrowserAgentPolicy.parseStep("""{"action":"paste","selector":"#notes"}""")
        assertNotNull(pasteSel)
        // Selector is optional for paste (blank = focused field).
        assertNotNull(BrowserAgentPolicy.parseStep("""{"action":"paste"}"""))
    }

    @Test
    fun parseStep_visionActionsRejectBadCoordinates() {
        // Out of the 0-1000 space.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"tap_xy","x":1200,"y":300}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"tap_xy","x":500,"y":-1}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"tap_xy"}"""))
        // Swipe with no points and no direction.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"swipe"}"""))
        // Swipe start == end is not a drag.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"swipe","x1":500,"y1":500,"x2":500,"y2":500}"""))
        // Bad direction.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"swipe","direction":"diagonal"}"""))
        // Copy with neither selector nor text.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"copy"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"copy","text":""}"""))
    }

    @Test
    fun stepToJobJson_visionActions() {
        val tap = BrowserAgentPolicy.BrowserAgentStep(action = "tap_xy", x = 500, y = 300)
        val tapJob = BrowserAgentPolicy.stepToJobJson(tap)
        assertNotNull(tapJob)
        assertEquals("tap_xy", tapJob!!.optString("action"))
        assertEquals(500, tapJob.optInt("x"))
        assertEquals(300, tapJob.optInt("y"))
        val swipe = BrowserAgentPolicy.BrowserAgentStep(action = "swipe", direction = "left")
        val swipeJob = BrowserAgentPolicy.stepToJobJson(swipe)
        assertNotNull(swipeJob)
        assertEquals("left", swipeJob!!.optString("direction"))
        val copy = BrowserAgentPolicy.BrowserAgentStep(action = "copy", selector = "#result")
        val copyJob = BrowserAgentPolicy.stepToJobJson(copy)
        assertNotNull(copyJob)
        assertEquals("#result", copyJob!!.optString("selector"))
        val paste = BrowserAgentPolicy.BrowserAgentStep(action = "paste")
        val pasteJob = BrowserAgentPolicy.stepToJobJson(paste)
        assertNotNull(pasteJob)
        assertEquals("paste", pasteJob!!.optString("action"))
    }

    @Test
    fun requiresUserForStep_visionActionsAreNotGated() {
        // Ordinary interaction — the safety gates (payment / OTP /
        // delete) apply to what the page IS, not to the input method.
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "tap_xy", x = 500, y = 300)))
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "swipe", direction = "up")))
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "copy", selector = "#x")))
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "paste")))
        assertTrue("tap_xy" in BrowserAgentPolicy.AGENT_ACTIONS)
        assertTrue("swipe" in BrowserAgentPolicy.AGENT_ACTIONS)
        assertTrue("copy" in BrowserAgentPolicy.AGENT_ACTIONS)
        assertTrue("paste" in BrowserAgentPolicy.AGENT_ACTIONS)
    }

    // ---- 1.36.16 (Audit 1 L4): pinch + long_press ----

    @Test
    fun parseStep_pinchAndLongPressValid() {
        val pinch = BrowserAgentPolicy.parseStep("""{"action":"pinch","x":500,"y":500,"scale":1.5}""")
        assertNotNull(pinch)
        assertEquals(500, pinch!!.x)
        assertEquals(500, pinch.y)
        assertEquals(1.5, pinch.scale, 0.001)
        // Zoom out is a valid scale too.
        val pinchOut = BrowserAgentPolicy.parseStep("""{"action":"pinch","x":500,"y":500,"scale":0.5}""")
        assertNotNull(pinchOut)
        assertEquals(0.5, pinchOut!!.scale, 0.001)
        val press = BrowserAgentPolicy.parseStep("""{"action":"long_press","x":500,"y":300}""")
        assertNotNull(press)
        assertEquals(500, press!!.x)
        assertEquals(300, press.y)
        assertTrue("pinch" in BrowserAgentPolicy.AGENT_ACTIONS)
        assertTrue("long_press" in BrowserAgentPolicy.AGENT_ACTIONS)
    }

    @Test
    fun parseStep_pinchAndLongPressRejectBadInput() {
        // Scale 1.0 is a no-op pinch.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"pinch","x":500,"y":500,"scale":1.0}"""))
        // Scale outside 0.25–4.0.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"pinch","x":500,"y":500,"scale":0.1}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"pinch","x":500,"y":500,"scale":5.0}"""))
        // Scale missing.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"pinch","x":500,"y":500}"""))
        // Bad coordinates.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"pinch","x":1200,"y":500,"scale":1.5}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"long_press","x":500,"y":-1}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"long_press"}"""))
    }

    @Test
    fun stepToJobJson_pinchAndLongPress() {
        val pinch = BrowserAgentPolicy.BrowserAgentStep(action = "pinch", x = 500, y = 500, scale = 2.0)
        val pinchJob = BrowserAgentPolicy.stepToJobJson(pinch)
        assertNotNull(pinchJob)
        assertEquals("pinch", pinchJob!!.optString("action"))
        assertEquals(500, pinchJob.optInt("x"))
        assertEquals(500, pinchJob.optInt("y"))
        assertEquals(2.0, pinchJob.optDouble("scale"), 0.001)
        val press = BrowserAgentPolicy.BrowserAgentStep(action = "long_press", x = 500, y = 300)
        val pressJob = BrowserAgentPolicy.stepToJobJson(press)
        assertNotNull(pressJob)
        assertEquals("long_press", pressJob!!.optString("action"))
        assertEquals(500, pressJob.optInt("x"))
        assertEquals(300, pressJob.optInt("y"))
    }

    @Test
    fun requiresUserForStep_pinchAndLongPressAreNotGated() {
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "pinch", x = 500, y = 500, scale = 1.5)))
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "long_press", x = 500, y = 300)))
    }

    // ---- 1.41.0 (vc 106): tap_element (SoM) --------------------------

    @Test
    fun parseStep_tapElementValid() {
        val step = BrowserAgentPolicy.parseStep("""{"action":"tap_element","element":3}""")
        assertNotNull(step)
        assertEquals("tap_element", step!!.action)
        assertEquals(3, step.element)
        // Element 0 is valid (the first numbered element).
        assertNotNull(BrowserAgentPolicy.parseStep("""{"action":"tap_element","element":0}"""))
    }

    @Test
    fun parseStep_tapElementRejectsBadInput() {
        // No element number.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"tap_element"}"""))
        // Negative element number.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"tap_element","element":-1}"""))
    }

    @Test
    fun stepToJobJson_tapElement() {
        val step = BrowserAgentPolicy.BrowserAgentStep(action = "tap_element", element = 3)
        val job = BrowserAgentPolicy.stepToJobJson(step)
        assertNotNull(job)
        assertEquals("tap_element", job!!.optString("action"))
        assertEquals(3, job.optInt("element"))
    }

    @Test
    fun requiresUserForStep_tapElementIsNotGated() {
        // Same as tap_xy: ordinary interaction — the safety gates
        // apply to what the page IS, not to the input method.
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "tap_element", element = 3)))
    }

    // ---- 1.44.0 (Browser agent P1): batch + fan_out ------------

    @Test
    fun parseStep_batchParsesWithSubSteps() {
        val step = BrowserAgentPolicy.parseStep(
            """{"action":"batch","steps":[
                {"action":"type","selector":"#q","text":"x"},
                {"action":"click_link","text":"Search"}
            ]}"""
        )
        assertNotNull(step)
        assertEquals("batch", step!!.action)
        assertEquals(2, step.batchSteps.size)
        assertEquals("type", step.batchSteps[0].action)
        assertEquals("click_link", step.batchSteps[1].action)
        assertTrue(step.fanOutTasks.isEmpty())
    }

    @Test
    fun parseStep_fanOutParsesWithTasks() {
        val step = BrowserAgentPolicy.parseStep(
            """{"action":"fan_out","tasks":[
                {"goal":"price on A","url":"https://a.example.com/item"},
                {"goal":"price on B","url":"https://b.example.com/item"}
            ]}"""
        )
        assertNotNull(step)
        assertEquals("fan_out", step!!.action)
        assertEquals(2, step.fanOutTasks.size)
        assertEquals("https://a.example.com/item", step.fanOutTasks[0].url)
        assertTrue(step.batchSteps.isEmpty())
    }

    @Test
    fun parseStep_batchRejectsBadSubStep() {
        // A malformed sub-step rejects the whole batch (fail-closed).
        assertNull(
            BrowserAgentPolicy.parseStep(
                """{"action":"batch","steps":[
                    {"action":"type","selector":"#q","text":"x"},
                    {"action":"type","selector":""}
                ]}"""
            )
        )
        // A goto that is not last rejects the whole batch.
        assertNull(
            BrowserAgentPolicy.parseStep(
                """{"action":"batch","steps":[
                    {"action":"goto","url":"https://example.com/"},
                    {"action":"click_link","text":"x"}
                ]}"""
            )
        )
    }

    @Test
    fun parseStep_fanOutRejectsOneTask() {
        // One task is not a fan-out (2..3 required).
        assertNull(
            BrowserAgentPolicy.parseStep(
                """{"action":"fan_out","tasks":[
                    {"goal":"only","url":"https://a.example.com/1"}
                ]}"""
            )
        )
    }

    @Test
    fun stepToJobJson_batchAndFanOutAreDriverHandled() {
        // Neither has a single job step — the driver runs a batch
        // in one JobEngine run and fans a fan_out out to sub-tasks.
        val batch = BrowserAgentPolicy.parseStep(
            """{"action":"batch","steps":[{"action":"type","selector":"#q","text":"x"}]}"""
        )!!
        assertNull(BrowserAgentPolicy.stepToJobJson(batch))
        val fanOut = BrowserAgentPolicy.parseStep(
            """{"action":"fan_out","tasks":[
                {"goal":"a","url":"https://a.example.com/1"},
                {"goal":"b","url":"https://b.example.com/1"}
            ]}"""
        )!!
        assertNull(BrowserAgentPolicy.stepToJobJson(fanOut))
        // And neither is gated by itself (the batch gate parks
        // on its sub-steps; fan_out has no user-facing action).
        assertFalse(BrowserAgentPolicy.requiresUserForStep(batch))
        assertFalse(BrowserAgentPolicy.requiresUserForStep(fanOut))
    }
    // 1.50.0 (vc 115): compare_tabs + upload_file.
    @Test
    fun parseStep_compareTabsValid() {
        val step = BrowserAgentPolicy.parseStep(
            """{"action":"compare_tabs","urls":["https://a.com/x","https://b.com/y"],"question":"kaunsa sasta hai?"}"""
        )
        assertNotNull(step)
        assertEquals(2, step!!.urls.size)
        assertEquals("https://a.com/x", step.urls[0])
        assertEquals("kaunsa sasta hai?", step.question)
        assertTrue("compare_tabs" in BrowserAgentPolicy.AGENT_ACTIONS)
    }

    @Test
    fun parseStep_compareTabsRejectsBadInput() {
        // One URL is a read, not a comparison.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"compare_tabs","urls":["https://a.com/x"],"question":"q?"}"""))
        // Five URLs is over the cap.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"compare_tabs","urls":["https://a.com/1","https://a.com/2","https://a.com/3","https://a.com/4","https://a.com/5"],"question":"q?"}"""))
        // Non-http URL.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"compare_tabs","urls":["https://a.com/x","ftp://b.com/y"],"question":"q?"}"""))
        // Duplicate URL.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"compare_tabs","urls":["https://a.com/x","https://a.com/x"],"question":"q?"}"""))
        // Missing question.
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"compare_tabs","urls":["https://a.com/x","https://b.com/y"]}"""))
    }

    @Test
    fun stepToJobJson_compareTabsIsDriverHandled() {
        val step = BrowserAgentPolicy.BrowserAgentStep(
            action = "compare_tabs",
            urls = listOf("https://a.com/x", "https://b.com/y"),
            question = "kaunsa sasta hai?"
        )
        // Null: the driver opens the tabs itself — there is no
        // JobEngine step for a comparison.
        assertNull(BrowserAgentPolicy.stepToJobJson(step))
    }

    @Test
    fun parseStep_uploadFileValid() {
        val step = BrowserAgentPolicy.parseStep("""{"action":"upload_file","file":"form.pdf"}""")
        assertNotNull(step)
        assertEquals("form.pdf", step!!.file)
        assertEquals("input[type=file]", step.selector)
        assertTrue("upload_file" in BrowserAgentPolicy.AGENT_ACTIONS)
        val withSel = BrowserAgentPolicy.parseStep("""{"action":"upload_file","file":"photo.jpg","selector":"#upload"}""")
        assertEquals("#upload", withSel!!.selector)
    }

    @Test
    fun parseStep_uploadFileRejectsBadInput() {
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"upload_file"}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"upload_file","file":""}"""))
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"upload_file","file":"form.pdf","selector":""}"""))
    }

    @Test
    fun stepToJobJson_uploadFileMapsToUploadStaged() {
        val step = BrowserAgentPolicy.BrowserAgentStep(action = "upload_file", file = "form.pdf", selector = "#upload")
        val job = BrowserAgentPolicy.stepToJobJson(step)
        assertNotNull(job)
        assertEquals("upload_staged", job!!.optString("action"))
        assertEquals("form.pdf", job.optString("file"))
        assertEquals("#upload", job.optString("selector"))
    }

    @Test
    fun requiresUserForStep_uploadFileIsNotGated() {
        // The staging boundary (Downloads/Jarvis) is the consent —
        // the file must already be there. Uploading is not
        // payment/destructive/OTP.
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "upload_file", file = "form.pdf")))
        assertFalse(BrowserAgentPolicy.requiresUserForStep(BrowserAgentPolicy.BrowserAgentStep(action = "compare_tabs", urls = listOf("https://a.com", "https://b.com"), question = "q?")))
    }
}
