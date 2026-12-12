package com.jarvis.autonomous.agent

import java.util.Locale

/**
 * 1.97.0-PRO (vc162) — browser evidence write-back (1.93 caveat).
 *
 * The gap: ActiveTask1910.evidenceUrl was never written. The
 * browser agent tracked currentUrl into its Work-tab record,
 * but the active task never learned it — so "kya hua" always
 * answered "confirm nahi hua", the OTP step always re-opened
 * the page, and the claim-gate never had saboot to allow a
 * truthful page claim.
 *
 * This is the write-back rule, pure and JVM-tested. The engine
 * calls it from the saveAgentRecord choke (every browser-agent
 * record carries currentUrl), so DONE/PARKED/FAILED/RUNNING all
 * write back through one gate:
 *  - only a fresh active task (TTL) accepts evidence;
 *  - only the task's own host (or a subdomain) counts — another
 *    site's page is never this task's saboot;
 *  - only http/https; about:blank and search-engine pages are
 *    not evidence of the task page;
 *  - query + fragment are stripped before storing, so a token
 *    or OTP in the URL can never leak into chat/prefs;
 *  - the step advances open-page -> method once the page is
 *    verified open (otp-entry is never downgraded).
 */
object EvidenceWriteBack1970 {

    /** Host of an http/https URL, lowercased, www. stripped; else null. */
    fun hostOf(url: String): String? {
        val lower = url.trim().lowercase(Locale.ROOT)
        val rest = when {
            lower.startsWith("https://") -> lower.removePrefix("https://")
            lower.startsWith("http://") -> lower.removePrefix("http://")
            else -> return null
        }
        val host = rest.substringBefore('/').substringBefore('?')
            .substringBefore('#').substringBefore(':')
            .removePrefix("www.")
        return host.takeIf { it.contains('.') && it.none { c -> c.isWhitespace() } }
    }

    /** Origin + path only — query/fragment (tokens) never stored. */
    fun sanitise(url: String): String? {
        val trimmed = url.trim()
        val host = hostOf(trimmed) ?: return null
        val scheme = if (trimmed.lowercase(Locale.ROOT).startsWith("https://")) {
            "https"
        } else {
            "http"
        }
        val afterHost = trimmed.substringAfter("://", "")
            .substringAfter('/', "")
        val path = afterHost.substringBefore('?').substringBefore('#')
            .trim().let { if (it.isBlank()) "" else "/$it" }
        return "$scheme://$host$path"
    }

    private val NOT_EVIDENCE_HOSTS = setOf(
        "google.com", "google.co.in", "bing.com", "duckduckgo.com"
    )

    /** True when [url] can serve as saboot for a task on [taskHost]. */
    fun isEvidenceFor(taskHost: String, url: String): Boolean {
        val host = hostOf(url) ?: return false
        if (host in NOT_EVIDENCE_HOSTS) return false
        val task = taskHost.lowercase(Locale.ROOT).removePrefix("www.")
        return host == task || host.endsWith(".$task")
    }

    /**
     * Write verified page evidence back into [task]. Returns the
     * updated task, or null when the URL is not this task's
     * saboot (caller keeps the old task untouched).
     */
    fun withEvidence(
        task: ActiveTask1910.ActiveTask,
        url: String,
        title: String,
        nowMs: Long
    ): ActiveTask1910.ActiveTask? {
        if (!ActiveTask1910.isFresh(task, nowMs)) return null
        if (!isEvidenceFor(task.host, url)) return null
        val clean = sanitise(url) ?: return null
        return task.copy(
            evidenceUrl = clean,
            evidenceTitle = title.trim().take(120)
                .ifBlank { task.evidenceTitle },
            step = if (task.step == "open-page") "method" else task.step,
            updatedMs = nowMs
        )
    }

    /** A page claim is allowed only with stored saboot. */
    fun claimAllowed(task: ActiveTask1910.ActiveTask?): Boolean =
        task != null && task.evidenceUrl.isNotBlank()
}
