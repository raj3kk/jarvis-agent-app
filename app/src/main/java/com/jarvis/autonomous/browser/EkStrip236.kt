package com.jarvis.autonomous.browser

/**
 * 2.3.6 L3 pure + 2.3.7 router: ek strip, do registry peeche.
 * Lane kabhi close/evict/persist nahi (login mar sakta hai),
 * guest alag. 2.3.7 me ye sirf policy nahi — asal route ka
 * faisla yahi se hota hai: navigate/control/close/evict/
 * persist/crash-recovery/takraav, har faisla sach line ke
 * saath. Caller (BrowserScreen/OwnLaneEngine/JobEngine) sirf
 * faisla lagu karta hai, apna alag niyam nahi banata.
 * Password/OTP yahan kabhi nahi; captcha visible, auto-solve
 * kabhi nahi — ye router captcha ko chhuta hi nahi.
 */
object EkStrip236 {
    sealed class Entry {
        data class UserTab(val tabId: String) : Entry()
        /** Background task tab — kaam ka tab, user ka nahi. */
        data class TaskTab(val tabId: String) : Entry()
        data class LaneTab(val provider: String, val mode: String) : Entry()
        /** Hidden-backend AI Mode tab — strip me kabhi nahi. */
        object HiddenGuestTab : Entry()
    }

    data class Rules(
        val closeAllowed: Boolean,
        val evictAllowed: Boolean,
        val persistAllowed: Boolean,
        val profile: String,
    )

    /** Har route faisla: haan/na + user ko dikhne wali sach. */
    data class Decision(
        val allowed: Boolean,
        val sach: String,
        /** User control jeeta to chalti automation ruke. */
        val pauseAutomation: Boolean = false,
    )

    const val LOGIN_PROFILE = "login"
    const val GUEST_PROFILE = "guest"

    /** Profile naam pakka — galat naam default jar me chupke
     * nahi ghusega, caller sach bolega. */
    fun validProfile(profile: String): Boolean =
        profile == LOGIN_PROFILE || profile == GUEST_PROFILE

    fun profileFor(entry: Entry): String = when (entry) {
        is Entry.UserTab -> LOGIN_PROFILE
        is Entry.TaskTab -> LOGIN_PROFILE
        is Entry.HiddenGuestTab -> GUEST_PROFILE
        is Entry.LaneTab ->
            if (entry.mode.lowercase() == "guest" ||
                entry.provider.lowercase() in setOf("aimode", "ai_mode")
            ) GUEST_PROFILE else LOGIN_PROFILE
    }

    fun rulesFor(entry: Entry): Rules = when (entry) {
        is Entry.UserTab -> Rules(true, true, true, LOGIN_PROFILE)
        // Task tab: user × se band nahi karega (kaam marega);
        // system cap par saved-record ke saath evict kar sakta
        // hai; persist haan taaki task resume ho.
        is Entry.TaskTab -> Rules(false, true, true, LOGIN_PROFILE)
        is Entry.LaneTab -> Rules(false, false, false, profileFor(entry))
        is Entry.HiddenGuestTab -> Rules(false, false, false, GUEST_PROFILE)
    }

    /** BrowserLane233 chip -> strip entry (ek hi mapping). */
    fun entryForLane(
        lane: BrowserLane233.Lane, activeTabId: String?
    ): Entry {
        val provider = BrowserLane233.providerFor(lane)
        val mode = BrowserLane233.modeFor(lane)
        return if (provider == null || mode == null)
            Entry.UserTab(activeTabId.orEmpty())
        else Entry.LaneTab(provider, mode)
    }

    /** BrowserTabKind naam -> entry. Ajnabee kind = user tab
     * nahi mana jayega — task tab (band surakshit taraf). */
    fun entryForTabKind(kindName: String, tabId: String): Entry =
        when (kindName.uppercase()) {
            "FOREGROUND" -> Entry.UserTab(tabId)
            "HIDDEN_BACKEND" -> Entry.HiddenGuestTab
            else -> Entry.TaskTab(tabId)
        }

    /** Strip order: user tab pehle, phir login lane, guest aakhir. */
    fun stripOrder(userTabs: List<Entry.UserTab>): List<Entry> =
        userTabs + listOf(
            Entry.LaneTab("gemini", "login"),
            Entry.LaneTab("flow", "login"),
            Entry.LaneTab("chatgpt", "login"),
            Entry.LaneTab("aimode", "guest"),
        )

    /** Ek chip-row ka ek chip — UI isi model ko render kare,
     * apni alag list na banaye (chip-row merge yahi hai). */
    data class Chip(
        val entry: Entry,
        val label: String,
        val profile: String,
        val closeAllowed: Boolean,
        val active: Boolean,
    )

    /**
     * Asal chip-row model: user tab + SIRF asal bani lane
     * ([existingLaneKeys] OwnLaneEngine.laneKeys() format
     * "Gemini|login" ya "gemini|login"). Jo lane bani hi nahi
     * uska chip jhooth hoga — nahi dikhega. Hidden guest kabhi
     * chip nahi. Task tab chip nahi (kaam ka tab, strip user
     * ki hai) — uski haalat kaam wali jagah dikhegi.
     */
    fun stripModel(
        userTabs: List<Pair<String, String>>,
        existingLaneKeys: Collection<String>,
        active: Entry,
    ): List<Chip> {
        val chips = mutableListOf<Chip>()
        for ((tabId, label) in userTabs) {
            val e = Entry.UserTab(tabId)
            chips += Chip(e, label.ifBlank { chipLabel(e) },
                LOGIN_PROFILE, closeAllowed = userTabs.size > 1,
                active = active == e)
        }
        val laneOrder = listOf(
            Entry.LaneTab("gemini", "login"),
            Entry.LaneTab("flow", "login"),
            Entry.LaneTab("chatgpt", "login"),
            Entry.LaneTab("aimode", "guest"),
        )
        val keys = existingLaneKeys.map { it.lowercase() }.toSet()
        for (lane in laneOrder) {
            val key = "${lane.provider}|${lane.mode}"
            val pretty = when (lane.provider) {
                "aimode" -> "aimode|guest"
                else -> key
            }
            if (key in keys || pretty in keys) {
                chips += Chip(lane, chipLabel(lane),
                    profileFor(lane), closeAllowed = false,
                    active = active == lane)
            }
        }
        return chips
    }

    fun chipLabel(entry: Entry): String = when (entry) {
        is Entry.UserTab -> "Tumhara tab"
        is Entry.TaskTab -> "Kaam wala tab"
        is Entry.HiddenGuestTab -> "Guest (chhupa)"
        is Entry.LaneTab -> when (entry.provider.lowercase()) {
            "gemini" -> "Gemini"
            "flow" -> "Flow"
            "chatgpt" -> "ChatGPT"
            "aimode", "ai_mode" -> "Guest (bina login)"
            else -> entry.provider
        }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url.trim()).host.orEmpty() }
            .getOrDefault("")
            .lowercase().trimEnd('.')

    private fun schemeOf(url: String): String =
        url.trim().substringBefore(":", "").lowercase()

    /**
     * Navigate faisla. Lane provider host se bahar = roko +
     * sach (login lane ko ajnabee site par bhatkana nahi;
     * guest lane login site par nahi ghusega). Google ka
     * har subdomain allowed NAHI — sirf provider host +
     * accounts.google.com + google.com exact (signin redirect
     * ke liye). User/task tab http/https khula, par
     * javascript:/file:/data: har jagah roko.
     */
    fun navigateDecision(entry: Entry, url: String): Decision {
        val scheme = schemeOf(url)
        if (scheme !in setOf("http", "https")) {
            return if (url.trim() == "about:blank" &&
                entry !is Entry.LaneTab)
                Decision(true, "")
            else Decision(false,
                "Ye link nahi khol sakta bhai — sirf http/https page chalte hain.")
        }
        val host = hostOf(url)
        if (host.isBlank())
            return Decision(false, "Link ka host samajh nahi aaya — nahi khola.")
        if (entry !is Entry.LaneTab && entry !is Entry.HiddenGuestTab)
            return Decision(true, "")
        val provider = if (entry is Entry.LaneTab)
            entry.provider.lowercase() else "aimode"
        // suffix = provider ka apna host (subdomain samet),
        // exact = signin redirect host (subdomain nahi).
        val (suffix, exact) = when (provider) {
            "gemini" -> listOf("gemini.google.com") to
                listOf("accounts.google.com", "google.com",
                    "www.google.com")
            "flow" -> listOf("labs.google") to
                listOf("accounts.google.com", "google.com",
                    "www.google.com")
            "chatgpt" -> listOf("chatgpt.com") to
                listOf("auth.openai.com", "openai.com",
                    "chat.openai.com", "accounts.google.com")
            "aimode", "ai_mode" -> emptyList<String>() to
                listOf("google.com", "www.google.com")
            else -> emptyList<String>() to emptyList()
        }
        val ok = suffix.any { host == it || host.endsWith(".$it") } ||
            host in exact
        return if (ok) Decision(true, "")
        else Decision(false,
            "${chipLabel(entry)} tab $host par nahi jayega bhai — " +
                "ye tab sirf apni site ke liye hai, " +
                "login/guest suraksha ke liye roka. " +
                "Aam site Tumhare tab me kholo.")
    }

    /** Lane navigate provider host se bahar = roko + sach. */
    fun navigateAllowed(entry: Entry, url: String): Boolean =
        navigateDecision(entry, url).allowed

    /**
     * Controls route + takraav niyam (automation vs user):
     * - STOP hamesha, har tab par, turant.
     * - Lane par back/forward/reload/url tabhi jab automation
     *   na chal raha ho; chal raha ho to roko + sach (aadha
     *   kaam bigdega), user STOP dabaye ya khatm hone de.
     * - User tab par user hamesha jeetega; foreground job chal
     *   raha ho to control chalega par automation pause hoga
     *   (pauseAutomation) — chup takraav nahi.
     * - find/desktop/close lane/task/hidden par band + sach;
     *   close lane kabhi nahi (session marega).
     */
    fun controlDecision(
        entry: Entry, control: String,
        automationRunning: Boolean = false,
    ): Decision {
        val c = control.lowercase()
        if (c == "stop") return Decision(true, "", pauseAutomation = true)
        val laneLike = entry is Entry.LaneTab ||
            entry is Entry.HiddenGuestTab
        if (c in setOf("find", "desktop", "close") &&
            entry !is Entry.UserTab)
            return Decision(false,
                if (c == "close")
                    "${chipLabel(entry)} band nahi hota bhai — " +
                        "login session isi me zinda hai. " +
                        "Tumhare tab par wapas jao, ye peeche zinda rahega."
                else "${chipLabel(entry)} par ye control nahi chalta bhai.")
        if (c !in setOf("back", "forward", "reload", "url",
                "find", "desktop", "close"))
            return if (entry is Entry.UserTab) Decision(true, "")
            else Decision(false,
                "${chipLabel(entry)} par ye control nahi chalta bhai.")
        if (automationRunning && laneLike)
            return Decision(false,
                "Jarvis ${chipLabel(entry)} me kaam kar raha hai bhai — " +
                    "abhi ye dabane se kaam bigdega. " +
                    "STOP dabao ya khatm hone do.")
        if (automationRunning && entry is Entry.UserTab)
            return Decision(true,
                "Tumne control liya — Jarvis ka kaam is tab par ruk gaya.",
                pauseAutomation = true)
        return Decision(true, "")
    }

    /** Controls route table: lane par kya chale, kya band-sach. */
    fun controlAllowed(entry: Entry, control: String): Boolean =
        controlDecision(entry, control).allowed

    /** Band karne ka faisla — lane/hidden/task × se kabhi nahi. */
    fun closeDecision(entry: Entry): Decision =
        if (rulesFor(entry).closeAllowed) Decision(true, "")
        else Decision(false,
            "${chipLabel(entry)} band nahi hoga bhai — " +
                when (entry) {
                    is Entry.TaskTab -> "usme Jarvis ka kaam chal raha hai."
                    is Entry.HiddenGuestTab -> "ye chhupa guest kaam hai."
                    else -> "login session isi me zinda hai."
                })

    /** Cap par evict faisla — lane/hidden kabhi nahi, chahe
     * cap full ho; caller sach bolke rukega, lane nahi maregi. */
    fun evictDecision(entry: Entry): Decision =
        if (rulesFor(entry).evictAllowed) Decision(true, "")
        else Decision(false,
            "Saare tab band hain bhai, par ${chipLabel(entry)} " +
                "hata nahi sakta — session zinda rakhna hai. " +
                "Ek Tumhara tab band karke phir try karo.")

    /** Persist faisla — lane/hidden disk par record nahi
     * (restart par login tab banke na uthe, guest sach rahe). */
    fun persistDecision(entry: Entry): Decision =
        if (rulesFor(entry).persistAllowed) Decision(true, "")
        else Decision(false,
            "${chipLabel(entry)} save nahi hota — restart par " +
                "wahi profile me phir banega.")

    /**
     * Renderer-crash recovery faisla: naya WebView WAHI profile
     * par (guest crash ke baad login profile par banna guest
     * suraksha todta hai — purana recreate default login par
     * banata tha). Lane ka crashed URL provider se bahar ho
     * to restore nahi. Loop-bound: [recentRecoveries] limit
     * paar to roko + sach.
     */
    data class CrashRecovery(
        val recreate: Boolean,
        val profile: String,
        val restoreUrl: String?,
        val sach: String,
    )

    fun crashRecovery(
        entry: Entry, crashedUrl: String,
        recentRecoveries: Int, limit: Int = 2,
    ): CrashRecovery {
        val profile = profileFor(entry)
        if (recentRecoveries >= limit)
            return CrashRecovery(false, profile, null,
                "${chipLabel(entry)} baar-baar crash ho raha hai bhai — " +
                    "loop rok diya. Thodi der baad phir kholo, " +
                    "login session cookie me zinda hai.")
        val restore = crashedUrl.trim().takeIf {
            it.isNotBlank() && navigateDecision(entry, it).allowed
        }
        return CrashRecovery(true, profile, restore,
            "${chipLabel(entry)} crash ho gaya tha — " +
                "wahi ${if (profile == GUEST_PROFILE) "guest (bina login)" else "login"} " +
                "profile me phir banaya" +
                if (restore != null) ", page wapas khola."
                else ", page restore nahi hua (link is tab ke liye nahi tha).")
    }

    /**
     * Profile-fail sach UI line: chaha profile na lage to
     * jhootha "login session ek jagah" kabhi nahi. Guest fail
     * = suraksha sach alag se (guest alag nahi raha).
     */
    fun profileFailSachLine(
        chahaProfile: String, asalProfile: String,
        multiProfileSupported: Boolean,
    ): String = when {
        chahaProfile == asalProfile && multiProfileSupported ->
            if (chahaProfile == GUEST_PROFILE)
                "Guest tab bina login ke hai — tumhari pehchan isme nahi jati."
            else "Login session ek hi jagah hai — sab login tab wahi session."
        !multiProfileSupported && chahaProfile == GUEST_PROFILE ->
            "Is phone par alag profile nahi banta bhai — " +
                "isliye guest kaam roka gaya hai suraksha ke " +
                "liye (login jar par guest kabhi nahi chalega)."
        !multiProfileSupported ->
            "Is phone par ek hi jar hai bhai — login session " +
                "yahi rehta hai, guest kaam is par nahi chalega."
        chahaProfile == GUEST_PROFILE ->
            "Guest profile nahi laga bhai — ye tab asal me " +
                "'$asalProfile' profile par hai, bina-login ka " +
                "bharosa mat karo. Kaam roka gaya hai suraksha ke liye."
        else ->
            "Login profile nahi laga bhai — tab roka gaya " +
                "hai taaki signin session alag jar me na " +
                "bikhre. Dobara kholo; phir bhi aaye to " +
                "WebView update jaancho."
    }

    const val PARTIAL =
        "2.3.7 checker-fix: router faisle BrowserScreen/" +
        "OwnLaneEngine/JobEngine teeno me wire (controls " +
        "borrowed lane par, chip-row stripModel render, " +
        "profile-fail line, guest profile fail = tab/lane/job " +
        "roka, popup child navigate guard). Partial naam se: " +
        "top lane Row + strip chip dono (pehli baar lane " +
        "kholna Row se), closeTab TaskTab internal guard " +
        "nahi, borrowed crash par chip dobara tap, lane " +
        "navigate par URL bar user tab ka dikha sakta hai, " +
        "HUD mini asal lane bitmap, Projects preview " +
        "dedicated tab. Terminal alag profile partial nahi " +
        "— suraksha-faisla hai."
}
