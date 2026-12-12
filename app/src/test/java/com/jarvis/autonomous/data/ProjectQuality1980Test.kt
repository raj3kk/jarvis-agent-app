package com.jarvis.autonomous.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectQuality1980Test {
    private fun goodFiles(): Map<String, String> {
        val body = (1..8).joinToString("") {
            "<section class=\"card\"><h2>Section $it</h2><p>Real content line $it — dukaan ki jaankari, daam aur samay ke saath pura varnan yahan hai.</p></section>"
        }
        val html = """<!DOCTYPE html><html lang="hi"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sharma Kirana Store</title><meta name="description" content="Sharma Kirana — roz ka saaman sahi daam par">
<link rel="stylesheet" href="style.css"></head><body>
<nav class="nav"><a href="#about">About</a><a href="#contact">Sampark</a></nav>
<header class="hero"><h1>Sharma Kirana Store</h1><p>Ghar baithe order karo.</p>
<button id="orderBtn" type="button">Order karo</button></header>
<main id="about">$body
<section id="contact"><h2>Sampark</h2><form><label>Naam <input id="nameIn" placeholder="Aapka naam"></label>
<button type="submit">Bhejo</button></form></section></main>
<footer>Sharma Kirana, samay subah 8 se raat 10</footer>
<script src="script.js"></script></body></html>"""
        val css = ":root{--ink:#222;--pad:16px}body{margin:0;font-family:sans-serif;color:var(--ink)}" +
            ".nav{display:flex;gap:12px;padding:var(--pad)}.hero{padding:32px var(--pad)}" +
            ".card{padding:var(--pad);margin:12px;border:1px solid #ddd;border-radius:12px}" +
            "@media (max-width:600px){.hero{padding:20px 12px}}"
        val js = "document.getElementById('orderBtn').addEventListener('click',function(){" +
            "document.getElementById('contact').scrollIntoView({behavior:'smooth'});});"
        return mapOf("index.html" to html, "style.css" to css, "script.js" to js)
    }

    @Test fun completeProjectPassesWithPreviewProof() {
        val r = ProjectQuality1980.check(goodFiles())
        assertTrue("issues: ${r.issues}", r.ok)
        assertTrue(r.score >= 92)
        assertTrue(r.previewOk)
    }

    @Test fun brokenProjectFailsWithNamedIssues() {
        val files = goodFiles().toMutableMap()
        files["index.html"] = files["index.html"]!!
            .replace("</main>", "<div id=\"orderBtn\"><a href=\"#\">dead</a><input>")
            .replace("charset", "xharset")
        files["script.js"] = "function x(){ if(true){ console.log('aadha'); }"
        val r = ProjectQuality1980.check(files)
        assertFalse(r.ok)
        assertTrue(r.issues.any { it.contains("duplicate id") })
        assertTrue(r.issues.any { it.contains("band nahi") })
        assertTrue(r.issues.any { it.contains("dead") || it.contains("'#'") })
        assertTrue(r.score < 100)
    }

    @Test fun missingAndEmptyFilesFail() {
        assertFalse(ProjectQuality1980.check(emptyMap()).ok)
        val files = goodFiles().toMutableMap()
        files["script.js"] = ""
        val r = ProjectQuality1980.check(files)
        assertFalse(r.ok)
        assertTrue(r.issues.any { it.contains("script.js") })
    }

    @Test fun balancedSmoke() {
        assertTrue(ProjectQuality1980.balanced("a({x:'}'});"))
        assertFalse(ProjectQuality1980.balanced("a({x:1};"))
        assertFalse(ProjectQuality1980.balanced("a('khula);"))
    }
}
