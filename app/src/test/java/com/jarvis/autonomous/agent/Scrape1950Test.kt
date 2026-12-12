package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Scrape1950Test {
    private val productHtml = """
        <html><head><title>Phone X - Shop</title>
        <meta property="og:title" content="Phone X 5G">
        <meta name="description" content="Best phone">
        <script type="application/ld+json">{"@type":"Product","name":"Phone X 5G",
        "brand":{"@type":"Brand","name":"Acme"},"sku":"PX1",
        "offers":{"@type":"Offer","priceCurrency":"INR","price":"14999","availability":"https://schema.org/InStock"},
        "aggregateRating":{"ratingValue":"4.3","reviewCount":"120"}}</script></head>
        <body><nav><p>Menu links yahan hain navigation ke liye lambe text ke saath</p></nav>
        <article><h1>Phone X 5G</h1>
        <p>Ye phone bahut accha hai aur iski battery do din chalti hai aaram se bina charge kiye hue.</p>
        <p>Camera bhi shandaar hai, raat me bhi saaf photo aati hai aur video stable rehta hai hamesha.</p>
        <p>Price sirf ₹14,999 hai, purana daam ₹19,999 tha. Call karo 9876543210 ya mail test@example.com</p>
        </article>
        <table><tr><th>Spec</th><th>Value</th></tr><tr><td>RAM</td><td>8GB</td></tr>
        <tr><td>Storage</td><td>128GB</td></tr></table>
        <ul><li>Free delivery</li><li>1 saal warranty</li><li>7 din return</li></ul>
        <a href="/buy">Buy now</a><a href="https://other.example/x">Other</a>
        </body></html>""".trimIndent()

    @Test fun productStructuredPriceTableList() {
        val r = Scrape1950.parse("https://shop.example/phone", productHtml)
        assertEquals("Phone X 5G", r.title)
        assertTrue(r.structured.any { it.contains("Product") && it.contains("14999") })
        assertTrue(r.structured.any { it.contains("4.3") })
        assertTrue(r.prices.any { it.amount == 14999.0 && it.currency == "INR" })
        assertEquals(3, r.tables.first().size)
        assertTrue(r.lists.first().contains("Free delivery"))
        assertTrue(r.links.any { it.url == "https://shop.example/buy" && it.sameHost })
        assertTrue(r.articleText.contains("battery"))
        assertFalse(r.articleText.contains("9876543210"))
        assertFalse(r.articleText.contains("test@example.com"))
    }

    @Test fun robotsLongestMatchAndDelay() {
        val robots = Scrape1950.parseRobots(
            "User-agent: *\nDisallow: /private/\nAllow: /private/public\nCrawl-delay: 3\n")
        assertFalse(Scrape1950.robotsAllows(robots, "https://x.example/private/a"))
        assertTrue(Scrape1950.robotsAllows(robots, "https://x.example/private/public"))
        assertTrue(Scrape1950.robotsAllows(robots, "https://x.example/open"))
        assertEquals(3L, robots.crawlDelaySec)
        val specific = Scrape1950.parseRobots(
            "User-agent: *\nDisallow: /\n\nUser-agent: JarvisBot\nDisallow: /admin\n")
        assertTrue(Scrape1950.robotsAllows(specific, "https://x.example/page"))
        assertFalse(Scrape1950.robotsAllows(specific, "https://x.example/admin"))
    }

    @Test fun ssrfGuard() {
        assertNotNull(Scrape1950.urlBlockReason("http://127.0.0.1/admin"))
        assertNotNull(Scrape1950.urlBlockReason("http://192.168.1.1/"))
        assertNotNull(Scrape1950.urlBlockReason("http://169.254.169.254/latest/meta-data"))
        assertNotNull(Scrape1950.urlBlockReason("https://user:pass@example.com/"))
        assertNotNull(Scrape1950.urlBlockReason("file:///etc/passwd"))
        assertNull(Scrape1950.urlBlockReason("https://example.com/page"))
    }

    @Test fun sitemapAndFeed() {
        val sm = Scrape1950.sitemapUrls(
            "<urlset><url><loc>https://x.example/a</loc></url><url><loc>https://x.example/b</loc></url></urlset>")
        assertEquals(2, sm.size)
        val feed = Scrape1950.feedItems(
            "<rss><channel><item><title>News 1</title><link>https://x.example/1</link>" +
            "<pubDate>Sat, 12 Dec 2026</pubDate><description><![CDATA[Summary <b>one</b>]]></description></item></channel></rss>")
        assertEquals(1, feed.size); assertEquals("News 1", feed[0].title)
        val atom = Scrape1950.feedItems(
            "<feed><entry><title>Post</title><link href=\"https://x.example/p\"/><updated>2026-12-12</updated><summary>Hi</summary></entry></feed>")
        assertEquals("https://x.example/p", atom[0].link)
    }

    @Test fun wallAndMaskAndCompare() {
        assertTrue(Scrape1950.wallOf("<html>Please complete the captcha</html>", 200).contains("captcha"))
        assertTrue(Scrape1950.wallOf("", 429).contains("429"))
        val masked = Scrape1950.maskPersonal("Aadhaar 1234 5678 9012 PAN ABCDE1234F phone 9876543210")
        assertFalse(masked.contains("1234 5678")); assertFalse(masked.contains("ABCDE1234F"))
        val a = Scrape1950.parse("https://a.example/p", productHtml)
        val b = Scrape1950.parse("https://b.example/p",
            productHtml.replace("14999", "12999").replace("14,999", "12,999"))
        val cmp = Scrape1950.formatCompare(listOf(a, b))
        assertTrue(cmp.indexOf("12,999") < cmp.indexOf("14,999"))
        assertTrue(cmp.contains("Sabse sasta"))
    }

    @Test fun commandParsing() {
        assertTrue(Scrape1950.isScrapeCommand("scrape karo https://example.com/page"))
        assertFalse(Scrape1950.isScrapeCommand("https://example.com kholo"))
        assertEquals(Scrape1950.Kind.PRICE_COMPARE,
            Scrape1950.kindOf("price compare karo", 2))
        assertEquals(2, Scrape1950.urlsIn("ye https://a.example/1 aur https://b.example/2.").size)
    }

    @Test fun microdataAndCsvJson() {
        val html = """<div itemscope itemtype="https://schema.org/Product">
            <span itemprop="name">Widget</span><span itemprop="price" content="499">₹499</span></div>"""
        assertTrue(Scrape1950.microdata(html).any { it.contains("Widget") })
        assertEquals("a,\"b,c\"", Scrape1950.toCsv(listOf(listOf("a", "b,c"))))
        assertTrue(Scrape1950.toJson(Scrape1950.parse("https://x.example/", productHtml))
            .contains("\"title\""))
    }
}
