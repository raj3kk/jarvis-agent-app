package com.jarvis.autonomous.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.diagnostics.AecProbeResult
import com.jarvis.autonomous.diagnostics.AecProbeRunner
import com.jarvis.autonomous.diagnostics.AecProbeStatus
import com.jarvis.autonomous.diagnostics.AecProbeVerdict
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * AEC probe card (Memory & Logs, tab 3 — DIAGNOSTICS BUILD ONLY,
 * never in a release). Answers the one question the 1.36.0 AEC
 * pipeline depends on: does Google's SpeechRecognizer on THIS phone
 * honor RecognizerIntent.EXTRA_AUDIO_SOURCE (API 33+)?
 *
 * How to run (also in PROBE_NOTES.md): mic OFF karo (Command tab),
 * phir "Probe chalao" dabao. CLIP test ke time phone ko bilkul chup
 * rakhna — kuch mat bolna. LIVE MIC test me "hello jarvis one two
 * three" bolo. P0-1a (CLIP) PASS = GO, 1.36.0 pipeline ban sakta
 * hai. FAIL = NO-GO, recognizer ne supplied audio ignore kiya.
 */
@Composable
fun AecProbeCard(prefs: JarvisPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recogAvailable = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val onDeviceAvailable = remember {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    }
    val results = remember { mutableStateListOf<AecProbeResult>() }
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var copiedNote by remember { mutableStateOf("") }
    var lastRunText by remember { mutableStateOf("") }

    // Restore the last saved probe run (text summary only).
    LaunchedEffect(Unit) {
        if (results.isEmpty() && prefs.aecProbeResultsText.isNotBlank()) {
            lastRunText = prefs.aecProbeResultsText
        }
    }

    // Which test is running now, derived from how many finished.
    val nextLabel = when (results.size) {
        0 -> "P0-1a CLIP (cloud)…"
        1 -> "P0-1b LIVE MIC…"
        2 -> "P0-1c SILENCE…"
        3 -> "P0-1d CLIP (on-device)…"
        4 -> "P0-2 PLATFORM AEC…"
        5 -> "P0-3 LATENCY…"
        else -> ""
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFFFF))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AEC Probe — EXTRA_AUDIO_SOURCE", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFFB85C38))
            Text(
                text = "Ye probe batata hai ki Google ka recognizer is phone par app ki di hui audio " +
                    "sunta hai ya nahi. P0-1a (CLIP) PASS ho to 1.36.0 me asli echo-cancellation " +
                    "pipeline ban sakta hai. Pehle mic OFF karo (Command tab, mic button), phir " +
                    "probe chalao. CLIP test ke time phone ko bilkul chup rakhna — kuch mat bolna, " +
                    "TV/music band. LIVE MIC test me 'hello jarvis one two three' bolo.",
                fontSize = 12.sp,
                color = Color(0xFF8A7A70)
            )
            Text(
                text = "Android ${Build.VERSION.SDK_INT} · ${Build.MODEL} · Recognizer: " +
                    (if (recogAvailable) "available" else "NOT available") +
                    " · On-device: " + (if (onDeviceAvailable) "available" else "n/a"),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF3B2F2A)
            )
            if (prefs.aecProbeRanAtMs > 0) {
                Text(
                    text = "Last run: " + SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                        .format(Date(prefs.aecProbeRanAtMs)),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF8A7A70)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            running = true
                            message = ""
                            copiedNote = ""
                            lastRunText = ""
                            results.clear()
                            val runner = AecProbeRunner(context.applicationContext)
                            val all = runner.runAll { result ->
                                results.add(result)
                            }
                            prefs.aecProbeResultsText = AecProbeVerdict.summarize(all)
                            prefs.aecProbeRanAtMs = System.currentTimeMillis()
                            message = AecProbeVerdict.overallVerdict(all) +
                                " Result mujhe bhej do (screenshot ya Copy)."
                            running = false
                        }
                    },
                    enabled = !running,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D5B))
                ) {
                    Text("Probe chalao", color = Color.White, fontSize = 12.sp)
                }
                Button(
                    onClick = {
                        val text = if (results.isNotEmpty()) {
                            AecProbeVerdict.summarize(results)
                        } else {
                            prefs.aecProbeResultsText
                        }
                        if (text.isNotBlank()) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("AEC Probe", text))
                            copiedNote = "Copied — mujhe paste kar do."
                        }
                    },
                    enabled = results.isNotEmpty() || prefs.aecProbeResultsText.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB85C38))
                ) {
                    Text("Copy results", color = Color.White, fontSize = 12.sp)
                }
            }
            if (copiedNote.isNotBlank()) {
                Text(copiedNote, fontSize = 12.sp, color = Color(0xFF2E7D5B))
            }
            if (running) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator()
                    Text(
                        "Probe chal raha hai: $nextLabel (1–2 min lag sakta hai)",
                        fontSize = 12.sp,
                        color = Color(0xFF3B2F2A)
                    )
                }
            }
            if (message.isNotBlank()) {
                Text(message, fontSize = 12.sp, color = Color(0xFF2E7D5B))
            }
            results.forEach { result ->
                val (badge, badgeColor) = when (result.status) {
                    AecProbeStatus.PASS -> "PASS" to Color(0xFF2E7D5B)
                    AecProbeStatus.FAIL -> "FAIL" to Color(0xFFB85C38)
                    AecProbeStatus.UNKNOWN -> "UNKNOWN" to Color(0xFF8A7A70)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "[$badge]",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                        Text(
                            text = "${result.id} — ${result.title}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF3B2F2A)
                        )
                    }
                    Text(result.detail, fontSize = 12.sp, color = Color(0xFF3B2F2A))
                    if (result.raw.isNotBlank()) {
                        Text(
                            text = result.raw.take(500),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFF8A7A70)
                        )
                    }
                }
            }
            if (results.isEmpty() && lastRunText.isNotBlank()) {
                Text(
                    text = lastRunText.take(2000),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF8A7A70)
                )
            }
        }
    }
}
