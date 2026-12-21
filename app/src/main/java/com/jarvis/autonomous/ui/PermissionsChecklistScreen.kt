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
fun PermissionsChecklistScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var refreshTick by remember { mutableIntStateOf(0) }
    val prefs = remember { JarvisPreferences(context) }
    val watchdogScope = rememberCoroutineScope()
    var watchdogStatus by remember { mutableStateOf("") }
    // 1.67.0 (S1.2): watchdog status line — grant held / last
    // re-apply / paused / attempts this episode. Re-read on
    // every refreshTick (the grant button bumps it).
    val watchdogLine = remember(refreshTick) {
        val parts = mutableListOf<String>()
        parts += if (prefs.watchdogEnabled) "Watchdog ON" else "Watchdog OFF"
        parts += if (prefs.watchdogGrantVerified) "grant verified" else "grant nahi hai — pehle Grant karo"
        if (prefs.guardLastReapplyMs > 0L) parts += "aakhri re-apply hua tha"
        if (prefs.guardPausedUntilMs > System.currentTimeMillis()) parts += "guard paused hai (24 ghante)"
        if (prefs.guardReapplyAttemptsThisEpisode > 0) {
            parts += "is episode me ${prefs.guardReapplyAttemptsThisEpisode}/5 attempts"
        }
        parts.joinToString(" • ")
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isAccessibilityGranted = remember(refreshTick) {
        isAccessibilityServiceEnabled(context)
    }
    val isOverlayGranted = remember(refreshTick) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)
    }
    val isMicGranted = remember(refreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val isBatteryUnrestricted = remember(refreshTick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    val isNotificationListenerGranted = remember(refreshTick) {
        val enabledListeners = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        enabledListeners.contains(context.packageName)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionTitle("Permissions & System Setup")
        Text(
            text = "Jarvis ko bina ruke har app control karne, tap/scroll karne aur background mein chalne ke liye niche diye gaye permissions ON karein:",
            fontSize = 13.sp,
            color = JarvisTheme.Muted
        )

        PermissionItemCard(
            title = "1. Accessibility Screen Control (CRITICAL)",
            description = "Allows Jarvis to read screen buttons, tap, type messages, scroll, and navigate Back/Home across all apps.",
            isGranted = isAccessibilityGranted,
            buttonText = "Open Accessibility Settings",
            onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        )

        // R3.2: Restricted Settings onboarding (O-T7). Android 13+
        // blocks sideloaded apps from enabling Accessibility until
        // the user allows "restricted settings" on the app-info
        // page — without it the Accessibility toggle is GREYED OUT
        // and Jarvis cannot tap at all. Exact steps + a button to
        // the app-info page (Settings → Apps → Jarvis → ⋮ →
        // "Allow restricted settings").
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Ink),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Restricted Settings — Accessibility toggle greyed out ho to ye karo",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.OnDark
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "1. Neeche 'App Settings kholo' dabao.\n" +
                        "2. Upar ⋮ (teen dots) → 'Allow restricted settings' → Allow.\n" +
                        "3. Wapas aakar upar 'Open Accessibility Settings' se Jarvis ko ON karo.\n" +
                        "4. Agar toggle ab bhi grey hai to 'Allow restricted settings' dobara check karo — bina iske Jarvis tap nahi kar sakta.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Border
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) {
                    Text(
                        text = "App Settings kholo",
                        color = JarvisTheme.OnDark,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 1.25.0 (Shizuku): one-tap Accessibility + battery whitelist
        // via the Shizuku app (already on the user's phone). The
        // manual cards above/below stay as the fallback — this card
        // never replaces them. After a run, the screen re-reads the
        // permission states so the Accessibility card above flips to
        // GRANTED when the shell run enabled it.
        ShizukuCard(onApplied = { refreshTick++ })

        // 1.26.0 (power features): the Telecom call companion —
        // dial/answer/end/mute/DTMF/speaker without being the
        // default phone app. Setup lives here (next to Shizuku,
        // because it needs the same shell); the Calls tab (12) is
        // where calls are actually made.
        CallControlCard()

        PermissionItemCard(
            title = "2. Floating HUD Overlay (Draw Over Apps)",
            description = "Shows the draggable Jarvis Arc Reactor pill & Emergency Stop button on top of WhatsApp, Instagram, YouTube, etc.",
            isGranted = isOverlayGranted,
            buttonText = "Grant Overlay Permission",
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    )
                }
            }
        )

        PermissionItemCard(
            title = "3. Unrestricted Battery (Background Survival)",
            description = "Prevents Android from stopping Jarvis when the screen is off or when heavy apps are opened.",
            isGranted = isBatteryUnrestricted,
            buttonText = "Allow Unrestricted Battery",
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        )
                    }
                }
            }
        )

        PermissionItemCard(
            title = "4. Notification Reader Access",
            description = "Lets Jarvis read incoming WhatsApp, SMS, and system notifications aloud and reply on your command.",
            isGranted = isNotificationListenerGranted,
            buttonText = "Enable Notification Access",
            onClick = {
                context.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }
        )

        PermissionItemCard(
            title = "5. Microphone & Voice Recognition",
            description = "Required for 'Hey Jarvis' wake word and friendly Hinglish voice conversation.",
            isGranted = isMicGranted,
            buttonText = "Open App Permissions",
            onClick = {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}")
                    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                )
            }
        )

        // 1.67.0 (S4): Vivo keep-alive checklist. Battery
        // exemption (upar card 3) Jarvis khud verify karta hai —
        // baaki items ke liye Vivo koi public read nahi deta,
        // isliye har tick user ki apni baat hai ("maine khud
        // check karke tick kiya") — UI ye saaf kehta hai, aur
        // koi item kabhi GRANTED ke roop me nahi dikhaya jata.
        // 1.67.0 (S5.2): the never-Force-Stop rule lives here too.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Ink),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Vivo Keep-Alive Checklist — Jarvis ko bina ruke chalane ke liye",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Battery exemption (upar card 3) Jarvis khud verify karta hai. Neeche wale items Vivo verify nahi karne deta — jo tumne khud kiya ho use tick karo. Tick tumhari baat hai, system read nahi.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Border
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "1. Unrestricted Battery — upar card 3 dekho (GRANTED hone par ye poora hai).",
                    fontSize = 12.sp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(10.dp))
                ChecklistTickRow(
                    number = "2",
                    title = "Autostart ON",
                    instruction = "Settings → Apps → Jarvis → Autostart ON karo — warna reboot ke baad Jarvis khud start nahi hoga.",
                    done = prefs.checklistAutostartDone,
                    onToggle = {
                        prefs.checklistAutostartDone = !prefs.checklistAutostartDone
                        refreshTick++
                    },
                    actionButtonText = "App Settings kholo",
                    onActionClick = {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        )
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                ChecklistTickRow(
                    number = "3",
                    title = "Recents me lock karo",
                    instruction = "Recents (square button) me Jarvis card ko lock karo — swipe karke hatane par bhi band na ho.",
                    done = prefs.checklistRecentsLockDone,
                    onToggle = {
                        prefs.checklistRecentsLockDone = !prefs.checklistRecentsLockDone
                        refreshTick++
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                ChecklistTickRow(
                    number = "4",
                    title = "iManager cleaner se bachao",
                    instruction = "iManager → App manager → Jarvis → background cleanup OFF rakho — warna iManager Jarvis ko band kar dega.",
                    done = prefs.checklistNoCleanerDone,
                    onToggle = {
                        prefs.checklistNoCleanerDone = !prefs.checklistNoCleanerDone
                        refreshTick++
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                ChecklistTickRow(
                    number = "5",
                    title = "Power saving se bachao",
                    instruction = "Battery → Power saving ON ho to Jarvis band ho sakta hai — power saving me Jarvis ko allow rakho.",
                    done = prefs.checklistNoPowerSavingDone,
                    onToggle = {
                        prefs.checklistNoPowerSavingDone = !prefs.checklistNoPowerSavingDone
                        refreshTick++
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "6. Restricted Settings — upar wala Restricted Settings card dekho (Accessibility toggle grey ho to).",
                    fontSize = 12.sp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Jarvis ko kabhi Force Stop mat karo — uske baad kuch bhi use wapas nahi la sakta, sirf tum app kholo to.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Executing
                )
            }
        }

        // 1.67.0 (S1.2): Watchdog — the one-time grant wizard +
        // status, on the existing setup screen (no new tab). The
        // grant runs AFTER Shizuku is up, verifies by read-back,
        // and only then turns the watchdog ON. Turning the
        // watchdog OFF removes self-healing — the card says so.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Ink),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Watchdog — Accessibility self-heal",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Grant ke baad Jarvis apni Accessibility entry khud dobara ON kar leta hai — Shizuku server band ho tab bhi. Grant ek baar hota hai (Wi-Fi pairing session me), phir reboot ke baad bhi rehta hai.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Border
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = watchdogLine,
                    fontSize = 12.sp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            watchdogScope.launch {
                                if (!WatchdogBootstrap.isDeclared(context)) {
                                    watchdogStatus = WatchdogBootstrap.declarationMissingDetail()
                                    return@launch
                                }
                                watchdogStatus = "Grant kar raha hoon…"
                                // 1.67.0 rebase: the 1.65.0 bootstrap
                                // (helper grant_watchdog first, Shizuku
                                // fallback, read-back verified) is the
                                // one grant path — no duplicate wizard.
                                val result = WatchdogBootstrap.runGrant(context) { cmd ->
                                    ShizukuManager.exec(cmd).getOrNull()
                                }
                                prefs.watchdogGrantVerified = result.verified
                                if (result.verified) {
                                    prefs.watchdogEnabled = true
                                    watchdogStatus = "Watchdog grant verified (${result.transport}) — Accessibility self-heal ON hai."
                                } else {
                                    watchdogStatus = "Grant verify nahi hua: ${result.reason}"
                                }
                                refreshTick++
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text(
                            text = "Grant karo",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Watchdog",
                            fontSize = 12.sp,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = prefs.watchdogEnabled,
                            onCheckedChange = {
                                prefs.watchdogEnabled = it
                                refreshTick++
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Watchdog OFF karne se self-heal band ho jata hai — Accessibility band hone par Jarvis khud wapas ON nahi karega.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Border
                )
                if (watchdogStatus.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = watchdogStatus,
                        fontSize = 12.sp,
                        color = Color.White
                    )
                }
            }
        }
    }
}

