package com.jarvis.autonomous.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.live.LiveChatCoordinator
import com.jarvis.autonomous.live.LiveChatMessage
import com.jarvis.autonomous.live.LiveDestination
import com.jarvis.autonomous.live.LiveState
import com.jarvis.autonomous.live.LiveStreamConfig
import com.jarvis.autonomous.live.LiveStreamCoordinator
import com.jarvis.autonomous.live.LiveStreamKeyStore
import com.jarvis.autonomous.live.LiveVideoSource
import com.jarvis.autonomous.live.MultiStreamPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 1.37.0 (YouTube Live v1) + 1.53.0 (L2/L3 + camera + SL-17) —
 * the streaming Live tab (tab 14). This is the LIVE STREAM
 * control panel — NOT the "liveTab" in BrowserScreen.kt (that is
 * a live *browser* tab).
 *
 * The screen itself shows nothing of the stream (no GL preview):
 * it controls the stream and reports its status. Screen mode
 * streams the phone screen — the user switches to the Browser
 * tab (5) to show Jarvis's browser. Camera mode streams the
 * phone camera (front/back switchable while live).
 *
 * Going live needs the user's explicit per-session approval:
 * Go Live -> confirm gate (this dialog) -> system screen-
 * capture consent (screen mode only) -> service starts. The tab
 * never starts a public live on its own, and stream keys are
 * never shown, logged or spoken — key fields are write-only
 * (never pre-filled from storage).
 *
 * SL-13: a TEXT reply to the live chat is a separate public act
 * — it needs its own per-message confirm dialog here. Voice
 * replies (auto or "Jawab do") speak into the stream only and
 * never post text.
 *
 * SL-17: while LIVE the tab shows "LIVE — private content will
 * pause the stream". The privacy watch pauses automatically
 * (Accessibility on); the Pause button pauses manually.
 */
@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by LiveStreamCoordinator.status.collectAsState()
    val chatStatus by LiveChatCoordinator.status.collectAsState()
    val chatMessages by LiveChatCoordinator.messages.collectAsState()

    var settings by remember { mutableStateOf(LiveStreamCoordinator.loadSettings(context)) }
    var destinations by remember { mutableStateOf(LiveStreamCoordinator.loadDestinations(context)) }
    var eligible by remember { mutableStateOf(LiveStreamCoordinator.loadEligible(context)) }
    var chatId by remember { mutableStateOf(LiveStreamCoordinator.loadChatId(context)) }
    var autoReply by remember { mutableStateOf(LiveStreamCoordinator.loadAutoReply(context)) }
    var instagramUrl by remember { mutableStateOf(LiveStreamCoordinator.loadInstagramUrl(context)) }

    var ytKeyInput by remember { mutableStateOf("") }
    var fbKeyInput by remember { mutableStateOf("") }
    var igKeyInput by remember { mutableStateOf("") }
    var igUrlInput by remember { mutableStateOf(instagramUrl) }
    var chatIdInput by remember { mutableStateOf(chatId) }
    var ytKeySaved by remember { mutableStateOf(LiveStreamKeyStore.hasFor(context, LiveDestination.YOUTUBE)) }
    var fbKeySaved by remember { mutableStateOf(LiveStreamKeyStore.hasFor(context, LiveDestination.FACEBOOK)) }
    var igKeySaved by remember { mutableStateOf(LiveStreamKeyStore.hasFor(context, LiveDestination.INSTAGRAM)) }

    var showConfirm by remember { mutableStateOf(false) }
    var showResumeConfirm by remember { mutableStateOf(false) }
    var replyTarget by remember { mutableStateOf<LiveChatMessage?>(null) }
    var replyText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    // Camera runtime permission (camera mode only).
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        message = if (granted) "Camera permission mil gayi — dobara Go Live dabao."
        else "Camera permission nahi mili — Permissions tab me Camera on karo."
    }

    // Live elapsed ticker (1 s) — only while live.
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.state) {
        if (status.state == LiveState.LIVE) {
            while (true) {
                delay(1000)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val isBusy = status.state == LiveState.LIVE ||
        status.state == LiveState.PREPARING ||
        status.state == LiveState.RECONNECTING
    val isPaused = status.state == LiveState.PRIVACY_PAUSED
    // 2.3.5: voice/agent "live jao" -> wahi confirm dialog
    // khule, user tap kare tabhi live (voice haan akela nahi).
    val agentConfirm by LiveStreamCoordinator.agentConfirmRequest
        .collectAsState()
    LaunchedEffect(agentConfirm) {
        if (agentConfirm) {
            LiveStreamCoordinator.consumeAgentConfirmRequest()
            if (!isBusy && !isPaused) showConfirm = true
        }
    }

    // Upload estimate for the currently selected destinations.
    val allowedPreview = MultiStreamPolicy.allowedDestinations(
        destinations, eligible, settings
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionTitle("Jarvis LIVE")
        Text(
            text = "YouTube (main) + Facebook + Instagram — Jarvis ki screen ya camera live jata hai. " +
                "Browser tab kholo — jo screen par dikhega, wahi live jayega (screen mode).",
            fontSize = 13.sp,
            color = JarvisTheme.Muted
        )

        // ---- SL-17 indicator (required while live) ----
        if (status.state == LiveState.LIVE) {
            Text(
                text = "LIVE — private content (OTP / banking / password / health / private message) " +
                    "dikhe to stream khud pause ho jayega" +
                    if (status.privacyWatchOn) " (auto-pause ON)."
                    else " (auto-pause OFF — Accessibility band hai; Pause button se khud roko).",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.Error
            )
        }

        // ---- Status card ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = when (status.state) {
                        LiveState.IDLE -> "Band hai"
                        LiveState.PREPARING -> "Taiyaar ho raha hai…"
                        LiveState.LIVE -> "● LIVE"
                        LiveState.RECONNECTING -> "Dobara jud raha hai…"
                        LiveState.PRIVACY_PAUSED -> "Pause hai (private content)"
                        LiveState.ERROR -> "Error"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (status.state == LiveState.LIVE) JarvisTheme.Error
                    else JarvisTheme.Ink
                )
                Text(
                    text = LiveStreamConfig.describe(status, nowMs),
                    fontSize = 13.sp,
                    color = JarvisTheme.Ink
                )
                // Per-destination lines (multistream).
                for ((dest, destStatus) in status.destinations) {
                    val label = MultiStreamPolicy.label(dest)
                    val line = when (destStatus.state) {
                        LiveState.LIVE -> "$label: LIVE" +
                            if (destStatus.bitrateKbps > 0) " • ${destStatus.bitrateKbps} kbps" else ""
                        LiveState.RECONNECTING -> "$label: dobara jud raha hai…"
                        LiveState.ERROR -> "$label: ${destStatus.lastError.ifBlank { "error" }}"
                        LiveState.PRIVACY_PAUSED -> "$label: pause hai"
                        else -> "$label: ${destStatus.state.name.lowercase()}"
                    }
                    Text(text = line, fontSize = 13.sp, color = JarvisTheme.Ink)
                }
                if (status.micActive) {
                    Text(
                        text = "Mic stream me aa raha hai.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                }
                if (!status.lastError.isNullOrBlank() && status.state == LiveState.ERROR) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = status.lastError,
                        fontSize = 13.sp,
                        color = JarvisTheme.Error
                    )
                }
            }
        }

        // ---- Go Live / Stop / Pause / Resume ----
        if (isBusy) {
            Button(
                onClick = {
                    LiveStreamCoordinator.stopLive(context)
                    message = "Live band ho raha hai…"
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
            ) { Text("Stop Live") }
            if (status.state == LiveState.LIVE) {
                OutlinedButton(
                    onClick = {
                        LiveStreamCoordinator.pauseForPrivacy("manual")
                        message = "Stream pause ho gaya — Resume se dobara live karo."
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Privacy Pause") }
                if (settings.source == LiveVideoSource.CAMERA) {
                    OutlinedButton(
                        onClick = {
                            LiveStreamCoordinator.switchCamera(context)
                            settings = settings.copy(frontCamera = !settings.frontCamera)
                            LiveStreamCoordinator.saveSettings(context, settings)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (settings.frontCamera) "Back camera karo" else "Front camera karo") }
                }
            }
        } else if (isPaused) {
            Button(
                onClick = { showResumeConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Error)
            ) { Text("Resume Live") }
            OutlinedButton(
                onClick = {
                    LiveStreamCoordinator.stopLive(context)
                    message = "Live band ho gaya."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Stop Live") }
        } else {
            Button(
                onClick = {
                    if (!ytKeySaved && LiveDestination.YOUTUBE in destinations) {
                        message = "Pehle YouTube stream key daalo (neeche Settings me)."
                    } else if (settings.source == LiveVideoSource.CAMERA &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.CAMERA
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        showConfirm = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Error)
            ) { Text("Go Live") }
        }

        message?.let {
            Text(text = it, fontSize = 13.sp, color = JarvisTheme.Ink)
        }

        // ---- Source + picture settings ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Source aur picture",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            settings = settings.copy(source = LiveVideoSource.SCREEN)
                            LiveStreamCoordinator.saveSettings(context, settings)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (settings.source == LiveVideoSource.SCREEN)
                                JarvisTheme.Primary else JarvisTheme.Muted
                        )
                    ) { Text("Screen") }
                    Button(
                        onClick = {
                            settings = settings.copy(source = LiveVideoSource.CAMERA)
                            LiveStreamCoordinator.saveSettings(context, settings)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (settings.source == LiveVideoSource.CAMERA)
                                JarvisTheme.Primary else JarvisTheme.Muted
                        )
                    ) { Text("Camera") }
                }
                if (settings.source == LiveVideoSource.CAMERA) {
                    Text(
                        text = "Camera mode: ek hi destination live hota hai (ek camera, ek stream). " +
                            "Mic hamesha on rehta hai — tum bhi sunai doge. " +
                            "Landscape me phone pakdo (720p); front camera default hai.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Front camera (off = back)",
                            fontSize = 13.sp,
                            color = JarvisTheme.Ink
                        )
                        Switch(
                            checked = settings.frontCamera,
                            onCheckedChange = { checked ->
                                settings = settings.copy(frontCamera = checked)
                                LiveStreamCoordinator.saveSettings(context, settings)
                            }
                        )
                    }
                } else {
                    Text(
                        text = "Screen mode: Browser tab (5) kholo — jo screen par dikhega wahi live jayega. " +
                            "Landscape me phone ghumao to 720p view sahi rahega.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Mic bhi stream me (screen mode)",
                            fontSize = 13.sp,
                            color = JarvisTheme.Ink
                        )
                        Switch(
                            checked = settings.micInStream,
                            onCheckedChange = { checked ->
                                settings = settings.copy(micInStream = checked)
                                LiveStreamCoordinator.saveSettings(context, settings)
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "1080p (default 720p)",
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                    Switch(
                        checked = settings.use1080p,
                        onCheckedChange = { checked ->
                            settings = settings.copy(use1080p = checked)
                            LiveStreamCoordinator.saveSettings(context, settings)
                        }
                    )
                }
                Text(
                    text = "720p default hai (battery/thermal sane). 1080p sirf YouTube-only " +
                        "live ke liye — zyada battery aur garam phone.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }
        }

        // ---- Destinations (multistream) ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Destinations",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink
                )
                Text(
                    text = MultiStreamPolicy.uploadEstimateLine(allowedPreview, settings),
                    fontSize = 13.sp,
                    color = JarvisTheme.Ink
                )
                // YouTube (main, always on).
                Text(
                    text = "YouTube (main) — ${if (ytKeySaved) "key save hai (encrypted)" else "key nahi hai"}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink
                )
                OutlinedTextField(
                    value = ytKeyInput,
                    onValueChange = { ytKeyInput = it },
                    label = { Text("YouTube stream key") },
                    placeholder = { Text("YouTube Studio → Go Live → Stream key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (ytKeyInput.isBlank()) {
                                message = "Key khaali hai — pehle key daalo."
                            } else {
                                LiveStreamKeyStore.putFor(
                                    context, LiveDestination.YOUTUBE, ytKeyInput
                                )
                                ytKeyInput = ""
                                ytKeySaved = true
                                message = "YouTube key save ho gayi (encrypted)."
                            }
                        }
                    ) { Text("Key Save Karo") }
                    if (ytKeySaved) {
                        OutlinedButton(
                            onClick = {
                                LiveStreamKeyStore.clearFor(context, LiveDestination.YOUTUBE)
                                ytKeySaved = false
                                message = "YouTube key hata di gayi."
                            }
                        ) { Text("Key Hatao") }
                    }
                }
                // Facebook.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Facebook bhi live karo",
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                    Switch(
                        checked = LiveDestination.FACEBOOK in destinations,
                        onCheckedChange = { checked ->
                            destinations = if (checked) destinations + LiveDestination.FACEBOOK
                            else destinations - LiveDestination.FACEBOOK
                            LiveStreamCoordinator.saveDestinations(context, destinations, eligible)
                        }
                    )
                }
                if (LiveDestination.FACEBOOK in destinations) {
                    Text(
                        text = "Page (ya professional profile) ≥ 100 followers, account ≥ 60 din purana, " +
                            "Live Producer me persistent stream key ON — ye sab check karke neeche confirm karo. " +
                            "Max 8 ghante per live. ${if (fbKeySaved) "Key save hai (encrypted)." else "Key nahi hai."}",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = LiveDestination.FACEBOOK in eligible,
                            onCheckedChange = { checked ->
                                eligible = if (checked) eligible + LiveDestination.FACEBOOK
                                else eligible - LiveDestination.FACEBOOK
                                LiveStreamCoordinator.saveDestinations(context, destinations, eligible)
                            }
                        )
                        Text(
                            text = "Facebook eligibility confirm hai (100+ followers, persistent key)",
                            fontSize = 12.sp,
                            color = JarvisTheme.Ink
                        )
                    }
                    OutlinedTextField(
                        value = fbKeyInput,
                        onValueChange = { fbKeyInput = it },
                        label = { Text("Facebook stream key") },
                        placeholder = { Text("Live Producer → persistent stream key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (fbKeyInput.isBlank()) {
                                    message = "Key khaali hai — pehle key daalo."
                                } else {
                                    LiveStreamKeyStore.putFor(
                                        context, LiveDestination.FACEBOOK, fbKeyInput
                                    )
                                    fbKeyInput = ""
                                    fbKeySaved = true
                                    message = "Facebook key save ho gayi (encrypted)."
                                }
                            }
                        ) { Text("Key Save Karo") }
                        if (fbKeySaved) {
                            OutlinedButton(
                                onClick = {
                                    LiveStreamKeyStore.clearFor(context, LiveDestination.FACEBOOK)
                                    fbKeySaved = false
                                    message = "Facebook key hata di gayi."
                                }
                            ) { Text("Key Hatao") }
                        }
                    }
                }
                // Instagram.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Instagram bhi live karo",
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                    Switch(
                        checked = LiveDestination.INSTAGRAM in destinations,
                        onCheckedChange = { checked ->
                            destinations = if (checked) destinations + LiveDestination.INSTAGRAM
                            else destinations - LiveDestination.INSTAGRAM
                            LiveStreamCoordinator.saveDestinations(context, destinations, eligible)
                        }
                    )
                }
                if (LiveDestination.INSTAGRAM in destinations) {
                    Text(
                        text = "Professional (Business/Creator) account + Live Producer dikhe " +
                            "(instagram.com → Create → Live video). Key HAR LIVE se pehle nayi " +
                            "milti hai — yahan daalo, live ke baad hata di jayegi. Max 1 ghanta. " +
                            "Vertical (9:16) — sirf CAMERA source se; screen source se nahi. " +
                            "Camera mode me ek hi destination live hota hai.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = LiveDestination.INSTAGRAM in eligible,
                            onCheckedChange = { checked ->
                                eligible = if (checked) eligible + LiveDestination.INSTAGRAM
                                else eligible - LiveDestination.INSTAGRAM
                                LiveStreamCoordinator.saveDestinations(context, destinations, eligible)
                            }
                        )
                        Text(
                            text = "Instagram eligibility confirm hai (Professional + Live Producer dikhta hai)",
                            fontSize = 12.sp,
                            color = JarvisTheme.Ink
                        )
                    }
                    OutlinedTextField(
                        value = igUrlInput,
                        onValueChange = {
                            igUrlInput = it
                            instagramUrl = it
                            LiveStreamCoordinator.saveChatConfig(context, chatId, autoReply, it)
                        },
                        label = { Text("Instagram RTMP server URL") },
                        placeholder = { Text("Live Producer se mili RTMP URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = igKeyInput,
                        onValueChange = { igKeyInput = it },
                        label = { Text("Instagram stream key (is live ke liye)") },
                        placeholder = { Text("Live Producer se mili per-session key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (igKeyInput.isBlank()) {
                                    message = "Key khaali hai — pehle key daalo."
                                } else {
                                    LiveStreamKeyStore.putFor(
                                        context, LiveDestination.INSTAGRAM, igKeyInput
                                    )
                                    igKeyInput = ""
                                    igKeySaved = true
                                    message = "Instagram key save ho gayi (encrypted, is live ke liye)."
                                }
                            }
                        ) { Text("Key Save Karo") }
                        if (igKeySaved) {
                            OutlinedButton(
                                onClick = {
                                    LiveStreamKeyStore.clearFor(context, LiveDestination.INSTAGRAM)
                                    igKeySaved = false
                                    message = "Instagram key hata di gayi."
                                }
                            ) { Text("Key Hatao") }
                        }
                    }
                }
                Text(
                    text = "Keys kabhi log nahi hoti, boli nahi jati, aur kisi ko dikhayi nahi jati. " +
                        "Sirf tum ek baar daalte ho — phir har Go Live par wahi key use hoti hai " +
                        "(Instagram key har live ke liye nayi).",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }
        }

        // ---- Live Chat (L2) ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Live Chat (YouTube)",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink
                )
                Text(
                    text = when (chatStatus.state) {
                        LiveChatCoordinator.ChatState.NOT_CONFIGURED ->
                            "Chat API setup nahi hai — GCP me YouTube Data API v3 enable karo aur " +
                                "`youtube` scope se sign-in karo. Tab tak chat yahan nahi dikhega. " +
                                (chatStatus.lastError.ifBlank { "" })
                        LiveChatCoordinator.ChatState.POLLING -> "Chat live hai — comments neeche aayenge."
                        LiveChatCoordinator.ChatState.ERROR ->
                            "Chat error: ${chatStatus.lastError.ifBlank { "unknown" }}"
                        LiveChatCoordinator.ChatState.IDLE -> "Chat band hai — live chalu hote hi polling shuru hogi."
                    },
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
                OutlinedTextField(
                    value = chatIdInput,
                    onValueChange = {
                        chatIdInput = it
                        chatId = it
                        LiveStreamCoordinator.saveChatConfig(context, it, autoReply, instagramUrl)
                    },
                    label = { Text("Live Chat ID") },
                    placeholder = { Text("YouTube Studio → live chat ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Auto voice reply (sawaal / Jarvis ko bulao)",
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                    Switch(
                        checked = autoReply,
                        onCheckedChange = { checked ->
                            autoReply = checked
                            LiveStreamCoordinator.saveChatConfig(context, chatId, checked, instagramUrl)
                        }
                    )
                }
                Text(
                    text = "Jarvis sawaal aur apne naam wale comments ka short jawab STREAM me bolega " +
                        "(zyada se zyada 15 sec me ek). Chat me TEXT likhne ke liye har message par " +
                        "khud confirm karna hoga.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
                for (msg in chatMessages.takeLast(10)) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = "${msg.author}: ${msg.text}",
                                fontSize = 13.sp,
                                color = JarvisTheme.Ink
                            )
                            Text(
                                text = if (msg.voiceAnswered) "✓ Voice jawab diya gaya"
                                else if (msg.chatAnswered) "✓ Chat me jawab likha gaya"
                                else "",
                                fontSize = 11.sp,
                                color = JarvisTheme.Muted
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val ok = LiveChatCoordinator.answerMessage(msg, context)
                                            message = if (ok) "Jawab stream me bola ja raha hai."
                                            else "Jawab nahi bola gaya — dobara try karo."
                                        }
                                    }
                                ) { Text("Jawab do") }
                                OutlinedButton(
                                    onClick = {
                                        replyTarget = msg
                                        replyText = ""
                                    }
                                ) { Text("Chat me likho") }
                            }
                        }
                    }
                }
            }
        }

        // ---- How it works ----
        Text(
            text = "Kaise kaam karta hai:\n" +
                "1. Go Live dabao → confirm karo → screen-capture ki permission do (screen mode) ya camera chalu hoga (camera mode).\n" +
                "2. Screen mode me Browser tab (5) kholo — jo screen par dikhega wahi live jayega.\n" +
                "3. Jarvis jo bolega, wahi awaaz stream me jayegi. Live-mode (Gemini Live) ki awaaz stream me nahi aati.\n" +
                "4. Live Chat on ho to Jarvis sawaalon ka jawab stream me bolega.\n" +
                "5. OTP / banking / password / health / private message dikhe to stream khud pause ho jayega — Resume se dobara live karo.\n" +
                "6. Network tutne par har destination khud dobara judta hai (10 koshish tak).",
            fontSize = 12.sp,
            color = JarvisTheme.Muted
        )
    }

    // ---- Confirm gate (per-session approval, SL-13) ----
    if (showConfirm) {
        val destNames = allowedPreview.joinToString(", ") { MultiStreamPolicy.label(it) }
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("LIVE jao?") },
            text = {
                Text(
                    "Ye PUBLIC live hoga — " +
                        if (settings.source == LiveVideoSource.CAMERA) "camera jo dikha raha hai"
                        else "screen par jo kuch dikh raha hai (browser, chats, notifications)" +
                            " sab $destNames par dikhega. " +
                            "Resolution: ${settings.width}x${settings.height}. " +
                            "Rokne ke liye Stop Live dabao ya notification se Stop karo."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        when (val check = LiveStreamCoordinator.requestGoLive(
                            context, settings, destinations, eligible,
                            chatId, autoReply, instagramUrl
                        )) {
                            LiveStreamCoordinator.GoLiveCheck.Ready -> {
                                message = if (settings.source == LiveVideoSource.CAMERA) {
                                    "Camera live shuru ho raha hai…"
                                } else {
                                    "Screen-capture ki permission maangi ja rahi hai…"
                                }
                            }
                            is LiveStreamCoordinator.GoLiveCheck.NoKey -> {
                                message = "${MultiStreamPolicy.label(check.dest)} ki stream key nahi hai — pehle key daalo."
                            }
                            is LiveStreamCoordinator.GoLiveCheck.Blocked -> {
                                message = check.reason
                            }
                            LiveStreamCoordinator.GoLiveCheck.AlreadyLive -> {
                                message = "Live pehle se chal raha hai."
                            }
                            LiveStreamCoordinator.GoLiveCheck.NoLauncher -> {
                                message = "Live abhi taiyaar nahi — app dobara kholo."
                            }
                        }
                    }
                ) { Text("Haan, Go Live") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // ---- Resume confirm (SL-13: resume is a new public act) ----
    if (showResumeConfirm) {
        AlertDialog(
            onDismissRequest = { showResumeConfirm = false },
            title = { Text("Dobara LIVE karo?") },
            text = {
                Text(
                    "Stream pause tha (private content). Resume karne par wahi broadcast " +
                        "dobara live hoga — screen par jo kuch dikh raha hai sab dikhega. " +
                        "Pehle check karo ki screen par kuch private to nahi hai."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResumeConfirm = false
                        LiveStreamCoordinator.resumeLive(context)
                        message = "Dobara jud raha hai…"
                    }
                ) { Text("Haan, Resume") }
            },
            dismissButton = {
                TextButton(onClick = { showResumeConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // ---- Chat text reply (SL-13: per-message approval) ----
    replyTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { replyTarget = null },
            title = { Text("Chat me jawab likho?") },
            text = {
                Column {
                    Text(
                        text = "${target.author}: ${target.text}",
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { replyText = it },
                        label = { Text("Jawab (chat me dikhega)") },
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "Ye PUBLIC chat message hoga — ek baar likha to sab dekhenge.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val text = replyText
                        val msg = target
                        replyTarget = null
                        scope.launch {
                            val ok = LiveChatCoordinator.postChatReply(msg, text, chatId)
                            message = if (ok) "Jawab chat me likh diya gaya."
                            else "Chat me jawab nahi likha gaya — API setup / network check karo."
                        }
                    }
                ) { Text("Chat me likho") }
            },
            dismissButton = {
                TextButton(onClick = { replyTarget = null }) { Text("Cancel") }
            }
        )
    }
}
