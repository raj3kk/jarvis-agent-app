package com.jarvis.autonomous.data

/**
 * 1.80.0-PRO (vc145) — website quality gate + plan + single-file
 * bundler. Pure Kotlin (no Android), JVM-tested.
 *
 * Audit root cause (work/WEBSITE_BUILDER/AUDIT.md): quality was
 * prompt-only and the validator was structural-only, so a bland,
 * placeholder-filled page still earned "validation OK". This object
 * is the machine-checkable design/content bar every generated site
 * must clear before Jarvis may call it done, plus the deterministic
 * plan/clarify rules and the shareable single-HTML bundler.
 */
object WebsiteQuality {

    // ---- Intent / plan -------------------------------------------------

    enum class SiteType { RESTAURANT, SHOP, PORTFOLIO, BUSINESS, LANDING, TOOL, GENERIC }

    fun siteType(goal: String): SiteType {
        val g = goal.lowercase()
        return when {
            listOf("restaurant", "dhaba", "cafe", "café", "khana", "food", "bakery", "hotel").any { it in g } -> SiteType.RESTAURANT
            listOf("dukaan", "shop", "store", "kirana", "salon", "boutique", "showroom").any { it in g } -> SiteType.SHOP
            listOf("portfolio", "resume", "cv", "photographer", "designer", "freelancer").any { it in g } -> SiteType.PORTFOLIO
            listOf("calculator", "todo", "timer", "converter", "tool", "game", "quiz").any { it in g } -> SiteType.TOOL
            listOf("landing", "product launch", "app launch", "waitlist").any { it in g } -> SiteType.LANDING
            listOf("company", "agency", "clinic", "school", "coaching", "gym", "service", "business").any { it in g } -> SiteType.BUSINESS
            else -> SiteType.GENERIC
        }
    }

    /** Sections a complete site of this type must carry. */
    fun sectionsFor(type: SiteType): List<String> = when (type) {
        SiteType.RESTAURANT -> listOf("Hero", "Menu (real items + prices)", "About/Story", "Timings + Location", "Order/Call CTA", "Footer")
        SiteType.SHOP -> listOf("Hero", "Products/Services with prices", "Why us", "Offers", "Visit/Call CTA", "Footer")
        SiteType.PORTFOLIO -> listOf("Hero (name + role)", "Work/Projects", "Skills", "About", "Contact CTA", "Footer")
        SiteType.BUSINESS -> listOf("Hero", "Services", "Why choose us", "Testimonials/Proof", "Contact CTA", "Footer")
        SiteType.LANDING -> listOf("Hero (one clear promise)", "Features", "How it works", "Pricing/CTA", "FAQ", "Footer")
        SiteType.TOOL -> listOf("Header", "The tool itself (working)", "How to use", "Footer")
        SiteType.GENERIC -> listOf("Hero", "About", "Services/Features", "Gallery/Proof", "Contact CTA", "Footer")
    }

    /**
     * Clarify ONLY when the essential detail (what the site is for)
     * is missing. "Meri dukaan ki website banao" needs no question;
     * a bare "website banao" gets exactly one.
     */
    fun clarifyQuestion(goal: String): String? {
        val g = goal.lowercase().trim()
        val purposeWords = listOf(
            "dukaan", "shop", "restaurant", "cafe", "portfolio", "business", "company",
            "clinic", "school", "coaching", "gym", "salon", "calculator", "todo",
            "landing", "meri", "mera", "mere", "ke liye", "ki website", "ka website",
            "for my", "for a", "for the"
        )
        val bare = g in setOf("website banao", "website bana do", "website banado", "ek website banao", "site banao", "website bnao") ||
            (g.length <= 22 && purposeWords.none { it in g })
        return if (bare) "Kis cheez ki website banau bhai — dukaan, restaurant, portfolio, ya kuch aur? Naam bhi bata do to usi naam se bana dunga."
        else null
    }

    /** Chat-visible plan (never spoken — chat card text only). */
    fun planText(goal: String, projectName: String): String {
        val type = siteType(goal)
        return "Website plan — '$projectName' (${type.name.lowercase()}):\n" +
            sectionsFor(type).mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n") +
            "\nDesign: mobile-first, polished design system (rang, spacing, cards), real content — placeholder nahi.\n" +
            "Ban jane par preview khud khul jayega; badlav bolo to edit karke phir preview dunga, purana version bhi rakha rahega."
    }

    // ---- Quality gate ----------------------------------------------------

    private val bannedContent = listOf(
        "lorem ipsum", "placeholder text", "your text here", "your name here",
        "company name here", "sample text", "dummy text", "todo:", "fixme",
        "coming soon...", "under construction"
    )
    private val secretPatterns = listOf(
        Regex("""(?i)(api[_-]?key|secret|password|passwd|access[_-]?token|private[_-]?key)\s*[:=]\s*['"][^'"]{6,}['"]"""),
        Regex("""sk-[A-Za-z0-9]{16,}"""),
        Regex("""AIza[A-Za-z0-9_\-]{20,}""")
    )

    /**
     * Design/content issues for a project file map (path -> content).
     * Backend files are exempt from design checks but not the secret
     * scan. Empty list = quality bar cleared.
     */
    fun qualityIssues(files: Map<String, String>): List<String> {
        val issues = mutableListOf<String>()
        val index = files["index.html"] ?: return listOf("index.html nahi hai")
        val css = files.filterKeys { it.endsWith(".css") }.values.joinToString("\n") +
            Regex("""<style[^>]*>(.*?)</style>""", RegexOption.DOT_MATCHES_ALL)
                .findAll(index).joinToString("\n") { it.groupValues[1] }
        val lower = index.lowercase()

        if (!Regex("""<title>[^<]{3,}</title>""", RegexOption.IGNORE_CASE).containsMatchIn(index) ||
            Regex("""<title>\s*(website|home|index|untitled|my website)\s*</title>""", RegexOption.IGNORE_CASE).containsMatchIn(index)
        ) issues.add("title generic/khaali hai — site ke naam wala title chahiye")
        if (!lower.contains("<h1")) issues.add("h1 heading nahi hai (hero headline chahiye)")
        if (!lower.contains("name=\"description\"") && !lower.contains("name='description'"))
            issues.add("meta description nahi hai")
        if (!lower.contains("lang=")) issues.add("html lang attribute nahi hai")
        val sectionCount = Regex("""<section""").findAll(lower).count()
        if (sectionCount < 3 && !lower.contains("<main"))
            issues.add("content structure kamzor hai — kam se kam 3 sections (hero, beech ka content, CTA/footer) chahiye")
        if (!lower.contains("<footer")) issues.add("footer nahi hai")
        if (!lower.contains("<nav")) issues.add("nav nahi hai")
        if (index.length < 1200) issues.add("page bahut chhota hai (${index.length} chars) — real content ke saath complete page chahiye")

        for (banned in bannedContent) {
            if (files.values.any { it.lowercase().contains(banned) })
                issues.add("placeholder/lorem content mila ('$banned') — real content likho")
        }
        if (Regex(""">\s*loading\s*(\.\.\.|…)?\s*<""", RegexOption.IGNORE_CASE).containsMatchIn(index))
            issues.add("plain 'Loading...' text hai — skeleton/polished loading rakho")

        // Design system checks (only when there is CSS to judge).
        if (css.isBlank()) {
            issues.add("CSS hi nahi hai — design system ke saath style chahiye")
        } else {
            if (!css.contains("@media")) issues.add("responsive media query nahi hai (phone width par layout tootega)")
            if (!css.contains(":root") && !css.contains("--"))
                issues.add("design tokens (CSS variables :root) nahi hain — rang/spacing ek system se rakho")
            val fixed = Regex("""(?<![-\w])width\s*:\s*(\d{3,})px""").findAll(css)
                .map { it.groupValues[1].toInt() }.filter { it > 480 }.toList()
            if (fixed.isNotEmpty())
                issues.add("fixed width ${fixed.first()}px phone par overflow karega — max-width + %/rem use karo")
        }

        // Images must carry alt text (accessibility + broken-image honesty).
        val imgs = Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE).findAll(index).map { it.value }.toList()
        if (imgs.any { !it.lowercase().contains("alt=") })
            issues.add("kuch images me alt text nahi hai")

        // Credentials never ship inside a generated site.
        for ((path, content) in files) {
            if (secretPatterns.any { it.containsMatchIn(content) })
                issues.add("$path me credential jaisi cheez mili — site files me key/password kabhi nahi")
        }
        return issues.distinct()
    }

    // ---- Single-file share bundle ---------------------------------------

    /**
     * Inline style.css + script.js into index.html so the result is
     * ONE shareable file that opens anywhere (WhatsApp, Files,
     * browser) with no server. Honest limit (stated in UI): extra
     * pages and data JSON files fetches do not ride along — the JS must
     * carry embedded fallback data (builder prompt requires it).
     */
    fun bundleSingleHtml(files: Map<String, String>): String? {
        var html = files["index.html"] ?: return null
        val css = files["style.css"].orEmpty()
        val js = files["script.js"].orEmpty()
        if (css.isNotBlank()) {
            val link = Regex("""<link[^>]*href\s*=\s*["']style\.css["'][^>]*>""", RegexOption.IGNORE_CASE)
            val styleTag = "<style>\n$css\n</style>"
            html = if (link.containsMatchIn(html)) link.replace(html, Regex.escapeReplacement(styleTag))
            else html.replace("</head>", "$styleTag\n</head>", ignoreCase = true)
        }
        if (js.isNotBlank()) {
            val safeJs = js.replace("</script", "<\\/script", ignoreCase = true)
            val scriptTag = "<script>\n$safeJs\n</script>"
            val src = Regex("""<script[^>]*src\s*=\s*["']script\.js["'][^>]*>\s*</script>""", RegexOption.IGNORE_CASE)
            html = if (src.containsMatchIn(html)) src.replace(html, Regex.escapeReplacement(scriptTag))
            else html.replace("</body>", "$scriptTag\n</body>", ignoreCase = true)
        }
        return html
    }
}
