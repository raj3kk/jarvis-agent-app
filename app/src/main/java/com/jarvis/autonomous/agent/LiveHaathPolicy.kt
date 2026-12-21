package com.jarvis.autonomous.agent

/**
 * 2.3.5 — Live munh, haath asal phone (pure policy).
 * Jad (Audit B): Live ka do_task browser-chat me jaata tha,
 * phone par tap/app kabhi nahi hota tha, phir bhi "OK" bolta
 * tha. Ab route sach: phone kaam phone executor (asal tap/
 * swipe/app loop), browser kaam browser, YouTube live
 * audience wala rasta confirm-dialog ke saath.
 * Ek shareer: munh Live, haath tap, tab ek browser ke —
 * alag tukde nahi (user intent 2026-12-20 10:30 IST).
 */
object LiveHaathPolicy {

    enum class Route { PHONE, BROWSER, YOUTUBE_LIVE }

    /** Live ke asal haath tools — result turant (INTERRUPT). */
    val HAATH_TOOLS = setOf(
        "open_app", "tap_screen", "swipe_screen", "screen_dekho",
        "press_back", "youtube_live", "stop_current_task"
    )

    fun interruptResult(toolName: String): Boolean =
        toolName in HAATH_TOOLS

    private val YOUTUBE_LIVE_WORDS = listOf(
        "youtube live", "live jao", "live stream shuru",
        "audience se baat", "live band karo", "stream band"
    )

    private val PHONE_WORDS = listOf(
        "game", "khelo", "khelna", "app kholo", "kholo", "open karo",
        "tap", "dabao", "button dabao", "swipe", "scroll karo",
        "screen par", "phone par", "level", "play dabao",
        "back jao", "home jao", "settings kholo"
    )

    private val BROWSER_WORDS = listOf(
        "website", "browser", "form bharo", "image", "tasveer",
        "video banao", "photo banao", "search karo", "google par",
        "page kholo", "url", "download karo site"
    )

    /**
     * do_task ka sach route. YouTube-live sabse pehle (audience
     * kaam phone/browser dono se alag, confirm gate wala),
     * phir phone shabd, phir browser shabd. Kuch saaf na ho to
     * BROWSER (purana vyavhaar) — par naam sach bolega, phone
     * ka jhootha "kar diya" kabhi nahi.
     */
    fun routeDoTask(goal: String): Route {
        val g = goal.lowercase()
        if (YOUTUBE_LIVE_WORDS.any { it in g }) return Route.YOUTUBE_LIVE
        val phone = PHONE_WORDS.any { it in g }
        val browser = BROWSER_WORDS.any { it in g }
        return when {
            phone && !browser -> Route.PHONE
            browser && !phone -> Route.BROWSER
            // Dono hon to "app/game/tap" jeete — haath asal hai,
            // browser kaam browser_task tool se alag aata hai.
            phone -> Route.PHONE
            else -> Route.BROWSER
        }
    }

    fun isGameGoal(goal: String): Boolean {
        val g = goal.lowercase()
        return listOf("game", "khelo", "khelna", "level pura",
            "match khelo").any { it in g }
    }

    /**
     * 0-1000 normalized coord -> asal pixel. Bahar wala coord
     * reject (-1), kinare par chipkana nahi (galat tap hoga).
     */
    fun toPx(norm: Int, sizePx: Int): Int {
        if (norm < 0 || norm > 1000 || sizePx <= 0) return -1
        return (norm.toLong() * sizePx / 1000L).toInt()
            .coerceIn(0, sizePx)
    }

    fun swipeDurationMs(requested: Int): Long =
        requested.toLong().coerceIn(80L, 2000L)

    /**
     * Game canvas tap: game mode me a11y element khaali ho tab
     * bhi tap chalega (canvas game nodes nahi deta) — shart:
     * screen ke andar + sensitive nahi. Normal mode me void
     * tap band kayam (purani suraksha kamzor nahi).
     */
    fun canvasTapAllowed(
        gameMode: Boolean,
        elementsEmpty: Boolean,
        inBounds: Boolean,
        sensitive: Boolean
    ): Boolean {
        if (!inBounds || sensitive) return false
        if (!elementsEmpty) return true
        return gameMode
    }

    /**
     * 2.4.5 A4+N3 snapshot race: snapshot aur tap ke beech
     * screen badal jaye (package badla, ya canvas par element
     * aa gaye / element wali screen canvas ban gayi) to purane
     * snapshot par tap NAHI — caller tap se turant pehle fresh
     * snapshot le aur yahi faisla chalaye. Fresh jaanch hi na
     * ho payi (freshPackage null) = band, fail-closed.
     */
    fun snapshotBadla245(
        snapshotPackage: String,
        snapshotElementsEmpty: Boolean,
        freshPackage: String?,
        freshElementsEmpty: Boolean?
    ): Boolean =
        freshPackage == null || freshElementsEmpty == null ||
            freshPackage != snapshotPackage ||
            freshElementsEmpty != snapshotElementsEmpty

    /** 2.4.6 canvas race jad: fresh sensitive asal jaanch.
     * freshSensitive null (jaanch nahi hui) ya true = band;
     * package unknown = band. Confirmed approval caller
     * freshSensitive=false karke deta hai sirf tab jab
     * ApprovalGate ne ijazat di ho. */
    fun canvasTapFaisla246(
        gameMode: Boolean,
        elementsEmpty: Boolean,
        inBounds: Boolean,
        snapshotPackage: String,
        freshPackage: String?,
        freshElementsEmpty: Boolean?,
        freshSensitive: Boolean?
    ): Boolean =
        freshSensitive == false &&
            snapshotPackage != "unknown" &&
            freshPackage != "unknown" &&
            !snapshotBadla245(
                snapshotPackage, elementsEmpty,
                freshPackage, freshElementsEmpty
            ) && canvasTapAllowed(
                gameMode, elementsEmpty, inBounds,
                sensitive = false
            )

    /** Point ke neeche ke label me sabse chhota non-blank:
     * parent container blank ho aur baccha "Pay" ho to wahi
     * milega — firstOrNull parent-blank chhed band (checker).
     * candidates = label to area. */
    fun hitLabel236(candidates: List<Pair<String, Long>>): String =
        candidates.filter { it.first.isNotBlank() }
            .minByOrNull { it.second }?.first.orEmpty()

    /** Paisa/delete/send wala label — confirm bina tap kabhi nahi. */
    fun sensitiveLabel(label: String): Boolean {
        val t = label.lowercase()
        return listOf(
            "buy", "pay", "₹", "rs.", "delete", "uninstall",
            "send money", "payment", "purchase", "kharido",
            "paisa bhejo", "confirm payment", "place order"
        ).any { it in t }
    }

    /** Screen saar Live ko — element label + normalized jagah. */
    fun screenSaar(
        packageName: String,
        elements: List<Triple<String, Int, Int>>,
        widthPx: Int,
        heightPx: Int
    ): String {
        if (elements.isEmpty()) {
            return "Screen: $packageName — a11y element nahi dikhe " +
                "(canvas/game screen ho sakti hai). tap_screen " +
                "0-1000 coord se tap kar sakte ho."
        }
        val lines = elements.take(30).map { (label, cx, cy) ->
            val nx = if (widthPx > 0) cx * 1000 / widthPx else 0
            val ny = if (heightPx > 0) cy * 1000 / heightPx else 0
            "\"${label.take(40)}\" ($nx,$ny)"
        }
        return "Screen: $packageName, ${elements.size} element. " +
            lines.joinToString("; ")
    }
}
