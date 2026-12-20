package com.jarvis.autonomous.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.agent.ApiKeyConsent239
import com.jarvis.autonomous.agent.LiveKey232
import com.jarvis.autonomous.agent.TrainedSach239
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.SellingPolicy2000
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.MuseSurfaces
import com.jarvis.autonomous.agent.GeminiBaat242
import com.jarvis.autonomous.data.OnboardingPolicy
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.service.JarvisForegroundService
import com.jarvis.autonomous.data.SemanticModelDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.77.0-PRO (vc142) — first-run setup checklist (CEO blocker 3).
 * Ek-ek step, wajah ke saath, skip/resume ke saath. State
 * JarvisPreferences me persisted hai; purane user ko ye kabhi nahi
 * dikhta (OnboardingPolicy.decide + MainActivity migration mark).
 * Koi step zabardasti nahi: har step skip ho sakta hai, "Baad me"
 * poori checklist band karke Jarvis Home se resume deta hai.
 */
@Composable
fun OnboardingScreen(
    prefs: JarvisPreferences,
    onFinish: () -> Unit,
    onSkip: () -> Unit,
    onOpenLicence: () -> Unit,
    onStarter: (String) -> Unit
) {
    val context = LocalContext.current
    var step by remember {
        mutableIntStateOf(OnboardingPolicy.resumeStep(prefs.onboardingStep))
    }
    fun goTo(next: Int) {
        step = OnboardingPolicy.resumeStep(next)
        prefs.onboardingStep = step
        if (prefs.onboardingState != "completed") {
            prefs.onboardingState = "in_progress"
        }
    }
    fun finish() {
        prefs.onboardingState = "completed"
        onFinish()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                OnboardingPolicy.progressLabel(step),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.Primary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = {
                prefs.onboardingState = "skipped"
                onSkip()
            }) { Text("Baad me karo") }
        }
        LinearProgressIndicator(
            progress = { (step + 1).toFloat() / OnboardingPolicy.STEPS.size },
            modifier = Modifier.fillMaxWidth()
        )

        when (OnboardingPolicy.STEPS[step]) {
            OnboardingPolicy.Step.WELCOME -> WelcomeStep()
            OnboardingPolicy.Step.LICENCE_PAIRING ->
                LicencePairingStep(prefs, onOpenLicence)
            OnboardingPolicy.Step.BYOK_KEY -> ByokStep(prefs)
            OnboardingPolicy.Step.PERMISSIONS -> PermissionsStep()
            OnboardingPolicy.Step.MODEL_DOWNLOAD -> ModelStep()
            OnboardingPolicy.Step.STARTERS -> StartersStep { starter ->
                prefs.onboardingState = "completed"
                onStarter(starter)
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (step > 0) {
                Button(
                    onClick = { goTo(step - 1) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisTheme.Muted
                    ),
                    modifier = Modifier.weight(1f)
                ) { Text("Peeche") }
            }
            if (step < OnboardingPolicy.STEPS.lastIndex) {
                Button(
                    onClick = { goTo(step + 1) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisTheme.Primary
                    ),
                    modifier = Modifier.weight(1f)
                ) { Text("Aage badho", color = JarvisTheme.OnDark) }
            } else {
                Button(
                    onClick = { finish() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisTheme.Primary
                    ),
                    modifier = Modifier.weight(1f)
                ) { Text("Setup poora — Jarvis kholo", color = JarvisTheme.OnDark) }
            }
        }
        Text(
            "Koi step abhi nahi karna to \"Aage badho\" dabao — baad me Jarvis Home se ye checklist dobara khul jayegi.",
            fontSize = 12.sp,
            color = JarvisTheme.Muted
        )
    }
}

@Composable
private fun StepCard(title: String, body: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            body()
        }
    }
}

@Composable
private fun WelcomeStep() {
    StepCard("Jarvis me swagat hai") {
        Text(
            "Hinglish pehle bhai — jaise tum bolo, waise hi jawab dunga, har bhasha chalegi. " +
                "Main tumhara phone wala saathi hoon — bol kar ya likh kar kaam batao, main karke dunga. " +
                "Pehle 2 minute ka setup kar lete hain, ek-ek karke, wajah ke saath. Kuch bhi zabardasti nahi hai.",
            fontSize = 13.sp
        )
        SellingPolicy2000.FIRST_RUN_LINES.forEach { line ->
            Text("• $line", fontSize = 12.sp)
        }
        Text("Tumhari privacy — saaf shabdon me:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        OnboardingPolicy.PRIVACY_LINES.forEach { line ->
            Text("• $line", fontSize = 12.sp)
        }
        // 2.3.9 A7 trained-memory sach pehle din se saaf.
        TrainedSach239.sachLines(0).drop(1).forEach { line ->
            Text("• $line", fontSize = 12.sp)
        }
    }
}

@Composable
private fun LicencePairingStep(prefs: JarvisPreferences, onOpenLicence: () -> Unit) {
    StepCard("Licence aur phone jodo") {
        Text(
            "1. Pehle licence key activate karo (Licence section). Key na ho to wahi se free licence milti hai.\n" +
                "2. Phir neeche \"Phone jodo\" dabao, code aaye to \"Confirm karo\" dabao — phone hub se jud jayega aur skills apne aap taiyaar ho jayengi.\n" +
                "Licence section se wapas aane par ye checklist yahi se aage badhegi.",
            fontSize = 13.sp
        )
        Button(
            onClick = onOpenLicence,
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
        ) { Text("Licence section kholo", color = JarvisTheme.OnDark) }
    }
    PairingCard(prefs)
}

@Composable
private fun ByokStep(prefs: JarvisPreferences) {
    val context = LocalContext.current
    var keyText by remember { mutableStateOf("") }
    // 2.3.9 A7: consent bina key save nahi. 2.4.3 L3:
    // default tick asal record+key par hi, nayi key text
    // par reset, save ke baad har haal reset.
    var consentRecord by remember {
        mutableStateOf(prefs.apiKeyConsent())
    }
    var keyConsent by remember {
        mutableStateOf(
            ApiKeyConsentRecord243.defaultTick(
                prefs.apiKeyConsent(),
                prefs.apiKey.isNotBlank()))
    }
    var message by remember {
        mutableStateOf(
            if (prefs.apiKey.isNotBlank()) "Key pehle se lagi hai ✅ — badalna ho to nayi paste karo."
            else ""
        )
    }
    // 2.4.4 P8: record-fail retry raasta (key dobara
    // nahi, tick + button).
    var recordFailPending by remember {
        mutableStateOf(false)
    }
    // 2.4.4 P9: dusri screen badlav ON_RESUME refresh.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                consentRecord = prefs.apiKeyConsent()
                keyConsent = KeyHaalatRefresh244.tickRefresh(
                    puranaTick = keyConsent,
                    keyText = keyText,
                    record = consentRecord,
                    keyLagi = prefs.apiKey.isNotBlank())
                if (consentRecord != null) {
                    recordFailPending = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    StepCard("Apni Gemini key lagao (muft hai) — ya Brain bina key") {
        Text(
            "Key na ho to bhi Jarvis chalega: Brain (bina key) guest mode me " +
                "chat/research chalata hai. Key lagane se phone ke kaam tez hote hain. " +
                "Settings → AI Brain → Brain card me provider/mode chun sakte ho, " +
                "aur signin ke baad AI Studio se key khud ban ke set bhi ho jati hai.",
            fontSize = 13.sp
        )
        OnboardingPolicy.BYOK_STEPS.forEachIndexed { i, line ->
            Text("${i + 1}. $line", fontSize = 13.sp)
        }
        Button(
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(OnboardingPolicy.AI_STUDIO_APIKEY_URL)
                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
        ) { Text("Google AI Studio kholo — key banao", color = JarvisTheme.OnDark) }
        // 2.3.9 A7 API-key consent chetaavni: key user ki,
        // kharch/quota sach, key kabhi show/log nahi.
        Text("Key lagane se pehle samajh lo bhai:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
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
        Row {
            Checkbox(
                checked = keyConsent,
                onCheckedChange = { keyConsent = it }
            )
            Text(ApiKeyConsent239.consentLabel(), fontSize = 12.sp)
        }
        if (!ApiKeyConsent239.saveChale(keyConsent)) {
            Text(ApiKeyConsent239.rokLine(), fontSize = 12.sp)
        }
        OutlinedTextField(
            value = keyText,
            onValueChange = {
                keyText = it
                keyConsent = ApiKeyConsentRecord243
                    .tickAfterKeyEdit(
                        keyConsent, it, prefs.apiKey)
            },
            label = { Text("Gemini key yahan paste karo") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Button(
            enabled = keyText.isNotBlank() &&
                ApiKeyConsent239.saveChale(keyConsent),
            onClick = {
                // Consent ek Save ke liye hai — har haal
                // me Save ke baad tick reset.
                val consentDiya = keyConsent
                keyConsent = false
                if (!ApiKeyConsent239.saveChale(consentDiya)) {
                    message = ApiKeyConsent239.rokLine()
                } else if (!OnboardingPolicy.looksLikeApiKey(keyText)) {
                    message = "Ye key poori nahi lag rahi — AI Studio se poori key copy karke paste karo."
                } else {
                    val likhi = keyText.trim()
                    prefs.apiKey = likhi
                    // 2.4.3 L3 readback jaanch: vault me
                    // wahi key na mile to jhoothi safalta
                    // nahi, fail sach (card/settings jaisa).
                    if (!LiveKey232.saveOk(likhi, prefs.apiKey)) {
                        message = LiveKey232.saveFailLine()
                    } else {
                        prefs.provider = AiProvider.GEMINI
                        val recordOk = ApiKeyConsentRecord243
                            .recordBanega(
                                consentDiya = consentDiya,
                                saveSafal = true,
                                readbackOk = true,
                                source = "onboarding") &&
                            prefs.recordApiKeyConsent(
                                "onboarding")
                        consentRecord = prefs.apiKeyConsent()
                        keyText = ""
                        recordFailPending = !recordOk
                        PhoneTest242.signal(context, "key_dala")
                        // 2.4.4 P8: onboarding save par bhi
                        // Live/greeting trigger (card jaisa)
                        // — "baat kar sakta hai" boli ka
                        // saboot nahi tha. Fail ho to sach
                        // line + boli try (shown=spoken).
                        prefs.liveModeEnabled = true
                        val liveIntent = Intent(
                            context,
                            JarvisForegroundService::class.java
                        ).apply {
                            action = JarvisForegroundService
                                .ACTION_START_LIVE
                            putExtra("key_greeting", true)
                        }
                        val liveShuru = runCatching {
                            if (Build.VERSION.SDK_INT >=
                                Build.VERSION_CODES.O) {
                                context.startForegroundService(
                                    liveIntent)
                            } else {
                                context.startService(liveIntent)
                            }
                        }.isSuccess
                        var liveLine = ""
                        if (!liveShuru) {
                            liveLine = GeminiBaat242
                                .liveStartFailLine()
                            if (!liveStartFailBolo243(
                                    context, liveLine)) {
                                liveLine = Banner243
                                    .liveFailAwaazFailLine()
                            }
                            com.jarvis.autonomous.data
                                .JarvisStateRepository
                                .addChatMessage(
                                    "Jarvis", liveLine)
                        }
                        message = "Key save ho gayi ✅ — " +
                            if (liveShuru)
                                "Gemini Live shuru ho raha " +
                                    "hai, salaam bolegi."
                            else liveLine
                        if (!recordOk) {
                            message += " Par consent record " +
                                "nahi ban paya bhai — key " +
                                "dobara dalna nahi hai, " +
                                "tick karke neeche record " +
                                "wala button dabao."
                        }
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
        ) { Text("Key save karo", color = JarvisTheme.OnDark) }
        if (recordFailPending && keyText.isBlank()) {
            Button(
                enabled = Banner243.recordRetryChale(
                    keyLagi = prefs.apiKey.isNotBlank(),
                    consentDiya = keyConsent,
                    recordHai = consentRecord != null),
                onClick = {
                    val ok = prefs.recordApiKeyConsent(
                        "onboarding")
                    consentRecord = prefs.apiKeyConsent()
                    keyConsent = false
                    if (ok) {
                        recordFailPending = false
                        message = "Consent record ban gaya bhai."
                    } else {
                        message = "Consent record ab bhi " +
                            "nahi bana bhai — tick karke " +
                            "phir ye button dabao, key " +
                            "dobara dalna nahi hai."
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisTheme.Primary)
            ) {
                Text(
                    "Tick karke consent record banao",
                    color = JarvisTheme.OnDark)
            }
        }
        if (message.isNotBlank()) {
            Text(message, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun PermissionsStep() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refresh++ }

    StepCard("Permissions — ek-ek karke, wajah ke saath") {
        Text(
            "Har permission ke saamne wajah likhi hai. Jo abhi nahi dena, chhod do — Jarvis baaki kaam karega, " +
                "aur jab us permission wala kaam aayega tab phir poochhega.",
            fontSize = 13.sp
        )
    }
    OnboardingPolicy.PERMISSION_GROUPS.forEach { group ->
        val granted = remember(refresh, group.id) {
            groupGranted(context, group)
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        group.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        when {
                            group.kind == OnboardingPolicy.PermKind.NORMAL -> "AUTOMATIC"
                            granted -> "HO GAYA ✅"
                            else -> "BAAKI HAI"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (granted) JarvisTheme.Success else JarvisTheme.Primary
                    )
                }
                Text(group.wajah, fontSize = 12.sp)
                when (group.kind) {
                    OnboardingPolicy.PermKind.RUNTIME -> Button(
                        onClick = {
                            launcher.launch(runtimePermsFor(group).toTypedArray())
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisTheme.Primary
                        )
                    ) {
                        Text(
                            if (granted) "Dobara check karo" else "Permission do",
                            color = JarvisTheme.OnDark
                        )
                    }
                    OnboardingPolicy.PermKind.SETTINGS -> Button(
                        onClick = {
                            openSettingsFor(context, group.id)
                            refresh++
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisTheme.Primary
                        )
                    ) {
                        Text(
                            if (granted) "Settings kholo / check karo" else "Settings me ON karo",
                            color = JarvisTheme.OnDark
                        )
                    }
                    OnboardingPolicy.PermKind.NORMAL -> Unit
                }
            }
        }
    }
    Text(
        "Settings se wapas aane par upar wali list khud refresh ho jati hai. Poori list baad me Permissions section me bhi milti hai.",
        fontSize = 12.sp,
        color = JarvisTheme.Muted
    )
}

private fun runtimePermsFor(group: OnboardingPolicy.PermGroup): List<String> =
    group.permissions.filter { perm ->
        perm != Manifest.permission.POST_NOTIFICATIONS ||
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    }

private fun groupGranted(context: Context, group: OnboardingPolicy.PermGroup): Boolean {
    return when (group.id) {
        "accessibility" -> {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            enabled.contains(context.packageName)
        }
        "overlay" ->
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                Settings.canDrawOverlays(context)
        "battery" -> {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                pm.isIgnoringBatteryOptimizations(context.packageName)
        }
        "notif_listener" -> {
            val enabled = Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners"
            ).orEmpty()
            enabled.contains(context.packageName)
        }
        "install_update" -> context.packageManager.canRequestPackageInstalls()
        else -> group.permissions.isNotEmpty() && group.permissions.all { perm ->
            perm == Manifest.permission.POST_NOTIFICATIONS &&
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, perm) ==
                PackageManager.PERMISSION_GRANTED
        }
    }
}

private fun openSettingsFor(context: Context, groupId: String) {
    val intent = when (groupId) {
        "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        "overlay" -> Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        "battery" -> Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        "notif_listener" -> Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
        "install_update" -> Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )
        else -> Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
    }
    runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
private fun ModelStep() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Check ho raha hai…") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val ready = withContext(Dispatchers.IO) {
            runCatching { SemanticModelDownloader(context).isReady() }
                .getOrDefault(false)
        }
        status = if (ready) {
            "Model pehle se download hai ✅ — kuch karna nahi hai."
        } else {
            "Model abhi download nahi hai."
        }
    }

    StepCard("Yaad wala model (optional)") {
        Text(OnboardingPolicy.MODEL_WIFI_NOTE, fontSize = 13.sp)
        Text(status, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        progress?.let { p ->
            LinearProgressIndicator(
                progress = { p },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                status = "Download shuru ho raha hai…"
                scope.launch {
                    val result = SemanticModelDownloader(context)
                        .downloadIfNeeded { done, total ->
                            progress = if (total > 0) {
                                (done.toFloat() / total).coerceIn(0f, 1f)
                            } else {
                                null
                            }
                            status = OnboardingPolicy.modelProgressLabel(done, total)
                        }
                    busy = false
                    progress = null
                    status = when (result) {
                        is SemanticModelDownloader.ModelDownloadResult.Ready ->
                            "Model download ho gaya ✅"
                        is SemanticModelDownloader.ModelDownloadResult.NotOnWifi ->
                            "Wi-Fi nahi mila, isliye download nahi hua. Wi-Fi jodo aur dobara dabao — adhoora hissa wahi se aage badhega."
                        is SemanticModelDownloader.ModelDownloadResult.Failed ->
                            "Download ruk gaya. Internet check karke dobara dabao — adhoora hissa wahi se aage badhega, shuru se nahi."
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
        ) { Text("Wi-Fi par download karo", color = JarvisTheme.OnDark) }
    }
}

@Composable
private fun StartersStep(onStarter: (String) -> Unit) {
    val context = LocalContext.current
    var personalisation by remember {
        mutableStateOf(MuseSurfaces.loadPersonalisation(context))
    }
    var callName by remember { mutableStateOf(personalisation.callName) }
    StepCard("Pehla kaam try karo") {
        // 1.83.0 (vc148): onboarding personalisation — naam +
        // dilchaspi; brief aur templates isi hisaab se bante hain.
        Text("Jarvis tumhe kya bulaye, aur dilchaspi kisme hai?", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = callName,
            onValueChange = { callName = it },
            label = { Text("Tumhara naam / bulane ka naam") },
            modifier = Modifier.fillMaxWidth()
        )
        MuseSurfaces.INTEREST_OPTIONS.forEach { interest ->
            Row {
                Checkbox(
                    checked = interest in personalisation.interests,
                    onCheckedChange = { checked ->
                        personalisation = personalisation.copy(
                            interests = if (checked) {
                                personalisation.interests + interest
                            } else {
                                personalisation.interests - interest
                            }
                        )
                    }
                )
                Text(interest, fontSize = 13.sp)
            }
        }
        Button(
            onClick = {
                val updated = personalisation.copy(callName = callName.trim())
                personalisation = updated
                MuseSurfaces.savePersonalisation(context, updated)
            },
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Pasand save karo", color = JarvisTheme.OnDark) }
        Text(
            "Setup ho gaya. Ek kaam chuno — Jarvis turant karke dikhayega. Ya \"Setup poora\" dabakar seedha chat me jao.",
            fontSize = 13.sp
        )
        OnboardingPolicy.STARTER_SUGGESTIONS.forEach { starter ->
            Button(
                onClick = { onStarter(starter) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisTheme.Primary
                ),
                modifier = Modifier.fillMaxWidth()
            ) { Text(starter, color = JarvisTheme.OnDark) }
        }
    }
}
