package com.jarvis.autonomous.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import com.jarvis.autonomous.browser.BrowserLane233
import com.jarvis.autonomous.browser.JarvisBrowserFileHost
import androidx.compose.animation.animateColorAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import android.provider.OpenableColumns
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.R
import com.jarvis.autonomous.agent.BrainMediaPolicy
import com.jarvis.autonomous.agent.GeminiBaat242
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.agent.BrainOutcome
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.BrainSigninGate
import com.jarvis.autonomous.agent.LlmClient
import com.jarvis.autonomous.agent.SeeAskPolicy
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.AgentSecrets
import com.jarvis.autonomous.data.CaptchaStatus
import com.jarvis.autonomous.data.CrashUploadClient
import com.jarvis.autonomous.agent.FailureKind
import com.jarvis.autonomous.agent.NeverSilent1780
import com.jarvis.autonomous.agent.ResumeGate2010
import com.jarvis.autonomous.data.DocConfirmClient
import com.jarvis.autonomous.data.DocConfirmState
import com.jarvis.autonomous.data.DocConfirmStatus
import com.jarvis.autonomous.data.DocumentMemoryStore
import com.jarvis.autonomous.data.FileDocumentStorage
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.ShareSurface
import com.jarvis.autonomous.data.JarvisDiagnosticsFile
import com.jarvis.autonomous.data.JarvisEventLog
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.GoogleClient
import com.jarvis.autonomous.data.LicenceKeyStore
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.data.PlanView
import com.jarvis.autonomous.live.LiveStreamCoordinator
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.ChatEntry
import com.jarvis.autonomous.data.ChatExportPdf
import com.jarvis.autonomous.data.ChatExportText
import com.jarvis.autonomous.data.ChatSection
import com.jarvis.autonomous.data.ChatSectionStore
import com.jarvis.autonomous.data.ExportTurn
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.OnboardingPolicy
import com.jarvis.autonomous.data.PageState1980
import com.jarvis.autonomous.data.MemoryClient
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.TrainedIngestion
import kotlinx.coroutines.delay
import com.jarvis.autonomous.data.SemanticMemoryCoordinator
import com.jarvis.autonomous.data.SkillApprovalClient
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LaunchSession
import com.jarvis.autonomous.data.LearnedRoutineStore
import com.jarvis.autonomous.data.PreviousBounce
import com.jarvis.autonomous.data.BlockRecord
import com.jarvis.autonomous.data.SelfExtensionStore
import com.jarvis.autonomous.data.buildBounceReportText
import com.jarvis.autonomous.data.clearStaleBounceReport
import com.jarvis.autonomous.data.detectPreviousBounce
import com.jarvis.autonomous.data.writeBounceReportFile
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.JarvisForegroundService
import com.jarvis.autonomous.service.JarvisWhiteboardService
import com.jarvis.autonomous.shizuku.ShizukuGuard
import com.jarvis.autonomous.shizuku.ShizukuManager
import com.jarvis.autonomous.shell.WatchdogBootstrap
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 2.4.6 R7 move-only: MainActivity se byte-move, vyavhaar nahi badla.
@Composable
fun AiBrainSettingsScreen(
    prefs: JarvisPreferences,
    onSettingsUpdated: () -> Unit,
    // 2.4.5 Lane C: Settings se key card kholna —
    // origin yaad rahega, wapas yahi Settings.
    onOpenKeyCard245: () -> Unit = {}
) {
    var selectedProvider by remember { mutableStateOf(prefs.provider) }
    var apiKey by remember { mutableStateOf(prefs.apiKey) }
    // 2.3.9 checker M3: yahan bhi ApiKeyConsent239 gate —
    // nayi/badli key consent bina save nahi. SHOW toggle
    // hata diya: saved key screen par kabhi nahi dikhegi.
    // 2.4.3 L3: default tick asal record+key par hi;
    // nayi key text par reset, Save ke baad har haal reset.
    var consentRecord by remember {
        mutableStateOf(prefs.apiKeyConsent())
    }
    var keyConsent by remember {
        mutableStateOf(
            ApiKeyConsentRecord243.defaultTick(
                prefs.apiKeyConsent(),
                prefs.apiKey.isNotBlank()))
    }
    var modelName by remember { mutableStateOf(prefs.modelName) }
    var languageMode by remember { mutableStateOf(prefs.languageMode) }
    var personaPrompt by remember { mutableStateOf(prefs.personaPrompt) }

    var wakeWordEnabled by remember { mutableStateOf(prefs.wakeWordEnabled) }
    var overlayEnabled by remember { mutableStateOf(prefs.floatingOverlayEnabled) }
    var confirmSensitive by remember { mutableStateOf(prefs.confirmSensitiveActions) }
    var speakIntermediate by remember { mutableStateOf(prefs.speakIntermediateSteps) }
    var swaraOn by remember { mutableStateOf(prefs.swaraEnabled) }
    // 1.4.17: Live mode toggle state — declared HERE with the
    // other settings state, BEFORE the Save button's onClick
    // lambda that reads it (declaration order, verified by
    // line numbers). Local to this composable only; never
    // referenced from CommandCenterScreen or the pill. Flipping
    // the toggle alone changes nothing — the Save button below
    // persists it and sends ACTION_START_LIVE / ACTION_STOP_LIVE
    // (only when the toggle was actually touched in this
    // composition, so a stale remember value can never
    // resurrect a Live session stopped via the overlay pill).
    var liveOn by remember { mutableStateOf(prefs.liveModeEnabled) }
    var liveTouched by remember { mutableStateOf(false) }
    var liveGateMessage by remember { mutableStateOf("") }
    var liveGateHaalat by remember {
        mutableStateOf(Banner243.Haalat.SAFAL)
    }
    var visionMode by remember { mutableStateOf(prefs.visionModeEnabled) }
    var autoAnnounceNotifs by remember { mutableStateOf(prefs.autoAnnounceNotifications) }
    // R1: no max-steps state — the loop is budget-gated now.
    var stepDelay by remember { mutableFloatStateOf(prefs.stepDelayMs.toFloat()) }
    var saveBanner by remember { mutableStateOf("") }
    var saveBannerHaalat by remember {
        mutableStateOf(Banner243.Haalat.SAFAL)
    }
    // Captured at composition level for use inside onClick handlers
    // (CompositionLocals cannot be read inside a non-composable lambda).
    val aiBrainContext = LocalContext.current
    // 2.4.4 P9: dusri screen (card/onboarding) se key/
    // record badle to settings purani sach na dikhaye aur
    // purani key Save par wapas na likhe. Field user ne
    // chhua ho to uska likha kayam (fieldRefresh).
    var savedKeySnapshot by remember {
        mutableStateOf(prefs.apiKey)
    }
    val settingsLifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(settingsLifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val saved = prefs.apiKey
                apiKey = KeyHaalatRefresh244.fieldRefresh(
                    field = apiKey,
                    snapshot = savedKeySnapshot,
                    saved = saved)
                savedKeySnapshot = saved
                consentRecord = prefs.apiKeyConsent()
                keyConsent = KeyHaalatRefresh244.tickRefresh(
                    puranaTick = keyConsent,
                    keyText = if (apiKey != saved) apiKey
                        else "",
                    record = consentRecord,
                    keyLagi = saved.isNotBlank())
            }
        }
        settingsLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            settingsLifecycleOwner.lifecycle
                .removeObserver(observer)
        }
    }
    // 2.1.2 D164 bade-akshar bujurg mode toggle turant laagu.
    var badeAksharOn by remember { mutableStateOf(prefs.badeAksharMode) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionTitle("AI Brain, Voice & Safety Config")

        // 2.3.9 BrainTest merge: alag section 30 gaya, Brain
        // Test AI Brain ke andar hi. Uska root fillMaxSize +
        // apna scroll hai, isliye unchai bandh kar rakhi —
        // bina bandhe nested-scroll crash hota.
        Box(modifier = Modifier.fillMaxWidth().height(720.dp)) {
            BrainTestScreen(prefs = prefs)
        }

        // 2.0.5 Brain hybrid card — provider/mode choice, login,
        // AI Studio key, SDK ke saare kaam.
        BrainSettingsCard(prefs)

        // 2.1.2: captcha auto-solve rasta hata diya gaya —
        // toggle nahi, sach line hi hai. Usi jagah bade-akshar
        // bujurg mode (D164) pakka toggle.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Bade-akshar mode (bujurg ke liye)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = if (badeAksharOn) {
                                "ON — poori screen ke akshar bade hain. Type karna zaruri nahi, bol kar kaam hoga."
                            } else {
                                "OFF — ON karne par chat, button, sab akshar bade dikhenge."
                            },
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = badeAksharOn,
                        onCheckedChange = { wantOn ->
                            prefs.badeAksharMode = wantOn
                            badeAksharOn = wantOn
                            BadeAksharUiState.on = wantOn
                        }
                    )
                }
                Text(
                    text = "Captcha: main kabhi khud solve nahi karta bhai — " +
                        "captcha aaye to card/HUD me dikhega, tum khud solve " +
                        "karoge, session yaad rahega.",
                    fontSize = 12.sp
                )
            }
        }

        // 2.1.3 G6+G5: speed mode + no-store session + retention sach.
        run {
            var speedMode213 by remember { mutableStateOf(prefs.speedMode213) }
            var noStore213 by remember { mutableStateOf(prefs.noStoreSession) }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Raftaar mode (bol kar bhi: 'savdhaan mode' / 'tez mode')",
                        fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SAVDHAAN" to "Savdhaan", "AAM" to "Aam", "TEZ" to "Tez").forEach { (v, label) ->
                            FilterChip(
                                selected = speedMode213 == v,
                                onClick = {
                                    speedMode213 = v
                                    prefs.speedMode213 = v
                                    com.jarvis.autonomous.agent.SessionModes213.speedMode =
                                        com.jarvis.autonomous.agent.Skydive213Policy.SpeedMode.valueOf(v)
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                    Text(
                        "Savdhaan = har step puchhunga + ghera lamba. Tez = raftaar tez. " +
                        "Paisa/send/delete par confirm har mode me hoga — band nahi hota.",
                        fontSize = 12.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("No-store session", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                if (noStore213) "ON — chat save nahi, screen text hub nahi, log sirf ginati."
                                else "OFF — ON karne par is session ka kuch save nahi hoga.",
                                fontSize = 12.sp)
                        }
                        Switch(
                            checked = noStore213,
                            onCheckedChange = { wantOn ->
                                noStore213 = wantOn
                                prefs.noStoreSession = wantOn
                                com.jarvis.autonomous.agent.SessionModes213.noStore = wantOn
                                if (wantOn) com.jarvis.autonomous.agent.SessionModes213.droppedLogCount = 0
                            }
                        )
                    }
                    Text(
                        com.jarvis.autonomous.agent.Skydive213Policy.retentionLine(
                            JarvisStateRepository.chatHistory.value.size,
                            JarvisStateRepository.executionLogs.value.size),
                        fontSize = 12.sp)
                }
            }
        }

        // Provider Selector
        Text("1. Select AI Provider:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AiProvider.entries.forEach { provider ->
                FilterChip(
                    selected = selectedProvider == provider,
                    onClick = {
                        selectedProvider = provider
                        modelName = provider.defaultModel
                    },
                    label = { Text(provider.displayName, fontSize = 12.sp) }
                )
            }
        }

        // 1.20.0: the Free Local Model card (Gemma 3 270M download
        // + HF token field + Use Local Model button) is deleted with
        // the on-device model (user order 2026-11-23). All chat is
        // cloud-only now (Gemini BYOK) — no download, no token, no
        // offline chat. A model downloaded by an older build stays
        // as a dead file in filesDir/models/ (never read again).

        // Swara cloud voice (1.4.12): Microsoft Edge
        // Read-Aloud hi-IN-SwaraNeural — free, no key,
        // internet needed. 2.4.3 L3 sach: primary Gemini
        // Live hai, Swara fallback awaaz hai wajah ke
        // saath; offline/fail par system voice. Ek hi
        // control yahi card me (neeche duplicate toggle
        // hata). Asal fallback rasta chheda nahi.
        run {
            val swaraScope = rememberCoroutineScope()
            var swaraProgress by remember { mutableStateOf("") }
            var swaraWorking by remember { mutableStateOf(false) }
            // 1.4.12: latch banner state — visible while the
            // bounded-recovery latch is tripped (system voice
            // is speaking instead of Swara). Test Voice reopens it.
            val swaraLatched by JarvisStateRepository.swaraLatched.collectAsState()
            // 1.4.11: live Test Voice stage display — event-driven
            // from TestVoiceStageTracker (existing tts markers,
            // no polling). Null until the first test tap; then
            // live stage ("…") during a test and the frozen
            // terminal result (trail + stuck point + kaaran)
            // until the next test.
            val testVoiceStage by JarvisStateRepository.testVoiceStage.collectAsState()
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Swara Voice — hi-IN-SwaraNeural (fallback awaaz)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "Primary awaaz Gemini Live hai bhai (Achernar, key lagi ho tab). Swara Hindi female cloud voice fallback hai — Live na chale tab wajah ke saath yahi bolegi; bina key, bina quota, sirf internet se. Offline/airplane me ya 3 baar lagatar fail par system voice bolti hai (alag awaaz) — Jarvis kabhi silent nahi rehta. Swara OFF par fallback system voice bolegi.",
                        fontSize = 12.sp
                    )
                    Text(
                        text = if (swaraOn) {
                            "Status: Swara ON — fallback ke liye taiyaar hai (internet chahiye); Live chale to Gemini bolegi."
                        } else {
                            "Status: Swara OFF — fallback system voice bolegi (kabhi silent nahi); Live chale to Gemini bolegi."
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    // Ek hi Swara control yahi hai.
                    Row(
                        verticalAlignment =
                            Alignment.CenterVertically
                    ) {
                        Text(
                            "Swara fallback awaaz",
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = swaraOn,
                            onCheckedChange = { on ->
                                swaraOn = on
                                prefs.swaraEnabled = on
                                JarvisStateRepository
                                    .setSwaraEnabled(on)
                                if (on) {
                                    com.jarvis.autonomous.voice.AwaazTap240.latchSaaf(
                                        "swara-toggle-on")
                                    swaraProgress =
                                        "Swara ON ✅ — " +
                                        "fallback taiyaar hai."
                                } else {
                                    swaraProgress =
                                        "Swara OFF — fallback " +
                                        "system voice bolegi."
                                }
                            }
                        )
                    }
                    if (swaraLatched) {
                        Text(
                            text = "Swara bol nahi pa raha — 3 baar lagatar fail hone par system voice bol rahi hai. Test Voice dabao — Swara dobara try hoga.",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = JarvisTheme.Primary
                        )
                    }
                    if (swaraProgress.isNotBlank()) {
                        Text(swaraProgress, fontSize = 12.sp)
                    }
                    Button(
                        enabled = !swaraWorking,
                        onClick = {
                            swaraWorking = true
                            swaraProgress = "Swara reconnect ho raha hai…"
                            swaraScope.launch {
                                com.jarvis.autonomous.voice.AwaazTap240.fallbackReconnect()
                                swaraProgress = "Swara reconnected ✅ — agla speak Swara se try hoga."
                                swaraWorking = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                    ) {
                        Text("Swara reconnect")
                    }
                    // 1.4.8 (G8 F4): standalone voice test — speaks
                    // a sample line through the NORMAL speak path
                    // (service ACTION_SPEAK_TEST), so it exercises
                    // greeting/reply speech exactly. Enabled ALWAYS
                    // except while working: Swara OFF no longer
                    // refuses (OFF speaks via the system voice).
                    Button(
                        enabled = !swaraWorking,
                        onClick = {
                            // 1.4.9 (Step 1a): Test Voice had two
                            // fully-silent stages — a greyed button
                            // writes nothing, and a
                            // startForegroundService throw writes
                            // nothing (no try/catch, no marker).
                            // Now the tap itself is marked, the
                            // service-start result is marked, and
                            // a throw is caught + marked — a Test
                            // Voice report can always name the
                            // stage it reached.
                            // 1.4.12: Test Voice is a latch reopen
                            // — a tap retries Swara even while
                            // latched (no-op if not latched).
                            com.jarvis.autonomous.voice.AwaazTap240.latchSaaf("test-voice")
                            JarvisStateRepository.addDiagnostic(
                                "tts", "TEST_VOICE_START",
                                "Test Voice tapped in AI Brain Swara card."
                            )
                            val testIntent = Intent(
                                aiBrainContext,
                                JarvisForegroundService::class.java
                            ).apply { action = JarvisForegroundService.ACTION_SPEAK_TEST }
                            runCatching {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    aiBrainContext.startForegroundService(testIntent)
                                } else {
                                    aiBrainContext.startService(testIntent)
                                }
                            }.onSuccess {
                                JarvisStateRepository.addDiagnostic(
                                    "tts", "TEST_VOICE_SENT",
                                    "Test Voice service start requested (ACTION_SPEAK_TEST)."
                                )
                            }.onFailure {
                                JarvisStateRepository.addDiagnostic(
                                    "tts", "TEST_VOICE_START_FAILED",
                                    "Test Voice service start threw: ${it.javaClass.simpleName} — tap never reached the service."
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Test Voice — sample line suno")
                    }
                    if (!swaraOn) {
                        Text("Swara OFF hai — test system voice se bolega.", fontSize = 12.sp)
                    }
                    // 1.4.11: live stage display, Test Voice button
                    // ke turant neeche, card ke andar. Live test
                    // me stage "…" ke saath dikhta hai; khatam
                    // hone par final result (stage trail + stuck
                    // point + awaaz na aane ka kaaran) agle test
                    // tak ruka rehta hai — Diagnostics tab khole
                    // bina padha ja sakta hai. Ye Diagnostics ka
                    // replacement nahi, sirf test ka shortcut hai.
                    // Yahan kabhi spoken text, code, ya key/token
                    // nahi dikhta — sirf stage labels + kaaran.
                    val stage = testVoiceStage
                    if (stage == null) {
                        Text(
                            "Test dabao — Swara kahan atak raha hai, ye yahan dikhega.",
                            fontSize = 12.sp
                        )
                    } else {
                        Text(
                            stage.line1,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            stage.line2,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // API Key Input — 2.3.9 checker M3 consent gate:
        // chetaavni + checkbox yahan bhi (pehle sirf
        // Onboarding/BrainSettingsCard par tha, yahan se
        // bina consent save ho jata tha). Key SHOW toggle
        // nahi — saved key kabhi screen par nahi dikhegi.
        Text("API key — pehle samajh lo bhai:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        com.jarvis.autonomous.agent.ApiKeyConsent239
            .chetaavniLines().forEach { line ->
                Text("• $line", fontSize = 12.sp)
            }
        Text(
            com.jarvis.autonomous.agent.ApiKeyConsent239
                .sachLine(prefs.apiKey.isNotBlank()),
            fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
            ApiKeyConsentRecord243.sachLine(
                consentRecord, prefs.apiKey.isNotBlank()),
            fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(
                checked = keyConsent,
                onCheckedChange = { keyConsent = it })
            Text(
                com.jarvis.autonomous.agent.ApiKeyConsent239
                    .consentLabel(),
                fontSize = 12.sp)
        }
        if (apiKey.isNotBlank() && apiKey != prefs.apiKey &&
            !com.jarvis.autonomous.agent.ApiKeyConsent239
                .saveChale(keyConsent)) {
            Text(
                com.jarvis.autonomous.agent.ApiKeyConsent239
                    .rokLine(),
                fontSize = 12.sp)
        }
        OutlinedTextField(
            value = apiKey,
            onValueChange = {
                apiKey = it
                // Nayi/badli key text par tick reset —
                // purana record purani key ka tha.
                keyConsent = ApiKeyConsentRecord243
                    .tickAfterKeyEdit(
                        keyConsent, it, prefs.apiKey)
            },
            // 2.4.2 P0: saaf label — Gemini chuna ho to
            // wahi shabd jo pehli screen ke khane par hai.
            label = {
                Text(
                    if (selectedProvider == AiProvider.GEMINI)
                        GeminiBaat242.keyKhanaLabel()
                    else "${selectedProvider.displayName} " +
                        "API key yahan dalo"
                )
            },
            placeholder = { Text("Key yahan paste karo…") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        // 2.4.5 Lane C: key card yahan se bhi khule —
        // wapas Settings origin yaad (KeyCardOrigin245).
        TextButton(onClick = onOpenKeyCard245) {
            Text(KeyCardOrigin245.kholoLine())
        }

        // Model Input
        OutlinedTextField(
            value = modelName,
            onValueChange = { modelName = it },
            label = { Text("Model Name (e.g., gemini-3.8-flash, gpt-4o-mini)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        // Language Mode Chips
        Text("2. Conversation Language:", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Hinglish", "Hindi", "English").forEach { lang ->
                FilterChip(
                    selected = languageMode == lang,
                    onClick = { languageMode = lang },
                    label = { Text(lang) }
                )
            }
        }

        // Friend Persona Editor
        OutlinedTextField(
            value = personaPrompt,
            onValueChange = { personaPrompt = it },
            label = { Text("Friend Personality & Tone Prompt") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3
        )

        // Toggles Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SettingToggleRow(
                    title = "Wake Word ('Hey Jarvis')",
                    subtitle = "Continuously listen in background for 'Jarvis'",
                    checked = wakeWordEnabled,
                    onCheckedChange = { wakeWordEnabled = it }
                )
                SettingToggleRow(
                    title = "Floating HUD Overlay Pill",
                    subtitle = "Show live activity indicator & mic bubble over all apps",
                    checked = overlayEnabled,
                    onCheckedChange = { overlayEnabled = it }
                )
                SettingToggleRow(
                    title = "Multimodal Screen Vision (Screenshot Sight)",
                    subtitle = "Let Jarvis visually see images, memes, Reels & custom canvas UIs",
                    checked = visionMode,
                    onCheckedChange = { visionMode = it }
                )
                SettingToggleRow(
                    title = "Auto-Announce WhatsApp / SMS / Calls",
                    subtitle = "Speak incoming messages aloud when idle & allow direct voice reply",
                    checked = autoAnnounceNotifs,
                    onCheckedChange = { autoAnnounceNotifs = it }
                )
                SettingToggleRow(
                    title = "Safe Mode (Payment & Delete Guard)",
                    subtitle = "Ask voice confirmation before clicking Pay Now / UPI PIN",
                    checked = confirmSensitive,
                    onCheckedChange = { confirmSensitive = it }
                )
                // Swara ka ek hi control upar wale card me
                // hai (2.4.3 L3 duplicate toggle simta).
                // 1.4.17: Live mode — Gemini real-time baat-cheet.
                // Directly after the Swara row. Gates run on the
                // flip itself (toggle stays OFF with a message):
                // mic loop must be ON, provider must be Gemini,
                // and a Gemini key must be entered. The service
                // re-checks the same gates on ACTION_START_LIVE.
                SettingToggleRow(
                    title = "Live Mode (Gemini real-time baat-cheet)",
                    subtitle = com.jarvis.autonomous.agent.Skydive213Policy.liveSettingsLine(),
                    checked = liveOn,
                    onCheckedChange = {
                        liveTouched = true
                        if (!it) {
                            liveOn = false
                            liveGateMessage = ""
                        } else if (com.jarvis.autonomous.agent
                                .LiveKey232.gate(
                                    savedKey = prefs.apiKey,
                                    fieldKey = apiKey,
                                    micOn = JarvisStateRepository
                                        .micLoopEnabled.value) !=
                            com.jarvis.autonomous.agent
                                .LiveKey232.Gate.OK
                        ) {
                            // 2.3.2 bug 08:22: provider Live ka
                            // gate nahi — ek hi saved key Live
                            // bolegi, wajah sach wali.
                            liveGateMessage =
                                com.jarvis.autonomous.agent
                                    .LiveKey232.gateLine(
                                        com.jarvis.autonomous.agent
                                            .LiveKey232.gate(
                                                savedKey = prefs.apiKey,
                                                fieldKey = apiKey,
                                                micOn =
                                                    JarvisStateRepository
                                                        .micLoopEnabled
                                                        .value))
                            liveGateHaalat =
                                Banner243.Haalat.FAIL
                        } else {
                            liveOn = true
                            liveGateMessage = ""
                        }
                    }
                )
                if (liveGateMessage.isNotBlank()) {
                    Text(
                        liveGateMessage, fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = when (liveGateHaalat) {
                            Banner243.Haalat.SAFAL ->
                                JarvisTheme.Success
                            Banner243.Haalat.FAIL ->
                                JarvisTheme.Error
                            Banner243.Haalat.PARTIAL ->
                                JarvisTheme.Accent
                        })
                }
                // 2.3.2 user jod 07:37: Live awaaz chunav — 30
                // awaaz, pasandeeda aage. Chunav turant save,
                // agla Live session isi awaaz me bolega.
                var liveVoice by remember {
                    mutableStateOf(prefs.liveVoiceName)
                }
                Text(
                    "Live awaaz: $liveVoice (30 awaaz, tap karke badlo)",
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
                com.jarvis.autonomous.voice.LiveVoice232.VOICES
                    .chunked(4).forEach { rowVoices ->
                        Row(horizontalArrangement =
                            Arrangement.spacedBy(6.dp)) {
                            rowVoices.forEach { v ->
                                OutlinedButton(onClick = {
                                    liveVoice = v
                                    prefs.liveVoiceName = v
                                    liveGateMessage =
                                        "Awaaz $v set ho gayi bhai — " +
                                        "agla Live isi me bolega."
                                    liveGateHaalat =
                                        Banner243.Haalat.SAFAL
                                }) {
                                    Text(
                                        if (v == liveVoice) "✓ $v" else v,
                                        fontSize = 11.sp)
                                }
                            }
                        }
                    }
                SettingToggleRow(
                    title = "Speak Every Update (slower)",
                    subtitle = "OFF = fast: only final answers & questions are spoken, updates show in chat",
                    checked = speakIntermediate,
                    onCheckedChange = { speakIntermediate = it }
                )
            }
        }

        // R1 (no-step): the Max Steps slider is GONE — the loop is
        // budget-gated (TaskBudget: 10 work units / 20 LLM calls /
        // 15-min watchdog, plan defaults — see JarvisPreferences).
        // Only the pacing slider stays, reworded (it is a delay,
        // not a step count).
        Text(
            text = "Kaam ke beech rukawat (UI Load Time): ${stepDelay.toInt()} ms",
            fontSize = 13.sp
        )
        Slider(
            value = stepDelay,
            onValueChange = { stepDelay = it },
            // 1.43.0 (F-7): the range floor moves 300 -> 150 ms so
            // the new 150 ms default stays reachable (a Save must
            // never silently bump a fresh 150 up to 300).
            valueRange = 150f..2500f
        )

        // B-L12: the old Voice Speech Speed slider is REMOVED —
        // it only ever tuned system TTS, which no longer exists
        // (Swara build, prosody rate +22%, pitch +0%).
        // A slider that saves a dead pref is worse than no slider.
        Text(
            text = "Voice speed: Swara prosody default par bolta hai " +
                "(rate +22%, pitch +0% — speed slider hataya gaya, wo sirf purani system " +
                "voice ko control karta tha).",
            fontSize = 13.sp
        )

        Button(
            onClick = {
                saveBanner = ""
                prefs.provider = selectedProvider
                // 2.0.5: Brain chune par khaali key field purani
                // BYOK key ko mitaye nahi (executor usi se chalta hai).
                // 2.3.9 checker M3: nayi/badli key consent
                // bina save nahi (baki settings save honge,
                // sach message dikhega). Wahi purani key ya
                // khaali (key hatana) consent nahi maangta.
                val keyBadli = apiKey.isNotBlank() &&
                    apiKey != prefs.apiKey
                // 2.4.2 P0: Gemini key save safal = Live
                // turant shuru + greeting (pehli screen
                // wale khane jaisa hi trigger yahan bhi).
                var keyGreeting = false
                // 2.4.3 L3 banner ek sach: rok/readback/
                // live/record fail me se kuch bhi ho to
                // banner wahi wajah line PARTIAL rang me,
                // success banner kabhi nahi (contains-
                // shart gayi, faisla Banner243).
                var rokLine243: String? = null
                var readbackLine243: String? = null
                var recordLine243: String? = null
                var liveLine243: String? = null
                val consentDiya243 = keyConsent
                if (keyBadli && !com.jarvis.autonomous.agent
                        .ApiKeyConsent239
                        .saveChale(consentDiya243)) {
                    rokLine243 = com.jarvis.autonomous.agent
                        .ApiKeyConsent239.rokLine() +
                        " Key save nahi hui bhai, baki settings " +
                        "save ho gaye."
                    liveGateMessage = rokLine243.orEmpty()
                    liveGateHaalat = Banner243.Haalat.PARTIAL
                } else if (selectedProvider != AiProvider.BRAIN || apiKey.isNotBlank()) {
                    prefs.apiKey = apiKey
                    // 2.3.2 bug 08:22: save sach verify —
                    // readback wahi key na ho to chup nahi.
                    val readbackOk = com.jarvis.autonomous.agent
                        .LiveKey232.saveOk(apiKey, prefs.apiKey)
                    if (!readbackOk) {
                        readbackLine243 = com.jarvis.autonomous
                            .agent.LiveKey232.saveFailLine()
                        liveGateMessage = readbackLine243.orEmpty()
                        liveGateHaalat = Banner243.Haalat.PARTIAL
                    } else {
                        // Consent asal record: save+readback
                        // safal ke baad hi, source settings.
                        // Nayi key ho ya record hi na ho
                        // (purani key par tick+Save se record
                        // bane, backfill bina haan kabhi
                        // nahi) tab record likho.
                        if (apiKey.isNotBlank() &&
                            (keyBadli ||
                                prefs.apiKeyConsent() == null) &&
                            ApiKeyConsentRecord243
                                .recordBanega(
                                    consentDiya =
                                        consentDiya243,
                                    saveSafal = true,
                                    readbackOk = true,
                                    source = "settings") &&
                            !prefs.recordApiKeyConsent(
                                "settings")) {
                            recordLine243 =
                                "Key save ho gayi bhai, par " +
                                "consent record nahi ban " +
                                "paya — tick karke dobara " +
                                "Save kar do."
                        }
                        consentRecord = prefs.apiKeyConsent()
                        if (keyBadli &&
                        selectedProvider == AiProvider.GEMINI &&
                        GeminiBaat242.saveKeBaadAction(
                            fieldBlank = apiKey.isBlank(),
                            consentDiya = consentDiya243,
                            readbackOk = readbackOk,
                        ) == GeminiBaat242.SaveAction
                            .LIVE_GREETING_START &&
                        !(liveTouched && !liveOn)
                    ) {
                        keyGreeting = true
                        liveOn = true
                        prefs.liveModeEnabled = true
                        liveGateMessage =
                            GeminiBaat242.saveSafalLine()
                        liveGateHaalat =
                            Banner243.Haalat.SAFAL
                        PhoneTest242.signal(
                            aiBrainContext, "key_dala")
                        } else if (keyBadli) {
                            // 2.4.4 P6: nayi key save hui
                            // par Live skip — wajah sach
                            // line, banner SAFAL jhooth
                            // nahi (PARTIAL + wajah).
                            val skipLine = Banner243
                                .liveSkipWajah(
                                    providerNaam =
                                        selectedProvider.name,
                                    liveBandChuna =
                                        liveTouched && !liveOn)
                            if (skipLine != null) {
                                liveLine243 = skipLine
                                liveGateMessage = skipLine
                                liveGateHaalat =
                                    Banner243.Haalat.PARTIAL
                                PhoneTest242.signal(
                                    aiBrainContext, "key_dala")
                            }
                        }
                    }
                }
                prefs.modelName = modelName
                prefs.languageMode = languageMode
                prefs.personaPrompt = personaPrompt
                prefs.wakeWordEnabled = wakeWordEnabled
                // 2.0.2: explicit settings Save is wake consent
                // for this process; fresh launch holds it pending.
                JarvisForegroundService.wakeUserStartedThisProcess = wakeWordEnabled
                if (wakeWordEnabled) JarvisStateRepository.setMicResumePending(false)
                prefs.floatingOverlayEnabled = overlayEnabled
                prefs.visionModeEnabled = visionMode
                prefs.autoAnnounceNotifications = autoAnnounceNotifs
                prefs.confirmSensitiveActions = confirmSensitive
                prefs.speakIntermediateSteps = speakIntermediate
                prefs.swaraEnabled = swaraOn
                // 2.3.1: stale toggle Save par wapas na likhe —
                // sirf chhua gaya toggle hi default badle.
                if (liveTouched) prefs.liveModeEnabled = liveOn
                prefs.stepDelayMs = stepDelay.toLong()
                onSettingsUpdated()
                // 1.4.5 (item 6): the OFF card reads this flow —
                // Save must publish it, or the card stays stale.
                JarvisStateRepository.setSwaraEnabled(swaraOn)
                // 1.4.12: Swara toggle-on reopens the latch
                // (no-op when not latched or when OFF).
                if (swaraOn) com.jarvis.autonomous.voice.AwaazTap240.latchSaaf("swara-toggle-on")
                // 1.4.17: Live action ONLY when the toggle was
                // actually touched in this composition — a stale
                // remember value (e.g. Live stopped via the
                // overlay pill while this screen was alive) must
                // never resurrect or kill a session on an
                // unrelated Save. START/STOP are idempotent in
                // the service, so a repeat Save is harmless.
                if (keyGreeting || liveTouched) {
                    val liveIntent = Intent(
                        aiBrainContext,
                        JarvisForegroundService::class.java
                    ).apply {
                        action = if (keyGreeting || liveOn) {
                            JarvisForegroundService.ACTION_START_LIVE
                        } else {
                            JarvisForegroundService.ACTION_STOP_LIVE
                        }
                        // 2.4.2 P0: key dalte hi greeting —
                        // setupComplete par Gemini bolegi.
                        if (keyGreeting) {
                            putExtra("key_greeting", true)
                        }
                    }
                    // Checker B2-bacha: FGS start rok par
                    // crash nahi, sach banner.
                    val liveShuru = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            aiBrainContext.startForegroundService(liveIntent)
                        } else {
                            aiBrainContext.startService(liveIntent)
                        }
                    }.isSuccess
                    if (!liveShuru && keyGreeting) {
                        // Checker B2-bacha-sach + 2.4.3 L3:
                        // ek hi sach — gate line, banner,
                        // chat, awaaz chaaron fail line;
                        // awaaz intent bhi fail ho to line
                        // sach badlo, vaada jhooth nahi.
                        var failLine = com.jarvis.autonomous
                            .agent.GeminiBaat242
                            .liveStartFailLine()
                        if (!liveStartFailBolo243(
                                aiBrainContext, failLine)) {
                            failLine = Banner243
                                .liveFailAwaazFailLine()
                        }
                        liveLine243 = failLine
                        liveGateMessage = failLine
                        liveGateHaalat =
                            Banner243.Haalat.PARTIAL
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", failLine)
                    } else if (!liveShuru) {
                        // Live toggle wala start fail —
                        // banner partial sach, success nahi.
                        liveLine243 =
                            "Settings save ho gaye bhai, par " +
                            "Live shuru nahi ho paya — app " +
                            "khula rakh ke Live on karo."
                        liveGateMessage = liveLine243.orEmpty()
                        liveGateHaalat =
                            Banner243.Haalat.PARTIAL
                    }
                }
                // Banner faisla ek jagah (Banner243):
                // rok/readback/live/record fail par wahi
                // wajah line, success sirf sab-sach par.
                saveBannerHaalat = Banner243.settingsHaalat(
                    rok = rokLine243 != null,
                    readbackFail = readbackLine243 != null,
                    liveFail = liveLine243 != null,
                    recordFail = recordLine243 != null)
                saveBanner = Banner243.settingsLine(
                    rokLine243, readbackLine243,
                    liveLine243, recordLine243)
                savedKeySnapshot = prefs.apiKey
                // Consent ek Save ke liye hai — har haal
                // me Save ke baad tick reset.
                keyConsent = false
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
        ) {
            Text("SAVE & APPLY CONFIGURATION", color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold)
        }

        if (saveBanner.isNotEmpty()) {
            Text(
                saveBanner, fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = when (saveBannerHaalat) {
                    Banner243.Haalat.SAFAL ->
                        JarvisTheme.Success
                    Banner243.Haalat.FAIL ->
                        JarvisTheme.Error
                    Banner243.Haalat.PARTIAL ->
                        JarvisTheme.Accent
                })
        }

        // 1.4.2: "Gemini lagane ke baad bhi kaam nahi karta" had
        // two indistinguishable causes — Save never pressed
        // (fields are remember state until Save), or a
        // restricted/disabled key (400/403). (1.20.0: the old
        // "provider still LOCAL Gemma" cause is gone with Gemma.)
        // This card names the SAVED state (not the edited fields)
        // and tests the saved key with one cheap call, showing the
        // HTTP result VERBATIM. The key itself is never shown.
        run {
            val testScope = rememberCoroutineScope()
            var testResult by remember { mutableStateOf("") }
            var testBusy by remember { mutableStateOf(false) }
            val lastLlmError by JarvisStateRepository.lastLlmError.collectAsState()
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saved AI Brain state (yehi chalta hai, edited fields nahi)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        text = "Provider: ${prefs.provider.displayName} · Model: ${prefs.modelName} · " +
                            "Key saved: ${if (prefs.apiKey.isNotBlank()) "yes" else "NO — key khaali hai"}",
                        fontSize = 12.sp
                    )
                    if (lastLlmError != null) {
                        Text(
                            text = "Last LLM error: $lastLlmError",
                            fontSize = 12.sp,
                            color = JarvisTheme.Error
                        )
                    } else {
                        Text(
                            text = "Last LLM error: none recorded",
                            fontSize = 12.sp,
                            color = JarvisTheme.Success
                        )
                    }
                    Button(
                        enabled = !testBusy,
                        onClick = {
                            testBusy = true
                            testResult = "Testing…"
                            testScope.launch(Dispatchers.IO) {
                                val result = LlmClient(prefs).testApiKey()
                                testResult = result
                                testBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("Test key", color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold)
                    }
                    if (testResult.isNotBlank()) {
                        Text(testResult, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = "Note: fields upar edit karne ke baad SAVE dabana zaroori hai — " +
                            "bina Save ke test purani saved key par chalega.",
                        fontSize = 11.sp,
                        color = JarvisTheme.Muted
                    )
                }
            }
        }

        // 1.4.21 Agent Mode — Connected accounts: Supabase PAT +
        // project ref, Vercel token. R1: GitHub PAT is GONE — GitHub
        // goes through the hub (POST /api/github/*, device-signed);
        // the phone holds no GitHub token. Tokens live in
        // EncryptedSharedPreferences ("jarvis_agent_secrets") —
        // NEVER in plain prefs, never in the APK, never logged.
        // Fields are local remember state until THIS section's own
        // SAVE button persists them (same save-gate rule as the
        // settings above — flipping/editing alone changes
        // nothing). Each Test button returns a status string only
        // — never the token. Each field carries a one-line
        // "where to get it" hint with minimal scopes.
        run {
            val agentContext = LocalContext.current
            val agentScope = rememberCoroutineScope()
            var supabasePat by remember {
                mutableStateOf(runCatching { AgentSecrets.get(agentContext, AgentSecrets.KEY_SUPABASE_PAT) }.getOrDefault(""))
            }
            var showSupabasePat by remember { mutableStateOf(false) }
            var supabaseSaved by remember {
                mutableStateOf(runCatching { AgentSecrets.has(agentContext, AgentSecrets.KEY_SUPABASE_PAT) }.getOrDefault(false))
            }
            var supabaseRef by remember {
                mutableStateOf(runCatching { AgentSecrets.get(agentContext, AgentSecrets.KEY_SUPABASE_PROJECT_REF) }.getOrDefault(""))
            }
            var supabaseRefSaved by remember {
                mutableStateOf(runCatching { AgentSecrets.has(agentContext, AgentSecrets.KEY_SUPABASE_PROJECT_REF) }.getOrDefault(false))
            }
            var supabaseTest by remember { mutableStateOf("") }
            var supabaseBusy by remember { mutableStateOf(false) }
            var vercelToken by remember {
                mutableStateOf(runCatching { AgentSecrets.get(agentContext, AgentSecrets.KEY_VERCEL_TOKEN) }.getOrDefault(""))
            }
            var showVercelToken by remember { mutableStateOf(false) }
            var vercelSaved by remember {
                mutableStateOf(runCatching { AgentSecrets.has(agentContext, AgentSecrets.KEY_VERCEL_TOKEN) }.getOrDefault(false))
            }
            var vercelTest by remember { mutableStateOf("") }
            var vercelBusy by remember { mutableStateOf(false) }
            var agentSaveBanner by remember { mutableStateOf("") }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Agent Mode — Connected accounts", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        text = "Agent Mode (website → GitHub → Supabase → Vercel) ke liye tokens yahan daalo. " +
                            "GitHub ke liye phone par koi token nahi chahiye — GitHub hub ke through chalta hai " +
                            "(admin hub me token lagata hai). Tokens encrypted save hote hain, kabhi dikhaye ya log nahi hote. " +
                            "Bina token ke kaam nahi chalega — pehle yahan Save karo.",
                        fontSize = 12.sp
                    )
                    // Supabase PAT + project ref
                    Text("Supabase PAT + project ref", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        text = "Kahan se milega: Supabase Dashboard → Account → Access Tokens (PAT) + project ref Project Settings se. Tables sirf usi project me banengi — naya project nahi banega.",
                        fontSize = 11.sp,
                        color = JarvisTheme.Muted
                    )
                    OutlinedTextField(
                        value = supabasePat,
                        onValueChange = { supabasePat = it },
                        label = { Text("Supabase Personal Access Token", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = if (showSupabasePat) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showSupabasePat = !showSupabasePat }) {
                                Text(if (showSupabasePat) "Hide" else "Show", fontSize = 11.sp)
                            }
                        }
                    )
                    OutlinedTextField(
                        value = supabaseRef,
                        onValueChange = { supabaseRef = it },
                        label = { Text("Supabase project ref", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Text(
                        text = "Saved: PAT ${if (supabaseSaved) "yes" else "NO"} · ref ${if (supabaseRefSaved) "yes" else "NO"}",
                        fontSize = 12.sp
                    )
                    Button(
                        enabled = !supabaseBusy,
                        onClick = {
                            supabaseBusy = true
                            supabaseTest = "Testing…"
                            agentScope.launch(Dispatchers.IO) {
                                supabaseTest = AgentSecrets.testSupabase(agentContext)
                                supabaseBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("Test Supabase", color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold)
                    }
                    if (supabaseTest.isNotBlank()) {
                        Text(supabaseTest, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    // Vercel token
                    Text("Vercel token", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        text = "Kahan se milega: Vercel Settings → Tokens — full-account token (project banane ke liye isse narrow scope nahi hota).",
                        fontSize = 11.sp,
                        color = JarvisTheme.Muted
                    )
                    OutlinedTextField(
                        value = vercelToken,
                        onValueChange = { vercelToken = it },
                        label = { Text("Vercel token", fontSize = 12.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = if (showVercelToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showVercelToken = !showVercelToken }) {
                                Text(if (showVercelToken) "Hide" else "Show", fontSize = 11.sp)
                            }
                        }
                    )
                    Text(
                        text = "Saved: ${if (vercelSaved) "yes" else "NO — token daalo aur SAVE dabao"}",
                        fontSize = 12.sp
                    )
                    Button(
                        enabled = !vercelBusy,
                        onClick = {
                            vercelBusy = true
                            vercelTest = "Testing…"
                            agentScope.launch(Dispatchers.IO) {
                                vercelTest = AgentSecrets.testVercel(agentContext)
                                vercelBusy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("Test Vercel", color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold)
                    }
                    if (vercelTest.isNotBlank()) {
                        Text(vercelTest, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = {
                            runCatching {
                                AgentSecrets.put(agentContext, AgentSecrets.KEY_SUPABASE_PAT, supabasePat)
                                AgentSecrets.put(agentContext, AgentSecrets.KEY_SUPABASE_PROJECT_REF, supabaseRef)
                                AgentSecrets.put(agentContext, AgentSecrets.KEY_VERCEL_TOKEN, vercelToken)
                                supabaseSaved = supabasePat.isNotBlank()
                                supabaseRefSaved = supabaseRef.isNotBlank()
                                vercelSaved = vercelToken.isNotBlank()
                                agentSaveBanner = "Agent Mode accounts saved ✅"
                            }.onFailure { e ->
                                agentSaveBanner = "Save fail hua: ${(e.message ?: "").take(120)}"
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("SAVE AGENT MODE ACCOUNTS", color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold)
                    }
                    if (agentSaveBanner.isNotBlank()) {
                        Text(agentSaveBanner, color = JarvisTheme.Success, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Note: ye fields edit karne ke baad SAVE dabana zaroori hai — bina Save ke plan purane saved tokens par chalega.",
                        fontSize = 11.sp,
                        color = JarvisTheme.Muted
                    )
                }
            }
        }

        // Track E #27: Google — Gmail & Drive consent card (own file,
        // like PairingCard) — directly under Connected accounts.
        // 1.32.0 (PAIR-8/PAIR-9): takes prefs — the card pre-checks
        // pairing (and the key) before fetching the consent URL.
        GoogleConnectCard(prefs)

        // M-I-30 (1.14.0): Scheduled Jobs — Cron Manager card (own
        // file, like PairingCard) — directly under GoogleConnectCard.
        CronManagerCard()

        // 1.6.0 (Phase 2, 2b-1): Control-plane pairing — Ed25519
        // keypair + hub register. Poora card apni file me hai
        // (PairingCard.kt); yahan sirf ek line ka call hai.
        PairingCard(prefs)
    }
}

