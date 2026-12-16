package com.jarvis.autonomous.data

/**
 * 2.0.1-PRO (vc166) — website builder workflow (user 20:03 IST):
 * "chai store website bola to seedha site bana diya — galat.
 * Pehle PLAN, samjho, user se poochho kya-kya rakhna chahiye,
 * us hisaab se banao. Frontend pura logic, frontend+backend
 * pura, pages bhi banein."
 * Workflow: samjho -> plan dikhao -> poochho -> code
 * (frontend+backend, multi-page) -> check -> preview.
 * Pure Kotlin, JVM-tested.
 */
object WebsitePlan2010 {

    private val BUILD_PHRASES = listOf(
        "website banao", "website bana do", "website banado", "website bnao",
        "site banao", "site bana do", "webpage banao", "web page banao",
        "website banani", "site banani",
        // 2.1.0 F-14: phrase seema badi — page/app/tool/project.
        "portfolio page banao", "page banao", "app banao", "app bana do",
        "tool banao", "calculator banao", "project banao", "project bana do",
        "landing page banao", "dashboard banao", "website banaiye",
        "site banaiye", "web app banao"
    )

    fun isWebsiteBuildRequest(text: String): Boolean {
        val g = text.lowercase().trim()
        if (BUILD_PHRASES.none { it in g }) return false
        // Sawal plan-first nahi.
        if (g.endsWith("?") || listOf("kaise banti", "kaise banau",
                "kya hota").any { it in g }) return false
        // Edit existing site plan-first nahi — seedha edit.
        if (listOf("badal do", "rang badal", "add kar do is website me")
            .any { it in g }
        ) return false
        return true
    }

    /** User ne seedha banane ko kaha ya details de di — plan skip. */
    fun planAlreadyApproved(text: String): Boolean {
        val g = text.lowercase()
        return listOf(
            "seedha banao", "seedha bana do", "plan mat", "bina poochhe",
            "bina puche", "jo sahi lage banao", "tum decide karo"
        ).any { it in g }
    }

    fun pagesFor(goal: String): List<String> =
        when (WebsiteQuality.siteType(goal)) {
            WebsiteQuality.SiteType.SHOP, WebsiteQuality.SiteType.RESTAURANT ->
                listOf("index.html (Home)", "menu.html (Menu/Products + prices)",
                    "about.html (Hamari kahani)", "contact.html (Order/Contact)")
            WebsiteQuality.SiteType.PORTFOLIO ->
                listOf("index.html (Home)", "work.html (Kaam/Projects)",
                    "about.html", "contact.html")
            WebsiteQuality.SiteType.TOOL ->
                listOf("index.html (Tool)", "about.html (Kaise use karein)")
            else -> listOf("index.html (Home)", "services.html",
                "about.html", "contact.html")
        }

    /** Type ke hisaab se asal sawal — generic nahi. */
    fun questionsFor(goal: String): List<String> {
        val g = goal.lowercase()
        val chai = "chai" in g || "tea" in g
        return when {
            chai -> listOf(
                "Store ka naam kya rakhein?",
                "Menu me kya-kya hoga — chai ke type, snacks, aur price bata do (ya main aam menu rakh dun?)",
                "Order kaise aayega — WhatsApp, call, ya sirf dukaan par aana?",
                "Address aur timing kya likhein?"
            )
            WebsiteQuality.siteType(goal) == WebsiteQuality.SiteType.SHOP -> listOf(
                "Dukaan ka naam kya hai?",
                "Kya-kya bechna hai, price ke saath (ya main aam list rakh dun?)",
                "Order kaise aayega — WhatsApp, call, ya dukaan par?",
                "Address aur timing?"
            )
            WebsiteQuality.siteType(goal) == WebsiteQuality.SiteType.RESTAURANT -> listOf(
                "Restaurant/cafe ka naam?",
                "Menu ke main item aur price?",
                "Order/table booking kaise — call, WhatsApp?",
                "Address aur timing?"
            )
            WebsiteQuality.siteType(goal) == WebsiteQuality.SiteType.PORTFOLIO -> listOf(
                "Naam aur kaam (role) kya likhein?",
                "Kaun se project/kaam dikhane hain?",
                "Sampark kaise karein — email, WhatsApp, form?"
            )
            else -> listOf(
                "Website ka naam kya rakhein?",
                "Is par kya-kya rakhna hai — pages/sections bata do",
                "Sampark/order ka tareeka kya hoga?"
            )
        }
    }

    /** Plan jo user ko dikhega — code se pehle, sawal ke saath. */
    fun planText(goal: String): String {
        val type = WebsiteQuality.siteType(goal)
        return buildString {
            append("Samajh gaya bhai — ${goal.trim()}.\n")
            append("Seedha code nahi likhunga, pehle plan pakka karte hain:\n")
            append("Pages: ").append(pagesFor(goal).joinToString(", ")).append("\n")
            append("Sections: ").append(
                WebsiteQuality.sectionsFor(type).joinToString(", ")
            ).append("\n")
            append("Frontend: pura logic — menu/cart, order form, search/filter, mobile design.\n")
            append("Backend: order/contact ke liye backend code files (server + data) bhi banengi; phone par preview frontend ka chalega, backend deploy ke liye taiyaar rahega.\n")
            append("Phir check karke preview dikhaunga.\n")
            append("Ab ye bata do:\n")
            questionsFor(goal).forEachIndexed { i, q ->
                append("${i + 1}. $q\n")
            }
            append("Jawab de do, ya bolo \"seedha banao\" to main aam sahi details se bana dunga.")
        }
    }

    /** Jawab ke baad builder ko jaane wala pura goal. */
    fun buildGoal(originalGoal: String, userAnswer: String): String =
        originalGoal.trim() +
            "\nUser ke jawab (plan ke baad): " + userAnswer.trim() +
            "\nWorkflow pakka hai: multi-page website banao — " +
            pagesFor(originalGoal).joinToString(", ") +
            "; shared nav har page par; frontend pura logic " +
            "(cart/order form validation, search/filter, mobile nav); " +
            "backend code files bhi (backend/server.js, backend/schema.sql, " +
            "backend/seed.json, backend/README.md) order/contact data ke liye; " +
            "data/items.json + JS embedded fallback; quality check ke baad preview. " +
            "Personal number/address sirf wahi jo user ne diya, invent mat karo."
}
