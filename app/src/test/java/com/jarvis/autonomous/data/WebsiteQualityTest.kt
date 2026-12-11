package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteQualityTest {

    private fun goodSite(): Map<String, String> = mapOf(
        "index.html" to """
            <!DOCTYPE html><html lang="hi"><head><meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="description" content="Sharma Dhaba — taaza khana, sahi daam.">
            <title>Sharma Dhaba</title><link rel="stylesheet" href="style.css"></head>
            <body><nav><a href="index.html">Sharma Dhaba</a><a href="#menu">Menu</a></nav>
            <header><h1>Ghar jaisa khana, har din</h1><p>Subah 8 se raat 10 tak.</p>
            <img src="https://picsum.photos/seed/dhaba/800/600" alt="Dhaba ka khana"></header>
            <main>
            <section id="menu"><h2>Menu</h2><p>Dal tadka 120, Paneer butter masala 220, Tawa roti 10.</p></section>
            <section><h2>About</h2><p>2015 se seva me hain, taaza sabzi roz subah aati hai.</p></section>
            <section><h2>Sampark</h2><p>Call ya WhatsApp par order karein.</p></section>
            </main><footer>Sharma Dhaba</footer>
            <script src="script.js"></script></body></html>
        """.trimIndent() + "<!-- " + "x".repeat(600) + " -->",
        "style.css" to ":root{--brand:#b45309}body{margin:0}.grid{display:grid}@media (max-width:640px){.grid{grid-template-columns:1fr}}",
        "script.js" to "console.log('ok');"
    )

    @Test fun goodSitePassesQualityGate() {
        assertEquals(emptyList<String>(), WebsiteQuality.qualityIssues(goodSite()))
    }

    @Test fun blandPlaceholderSiteFails() {
        val bad = mapOf(
            "index.html" to "<html><head><title>Website</title></head><body><p>Lorem ipsum placeholder text</p><p>Loading...</p></body></html>",
            "style.css" to "body{width:900px}"
        )
        val issues = WebsiteQuality.qualityIssues(bad)
        assertTrue(issues.size >= 6)
        assertTrue(issues.any { it.contains("placeholder") })
        assertTrue(issues.any { it.contains("Loading") })
        assertTrue(issues.any { it.contains("overflow") })
    }

    @Test fun secretInSiteFails() {
        val files = goodSite() + ("script.js" to "var api_key = 'abcdef123456';")
        assertTrue(WebsiteQuality.qualityIssues(files).any { it.contains("credential") })
    }

    @Test fun bundleInlinesCssAndJs() {
        val html = WebsiteQuality.bundleSingleHtml(goodSite())
        assertNotNull(html)
        assertTrue(html!!.contains("<style>"))
        assertTrue(html.contains("--brand"))
        assertTrue(!html.contains("href=\"style.css\""))
        assertTrue(!html.contains("src=\"script.js\""))
    }

    @Test fun clarifyOnlyWhenPurposeMissing() {
        assertNotNull(WebsiteQuality.clarifyQuestion("website banao"))
        assertNull(WebsiteQuality.clarifyQuestion("meri dukaan ki website banao"))
        assertNull(WebsiteQuality.clarifyQuestion("Sharma restaurant ki site banao"))
    }

    @Test fun planAndTypePerIntent() {
        assertEquals(WebsiteQuality.SiteType.RESTAURANT, WebsiteQuality.siteType("restaurant ki website"))
        assertTrue(WebsiteQuality.planText("dukaan ki website", "meri-dukaan").contains("Products"))
    }
}
