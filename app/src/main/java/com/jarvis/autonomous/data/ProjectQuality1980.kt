package com.jarvis.autonomous.data

/**
 * 1.98.0-PRO (vc163) — project builder quality/completeness gate.
 * Pure Kotlin, JVM-tested.
 *
 * Root (Phase0): WebsiteQuality (1.80) judges design/content and
 * validateProject judges references, but nothing proved the build
 * is COMPLETE and the preview will actually work: duplicate ids,
 * unclosed tags, unbalanced JS/CSS, dead buttons/links, unlabelled
 * inputs, missing charset, mixed http content, and a share bundle
 * still pointing at local files all passed as "done". This gate
 * returns a score + issue list; a failing build may not be called
 * done, and the preview proof is checked on the bundled HTML.
 */
object ProjectQuality1980 {

    data class Report(
        val score: Int,
        val issues: List<String>,
        val previewOk: Boolean,
        val filesChecked: Int
    ) {
        val ok: Boolean get() = issues.isEmpty() && previewOk
        fun summaryLine(): String =
            if (ok) "Quality $score/100 — complete hai, preview proof pass."
            else "Quality $score/100 — ${issues.size} kami: " + issues.take(3).joinToString("; ")
    }

    private fun countTag(html: String, tag: String): Pair<Int, Int> {
        val open = Regex("""<$tag(\s|>)""", RegexOption.IGNORE_CASE).findAll(html).count()
        val close = Regex("""</$tag\s*>""", RegexOption.IGNORE_CASE).findAll(html).count()
        return open to close
    }

    /** Balanced {}, () — quote, // aur /* */ comment (apostrophe
     *  samet) aur regex literal ko samajh kar (2.1.0 jhootha
     *  fail fix: JS comment me don't = pehle fail hota tha). */
    fun balanced(code: String): Boolean {
        var braces = 0
        var parens = 0
        var quote: Char? = null
        var i = 0
        var prevSignificant = ' '
        while (i < code.length) {
            val c = code[i]
            val next = if (i + 1 < code.length) code[i + 1] else ' '
            when {
                quote != null -> {
                    if (c == '\\') i++
                    else if (c == quote) { quote = null; prevSignificant = 'x' }
                }
                c == '/' && next == '/' -> {
                    while (i < code.length && code[i] != '\n') i++
                    continue
                }
                c == '/' && next == '*' -> {
                    i += 2
                    while (i + 1 < code.length &&
                        !(code[i] == '*' && code[i + 1] == '/')) i++
                    i++
                }
                // Regex literal: = ( , : ! & | ? ke baad /.../ —
                // division se alag pehchan.
                c == '/' && prevSignificant in "=(:,!&|?{;[" -> {
                    i++
                    var inClass = false
                    while (i < code.length) {
                        val r = code[i]
                        if (r == '\\') i++
                        else if (r == '[') inClass = true
                        else if (r == ']') inClass = false
                        else if (r == '/' && !inClass) break
                        else if (r == '\n') break
                        i++
                    }
                    prevSignificant = 'x'
                }
                c == '"' || c == '\'' || c == '`' -> quote = c
                c == '{' -> { braces++; prevSignificant = c }
                c == '}' -> { braces--; if (braces < 0) return false; prevSignificant = c }
                c == '(' -> { parens++; prevSignificant = c }
                c == ')' -> { parens--; if (parens < 0) return false; prevSignificant = c }
                !c.isWhitespace() -> prevSignificant = c
            }
            i++
        }
        return braces == 0 && parens == 0 && quote == null
    }

    fun check(files: Map<String, String>): Report {
        val issues = mutableListOf<String>()
        val index = files["index.html"]
        if (index.isNullOrBlank()) {
            return Report(0, listOf("index.html nahi hai ya khaali hai"), false, files.size)
        }
        val lower = index.lowercase()
        val singleFile = files.keys.none { it == "style.css" || it == "script.js" }

        // Completeness of the file set.
        if (!singleFile) {
            if (files["style.css"].isNullOrBlank()) issues.add("style.css khaali/nahi hai — design file complete karo")
            if (files["script.js"].isNullOrBlank()) issues.add("script.js khaali/nahi hai — kaam karne wala JS chahiye")
        }
        for ((path, content) in files) {
            if (content.isBlank()) issues.add("$path khaali file hai")
            if (content.length > 400_000) issues.add("$path bahut badi hai (${content.length / 1024}KB) — phone preview slow hoga")
        }

        // Document basics.
        if (!lower.contains("charset")) issues.add("meta charset nahi hai")
        if (!lower.contains("name=\"viewport\"") && !lower.contains("name='viewport'"))
            issues.add("viewport meta nahi hai — phone par layout tootega")
        if (!Regex("""<html[^>]*\blang=""", RegexOption.IGNORE_CASE).containsMatchIn(index))
            issues.add("html lang nahi hai")

        // Structure: tags that must close.
        for (tag in listOf("html", "body", "main", "section", "div", "form", "button")) {
            val (open, close) = countTag(index, tag)
            if (open != close) issues.add("<$tag> band nahi hua ($open khule, $close band) — page aadha render hoga")
        }

        // Duplicate ids break JS wiring silently.
        val ids = Regex("""\bid\s*=\s*["']([^"']+)["']""").findAll(index)
            .map { it.groupValues[1] }.toList()
        val dupes = ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        if (dupes.isNotEmpty()) issues.add("duplicate id hai (${dupes.take(3).joinToString(", ")}) — button/form galat jagah jud sakta hai")

        // Dead controls: button/link that does nothing.
        val buttons = Regex("""<button[^>]*>""", RegexOption.IGNORE_CASE).findAll(index).map { it.value }.toList()
        val jsAll = files.filterKeys { it.endsWith(".js") }.values.joinToString("\n") +
            Regex("""<script(?![^>]*\bsrc=)[^>]*>(.*?)</script>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .findAll(index).joinToString("\n") { it.groupValues[1] }
        for (b in buttons) {
            val id = Regex("""\bid\s*=\s*["']([^"']+)["']""").find(b)?.groupValues?.get(1)
            val wired = b.lowercase().contains("onclick") ||
                (id != null && jsAll.contains(id)) ||
                b.lowercase().contains("type=\"submit\"") || b.lowercase().contains("type='submit'")
            if (!wired) issues.add("ek button kisi kaam se juda nahi hai (id/onclick/submit nahi) — dabane par kuch nahi hoga")
        }
        val deadLinks = Regex("""<a[^>]*href\s*=\s*["']#["']""", RegexOption.IGNORE_CASE)
            .findAll(index).count()
        if (deadLinks > 0) issues.add("$deadLinks link khaali '#' par jaate hain — asli section/page se jodo")

        // Inputs need a label or placeholder (form aadha na lage).
        val inputs = Regex("""<input[^>]*>""", RegexOption.IGNORE_CASE).findAll(index).map { it.value }.toList()
        for (inp in inputs) {
            val l = inp.lowercase()
            if ("type=\"hidden\"" in l || "type='hidden'" in l) continue
            if (!l.contains("placeholder") && !l.contains("aria-label") && !l.contains("id="))
                issues.add("ek input par label/placeholder nahi hai — user ko samajh nahi aayega kya bharna hai")
        }

        // Mixed content + balance.
        if (Regex("""(?:src|href)\s*=\s*["']http://""", RegexOption.IGNORE_CASE).containsMatchIn(index))
            issues.add("http:// wala bahari link hai — https use karo, warna browser rok sakta hai")
        for ((path, content) in files) {
            if ((path.endsWith(".js") || path.endsWith(".css")) && content.isNotBlank() && !balanced(content))
                issues.add("$path me bracket/quote band nahi hua — file chalegi nahi")
        }
        if (jsAll.isNotBlank() && !balanced(jsAll))
            issues.add("page ke JS me bracket/quote band nahi hua — button kaam nahi karenge")

        // Existing design/content gate stays part of the score.
        WebsiteQuality.qualityIssues(files).forEach { issues.add(it) }

        // Preview proof on the share bundle: CSS/JS inlined, no
        // local file reference left dangling.
        val bundle = WebsiteQuality.bundleSingleHtml(files)
        var previewOk = bundle != null
        if (bundle == null) {
            issues.add("preview bundle bana hi nahi — preview khulega nahi")
        } else {
            val localRefs = Regex("""(?:href|src)\s*=\s*["'](?!https?://|//|data:|#|mailto:|tel:)([^"']+\.(?:css|js))["']""",
                RegexOption.IGNORE_CASE).findAll(bundle).map { it.groupValues[1] }.toList()
            if (localRefs.isNotEmpty()) {
                previewOk = false
                issues.add("preview/share file me local file ka link bacha hai (${localRefs.first()}) — doosre phone par style/script nahi chalega")
            }
            if (!bundle.lowercase().contains("<h1")) {
                previewOk = false
                issues.add("preview me h1 headline nahi dikhegi")
            }
        }

        val distinct = issues.distinct()
        val score = (100 - distinct.size * 8).coerceIn(0, 100)
        return Report(score, distinct, previewOk, files.size)
    }
}
