package com.jarvis.autonomous.ui

import android.content.Intent
import android.util.Base64
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jarvis.autonomous.browser.BrowserDownload
import com.jarvis.autonomous.browser.BrowserDownloadStatus
import com.jarvis.autonomous.browser.openDownload
import com.jarvis.autonomous.browser.queryJarvisDownloads
import com.jarvis.autonomous.browser.removeDownload
import com.jarvis.autonomous.data.FilePower
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.ShellAutomation
import com.jarvis.autonomous.shizuku.ShizukuManager
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.26.0 (power features) — Files tab (tab 11): browse /sdcard,
 * /sdcard/Android/data and /sdcard/Android/obb through the Shizuku
 * shell, with text edit, copy/move/delete (delete asks first),
 * share, and APK backup.
 *
 * Honest limits, shown in the UI:
 * - /data/data is BLOCKED (Permission denied — Android's rule, not
 *   Jarvis's). The tab says so instead of pretending to open it.
 * - /system is READ-ONLY (1.28.0, F-B): list + read work, edit /
 *   delete are refused.
 * - Text edit reads are capped at 1 MB (MAX_EDIT_BYTES — a single
 *   exec() read cannot carry more across Binder); SAVES above that
 *   go through chunked append (1.28.0, F-D).
 * - Edits go through /data/local/tmp staging (base64), because the
 *   app cannot write that staging dir itself and the shell cannot
 *   read Jarvis's private filesDir. The original mode is restored
 *   with chmod --reference and the write is verified by stat.
 * - APK Install (1.28.0, F-F) shows the file name first and asks
 *   before running `pm install -r`; phone proof is still owed.
 */
@Composable
fun FilesScreen() {
    val context = LocalContext.current
    val prefs = remember { JarvisPreferences(context) }
    val scope = rememberCoroutineScope()
    val shizukuState by ShizukuManager.state.collectAsState()

    var path by remember { mutableStateOf(prefs.filesLastPath.ifBlank { "/sdcard" }) }
    var entries by remember { mutableStateOf<List<FilePower.FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<EditingFile?>(null) }
    var confirmDelete by remember { mutableStateOf<DeleteTarget?>(null) }
    var confirmInstall by remember { mutableStateOf<InstallTarget?>(null) }
    var copyMove by remember { mutableStateOf<CopyMoveTarget?>(null) }
    var apkPkg by remember { mutableStateOf("") }
    var apkResult by remember { mutableStateOf("") }
    // 1.28.4 (G6): browser downloads (DownloadManager, no Shizuku
    // needed — this section works even when Shizuku is not ready).
    var downloads by remember { mutableStateOf<List<BrowserDownload>>(emptyList()) }
    var showDownloads by remember { mutableStateOf(false) }
    var confirmDownloadDelete by remember { mutableStateOf<BrowserDownload?>(null) }
    var downloadsError by remember { mutableStateOf("") }

    fun loadDownloads() {
        scope.launch {
            downloads = withContext(Dispatchers.IO) {
                runCatching { queryJarvisDownloads(context) }.getOrElse {
                    downloadsError = "Downloads nahi mile: ${it.message?.take(150)}"
                    emptyList()
                }
            }
        }
    }

    fun fullPath(entry: FilePower.FileEntry): String =
        if (path == "/") "/${entry.name}" else "$path/${entry.name}"

    fun load(p: String) {
        scope.launch {
            loading = true
            error = ""
            info = ""
            // /data/data stays blocked; /system is allowed READ-ONLY
            // (1.28.0, F-B) — isWritablePath already refuses it as a
            // write target, so listing it here cannot edit anything.
            if (FilePower.isBlockedPath(p) && !FilePower.isSystemPath(p)) {
                entries = emptyList()
                error = "BLOCKED: /data/data — dusre apps ka private data shell se bhi nahi khulta " +
                    "(Permission denied). Ye Android ka rule hai, Jarvis ka nahi — is folder ko kholne " +
                    "ka koi tareeka nahi hai."
                loading = false
                return@launch
            }
            if (FilePower.isSystemPath(p)) {
                info = "Read-only: /system sirf padhne ke liye hai — edit / delete nahi hoga."
            }
            val r = ShizukuManager.exec(FilePower.listCommand(p))
            r.fold(
                onSuccess = { out ->
                    entries = FilePower.parseLsOutput(out)
                    path = p
                    prefs.filesLastPath = p
                },
                onFailure = { e ->
                    entries = emptyList()
                    error = "List nahi hua: ${e.message?.take(200)}"
                }
            )
            loading = false
        }
    }

    fun openText(entry: FilePower.FileEntry) {
        val fp = fullPath(entry)
        if (!FilePower.isTextFile(entry.name)) {
            error = "Ye file text nahi hai — edit sirf text files ka hota hai."
            return
        }
        if (entry.sizeBytes > FilePower.MAX_EDIT_BYTES) {
            // Read side is still capped (a single exec() read cannot
            // carry more across Binder); the chunked path (F-D) lifts
            // the SAVE side only — a 5 MB file still cannot be opened
            // for editing until a chunked read is built.
            error = "File bahut badi hai (${FilePower.humanSize(entry.sizeBytes)}) — kholna (read) sirf 1 MB tak hota hai."
            return
        }
        if (!FilePower.isWritablePath(fp)) {
            error = "Ye file yahan se edit nahi ho sakti (sirf /sdcard aur /data/local/tmp likhe ja sakte hain)."
            return
        }
        scope.launch {
            loading = true
            val r = ShizukuManager.exec(FilePower.readTextCommand(fp), 30_000)
            r.fold(
                onSuccess = { content -> editing = EditingFile(entry, fp, content) },
                onFailure = { e -> error = "File khul nahi payi: ${e.message?.take(200)}" }
            )
            loading = false
        }
    }

    fun saveText() {
        val e = editing ?: return
        scope.launch {
            loading = true
            val bytes = e.content.toByteArray(Charsets.UTF_8)
            // Original mode (stat) so chmod --reference restores it.
            val mode = ShizukuManager.exec(FilePower.statCommand(e.fullPath)).fold(
                onSuccess = { FilePower.parseStat(it)?.mode },
                onFailure = { null }
            ) ?: "644"
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val staging = "/data/local/tmp/jarvis-write-${System.currentTimeMillis()}"
            // 1.28.0 (Batch 8, F-D): one-shot writes cannot carry
            // ~1 MB+ across Binder. Small edits use the old path;
            // large ones split into ~256 KB base64 chunks — first
            // chunk creates the staging file (>), the rest append
            // (>>), then the existing cp + chmod --reference commit.
            val w: Result<String> = if (b64.length <= FilePower.CHUNK_BASE64_SIZE) {
                ShizukuManager.exec(
                    FilePower.writeTextCommand(staging, b64, e.fullPath, mode), 30_000
                )
            } else {
                runCatching {
                    val chunks = FilePower.chunkBase64(b64)
                    var step = ShizukuManager.exec(
                        FilePower.firstChunkCommand(staging, chunks[0]), 60_000
                    )
                    for (i in 1 until chunks.size) {
                        if (step.isFailure) break
                        step = ShizukuManager.exec(
                            FilePower.appendChunkCommand(staging, chunks[i]), 60_000
                        )
                    }
                    if (step.isSuccess) {
                        step = ShizukuManager.exec(
                            FilePower.commitStagedWriteCommand(staging, e.fullPath, mode),
                            60_000
                        )
                    }
                    step.getOrThrow()
                }
            }
            w.fold(
                onSuccess = {
                    // Verify by stat: size must match the new content.
                    val ok = ShizukuManager.exec(FilePower.statCommand(e.fullPath)).fold(
                        onSuccess = { FilePower.parseStat(it)?.sizeBytes == bytes.size.toLong() },
                        onFailure = { false }
                    )
                    if (ok) {
                        editing = null
                        error = ""
                        load(path)
                    } else {
                        error = "Save hua lekin verify nahi hua — file dobara check karo."
                    }
                },
                onFailure = { ex -> error = "Save nahi hua: ${ex.message?.take(200)}" }
            )
            loading = false
        }
    }

    // 1.28.0 (Batch 8, F-F): install a backed-up APK. The confirm
    // dialog (below) shows the file name first; this runs only
    // after the user confirms. Phone proof is still owed.
    fun installApk(target: InstallTarget) {
        scope.launch {
            loading = true
            info = ""
            val r = ShizukuManager.exec(FilePower.installApkCommand(target.fullPath), 60_000)
            r.fold(
                onSuccess = { info = "Install ho gaya: ${target.entry.name}" },
                onFailure = { ex -> error = "Install nahi hua: ${ex.message?.take(200)}" }
            )
            loading = false
        }
    }

    fun delete(target: DeleteTarget) {
        scope.launch {
            loading = true
            if (!FilePower.isSafeDeleteTarget(target.fullPath)) {
                error = "Ye delete nahi kar sakte — protected path hai: ${target.fullPath}"
                loading = false
                return@launch
            }
            val r = ShizukuManager.exec(FilePower.deleteCommand(target.fullPath))
            r.fold(
                onSuccess = { load(path) },
                onFailure = { ex -> error = "Delete nahi hua: ${ex.message?.take(200)}" }
            )
            loading = false
        }
    }

    fun runCopyMove(target: CopyMoveTarget, destDir: String) {
        scope.launch {
            loading = true
            val dest = if (destDir == "/") "/${target.entry.name}" else "$destDir/${target.entry.name}"
            val cmd = if (target.isMove) {
                FilePower.moveCommand(target.fullPath, dest)
            } else {
                FilePower.copyCommand(target.fullPath, dest)
            }
            val r = ShizukuManager.exec(cmd, 60_000)
            r.fold(
                onSuccess = { copyMove = null; load(path) },
                onFailure = { ex -> error = "${if (target.isMove) "Move" else "Copy"} nahi hua: ${ex.message?.take(200)}" }
            )
            loading = false
        }
    }

    fun share(entry: FilePower.FileEntry) {
        runCatching {
            val file = File(fullPath(entry))
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "*/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(
                Intent.createChooser(intent, "Share ${entry.name}").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }.onFailure { e -> error = "Share nahi hua: ${e.message?.take(150)}" }
    }

    fun backupApk() {
        val pkg = apkPkg.trim()
        if (!ShellAutomation.isValidPackage(pkg)) {
            apkResult = "Package naam galat hai — jaise com.whatsapp"
            return
        }
        scope.launch {
            apkResult = "Backup chal raha hai…"
            val destDir = "/sdcard/Jarvis/apks"
            val mk = ShizukuManager.exec(FilePower.mkdirCommand(destDir))
            if (mk.isFailure) {
                apkResult = "Folder nahi bana: ${mk.exceptionOrNull()?.message?.take(150)}"
                return@launch
            }
            val apkPath = ShizukuManager.exec(FilePower.apkPathCommand(pkg)).fold(
                onSuccess = { FilePower.parsePmPath(it) },
                onFailure = { null }
            )
            if (apkPath.isNullOrBlank()) {
                apkResult = "APK path nahi mila — app installed hai? ($pkg)"
                return@launch
            }
            val dest = "$destDir/$pkg.apk"
            val cp = ShizukuManager.exec(FilePower.apkBackupCommand(apkPath, dest), 60_000)
            cp.fold(
                onSuccess = { apkResult = "Backup ho gaya: $dest" },
                onFailure = { e -> apkResult = "Backup fail: ${e.message?.take(200)}" }
            )
        }
    }

    LaunchedEffect(Unit) { load(path); loadDownloads() }

    // 1.28.4 (G6): while the downloads section is open, refresh
    // every 2 s so a running download's progress moves without a
    // manual Refresh. The effect restarts (and the loop cancels)
    // when the section closes.
    LaunchedEffect(showDownloads) {
        while (showDownloads) {
            loadDownloads()
            delay(2000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Files", fontWeight = FontWeight.Bold, fontSize = 16.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Primary)
        Text(
            text = "Shizuku se /sdcard, Android/data aur obb — read, edit, copy, delete. " +
                "/data/data band hai (neeche dekho). Delete hamesha pooch kar hota hai.",
            fontSize = 12.sp,
            color = JarvisTheme.Muted
        )

        // 1.28.4 (G6): browser downloads (Downloads/Jarvis/).
        // Works without Shizuku — DownloadManager only. Open
        // plays/views the finished file; Delete asks first.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Downloads (${downloads.size})",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = JarvisTheme.Primary,
                        modifier = Modifier.weight(1f).padding(top = 10.dp)
                    )
                    TextButton(onClick = {
                        showDownloads = !showDownloads
                        if (showDownloads) loadDownloads()
                    }) { Text(if (showDownloads) "Chhupao" else "Dikhao", fontSize = 12.sp) }
                    TextButton(onClick = { loadDownloads() }) { Text("Refresh", fontSize = 12.sp) }
                }
                Text(
                    text = "Browser se download ki hui files (Downloads/Jarvis/).",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
                if (downloadsError.isNotBlank()) {
                    Text(downloadsError, fontSize = 12.sp, color = JarvisTheme.Primary)
                }
                if (showDownloads) {
                    if (downloads.isEmpty()) {
                        Text(
                            "Abhi koi download nahi hai — Browser tab se koi file download karo.",
                            fontSize = 12.sp,
                            color = JarvisTheme.Muted
                        )
                    }
                    downloads.forEach { dl ->
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    dl.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = JarvisTheme.Ink
                                )
                                Text(dl.statusLabel, fontSize = 11.sp, color = JarvisTheme.Muted)
                            }
                            if (dl.status == BrowserDownloadStatus.SUCCESSFUL) {
                                TextButton(onClick = {
                                    if (!openDownload(context, dl)) {
                                        downloadsError = "File khul nahi payi: ${dl.title}"
                                    }
                                }) { Text("Open", fontSize = 12.sp) }
                            }
                            TextButton(onClick = { confirmDownloadDelete = dl }) {
                                Text("Delete", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Path bar + up.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { load(FilePower.parentPath(path)) },
                enabled = !loading && path != "/sdcard" && path != "/",
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
            ) { Text("Up", color = JarvisTheme.OnDark, fontSize = 12.sp) }
            Text(
                text = path,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = JarvisTheme.Ink,
                modifier = Modifier.padding(top = 10.dp)
            )
        }

        // Quick locations (scrollable row of the browse roots).
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FilePower.BROWSE_ROOTS.forEach { (root, label) ->
                TextButton(onClick = { load(root) }) { Text(label, fontSize = 12.sp) }
            }
            TextButton(onClick = { load("/data/data") }) { Text("/data/data ✗", fontSize = 12.sp) }
        }

        if (shizukuState !is ShizukuManager.ShizukuState.Ready) {
            Text(
                text = "Shizuku ready nahi hai — Files tab ke liye Shizuku server start karo " +
                    "(Permissions tab, Shizuku card).",
                fontSize = 12.sp,
                color = JarvisTheme.Primary
            )
        }
        if (loading) CircularProgressIndicator()
        if (error.isNotBlank()) {
            Text(error, fontSize = 12.sp, color = JarvisTheme.Primary)
        }
        if (info.isNotBlank()) {
            Text(info, fontSize = 12.sp, color = JarvisTheme.Success)
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(entries, key = { "$path/${it.name}" }) { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row {
                            Text(
                                text = (if (entry.isDir) "📁 " else "📄 ") + entry.name,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = JarvisTheme.Ink,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (entry.isDir) "" else FilePower.humanSize(entry.sizeBytes),
                                fontSize = 11.sp,
                                color = JarvisTheme.Muted
                            )
                        }
                        if (entry.isLink && entry.linkTarget != null) {
                            Text(
                                text = "→ ${entry.linkTarget}",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = JarvisTheme.Muted
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (entry.isDir) {
                                TextButton(onClick = { load(fullPath(entry)) }) { Text("Open", fontSize = 12.sp) }
                            } else if (FilePower.isTextFile(entry.name)) {
                                TextButton(onClick = { openText(entry) }) { Text("Edit", fontSize = 12.sp) }
                            } else if (entry.name.endsWith(".apk", ignoreCase = true)) {
                                TextButton(onClick = { confirmInstall = InstallTarget(entry, fullPath(entry)) }) { Text("Install", fontSize = 12.sp) }
                            }
                            TextButton(onClick = { share(entry) }) { Text("Share", fontSize = 12.sp) }
                            TextButton(onClick = { copyMove = CopyMoveTarget(entry, fullPath(entry), isMove = false) }) { Text("Copy", fontSize = 12.sp) }
                            TextButton(onClick = { copyMove = CopyMoveTarget(entry, fullPath(entry), isMove = true) }) { Text("Move", fontSize = 12.sp) }
                            TextButton(onClick = { confirmDelete = DeleteTarget(entry, fullPath(entry)) }) { Text("Delete", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }

        // APK backup.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("APK backup", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.Primary)
                Text(
                    text = "Kisi installed app ka APK /sdcard/Jarvis/apks/ me backup karo.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = apkPkg,
                        onValueChange = { apkPkg = it },
                        label = { Text("Package — jaise com.whatsapp", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { backupApk() },
                        enabled = !loading,
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) { Text("Backup", color = JarvisTheme.OnDark, fontSize = 12.sp) }
                }
                if (apkResult.isNotBlank()) {
                    Text(apkResult, fontSize = 12.sp, color = JarvisTheme.Ink)
                }
            }
        }
    }

    // Text editor dialog.
    val editTarget = editing
    if (editTarget != null) {
        var draft by remember(editTarget) { mutableStateOf(editTarget.content) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit: ${editTarget.entry.name}", fontSize = 14.sp) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth().height(300.dp),
                    singleLine = false
                )
            },
            confirmButton = {
                Button(onClick = { editing = editTarget.copy(content = draft); saveText() }) {
                    Text("Save karo", fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { editing = null }) { Text("Cancel", fontSize = 12.sp) }
            }
        )
    }

    // APK install confirmation (1.28.0, F-F): file name first,
    // user confirms, then `pm install -r`.
    val installTarget = confirmInstall
    if (installTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmInstall = null },
            title = { Text("Install karo?", fontSize = 14.sp) },
            text = {
                Text(
                    text = "Ye APK install hogi:\n${installTarget.entry.name}\n${installTarget.fullPath}\n\n" +
                        "Package ka naam file se pata chalta hai (aapt phone par nahi hai). " +
                        "Purani version ho to -r se overwrite hogi.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirmInstall = null; installApk(installTarget) },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Install", color = JarvisTheme.OnDark, fontSize = 12.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmInstall = null }) { Text("Cancel", fontSize = 12.sp) }
            }
        )
    }

    // Delete confirmation.
    val deleteTarget = confirmDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete karo?", fontSize = 14.sp) },
            text = {
                Text(
                    text = "${deleteTarget.entry.name} delete ho jayega — wapas nahi aayega." +
                        if (deleteTarget.entry.isDir) " (poora folder, andar ki files samet)" else "",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = null; delete(deleteTarget) },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Delete", color = JarvisTheme.OnDark, fontSize = 12.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Cancel", fontSize = 12.sp) }
            }
        )
    }

    // Copy / move destination dialog.
    val cmTarget = copyMove
    if (cmTarget != null) {
        var dest by remember(cmTarget) {
            mutableStateOf(FilePower.parentPath(cmTarget.fullPath))
        }
        AlertDialog(
            onDismissRequest = { copyMove = null },
            title = { Text(if (cmTarget.isMove) "Move: ${cmTarget.entry.name}" else "Copy: ${cmTarget.entry.name}", fontSize = 14.sp) },
            text = {
                OutlinedTextField(
                    value = dest,
                    onValueChange = { dest = it },
                    label = { Text("Destination folder", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = { runCopyMove(cmTarget, dest) }) {
                    Text(if (cmTarget.isMove) "Move karo" else "Copy karo", fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { copyMove = null }) { Text("Cancel", fontSize = 12.sp) }
            }
        )
    }

    // 1.28.4 (G6): download delete confirmation — DownloadManager
    // removes the entry AND the file, so it asks first like every
    // other delete in this tab.
    val dlDeleteTarget = confirmDownloadDelete
    if (dlDeleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDownloadDelete = null },
            title = { Text("Delete karo?", fontSize = 14.sp) },
            text = {
                Text(
                    text = "${dlDeleteTarget.title} delete ho jayega — file bhi hat jayegi, wapas nahi aayega.",
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDownloadDelete = null
                        removeDownload(context, dlDeleteTarget.id)
                        loadDownloads()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Delete", color = JarvisTheme.OnDark, fontSize = 12.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDownloadDelete = null }) { Text("Cancel", fontSize = 12.sp) }
            }
        )
    }
}

private data class EditingFile(val entry: FilePower.FileEntry, val fullPath: String, val content: String)

private data class DeleteTarget(val entry: FilePower.FileEntry, val fullPath: String)

private data class InstallTarget(val entry: FilePower.FileEntry, val fullPath: String)

private data class CopyMoveTarget(val entry: FilePower.FileEntry, val fullPath: String, val isMove: Boolean)
