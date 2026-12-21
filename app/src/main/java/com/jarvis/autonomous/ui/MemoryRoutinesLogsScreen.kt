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
fun MemoryRoutinesLogsScreen(
    prefs: JarvisPreferences,
    onRunRoutineNow: (String) -> Unit,
    // 1.30.0 (S5): reverse cross-link — the Learned Skills card
    // points at the Skills tab (hub catalog), mirroring the
    // Skills tab's "Trained tab (9)" line.
    onOpenSkillsTab: (() -> Unit)? = null
) {
    var memories by remember { mutableStateOf(prefs.getMemories()) }
    var newMemoryText by remember { mutableStateOf("") }

    var routines by remember { mutableStateOf(prefs.getRoutines()) }
    var newTrigger by remember { mutableStateOf("") }
    var newRoutinePrompt by remember { mutableStateOf("") }

    // 1.5.3-PRO: learned-skills manifests (on-device only).
    // 1.5.3-PRO fix: LocalContext.current is a @Composable call — it
    // must NOT sit inside remember { } (CI: "invocations can only
    // happen from the context of a @Composable function"). Hoist it.
    val skillContext = LocalContext.current
    val skillStore = remember { LearnedRoutineStore(skillContext) }
    var skills by remember { mutableStateOf(skillStore.loadSkillManifests()) }
    // 1.11.0-PRO (self-extension): quarantined CODE proposals.
    // U8 (R1 audit follow-up, B3): the rows below now carry
    // Approve / Reject — the user can answer on the phone instead
    // of waiting for server/admin only. Approve records the USER's
    // yes locally (status "user_approved"); it installs NOTHING and
    // enables NOTHING — the skill stays quarantined server-side
    // until an admin approves it via /api/skills/review (clean
    // re-scan + Ed25519 sign), and CODE enters the app only through
    // the next APK build. Reject records "user_rejected" + a block,
    // so the loop never re-proposes it (24 h cooldown).
    val selfExtStore = remember {
        SelfExtensionStore(File(skillContext.filesDir, "device-memory/self-extension"))
    }
    var proposals by remember { mutableStateOf(selfExtStore.loadProposals()) }
    var proposalNote by remember { mutableStateOf("") }
    // R4.11 (U8-SERVER): the Approve tap below also signals the hub
    // (POST /api/skills/approve) — this scope runs that call.
    val approveScope = rememberCoroutineScope()

    val logs by JarvisStateRepository.executionLogs.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SectionTitle("Friend Memory, Voice Macros & Logs")

        // Diagnostics FIRST (1.4.3): moved to the TOP of this tab —
        // it was Section 4 and users never scrolled far enough to
        // see it. INSIDE this
        // tab on purpose, NOT a new bottom-bar tab (8 already crowd
        // small screens). Nothing here auto-uploads or phones home:
        // the user copies the report manually and pastes it back.
        run {
            val diagContext = LocalContext.current
            val diagnostics by JarvisStateRepository.diagnostics.collectAsState()
            val micFatalState by JarvisStateRepository.micFatal.collectAsState()
            val micLoopOn by JarvisStateRepository.micLoopEnabled.collectAsState()
            val micLive by JarvisStateRepository.micListening.collectAsState()
            // 1.4.8 (G8 F2): live wake state for the report's mode.
            val wakeLive by JarvisStateRepository.wakeListening.collectAsState()
            var copiedNote by remember { mutableStateOf("") }
            var lastCrash by remember {
                mutableStateOf(JarvisDiagnosticsFile.readLastCrash())
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Diagnostics / Bug report", fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Primary)
                    Text(
                        text = "Kuch gadbad ho to COPY dabao aur report mujhe bhej do. " +
                            "Isme kabhi key, token, poori licence key, contact, message " +
                            "ya photo nahi aata — sirf states, codes aur last lines.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Muted
                    )
                    Text(
                        text = "Mic: loop=${if (micLoopOn) "ON" else "OFF"} · listening=${if (micLive) "YES" else "NO"} · " +
                            "last error code=${run { val f = micFatalState; if (f == null || f.code < 0) "none" else f.code.toString() }}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Overlay now: ${if (diagContext.let {
                            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
                                android.provider.Settings.canDrawOverlays(it)
                        }) "GRANTED" else "NOT GRANTED"}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "Diagnostics lines: ${diagnostics.size} · Last crash: ${lastCrash?.take(160) ?: "none"}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val report = buildDiagnosticsReport(
                                    diagContext, prefs, diagnostics,
                                    micFatalState, micLoopOn, micLive, wakeLive, lastCrash
                                )
                                val cm = diagContext.getSystemService(Context.CLIPBOARD_SERVICE)
                                    as ClipboardManager
                                cm.setPrimaryClip(
                                    ClipData.newPlainText("Jarvis diagnostics", report)
                                )
                                copiedNote = "Copied — ab mujhe paste kar do."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                        ) {
                            Text("Copy bug report", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                JarvisStateRepository.clearDiagnostics()
                                lastCrash = null
                                copiedNote = "Diagnostics cleared."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) {
                            Text("Clear", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                        // U7 (R1 audit follow-up, A7): one cheap RAM
                        // sample (total/avail/heap/low-memory) as a
                        // RAM_SAMPLE diagnostics entry — on demand
                        // only, no background sampling. The entry
                        // shows in the list below via the mirror.
                        Button(
                            onClick = {
                                JarvisDiagnosticsFile.recordMemorySample(diagContext)
                                copiedNote = "RAM sample record ho gaya — neeche diagnostics me dekho."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) {
                            Text("RAM check", color = JarvisTheme.OnDark, fontSize = 12.sp)
                        }
                    }
                    if (copiedNote.isNotBlank()) {
                        Text(copiedNote, fontSize = 12.sp, color = JarvisTheme.Success)
                    }
                    diagnostics.takeLast(20).reversed().forEach { entry ->
                        Text(
                            text = "[${entry.time}] ${entry.area}/${entry.code}: ${entry.message}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = JarvisTheme.Muted
                        )
                    }
                }
            }
        }

        // 1.26.0 (power features): Phone Health — the M0 probe.
        // Runs P1–P10 on this phone and shows every result, so the
        // user can report back whether the 1.64.0 audio engine is
        // possible (P2+P3 must both pass). Placed here, right after
        // Diagnostics, because it IS a diagnostic.
        PhoneHealthCard(prefs = prefs)

        // Section 1: Custom Voice Routines (Macros)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Custom Voice Routines (1-Command Macros)", fontWeight = FontWeight.Bold, color = JarvisTheme.Success)
                routines.forEach { routine ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(JarvisTheme.Cream)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Say: \"${routine.triggerPhrase}\"", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.Primary)
                            Text(routine.actionPrompt, fontSize = 11.sp, color = Color.LightGray)
                        }
                        IconButton(onClick = { onRunRoutineNow(routine.actionPrompt) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Run", tint = JarvisTheme.Success)
                        }
                        IconButton(onClick = {
                            prefs.removeRoutine(routine.id)
                            routines = prefs.getRoutines()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = JarvisTheme.Error)
                        }
                    }
                }

                OutlinedTextField(
                    value = newTrigger,
                    onValueChange = { newTrigger = it },
                    label = { Text("Voice Trigger (e.g. gym mode)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = newRoutinePrompt,
                    onValueChange = { newRoutinePrompt = it },
                    label = { Text("Instruction for Jarvis") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        if (newTrigger.isNotBlank() && newRoutinePrompt.isNotBlank()) {
                            prefs.addRoutine(newTrigger, newRoutinePrompt)
                            routines = prefs.getRoutines()
                            newTrigger = ""
                            newRoutinePrompt = ""
                        }
                    }
                ) {
                    Text("+ Add Voice Routine")
                }
            }
        }

        // Section 1b: Learned Skills (1.5.3-PRO) — on-device
        // skill manifests (versioned, user-approved, phone par
        // hi). These NEVER leave the phone: no upload, no
        // server, no global publish. A disabled skill never
        // replays — the LLM loop handles the command instead.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Learned Skills (On-Device Only)", fontWeight = FontWeight.Bold, color = JarvisTheme.Success)
                Text(
                    "Ye skills sirf is phone par rehti hain — kahin upload nahi hoti. Band ki hui skill dobara nahi chalegi.",
                    fontSize = 11.sp, color = JarvisTheme.Muted
                )
                // 1.30.0 (S5): reverse cross-link — hub ki skills
                // Skills tab (10) me hain, yehi list wahan bhi dikhti hai.
                if (onOpenSkillsTab != null) {
                    Text(
                        "Hub ki skills Skills tab me dekho — wahan se install / band kar sakte ho.",
                        fontSize = 12.sp, color = JarvisTheme.Success,
                        modifier = Modifier.clickable { onOpenSkillsTab() }
                    )
                }
                if (skills.isEmpty()) {
                    Text(
                        "Abhi koi skill seekhi nahi — koi kaam dobara karne par Jarvis use seekh lega.",
                        fontSize = 12.sp, color = JarvisTheme.Muted
                    )
                }
                skills.forEach { skill ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(JarvisTheme.Cream)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Say: \"${skill.displayName}\"", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.Primary)
                            // 1.11.0-PRO (self-extension): self-added
                            // skills show their origin + licence.
                            if (skill.origin == "self_extended") {
                                Text("Jarvis ne khud joda", fontSize = 11.sp, color = JarvisTheme.Success)
                                skill.provenance?.let { prov ->
                                    Text("Licence: ${prov.licence} · Cost: ${prov.costUsd}", fontSize = 11.sp, color = JarvisTheme.Muted)
                                }
                            }
                            Text("Used ${skill.useCount} times", fontSize = 11.sp, color = Color.LightGray)
                        }
                        Switch(
                            checked = skill.enabled,
                            onCheckedChange = { checked ->
                                skillStore.setSkillEnabled(skill.id, checked)
                                skills = skillStore.loadSkillManifests()
                            }
                        )
                        IconButton(onClick = {
                            skillStore.deleteSkill(skill.id)
                            skills = skillStore.loadSkillManifests()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = JarvisTheme.Error)
                        }
                    }
                }
                // 1.11.0-PRO (self-extension, §6): quarantined CODE
                // proposals — U8 (R1): Approve / Reject card, not a
                // read-only row any more. Approve = the user's yes,
                // recorded locally; the scan + sign gates still sit
                // server-side (admin review), nothing installs or
                // enables from this card. Reject = local "no" + a
                // 24 h block so the loop never re-proposes it.
                proposals.forEach { proposal ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(JarvisTheme.LavenderTint)
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Proposal: ${proposal.capability}", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.DeepPurple)
                        Text(
                            when (proposal.status) {
                                "quarantined" -> "pending approval · Licence: ${proposal.licence}"
                                "user_approved" -> "tumne approve kiya — admin review + scan baaki · Licence: ${proposal.licence}"
                                "user_rejected" -> "tumne reject kiya · Licence: ${proposal.licence}"
                                else -> "${proposal.status} · Licence: ${proposal.licence}"
                            },
                            fontSize = 11.sp,
                            color = JarvisTheme.Muted
                        )
                        if (proposal.status == "quarantined") {
                            Text(
                                "Approve karne par bhi kuch install nahi hoga — skill tabhi aayegi jab admin review + scan pass hoga. Reject karne par ye proposal dobara nahi aayega.",
                                fontSize = 11.sp,
                                color = JarvisTheme.Muted
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        selfExtStore.updateProposalStatus(proposal.id, "user_approved")
                                        proposals = selfExtStore.loadProposals()
                                        proposalNote = "Approve kar diya — tumhari pasand record hui. Ab admin review + scan ka intezaar hai; kuch install nahi hua."
                                        JarvisStateRepository.addDiagnostic(
                                            "self-extension", "PROPOSAL_USER_APPROVED",
                                            "capability=${proposal.capability}"
                                        )
                                        // R4.11 (U8-SERVER): phone-side
                                        // record pehle, phir server
                                        // signal (POST /api/skills/
                                        // approve, device-signed). The
                                        // skill stays quarantined until
                                        // admin review — this only
                                        // records the user's yes. Server
                                        // fail => phone record stays +
                                        // the note says so (no silent
                                        // drop). No serverSkillId means
                                        // the proposal was never
                                        // submitted to the hub — nothing
                                        // to signal, and the note says
                                        // that instead of faking an id.
                                        val serverSkillId = proposal.serverSkillId
                                        if (serverSkillId.isBlank()) {
                                            proposalNote = "Approve kar diya — phone par record hua. " +
                                                "Ye skill hub par submit hi nahi hui thi, isliye server ko kuch batana nahi tha."
                                        } else {
                                            approveScope.launch {
                                                val result = withContext(Dispatchers.IO) {
                                                    SkillApprovalClient.approve(skillContext, serverSkillId)
                                                }
                                                proposalNote = when (result) {
                                                    is SkillApprovalClient.ApproveResult.Ok ->
                                                        "Approve kar diya — phone par record hua, server ko bhi bata diya. " +
                                                            "Ab admin review + scan ka intezaar hai; kuch install nahi hua."
                                                    is SkillApprovalClient.ApproveResult.Err ->
                                                        "Approve kar diya — phone par record hua, par server ko batana fail hua (${result.message}). " +
                                                            "Tumhari pasand phone par safe hai; dobara Approve dabane par phir bhej dunga."
                                                }
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                                ) {
                                    Text("Approve", color = JarvisTheme.OnDark, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        selfExtStore.updateProposalStatus(proposal.id, "user_rejected")
                                        selfExtStore.recordBlock(
                                            BlockRecord(
                                                proposal.signature,
                                                proposal.capability,
                                                "user_rejected",
                                                "user rejected on phone",
                                                System.currentTimeMillis()
                                            )
                                        )
                                        proposals = selfExtStore.loadProposals()
                                        proposalNote = "Reject kar diya — ye proposal dobara nahi aayega (24 ghante ka block lag gaya)."
                                        JarvisStateRepository.addDiagnostic(
                                            "self-extension", "PROPOSAL_USER_REJECTED",
                                            "capability=${proposal.capability}"
                                        )
                                    }
                                ) {
                                    Text("Reject", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
                if (proposalNote.isNotBlank()) {
                    Text(proposalNote, fontSize = 12.sp, color = JarvisTheme.Success)
                }
            }
        }

        // Section 2: Long-Term Friend Memory
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Long-Term Friend Memory (Facts Jarvis Remembers)", fontWeight = FontWeight.Bold, color = JarvisTheme.Accent)
                memories.forEach { note ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("• $note", fontSize = 12.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            prefs.removeMemory(note)
                            memories = prefs.getMemories()
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = null, tint = JarvisTheme.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newMemoryText,
                        onValueChange = { newMemoryText = it },
                        placeholder = { Text("Add fact (e.g. Mom's contact is Maa)", fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = {
                        if (newMemoryText.isNotBlank()) {
                            prefs.addMemory(newMemoryText)
                            memories = prefs.getMemories()
                            newMemoryText = ""
                        }
                    }) {
                        Text("Add")
                    }
                }
            }
        }

        // Section 3: Live Execution Console Logs
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Live Activity & Accessibility Telemetry Logs", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.Primary)
                    Text(
                        text = "CLEAR",
                        fontSize = 11.sp,
                        color = JarvisTheme.Error,
                        modifier = Modifier.clickable { JarvisStateRepository.clearLogs() }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (logs.isEmpty()) {
                    Text("No logs yet.", fontSize = 11.sp, color = JarvisTheme.Muted)
                } else {
                    logs.takeLast(35).reversed().forEach { line ->
                        Text(
                            text = line,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = JarvisTheme.TealSoft,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }


    }
}

/**
 * 1.4.2 bug-report text. ALLOWED: app version/versionCode, Android
 * SDK + device model, timestamp, mic state, live overlay state +
 * last overlay failure, licence ACTIVE/UNBOUND only (key masked to
 * first/last 4 chars AT MOST — blank when none saved), provider +
 * model name, last ~50 diagnostics lines, last crash if any.
 * FORBIDDEN and never built here: API keys, HF token, full licence
 * key, passwords, contact names/numbers, message/notification text,
 * URLs containing keys, screen-tree content, image data.
 */
private fun buildDiagnosticsReport(
    context: Context,
    prefs: JarvisPreferences,
    diagnostics: List<com.jarvis.autonomous.data.DiagnosticEntry>,
    micFatal: com.jarvis.autonomous.data.MicFatalState?,
    micLoopOn: Boolean,
    micLive: Boolean,
    wakeLive: Boolean,
    lastCrash: String?
): String {
    val sb = StringBuilder()
    sb.appendLine("=== Jarvis bug report ===")
    sb.appendLine("App: ${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})")
    sb.appendLine("Android SDK: ${Build.VERSION.SDK_INT} · Model: ${Build.MODEL}")
    sb.appendLine(
        "Time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
    )
    sb.appendLine(
        // 1.4.8: mode disambiguates the loop-OFF + listening-YES
        // confusion (22:07:33 report): "loop" = command loop live,
        // "wake" = loop off AND a wake session is actually
        // running (speech without "Jarvis" is ignored by design
        // — tap mic for full commands), "off" = neither.
        // 1.4.8 (G8 F2): "wake" now reads the LIVE wake flow,
        // not the wake-word preference (a dead/never-started
        // session must never report as "wake"). The listening
        // flag itself is race-guarded at its post site (see
        // AlwaysOnMicManager onOpen).
        "Mic: loop=${if (micLoopOn) "ON" else "OFF"} · listening=${if (micLive) "YES" else "NO"} · " +
            "mode=${if (micLoopOn) "loop" else if (wakeLive) "wake" else "off"} · " +
            "last error code=${if (micFatal == null || micFatal.code < 0) "none" else micFatal.code.toString()} · " +
            "last reason=${micFatal?.reason ?: "none"}"
    )
    val overlayNow = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        android.provider.Settings.canDrawOverlays(context)
    val lastOverlayFailure = diagnostics.lastOrNull { it.area == "overlay" }
    sb.appendLine(
        "Overlay: now=${if (overlayNow) "GRANTED" else "NOT GRANTED"} · " +
            "last failure=${lastOverlayFailure?.let { "${it.code}: ${it.message}" } ?: "none"}"
    )
    val licencePrefs = context.getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
    // U10 (R1): the key is read from the encrypted store now
    // (LicenceKeyStore) — the plain "licence_key" value is gone
    // after the one-time migration, so a plain read here would
    // wrongly report "none saved". Only the masked form is ever
    // shown (first 4 + last 4 chars, never the full key).
    val rawKey = runCatching { LicenceKeyStore.get(context) }.getOrDefault("")
    val activated = licencePrefs.getBoolean("licence_activated", false)
    val maskedKey = when {
        rawKey.isBlank() -> "none saved"
        rawKey.length <= 8 -> "****"
        else -> rawKey.take(4) + "…" + rawKey.takeLast(4)
    }
    sb.appendLine(
        "Licence: activated=$activated · key=$maskedKey " +
            "(full key NEVER included)"
    )
    sb.appendLine("Provider: ${prefs.provider.displayName} · Model: ${prefs.modelName} · Key saved: ${prefs.apiKey.isNotBlank()}")
    // 1.4.3 gates: STT path + transcript script + last lifecycle
    // markers (decide crash vs agent-HOME vs system kill), then
    // the PREVIOUS SESSION's persisted file lines — the in-memory
    // list above dies with the process, but diagnostics.jsonl
    // survives it, so a post-death report still holds the trail.
    val sttPathNow = com.jarvis.autonomous.data.JarvisStateRepository.sttPath.value
    val sttReasonNow = com.jarvis.autonomous.data.JarvisStateRepository.sttPathReason.value
    val scriptNow = com.jarvis.autonomous.data.JarvisStateRepository.lastTranscriptScript.value
    // 1.36.3-PRO: mic suspension state on the same line — the
    // next user report shows version + path + mic state together.
    val micSuspendedNow = com.jarvis.autonomous.data.JarvisStateRepository.micSuspended.value
    val micSuspendedReasonNow = com.jarvis.autonomous.data.JarvisStateRepository.micSuspendedReason.value
    sb.appendLine("STT: path=$sttPathNow · reason=$sttReasonNow · last transcript script=$scriptNow · mic=${if (micSuspendedNow) "suspended ($micSuspendedReasonNow)" else "listening"}")
    val lastLife = diagnostics.lastOrNull { it.code.startsWith("LIFE_") }
    val lastSpk = diagnostics.lastOrNull { it.code.startsWith("SPK_") }
    val lastNav = diagnostics.lastOrNull { it.code.startsWith("NAV_") }
    sb.appendLine(
        "Last lifecycle: ${lastLife?.let { "${it.code} @ ${it.time} (${it.message})" } ?: "none"} · " +
            "Last speak: ${lastSpk?.let { "${it.code} @ ${it.time} (${it.message})" } ?: "none"} · " +
            "Last nav: ${lastNav?.let { "${it.code} @ ${it.time} (${it.message})" } ?: "none"}"
    )
    sb.appendLine("--- last diagnostics (max 50) ---")
    diagnostics.takeLast(50).forEach { entry ->
        sb.appendLine("[${entry.time}] ${entry.area}/${entry.code}: ${entry.message}")
    }
    sb.appendLine("--- previous session (persisted file, survives process death, last 30) ---")
    com.jarvis.autonomous.data.JarvisDiagnosticsFile.readLast(30).forEach { line ->
        sb.appendLine(line)
    }
    sb.appendLine("--- last crash ---")
    sb.appendLine(lastCrash ?: "none")
    sb.appendLine("=== end report (no keys, no contacts, no messages) ===")
    return sb.toString()
}
