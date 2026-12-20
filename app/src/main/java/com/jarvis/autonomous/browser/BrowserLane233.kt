package com.jarvis.autonomous.browser

/**
 * 2.3.3 Lane-2 — pure policy: Browser tab lane switcher, HUD
 * mini-screen URL, Command chat show-popup target.
 *
 * Asal lanes (code me jo hain, wahi):
 *  - USER   = Browser tab ke apne tabs (JarvisBackgroundBrowser)
 *  - JARVIS = OwnLaneEngine login profile lane (Gemini)
 *  - FLOW   = OwnLaneEngine "flow" login lane (labs.google)
 *  - CHATGPT= OwnLaneEngine "chatgpt" login lane (chatgpt.com)
 *             (2.3.4: dono alag chip, sach label + target URL)
 *  - GUEST  = OwnLaneEngine guest profile lane (AI Mode)
 *
 * Label hamesha session sach: login nahi hai to "login nahi",
 * jhootha "Connected" kabhi nahi. Switch par lane ka page/session
 * marta nahi — har lane ka aakhri URL yahan bacha rehta hai aur
 * lane WebView bhi destroy nahi hota (show-only full-screen).
 * Password/OTP yahan padha/save nahi hota; captcha visible hi.
 * Pure JVM: koi Android import nahi, koi fetch nahi (idle 0).
 */
object BrowserLane233 {

    enum class Lane { USER, JARVIS, FLOW, CHATGPT, GUEST }

    /** Switcher ki haalat — har lane ka aakhri asal page. */
    data class State(
        val selected: Lane = Lane.USER,
        val userUrl: String = "",
        val jarvisUrl: String = "",
        val flowUrl: String = "",
        val chatgptUrl: String = "",
        val guestUrl: String = ""
    )

    fun urlFor(state: State, lane: Lane): String = when (lane) {
        Lane.USER -> state.userUrl
        Lane.JARVIS -> state.jarvisUrl
        Lane.FLOW -> state.flowUrl
        Lane.CHATGPT -> state.chatgptUrl
        Lane.GUEST -> state.guestUrl
    }

    /**
     * Lane badlo: jaane wali lane ka [currentUrl] bacha lo (khaali/
     * about:blank purana page nahi mitata), aane wali lane ka
     * bacha page waisa hi rehta hai.
     */
    fun switch(state: State, to: Lane, currentUrl: String?): State {
        val cur = currentUrl?.trim().orEmpty()
        val saved = if (cur.isBlank() || cur == "about:blank") state
        else when (state.selected) {
            Lane.USER -> state.copy(userUrl = cur)
            Lane.JARVIS -> state.copy(jarvisUrl = cur)
            Lane.FLOW -> state.copy(flowUrl = cur)
            Lane.CHATGPT -> state.copy(chatgptUrl = cur)
            Lane.GUEST -> state.copy(guestUrl = cur)
        }
        return saved.copy(selected = to)
    }

    /** OwnLaneEngine provider — USER lane ka koi provider nahi. */
    fun providerFor(lane: Lane): String? = when (lane) {
        Lane.USER -> null
        Lane.JARVIS -> "gemini"
        Lane.FLOW -> "flow"
        Lane.CHATGPT -> "chatgpt"
        Lane.GUEST -> "aimode"
    }

    /** OwnLaneEngine mode (login/guest profile). */
    fun modeFor(lane: Lane): String? = when (lane) {
        Lane.USER -> null
        Lane.JARVIS -> "login"
        Lane.FLOW -> "login"
        Lane.CHATGPT -> "login"
        Lane.GUEST -> "guest"
    }

    fun chipLabel(lane: Lane): String = when (lane) {
        Lane.USER -> "Tumhara"
        Lane.JARVIS -> "Jarvis lane"
        Lane.FLOW -> "Flow"
        Lane.CHATGPT -> "ChatGPT"
        Lane.GUEST -> "Guest"
    }

    /**
     * Chip ka asal target — wahi URL jo OwnBrainPolicy.
     * providerUrl(provider) deta hai (lane pehli baar bane to
     * yahi load hota hai). USER lane ka koi target nahi (null).
     */
    fun targetUrl(lane: Lane): String? = when (lane) {
        Lane.USER -> null
        Lane.JARVIS -> "https://gemini.google.com/app"
        Lane.FLOW -> "https://labs.google/fx/tools/flow"
        Lane.CHATGPT -> "https://chatgpt.com/"
        Lane.GUEST -> "https://www.google.com/search?udm=50&aep=11"
    }

    private fun hostOf(url: String): String =
        url.substringAfter("://", "")
            .substringBefore("/").substringBefore("?")
            .substringBefore("#")

    /**
     * Session sach line. [loggedIn] = prefs.brainLoggedIn asal
     * haalat, [laneOpen] = OwnLaneEngine me lane asal me bani hai
     * ya nahi, [currentUrl] = us lane ka khula page (ho to).
     */
    fun sachLabel(
        lane: Lane,
        loggedIn: Boolean,
        laneOpen: Boolean,
        currentUrl: String
    ): String {
        val host = hostOf(currentUrl.trim())
        return when (lane) {
            Lane.USER ->
                if (host.isNotBlank())
                    "Tumhara browser — $host khula hai"
                else "Tumhara browser — abhi koi page nahi khula"
            Lane.JARVIS -> when {
                !loggedIn ->
                    "Jarvis lane — login nahi hai bhai, signin baki " +
                        "hai (lane khologe to login page saamne aayega)"
                !laneOpen ->
                    "Jarvis lane — login hai, lane abhi khuli nahi " +
                        "(tap karte hi wahi session khulega)"
                host.isNotBlank() ->
                    "Jarvis lane — login session, $host khula hai"
                else -> "Jarvis lane — login session khula hai"
            }
            // 2.3.4: [loggedIn] = brainLoggedIn, jo sirf 3/3
            // (Gemini+Flow+ChatGPT) pakke saboot par true hota
            // hai. False par in dono ka login daava jhooth hoga
            // (partial login ho sakta hai) — sach line wahi
            // bolti hai, asal haalat page par dikhegi.
            Lane.FLOW -> providerSachLabel(
                "Flow", "labs.google", loggedIn, laneOpen, host)
            Lane.CHATGPT -> providerSachLabel(
                "ChatGPT", "chatgpt.com", loggedIn, laneOpen, host)
            Lane.GUEST -> when {
                laneOpen && host.isNotBlank() ->
                    "Guest lane (AI Mode) — bina login, $host khula hai"
                laneOpen ->
                    "Guest lane (AI Mode) — bina login khuli hai"
                else ->
                    "Guest lane (AI Mode) — bina login, abhi khuli nahi"
            }
        }
    }

    private fun providerSachLabel(
        name: String, targetHost: String, loggedIn: Boolean,
        laneOpen: Boolean, host: String
    ): String = when {
        !loggedIn ->
            "$name — $targetHost khulega, login pakka saboot " +
                "nahi hai bhai (3/3 signin baki; asal haalat " +
                "page khulne par dikhegi)"
        !laneOpen ->
            "$name — login session pakka hai, lane abhi khuli " +
                "nahi (tap karte hi $targetHost khulega)"
        host.isNotBlank() ->
            "$name — login session, $host khula hai"
        else -> "$name — login session khula hai ($targetHost)"
    }

    /**
     * HUD mini-screen par wahi page jo lane me asal khula hai.
     * http/https ke alawa kuch nahi — about:blank/data URL HUD par
     * jhootha page nahi banega (null = mini-screen band/saaf).
     */
    fun miniScreenUrl(currentUrl: String?): String? {
        val u = currentUrl?.trim().orEmpty()
        return if (u.startsWith("https://") ||
            u.startsWith("http://")) u else null
    }

    /**
     * HUD mini-screen tap -> full-screen: mini URL kis asal lane
     * ka hai (provider to mode), taaki overlay wahi lane
     * openLaneFullScreen se khole. Aam website = null (Jarvis
     * lane ka jhootha daava nahi; Browser tab kholo).
     */
    fun laneForMiniUrl(url: String?): Pair<String, String>? {
        val u = url?.trim().orEmpty()
        val host = hostOf(u)
        return when {
            host == "gemini.google.com" -> "gemini" to "login"
            host == "chatgpt.com" || host == "chat.openai.com" ->
                "chatgpt" to "login"
            host == "labs.google" -> "flow" to "login"
            (host == "www.google.com" || host == "google.com") &&
                u.contains("udm=50") -> "aimode" to "guest"
            else -> null
        }
    }

    /** Command chat ke asal result me dikhane layak cheez. */
    data class PopupTarget(val kind: String, val value: String)

    private val urlRegex = Regex("""https?://[^\s<>"']+""")
    private val fileRegex = Regex(
        """(?:/storage/|/data/)[^\s<>"']+?\.""" +
            """(?:png|jpg|jpeg|webp|gif|mp4|webm|mov|pdf|txt|md|""" +
            """json|csv|docx?|xlsx?|zip|mp3|wav)""",
        RegexOption.IGNORE_CASE)

    private fun kindOf(value: String): String {
        val v = value.lowercase().substringBefore("?")
            .substringBefore("#")
        return when {
            v.endsWith(".png") || v.endsWith(".jpg") ||
                v.endsWith(".jpeg") || v.endsWith(".webp") ||
                v.endsWith(".gif") -> "image"
            v.endsWith(".mp4") || v.endsWith(".webm") ||
                v.endsWith(".mov") -> "video"
            v.startsWith("/") -> "file"
            else -> "website"
        }
    }

    /**
     * Message me PEHLA asal dikhane layak target — message ke
     * kram se (2.3.4): jo pehle aaya (local media/file path ya
     * http(s) link) wahi popup ka pehla target, baad wala
     * pehle wale ko hara nahi sakta (pehle file hamesha jeet
     * jata tha, popup galat jagah khulta tha). URL ke andar ka
     * /storage/ hissa alag file nahi banta (URL pehle shuru
     * hota hai, wahi jeetega). Kuch na ho to null — popup
     * button hi nahi aayega.
     */
    fun popupTarget(message: String): PopupTarget? {
        val file = fileRegex.find(message)
        val url = urlRegex.find(message)
        val first = when {
            file == null -> url
            url == null -> file
            url.range.first <= file.range.first -> url
            else -> file
        } ?: return null
        val v = first.value.trimEnd(
            '.', ',', ')', ']', '}', '!', '*', '_', '`')
        if (v.length <= "https://".length && v.startsWith("http"))
            return null
        return PopupTarget(kindOf(v), v)
    }

    /** Popup sirf Jarvis ke result par, user ke message par nahi. */
    fun shouldShowPopup(sender: String, message: String): Boolean =
        sender != "You" && popupTarget(message) != null
}
