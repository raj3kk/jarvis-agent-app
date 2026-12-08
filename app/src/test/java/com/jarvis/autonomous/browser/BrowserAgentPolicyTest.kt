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
        assertNull(BrowserAgentPolicy.parseStep("""{"action":"fill_form","fields":[{"match":"email"}]}"""))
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
}
