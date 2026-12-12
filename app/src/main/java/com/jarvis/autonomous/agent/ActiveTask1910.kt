package com.jarvis.autonomous.agent

import org.json.JSONObject

/**
 * 1.91.0-PRO (vc156) — task continuity root fix for the
 * 2026-12-12 chat exports (work/CHAT_ANALYSIS_2026-12-12.md).
 *
 * The live failure: "flow99 p login kro <email> email se" was
 * understood for exactly one turn. Then "otp wala se kro" got
 * "OTP wala kya karna hai — login, payment ya kuch aur?",
 * "kro login" got "kahan login karna hai?", the OTP digits got
 * "yeh number kis cheez ka hai?", and "otp h" triggered a resume
 * of an old info task. Root: no durable active-task state ever
 * reached the router — every short follow-up was classified as a
 * fresh utterance and the clarification gate threw a question.
 *
 * This file is the state + the deterministic resolver. Pure
 * Kotlin (org.json only, like ChatSections) — JVM-tested.
 * The engine persists [ActiveTask] in prefs, resolves every user
 * turn against it BEFORE clarification/resume/plan-template, and
 * enriches the goal so the browser agent opens the actual page
 * first and only then talks OTP/password (vault fill, or the
 * user enters OTP on the page — never in chat, SL-15).
 */
object ActiveTask1910 {

    enum class Awaiting { NONE, METHOD_CHOICE, OTP_ENTRY, VAULT_OR_USER_ENTRY, CONFIRM }

    data class ActiveTask(
        val site: String,               // "flow99"
        val host: String,               // "flow99.in"
        val startUrl: String,           // "https://flow99.in"
        val action: String,             // "login" | "setup" | "open"
        val step: String,               // "open-page" | "method" | "otp-entry" | "verify"
        val method: String = "",        // "" | "email" | "otp" | "email-otp" | "password" | "vault"
        val awaiting: Awaiting = Awaiting.NONE,
        val email: String = "",         // user-stated, for THIS site's form only
        val evidenceUrl: String = "",   // last verified page URL ("" = none yet)
        val evidenceTitle: String = "",
        val updatedMs: Long = 0L
    ) {
        fun toJson(): String = JSONObject().apply {
            put("site", site); put("host", host); put("startUrl", startUrl)
            put("action", action); put("step", step); put("method", method)
            put("awaiting", awaiting.name); put("email", email)
            put("evidenceUrl", evidenceUrl); put("evidenceTitle", evidenceTitle)
            put("updatedMs", updatedMs)
        }.toString()

        /** Masked email for chat lines — never echo the full address back. */
        fun emailMasked(): String {
            val at = email.indexOf('@')
            if (at <= 0) return ""
            val name = email.substring(0, at)
            val domain = email.substring(at + 1)
            val head = name.take(2)
            return "$head***@$domain"
        }

        companion object {
            fun fromJson(raw: String?): ActiveTask? {
                if (raw.isNullOrBlank()) return null
                return runCatching {
                    val o = JSONObject(raw)
                    val site = o.optString("site")
                    val host = o.optString("host")
                    if (site.isBlank() || host.isBlank()) return null
                    ActiveTask(
                        site = site, host = host,
                        startUrl = o.optString("startUrl", "https://$host"),
                        action = o.optString("action", "login"),
                        step = o.optString("step", "open-page"),
                        method = o.optString("method"),
                        awaiting = runCatching {
                            Awaiting.valueOf(o.optString("awaiting", "NONE"))
                        }.getOrDefault(Awaiting.NONE),
                        email = o.optString("email"),
                        evidenceUrl = o.optString("evidenceUrl"),
                        evidenceTitle = o.optString("evidenceTitle"),
                        updatedMs = o.optLong("updatedMs", 0L)
                    )
                }.getOrNull()
            }
        }
    }

    /** Active task lives 2h; older = stale, never hijacks a new turn. */
    const val TTL_MS = 2L * 60L * 60L * 1000L

    fun isFresh(task: ActiveTask?, nowMs: Long): Boolean =
        task != null && task.updatedMs > 0L && nowMs - task.updatedMs <= TTL_MS

    sealed class Resolution {
        /** Continue the task: run [goal] through the normal executor. */
        data class Continue(val task: ActiveTask, val goal: String) : Resolution()
        /** Answer deterministically, run nothing (status / OTP-in-chat). */
        data class Reply(val task: ActiveTask, val line: String) : Resolution()
        /** Not this task's turn — normal routing decides. */
        object None : Resolution()
    }

    private val EMAIL_RE = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val DIGITS_ONLY = Regex("""^\d{4,8}$""")

    private fun norm(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N}@. ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun hasLoginWord(n: String): Boolean =
        listOf("login", "log in", "sign in", "signin").any { n.contains(it) } &&
            !n.contains("sign up") && !n.contains("signup")

    private fun methodOf(n: String, previous: String): String = when {
        n.contains("otp") && n.contains("email") -> "email-otp"
        n.contains("otp") -> "otp"
        n.contains("vault") -> "vault"
        n.contains("password") -> "password"
        n.contains("email") -> "email"
        else -> previous
    }

    /**
     * Resolve one user turn against the active task (or start a
     * new login task from the turn itself). The export sequence
     * is the test: login+email → ok → otp wala → login flow99 p →
     * email-otp approve → kya hua → kro login → flow99 → digits →
     * otp h. Every one of those must stay on the SAME task.
     */
    fun resolve(text: String, existing: ActiveTask?, nowMs: Long): Resolution {
        val raw = text.trim()
        if (raw.isEmpty()) return Resolution.None
        val n = norm(raw)
        val email = EMAIL_RE.find(raw)?.value ?: ""
        val fresh = if (isFresh(existing, nowMs)) existing else null

        // Explicit abandon clears the task and routes normally.
        if (fresh != null && n in setOf(
                "chhod do", "chhodo", "band karo login", "login chhod do",
                "cancel login", "rehne do"
            )
        ) return Resolution.None

        // A login turn naming a known site starts/refreshes the task.
        val siteHit = SearchQueryPolicy.knownSiteIn(raw)
        if (hasLoginWord(n) && siteHit != null) {
            val (site, url) = siteHit
            val host = url.removePrefix("https://").removePrefix("http://")
                .removePrefix("www.").substringBefore("/")
            val task = ActiveTask(
                site = site, host = host, startUrl = url,
                action = "login", step = "open-page",
                method = methodOf(n, if (fresh?.site == site) fresh.method else ""),
                awaiting = Awaiting.NONE,
                email = email.ifBlank { if (fresh?.site == site) fresh.email else "" },
                evidenceUrl = if (fresh?.site == site) fresh.evidenceUrl else "",
                evidenceTitle = if (fresh?.site == site) fresh.evidenceTitle else "",
                updatedMs = nowMs
            )
            return Resolution.Continue(task, goalFor(task, raw))
        }
        // Status question about the running task wins over the
        // login-word continue below ("kya hua q login nhi hua"
        // contains "login" but asks, not commands).
        if (fresh != null && listOf(
                "kya hua", "q login nhi", "kyun login nahi", "login nhi hua",
                "login nahi hua", "hua kya", "kitna hua"
            ).any { n.contains(it) }
        ) {
            val where = if (fresh.evidenceUrl.isNotBlank()) {
                "${fresh.host} ka page khula hai (${fresh.evidenceUrl})"
            } else {
                "${fresh.host} ka login page abhi confirm nahi hua hai"
            }
            return Resolution.Reply(
                fresh.copy(updatedMs = nowMs),
                "Bhai, ${fresh.site} login hi chal raha hai — $where. " +
                    "Main wahi se aage badhata hoon; 'kro login' bolo to turant dobara koshish karta hoon."
            )
        }
        // Login turn with no site named but a fresh task: same task.
        if (hasLoginWord(n) && fresh != null) {
            val task = fresh.copy(
                method = methodOf(n, fresh.method),
                email = email.ifBlank { fresh.email },
                step = if (fresh.step == "otp-entry") fresh.step else "open-page",
                updatedMs = nowMs
            )
            return Resolution.Continue(task, goalFor(task, raw))
        }
        if (fresh == null) return Resolution.None

        // OTP digits typed in chat: recognise them as THIS task's
        // OTP step, never echo/store them, send the user to the
        // page (SL-15). The old reply was "yeh number kis cheez
        // ka hai?" — the exact disease.
        if (DIGITS_ONLY.matches(raw.replace(" ", ""))) {
            val task = fresh.copy(
                step = "otp-entry", awaiting = Awaiting.OTP_ENTRY,
                method = if (fresh.method.isBlank()) "otp" else fresh.method,
                updatedMs = nowMs
            )
            return Resolution.Reply(
                task,
                "Bhai, ye ${fresh.site} login ka OTP lag raha hai — chat me mat daalo. " +
                    "${fresh.host} ke login page par khud enter karo, phir bolo 'ho gaya', " +
                    "main wahi se aage badha dunga."
            )
        }
        // "otp h" / "otp aa gaya" — the user HAS the OTP; the step
        // is entry on the page, not a resume of anything else.
        if (n in setOf("otp h", "otp hai", "otp aa gaya", "otp aaya", "otp mil gaya") ||
            (n.contains("otp") && n.split(" ").size <= 4 &&
                listOf("bhejo", "bhej", "send").none { n.contains(it) })
        ) {
            val task = fresh.copy(
                step = "otp-entry", awaiting = Awaiting.OTP_ENTRY,
                method = if (fresh.method.contains("otp")) fresh.method else "otp",
                updatedMs = nowMs
            )
            // If the page was never verified open, opening it IS
            // the next step — continue, don't just lecture.
            return if (task.evidenceUrl.isBlank()) {
                Resolution.Continue(task, goalFor(task, raw))
            } else {
                Resolution.Reply(
                    task,
                    "Bhai, ${fresh.host} ka login page khula hai — OTP wahi page par " +
                        "khud daal do, phir bolo 'ho gaya'."
                )
            }
        }
        // Method choice follow-ups: "otp wala se kro",
        // "email with otp wala se ... i approve", "password se".
        if (n.contains("otp") || n.contains("vault") ||
            (n.contains("password") && n.split(" ").size <= 6)
        ) {
            val task = fresh.copy(
                method = methodOf(n, fresh.method),
                email = email.ifBlank { fresh.email },
                step = "open-page", updatedMs = nowMs
            )
            return Resolution.Continue(task, goalFor(task, raw))
        }
        // Status question about the running task: answer with the
        // task named — never "kis website me login nahi ho raha?"
        if (listOf(
                "kya hua", "q login nhi", "kyun login nahi", "login nhi hua",
                "login nahi hua", "hua kya", "kitna hua"
            ).any { n.contains(it) }
        ) {
            val where = if (fresh.evidenceUrl.isNotBlank()) {
                "${fresh.host} ka page khula hai (${fresh.evidenceUrl})"
            } else {
                "${fresh.host} ka login page abhi confirm nahi hua hai"
            }
            val task = fresh.copy(updatedMs = nowMs)
            return Resolution.Reply(
                task,
                "Bhai, ${fresh.site} login hi chal raha hai — $where. " +
                    "Main wahi se aage badhata hoon; 'kro login' bolo to turant dobara koshish karta hoon."
            )
        }
        // Bare site name / bare ack while a task is fresh = continue it.
        if (n == fresh.site || n == fresh.host ||
            n in setOf("ok", "okay", "haan", "hn", "kro", "karo", "aage badho", "age badho", "i approve", "approve")
        ) {
            val task = fresh.copy(updatedMs = nowMs)
            return Resolution.Continue(task, goalFor(task, raw))
        }
        // Email stated mid-task: attach it and continue.
        if (email.isNotBlank() && n.split(" ").size <= 8) {
            val task = fresh.copy(email = email, updatedMs = nowMs)
            return Resolution.Continue(task, goalFor(task, raw))
        }
        return Resolution.None
    }

    /**
     * The enriched goal the executor/browser agent runs. Order is
     * pinned: actual page first, evidence, THEN method. The old
     * flow lectured about vault/OTP without ever opening a page
     * and claimed "Page khol diya hai" with no evidence.
     */
    fun goalFor(task: ActiveTask, userWords: String): String {
        val methodLine = when (task.method) {
            "otp", "email-otp" ->
                "Method OTP hai: login page par email wala OTP option chuno" +
                    (if (task.email.isNotBlank()) ", email ${task.email} bharo" else "") +
                    ", OTP bhejne wala button dabao, phir RUK jao aur user ko bolo " +
                    "OTP page par khud daale. OTP chat me kabhi mat maango."
            "vault" ->
                "Method vault hai: saved login vault se bharo (auto-login). " +
                    "Vault me na mile to ruk ke batao — password chat me kabhi mat maango."
            "password" ->
                "Method password hai: vault me saved hai to wahi se bharo; nahi hai to " +
                    "page khula chhod ke user ko bolo password page par khud daale. " +
                    "Password chat me kabhi mat maango."
            "email" ->
                "Email se login hai" +
                    (if (task.email.isNotBlank()) " (${task.email})" else "") +
                    ": page par jo method dikhe (OTP/password) wahi use karo; " +
                    "OTP aaye to user page par khud daalega."
            else ->
                "Page par jo login method dikhe (OTP/password/vault) wahi chuno; " +
                    "OTP/password user page par khud daalega ya vault se bharega — " +
                    "chat me kabhi mat maango."
        }
        return "${task.site} (${task.host}) par login karo. User ke shabd: \"$userWords\". " +
            "PEHLE ${task.startUrl} kholo aur wahan se login page/link kholo — signup nahi, login. " +
            "Page khulne ka evidence lo (final URL + title + form fields); evidence mile tabhi " +
            "'page khul gaya' bolo, warna sach batao ki page nahi khula aur ek baar dobara koshish karo. " +
            methodLine +
            " Login ho jaye to evidence (dashboard/account page ka URL+title) ke saath batao."
    }

    /** Real, task-specific plan steps — never the generic skeleton. */
    fun planSteps(task: ActiveTask): List<String> = listOf(
        "${task.startUrl} kholo, login page tak jao (signup nahi)",
        "Page evidence verify karo (URL + title + form fields)",
        when (task.method) {
            "otp", "email-otp" -> "Email bhar ke OTP bhejo, OTP user page par khud daalega"
            "vault" -> "Vault se saved login bharo"
            "password" -> "Vault se bharo, warna user password page par khud daalega"
            else -> "Page par dikha method (OTP/password/vault) use karo"
        },
        "Login evidence (dashboard URL/title) ke saath result batao"
    )

    /**
     * Resume/adhure/queue notices must NEVER hijack an active
     * task or a fresh user turn. Only an explicit resume request
     * with no fresh active task may surface them.
     */
    fun maySurfaceResume(userText: String, task: ActiveTask?, nowMs: Long): Boolean {
        if (isFresh(task, nowMs)) return false
        val n = norm(userText)
        return n.contains("resume") || n.contains("adhure kaam") ||
            n.contains("dobara shuru karo") || n.contains("pichla kaam")
    }
}

/**
 * 1.91.0 browser crash recovery policy (pure): a dead renderer
 * means the WebView itself is dead — loadUrl on it does nothing
 * (the old recovery). The tab's WebView must be destroyed and
 * recreated, then the crashed URL restored ONCE per crash, with
 * a loop bound: max 2 recoveries per tab per 5 minutes; beyond
 * that, stop and tell the user honestly instead of crash-looping.
 */
object BrowserRecovery1910 {
    const val WINDOW_MS = 5L * 60L * 1000L
    const val MAX_RECOVERIES = 2

    fun shouldRecover(recoveryTimesMs: List<Long>, nowMs: Long): Boolean =
        recoveryTimesMs.count { nowMs - it <= WINDOW_MS } < MAX_RECOVERIES

    fun crashLine(recovered: Boolean, url: String): String =
        if (recovered) {
            "Browser ka page crash ho gaya tha — naya page bana ke wahi jagah " +
                "dobara khol di hai${if (url.isNotBlank()) " ($url)" else ""}."
        } else {
            "Browser baar-baar crash ho raha hai is page par — maine ruk ke " +
                "tab band nahi kiya, page dobara kholne ke liye reload dabao."
        }
}
