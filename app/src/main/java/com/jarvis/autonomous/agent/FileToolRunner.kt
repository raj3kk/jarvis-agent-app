package com.jarvis.autonomous.agent

import android.util.Base64
import com.jarvis.autonomous.data.FilePower
import com.jarvis.autonomous.shizuku.ShizukuManager

/**
 * 1.36.16-PRO (vc 98) — the shared files-on-device runner (Audit 1
 * D2 / Audit 3 S3-4). Android-bound (Shizuku shell) — CI-gated,
 * not harness-testable; the pure parts (command building, path
 * safety, output parsing) live in FilePower and are tested there.
 *
 * ONE runner for BOTH paths that touch device files, so the two
 * can never drift:
 *  - the planner actions (FILE_* in DecisionSchema, run by
 *    JarvisAgentEngine.executeDecisionAction), and
 *  - the plan tools (FILE_* in ToolRegistry, run by
 *    AgentPlanExecutor.executeStep).
 *
 * Every function returns a Result<String> whose value is the
 * user-facing line (chat-safe: listings are capped, file reads
 * are capped at 4 KB with a "+N chars aur" tail, never a raw
 * dump). A failure is an honest reason, never a silent success:
 *  - Shizuku not ready → "Shizuku ready nahi hai…"
 *  - blocked path (/data/data of another app, /system as a write
 *    target) → refused before any shell call
 *  - unwritable target (not under /sdcard or /data/local/tmp) →
 *    refused
 *  - unsafe delete (a root/parent dir, the trash itself) → refused
 *  - a file over the 1 MB edit cap → refused
 *
 * SAFETY (same rules as the Files tab):
 *  - writes go through /data/local/tmp staging (base64) → cp →
 *    chmod to the original mode → staging removed → verify by
 *    stat (the size must match); large writes are chunked
 *    (FilePower.chunkBase64) so no single exec() crosses the
 *    Binder ~1 MB limit.
 *  - deletes go to the trash (FilePower.trashMoveCommand, 24 h
 *    undo) — `rm -rf` is NEVER called by this runner.
 *  - installs use `pm install -r` and report the package
 *    manager's own Success/Failure line.
 * The caller (engine gate / plan gate) owns the user
 * confirmation for writes/copies/moves/deletes/installs — this
 * runner never asks, it only executes after the gate allowed it.
 */
object FileToolRunner {

    /** Max chars of a file read returned to the user (the rest is counted, not dumped). */
    const val READ_PREVIEW_CHARS = 4000

    /** Max entries in a listing / search result. */
    const val LIST_MAX_ENTRIES = 50

    // Default exec timeout (ms). Mirrors
    // ShizukuManager.EXEC_TIMEOUT_MS — that const is private, so
    // this runner keeps its own copy at the same value (15 s).
    private const val DEFAULT_EXEC_TIMEOUT_MS = 15_000

    private fun shizukuReady(): Boolean =
        ShizukuManager.state.value is ShizukuManager.ShizukuState.Ready

    private fun notReady(): Result<String> {
        // 1.36.18 (U9): guided restart — open the Shizuku app
        // once (best-effort) so the user lands on its Start
        // button, and say so. The server still needs the user's
        // tap; Jarvis cannot start it.
        val nudged = runCatching { ShizukuManager.nudgeShizukuApp() }.getOrDefault(false)
        val line = if (nudged) {
            "Shizuku ready nahi hai — Shizuku app khol diya hai, usme server start karo, phir dobara bolo."
        } else {
            "Shizuku ready nahi hai — Shizuku app kholo aur server start karo, phir dobara bolo."
        }
        return Result.failure(IllegalStateException(line))
    }

    private suspend fun exec(cmd: String, timeoutMs: Int = DEFAULT_EXEC_TIMEOUT_MS): Result<String> =
        ShizukuManager.exec(cmd, timeoutMs)

    /** List a directory (read-only). */
    suspend fun list(path: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val p = FilePower.normalizePath(path)
        if (p.isBlank()) return Result.failure(IllegalStateException("FILE_LIST path khali hai"))
        val out = exec(FilePower.listCommand(p)).getOrElse {
            return Result.failure(IllegalStateException("Listing nahi khuli: ${it.message ?: "shell error"}"))
        }
        val entries = FilePower.parseLsOutput(out)
        if (entries.isEmpty()) return Result.success("'$p' khali hai — koi file ya folder nahi mila.")
        val shown = entries.take(LIST_MAX_ENTRIES)
        val lines = shown.joinToString("\n") { e ->
            val kind = if (e.isDir) "📁" else "📄"
            "$kind ${e.name} (${formatSize(e.sizeBytes)})"
        }
        val more = if (entries.size > LIST_MAX_ENTRIES) "\n…aur ${entries.size - LIST_MAX_ENTRIES} entries." else ""
        return Result.success("'$p' me ${entries.size} entries:\n$lines$more")
    }

    /**
     * Read a text file (read-only, capped). Files up to 1 MB read
     * whole (as before). Bigger files read in 64 KB windows from
     * [offset] (bytes) — the result names the next offset, so the
     * model/user can read on ("aage padho"). 1.36.18 (U9).
     */
    suspend fun read(path: String, offset: Long = 0L): Result<String> {
        if (!shizukuReady()) return notReady()
        val p = FilePower.normalizePath(path)
        if (p.isBlank()) return Result.failure(IllegalStateException("FILE_READ path khali hai"))
        if (FilePower.isBlockedPath(p)) {
            return Result.failure(IllegalStateException("Ye path padha nahi ja sakta — dusre app ka private data hai."))
        }
        val stat = exec(FilePower.statCommand(p)).getOrNull()?.let { FilePower.parseStat(it) }
            ?: return Result.failure(IllegalStateException("File nahi mili: '$p'"))
        val from = offset.coerceIn(0L, stat.sizeBytes)
        if (from >= stat.sizeBytes) {
            return Result.success("'$p' (${formatSize(stat.sizeBytes)}) — end pe pahunch gaye, aage kuch nahi hai.")
        }
        if (stat.sizeBytes <= FilePower.MAX_EDIT_BYTES && from == 0L) {
            val out = exec(FilePower.readTextCommand(p)).getOrElse {
                return Result.failure(IllegalStateException("File padhi nahi gayi: ${it.message ?: "shell error"}"))
            }
            if (out.length > READ_PREVIEW_CHARS) {
                return Result.success(
                    "'$p' (${formatSize(stat.sizeBytes)}):\n${out.take(READ_PREVIEW_CHARS)}\n…aur ${out.length - READ_PREVIEW_CHARS} chars."
                )
            }
            return Result.success("'$p' (${formatSize(stat.sizeBytes)}):\n$out")
        }
        val window = FilePower.READ_WINDOW_BYTES
        val out = exec(FilePower.readRangeCommand(p, from, window)).getOrElse {
            return Result.failure(IllegalStateException("File padhi nahi gayi: ${it.message ?: "shell error"}"))
        }
        val next = (from + out.toByteArray(Charsets.UTF_8).size).coerceAtMost(stat.sizeBytes)
        val more = if (next < stat.sizeBytes) "\n…aur ${formatSize(stat.sizeBytes - next)} baaki — fileOffset $next se aage padho." else ""
        return Result.success("'$p' (${formatSize(stat.sizeBytes)}, bytes $from–$next):\n${out.take(READ_PREVIEW_CHARS)}$more")
    }

    /**
     * 1.48.0 (P2, N9 data-analysis) — raw file content for
     * analysis, WITHOUT the chat preview wrapper [read] adds
     * (header line + 4000-char truncation would corrupt the CSV
     * the analyser parses). Reads in 64 KB windows up to
     * [maxBytes] and returns the raw text; the caller reports the
     * cap honestly. Same Shizuku gate and blocked-path rule as
     * [read] — a file the user cannot FILE_READ cannot be
     * analysed either.
     */
    suspend fun readRaw(path: String, maxBytes: Long = 262_144L): Result<String> {
        if (!shizukuReady()) return notReady()
        val p = FilePower.normalizePath(path)
        if (p.isBlank()) return Result.failure(IllegalStateException("FILE_READ path khali hai"))
        if (FilePower.isBlockedPath(p)) {
            return Result.failure(IllegalStateException("Ye path padha nahi ja sakta — dusre app ka private data hai."))
        }
        val stat = exec(FilePower.statCommand(p)).getOrNull()?.let { FilePower.parseStat(it) }
            ?: return Result.failure(IllegalStateException("File nahi mili: '$p'"))
        if (stat.sizeBytes <= 0L) return Result.failure(IllegalStateException("File khali hai: '$p'"))
        val out = StringBuilder()
        var offset = 0L
        val cap = minOf(stat.sizeBytes, maxBytes)
        while (offset < cap) {
            val want = minOf(FilePower.READ_WINDOW_BYTES, cap - offset)
            val chunk = exec(FilePower.readRangeCommand(p, offset, want)).getOrElse {
                return Result.failure(IllegalStateException("File padhi nahi gayi: ${it.message ?: "shell error"}"))
            }
            if (chunk.isEmpty()) break
            out.append(chunk)
            offset += chunk.toByteArray(Charsets.UTF_8).size
        }
        return Result.success(out.toString())
    }

    /** Write a file (gated by the caller). Verifies by stat afterwards. */
    suspend fun write(path: String, content: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val p = FilePower.normalizePath(path)
        if (p.isBlank()) return Result.failure(IllegalStateException("FILE_WRITE path khali hai"))
        if (!FilePower.isWritablePath(p)) {
            return Result.failure(
                IllegalStateException("Yahan likh nahi sakta — sirf /sdcard aur /data/local/tmp likhe ja sakte hain.")
            )
        }
        val bytes = content.toByteArray(Charsets.UTF_8)
        if (bytes.size > FilePower.MAX_WRITE_BYTES) {
            return Result.failure(
                IllegalStateException("Content bahut bada hai (${formatSize(bytes.size.toLong())}) — 10 MB se zyada nahi likhta.")
            )
        }
        // Existing mode is kept; a new file gets 644.
        val mode = exec(FilePower.statCommand(p)).getOrNull()
            ?.let { FilePower.parseStat(it)?.mode } ?: "644"
        val staging = "/data/local/tmp/jarvis-write-${System.currentTimeMillis()}"
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val chunks = FilePower.chunkBase64(b64)
        val wrote = if (chunks.size <= 1) {
            exec(FilePower.writeTextCommand(staging, b64, p, mode), 30_000)
        } else {
            var ok: Result<String> = exec(FilePower.firstChunkCommand(staging, chunks[0]), 60_000)
            for (i in 1 until chunks.size) {
                if (ok.isFailure) break
                ok = exec(FilePower.appendChunkCommand(staging, chunks[i]), 60_000)
            }
            if (ok.isSuccess) exec(FilePower.commitStagedWriteCommand(staging, p, mode), 30_000) else ok
        }
        if (wrote.isFailure) {
            return Result.failure(IllegalStateException("Likh nahi paya: ${wrote.exceptionOrNull()?.message ?: "shell error"}"))
        }
        // Verify: the size on disk must match what was written.
        val after = exec(FilePower.statCommand(p)).getOrNull()?.let { FilePower.parseStat(it) }
        if (after == null || after.sizeBytes != bytes.size.toLong()) {
            return Result.failure(IllegalStateException("Likhne ke baad verify nahi hua — size match nahi kiya."))
        }
        return Result.success("Likh diya: '$p' (${formatSize(bytes.size.toLong())}).")
    }

    /** Copy a file/dir (gated by the caller). */
    suspend fun copy(src: String, dst: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val s = FilePower.normalizePath(src)
        val d = FilePower.normalizePath(dst)
        if (s.isBlank() || d.isBlank()) {
            return Result.failure(IllegalStateException("FILE_COPY source/destination khali hai"))
        }
        if (!FilePower.isWritablePath(d)) {
            return Result.failure(
                IllegalStateException("Yahan copy nahi kar sakta — sirf /sdcard aur /data/local/tmp likhe ja sakte hain.")
            )
        }
        val r = exec(FilePower.copyCommand(s, d))
        if (r.isFailure) {
            return Result.failure(IllegalStateException("Copy nahi hua: ${r.exceptionOrNull()?.message ?: "shell error"}"))
        }
        return Result.success("Copy ho gaya: '$s' se '$d' tak.")
    }

    /** Move/rename a file/dir (gated by the caller). */
    suspend fun move(src: String, dst: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val s = FilePower.normalizePath(src)
        val d = FilePower.normalizePath(dst)
        if (s.isBlank() || d.isBlank()) {
            return Result.failure(IllegalStateException("FILE_MOVE source/destination khali hai"))
        }
        if (!FilePower.isWritablePath(d)) {
            return Result.failure(
                IllegalStateException("Yahan move nahi kar sakta — sirf /sdcard aur /data/local/tmp likhe ja sakte hain.")
            )
        }
        val r = exec(FilePower.moveCommand(s, d))
        if (r.isFailure) {
            return Result.failure(IllegalStateException("Move nahi hua: ${r.exceptionOrNull()?.message ?: "shell error"}"))
        }
        return Result.success("Move ho gaya: '$s' se '$d' tak.")
    }

    /** Delete to the trash (24 h undo) — never rm -rf (gated by the caller). */
    suspend fun delete(path: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val p = FilePower.normalizePath(path)
        if (!FilePower.isSafeDeleteTarget(p)) {
            return Result.failure(
                IllegalStateException("Ye delete nahi ho sakta — root/parent folder ya protected jagah hai.")
            )
        }
        val trashedAtMs = System.currentTimeMillis()
        val r = exec(FilePower.trashMoveCommand(p, trashedAtMs))
        if (r.isFailure) {
            return Result.failure(IllegalStateException("Trash me nahi gaya: ${r.exceptionOrNull()?.message ?: "shell error"}"))
        }
        // Verify the original is gone.
        val gone = exec(FilePower.statCommand(p)).getOrNull()?.let { FilePower.parseStat(it) } == null
        if (!gone) {
            return Result.failure(IllegalStateException("Delete verify nahi hua — file abhi bhi wahin hai."))
        }
        return Result.success("Trash me daal diya: '$p' (24 ghante tak undo ho jayega).")
    }

    /** Find files by name under a directory (read-only). */
    suspend fun search(dir: String, query: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val d = FilePower.normalizePath(dir)
        val q = FilePower.sanitizeSearchQuery(query)
        if (d.isBlank() || q.isBlank()) {
            return Result.failure(IllegalStateException("FILE_SEARCH dir/query khali hai"))
        }
        val out = exec(FilePower.findCommand(d, q)).getOrElse {
            return Result.failure(IllegalStateException("Search nahi hua: ${it.message ?: "shell error"}"))
        }
        val hits = out.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (hits.isEmpty()) return Result.success("'$q' — '$d' me kuch nahi mila.")
        val shown = hits.take(LIST_MAX_ENTRIES)
        val more = if (hits.size > LIST_MAX_ENTRIES) "\n…aur ${hits.size - LIST_MAX_ENTRIES} results." else ""
        return Result.success("'$q' — ${hits.size} mile:\n${shown.joinToString("\n")}$more")
    }

    /** Install an APK (gated by the caller). Reports pm's own result. */
    suspend fun installApk(path: String): Result<String> {
        if (!shizukuReady()) return notReady()
        val p = FilePower.normalizePath(path)
        if (p.isBlank()) return Result.failure(IllegalStateException("FILE_INSTALL_APK path khali hai"))
        if (!p.lowercase().endsWith(".apk")) {
            return Result.failure(IllegalStateException("Ye APK nahi lagta — path .apk se khatm hona chahiye: '$p'"))
        }
        val stat = exec(FilePower.statCommand(p)).getOrNull()?.let { FilePower.parseStat(it) }
            ?: return Result.failure(IllegalStateException("APK nahi mili: '$p'"))
        if (stat.sizeBytes <= 0L) {
            return Result.failure(IllegalStateException("APK khali hai (0 bytes): '$p'"))
        }
        val out = exec(FilePower.installApkCommand(p), 120_000).getOrElse {
            return Result.failure(IllegalStateException("Install nahi hua: ${it.message ?: "shell error"}"))
        }
        return if (out.contains("Success", ignoreCase = true)) {
            Result.success("Install ho gaya: '$p'.")
        } else {
            Result.failure(
                IllegalStateException("Install fail hua: ${out.trim().take(200).ifBlank { "package manager ne mana kar diya" }}")
            )
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    }
}
