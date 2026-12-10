package com.jarvis.autonomous.browser

import java.io.File

/**
 * 1.50.0-PRO (vc 115) — Browser agent P2: headless upload via a
 * PRE-STAGED file (plan §3, §8 P2(f)). The one browser action that
 * still needed the foreground was upload: a WebView on the
 * application context cannot launch a system picker
 * (JarvisJobEngine `needs_foreground`).
 *
 * The fix does NOT add a picker to the background — it removes the
 * need for one. The file must ALREADY exist in the staging area
 * before the job runs (the user placed it there, or an earlier
 * `download` step saved it there). The job then answers the page's
 * file chooser with that file directly — no picker, no foreground.
 *
 * CONSENT BOUNDARY (this is the safety story, read it before
 * widening the roots): staging IS the consent. The agent can only
 * stage a file that is already inside an allowlisted root
 * ([DEFAULT_ROOT_RELATIVE] under the public Downloads dir — the
 * same dir Jarvis's own `download` steps write to). An absolute
 * path outside the roots, a `..` traversal out of the roots, a
 * disallowed type, or a file over [MAX_BYTES] is refused with a
 * named reason — never silently resolved to something else. The
 * agent cannot stage the user's photos, documents, or any file
 * outside the staging area, so it cannot upload a file the user
 * did not put (or have Jarvis download) there.
 *
 * Pure except java.io.File (JVM-safe) — harness-tested with temp
 * dirs. The engine (CI-gated) resolves the roots from the
 * Context and turns a staged file into a FileProvider Uri.
 */
object HeadlessUploadPolicy {

    /** Max staged file: 25 MiB (form uploads above this are a foreground job). */
    const val MAX_BYTES: Long = 25L * 1024 * 1024

    /** The staging area, relative to the public Downloads dir. */
    const val DEFAULT_ROOT_RELATIVE: String = "Jarvis"

    /** Extension → MIME. Anything not listed is refused. */
    val ALLOWED_EXTENSIONS: Map<String, String> = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "pdf" to "application/pdf",
        "txt" to "text/plain",
        "csv" to "text/csv",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "mp4" to "video/mp4",
        "mp3" to "audio/mpeg"
    )

    data class StagedFile(
        val canonicalPath: String,
        val name: String,
        val mimeType: String,
        val sizeBytes: Long
    )

    data class StageResult(val file: StagedFile?, val reason: String?) {
        val ok: Boolean get() = file != null
    }

    /**
     * Validate [fileArg] against [allowedRoots] (canonical dir
     * paths). A bare name resolves under the FIRST root; an
     * absolute path must already sit under one of the roots.
     * Returns the staged descriptor, or a failure with the exact
     * reason (missing / outside staging / too big / bad type).
     */
    fun stage(fileArg: String, allowedRoots: List<String>, maxBytes: Long = MAX_BYTES): StageResult {
        val arg = fileArg.trim()
        if (arg.isEmpty()) return StageResult(null, "file missing — stage_upload needs a file name or path")
        if (allowedRoots.isEmpty()) return StageResult(null, "no staging root configured")
        val roots = allowedRoots.map { File(it).canonicalFile }
        val candidate = if (File(arg).isAbsolute) File(arg) else File(roots[0], arg)
        val canonical = runCatching { candidate.canonicalFile }.getOrNull()
            ?: return StageResult(null, "file path resolve nahi hua: $arg")
        val inside = roots.any { root ->
            canonical.path == root.path || canonical.path.startsWith(root.path + File.separator)
        }
        if (!inside) {
            return StageResult(null, "file staging area ke bahar hai — sirf Downloads/Jarvis ki file upload hoti hai")
        }
        if (!canonical.isFile) return StageResult(null, "file nahi mili: ${canonical.name}")
        val size = canonical.length()
        if (size > maxBytes) {
            return StageResult(null, "file bahut badi hai (${size / (1024 * 1024)} MiB > ${maxBytes / (1024 * 1024)} MiB)")
        }
        val ext = canonical.name.substringAfterLast('.', "").lowercase()
        val mime = ALLOWED_EXTENSIONS[ext]
            ?: return StageResult(null, "file type allowed nahi hai (.$ext) — image/pdf/doc ya text file chahiye")
        return StageResult(StagedFile(canonical.path, canonical.name, mime, size), null)
    }
}
