package com.jarvis.autonomous.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (b): task → skill tests.
 */
class BrowserFlowSkillPolicyTest {

    private fun rec(action: String, json: String) =
        BrowserFlowSkillPolicy.FlowStepRecord(action, json)

    private fun goto(url: String = "https://example.com/login") =
        rec("goto", JSONObject().apply { put("action", "goto"); put("url", url) }.toString())

    private fun clickLink(text: String = "Sign in") =
        rec("click_link", JSONObject().apply { put("action", "click_link"); put("text", text) }.toString())

    private fun fillForm(match: String = "email", value: String = "a@b.c", submit: Boolean = false) =
        rec("fill_form", JSONObject().apply {
            put("action", "fill_form")
            put("fields", org.json.JSONArray().apply {
                put(JSONObject().apply { put("match", match); put("value", value) })
            })
            put("submit", submit)
        }.toString())

    private fun typeStep(selector: String = "#q", text: String = "hello") =
        rec("type", JSONObject().apply {
            put("action", "type"); put("selector", selector); put("text", text)
        }.toString())

    // ---- eligibility ----------------------------------------------

    @Test
    fun `eligible flow needs done plus 2 replayable steps`() {
        assertTrue(
            BrowserFlowSkillPolicy.isEligible(
                done = true, steps = listOf(goto(), clickLink()),
                hadGatedStep = false, hadCaptcha = false
            )
        )
    }

    @Test
    fun `not eligible when not done`() {
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = false, steps = listOf(goto(), clickLink()),
                hadGatedStep = false, hadCaptcha = false
            )
        )
    }

    @Test
    fun `not eligible with fewer than 2 steps`() {
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = true, steps = listOf(goto()),
                hadGatedStep = false, hadCaptcha = false
            )
        )
    }

    @Test
    fun `not eligible after a gated step or a captcha`() {
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = true, steps = listOf(goto(), clickLink()),
                hadGatedStep = true, hadCaptcha = false
            )
        )
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = true, steps = listOf(goto(), clickLink()),
                hadGatedStep = false, hadCaptcha = true
            )
        )
    }

    @Test
    fun `not eligible with a vision-coordinate or js step`() {
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = true,
                steps = listOf(goto(), rec("tap_xy", """{"action":"tap_xy","x":100,"y":100}""")),
                hadGatedStep = false, hadCaptcha = false
            )
        )
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = true,
                steps = listOf(goto(), rec("js", """{"action":"js","code":"1+1"}""")),
                hadGatedStep = false, hadCaptcha = false
            )
        )
        assertFalse(
            BrowserFlowSkillPolicy.isEligible(
                done = true,
                steps = listOf(goto(), rec("upload", """{"action":"upload","selector":"#f"}""")),
                hadGatedStep = false, hadCaptcha = false
            )
        )
    }

    // ---- parameterisation (no user data in the skill) --------------

    @Test
    fun `fill_form values become params never raw values`() {
        val skill = BrowserFlowSkillPolicy.toSkill(
            goal = "login karo", site = "example.com",
            startUrl = "https://example.com/login", doneResult = "login ho gaya",
            steps = listOf(goto(), fillForm("email", "secret-mail@example.com"), fillForm("password", "hunter2", submit = true))
        )
        assertNotNull(skill)
        assertFalse(skill!!.stepsJson.contains("secret-mail@example.com"))
        assertFalse(skill.stepsJson.contains("hunter2"))
        assertTrue(skill.stepsJson.contains("{{param:email}}"))
        assertTrue(skill.stepsJson.contains("{{param:password}}"))
        assertEquals(listOf("email", "password"), skill.params)
        assertTrue(skill.instructions.contains("{{param:email}}"))
    }

    @Test
    fun `type text becomes a param`() {
        val skill = BrowserFlowSkillPolicy.toSkill(
            goal = "search karo", site = "example.com",
            startUrl = "https://example.com/", doneResult = "mil gaya",
            steps = listOf(goto("https://example.com/"), typeStep("#q", "my secret query"))
        )
        assertNotNull(skill)
        assertFalse(skill!!.stepsJson.contains("my secret query"))
        assertTrue(skill.stepsJson.contains("{{param:q}}"))
    }

    @Test
    fun `manifest runs BROWSER_AGENT not a literal replay`() {
        val skill = BrowserFlowSkillPolicy.toSkill(
            goal = "login karo", site = "example.com",
            startUrl = "https://example.com/login", doneResult = "login ho gaya",
            steps = listOf(goto(), clickLink())
        )
        assertNotNull(skill)
        assertEquals(listOf("BROWSER_AGENT"), skill!!.manifestSteps)
        assertTrue(skill.skillId.startsWith("browser-flow-example-com-"))
        assertTrue(skill.instructions.contains("Site: example.com"))
        assertTrue(skill.instructions.contains("Kholo https://example.com/login"))
    }

    @Test
    fun `toSkill returns null when too few steps survive`() {
        val skill = BrowserFlowSkillPolicy.toSkill(
            goal = "x", site = "example.com", startUrl = "https://example.com/",
            doneResult = "ok",
            steps = listOf(goto(), rec("js", """{"action":"js","code":"1"}"""))
        )
        assertNull(skill)
    }

    // ---- candidate + classification --------------------------------

    @Test
    fun `flow candidate classifies APPROVAL never AUTO`() {
        val skill = BrowserFlowSkillPolicy.toSkill(
            goal = "login karo", site = "example.com",
            startUrl = "https://example.com/login", doneResult = "login ho gaya",
            steps = listOf(goto(), clickLink())
        )!!
        val verdict = BrowserFlowSkillPolicy.expectedClassification(skill, "https://example.com/login")
        assertEquals("APPROVAL", verdict)
        val candidate = BrowserFlowSkillPolicy.candidateFor(skill, "https://example.com/login")
        assertEquals("CC0-1.0", candidate.licence)
        assertEquals("\$0", candidate.costUsd)
        assertEquals("BROWSER_AGENT", candidate.suggestedSteps[0].action)
    }

    @Test
    fun `slugify caps and sanitises`() {
        assertEquals("login-karo", BrowserFlowSkillPolicy.slugify("Login Karo!", 32))
        assertEquals("x", BrowserFlowSkillPolicy.slugify("!!!", 32))
        assertEquals(24, BrowserFlowSkillPolicy.slugify("a".repeat(100), 24).length)
    }

    // ---- stored flow skills round-trip ------------------------------

    @Test
    fun `stored flow skills round-trip`() {
        val skill = BrowserFlowSkillPolicy.toSkill(
            goal = "login karo", site = "example.com",
            startUrl = "https://example.com/login", doneResult = "login ho gaya",
            steps = listOf(goto(), clickLink())
        )!!
        val stored = listOf(BrowserFlowSkillPolicy.StoredFlowSkill(skill, "proposal-abc", 12345L))
        val json = BrowserFlowSkillPolicy.storedFlowSkillsToJson(stored)
        val back = BrowserFlowSkillPolicy.storedFlowSkillsFromJson(json)
        assertEquals(1, back.size)
        assertEquals(skill.skillId, back[0].skill.skillId)
        assertEquals("proposal-abc", back[0].proposalId)
        assertEquals(12345L, back[0].filedAtMs)
        assertTrue(BrowserFlowSkillPolicy.storedFlowSkillsFromJson("{bad").isEmpty())
        assertEquals("", BrowserFlowSkillPolicy.storedFlowSkillsToJson(emptyList()))
    }
}
