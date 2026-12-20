package com.jarvis.autonomous.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.BaseColumns
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import java.io.File

/**
 * Jarvis Projects — a tiny on-device website/app builder store.
 *
 * SINGLE SOURCE OF TRUTH (fixed 2026-11-02, builder audit S7):
 * The app's external files dir (`.../JarvisProjects/<project>/`) is the
 * ONLY place project files are ever READ from — by the editor, by the
 * preview server, and by validation. The MediaStore export to
 * Documents/JarvisProjects/<project>/ is a WRITE-ONLY copy for user
 * visibility in the Files app; it is NEVER read back. Before this fix
 * the two copies could silently disagree (a failed/stale Documents
 * export, a delete that left the Documents copy behind) and there was
 * no code path that could tell which copy was current. Now there is
 * exactly one read path: [projectFile] + [readFileStatus] / [readFile],
 * and both the editor and the preview server go through it.
 *
 * Rules the user asked for, enforced here:
 * - Every project is its OWN folder; nothing is mixed into one folder.
 * - Files are saved automatically on every write (no "save" step the
 *   user can forget).
 * - The working copy lives in the app's external files dir (always
 *   writable, used by the localhost preview server).
 * - Every write is ALSO exported to Documents/JarvisProjects/<project>/
 *   via MediaStore, so the user can open the real folder in the Files
 *   app without any special permission or card/server.
 * - Preview is served by the built-in ServerSocket server on 127.0.0.1 only (never exposed
 *   to the network) and rendered in the app's WebView, so a website
 *   Jarvis builds is viewable instantly at a localhost link.
 *
 * Stack (all free, open-source, serverless, no account):
 * - HTML + CSS + JavaScript, plain files (no build step, no bundler).
 * - Plain java.net ServerSocket for the localhost server (no dependency).
 * - WebView (built into Android) for preview.
 */
object ProjectStore {

    data class Project(val name: String, val files: List<String>)

    /** Result of a project-file read that distinguishes the three cases
     *  the old `readFile` collapsed into one blank string: a real file
     *  with content, a missing file, and an existing-but-empty file.
     *  The editor must NEVER show a blank editor for Missing/Empty —
     *  it shows an explicit error state instead. */
    sealed interface FileRead {
        data class Ok(val content: String) : FileRead
        data object Missing : FileRead
        data object Empty : FileRead
    }

    /** Validation result for a built project (used by the engine's
     *  build-summary step — see INTEGRATION_NOTES_Builder.md §6).
     *  B-M7: [invalidRefs] are references that are ERRORS by form, not
     *  by absence — leading-slash (absolute) references, which the old
     *  code silently stripped to a relative name and then "found". */
    data class ProjectValidation(
        val ok: Boolean,
        val missingFiles: List<String>,
        val emptyFiles: List<String>,
        val referencedFiles: List<String>,
        val invalidRefs: List<String> = emptyList()
    )

    fun rootDir(context: Context): File =
        // C-B14: getExternalFilesDir() can return null (unmounted /
        // adopted storage) — File(null, …) would NPE. Fall back to
        // the app-private files dir instead of crashing.
        File(context.getExternalFilesDir(null) ?: context.filesDir, "JarvisProjects").apply { mkdirs() }

    /** Canonical project-name form. Every caller (store, editor,
     *  LLM parsing, engine) MUST go through this one function — the
     *  old editor-side regex copy differed (no trailing-dash trim,
     *  no 60-char cap, no blank fallback), so the editor could select
     *  a name that matched no listed project and show only the
     *  index.html chip.
     *  B-M5: "." and ".." map to the fallback, never to themselves —
     *  a project dir literally named "." would BE the projects root
     *  and ".." would escape it. */
    fun sanitizeProjectName(name: String): String {
        val clean = name.trim().replace(Regex("[^A-Za-z0-9._-]+"), "-").trim('-')
        if (clean == "." || clean == "..") return "jarvis-project"
        // 2.1.0 F-20: .hidden naam list se gum hota tha.
        val noDot = clean.trimStart('.')
        if (noDot.isBlank()) return "jarvis-project"
        return noDot.ifBlank { "jarvis-project" }.take(60)
    }

    /** B-M5: raw names the UI must refuse outright, before any
     *  sanitising fallback could quietly rename them. */
    fun isRejectedProjectName(rawName: String): Boolean {
        val trimmed = rawName.trim()
        return trimmed == "." || trimmed == ".."
    }

    /** Canonical file-name form, or null when the name is unsafe.
     *  Keeps simple sub-paths ("pages/about.html") so multi-page
     *  builds work, but rejects absolute paths, backslashes-as-escape
     *  tricks and any ".." segment (directory traversal on write). */
    fun sanitizeFileName(raw: String): String? {
        var name = raw.trim().replace('\\', '/')
        while (name.startsWith("/")) name = name.drop(1)
        while (name.startsWith("./")) name = name.drop(2)
        if (name.isBlank() || name.endsWith("/")) return null
        val segments = name.split("/").filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        if (segments.any { it == ".." || it == "." }) return null
        if (segments.any { !it.matches(Regex("[A-Za-z0-9._-]+")) }) return null
        // 2.1.0 F-20: .env/secret file project me kabhi nahi.
        if (segments.any { it.startsWith(".") }) return null
        if (segments.last().lowercase() in
            setOf(".env", "credentials.json", "id_rsa")) return null
        return segments.joinToString("/")
    }

    fun projectDir(context: Context, name: String): File =
        File(rootDir(context), sanitizeProjectName(name)).apply { mkdirs() }

    /** B-S1: the same path WITHOUT mkdirs — for read paths (the
     *  preview server) that must never create a phantom project just
     *  because somebody requested its URL. */
    fun projectDirNoCreate(context: Context, name: String): File =
        File(rootDir(context), sanitizeProjectName(name))

    /** True when a folder with this sanitised name already exists.
     *  Uses the no-create path, so the check itself creates nothing. */
    fun projectExists(context: Context, sanitizedName: String): Boolean =
        projectDirNoCreate(context, sanitizedName).isDirectory

    /** B-M5: when a raw name normalises onto an existing folder, the
     *  caller must not overwrite that folder — this returns the first
     *  free "<name>-2", "<name>-3", … form instead. */
    fun uniqueProjectName(context: Context, rawName: String): String {
        val base = sanitizeProjectName(rawName)
        if (!projectExists(context, base)) return base
        var suffix = 2
        while (true) {
            // Truncate the STEM, never the suffix — a 60-char base
            // plus "-2" truncated to 60 chars would equal the base
            // itself and loop forever.
            val stemLength = (60 - suffix.toString().length - 1).coerceAtLeast(1)
            val candidate = "${base.take(stemLength)}-$suffix"
            if (!projectExists(context, candidate)) return candidate
            suffix++
        }
    }

    /**
     * THE single read path. Returns the canonical working-copy file
     * for [project]/[fileName], or null when the file name is unsafe.
     * The preview server and the editor both resolve files through
     * this function (the server additionally checks canonical
     * containment before serving). Never resolve a project file by
     * hand-building a File anywhere else.
     */
    fun projectFile(context: Context, project: String, fileName: String): File? {
        val safe = sanitizeFileName(fileName) ?: return null
        return File(projectDir(context, project), safe)
    }

    fun listProjects(context: Context): List<Project> {
        val root = rootDir(context)
        return (root.listFiles()?.filter { it.isDirectory } ?: emptyList())
            .filter { !it.name.startsWith(".") }
            .sortedBy { it.name.lowercase() }
            .map { dir ->
                // All files, including nested pages, as paths relative
                // to the project dir — the old top-level-only listing
                // hid every nested file from the editor chips.
                val files = dir.walkTopDown()
                    .filter { it.isFile }
                    .map { it.relativeTo(dir).path.replace('\\', '/') }
                    .sorted()
                    .toList()
                Project(name = dir.name, files = files)
            }
    }

    /**
     * Create (or re-build) a project. Old bug: when the project dir
     * already existed, this wrote NOTHING — a re-build, or a
     * CREATE_PROJECT for an existing name, silently dropped the new
     * index.html and the user kept seeing the old site.
     * New semantics: a caller-supplied index.html ALWAYS overwrites
     * index.html; default style.css/script.js are written ONLY when
     * missing, so a re-build never clobbers custom CSS/JS. A bare
     * create (null index) on an existing project leaves it untouched.
     */
    fun createProject(context: Context, rawName: String, indexHtml: String?): File {
        val dir = projectDir(context, rawName)
        val name = dir.name
        if (!indexHtml.isNullOrBlank()) {
            writeFile(context, name, "index.html", indexHtml)
        } else if (dir.listFiles().isNullOrEmpty()) {
            writeFile(context, name, "index.html", websiteTemplate(name))
        }
        if (!File(dir, "style.css").exists()) {
            writeFile(context, name, "style.css", defaultCss())
        }
        if (!File(dir, "script.js").exists()) {
            writeFile(context, name, "script.js", defaultJs(name))
        }
        // 1.4.20 (item 4): a bare "Create Website Project" tap also
        // starts from the checklist shape — the fetch-with-fallback
        // template JS fetches data/items.json, so that file must
        // exist or the new fetch-target rule would fail the bare
        // template itself; the backend files ship as the
        // full-stack contract (real files, previewable as text,
        // NOT executed on the phone). Only-if-missing, like
        // style.css/script.js above — a re-build never clobbers
        // custom backend/data content.
        if (!File(dir, "data/items.json").exists()) {
            writeFile(context, name, "data/items.json", seedJson())
        }
        if (!File(dir, "backend/server.js").exists()) {
            writeFile(context, name, "backend/server.js", backendServerJs(name))
        }
        if (!File(dir, "backend/schema.sql").exists()) {
            writeFile(context, name, "backend/schema.sql", backendSchemaSql())
        }
        if (!File(dir, "backend/seed.json").exists()) {
            writeFile(context, name, "backend/seed.json", seedJson())
        }
        if (!File(dir, "backend/README.md").exists()) {
            writeFile(context, name, "backend/README.md", backendReadme(name))
        }
        // 2.1.0 F-19: api.md README me tha par banta nahi tha.
        if (!File(dir, "backend/api.md").exists()) {
            writeFile(context, name, "backend/api.md", backendApiMd(name))
        }
        // 2.1.0: project manifest (type + file list).
        runCatching {
            val files = listProjects(context)
                .firstOrNull { it.name == name }?.files ?: emptyList()
            writeFile(context, name, "project.json",
                ProjectBundle2100.manifestJson(name, files))
        }.onFailure {
            JarvisStateRepository.addDiagnostic(
                "website", "MANIFEST_FAIL", "project.json nahi bana: ${it.message}")
        }
        recordLastTouched(context, name)
        return dir
    }

    /** Single read path for content. Missing and empty are NOT the
     *  same as a blank file — callers that show content to the user
     *  must use [readFileStatus]; this compat wrapper keeps the old
     *  "" contract for callers that only need a best-effort string. */
    fun readFile(context: Context, project: String, fileName: String): String =
        when (val r = readFileStatus(context, project, fileName)) {
            is FileRead.Ok -> r.content
            else -> ""
        }

    fun readFileStatus(context: Context, project: String, fileName: String): FileRead {
        val file = projectFile(context, project, fileName) ?: return FileRead.Missing
        if (!file.exists() || !file.isFile) return FileRead.Missing
        val content = runCatching { file.readText() }.getOrNull() ?: return FileRead.Missing
        return if (content.isBlank()) FileRead.Empty else FileRead.Ok(content)
    }

    /** Result of a write that keeps the working copy and the
     *  Documents export distinct (B-M6): a working-copy success with a
     *  failed export must NEVER be reported as "export ho gaya". */
    data class WriteResult(
        val workingOk: Boolean,
        val exportOk: Boolean
    )

    /**
     * Saves to the working copy (source of truth) AND exports to
     * Documents (write-only copy, best effort). Returns false when
     * the file name is unsafe or the working-copy write failed —
     * callers must surface that instead of claiming "Saved".
     * B-L6: a blank write is refused for EVERY file, not just the
     * three template files — a blank LLM/editor output must never
     * silently wipe a good file (validation is the second guard;
     * this is the first). Callers that intentionally create a new
     * empty file must write a placeholder comment instead.
     */
    fun writeFile(context: Context, project: String, fileName: String, content: String): Boolean =
        writeFileDetailed(context, project, fileName, content).workingOk

    fun writeFileDetailed(context: Context, project: String, fileName: String, content: String): WriteResult {
        val safe = sanitizeFileName(fileName) ?: return WriteResult(false, false)
        if (content.isBlank()) {
            return WriteResult(false, false)
        }
        // 2.1.0 F-20: size cap — bahut badi file preview maregi.
        if (content.length > 2_000_000) {
            JarvisStateRepository.addDiagnostic(
                "website", "FILE_TOO_BIG",
                "$safe bahut badi hai (${content.length / 1024}KB) — nahi likhi")
            return WriteResult(false, false)
        }
        val dir = projectDir(context, project)
        val file = File(dir, safe)
        // 1.80.0: keep the previous version before any overwrite so
        // a bad edit/rebuild is always undoable (throttled: one
        // snapshot per burst of writes, not one per file).
        if (file.exists() && file.readText() != content) snapshotProject(context, dir.name)
        file.parentFile?.mkdirs()
        // Atomic write: pehle temp, phir rename — crash beech me
        // aadhi file nahi bachegi.
        val ok = runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp-jarvis")
            tmp.writeText(content)
            if (!tmp.renameTo(file)) { file.writeText(content); tmp.delete() }
        }.onFailure {
            JarvisStateRepository.addDiagnostic(
                "website", "WRITE_FAIL", "$safe likhna fail: ${it.message}")
        }.isSuccess
        if (!ok) return WriteResult(false, false)
        val exported = exportToDocuments(context, dir.name, safe, content)
        recordLastTouched(context, dir.name)
        return WriteResult(true, exported)
    }

    fun deleteProject(context: Context, project: String): Boolean {
        val name = sanitizeProjectName(project)
        val deleted = projectDir(context, name).deleteRecursively()
        // B-M6: a failed working-copy delete must NOT claim success
        // and must NOT delete the Documents copy — the UI checks this
        // Boolean, and the Documents copy is the user's visible backup
        // of a project that (per this return) still exists.
        if (!deleted) return false
        // Best effort: remove the Documents copy too, otherwise the
        // user keeps seeing a deleted project in the Files app.
        runCatching {
            val resolver = context.contentResolver
            val relativePath = "${Environment.DIRECTORY_DOCUMENTS}/JarvisProjects/$name/"
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            resolver.query(
                collection,
                arrayOf(BaseColumns._ID),
                "${MediaColumns.RELATIVE_PATH}=?",
                arrayOf(relativePath),
                null
            )?.use { cursor ->
                val ids = mutableListOf<Long>()
                while (cursor.moveToNext()) ids.add(cursor.getLong(0))
                ids.forEach { id ->
                    runCatching {
                        resolver.delete(Uri.withAppendedPath(collection, id.toString()), null, null)
                    }
                }
            }
        }
        return deleted
    }

    fun localhostUrl(project: String, port: Int = 8080): String =
        "http://127.0.0.1:$port/${sanitizeProjectName(project)}/"

    // ---- Most-recently-touched project (voice-modify resolution) ----

    private fun lastTouchedFile(context: Context): File =
        File(rootDir(context), ".last-project")

    private fun recordLastTouched(context: Context, sanitizedName: String) {
        runCatching { lastTouchedFile(context).writeText(sanitizedName) }
    }

    /** The project Jarvis touched most recently, or null. The engine
     *  uses this to resolve a bare voice edit ("is button ka rang
     *  badal do") with no project name — see
     *  INTEGRATION_NOTES_Builder.md §5. Never a user-visible file:
     *  it lives in the app-private root, not inside any project dir,
     *  so it never appears as a project file chip. */
    fun lastTouchedProject(context: Context): String? {
        val name = runCatching { lastTouchedFile(context).readText().trim() }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        return if (File(rootDir(context), sanitizeProjectName(name)).isDirectory) {
            sanitizeProjectName(name)
        } else {
            null
        }
    }

    // ---- Build validation (engine build-summary step) ----


    /** CSS url(...) references, same skipping rules as HTML refs. */
    private fun referencedCssUrls(css: String): List<String> {
        val regex = Regex("""url\(\s*["']?([^"')]+)["']?\s*\)""")
        return regex.findAll(css)
            .map { it.groupValues[1].substringBefore("?").substringBefore("#").trim() }
            .filter {
                it.isNotBlank() && !it.startsWith("http://") && !it.startsWith("https://") &&
                    !it.startsWith("//") && !it.startsWith("data:")
            }
            .distinct()
            .toList()
    }

    /**
     * Resolves one raw reference against the directory of the file
     * that contains it. Returns the project-relative path, or null
     * when the reference is invalid by form. B-M7 rules:
     * - a leading "/" reference is an ERROR (absolute path — never
     *   silently stripped to a relative name, which used to make a
     *   broken link validate as "found");
     * - ".." segments are resolved lexically and may climb to the
     *   project root, but never above it (escaping the root is an
     *   error, not a silent clamp);
     * - backslashes are path separators, never escapes.
     */
    private fun resolveReference(fileDir: String, rawRef: String): String? {
        if (rawRef.startsWith("/")) return null
        val base = if (fileDir.isEmpty()) emptyList() else fileDir.split("/")
        val out = base.toMutableList()
        for (segment in rawRef.replace('\\', '/').split("/")) {
            when (segment) {
                "", "." -> Unit
                ".." -> {
                    if (out.isEmpty()) return null
                    out.removeAt(out.lastIndex)
                }
                else -> {
                    if (!segment.matches(Regex("[A-Za-z0-9._-]+"))) return null
                    out.add(segment)
                }
            }
        }
        if (out.isEmpty()) return null
        return out.joinToString("/")
    }

    /** Validates a built project against the source of truth:
     *  index.html exists and is non-empty, and EVERY HTML file's
     *  references (plus every CSS file's url() references) resolve
     *  relative to THAT file's directory and point at an existing,
     *  non-empty file. The old code checked only index.html's refs
     *  and resolved them all against the project root, so a nested
     *  page's "style.css" (really pages/style.css) validated against
     *  the wrong file, and a missing nested asset passed silently. */
    fun validateProject(context: Context, project: String, qualityGate: Boolean = true): ProjectValidation {
        val name = sanitizeProjectName(project)
        val missing = mutableListOf<String>()
        val empty = mutableListOf<String>()
        val invalid = mutableListOf<String>()
        val referenced = mutableListOf<String>()
        val index = readFileStatus(context, name, "index.html")
        if (index is FileRead.Missing) missing.add("index.html")
        if (index is FileRead.Empty) empty.add("index.html")
        // Every HTML file in the project, including nested pages.
        val htmlFiles = listProjects(context)
            .firstOrNull { it.name == name }?.files
            ?.filter { it.lowercase().endsWith(".html") || it.lowercase().endsWith(".htm") }
            ?: emptyList()
        val htmlRegex = Regex("""(?:href|src)\s*=\s*["']([^"']+)["']""")
        for (htmlFile in htmlFiles) {
            val content = when (val read = readFileStatus(context, name, htmlFile)) {
                is FileRead.Ok -> read.content
                else -> continue
            }
            val fileDir = htmlFile.substringBeforeLast("/", "")
                .takeIf { htmlFile.contains("/") } ?: ""
            val refs = htmlRegex.findAll(content)
                .map { it.groupValues[1].substringBefore("?").substringBefore("#").trim() }
                .filter {
                    it.isNotBlank() && !it.startsWith("http://") && !it.startsWith("https://") &&
                        !it.startsWith("//") && !it.startsWith("data:")
                }
            for (raw in refs) {
                val resolved = resolveReference(fileDir, raw)
                if (resolved == null) {
                    invalid.add("$htmlFile -> $raw (absolute ya project se bahar ka path)")
                    continue
                }
                referenced.add(resolved)
                when (readFileStatus(context, name, resolved)) {
                    is FileRead.Missing -> missing.add("$htmlFile -> $resolved")
                    is FileRead.Empty -> empty.add("$htmlFile -> $resolved")
                    is FileRead.Ok -> Unit
                }
            }
        }
        // 1.4.20 (item 4) rules 4, 5, 6, 8. Single-file projects
        // (exactly one HTML file and no style.css/script.js files —
        // the self-contained build) skip ONLY rule 4 (nav): the
        // reduced checklist for them is items 5+6+7, and a lone
        // page has no other top-level page to link. Rules 5, 6
        // and 8 still apply to every project.
        val allProjectFiles = listProjects(context)
            .firstOrNull { it.name == name }?.files
            ?: emptyList()
        val isSingleFile = htmlFiles.size == 1 &&
            allProjectFiles.none { it == "style.css" || it == "script.js" }
        // Rule 5: viewport meta tag on EVERY page.
        val viewportRegex = Regex("""<meta\s+[^>]*name\s*=\s*["']viewport["']""", RegexOption.IGNORE_CASE)
        for (htmlFile in htmlFiles) {
            val content = when (val read = readFileStatus(context, name, htmlFile)) {
                is FileRead.Ok -> read.content
                else -> continue
            }
            if (!viewportRegex.containsMatchIn(content)) {
                invalid.add("$htmlFile -> viewport meta tag nahi hai (har page me viewport chahiye)")
            }
        }
        // Rule 4: shared nav on every page, linking every
        // top-level page. Top-level pages are the root .html files;
        // nested pages link them with relative paths (../index.html
        // resolves through resolveReference, same as other refs).
        if (!isSingleFile) {
            val topLevelPages = htmlFiles.filter { !it.contains("/") }
            val navRegex = Regex("""<nav[^>]*>(.*?)</nav>""", RegexOption.DOT_MATCHES_ALL)
            for (htmlFile in htmlFiles) {
                val content = when (val read = readFileStatus(context, name, htmlFile)) {
                    is FileRead.Ok -> read.content
                    else -> continue
                }
                val navMatch = navRegex.find(content)
                if (navMatch == null) {
                    invalid.add("$htmlFile -> nav nahi hai (har page me shared nav chahiye)")
                    continue
                }
                val fileDir = htmlFile.substringBeforeLast("/", "")
                    .takeIf { htmlFile.contains("/") } ?: ""
                val navHrefs = htmlRegex.findAll(navMatch.groupValues[1])
                    .map { it.groupValues[1].substringBefore("?").substringBefore("#").trim() }
                    .filter {
                        it.isNotBlank() && !it.startsWith("http://") && !it.startsWith("https://") &&
                            !it.startsWith("//") && !it.startsWith("data:")
                    }
                val navResolved = mutableSetOf<String>()
                for (raw in navHrefs) {
                    val resolved = resolveReference(fileDir, raw)
                    if (resolved == null) {
                        invalid.add("$htmlFile -> nav link $raw (absolute ya project se bahar ka path)")
                        continue
                    }
                    navResolved.add(resolved)
                    when (readFileStatus(context, name, resolved)) {
                        is FileRead.Missing -> missing.add("$htmlFile nav -> $resolved")
                        is FileRead.Empty -> empty.add("$htmlFile nav -> $resolved")
                        is FileRead.Ok -> Unit
                    }
                }
                for (page in topLevelPages) {
                    if (page !in navResolved) {
                        invalid.add("$htmlFile -> nav me $page ka link nahi hai")
                    }
                }
            }
        }
        // Rule 6: every fetch() has a fallback — .catch, or a
        // try/catch pair (word-boundary match, so "country" never
        // counts as "try"). Checked for every .js file AND for
        // inline <script> blocks in HTML files (the single-file
        // shape has no .js file at all).
        fun fetchFallbackOk(js: String): Boolean {
            if (!js.contains("fetch(")) return true
            if (js.contains(".catch(")) return true
            val hasTry = Regex("""\btry\b""").containsMatchIn(js)
            val hasCatch = Regex("""\bcatch\b""").containsMatchIn(js)
            return hasTry && hasCatch
        }
        val jsFiles = allProjectFiles.filter { it.lowercase().endsWith(".js") }
        for (jsFile in jsFiles) {
            val content = when (val read = readFileStatus(context, name, jsFile)) {
                is FileRead.Ok -> read.content
                else -> continue
            }
            if (!fetchFallbackOk(content)) {
                invalid.add("$jsFile -> fetch() ka fallback (catch) nahi hai")
            }
        }
        val inlineScriptRegex = Regex(
            """<script(?![^>]*\bsrc\s*=)[^>]*>(.*?)</script>""",
            RegexOption.DOT_MATCHES_ALL
        )
        for (htmlFile in htmlFiles) {
            val content = when (val read = readFileStatus(context, name, htmlFile)) {
                is FileRead.Ok -> read.content
                else -> continue
            }
            for (block in inlineScriptRegex.findAll(content)) {
                if (!fetchFallbackOk(block.groupValues[1])) {
                    invalid.add("$htmlFile -> inline script me fetch() ka fallback (catch) nahi hai")
                }
            }
        }
        // Rule 8: every JS fetch("...") target resolves to an
        // existing non-empty project file (same directory rule as
        // href/src and CSS url()). Only quoted-literal targets are
        // scannable; variable targets are skipped, never guessed.
        val fetchRegex = Regex("""fetch\(\s*["']([^"']+)["']""")
        for (jsFile in jsFiles) {
            val content = when (val read = readFileStatus(context, name, jsFile)) {
                is FileRead.Ok -> read.content
                else -> continue
            }
            val fileDir = jsFile.substringBeforeLast("/", "")
                .takeIf { jsFile.contains("/") } ?: ""
            for (match in fetchRegex.findAll(content)) {
                val raw = match.groupValues[1].substringBefore("?").substringBefore("#").trim()
                if (raw.isBlank() || raw.startsWith("http://") || raw.startsWith("https://") ||
                    raw.startsWith("//") || raw.startsWith("data:")
                ) {
                    continue
                }
                val resolved = resolveReference(fileDir, raw)
                if (resolved == null) {
                    invalid.add("$jsFile -> fetch $raw (absolute ya project se bahar ka path)")
                    continue
                }
                referenced.add(resolved)
                when (readFileStatus(context, name, resolved)) {
                    is FileRead.Missing -> missing.add("$jsFile fetch -> $resolved")
                    is FileRead.Empty -> empty.add("$jsFile fetch -> $resolved")
                    is FileRead.Ok -> Unit
                }
            }
        }
        // Every CSS file's url(...) references, same directory rule.
        val cssFiles = listProjects(context)
            .firstOrNull { it.name == name }?.files
            ?.filter { it.lowercase().endsWith(".css") }
            ?: emptyList()
        for (cssFile in cssFiles) {
            val content = when (val read = readFileStatus(context, name, cssFile)) {
                is FileRead.Ok -> read.content
                else -> continue
            }
            val fileDir = cssFile.substringBeforeLast("/", "")
                .takeIf { cssFile.contains("/") } ?: ""
            for (raw in referencedCssUrls(content)) {
                val resolved = resolveReference(fileDir, raw)
                if (resolved == null) {
                    invalid.add("$cssFile -> $raw (absolute ya project se bahar ka path)")
                    continue
                }
                referenced.add(resolved)
                when (readFileStatus(context, name, resolved)) {
                    is FileRead.Missing -> missing.add("$cssFile -> $resolved")
                    is FileRead.Empty -> empty.add("$cssFile -> $resolved")
                    is FileRead.Ok -> Unit
                }
            }
        }
        // 1.80.0 (vc145): design/content quality gate — a bland or
        // placeholder page no longer earns "validation OK" on the
        // build path. Preview passes qualityGate=false: looking at
        // an old site is never blocked by design taste.
        if (qualityGate && index is FileRead.Ok) {
            val fileMap = allProjectFiles.associateWith { readFile(context, name, it) }
                .filterValues { it.isNotBlank() }
            WebsiteQuality.qualityIssues(fileMap).forEach { invalid.add("quality: $it") }
            // 1.98.0-PRO (vc163): completeness + preview proof —
            // duplicate id, unclosed tag, dead control, unbalanced
            // JS/CSS, bundle me bacha local ref = "done" nahi.
            val q1980 = ProjectQuality1980.check(fileMap)
            q1980.issues.forEach { invalid.add("quality1980: $it") }
        }
        return ProjectValidation(
            ok = missing.isEmpty() && empty.isEmpty() && invalid.isEmpty(),
            missingFiles = missing.distinct(),
            emptyFiles = empty.distinct(),
            referencedFiles = referenced.distinct(),
            invalidRefs = invalid.distinct()
        )
    }

    /** Default content for a file the user adds from the editor, so a
     *  new file never opens as a blank editor with no clue. */
    fun defaultFileContent(fileName: String, project: String): String = when (sanitizeFileName(fileName)) {
        "index.html" -> websiteTemplate(sanitizeProjectName(project))
        "style.css" -> defaultCss()
        "script.js" -> defaultJs(sanitizeProjectName(project))
        else -> ""
    }

    // ---- Documents export via MediaStore (user-visible folder, WRITE-ONLY) ----

    /**
     * B-M6: mirrors subdirectories — a working-copy file at
     * "pages/about.html" exports to Documents/JarvisProjects/<project>/
     * pages/ with DISPLAY_NAME "about.html" (leaf only). The old code
     * put the whole "pages/about.html" string in DISPLAY_NAME under a
     * flat folder, so nested files landed with a broken name and no
     * subfolder. Returns true only when the export actually landed;
     * callers surface a false here instead of claiming "export ho gaya".
     */
    private fun exportToDocuments(
        context: Context,
        project: String,
        fileName: String,
        content: String
    ): Boolean {
        return runCatching {
            val leaf = fileName.substringAfterLast("/")
            val subDir = fileName.substringBeforeLast("/", "")
                .takeIf { fileName.contains("/") } ?: ""
            val relativePath =
                "${Environment.DIRECTORY_DOCUMENTS}/JarvisProjects/${sanitizeProjectName(project)}/" +
                    if (subDir.isNotEmpty()) "$subDir/" else ""
            val resolver = context.contentResolver
            val collection =
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            // Find an existing file with this leaf name in this folder, if any.
            var existing: Uri? = null
            resolver.query(
                collection,
                arrayOf(BaseColumns._ID),
                "${MediaColumns.DISPLAY_NAME}=? AND ${MediaColumns.RELATIVE_PATH}=?",
                arrayOf(leaf, relativePath),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    existing = Uri.withAppendedPath(collection, id.toString())
                }
            }
            val uri = existing ?: run {
                val values = ContentValues().apply {
                    put(MediaColumns.DISPLAY_NAME, leaf)
                    put(MediaColumns.MIME_TYPE, mimeFor(fileName))
                    put(MediaColumns.RELATIVE_PATH, relativePath)
                }
                resolver.insert(collection, values)
            } ?: return false
            var written = false
            resolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                written = true
            }
            written
        }.getOrDefault(false)
    }

    private fun mimeFor(fileName: String): String {
        // B-L11: case-insensitive, plus the types the old map missed.
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".html") || lower.endsWith(".htm") -> "text/html"
            lower.endsWith(".css") -> "text/css"
            lower.endsWith(".js") || lower.endsWith(".mjs") -> "application/javascript"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".avif") -> "image/avif"
            lower.endsWith(".svg") -> "image/svg+xml"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".pdf") -> "application/pdf"
            else -> "text/plain"
        }
    }

    // ---- 1.80.0: versions, share export, auto-preview signal ----

    @Volatile private var lastSnapshotAt: Long = 0L

    private fun versionsDir(context: Context, project: String): File =
        File(File(rootDir(context), ".versions"), sanitizeProjectName(project))

    /** Snapshot the whole project (outside the project dir, so it
     *  never pollutes file chips/validation). Throttled to one per
     *  60s per process — a build burst keeps the pre-build state. */
    fun snapshotProject(context: Context, project: String): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastSnapshotAt < 60_000L) return false
        val src = projectDirNoCreate(context, project)
        if (!src.isDirectory) return false
        val dest = File(versionsDir(context, project), "v$now")
        val ok = runCatching {
            src.walkTopDown().filter { it.isFile }.forEach { f ->
                val t = File(dest, f.relativeTo(src).path)
                t.parentFile?.mkdirs(); f.copyTo(t, overwrite = true)
            }
            true
        }.getOrDefault(false)
        if (ok) {
            lastSnapshotAt = now
            // Keep the newest 5 versions only.
            versionsDir(context, project).listFiles()
                ?.filter { it.isDirectory }?.sortedByDescending { it.name }
                ?.drop(5)?.forEach { it.deleteRecursively() }
        }
        return ok
    }

    fun versionCount(context: Context, project: String): Int =
        versionsDir(context, project).listFiles()?.count { it.isDirectory } ?: 0

    /** Restore the newest snapshot (snapshotting current first, so
     *  restore itself is undoable). */
    fun restoreLatestVersion(context: Context, project: String): Boolean {
        val latest = versionsDir(context, project).listFiles()
            ?.filter { it.isDirectory }?.maxByOrNull { it.name } ?: return false
        lastSnapshotAt = 0L
        snapshotProject(context, project)
        val dest = projectDir(context, project)
        var ok = true
        latest.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(latest).path.replace('\\', '/')
            if (!writeFile(context, project, rel, f.readText())) ok = false
        }
        recordLastTouched(context, dest.name)
        return ok
    }

    /** One self-contained HTML file (CSS+JS inlined) in cacheDir,
     *  ready for the share sheet. Null when there is no index. */
    fun exportSingleHtml(context: Context, project: String): File? {
        val name = sanitizeProjectName(project)
        val files = listProjects(context).firstOrNull { it.name == name }?.files ?: return null
        val map = files.associateWith { readFile(context, name, it) }.filterValues { it.isNotBlank() }
        val html = WebsiteQuality.bundleSingleHtml(map) ?: return null
        val dir = File(context.cacheDir, "website-share").apply { mkdirs() }
        val out = File(dir, "$name.html")
        return runCatching { out.writeText(html); out }.getOrNull()
    }

    /** Auto-preview signal: engine sets it when a build verifies;
     *  MainActivity switches to Projects, ProjectsScreen opens the
     *  preview. Consumed once. */
    // 2.3.2 idle poll band: signal StateFlow hai, UI collect
    // karegi — 700ms while(true) loop khatm (idle fetch 0).
    private val _pendingPreviewFlow =
        kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val pendingPreviewFlow:
        kotlinx.coroutines.flow.StateFlow<String?> =
        _pendingPreviewFlow
    val pendingPreviewProject: String?
        get() = _pendingPreviewFlow.value
    fun requestPreview(project: String) {
        _pendingPreviewFlow.value = sanitizeProjectName(project)
    }
    fun consumePendingPreview(): String? {
        val p = _pendingPreviewFlow.value
        _pendingPreviewFlow.value = null
        return p
    }

    // ---- Default website template (1.80.0 design system) ----

    fun websiteTemplate(title: String): String = """
        <!DOCTYPE html>
        <html lang="hi">
        <head>
          <meta charset="UTF-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0">
          <meta name="description" content="$title — Jarvis se bani website, phone par preview ke saath.">
          <title>$title</title>
          <link rel="stylesheet" href="style.css">
        </head>
        <body>
          <nav class="nav"><a class="logo" href="index.html">$title</a><span class="nav-links"><a href="#about">About</a><a href="#features">Features</a><a class="btn btn-small" href="#contact">Sampark</a></span></nav>
          <header class="hero">
            <h1>$title</h1>
            <p class="lead">Aapki website taiyaar hai — Jarvis ko bolo kya badalna hai, design aur content waisa hi ho jayega.</p>
            <p><a class="btn" href="#features">Dekho kya-kya hai</a> <button class="btn btn-ghost" id="helloBtn" type="button">Hello bolo</button></p>
            <p id="helloMsg" class="msg" role="status"></p>
          </header>
          <main class="container">
            <section class="card" id="about"><h2>About</h2><p>Ye section aapke business/kaam ki kahani ke liye hai. Jarvis se bolo — "about me ye likho" — aur ye turant badal jayega.</p></section>
            <section class="card" id="features"><h2>Features</h2><div class="grid"><div class="tile"><h3>Mobile-first</h3><p>Phone par perfect, badi screen par bhi saaf.</p></div><div class="tile"><h3>Turant preview</h3><p>Har badlav ke baad preview khud khulta hai.</p></div><div class="tile"><h3>Ek file share</h3><p>Share HTML se poori site ek file me bhejo.</p></div></div></section>
            <section class="card" id="contact"><h2>Sampark karein</h2><p>Call ya WhatsApp par sampark karein — number Jarvis ko batao to yahan jud jayega.</p></section>
          </main>
          <footer class="footer">$title — Jarvis ke saath bani website</footer>
          <script src="script.js"></script>
        </body>
        </html>
    """.trimIndent()

    private fun defaultCss(): String = """
        :root { --bg:#0f172a; --surface:#ffffff; --ink:#172033; --muted:#5b6b82; --brand:#6d28d9; --brand-ink:#ffffff; --radius:18px; --space:20px; }
        * { box-sizing:border-box; }
        body { margin:0; font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif; background:#f4f6fb; color:var(--ink); line-height:1.6; }
        .nav { position:sticky; top:0; z-index:10; display:flex; justify-content:space-between; align-items:center; gap:12px; padding:14px var(--space); background:rgba(255,255,255,.9); backdrop-filter:blur(10px); border-bottom:1px solid #e5e9f2; }
        .logo { font-weight:800; color:var(--ink); text-decoration:none; }
        .nav-links a { color:var(--muted); text-decoration:none; margin-left:16px; font-weight:600; }
        .hero { padding:64px var(--space); text-align:center; color:#fff; background:linear-gradient(135deg,var(--bg),var(--brand)); }
        .hero h1 { margin:0 0 12px; font-size:clamp(30px,6vw,52px); line-height:1.15; }
        .lead { max-width:640px; margin:0 auto 24px; opacity:.92; font-size:clamp(16px,2.5vw,19px); }
        .btn { display:inline-block; padding:13px 26px; border:0; border-radius:999px; background:var(--brand); color:var(--brand-ink); font-size:16px; font-weight:700; text-decoration:none; cursor:pointer; }
        .hero .btn { background:#fff; color:var(--brand); }
        .btn-ghost { background:transparent; color:#fff; border:2px solid rgba(255,255,255,.7); }
        .btn-small { padding:8px 16px; font-size:14px; color:var(--brand-ink) !important; }
        .msg { min-height:24px; font-weight:600; }
        .container { max-width:1100px; margin:0 auto; padding:28px var(--space); display:grid; gap:20px; }
        .card { background:var(--surface); border-radius:var(--radius); padding:26px; box-shadow:0 8px 30px rgba(15,23,42,.07); }
        .grid { display:grid; grid-template-columns:repeat(3,1fr); gap:16px; }
        .tile { background:#f4f6fb; border-radius:14px; padding:18px; }
        .footer { text-align:center; padding:28px var(--space); color:var(--muted); }
        a:focus-visible, button:focus-visible { outline:3px solid var(--brand); outline-offset:2px; }
        @media (max-width:640px) { .grid { grid-template-columns:1fr; } .hero { padding:40px 16px; } .nav-links a { margin-left:10px; } }
    """.trimIndent()

    private fun defaultJs(title: String): String = """
        var items = [{ name: 'Pehli cheez' }, { name: 'Doosri cheez' }];
        document.getElementById('helloBtn').addEventListener('click', function () {
          document.getElementById('helloMsg').textContent = 'Hello! "$title" chal rahi hai — ' + items.length + ' items taiyaar hain.';
        });
        fetch('data/items.json')
          .then(function (response) { return response.json(); })
          .then(function (data) { if (data && data.length) { items = data; } })
          .catch(function () { /* embedded fallback data already hai — page khaali nahi hoga */ });
    """.trimIndent()

    // ---- 1.4.20 (item 4): full-stack template files ----
    // The backend files are REAL, previewable files for deployment
    // elsewhere — the phone preview server is static-only and never
    // executes them. server.js deliberately contains no fetch()
    // call, so the validator's fetch-target scan never misreads
    // server-side code as a frontend fetch. No dollar signs appear
    // in any template, so Kotlin interpolation cannot mangle them.

    /** Seed data — written verbatim to BOTH backend/seed.json and
     *  data/items.json, so the preview-time data source IS the seed. */
    private fun seedJson(): String = """
        [
          { "id": 1, "name": "Pehli cheez", "detail": "Jarvis se badal sakte ho" },
          { "id": 2, "name": "Doosra item", "detail": "Is data ko builder se badalwa sakte ho" }
        ]
    """.trimIndent()

    private fun backendApiMd(title: String): String = """
        # $title — Backend API

        Ye API contract hai: endpoints, request aur response shape, plain language me.
        Ye code phone par NAHI chalta — deployment ke liye hai (backend/README.md dekho).

        ## GET /api/items
        Sab items ki list deta hai.
        Response: JSON array — har item me id (number), name (string), detail (string).

        ## GET /api/items/:id
        Ek item deta hai (id ke hisaab se).
        Response: ek item object, ya nahi mila to 404 with {"error": "not found"}.

        ## POST /api/items
        Naya item banata hai.
        Request: JSON body {"name": string, "detail": string}.
        Response: bana hua item object (nayi id ke saath).
    """.trimIndent()

    private fun backendServerJs(title: String): String = """
        // $title — framework-free Node-style handler (generated file).
        // NOT executed on the phone: the preview server is static-only.
        // Deploy this file on a Node server elsewhere; it implements
        // exactly the endpoints in backend/api.md against backend/schema.sql.
        var http = require('http');
        var items = require('./seed.json');
        function sendJson(res, status, obj) {
          res.writeHead(status, { 'Content-Type': 'application/json' });
          res.end(JSON.stringify(obj));
        }
        function handleRequest(req, res) {
          if (req.method === 'GET' && req.url === '/api/items') {
            sendJson(res, 200, items);
            return;
          }
          if (req.method === 'GET' && req.url.indexOf('/api/items/') === 0) {
            var id = parseInt(req.url.split('/').pop(), 10);
            var found = null;
            for (var i = 0; i < items.length; i++) {
              if (items[i].id === id) { found = items[i]; }
            }
            if (found) { sendJson(res, 200, found); } else { sendJson(res, 404, { error: 'not found' }); }
            return;
          }
          if (req.method === 'POST' && req.url === '/api/items') {
            var body = '';
            req.on('data', function (chunk) { body += chunk; });
            req.on('end', function () {
              var parsed;
              try { parsed = JSON.parse(body || '{}'); }
              catch (e) { sendJson(res, 400, { error: 'galat JSON' }); return; }
              if (!parsed.name) { sendJson(res, 400, { error: 'name chahiye' }); return; }
              var maxId = 0;
              for (var j = 0; j < items.length; j++) { if (items[j].id > maxId) maxId = items[j].id; }
              var created = { id: maxId + 1, name: parsed.name || '', detail: parsed.detail || '' };
              items.push(created);
              sendJson(res, 201, created);
            });
            return;
          }
          sendJson(res, 404, { error: 'not found' });
        }
        http.createServer(handleRequest).listen(3000);
    """.trimIndent()

    private fun backendSchemaSql(): String = """
        CREATE TABLE items (
          id INTEGER PRIMARY KEY,
          name TEXT NOT NULL,
          detail TEXT
        );
    """.trimIndent()

    private fun backendReadme(title: String): String = """
        # $title — Backend

        Backend code is for deployment elsewhere, not run on the phone.

        Files (previewable as text from the editor):
        - api.md — endpoint list (method, path, request/response shape).
        - server.js — framework-free Node-style handlers for those endpoints.
        - schema.sql — database tables and columns.
        - seed.json — real sample rows; data/items.json is its verbatim copy,
          served by the localhost preview as the preview-time data source.

        Phone preview me frontend sirf data/items.json fetch karta hai — koi
        remote backend nahi chalta.
    """.trimIndent()
}
