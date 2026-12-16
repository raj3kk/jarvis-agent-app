package com.jarvis.autonomous.data

/**
 * 1.98.0-PRO (vc163) — page/state recovery. Pure Kotlin, JVM-tested.
 *
 * Root (Phase0): selectedTab / chat section / draft / project choice
 * were `remember`-only, so process death or an app restart dropped
 * the user on Command with the draft gone, and Back exited the app
 * from every section. This object owns the snapshot shape and the
 * restore decision; MainActivity/ProjectsScreen only persist and
 * apply it. A sensitive draft (OTP/password/PIN-shaped) is NEVER
 * saved — recovery must not become a credential store.
 */
object PageState1980 {

    const val MAX_BACK_STACK = 12

    /**
     * 2.0.9 startup crash jad: Brain Test (30) saved tab hone par
     * app khulte hi wahi section restore hota tha — SDK browser
     * container reparent + lane garam startup ke pehle pal me,
     * crash loop ("khulte hi band"). Ye section startup par
     * KABHI restore nahi hoga; user drawer se khud kholega.
     */
    val NEVER_RESTORE_TABS: Set<Int> = setOf(30)
    const val MAX_DRAFT_CHARS = 2000
    const val FRESH_MS = 7L * 24 * 60 * 60 * 1000

    data class Snapshot(
        val tab: Int = 0,
        val backStack: List<Int> = emptyList(),
        val chatSectionId: String = "",
        val draft: String = "",
        val projectName: String = "",
        val projectFile: String = "index.html",
        val updatedAtMs: Long = 0L
    )

    private val sensitiveDraft = listOf(
        Regex("""(?i)\b(otp|password|passwd|pwd|pin|cvv|secret|token)\b\s*[:=]?\s*\S+"""),
        Regex("""(?i)\b(otp|one[- ]time (code|password))\b[^0-9]{0,24}\d{4,8}\b"""),
        Regex("""\b\d{4,8}\b.*(?i)\b(otp|code)\b"""),
        Regex("""(?i)(api[_-]?key|access[_-]?token|private[_-]?key)\s*[:=]"""),
        Regex("""\b(?:\d[ -]?){13,19}\b""")
    )

    /** A draft that looks like a credential is dropped, never saved. */
    fun safeDraft(raw: String): String {
        val t = raw.take(MAX_DRAFT_CHARS)
        if (t.isBlank()) return ""
        if (sensitiveDraft.any { it.containsMatchIn(t) }) return ""
        return t
    }

    /** Clean a stack: valid tabs only, no consecutive dupes, capped. */
    fun sanitizeStack(stack: List<Int>, validTabs: Set<Int>, current: Int): List<Int> {
        val out = mutableListOf<Int>()
        for (t in stack) {
            if (t !in validTabs) continue
            if (out.lastOrNull() == t) continue
            out.add(t)
        }
        while (out.lastOrNull() == current) out.removeAt(out.lastIndex)
        return out.takeLast(MAX_BACK_STACK)
    }

    /** Push [from] when navigating to [to] (same-tab nav is a no-op). */
    fun push(stack: List<Int>, from: Int, to: Int, validTabs: Set<Int>): List<Int> {
        if (from == to || from !in validTabs || to !in validTabs) {
            return sanitizeStack(stack, validTabs, to)
        }
        return sanitizeStack(stack + from, validTabs, to)
    }

    /** Back: previous tab + remaining stack, or null = let app exit. */
    fun back(stack: List<Int>, current: Int, validTabs: Set<Int>): Pair<Int, List<Int>>? {
        val clean = sanitizeStack(stack, validTabs, current)
        if (clean.isNotEmpty()) return clean.last() to clean.dropLast(1)
        if (current != 0 && 0 in validTabs) return 0 to emptyList()
        return null
    }

    /**
     * Where a fresh process should land. Priority: an explicit tab
     * request (notification/overlay) > a pending project preview >
     * a fresh, valid snapshot > home. Stale or invalid never lands
     * the user somewhere wrong.
     */
    fun restoreTab(
        snapshot: Snapshot?,
        validTabs: Set<Int>,
        nowMs: Long,
        explicitTab: Int? = null,
        pendingPreview: Boolean = false,
        projectsTab: Int = 4
    ): Int {
        if (explicitTab != null && explicitTab in validTabs) return explicitTab
        if (pendingPreview && projectsTab in validTabs) return projectsTab
        val s = snapshot ?: return 0
        if (s.tab !in validTabs) return 0
        if (s.tab in NEVER_RESTORE_TABS) return 0
        if (s.updatedAtMs <= 0L || nowMs - s.updatedAtMs > FRESH_MS) return 0
        if (nowMs < s.updatedAtMs - 60_000L) return 0
        return s.tab
    }

    // ---- encode/decode (delimited, escaped; no JSON dep in pure) ----

    private fun esc(s: String): String = s
        .replace("\\", "\\\\").replace("|", "\\p")
        .replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    fun encode(s: Snapshot): String = listOf(
        "v1", s.tab.toString(),
        s.backStack.joinToString(","),
        esc(s.chatSectionId), esc(safeDraft(s.draft)),
        esc(s.projectName), esc(s.projectFile.ifBlank { "index.html" }),
        s.updatedAtMs.toString()
    ).joinToString("|")

    fun decode(raw: String?): Snapshot? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split("|")
        if (parts.size != 8 || parts[0] != "v1") return null
        val tab = parts[1].toIntOrNull() ?: return null
        val stack = parts[2].split(",").mapNotNull { it.trim().toIntOrNull() }
        val ts = parts[7].toLongOrNull() ?: return null
        return Snapshot(
            tab = tab,
            backStack = stack.takeLast(MAX_BACK_STACK),
            chatSectionId = unesc(parts[3]),
            draft = safeDraft(unesc(parts[4])),
            projectName = unesc(parts[5]),
            projectFile = unesc(parts[6]).ifBlank { "index.html" },
            updatedAtMs = ts
        )
    }

    /** Strip credential-shaped query params before a URL is saved. */
    fun safeUrl(raw: String): String {
        val q = raw.indexOf('?')
        if (q < 0) return raw.substringBefore('#')
        val base = raw.substring(0, q)
        val query = raw.substring(q + 1).substringBefore('#')
        val kept = query.split('&').filter { pair ->
            val key = pair.substringBefore('=').lowercase()
            key.isNotBlank() && listOf(
                "token", "otp", "password", "passwd", "pin", "key",
                "secret", "auth", "session", "code"
            ).none { key.contains(it) }
        }
        return if (kept.isEmpty()) base else base + "?" + kept.joinToString("&")
    }
}
