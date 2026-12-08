package com.jarvis.autonomous.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.8-PRO (vc 90) — BrowserPageInventory unit tests (pure JVM).
 */
class BrowserPageInventoryTest {

    private fun sampleInventory(): PageInventory = PageInventory(
        url = "https://example.com/page",
        title = "Example",
        links = listOf(
            InventoryLink(0, "Login", "https://example.com/login"),
            InventoryLink(1, "Sign up free", "https://example.com/signup"),
            InventoryLink(2, "Pricing plans", "https://example.com/pricing"),
            InventoryLink(3, "Contact us", "https://example.com/contact")
        ),
        forms = listOf(
            InventoryForm(
                index = 0,
                action = "/login",
                fields = listOf(
                    InventoryField("Email address", "email", "email", "you@example.com", "email"),
                    InventoryField("Password", "password", "password", "", "pwd")
                ),
                submitText = "Log in"
            )
        ),
        buttons = listOf(InventoryButton(0, "Log in"), InventoryButton(1, "Cancel")),
        headings = listOf("Welcome", "Features")
    )

    @Test
    fun pickLink_exactMatchWins() {
        val inv = sampleInventory()
        assertEquals("https://example.com/login", BrowserPageInventory.pickLink(inv, "Login")?.href)
    }

    @Test
    fun pickLink_containsMatch() {
        val inv = sampleInventory()
        assertEquals("https://example.com/pricing", BrowserPageInventory.pickLink(inv, "Pricing")?.href)
    }

    @Test
    fun pickLink_wordOverlap() {
        val inv = sampleInventory()
        assertEquals("https://example.com/signup", BrowserPageInventory.pickLink(inv, "sign up")?.href)
    }

    @Test
    fun pickLink_noMatchIsNull() {
        val inv = sampleInventory()
        assertNull(BrowserPageInventory.pickLink(inv, "Download the app"))
        assertNull(BrowserPageInventory.pickLink(inv, ""))
    }

    @Test
    fun matchFormFields_byLabelAndName() {
        val form = sampleInventory().forms[0]
        val matched = BrowserPageInventory.matchFormFields(
            form, mapOf("email" to "a@b.c", "password" to "secret")
        )
        assertEquals(2, matched.size)
        assertEquals("email", matched[0].first.name)
        assertEquals("a@b.c", matched[0].second)
        assertEquals("password", matched[1].first.name)
    }

    @Test
    fun matchFormFields_unmatchedValueDropped() {
        val form = sampleInventory().forms[0]
        val matched = BrowserPageInventory.matchFormFields(
            form, mapOf("email" to "a@b.c", "phone" to "12345")
        )
        assertEquals(1, matched.size)
        assertEquals("email", matched[0].first.name)
    }

    @Test
    fun matchFormFields_eachFieldAtMostOnce() {
        val form = sampleInventory().forms[0]
        val matched = BrowserPageInventory.matchFormFields(
            form, mapOf("email" to "a@b.c", "Email address" to "d@e.f")
        )
        // Both keys match the same email field — only the first wins.
        assertEquals(1, matched.size)
        assertEquals("a@b.c", matched[0].second)
    }

    @Test
    fun parse_inventoryJsonRoundTrip() {
        val inv = sampleInventory()
        val parsed = BrowserPageInventory.parse(
            BrowserPageInventory.toJson(inv).toString(), inv.url, inv.title
        )
        assertNotNull(parsed)
        assertEquals(4, parsed!!.links.size)
        assertEquals("Login", parsed.links[0].text)
        assertEquals(1, parsed.forms.size)
        assertEquals(2, parsed.forms[0].fields.size)
        assertEquals("Email address", parsed.forms[0].fields[0].label)
        assertEquals(2, parsed.buttons.size)
        assertEquals(listOf("Welcome", "Features"), parsed.headings)
    }

    @Test
    fun parse_malformedJsonIsNull() {
        assertNull(BrowserPageInventory.parse("{not json", "https://x", "X"))
    }

    @Test
    fun toContextText_capsLinksAndShowsForms() {
        val inv = sampleInventory()
        val text = BrowserPageInventory.toContextText(inv)
        assertTrue(text.contains("URL: https://example.com/page"))
        assertTrue(text.contains("[0] Login"))
        assertTrue(text.contains("Form 0:"))
        assertTrue(text.contains("Email address (email)"))
        assertTrue(text.contains("Buttons:"))
    }

    @Test
    fun parse_capsCounts() {
        val manyLinks = (0 until 100).map { InventoryLink(it, "L$it", "https://x/$it") }
        val inv = PageInventory(url = "https://x", title = "", links = manyLinks)
        val parsed = BrowserPageInventory.fromJson(BrowserPageInventory.toJson(inv))
        // toJson writes all links; parse caps at MAX_LINKS.
        assertEquals(BrowserPageInventory.MAX_LINKS, parsed.links.size)
    }

    @Test
    fun inventoryJs_isSingleJsonReturn() {
        // The JS must be one IIFE returning JSON.stringify(...) — the
        // engine evals it once and parses the result.
        val js = BrowserPageInventory.INVENTORY_JS
        assertTrue(js.startsWith("(function(){"))
        assertTrue(js.contains("return JSON.stringify(out);"))
        assertTrue(js.endsWith("})()"))
    }
}
