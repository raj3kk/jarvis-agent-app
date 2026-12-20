package com.jarvis.autonomous.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.autonomous.agent.BrainMedia
import com.jarvis.autonomous.agent.Brain211Policy
import com.jarvis.autonomous.agent.BrainAttempt
import com.jarvis.autonomous.agent.BrainCallback
import com.jarvis.autonomous.agent.SigninCoordinator
import com.jarvis.autonomous.agent.SigninVerifyPolicy
import com.jarvis.autonomous.agent.BrainMediaPolicy
import com.jarvis.autonomous.agent.BrainMediaSaver
import com.jarvis.autonomous.agent.BrainOutcome
import com.jarvis.autonomous.agent.BrainPreviewBridge
import com.jarvis.autonomous.agent.BrainRouting
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.BrainTestPolicy
import com.jarvis.autonomous.agent.BrainWork
import com.jarvis.autonomous.agent.BrainWorkQueue
import com.jarvis.autonomous.agent.Gap212Policy
import com.jarvis.autonomous.agent.PendingBrainTask
import com.jarvis.autonomous.browser.BrowserLane233
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 2.0.8-PRO (vc173) — Brain Test section (user order 2026-12-16
 * 06:46 + jod 06:48 IST). Layout user-anusar: RESULT upar, signin
 * + teeno status (Gemini/Flow/ChatGPT) wahi section me, simple
 * chat khana + image/file/document/audio/video upload + send,
 * NICHE Jarvis ke apne alag browser ka LIVE preview, report list.
 *
 * Preview = ASAL BROWSER: Jarvis ke apne alag browser ka
 * WebView container (BrainPreviewBridge) preview host me
 * reparent hokar live dikhta hai, chosen lane front. Section
 * band hone par container decor ke peeche wapas. Screenshot/
 * mock kabhi nahi; attach fail ho to sach line + state fallback.
 *
 * Send hamesha AUTO (JarvisBrain.adapterAuto): login/guest haalat
 * dekh ke jo chal sakta hai wahi khud chune, fail par 1-minute
 * try window ke andar agla feasible rasta, phir FAILED hoke
 * report me save (redacted, password/OTP kabhi nahi).
 */
@Composable
fun BrainTestScreen(prefs: JarvisPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var result by remember {
        mutableStateOf("Result yahan upar dikhega — neeche likho, " +
            "file lagao chaaho to, phir Send dabao.")
    }
    var statusLine by remember { mutableStateOf("") }
    var chosenLine by remember { mutableStateOf("") }
    var chosenAttempt by remember { mutableStateOf<BrainAttempt?>(null) }
    var previewLine by remember { mutableStateOf("") }
    var previewHost by remember { mutableStateOf<FrameLayout?>(null) }
    var partial by remember { mutableStateOf("") }
    var progressLine by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var signinBusy by remember { mutableStateOf(false) }
    var signinStatus by remember { mutableStateOf("") }
    var pickedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var report by remember {
        mutableStateOf(BrainTestPolicy.parse(prefs.brainTestReportRaw))
    }
    var verified by remember {
        mutableStateOf(parseVerified(prefs.brainTeenoVerifyRaw))
    }
    var stateMap by remember { mutableStateOf(JarvisBrain.state()) }
    var loggedIn by remember { mutableStateOf(JarvisBrain.loggedIn()) }
    var sendStartMs by remember { mutableLongStateOf(0L) }
    // 2.1.2 D182: queue list + ek-kaam cancel (tick sirf busy me).
    var queueEntries by remember {
        mutableStateOf(BrainWorkQueue.snapshot())
    }
    var tickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // CEO 14:04: full-screen Jarvis browser + show popup.
    var fullScreenBrowser by remember { mutableStateOf(false) }
    var showPopup by remember { mutableStateOf(false) }
    var lastFiles by remember { mutableStateOf<List<BrainMedia>>(emptyList()) }

    // 2.1.1 bina-matlab fetch band: khulte hi sirf EK baar state
    // padho, lane garam/fetch bilkul nahi. Per-second tick sirf
    // asal kaam ya signin chalte hue (Brain211Policy.shouldTick);
    // idle me fetch/second = 0. Kaam khatm hote hi loop band.
    LaunchedEffect(Unit) {
        runCatching {
            SigninCoordinator.unwrapActivity(context)?.let { JarvisBrain.init(it) }
            stateMap = withContext(Dispatchers.IO) { JarvisBrain.state() }
            loggedIn = JarvisBrain.loggedIn()
            previewHost?.let { host ->
                previewLine = BrainPreviewBridge.attachTo(host).line
            }
        }
    }
    // Host bante hi EK baar attach (lane ho to asal browser
    // dikhe; lane na ho to sach line). Fetch nahi, loop nahi —
    // idle me bhi preview khaali nahi rehna chahiye.
    LaunchedEffect(previewHost) {
        val host = previewHost ?: return@LaunchedEffect
        runCatching {
            previewLine = BrainPreviewBridge.attachTo(host).line
        }
    }
    LaunchedEffect(busy, signinBusy) {
        if (!Brain211Policy.shouldTick(busy, signinBusy)) {
            // Kaam khatm: aakhri haalat ek baar, phir chup.
            runCatching {
                stateMap = withContext(Dispatchers.IO) { JarvisBrain.state() }
                loggedIn = JarvisBrain.loggedIn()
                previewHost?.let { host ->
                    previewLine = BrainPreviewBridge.attachTo(
                        host,
                        chosenAttempt?.provider ?: "",
                        chosenAttempt?.mode ?: "").line
                }
            }
            return@LaunchedEffect
        }
        while (Brain211Policy.shouldTick(busy, signinBusy)) {
            runCatching {
                tickMs = System.currentTimeMillis()
                queueEntries = BrainWorkQueue.snapshot()
                stateMap = withContext(Dispatchers.IO) { JarvisBrain.state() }
                loggedIn = JarvisBrain.loggedIn()
                previewHost?.let { host ->
                    val attach = BrainPreviewBridge.attachTo(
                        host,
                        chosenAttempt?.provider ?: "",
                        chosenAttempt?.mode ?: "")
                    previewLine = attach.line
                }
            }
            delay(1_000L)
        }
    }

    // Section band: asal browser container decor ke peeche wapas,
    // background kaam bina ruke chalta rahe.
    DisposableEffect(Unit) {
        onDispose {
            BrainPreviewBridge.detachToBackground(
                SigninCoordinator.unwrapActivity(context))
        }
    }

    fun saveVerified(names: List<String>) {
        if (names.isEmpty()) return
        verified = names
        prefs.brainTeenoVerifyRaw =
            names.joinToString(",") + "|" + System.currentTimeMillis()
    }

    fun saveReport(entry: BrainTestPolicy.Entry) {
        report = BrainTestPolicy.addEntry(report, entry)
        prefs.brainTestReportRaw = BrainTestPolicy.serialize(report)
        JarvisStateRepository.addDiagnostic(
            "brain", "BRAIN_TEST_RESULT",
            (if (entry.success) "OK " else "FAILED ") +
                "${entry.kind} ${entry.provider}|${entry.mode} " +
                "try=${entry.attempts} ${entry.elapsedMs / 1000}s " +
                entry.code)
    }

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            pickedUris = (pickedUris + uris).distinct()
            statusLine = "${pickedUris.size} file lagi hai — " +
                "Send dabao, analysis upar result me aayega."
        }
    }

    fun fileNameOf(uri: Uri): String = runCatching {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment ?: "file.bin"

    fun workLabelForCancel(): String =
        queueEntries.lastOrNull()?.label ?: "Brain kaam"

    fun send() {
        if (busy) return
        val prompt = BrainTestPolicy.effectivePrompt(
            input, pickedUris.isNotEmpty())
        if (prompt.isBlank()) {
            statusLine = "Pehle kuch likho ya file lagao bhai."
            return
        }
        val uris = pickedUris
        busy = true
        partial = ""
        progressLine = ""
        chosenLine = ""
        sendStartMs = System.currentTimeMillis()
        val start = sendStartMs
        statusLine = "Send ho gaya — auto provider haalat dekh ke " +
            "khud chun raha hai, har second status neeche preview me."
        scope.launch(Dispatchers.IO) {
          // 2.1.2 silent-fail fix: exception par busy hamesha +
          // chuppi nahi — wajah result/status me saaf milegi.
          try {
            // Upload bytes (20MB/file cap, sach line ke saath)
            val files = mutableListOf<Pair<String, ByteArray>>()
            val skipped = mutableListOf<String>()
            var totalBytes = 0L
            for (uri in uris) {
                val name = fileNameOf(uri)
                val bytes = runCatching {
                    context.contentResolver.openInputStream(uri)
                        ?.use { it.readBytes() }
                }.getOrNull()
                when {
                    bytes == null -> skipped.add("$name (padhi nahi gayi)")
                    bytes.size > 20 * 1024 * 1024 ->
                        skipped.add("$name (20MB se badi)")
                    totalBytes + bytes.size > 40L * 1024 * 1024 ->
                        skipped.add("$name (kul 40MB seema)")
                    else -> {
                        totalBytes += bytes.size
                        files.add(name to bytes)
                    }
                }
            }
            val work = BrainTestPolicy.classify(prompt, files.isNotEmpty())
            var lastAttempt: BrainAttempt? = null
            val adapter = JarvisBrain.adapterAuto(prefs) { attempt ->
                lastAttempt = attempt
                scope.launch(Dispatchers.Main) {
                    chosenLine = BrainTestPolicy.chosenLine(attempt)
                    chosenAttempt = attempt
                    // Chosen lane asal browser me turant front
                    previewHost?.let { host ->
                        previewLine = BrainPreviewBridge.attachTo(
                            host, attempt.provider, attempt.mode).line
                    }
                }
            }
            val onProgress: (String) -> Unit = { line ->
                scope.launch(Dispatchers.Main) { progressLine = line }
            }
            val onPartial: (String) -> Unit = { text ->
                scope.launch(Dispatchers.Main) { partial = text }
            }
            val outcome: BrainOutcome = if (files.isNotEmpty()) {
                adapter.fileChat(prompt, files, onProgress, onPartial)
            } else {
                adapter.run(work, prompt, onProgress, onPartial)
            }
            val elapsed = System.currentTimeMillis() - start
            withContext(Dispatchers.Main) {
                busy = false
                loggedIn = JarvisBrain.loggedIn()
                val skipLine = if (skipped.isNotEmpty())
                    "\nSkip hui file: " + skipped.joinToString(", ") else ""
                when (outcome) {
                    is BrainOutcome.Success -> {
                        val gallery = if (outcome.files.isNotEmpty())
                            withContext(Dispatchers.IO) {
                                BrainMediaSaver.saveAll(context, outcome.files)
                            } else emptyList()
                        val mediaLine = if (outcome.files.isNotEmpty())
                            "\n" + BrainMediaPolicy.mediaLine(
                                work,
                                outcome.files.map {
                                    it.fileName.ifBlank { it.localPath }
                                },
                                gallery, outcome.countMismatch)
                        else ""
                        lastFiles = outcome.files
                        if (outcome.files.isNotEmpty()) showPopup = true
                        result = outcome.text.ifBlank {
                            "Brain se khaali jawab aaya bhai."
                        } + mediaLine + skipLine
                        statusLine = "✅ Ho gaya ${elapsed / 1000}s me — " +
                            "${BrainTestPolicy.providerName(outcome.provider)} " +
                            "(${outcome.mode}), ${outcome.attempts} try."
                        saveReport(BrainTestPolicy.entry(
                            nowMs = System.currentTimeMillis(),
                            kind = BrainTestPolicy.kindFor(work),
                            prompt = prompt,
                            provider = outcome.provider,
                            mode = outcome.mode,
                            attempts = outcome.attempts,
                            elapsedMs = elapsed,
                            success = true, code = "",
                            line = outcome.text.take(200)))
                    }
                    is BrainOutcome.Failure -> {
                        result = "❌ FAILED — 1 minute tak try kiya, " +
                            "phir bhi nahi hua bhai. Report me save " +
                            "kar diya hai.\n" + outcome.line + skipLine
                        statusLine = "❌ Failed ${elapsed / 1000}s me — " +
                            "${outcome.attempts} try, wajah upar result " +
                            "me aur report me save hai."
                        saveReport(BrainTestPolicy.entry(
                            nowMs = System.currentTimeMillis(),
                            kind = BrainTestPolicy.kindFor(work),
                            prompt = prompt,
                            provider = lastAttempt?.provider ?: "",
                            mode = lastAttempt?.mode ?: "",
                            attempts = outcome.attempts,
                            elapsedMs = elapsed,
                            success = false, code = outcome.code,
                            line = outcome.line))
                    }
                }
                if (outcome is BrainOutcome.Success) {
                    input = ""
                    pickedUris = emptyList()
                }
            }
          } catch (ce: kotlinx.coroutines.CancellationException) {
            withContext(Dispatchers.Main) {
                busy = false
                queueEntries = BrainWorkQueue.snapshot()
                result = "❌ " + Gap212Policy
                    .cancelledFailureLine(workLabelForCancel())
                statusLine = "Kaam roka gaya — wajah upar hai."
            }
          } catch (e: Exception) {
            JarvisStateRepository.addDiagnostic(
                "brain", "BRAIN_TEST_FAIL",
                "send fail: ${e.message}")
            withContext(Dispatchers.Main) {
                busy = false
                queueEntries = BrainWorkQueue.snapshot()
                result = "❌ FAILED — kaam beech me ruk gaya bhai. " +
                    "Wajah: ${e.message ?: "unknown"}. Dobara " +
                    "Send dabao, main phir koshish karunga."
                statusLine = "❌ Failed — wajah upar result me hai."
            }
          }
        }
    }


    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Brain Test", fontSize = 20.sp, fontWeight = FontWeight.Bold,
            color = JarvisTheme.Ink)
        Text(
            "Auto provider: login/guest haalat dekh ke jo chal sakta " +
                "hai wahi khud chunege. Fail ho to 1 minute tak try, " +
                "phir FAILED report me save. Password/OTP save nahi hota.",
            fontSize = 12.sp, color = JarvisTheme.Muted)

        // ---------- RESULT upar ----------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Result", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(result, fontSize = 14.sp, color = JarvisTheme.Ink)
                if (partial.isNotBlank()) {
                    Text("Reply aa raha hai (live): $partial",
                        fontSize = 12.sp, color = JarvisTheme.Muted)
                }
                if (statusLine.isNotBlank()) {
                    Text(statusLine, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                if (busy) {
                    Text(BrainTestPolicy.windowLine(sendStartMs, tickMs),
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                // 2.1.2 D182 ek-kaam cancel: queue list asal,
                // har kaam alag roko. Chalta kaam rokne par
                // SDK killAll seema saaf likhi hai.
                queueEntries.forEach { entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.SpaceBetween
                    ) {
                        Text(
                            (if (entry.state ==
                                BrainWorkQueue.EntryState.RUNNING)
                                "Chal raha: " else "Queue me: ") +
                                entry.label,
                            fontSize = 12.sp)
                        OutlinedButton(onClick = {
                            val running = entry.state ==
                                BrainWorkQueue.EntryState.RUNNING
                            if (BrainWorkQueue.cancel(entry.id)) {
                                if (running) JarvisBrain.killAll()
                                statusLine = Gap212Policy
                                    .cancelLine(running)
                            } else {
                                statusLine = "Wo kaam pehle hi " +
                                    "khatm ho gaya bhai."
                            }
                            queueEntries =
                                BrainWorkQueue.snapshot()
                        }) { Text("Ye kaam roko") }
                    }
                }
                if (queueEntries.any {
                        it.state ==
                            BrainWorkQueue.EntryState.RUNNING }) {
                    Text(
                        "Sach seema: apne system me ek kaam alag cancel " +
                            "nahi hota, killAll hi hai — chalta " +
                            "kaam rokne par saari Brain lane band " +
                            "hongi.",
                        fontSize = 11.sp, color = JarvisTheme.Muted)
                }
            }
        }

        // ---------- Signin + teeno status ----------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Signin — teeno (Gemini + Flow + ChatGPT)",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                BrainTestPolicy.teenoStatus(loggedIn, stateMap, verified)
                    .forEach { st ->
                        Text(st.line, fontSize = 13.sp,
                            fontWeight = if (st.signedIn)
                                FontWeight.SemiBold else FontWeight.Normal)
                    }
                // 2.3.0: ek hi signin rasta — full-screen kaam
                // wala browser, one tap teeno automatic.
                Button(
                    enabled = !signinBusy,
                    onClick = {
                        signinStatus = SigninVerifyPolicy.startLine()
                        if (!SigninCoordinator.start(context)) {
                            signinStatus = "Signin screen nahi khuli " +
                                "bhai — Jarvis dobara khol kar try karo."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Ek baar signin — pura browser " +
                        "(teeno automatic)")
                }
                if (signinStatus.isNotBlank()) {
                    Text(signinStatus, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                // 2.3.2 SDK asal test: guest lane se asal sawal,
                // jawab+samay sach. Seema bhi saamne likhi.
                var sdkTestLine by remember { mutableStateOf("") }
                Text(
                    com.jarvis.autonomous.agent.SdkLane232.seemaLine(),
                    fontSize = 12.sp)
                OutlinedButton(
                    onClick = {
                        sdkTestLine = "SDK test chal raha hai bhai…"
                        com.jarvis.autonomous.agent.GeminiGuestSdkLane
                            .asalTest { line -> sdkTestLine = line }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("SDK asal test — guest lane jawab de") }
                if (sdkTestLine.isNotBlank()) {
                    Text(sdkTestLine, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // ---------- Chat khana + upload + send ----------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Yahan likho — chat / image banao / " +
                        "video banao / sawal") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2, maxLines = 5
                )
                if (pickedUris.isNotEmpty()) {
                    pickedUris.forEach { uri ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("📎 " + fileNameOf(uri), fontSize = 12.sp,
                                modifier = Modifier.weight(1f))
                            OutlinedButton(
                                onClick = {
                                    pickedUris = pickedUris - uri
                                }
                            ) { Text("Hatao", fontSize = 12.sp) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !busy,
                        onClick = { uploadLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Upload — image/file/doc/audio/video") }
                    Button(
                        enabled = !busy &&
                            (input.isNotBlank() || pickedUris.isNotEmpty()),
                        onClick = { send() },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (busy) "Chal raha hai…" else "Send") }
                }
                if (!prefs.brainEnabled) {
                    Text("Note: Brain Settings me OFF hai — Brain Test " +
                        "send phir bhi chalega kyunki tum khud test " +
                        "kar rahe ho.", fontSize = 12.sp)
                }
            }
        }

        // ---------- LIVE preview niche ----------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Live browser — Jarvis ka apna alag browser " +
                    "(user ke browser se alag)",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("Do browser hain bhai: ek tumhara (tumhara " +
                    "kaam), ek Jarvis ka apna (Jarvis ka kaam — " +
                    "chat/image/video/signin sab isi me).",
                    fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        fullScreenBrowser = !fullScreenBrowser
                    }) {
                        Text(if (fullScreenBrowser)
                            "Chhota karo" else "Full screen dekho")
                    }
                    OutlinedButton(onClick = { showPopup = true }) {
                        Text("Popup me dikhao")
                    }
                }
                // ASAL BROWSER: SDK container yahi reparent hota hai
                AndroidView(
                    // 2.0.9: factory me state write nahi (composition
                    // ke beech state badalna crash/loop ka raasta
                    // tha) — host sirf banta hai; 2.1.1 attach ek
                    // baar host bante hi + kaam/signin tick par.
                    factory = { ctx -> FrameLayout(ctx) },
                    update = { host ->
                        if (previewHost !== host) previewHost = host
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (fullScreenBrowser)
                            LocalConfiguration.current.screenHeightDp.dp
                        else 420.dp)
                )
                if (previewLine.isNotBlank()) {
                    Text(previewLine, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                if (chosenLine.isNotBlank()) {
                    Text(chosenLine, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                if (busy) {
                    Text(BrainTestPolicy.windowLine(sendStartMs, tickMs),
                        fontSize = 12.sp)
                }
                if (progressLine.isNotBlank()) {
                    Text("Status: $progressLine", fontSize = 12.sp)
                }
                if (partial.isNotBlank()) {
                    Text("Partial reply (live fetch): $partial",
                        fontSize = 12.sp)
                }
                BrainTestPolicy.previewLines(stateMap, loggedIn)
                    .forEach { line ->
                        Text(line, fontSize = 12.sp,
                            color = JarvisTheme.Ink)
                    }
                Text(BrainTestPolicy.previewSeemaLine(), fontSize = 11.sp,
                    color = JarvisTheme.Muted)
            }
        }

        // C8 + 2.3.3 Lane-2: show-popup ab shared composable hai
        // (JarvisShowPopup233, isi file me neeche) — Brain Test aur
        // Command chat dono wahi asal popup kholte hain.
        if (showPopup) {
            JarvisShowPopup233(
                bodyText = result,
                files = lastFiles,
                links = (com.jarvis.autonomous.agent
                    .OwnLaneEngine.lastFetch["links"]
                    as? List<*>)?.mapNotNull { it as? String }
                    ?: emptyList(),
                onDismiss = { showPopup = false },
                onSaveLine = { statusLine = it }
            )
        }

        // ---------- Report ----------
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Report (aakhri ${report.size})",
                        fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    OutlinedButton(
                        enabled = report.isNotEmpty(),
                        onClick = {
                            val clipboard = context.getSystemService(
                                android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            clipboard.setPrimaryClip(
                                android.content.ClipData.newPlainText(
                                    "brain-test-report",
                                    BrainTestPolicy.reportText(report)))
                            statusLine = "Report copy ho gayi bhai — " +
                                "jahan bhejna hai paste kar do. Logs " +
                                "section me bhi BRAIN_TEST_RESULT hai."
                        }
                    ) { Text("Report copy", fontSize = 12.sp) }
                }
                if (report.isEmpty()) {
                    Text("Abhi koi send nahi hua — pehla send yahan " +
                        "save hoga, fail wala FAILED hoke.",
                        fontSize = 12.sp, color = JarvisTheme.Muted)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        report.forEach { entry ->
                            Text(BrainTestPolicy.reportLine(entry),
                                fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2.3.3 Lane-2 — asal show-popup, ek hi jagah: Brain Test aur
 * Command chat ke asal result (media/file/website) dono yahi
 * kholte hain. Image thumbnail, video player, website WebView,
 * Download/Save par saver ka asal result (PopupSave232 sach
 * line — jhootha "save ho gaya" kabhi nahi). Website khulte hi
 * wahi page HUD mini-screen par bhi jata hai
 * (JarvisStateRepository.setMiniScreenUrl). Password/OTP yahan
 * kabhi nahi; koi fetch/poll nahi (idle 0).
 */
@Composable
fun JarvisShowPopup233(
    bodyText: String,
    files: List<BrainMedia>,
    links: List<String>,
    onDismiss: () -> Unit,
    onSaveLine: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saveLine by remember { mutableStateOf("") }
    var popupLink by remember { mutableStateOf<String?>(null) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Jarvis ne dikhaya",
                    fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(bodyText, fontSize = 14.sp)
                if (saveLine.isNotBlank()) {
                    Text(saveLine, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                files.forEach { f ->
                    val isImage = f.kind == "image" ||
                        f.mime.startsWith("image") ||
                        f.localPath.endsWith(".png", true) ||
                        f.localPath.endsWith(".jpg", true)
                    val isVideo = f.kind == "video" ||
                        f.mime.startsWith("video") ||
                        f.localPath.endsWith(".mp4", true)
                    if (isImage && f.localPath.isNotBlank()) {
                        val bmp = remember(f.localPath) {
                            runCatching {
                                android.graphics.BitmapFactory
                                    .decodeFile(f.localPath)
                            }.getOrNull()
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = f.fileName,
                                modifier = Modifier.fillMaxWidth()
                                    .heightIn(max = 420.dp),
                                contentScale = ContentScale.Fit)
                        } else {
                            Text("Image file hai bhai par preview " +
                                "nahi khula — Download/Save karke " +
                                "gallery me dekho.",
                                fontSize = 12.sp)
                        }
                    }
                    if (isVideo && f.localPath.isNotBlank()) {
                        AndroidView(
                            factory = { ctx ->
                                android.widget.VideoView(ctx).apply {
                                    setVideoPath(f.localPath)
                                    setMediaController(
                                        android.widget
                                            .MediaController(ctx)
                                            .also {
                                                it.setAnchorView(this)
                                            })
                                    setOnPreparedListener { it.start() }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                                .height(300.dp))
                    }
                    Text("File: " + f.fileName.ifBlank {
                        f.localPath }, fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement =
                        Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch {
                                val saved = withContext(
                                    Dispatchers.IO) {
                                    BrainMediaSaver.saveAll(
                                        context, listOf(f))
                                }
                                val line =
                                    com.jarvis.autonomous.agent
                                        .PopupSave232.saveLine(
                                            saved, f.fileName)
                                saveLine = line
                                onSaveLine(line)
                            }
                        }) { Text("Download / Save karo") }
                    }
                }
                links.take(6).forEach { link ->
                    OutlinedButton(onClick = {
                        popupLink = link
                        // 2.3.3: jo page popup me khula, wahi HUD
                        // mini-screen par bhi — asal page, mock nahi.
                        JarvisStateRepository.setMiniScreenUrl(
                            BrowserLane233.miniScreenUrl(link))
                    }) { Text("Website popup me dekho: " +
                        link.take(48)) }
                }
                popupLink?.let { link ->
                    AndroidView(
                        factory = { ctx ->
                            android.webkit.WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                webViewClient =
                                    android.webkit.WebViewClient()
                                loadUrl(link)
                            }
                        },
                        update = { wv ->
                            if (wv.url != link) wv.loadUrl(link)
                        },
                        modifier = Modifier.fillMaxWidth()
                            .height(420.dp))
                }
                if (files.isEmpty() && links.isEmpty()) {
                    Text("Media file aaye to yahan download/" +
                        "save button milega bhai. Code/file/" +
                        "pdf ka pura text upar dikh raha hai.",
                        fontSize = 12.sp)
                }
                OutlinedButton(onClick = onDismiss) {
                    Text("Band karo")
                }
            }
        }
    }
}

/**
 * 2.3.3 Lane-2: Command chat message se popup ki asal file
 * (local media/file path ho to) — BrainMedia wahi jo Brain
 * Test popup samajhta hai. Link ho to khaali (links alag).
 */
fun popupFilesForMessage233(message: String): List<BrainMedia> {
    val t = BrowserLane233.popupTarget(message) ?: return emptyList()
    if (!t.value.startsWith("/")) return emptyList()
    return listOf(BrainMedia(
        kind = t.kind,
        fileName = t.value.substringAfterLast('/'),
        localPath = t.value))
}

/** Command chat message se popup ka asal link (website/media). */
fun popupLinksForMessage233(message: String): List<String> {
    val t = BrowserLane233.popupTarget(message) ?: return emptyList()
    return if (t.value.startsWith("http")) listOf(t.value)
    else emptyList()
}

/** "Gemini,Flow|timestamp" -> naam list (credential kabhi nahi). */
private fun parseVerified(raw: String): List<String> =
    raw.substringBefore("|").split(",")
        .map { it.trim() }.filter { it.isNotBlank() }
