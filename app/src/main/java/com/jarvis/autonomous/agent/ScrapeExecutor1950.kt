package com.jarvis.autonomous.agent

import android.content.Context
import com.jarvis.autonomous.data.PdfTextExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * 1.95.0-PRO (vc160) — scraping fetch edge over [Scrape1950].
 * Phone par hi chalta hai, server nahi. Har fetch se pehle:
 * SSRF guard -> robots.txt (cache) -> per-host rate limit.
 * Redirects manually follow hote hain taaki har hop par guard
 * dobara lage. 403/429/captcha/login wall = park, bypass kabhi
 * nahi (SL-4). JS-shell page mile to browser (WebView DOM) path
 * ka honest note — DOM_JS wahi parser use karta hai.
 */
class ScrapeExecutor1950(
    private val context: Context,
    private val postChat: (String) -> Unit
) {
    data class Outcome(val ok: Boolean, val detail: String)

    companion object {
        private val robotsCache = mutableMapOf<String, Scrape1950.Robots>()
        private val lastFetchByHost = mutableMapOf<String, Long>()
    }

    suspend fun run(rawText: String): Outcome {
        val urls = Scrape1950.urlsIn(rawText)
        if (urls.isEmpty()) {
            postChat("Kaunsi website/page scrape karu? Link bhejo — jaise: \"scrape karo https://example.com/page\" ya price compare ke liye 2-3 product links bhejo.")
            return Outcome(false, "SCRAPE -> no URL, asked")
        }
        val kind = Scrape1950.kindOf(rawText, urls.size)
        return try {
            when (kind) {
                Scrape1950.Kind.PRICE_COMPARE -> {
                    val results = urls.take(6).mapNotNull { fetchParse(it).first }
                    if (results.isEmpty()) {
                        postChat("Koi page padh nahi paya — links check karo, ya page login/captcha wala hai to browser me kholkar batao.")
                        Outcome(false, "SCRAPE(compare) -> 0 pages")
                    } else {
                        postChat(Scrape1950.formatCompare(results))
                        Outcome(true, "SCRAPE(compare) -> ${results.size} pages")
                    }
                }
                Scrape1950.Kind.CRAWL -> crawl(urls.first())
                Scrape1950.Kind.SITEMAP -> {
                    val base = originOf(urls.first())
                    val target = if (urls.first().contains("sitemap")) urls.first()
                        else "$base/sitemap.xml"
                    val (result, note) = fetchParse(target)
                    if (result == null) { postChat(note); Outcome(false, "SCRAPE(sitemap) -> fail") }
                    else {
                        // Sitemap index: child sitemaps ek level aur.
                        val child = result.sitemapUrls.filter { it.contains("sitemap") }.take(3)
                        var all = result.sitemapUrls
                        for (c in child) fetchParse(c).first?.let { all = all + it.sitemapUrls }
                        val merged = result.copy(sitemapUrls = all.distinct())
                        postChat(Scrape1950.format(merged, Scrape1950.Kind.SITEMAP))
                        Outcome(true, "SCRAPE(sitemap) -> ${merged.sitemapUrls.size} urls")
                    }
                }
                else -> {
                    val (result, note) = fetchParse(urls.first())
                    if (result == null) { postChat(note); Outcome(false, "SCRAPE -> fail") }
                    else {
                        var out = Scrape1950.format(result, kind)
                        if (result.articleText.length < 200 && result.structured.isEmpty() &&
                            result.wall.isBlank())
                            out += "\n\n(Page JS se banta lagta hai — static data kam mila. Bolo \"browser me kholkar padho\" to rendered page padhunga.)"
                        postChat(out)
                        Outcome(true, "SCRAPE($kind) -> ${result.title.take(40)}")
                    }
                }
            }
        } catch (e: Exception) {
            postChat("Scrape nahi ho paya: ${e.message ?: e.javaClass.simpleName}. Link dobara check karke bhejo.")
            Outcome(false, "SCRAPE -> ${e.javaClass.simpleName}")
        }
    }

    private suspend fun crawl(start: String): Outcome {
        val host = runCatching { URI(start).host }.getOrNull() ?: ""
        val seen = linkedSetOf(start)
        val queue = ArrayDeque<Pair<String, Int>>().apply { add(start to 0) }
        val pages = mutableListOf<Scrape1950.Result>()
        while (queue.isNotEmpty() && pages.size < Scrape1950.MAX_PAGES) {
            val (url, depth) = queue.removeFirst()
            val (result, _) = fetchParse(url)
            if (result == null) continue
            pages += result
            if (depth < Scrape1950.MAX_DEPTH) {
                for (link in result.links) {
                    if (link.sameHost && seen.add(link.url) &&
                        !link.url.contains(Regex("""\.(jpg|png|gif|css|js|zip|mp4)(\?|$)""", RegexOption.IGNORE_CASE)))
                        queue.add(link.url to depth + 1)
                    if (seen.size > 60) break
                }
            }
        }
        if (pages.isEmpty()) {
            postChat("Crawl nahi ho paya — site robots.txt se rok rahi ho sakti hai ya page login wala hai.")
            return Outcome(false, "SCRAPE(crawl) -> 0 pages")
        }
        val sb = StringBuilder("Crawl result — $host ke ${pages.size} page padhe (limit ${Scrape1950.MAX_PAGES}, robots respect karke):")
        pages.forEachIndexed { i, p ->
            sb.append("\n\n${i + 1}. ${p.title.ifBlank { p.url }.take(90)}\n   ${p.url}")
            if (p.description.isNotBlank()) sb.append("\n   ${p.description.take(200)}")
            else if (p.articleText.isNotBlank())
                sb.append("\n   ${p.articleText.replace("\n", " ").take(200)}")
        }
        postChat(sb.toString())
        return Outcome(true, "SCRAPE(crawl) -> ${pages.size} pages")
    }

    private fun originOf(url: String): String {
        val u = URI(url); return "${u.scheme}://${u.host}" +
            if (u.port > 0) ":${u.port}" else ""
    }

    /** Returns parsed result or null + honest Hinglish note. */
    private suspend fun fetchParse(url: String): Pair<Scrape1950.Result?, String> {
        Scrape1950.urlBlockReason(url)?.let { return null to it }
        val robots = robotsFor(url)
        if (!Scrape1950.robotsAllows(robots, url))
            return null to "Site ke robots.txt ne is page ko scrape karne se mana kiya hai — main uska respect karta hoon. Page browser me kholkar tum padh sakte ho, ya koi aur link bhejo."
        rateLimit(url, robots.crawlDelaySec)
        val fetched = fetch(url) ?: return null to "Page nahi khula (network/site error). Thodi der baad dobara try karo."
        val (finalUrl, status, contentType, bytes) = fetched
        if (status == 429) return null to "Site ne rate-limit laga diya (429) — ruk gaya hoon, thodi der baad try karna. Bypass nahi karunga."
        val isPdf = contentType.contains("pdf", true) || finalUrl.lowercase().endsWith(".pdf")
        if (isPdf) {
            val pdf = withContext(Dispatchers.IO) { PdfTextExtractor(context).extract(bytes) }
            if (pdf.text.isBlank())
                return null to "PDF khula lekin text nahi mila (scan/image PDF ho sakta hai)${pdf.error?.let { " — $it" } ?: ""}."
            val r = Scrape1950.Result(finalUrl, "PDF document", "", "", "",
                Scrape1950.maskPersonal(pdf.text), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(),
                Scrape1950.prices(pdf.text), emptyList(), emptyList(), "")
            return r to ""
        }
        val body = bytes.toString(Charsets.UTF_8)
        if (contentType.contains("csv", true) || finalUrl.lowercase().endsWith(".csv")) {
            val rows = body.lines().filter { it.isNotBlank() }.take(200)
                .map { it.split(",").map { c -> Scrape1950.maskPersonal(c.trim().trim('"')) } }
            val r = Scrape1950.Result(finalUrl, "CSV data", "", "", "", "",
                emptyList(), emptyList(), listOf(rows), emptyList(), emptyList(),
                emptyList(), emptyList(), emptyList(), "")
            return r to ""
        }
        val result = Scrape1950.parse(finalUrl, body, status)
        return result to ""
    }

    private suspend fun robotsFor(url: String): Scrape1950.Robots {
        val origin = originOf(url)
        robotsCache[origin]?.let { return it }
        val robots = try {
            val f = fetchRaw("$origin/robots.txt", 200_000)
            if (f != null && f.status in 200..299)
                Scrape1950.parseRobots(f.bytes.toString(Charsets.UTF_8))
            else Scrape1950.Robots(emptyList(), emptyList(), 0)
        } catch (e: Exception) { Scrape1950.Robots(emptyList(), emptyList(), 0) }
        robotsCache[origin] = robots
        return robots
    }

    private suspend fun rateLimit(url: String, crawlDelaySec: Long) {
        val host = runCatching { URI(url).host }.getOrNull() ?: return
        val minGap = maxOf(Scrape1950.MIN_HOST_INTERVAL_MS, crawlDelaySec * 1000)
        val last = lastFetchByHost[host] ?: 0L
        // Human-like pacing (captcha minimisation, SL-4): min gap
        // + jitter, machine-speed bursts kabhi nahi. Persistent
        // WebView session/cookies + phone IP browser path me rehte
        // hain — scrape fetch unhe bypass/reset nahi karta.
        val jitter = (300..900).random().toLong()
        val wait = last + minGap + jitter - System.currentTimeMillis()
        if (wait > 0) delay(minOf(wait, 10_000))
        lastFetchByHost[host] = System.currentTimeMillis()
    }

    private data class Fetched(val url: String, val status: Int,
        val contentType: String, val bytes: ByteArray)

    private suspend fun fetch(url: String): Fetched? = fetchRaw(url, Scrape1950.MAX_BYTES)

    /** Manual redirects (max 5), har hop par SSRF guard. */
    private suspend fun fetchRaw(start: String, maxBytes: Int): Fetched? =
        withContext(Dispatchers.IO) {
            var current = start
            repeat(6) {
                if (Scrape1950.urlBlockReason(current) != null) return@withContext null
                var conn: HttpURLConnection? = null
                try {
                    conn = URL(current).openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 15_000; conn.readTimeout = 20_000
                    conn.setRequestProperty("User-Agent", Scrape1950.USER_AGENT)
                    conn.setRequestProperty("Accept",
                        "text/html,application/xhtml+xml,application/xml,text/plain,text/csv,application/pdf;q=0.8,*/*;q=0.5")
                    val status = conn.responseCode
                    if (status in 301..308) {
                        val loc = conn.getHeaderField("Location") ?: return@withContext null
                        current = Scrape1950.resolve(current, loc)
                        return@repeat
                    }
                    val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                    val bytes = stream?.use { input ->
                        val buf = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192); var total = 0
                        while (total < maxBytes) {
                            val n = input.read(chunk, 0, minOf(chunk.size, maxBytes - total))
                            if (n < 0) break
                            buf.write(chunk, 0, n); total += n
                        }
                        buf.toByteArray()
                    } ?: ByteArray(0)
                    return@withContext Fetched(current, status,
                        conn.contentType ?: "", bytes)
                } catch (e: Exception) {
                    return@withContext null
                } finally { conn?.disconnect() }
            }
            null
        }
}
