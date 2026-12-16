package com.jarvis.autonomous.data

/**
 * 2.1.0 — SDK (Brain) se pura project: multi-file code bundle
 * fetch/parse + continuation, READ context-pack, patch edit,
 * manifest/import, SQL gate, preview console-error fix loop
 * policy, repair-jaal (F-15) niyam. Pure Kotlin, JVM-tested.
 *
 * Bundle dhacha (Brain jawab):
 *   ===FILE: path===
 *   <pura content>
 *   ===FILE: backend/schema.sql===
 *   <sql>
 *   ===END===
 * Kata jawab (END nahi) = continuation mango, aadha project
 * kabhi "done" nahi.
 */
object ProjectBundle2100 {

    data class Bundle(
        val files: Map<String, String>,
        val patches: List<Patch>,
        val complete: Boolean,
        val rejected: List<String>
    )

    data class Patch(val path: String, val oldText: String, val newText: String)

    private val FILE_RE = Regex("""(?m)^===FILE:\s*(.+?)\s*===\s*$""")
    private val PATCH_RE = Regex("""(?m)^===PATCH:\s*(.+?)\s*===\s*$""")

    /** Surakshit relative path? Traversal/.env/hidden bahar. */
    fun safePath(raw: String): String? {
        val p = raw.trim().replace('\\', '/').trimStart('/')
        if (p.isBlank() || p.contains("..") || p.contains("//")) return null
        val parts = p.split('/')
        if (parts.any { it.isBlank() || it.startsWith(".") }) return null
        if (parts.last().lowercase() in setOf(".env", "credentials.json")) return null
        if (!p.matches(Regex("""[A-Za-z0-9._\-/]+"""))) return null
        return p
    }

    fun parse(raw: String): Bundle {
        val complete = raw.contains("===END===")
        val body = raw.substringBefore("===END===")
        val files = LinkedHashMap<String, String>()
        val patches = mutableListOf<Patch>()
        val rejected = mutableListOf<String>()
        // File blocks.
        val marks = FILE_RE.findAll(body).toList()
        for ((i, m) in marks.withIndex()) {
            val pathRaw = m.groupValues[1]
            val start = m.range.last + 1
            var end = if (i + 1 < marks.size) marks[i + 1].range.first else body.length
            val patchAt = PATCH_RE.find(body, start)?.range?.first
            if (patchAt != null && patchAt < end) end = patchAt
            val content = body.substring(start, end).trim('\n', '\r')
            val path = safePath(pathRaw)
            if (path == null) { rejected.add(pathRaw); continue }
            if (content.isBlank()) { rejected.add("$path (khaali)"); continue }
            files[path] = content
        }
        // Patch blocks: ---OLD--- ... ---NEW--- ...
        val pmarks = PATCH_RE.findAll(body).toList()
        for ((i, m) in pmarks.withIndex()) {
            val pathRaw = m.groupValues[1]
            val start = m.range.last + 1
            val end = if (i + 1 < pmarks.size) pmarks[i + 1].range.first else body.length
            val seg = body.substring(start, end)
            val oldPart = seg.substringAfter("---OLD---", "")
                .substringBefore("---NEW---").trim('\n', '\r')
            val newPart = seg.substringAfter("---NEW---", "").trim('\n', '\r')
            val path = safePath(pathRaw)
            if (path == null || oldPart.isEmpty()) { rejected.add(pathRaw); continue }
            patches.add(Patch(path, oldPart, newPart))
        }
        return Bundle(files, patches, complete, rejected)
    }

    fun needsContinuation(b: Bundle): Boolean =
        !b.complete || (b.files.isEmpty() && b.patches.isEmpty())

    fun continuationPrompt(b: Bundle): String =
        "Tumhara pichla code jawab kata hua aaya (===END=== nahi mila). " +
            "Jo file mil chuki hain: ${b.files.keys.joinToString(", ").ifBlank { "koi nahi" }}. " +
            "Wahi se aage bhejo, pehle wala dohrao mat. Har file " +
            "===FILE: path=== se shuru karo aur aakhir me ===END=== " +
            "zaroor likho. Aadha file mat chhodo."

    /** Ek jagah prompting: spec + maujooda code context-pack. */
    fun bundlePrompt(goal: String, existing: Map<String, String>): String =
        buildString {
            append("Tum Jarvis ke project builder ho. Kaam: ")
            append(goal.trim()).append("\n")
            append("PURA code ek bundle me do, is dhache me:\n")
            append("===FILE: index.html===\n<pura content>\n")
            append("===FILE: style.css===\n<pura content>\n")
            append("===FILE: script.js===\n<pura content>\n")
            append("Har page alag file, data data/items.json, backend ")
            append("backend/server.js + backend/schema.sql + backend/api.md ")
            append("agar data save chahiye. SQL bhi file ke roop me do.\n")
            append("Chhota badlav ho to pura file dobara mat bhejo — ")
            append("===PATCH: path=== phir ---OLD--- purani line(s) ")
            append("---NEW--- nayi line(s) do.\n")
            append("Aakhir me ===END=== zaroor. Aadha/kata code kabhi nahi; ")
            append("lamba ho to file kram se pura karke END likho.\n")
            append("Personal number/address invent mat karo. Secret/key ")
            append("code me kabhi mat likho. Har button/form kaam kare, ")
            append("mobile design, real content, placeholder nahi.\n")
            if (existing.isNotEmpty()) {
                append("Maujooda project file (READ — yaad se mat likho, ")
                append("inhi ko badlo):\n")
                for ((path, content) in existing) {
                    append("===FILE: ").append(path).append("===\n")
                    append(content.take(12000)).append("\n")
                }
            }
        }

    /** Patch exact ek jagah lage tabhi; warna null (saaf fail). */
    fun applyPatch(content: String, oldText: String, newText: String): String? {
        if (oldText.isEmpty()) return null
        val first = content.indexOf(oldText)
        if (first < 0) return null
        if (content.indexOf(oldText, first + 1) >= 0) return null
        return content.replace(oldText, newText)
    }

    fun sqlIssues(sql: String): List<String> {
        val issues = mutableListOf<String>()
        val up = sql.uppercase()
        if (Regex("""\bDROP\s+(TABLE|DATABASE)\b""").containsMatchIn(up))
            issues.add("DROP hai — bina user gate ke SQL nahi chalega")
        if (Regex("""\bTRUNCATE\b""").containsMatchIn(up))
            issues.add("TRUNCATE hai — bina user gate ke nahi chalega")
        if (Regex("""\bDELETE\s+FROM\b(?![^;]*\bWHERE\b)""").containsMatchIn(up))
            issues.add("WHERE bina DELETE hai — pura data udega")
        if (sql.isNotBlank() && !up.contains("CREATE TABLE") &&
            !up.contains("ALTER TABLE") && !up.contains("INSERT INTO"))
            issues.add("SQL me CREATE/ALTER/INSERT kuch nahi — schema adhura hai")
        return issues
    }

    fun detectType(paths: Collection<String>): String = when {
        paths.any { it.endsWith(".kt") || it == "AndroidManifest.xml" } -> "android"
        paths.any { it.endsWith(".py") } -> "python"
        paths.any { it.endsWith(".html") } -> "website"
        paths.any { it.endsWith(".js") || it.endsWith(".ts") } -> "api"
        else -> "project"
    }

    fun manifestJson(name: String, paths: Collection<String>): String {
        val files = paths.sorted().joinToString(",") { "\"$it\"" }
        return "{\"name\":\"${name.replace("\"", "")}\"," +
            "\"type\":\"${detectType(paths)}\",\"files\":[$files]," +
            "\"builder\":\"jarvis-2.1.0\"}"
    }

    /** Import: bahar ke project file list ko surakshit chhanto. */
    fun importable(paths: Collection<String>): Pair<List<String>, List<String>> {
        val ok = mutableListOf<String>(); val no = mutableListOf<String>()
        for (p in paths) {
            val s = safePath(p)
            if (s == null || s.endsWith(".apk") || s.endsWith(".exe")) no.add(p)
            else ok.add(s)
        }
        return ok to no
    }

    /**
     * F-15 repair-jaal niyam: build beech me (isCompleted=false)
     * missing file aam baat hai (agle Kaam me banegi) — repair
     * mat chalao. Khaali file turant gadbadi hai. Final par
     * kuch bhi bacha ho to repair.
     */
    fun shouldRepair(
        isCompleted: Boolean,
        missing: List<String>,
        empty: List<String>,
        invalid: List<String>
    ): Boolean {
        if (empty.isNotEmpty()) return true
        if (!isCompleted) return false
        return missing.isNotEmpty() || invalid.isNotEmpty()
    }

    /** Preview console/network error -> fix prompt (3 chakkar seema). */
    fun consoleFixPrompt(
        errors: List<String>,
        files: Map<String, String>,
        round: Int
    ): String? {
        if (errors.isEmpty() || round > 3) return null
        return buildString {
            append("Project preview me ye gadbadi aayi (chakkar $round/3):\n")
            errors.take(10).forEach { append("- ").append(it.take(300)).append("\n") }
            append("Gadbadi samjho, jad pakdo, sirf badli file/patch bundle ")
            append("dhache (===FILE:/===PATCH: ... ===END===) me do.\n")
            append(bundlePrompt("upar wali gadbadi theek karo", files))
        }
    }

    /** Console message asal error hai ya shor? */
    fun isConsoleError(level: String, message: String): Boolean {
        val m = message.lowercase()
        if (level.equals("ERROR", true)) return true
        return listOf("uncaught", "typeerror", "referenceerror",
            "syntaxerror", "failed to load resource", "404")
            .any { it in m }
    }
}
