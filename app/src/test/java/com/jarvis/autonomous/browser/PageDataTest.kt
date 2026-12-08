package com.jarvis.autonomous.browser

import com.jarvis.autonomous.agent.TalkerReplyPolicy
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.5 — PageData pure JVM tests.
 *
 * Covers the testable surface: lenient parse, round-trip,
 * caps, form-value exclusion, summary line, the F2 speaker
 * guard on the produced JSON, and the extraction script shape.
 * The Android paths (WebView eval, the Data dialog rendering,
 * the tab-strip wiring) are proven by PR CI + phone checks —
 * the harness has no working WebView (android.jar stubs throw).
 */
class PageDataTest {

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

    // -- parse + round-trip ------------------------------------------

    @Test
    fun fixtureRoundTrip() {
        val data = PageData.fromJson(fixtureJson)
        assertTrue(data != null)
        val d = data!!
        assertEquals("https://example.com/guide", d.url)
        assertEquals("Example Guide", d.title)
        assertEquals(1765152000000L, d.collectedAtMs)
        assertEquals(2, d.meta.size)
        assertEquals("A guide", d.meta["description"])
        assertEquals(2, d.headings.size)
        assertEquals(PageHeading(1, "Welcome"), d.headings[0])
        assertEquals(2, d.links.size)
        assertEquals(PageLink("Docs", "https://example.com/docs"), d.links[1])
        assertEquals(1, d.images.size)
        assertEquals(PageImage("Logo", "https://example.com/logo.png"), d.images[0])
        assertEquals(1, d.forms.size)
        assertEquals(2, d.forms[0].fields.size)
        assertEquals(1, d.tables.size)
        assertEquals(listOf("Plan", "Price"), d.tables[0].headers)
        assertEquals(listOf(listOf("Free", "0"), listOf("Pro", "999")), d.tables[0].rows)
        assertTrue(d.text.startsWith("Welcome to the example guide"))
        assertEquals(1, JSONArray(d.searchResultsJson).length())

        // Round-trip: toJson -> fromJson preserves every field.
        val again = PageData.fromJson(d.toJson())
        assertTrue(again != null)
        assertEquals(d, again)
    }

    @Test
    fun emptyObjectYieldsEmptySections() {
        val d = PageData.fromJson("{}")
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
    fun malformedReturnsNullNeverThrows() {
        assertNull(PageData.fromJson(null))
        assertNull(PageData.fromJson(""))
        assertNull(PageData.fromJson("   "))
        assertNull(PageData.fromJson("not json"))
        assertNull(PageData.fromJson("{broken"))
        assertNull(PageData.fromJson("[]"))
        assertNull(PageData.fromJson("123"))
    }

    // -- caps ----------------------------------------------------------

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
        val d = PageData.fromJson(sb.toString())
        assertTrue(d != null)
        val v = d!!
        assertEquals(PageDataPolicy.MAX_META, v.meta.size)
        assertEquals(PageDataPolicy.MAX_LINKS, v.links.size)
        assertEquals(PageDataPolicy.MAX_TEXT_CHARS, v.text.length)
    }

    // -- privacy: form values never collected -------------------------

    @Test
    fun formValuesNeverIncluded() {
        val d = PageData.fromJson(fixtureJson)!!
        // The fixture's password field carries value=secret123.
        // The model has no value field at all, and serialisation
        // must not smuggle it back out.
        assertFalse(d.toJson().contains("secret123"))
        assertFalse(d.toJson(pretty = true).contains("secret123"))
        assertFalse(d.toJson().contains("\"value\""))
        assertEquals("password", d.forms[0].fields[1].type)
        assertEquals("password", d.forms[0].fields[1].name)
    }

    // -- summary line --------------------------------------------------

    @Test
    fun summaryLineBoundedAndInformative() {
        val d = PageData.fromJson(fixtureJson)!!
        val line = d.summaryLine()
        assertTrue(line.length <= PageDataPolicy.MAX_SUMMARY_CHARS)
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
        val d = PageData.fromJson("{}")!!
        assertFalse(d.summaryLine().contains("searchResults"))
        assertTrue(d.summaryLine().startsWith("PageData: "))
    }

    // -- leak guard: this JSON must never be speakable -----------------

    @Test
    fun prettyJsonWouldBeCaughtBySpeakerGuard() {
        // F2 (1.34.1): the speaker filter blocks anything that
        // looks like JSON syntax. The Page Data JSON is shown only;
        // if it ever reached the speaker path, the guard must
        // catch it — this test pins that the guard still sees it.
        val d = PageData.fromJson(fixtureJson)!!
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax(d.toJson(pretty = true)))
        assertTrue(TalkerReplyPolicy.looksLikeJsonSyntax(d.toJson()))
        assertTrue(TalkerReplyPolicy.isInternalLine(d.toJson()))
    }

    // -- extraction script shape ---------------------------------------

    @Test
    fun extractionScriptShape() {
        val js = PageDataJs.PAGE_DATA_JS
        assertTrue(js.contains("JSON.stringify"))
        assertTrue(js.contains("querySelectorAll('meta[name],meta[property]')"))
        assertTrue(js.contains("querySelectorAll('h1,h2,h3')"))
        assertTrue(js.contains("querySelectorAll('a[href]')"))
        assertTrue(js.contains("querySelectorAll('img[src]')"))
        assertTrue(js.contains("querySelectorAll('form')"))
        assertTrue(js.contains("querySelectorAll('table')"))
        assertTrue(js.contains("location.href"))
        // No value reads anywhere: form fields are name/type/
        // placeholder/required only. ".value" must not appear.
        assertFalse(js.contains(".value"))
        assertFalse(js.contains("input.value"))
    }
}
