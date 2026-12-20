package com.jarvis.autonomous.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.agent.AiStudioKeyFetcher
import com.jarvis.autonomous.agent.ApiKeyConsent239
import com.jarvis.autonomous.agent.EngineUpkeep237
import com.jarvis.autonomous.agent.GateRecordUi239
import com.jarvis.autonomous.agent.LoginGate238
import com.jarvis.autonomous.agent.PlanHandler239
import com.jarvis.autonomous.agent.BrainCallback
import com.jarvis.autonomous.agent.SigninCoordinator
import com.jarvis.autonomous.agent.SigninVerifyPolicy
import com.jarvis.autonomous.agent.GeminiGuestSdkLane
import com.jarvis.autonomous.agent.GeminiSdkPolicy
import com.jarvis.autonomous.agent.JarvisBrainTestRunner
import com.jarvis.autonomous.agent.PendingBrainTask
import com.jarvis.autonomous.agent.BrainLaneProvider
import com.jarvis.autonomous.agent.BrainMode
import com.jarvis.autonomous.agent.BrainOutcome
import com.jarvis.autonomous.agent.BrainRouting
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.BrainWork
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.JarvisPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 2.0.5-PRO (vc170) — Brain hybrid settings card.
 * Provider choice (Auto/ChatGPT/Gemini/Flow/AI Mode) + mode choice
 * (Login/Guest) user khud chunta hai; login button; loggedIn haalat;
 * AI Studio key khud ban ke set; guest key sach; SDK ke saare kaam
 * (library/section/flowSettings/selfHelp/command/profile/control/
 * file/analyze/gadbadi/killAll) Jarvis ke andar se.
 * Risk/quota/Brain-only label imaandaar saaf.
 */
/**
 * 2.4.4 P9 BrainSettings refresh faisla (pure): dusri
 * screen se consent record badla ho tabhi tick naya
 * record par jaye; record wahi ho to user ka haath se
 * hataya tick ON_RESUME par wapas nahi lagega.
 */
internal object BrainRefresh244 {
    fun tickRefresh(
        puranaRecord: ApiKeyConsentRecord243.Record?,
        nayaRecord: ApiKeyConsentRecord243.Record?,
        puranaTick: Boolean,
        keyLagi: Boolean
    ): Boolean =
        if (nayaRecord == puranaRecord) puranaTick
        else ApiKeyConsentRecord243.defaultTick(
            nayaRecord, keyLagi)
}

@Composable
fun BrainSettingsCard(prefs: JarvisPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var brainOn by remember { mutableStateOf(prefs.brainEnabled) }
    var laneProvider by remember { mutableStateOf(prefs.brainLaneProvider) }
    var brainMode by remember { mutableStateOf(prefs.brainMode) }
    var status by remember { mutableStateOf("") }
    // 2.4.4 P9 rang: status rang haalat se (Banner243
    // rangNaam asal caller), fail par hari safalta nahi.
    var statusHaalat by remember {
        mutableStateOf(Banner243.Haalat.PARTIAL)
    }
    var busy by remember { mutableStateOf(false) }
    var commandText by remember { mutableStateOf("") }
    var pendingConfirm by remember { mutableStateOf<String?>(null) }
    var loggedIn by remember { mutableStateOf(JarvisBrain.loggedIn()) }
    // 2.3.9 A7: API-key consent — bina haan key save nahi.
    // 2.4.3 L3: default tick asal record+key par, save ke
    // baad har haal reset (dursi key bina nayi haan nahi).
    var consentRecord by remember {
        mutableStateOf(prefs.apiKeyConsent())
    }
    var keyConsent by remember {
        mutableStateOf(
            ApiKeyConsentRecord243.defaultTick(
                prefs.apiKeyConsent(),
                prefs.apiKey.isNotBlank()))
    }
    // 2.3.9 A6: gate record UI taza karne ka counter.
    var gateRefresh by remember { mutableStateOf(0) }

    // 2.4.4 P9: dusri screen (key card/settings/
    // onboarding) se key/record/brain haalat badli ho
    // to wapas aane par taza sach — remember purana
    // consent/brain haal na dikhaye. User ka hataya
    // tick record na badle to kayam (BrainRefresh244).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val nayaRecord = prefs.apiKeyConsent()
                keyConsent = BrainRefresh244.tickRefresh(
                    puranaRecord = consentRecord,
                    nayaRecord = nayaRecord,
                    puranaTick = keyConsent,
                    keyLagi = prefs.apiKey.isNotBlank())
                consentRecord = nayaRecord
                brainOn = prefs.brainEnabled
                laneProvider = prefs.brainLaneProvider
                brainMode = prefs.brainMode
                loggedIn = JarvisBrain.loggedIn()
                gateRefresh++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun showOutcome(outcome: BrainOutcome) {
        statusHaalat = when (outcome) {
            is BrainOutcome.Success -> Banner243.Haalat.SAFAL
            is BrainOutcome.Failure -> Banner243.Haalat.FAIL
        }
        status = when (outcome) {
            is BrainOutcome.Success -> {
                val filesLine = if (outcome.files.isNotEmpty()) {
                    "Taiyaar file: " + outcome.files.joinToString {
                        it.fileName.ifBlank { it.localPath }
                    } + if (outcome.files.any { it.fileUri.isNotBlank() })
                        " (Downloads me hai, wahan se kholo/share karo)" else ""
                } else ""
                listOf(outcome.text, filesLine,
                    if (outcome.countMismatch.isNotBlank())
                        "Note: ${outcome.countMismatch}" else "",
                    if (outcome.settingsReport.isNotBlank())
                        "Setting report: ${outcome.settingsReport}" else ""
                ).filter { it.isNotBlank() }.joinToString("\n")
                    .ifBlank { "Brain se khaali jawab aaya bhai." }
            }
            is BrainOutcome.Failure -> outcome.line
        }
        busy = false
        loggedIn = JarvisBrain.loggedIn()
    }

    fun runBrain(block: suspend () -> BrainOutcome) {
        if (busy) return
        busy = true
        statusHaalat = Banner243.Haalat.PARTIAL
        status = "Brain kaam kar raha hai…"
        scope.launch(Dispatchers.IO) {
            val outcome = runCatching { block() }.getOrElse {
                BrainOutcome.Failure("failed", BrainRouting.errorLine("", it.message ?: ""))
            }
            withContext(Dispatchers.Main) { showOutcome(outcome) }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        statusHaalat = Banner243.Haalat.PARTIAL
        status = "File Brain ko bheji ja rahi hai…"
        // Strict choice (G-9): LOGIN chuna to file login lane se hi,
        // bina bole guest upload kabhi nahi. Auto+login session ho to login.
        val useLogin = brainMode == BrainMode.LOGIN ||
            (brainMode == BrainMode.AUTO && JarvisBrain.loggedIn())
        val provider = if (useLogin) {
            BrainRouting.sdkProvider(BrainWork.FILE, laneProvider)
                .takeIf { it != "aimode" } ?: "gemini"
        } else "aimode"
        JarvisBrain.chatWithUris(
            context, provider,
            if (useLogin) "login" else "guest",
            "Is file ka saar batao, mukhya baatein saaf Hinglish me.",
            uris,
            object : BrainCallback {
                override fun onResult(result: Map<String, Any?>) {
                    val parsed = BrainRouting.parseResult(result)
                    scope.launch(Dispatchers.Main) {
                        statusHaalat = Banner243.Haalat.PARTIAL
                        status = parsed.text.ifBlank { "File ka jawab khaali aaya bhai." }
                        busy = false
                    }
                }
                override fun onError(code: String, wajah: String) {
                    scope.launch(Dispatchers.Main) {
                        statusHaalat = Banner243.Haalat.FAIL
                        status = BrainRouting.errorLine(code, wajah)
                        busy = false
                    }
                }
                override fun onHumanRequired(wajah: String) {
                    scope.launch(Dispatchers.Main) {
                        statusHaalat = Banner243.Haalat.FAIL
                        status = BrainRouting.errorLine("human_required", wajah)
                        busy = false
                    }
                }
            }
        )
    }

    val analyzeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runBrain {
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } ?: return@runBrain BrainOutcome.Failure(
                "bad_request", "File padhi nahi gayi bhai — dusri file chuno."
            )
            val name = runCatching {
                context.contentResolver.query(uri,
                    arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "file.bin"
            JarvisBrain.adapter(prefs).analyze(
                name, bytes, "Is file ka saar aur mukhya baatein batao."
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Brain, bina key (hybrid)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        "Chat/research/image/video/website/code/long-term Brain se; " +
                            "phone ke kaam (executor) tumhari API key se.",
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = brainOn,
                    onCheckedChange = {
                        brainOn = it
                        prefs.brainEnabled = it
                        JarvisBrain.setEnabled(it)
                        statusHaalat = Banner243.Haalat.PARTIAL
                        status = if (it) "Brain ON — chat/research/image/video Brain se chalega."
                        else "Brain OFF — sab kaam API key se chalega."
                    }
                )
            }
            Text(
                "Jarvis apna system v${JarvisBrain.version()} — Gemini/AI Mode/ChatGPT/Flow apni lane se, koi bahari SDK nahi. " +
                    "Login haalat: ${if (loggedIn) "login hai ✅" else "login nahi hai — guest chalega"}",
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            BrainRouting.brainOnlyLabel(
                prefs.apiKey.isNotBlank(), brainOn, prefs.provider == AiProvider.BRAIN
            )?.let { Text(it, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            Text(
                "Sach seema: muft quota chhota hai (ChatGPT image ~2-3/roz, Flow ~50 credit/roz, " +
                    "watermark aa sakta hai). Automation se account restrict/ban ka risk asal hai — " +
                    "ho sake to alag (dedicated) account use karo. Password/OTP/captcha hamesha " +
                    "tum khud doge.",
                fontSize = 12.sp
            )

            Text("Provider (Auto = sifarish, kuch chunna zaroori nahi):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BrainLaneProvider.entries.forEach { p ->
                    FilterChip(
                        selected = laneProvider == p,
                        onClick = {
                            laneProvider = p
                            prefs.brainLaneProvider = p
                        },
                        label = { Text(p.displayName, fontSize = 12.sp) }
                    )
                }
            }
            Text("Mode (Auto = sifarish):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BrainMode.entries.forEach { m ->
                    FilterChip(
                        selected = brainMode == m,
                        onClick = {
                            brainMode = m
                            prefs.brainMode = m
                        },
                        label = { Text(m.displayName, fontSize = 12.sp) }
                    )
                }
            }
            Text(
                "Auto me Jarvis kaam dekh kar khud sahi rasta chunta hai aur ek " +
                    "rasta atke to khud dusra chalata hai — aapko kuch chunna ya " +
                    "dekhna nahi padega, sirf jawab milega. Yahan khud choice " +
                    "chunoge to wahi strict chalegi, bina bole dusra rasta nahi.",
                fontSize = 12.sp
            )

            Text(
                "Live bolna default hai bhai — mic tap par Gemini 4 Live " +
                    "(tumhari apni key), na chale to Swara wajah ke saath. " +
                    GeminiGuestSdkLane.versionLine() + ". " +
                    GeminiSdkPolicy.sachLine(),
                fontSize = 12.sp
            )
            // 2.3.0: ek hi signin rasta — full-screen kaam wala
            // browser, user khud login, one tap teeno automatic.
            Button(
                enabled = !busy,
                onClick = {
                    statusHaalat = Banner243.Haalat.PARTIAL
                    status = SigninVerifyPolicy.startLine()
                    if (!SigninCoordinator.start(context)) {
                        statusHaalat = Banner243.Haalat.FAIL
                        status = "Signin screen nahi khuli bhai — " +
                            "Jarvis dobara khol kar try karo."
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Ek baar signin — pura browser (teeno automatic)") }

            // 2.3.9 A7 API-key consent chetaavni: key user ki,
            // kharch/quota sach, key kabhi show/log nahi.
            // Consent bina neeche wala save button band hai.
            Text("API key — pehle samajh lo bhai:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            ApiKeyConsent239.chetaavniLines().forEach { line ->
                Text("• $line", fontSize = 12.sp)
            }
            Text(
                ApiKeyConsent239.sachLine(prefs.apiKey.isNotBlank()),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            Text(
                ApiKeyConsentRecord243.sachLine(
                    consentRecord, prefs.apiKey.isNotBlank()),
                fontSize = 12.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = keyConsent,
                    onCheckedChange = { keyConsent = it }
                )
                Text(ApiKeyConsent239.consentLabel(), fontSize = 12.sp)
            }
            if (!ApiKeyConsent239.saveChale(keyConsent)) {
                Text(ApiKeyConsent239.rokLine(), fontSize = 12.sp)
            }

            Button(
                enabled = !busy && ApiKeyConsent239.saveChale(keyConsent),
                onClick = {
                    busy = true
                    statusHaalat = Banner243.Haalat.PARTIAL
                    status = "AI Studio khul raha hai background me — signin hua hoga to " +
                        "key khud ban ke set ho jayegi…"
                    scope.launch(Dispatchers.IO) {
                        val result = AiStudioKeyFetcher(context, prefs)
                            .fetchAndSave("aistudio_brain")
                        withContext(Dispatchers.Main) {
                            statusHaalat = when (result) {
                                is AiStudioKeyFetcher.Result.Saved ->
                                    Banner243.Haalat.SAFAL
                                is AiStudioKeyFetcher.Result.Failed ->
                                    Banner243.Haalat.FAIL
                            }
                            status = when (result) {
                                is AiStudioKeyFetcher.Result.Saved -> result.line
                                is AiStudioKeyFetcher.Result.Failed -> result.line
                            }
                            // Save khatam — consent tick har
                            // haal reset, record taza padho.
                            keyConsent = false
                            consentRecord = prefs.apiKeyConsent()
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("AI Studio se API key khud banao aur set karo") }

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    statusHaalat = Banner243.Haalat.FAIL
                    status = AiStudioKeyFetcher(context, prefs).guestKeyAttempt().let {
                        (it as AiStudioKeyFetcher.Result.Failed).line
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Guest helper se API key try karo") }

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    statusHaalat = Banner243.Haalat.PARTIAL
                    status = "Apna system pura test chal raha hai — guest, auto, image, decide…"
                    scope.launch(Dispatchers.IO) {
                        val steps = JarvisBrainTestRunner.runBasic(prefs)
                        withContext(Dispatchers.Main) {
                            statusHaalat = Banner243.Haalat.PARTIAL
                            status = JarvisBrainTestRunner.report(steps)
                            busy = false
                            loggedIn = JarvisBrain.loggedIn()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Apna system test — guest/auto/image/reply") }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    busy = true
                    statusHaalat = Banner243.Haalat.PARTIAL
                    status = "Video test chal raha hai — Flow credit kharch hoga…"
                    scope.launch(Dispatchers.IO) {
                        val step = JarvisBrainTestRunner.runVideo(prefs)
                        withContext(Dispatchers.Main) {
                            statusHaalat = Banner243.Haalat.PARTIAL
                            status = JarvisBrainTestRunner.report(listOf(step))
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Video test (credit lagega, login chahiye)") }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { runBrain { JarvisBrain.adapter(prefs).library() } },
                    modifier = Modifier.weight(1f)
                ) { Text("Library", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { runBrain { JarvisBrain.adapter(prefs).section("new") } },
                    modifier = Modifier.weight(1f)
                ) { Text("Naya section", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            JarvisBrain.adapter(prefs).flowSettings(
                                mapOf("ratio" to "9:16", "count" to "x1",
                                    "model" to "Veo 3.1 Lite", "quality" to "720p")
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Flow setting", fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { fileLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("File sawal", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { analyzeLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("File analyze", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            JarvisBrain.adapter(prefs).selfHelp(
                                "Brain lane atki hai, aage badhne ke liye salah do."
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Helper salah", fontSize = 12.sp) }
            }

            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Brain command (jaise: Gemini par mausam batao)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy && commandText.isNotBlank(),
                    onClick = {
                        val cmd = commandText
                        runBrain {
                            val out = JarvisBrain.adapter(prefs).command(cmd)
                            if (out is BrainOutcome.Success &&
                                out.state == "confirmation_chahiye") {
                                withContext(Dispatchers.Main) { pendingConfirm = cmd }
                            }
                            out
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Command chalao", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val plan = JarvisBrain.commandPlan(commandText)
                        statusHaalat = Banner243.Haalat.PARTIAL
                        status = "Plan: " + (plan["plan_text"]?.toString()
                            ?: plan.toString().take(300))
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Command plan", fontSize = 12.sp) }
            }
            if (pendingConfirm != null) {
                Button(
                    enabled = !busy,
                    onClick = {
                        val cmd = pendingConfirm!!
                        pendingConfirm = null
                        runBrain { JarvisBrain.adapter(prefs).command(cmd, confirmed = true) }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Haan, ye command karo") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            JarvisBrain.adapter(prefs).control(
                                "library.list", mapOf("provider" to "Gemini")
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Control: library", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        statusHaalat = Banner243.Haalat.PARTIAL
                        status = JarvisBrain.stateLine()
                        loggedIn = JarvisBrain.loggedIn()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Brain haalat", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val report = JarvisBrain.gadbadiReport()
                        val clipboard = context.getSystemService(
                            android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        clipboard.setPrimaryClip(
                            android.content.ClipData.newPlainText("gadbadi", report))
                        statusHaalat = Banner243.Haalat.SAFAL
                        status = "Gadbadi report copy ho gayi bhai — jahan bhejna hai paste kar do.\n" +
                            report.take(600)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Gadbadi copy", fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            // Guide S6 profile dhacha (G-2 fix).
                            JarvisBrain.adapter(prefs).saveSettingProfile(
                                mapOf(
                                    "name" to "jarvis-default",
                                    "model_id" to laneProvider.sdkName,
                                    "profile" to "jarvis-default",
                                    "requested_model" to laneProvider.sdkName,
                                    "strict" to (laneProvider != BrainLaneProvider.AUTO),
                                    "flow_settings" to mapOf(
                                        "ratio" to "9:16", "count" to "x1",
                                        "model" to "Veo 3.1 Lite")
                                )
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Profile save", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { runBrain { JarvisBrain.adapter(prefs).settingProfiles() } },
                    modifier = Modifier.weight(1f)
                ) { Text("Profile list", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            JarvisBrain.adapter(prefs).applySettingProfile("jarvis-default")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Profile lagao", fontSize = 12.sp) }
            }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    runBrain {
                        JarvisBrain.adapter(prefs).chatWithSettingProfile(
                            "jarvis-default", "Namaste, ek line me jawab do.")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Profile se jawab lao") }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    JarvisBrain.killAll()
                    statusHaalat = Banner243.Haalat.PARTIAL
                    status = "Brain band kar diya — dobara chalane ke liye Brain test dabao."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Brain band karo (killAll)") }

            // 2.3.9 human_required hal (LoginGate238): guest
            // alternative pehle, full-screen signin ek baar
            // sirf rasta na bache tab, purana HUD popup nahi.
            Text("Login atke to kya hoga bhai:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(
                LoginGate238.sachLine(
                    LoginGate238.faisla(
                        "human_required", "", alternativeGuestBacha = true
                    )
                ),
                fontSize = 12.sp
            )
            Text(
                "Guest rasta bhi na bache tabhi: " +
                    LoginGate238.sachLine(LoginGate238.Faisla.OPEN_SIGNIN_ONCE) +
                    " Purana chhota HUD popup wala rasta band hai — signin hamesha pure browser me, ek baar.",
                fontSize = 12.sp
            )
            Text(
                LoginGate238.sachLine(LoginGate238.Faisla.CAPTCHA_VISIBLE),
                fontSize = 12.sp
            )

            // 2.3.9 A6 gate record UI: asal record
            // EngineUpkeep237.gateRecords se (khaali ho to sach
            // khaali-state, jhootha data kabhi nahi).
            Text("Gate faisle (tumhari haan/na ka record):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            val gateRecords = remember(gateRefresh) {
                runCatching { EngineUpkeep237.gateRecords() }
                    .getOrDefault(emptyList())
            }
            Text(
                PlanHandler239.gateSachLine(
                    gateRecords.size,
                    gateRecords.count { it.approved },
                    gateRecords.count { !it.approved }
                ),
                fontSize = 12.sp
            )
            gateRecords.takeLast(10).reversed().forEach { record ->
                val dateLine = java.text.SimpleDateFormat(
                    "dd MMM, hh:mm a", java.util.Locale.getDefault()
                ).format(java.util.Date(record.atMs))
                Text(GateRecordUi239.line(record, dateLine), fontSize = 12.sp)
            }
            OutlinedButton(
                enabled = !busy,
                onClick = { gateRefresh++ },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Gate faisle taza karo") }

            if (status.isNotBlank()) {
                Text(
                    status, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    // 2.4.4 P9: rang haalat se, naam se rang.
                    color = when (
                        Banner243.rangNaam(statusHaalat)) {
                        "Success" -> JarvisTheme.Success
                        "Error" -> JarvisTheme.Error
                        else -> JarvisTheme.Accent
                    })
            }
        }
    }
}
