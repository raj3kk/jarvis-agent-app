package com.jarvis.autonomous.browser

import com.jarvis.autonomous.agent.TalkerReplyPolicy
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.8-PRO (vc 90) + 1.36.11-PRO (vc 93) — BrowserPageInventory
 * unit tests (pure JVM).
 *
 * 1.36.11 merged the 1.36.5 PageDataTest coverage in here: the
 * PageData shape is gone, so its fixture round-trip, caps,
 * form-value exclusion, summary line, F2 speaker guard, and
 * extraction-script shape tests now run against the unified
 * [PageInventory] / [BrowserPageInventory.PAGE_INVENTORY_JS].
 * New in 1.36.11: searchResults round-trip, pre-unification
 * plain-string headings, hidden-field skip, headings with
 * levels in the agent context text.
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
        headings = listOf(PageHeading(1, "Welcome"), PageHeading(2, "Features"))
    )

    // -- 1.36.5 fixture (inspector shape), now unified --------------

    private val fixtureJson = """
{
  "url": "https://example.com/guide",
  "title": "Example Guide",
  "collectedAtMs": 1765152000000,
  "meta": {"description": "A guide", "og:title": "Example Guide"},
  "headings": [
    {"level": 1, "text": "Welcome"},
    {"level": 2, "text": "Getting started"}
  ],
  "links": [
    {"text": "Home", "href": "https://example.com/"},
    {"text": "Docs", "href": "https://example.com/docs"}
  ],
  "images": [
    {"alt": "Logo", "src": "https://example.com/logo.png"}
  ],
  "forms": [
    {"action": "https://example.com/login", "method": "post", "fields": [
      {"name": "email", "type": "email", "placeholder": "you@example.com", "required": true},
      {"name": "password", "type": "password", "placeholder": "", "required": true, "value": "secret123"}
    ]}
  ],
  "tables": [
    {"headers": ["Plan", "Price"], "rows": [["Free", "0"], ["Pro", "999"]]}
  ],
  "text": "Welcome to the example guide. Getting started is easy.",
  "searchResults": [
    {"title": "Example Guide", "url": "https://example.com/guide", "snippet": "A guide"}
  ]
}
""".trimIndent()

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
    fun matchFormFields_hiddenFieldNeverMatched() {
        // 1.36.11: hidden inputs (CSRF tokens / session fields)
        // are never user-fillable — even a key that matches the
        // hidden field's name must not produce a fill.
        val form = InventoryForm(
            index = 0,
            action = "/login",
            fields = listOf(
                InventoryField("Email", "email", "email", "", "email"),
                InventoryField("", "csrf_token", "hidden", "", "csrf", hidden = true)
            ),
            submitText = "Log in"
        )
        val matched = BrowserPageInventory.matchFormFields(
            form, mapOf("email" to "a@b.c", "csrf_token" to "abc123")
        )
        assertEquals(1, matched.size)
        assertEquals("email", matched[0].first.name)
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
        assertEquals(
            listOf(PageHeading(1, "Welcome"), PageHeading(2, "Features")),
            parsed.headings
        )
    }

    @Test
    fun parse_malformedJsonIsNull() {
        assertNull(BrowserPageInventory.parse("{not json", "https://x", "X"))
        assertNull(BrowserPageInventory.parse(null, "https://x", "X"))
        assertNull(BrowserPageInventory.parse("", "https://x", "X"))
        assertNull(BrowserPageInventory.parse("   ", "https://x", "X"))
        assertNull(BrowserPageInventory.parse("not json", "https://x", "X"))
        assertNull(BrowserPageInventory.parse("{broken", "https://x", "X"))
        assertNull(BrowserPageInventory.parse("[]", "https://x", "X"))
        assertNull(BrowserPageInventory.parse("123", "https://x", "X"))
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
    fun toContextText_showsHeadingsWithLevels() {
        // 1.36.11: the agent context text carries the
        // inspector's headings (with levels), capped.
        val inv = sampleInventory()
        val text = BrowserPageInventory.toContextText(inv)
        assertTrue(text.contains("Headings: Welcome | Features"))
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
        val js = BrowserPageInventory.PAGE_INVENTORY_JS
        assertTrue(js.startsWith("(function(){"))
        assertTrue(js.contains("return JSON.stringify({"))
        assertTrue(js.endsWith("})()"))
    }

    // -- merged 1.36.5 coverage (fixture round-trip, caps, privacy) --

    @Test
    fun fixtureRoundTrip() {
        val inv = BrowserPageInventory.parse(fixtureJson, "", "")
        assertTrue(inv != null)
        val d = inv!!
        assertEquals("https://example.com/guide", d.url)
        assertEquals("Example Guide", d.title)
        assertEquals(1765152000000L, d.collectedAtMs)
        assertEquals(2, d.meta.size)
        assertEquals("A guide", d.meta["description"])
        assertEquals(2, d.headings.size)
        assertEquals(PageHeading(1, "Welcome"), d.headings[0])
        assertEquals(2, d.links.size)
        assertEquals(InventoryLink(1, "Docs", "https://example.com/docs"), d.links[1])
        assertEquals(1, d.images.size)
        assertEquals(PageImage("Logo", "https://example.com/logo.png"), d.images[0])
        assertEquals(1, d.forms.size)
        assertEquals(2, d.forms[0].fields.size)
        assertEquals("post", d.forms[0].method)
        assertEquals(1, d.tables.size)
        assertEquals(listOf("Plan", "Price"), d.tables[0].headers)
        assertEquals(listOf(listOf("Free", "0"), listOf("Pro", "999")), d.tables[0].rows)
        assertTrue(d.text.startsWith("Welcome to the example guide"))
        assertEquals(1, JSONArray(d.searchResultsJson).length())

        // Round-trip: toJson -> fromJson preserves every field.
        val again = BrowserPageInventory.fromJson(JSONObject(d.toJson()))
        assertEquals(d, again)
    }

    @Test
    fun emptyObjectYieldsEmptySections() {
        val d = BrowserPageInventory.parse("{}", "", "")
        assertTrue(d != null)
        val v = d!!
        assertEquals("", v.url)
        assertEquals("", v.title)
        assertTrue(v.meta.isEmpty())
        assertTrue(v.headings.isEmpty())
        assertTrue(v.links.isEmpty())
        assertTrue(v.images.isEmpty())
        assertTrue(v.forms.isEmpty())
        assertTrue(v.tables.isEmpty())
        assertEquals("", v.text)
        assertEquals("[]", v.searchResultsJson)
    }

    @Test
    fun capsEnforced() {
        val sb = StringBuilder()
        sb.append("{\"url\":\"https://example.com\",\"title\":\"x\",\"meta\":{")
        for (i in 0 until 40) {
            if (i > 0) sb.append(',')
            sb.append("\"k$i\":\"v$i\"")
        }
        sb.append("},\"links\":[")
        for (i in 0 until 150) {
            if (i > 0) sb.append(',')
            sb.append("{\"text\":\"L$i\",\"href\":\"https://example.com/$i\"}")
        }
        sb.append("],\"text\":\"")
        repeat(9000) { sb.append('a') }
        sb.append("\"}")
        val d = BrowserPageInventory.parse(sb.toString(), "", "")
        assertTrue(d != null)
        val v = d!!
        assertEquals(BrowserPageInventory.MAX_META, v.meta.size)
        assertEquals(BrowserPageInventory.MAX_LINKS, v.links.size)
        assertEquals(BrowserPageInventory.MAX_TEXT_CHARS, v.text.length)
    }

    @Test
    fun formValuesNeverIncluded() {
        val d = BrowserPageInventory.parse(fixtureJson, "", "")!!
        // The fixture's password field carries value=secret123.
        // The model has no value field at all, and serialisation
        // must not smuggle it back out.
        assertFalse(d.toJson().contains("secret123"))
        assertFalse(d.toJson(pretty = true).contains("secret123"))
        assertFalse(d.toJson().contains("\"value\""))
        assertEquals("password", d.forms[0].fields[1].type)
        assertEquals("password", d.forms[0].fields[1].name)
    }

    @Test
    fun summaryLineBoundedAndInformative() {
        val d = BrowserPageInventory.parse(fixtureJson, "", "")!!
        val line = d.summaryLine()
        assertTrue(line.length <= BrowserPageInventory.MAX_SUMMARY_CHARS)
        assertTrue(line.contains("https://example.com/guide"))
        assertTrue(line.contains("Example Guide"))
        assertTrue(line.contains("h1=[Welcome]"))
        assertTrue(line.contains("links=2"))
        assertTrue(line.contains("images=1"))
        assertTrue(line.contains("forms=1"))
        assertTrue(line.contains("tables=1"))
        assertTrue(line.contains("searchResults=1 results"))
    }

    @Test
    fun summaryLineWithoutSearchResultsOmitsIt() {
        val d = BrowserPageInventory.parse("{}", "", "")!!
        assertFalse(d.summaryLine().contains("searchResults"))
        assertTrue(d.summaryLine().startsWith("PageData: "))
    }

    @Test
    fun prettyJsonWouldBeCaughtBySpeakerGuard() {
        // F2 (1.34.1): the speaker filter blocks anything that
        // looks like JSON syntax. The Page Data JSON is shown only;
        // if it ever reached the speaker path, the guard must
        // catch it — this test pins that the guard still sees it.
        val d = BrowserPageInventory.parse(fixtureJson, "", "")!!
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax(d.toJson(pretty = true)))
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax(d.toJson()))
        assertTrue(TalkerReplyPolicy.isInternalLine(d.toJson()))
    }

    @Test
    fun extractionScriptShape() {
        val js = BrowserPageInventory.PAGE_INVENTORY_JS
        assertTrue(js.contains("JSON.stringify"))
        assertTrue(js.contains("querySelectorAll('meta[name],meta[property]')"))
        assertTrue(js.contains("querySelectorAll('h1,h2,h3')"))
        assertTrue(js.contains("querySelectorAll('a[href]')"))
        assertTrue(js.contains("querySelectorAll('img[src]')"))
        assertTrue(js.contains("querySelectorAll('form')"))
        assertTrue(js.contains("querySelectorAll('table')"))
        assertTrue(js.contains("location.href"))
        // No value reads anywhere: form fields are name/type/
        // placeholder/required/label/id only. ".value" must not
        // appear — submit-button labels come from
        // getAttribute('value'), never the live property.
        assertFalse(js.contains(".value"))
        assertFalse(js.contains("input.value"))
        assertTrue(js.contains("getAttribute('value')"))
    }

    // -- 1.36.11: unification-specific -------------------------------

    @Test
    fun searchResultsJsonRoundTrip() {
        // 1.36.5 bug: the inspector's Search results section was
        // dead — the JS never emitted searchResults, so the
        // collector stored "[]". The unified parse reads the
        // section when present and round-trips it.
        val d = BrowserPageInventory.parse(fixtureJson, "", "")!!
        assertEquals(1, JSONArray(d.searchResultsJson).length())
        val again = BrowserPageInventory.fromJson(JSONObject(d.toJson()))
        assertEquals(d.searchResultsJson, again.searchResultsJson)
        assertEquals(1, JSONArray(again.searchResultsJson).length())
    }

    @Test
    fun oldJsonPlainStringHeadingsStillParse() {
        // Pre-unification inventory JSON stored headings as
        // plain strings (no level) — they must still parse,
        // defaulting to level 2, or old stored JSON breaks.
        val d = BrowserPageInventory.parse(
            """{"url":"https://x","title":"X","headings":["Alpha","Beta"]}""",
            "", ""
        )!!
        assertEquals(
            listOf(PageHeading(2, "Alpha"), PageHeading(2, "Beta")),
            d.headings
        )
    }

    @Test
    fun headingsWithLevelsRoundTrip() {
        val d = BrowserPageInventory.parse(fixtureJson, "", "")!!
        val again = BrowserPageInventory.fromJson(JSONObject(d.toJson()))
        assertEquals(
            listOf(PageHeading(1, "Welcome"), PageHeading(2, "Getting started")),
            again.headings
        )
    }

    @Test
    fun buttonsRoundTrip() {
        // The inspector gains the agent's buttons — they must
        // survive the same round-trip as every other section.
        val inv = sampleInventory()
        val parsed = BrowserPageInventory.fromJson(
            BrowserPageInventory.toJson(inv)
        )
        assertEquals(
            listOf(InventoryButton(0, "Log in"), InventoryButton(1, "Cancel")),
            parsed.buttons
        )
    }
}
