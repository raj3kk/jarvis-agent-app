package com.jarvis.autonomous.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.data.ChatExportPdf
import com.jarvis.autonomous.data.JarvisDiagnosticsFile
import com.jarvis.autonomous.data.JarvisEventLog
import com.jarvis.autonomous.data.LogBook1980
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 1.98.0-PRO (vc163) — Logs, alag section (29).
 *
 * Har log ek jagah: diagnostics file (crash/llm/mic/browser/workflow
 * — addLog ab yahin persist hota hai) + event log (turn/step/verdict)
 * merge karke time, level, source, code, signature ke saath. User
 * kab-se-kab-tak range chunta hai (preset ya custom date/time),
 * search/level/source filter lagata hai, aur chune hue hisse ka PDF
 * Save ya Share kar sakta hai (parent/support ko dene ke liye).
 * OTP/password/PIN/token kabhi nahi — LogBook1980.redact likhne par
 * bhi, padhne/PDF par dobara bhi. Auto-upload kabhi nahi.
 */
@Composable
fun LogsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<LogBook1980.Entry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var preset by remember { mutableStateOf(LogBook1980.RangePreset.TODAY) }
    var customFrom by remember { mutableStateOf("") }
    var customTo by remember { mutableStateOf("") }
    var rangeError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var level by remember { mutableStateOf<LogBook1980.Level?>(null) }
    var source by remember { mutableStateOf<String?>(null) }
    var expandedSig by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var pendingPdf by remember { mutableStateOf<ByteArray?>(null) }

    fun reload() {
        loading = true
        scope.launch {
            val entries = withContext(Dispatchers.IO) { loadAllLogEntries() }
            all = entries
            loading = false
        }
    }
    LaunchedEffect(Unit) { reload() }

    val nowMs = System.currentTimeMillis()
    val custom = if (preset == LogBook1980.RangePreset.CUSTOM) {
        LogBook1980.customRange(customFrom, customTo)
    } else null
    val range: Pair<Long, Long>? = when {
        preset == LogBook1980.RangePreset.CUSTOM -> custom?.first
        else -> LogBook1980.presetRange(preset, nowMs)
    }
    val rangeLabel = when (preset) {
        LogBook1980.RangePreset.LAST_HOUR -> "Pichhla 1 ghanta"
        LogBook1980.RangePreset.TODAY -> "Aaj"
        LogBook1980.RangePreset.YESTERDAY -> "Kal"
        LogBook1980.RangePreset.LAST_24H -> "Pichhle 24 ghante"
        LogBook1980.RangePreset.LAST_7D -> "Pichhle 7 din"
        LogBook1980.RangePreset.ALL -> "Sab log"
        LogBook1980.RangePreset.CUSTOM -> "$customFrom se $customTo tak"
    }
    val filtered = if (preset == LogBook1980.RangePreset.CUSTOM && range == null) {
        emptyList()
    } else {
        LogBook1980.filter(all, range, level, source, query)
    }
    val errorCount = filtered.count {
        it.level == LogBook1980.Level.ERROR || it.level == LogBook1980.Level.CRASH
    }

    fun buildPdf(): ByteArray {
        val text = LogBook1980.pdfText(
            filtered, rangeLabel,
            "${BuildConfig.VERSION_NAME} (vc ${BuildConfig.VERSION_CODE})",
            System.currentTimeMillis()
        )
        return ChatExportPdf.renderMarkdown(text, System.currentTimeMillis())
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val bytes = pendingPdf
        pendingPdf = null
        if (uri != null && bytes != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        true
                    }.getOrDefault(false)
                }
                note = if (ok) "PDF save ho gaya — ab parent/support ko bhej sakte ho."
                else "PDF save nahi hua — dobara try karo."
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Logs", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = JarvisTheme.Primary)
        Text(
            "Jarvis kya kar raha hai, kya kiya, kahan atka — pura workflow yahan hai: " +
                "browser, subagent, crash, error sab, time aur signature ke saath. " +
                "OTP, password, PIN, token isme kabhi nahi aata.",
            fontSize = 12.sp, color = JarvisTheme.Muted
        )

        // Kab se kab tak — preset chips.
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val presets = listOf(
                LogBook1980.RangePreset.LAST_HOUR to "1 ghanta",
                LogBook1980.RangePreset.TODAY to "Aaj",
                LogBook1980.RangePreset.YESTERDAY to "Kal",
                LogBook1980.RangePreset.LAST_24H to "24 ghante",
                LogBook1980.RangePreset.LAST_7D to "7 din",
                LogBook1980.RangePreset.ALL to "Sab",
                LogBook1980.RangePreset.CUSTOM to "Apna samay"
            )
            for ((p, label) in presets) {
                FilterChip(
                    selected = preset == p,
                    onClick = { preset = p; rangeError = null },
                    label = { Text(label, fontSize = 12.sp) }
                )
            }
        }
        if (preset == LogBook1980.RangePreset.CUSTOM) {
            OutlinedTextField(
                value = customFrom, onValueChange = { customFrom = it },
                label = { Text("Kab se (2026-12-12 09:00)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = customTo, onValueChange = { customTo = it },
                label = { Text("Kab tak (2026-12-12 18:00)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            val err = custom?.second
            if (err != null && customFrom.isNotBlank() && customTo.isNotBlank()) {
                Text(err, fontSize = 12.sp, color = JarvisTheme.Error)
            }
        }

        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("Search — shabd, code ya signature") },
            modifier = Modifier.fillMaxWidth(), singleLine = true
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = level == null, onClick = { level = null },
                label = { Text("Sab level", fontSize = 12.sp) })
            for (l in LogBook1980.Level.entries) {
                FilterChip(selected = level == l, onClick = { level = l },
                    label = { Text(l.name, fontSize = 12.sp) })
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(selected = source == null, onClick = { source = null },
                label = { Text("Sab source", fontSize = 12.sp) })
            for (s in LogBook1980.sources(all)) {
                FilterChip(selected = source == s, onClick = { source = s },
                    label = { Text(s, fontSize = 12.sp) })
            }
        }

        Text(
            when {
                loading -> "Log padh raha hun…"
                filtered.isEmpty() -> "Is samay/filter me koi log nahi hai."
                else -> "$rangeLabel: ${filtered.size} log · $errorCount error/crash"
            },
            fontSize = 13.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink
        )
        if (note.isNotBlank()) Text(note, fontSize = 12.sp, color = JarvisTheme.Success)
        if (rangeError != null) Text(rangeError!!, fontSize = 12.sp, color = JarvisTheme.Error)

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    if (filtered.isEmpty()) {
                        note = "Pehle range/filter me log lao — khaali PDF nahi banega."
                    } else {
                        scope.launch {
                            pendingPdf = withContext(Dispatchers.IO) { buildPdf() }
                            saveLauncher.launch(LogBook1980.pdfFileName(System.currentTimeMillis()))
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
            ) { Text("PDF save karo", color = JarvisTheme.OnDark, fontSize = 12.sp) }
            Button(
                onClick = {
                    if (filtered.isEmpty()) {
                        note = "Pehle range/filter me log lao — khaali PDF nahi banega."
                    } else {
                        scope.launch {
                            val file = withContext(Dispatchers.IO) {
                                val f = File(
                                    context.cacheDir,
                                    LogBook1980.pdfFileName(System.currentTimeMillis())
                                )
                                f.writeBytes(buildPdf())
                                f
                            }
                            val uri = FileProvider.getUriForFile(
                                context, "${context.packageName}.fileprovider", file
                            )
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, "Jarvis Logs — $rangeLabel")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(send, "Logs PDF bhejo"))
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
            ) { Text("PDF share karo", color = JarvisTheme.OnDark, fontSize = 12.sp) }
            OutlinedButton(onClick = { reload() }) { Text("Refresh", fontSize = 12.sp) }
        }

        // Signature summary — ek jaisi galti ek saath, count ke saath.
        val topGroups = LogBook1980.groups(filtered).take(8)
        if (topGroups.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sabse zyada dohraayi gayi cheezein", fontWeight = FontWeight.Bold,
                        fontSize = 13.sp, color = JarvisTheme.Primary)
                    for (g in topGroups) {
                        Text(
                            "${g.signature} ×${g.count} — ${g.latest.level.name} " +
                                "${g.latest.source}/${g.latest.code}: ${g.latest.message.take(120)}",
                            fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                            color = JarvisTheme.Muted,
                            modifier = Modifier.clickable {
                                expandedSig = if (expandedSig == g.signature) null else g.signature
                                query = g.signature
                            }
                        )
                    }
                }
            }
        }

        // Har log line — tap par pura detail.
        for (e in filtered.take(300)) {
            val expanded = expandedSig == e.signature + e.tsMs
            Card(
                modifier = Modifier.fillMaxWidth().clickable {
                    expandedSig = if (expanded) null else e.signature + e.tsMs
                },
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        "${LogBook1980.fmtTs(e.tsMs)} · ${e.level.name} · ${e.source}/${e.code}",
                        fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        color = if (e.level == LogBook1980.Level.ERROR ||
                            e.level == LogBook1980.Level.CRASH
                        ) JarvisTheme.Error else JarvisTheme.Primary
                    )
                    Text(
                        if (expanded) e.message else e.message.take(180),
                        fontSize = 12.sp, color = JarvisTheme.Ink
                    )
                    if (expanded) {
                        Text("Signature: ${e.signature}", fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace, color = JarvisTheme.Muted)
                    }
                }
            }
        }
        if (filtered.size > 300) {
            Text(
                "Pehle 300 dikh rahe hain — PDF me chune range ke saare ${filtered.size} log jayenge.",
                fontSize = 12.sp, color = JarvisTheme.Muted
            )
        }
    }
}

/** Diagnostics file + event log, ek unified list (purana pehle). */
private fun loadAllLogEntries(): List<LogBook1980.Entry> {
    val out = mutableListOf<LogBook1980.Entry>()
    val tsFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    for (line in JarvisDiagnosticsFile.readAll()) {
        runCatching {
            val obj = JSONObject(line)
            val ts = runCatching { tsFmt.parse(obj.optString("ts"))?.time }.getOrNull() ?: 0L
            out.add(
                LogBook1980.entry(
                    ts, obj.optString("area", "jarvis"),
                    obj.optString("code", "LOG"), obj.optString("msg", "")
                )
            )
        }
    }
    for (ev in JarvisEventLog.all()) {
        val msg = listOf(ev.screenMeaning, ev.verdict)
            .filter { it.isNotBlank() }.joinToString(" · ")
        out.add(LogBook1980.entry(ev.tsMs, "event", "${ev.action}/${ev.result}", msg))
    }
    return out.sortedBy { it.tsMs }
}
