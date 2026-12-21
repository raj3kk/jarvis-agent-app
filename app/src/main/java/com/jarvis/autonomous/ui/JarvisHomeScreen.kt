package com.jarvis.autonomous.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.DocConfirmClient
import com.jarvis.autonomous.data.DocConfirmState
import com.jarvis.autonomous.data.DocConfirmStatus
import com.jarvis.autonomous.data.DocumentMemoryStore
import com.jarvis.autonomous.data.FileDocumentStorage
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.agent.TrainedSach239
import com.jarvis.autonomous.data.SemanticMemoryCoordinator
import com.jarvis.autonomous.service.JarvisWhiteboardService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.68.0 amendment (user clarification 2026-12-11 ~13:08 IST) —
 * Jarvis Home (drawer section 17): every PERMANENT non-chat block
 * that used to sit above the chat in Command lives here now.
 * Command (section 0) is ONLY chat: the 3D character, the
 * transcript/header/chips/side panel/export/quick prompts and the
 * bottom bar — plus transient urgent cards ONLY while they are
 * active (Talker approval, captcha, doc-confirm, bounce/breaker,
 * mic-fatal/reconnecting, overlay grant), because moving those
 * would hide an approval the user must answer.
 *
 * Moved here verbatim (behaviour/state preserved, same repository
 * flows and stores — nothing is duplicated):
 * - the J.A.R.V.I.S. header + accessibility status badge,
 * - the normal "Mic off" control (loop running, no mic fault),
 * - TrustStrip, the Live Telemetry card (status/goal/STOP),
 * - the plan card (IDLE only, as before),
 * - the Automation (phone) info card,
 * - the Whiteboard entry button,
 * - Documents (test) extract + "Phone par yaad rakho" on-device
 *   saved docs (save/list/pin/delete — delete semantics unchanged,
 *   including the semantic-vector cleanup on delete).
 *
 * The doc-confirm card itself is [DocConfirmTransientCard], shared
 * with Command: an extract started here shows its confirm here;
 * if the user is on Command when a confirm is pending, the same
 * card shows there (transient, active-only) so it is never hidden.
 */
@Composable
fun JarvisHomeScreen(
    onStopTask: () -> Unit,
    onNavigatePermissions: () -> Unit,
    onStopMic: () -> Unit = {},
    // 1.75.0 (VOICE_FIX C3): persona tap wiring moved with
    // the 3D box from Command.
    onStartVoice: () -> Unit = {},
    voiceDisabled: Boolean = false,
    // vc142: setup checklist resume (skip/adhoora setup).
    onResumeOnboarding: () -> Unit = {},
    // 2.4.6: Home se key-card Command caller (TAB_HOME asal).
    onOpenKeyCard245: () -> Unit = {}
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val whiteboardContext = context
    val uiScope = rememberCoroutineScope()
    val agentState by JarvisStateRepository.agentState.collectAsState()
    val currentGoal by JarvisStateRepository.currentGoal.collectAsState()
    val stepInfo by JarvisStateRepository.currentStepInfo.collectAsState()
    val planState by JarvisStateRepository.planState.collectAsState()
    val isAccConnected by JarvisStateRepository.isAccessibilityConnected.collectAsState()
    val micFatal by JarvisStateRepository.micFatal.collectAsState()
    val micLoopEnabled by JarvisStateRepository.micLoopEnabled.collectAsState()
    val micResumePending by JarvisStateRepository.micResumePending.collectAsState()
    val micReconnecting by JarvisStateRepository.micReconnecting.collectAsState()
    val docConfirm by JarvisStateRepository.docConfirm.collectAsState()
    val playbackState by JarvisStateRepository.playbackState.collectAsState()
    val aiModeHealth by JarvisStateRepository.aiModeHealth.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        val homePrefs = remember { JarvisPreferences(context) }
        // 2.4.2 P0: Gemini key khana sabse upar — key
        // dalte hi Gemini Live bolegi (GeminiKeyCard242).
        GeminiKeyCard242(homePrefs)
        TextButton(onClick = onOpenKeyCard245) {
            Text("Gemini key card Command par kholo — wapas Home aa jaoge")
        }
        // vc142: adhoora setup resume + manual update check.
        if (homePrefs.onboardingState == "skipped" ||
            homePrefs.onboardingState == "in_progress"
        ) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Setup adhoora hai",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Licence, key aur permissions ki checklist jahan chhodi thi wahi se aage badhegi.",
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = onResumeOnboarding,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisTheme.Primary
                        )
                    ) { Text("Setup poora karo", color = JarvisTheme.OnDark) }
                }
            }
        }
        AppUpdateCard(prefs = homePrefs, autoCheck = false)
        Spacer(modifier = Modifier.height(12.dp))
        // Top Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "J.A.R.V.I.S.",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = JarvisTheme.DisplayFont,
                    color = JarvisTheme.Primary
                )
                Text(
                    text = "Autonomous Mobile Agent",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }

            // Accessibility status badge
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isAccConnected) JarvisTheme.SuccessTint else JarvisTheme.ErrorTint,
                modifier = Modifier.clickable { onNavigatePermissions() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isAccConnected) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (isAccConnected) JarvisTheme.Success else JarvisTheme.Error,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isAccConnected) "Screen Control ON" else "Enable Accessibility",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisTheme.Ink
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 1.75.0 (VOICE_FIX C3): persona/3D box + bounce/
        // breaker root-cause cards live on Jarvis Home now;
        // Command is only chat. Tap wiring preserved.
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            Jarvis3DCharacter(
                state = agentState,
                playbackState = playbackState,
                onClick = {
                    if (agentState == AgentRunState.IDLE) {
                        if (voiceDisabled) onNavigatePermissions() else onStartVoice()
                    } else {
                        onStopTask()
                    }
                }
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        // 1.76.0: AI Mode session health — text only, the
        // hidden backend browser is never shown anywhere.
        Text(
            text = aiModeHealth,
            fontSize = 12.sp,
            color = JarvisTheme.Muted
        )
        Spacer(modifier = Modifier.height(6.dp))
        RootCauseCards()

        // 2.0.2: held mic intent is VISIBLE — listening never
        // auto-started; one tap resumes the explicit loop setting.
        if (micResumePending && !micLoopEnabled) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        "Mic loop pehle ON tha — sunna khud shuru nahi kiya.",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Mic dabao to loop phir chalega. Bina dabaye Jarvis nahi sun raha.",
                        fontSize = 12.sp
                    )
                    Button(
                        onClick = onStartVoice,
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) { Text("Mic ON karo", color = JarvisTheme.OnDark) }
                }
            }
        }
        if (micLoopEnabled && micFatal == null && micReconnecting == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onStopMic,
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 12.dp,
                        vertical = 4.dp
                    ),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Mic off", fontSize = 11.sp)
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // 1.54.0 (P4-2) — trust strip: verified badge + version +
        // on-device privacy line + secure-connection indicator.
        TrustStrip()

        Spacer(modifier = Modifier.height(8.dp))

        // Live Telemetry Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface),
            shape = RoundedCornerShape(14.dp)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        // 1.43.0 (D-1): one calm state while working —
                        // THINKING / EXECUTING_STEP show WORKING, never
                        // the churning step names.
                        text = "STATUS: ${if (agentState == AgentRunState.THINKING || agentState == AgentRunState.EXECUTING_STEP) "WORKING" else agentState.name}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = JarvisTheme.Primary
                    )
                    if (agentState != AgentRunState.IDLE) {
                        Button(
                            onClick = onStopTask,
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.StopRed),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 12.dp,
                                vertical = 4.dp
                            ),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("STOP", fontSize = 11.sp)
                        }
                    }
                }
                if (currentGoal.isNotBlank()) {
                    Text(
                        text = "Goal: $currentGoal",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = JarvisTheme.Primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // 1.43.0 (D-1/D-2): during work the card shows only
                // STATUS + goal — no stepInfo churn. When the result
                // lands, stepInfo carries the one-line trail.
                if (agentState != AgentRunState.THINKING && agentState != AgentRunState.EXECUTING_STEP) {
                    Text(
                        text = stepInfo,
                        fontSize = 13.sp,
                        color = JarvisTheme.Ink
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 1.4.21 Agent Mode: plan card, directly under the
        // telemetry card — title + numbered steps with states and
        // one-line evidence. Reads the repository plan flow; null
        // = no plan, no card.
        // 1.43.0 (D-2): the plan card renders only when the engine
        // is IDLE — the trail is shown AFTER the result, never as
        // a live feed during the work.
        if (planState != null && agentState == AgentRunState.IDLE) {
            PlanCard(plan = planState!!)
            Spacer(modifier = Modifier.height(8.dp))
        }

        // 1.26.0 (power features): Automation — what Jarvis can now
        // do on the phone itself, from a plan or live mode. Shell
        // first, Accessibility as fallback; destructive app actions
        // (uninstall/clear/disable) always ask first. This card is
        // informational — the steps run from a command, not from
        // buttons here.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Automation (phone)", fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Primary)
                Text(
                    text = "Jarvis ab phone ko khud chala sakta hai — tap, type, screenshot, app kholo/band karo, " +
                        "brightness/wifi/data/bluetooth badlo. Bolo: \"WhatsApp kholo\", \"brightness 50 karo\", " +
                        "\"screenshot lo\". Destructive kaam (uninstall, clear, disable) hamesha pooch kar hota hai. " +
                        "Shizuku server chahiye; nahi ho to Accessibility fallback chalta hai.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Whiteboard entry point (1.4.0): overlay permission is
        // NEVER bypassed — without it the system permission screen
        // opens; with it the floating board service starts.
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.canDrawOverlays(whiteboardContext)
                ) {
                    JarvisWhiteboardService.show(whiteboardContext)
                } else {
                    whiteboardContext.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${whiteboardContext.packageName}")
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
        ) {
            Text("Whiteboard kholo (floating board)", color = JarvisTheme.OnDark)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3c: Documents test section (3b /docs/extract + /confirm).
        // The doc job itself comes from the 3b pipeline (ingest
        // needs the Render worker live, U-2); this section is the
        // minimal in-app trigger — job id + field names -> extract
        // -> ConfirmCard -> confirm. No docs flow existed in-app
        // before 3c; this is the whole trigger, kept deliberately
        // small.
        var docJobIdInput by remember { mutableStateOf("") }
        var docFieldsInput by remember { mutableStateOf("name, dob, document_number") }
        var docLoading by remember { mutableStateOf(false) }
        // I1 (1.7.1): on-device document memory — the store instance
        // is shared by the ConfirmCard branch (auto-save on confirm)
        // and the save form below. Same files the engine reads; the
        // store keeps no in-memory cache, so both see the same data.
        val docStore = remember {
            DocumentMemoryStore(FileDocumentStorage(whiteboardContext))
        }
        var docSaveTitle by remember { mutableStateOf("") }
        var docSaveText by remember { mutableStateOf("") }
        var docSaveNote by remember { mutableStateOf("") }
        var docListVersion by remember { mutableStateOf(0) }
        val savedDocs = remember(docListVersion) {
            runCatching { docStore.listDocuments() }.getOrDefault(emptyList())
        }
        if (docConfirm != null) {
            DocConfirmTransientCard(onConfirmed = { docListVersion++ })
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.SuccessTint)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Documents (test)",
                        fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Success
                    )
                    Text(
                        "Doc job id + field names daalo — extract dikhega, phir ek click confirm.",
                        fontSize = 12.sp, color = JarvisTheme.Ink
                    )
                    OutlinedTextField(
                        value = docJobIdInput,
                        onValueChange = { docJobIdInput = it },
                        label = { Text("Doc job id") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = docFieldsInput,
                        onValueChange = { docFieldsInput = it },
                        label = { Text("Fields (comma se alag)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            val jobId = docJobIdInput.toLongOrNull() ?: return@Button
                            val names = docFieldsInput.split(",")
                                .map { it.trim() }.filter { it.isNotBlank() }
                            uiScope.launch {
                                docLoading = true
                                val result = DocConfirmClient.loadExtract(whiteboardContext, jobId, names)
                                docLoading = false
                                when (result) {
                                    is DocConfirmClient.ExtractResult.Ok -> {
                                        JarvisStateRepository.setDocConfirm(
                                            DocConfirmState(
                                                docJobId = result.docJobId, fields = result.fields,
                                                missing = result.missing, confidence = result.confidence,
                                                status = DocConfirmStatus.PENDING
                                            )
                                        )
                                    }
                                    is DocConfirmClient.ExtractResult.Err -> {
                                        JarvisStateRepository.setDocConfirm(
                                            DocConfirmState(
                                                docJobId = jobId, fields = emptyMap(), missing = names,
                                                confidence = 0.0, status = DocConfirmStatus.ERROR,
                                                message = result.message
                                            )
                                        )
                                    }
                                }
                            }
                        },
                        enabled = docJobIdInput.toLongOrNull() != null && !docLoading,
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text(
                            if (docLoading) "Extract ho raha hai…" else "Extract dikhao",
                            color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold
                        )
                    }
                    // I1 (1.7.1): on-device document memory — paste
                    // text once, Jarvis phone par yaad rakhta hai.
                    // Server par kuch nahi bheja jata; offline bhi
                    // recall hota hai; app uninstall par delete.
                    Text(
                        "Phone par yaad rakho (on-device)",
                        fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.Success
                    )
                    Text(
                        "Document ka text yahan paste karo — sirf is phone par save hoga, server par nahi jayega. Baad me uske baare me puchho to Jarvis isi se yaad karke batayega (offline bhi).",
                        fontSize = 12.sp, color = JarvisTheme.Ink
                    )
                    OutlinedTextField(
                        value = docSaveTitle,
                        onValueChange = { docSaveTitle = it },
                        label = { Text("Title (jaise: Aadhaar card, Bijli bill)") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = docSaveText,
                        onValueChange = { docSaveText = it },
                        label = { Text("Document ka text paste karo") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                    Button(
                        onClick = {
                            val title = docSaveTitle
                            val text = docSaveText
                            // 2.3.9 checker RE-GATE M4-bacha:
                            // Home paste seedha saveDocument tha,
                            // funnel wali hard rok yahan nahi thi.
                            // Ab password/OTP/key/Aadhaar jaisa
                            // doc save KABHI nahi — dobara
                            // dabane par bhi nahi, sach line ke
                            // saath (funnel jaisa hi).
                            val wajah = TrainedSach239
                                .personalDetailWajah("$title\n$text")
                            if (wajah != null) {
                                docSaveNote =
                                    TrainedSach239.rokLine(wajah)
                            } else uiScope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    docStore.saveDocument(title, text, "pasted")
                                }
                                if (result.ok) {
                                    docSaveTitle = ""
                                    docSaveText = ""
                                    docSaveNote = "Yaad rakh liya: '${result.title}' (${result.chunkCount} hisse). App band karke bhi rahega."
                                    docListVersion++
                                } else {
                                    docSaveNote = "Save nahi hua — khaali text save nahi hota."
                                }
                            }
                        },
                        enabled = docSaveText.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text("Yaad rakho", color = JarvisTheme.OnDark, fontWeight = FontWeight.Bold)
                    }
                    if (docSaveNote.isNotBlank()) {
                        Text(docSaveNote, fontSize = 12.sp, color = JarvisTheme.Success)
                    }
                    if (savedDocs.isNotEmpty()) {
                        Text(
                            "Yaad rakhe documents (${savedDocs.size}/${DocumentMemoryStore.MAX_DOCUMENTS})",
                            fontWeight = FontWeight.Bold, fontSize = 13.sp, color = JarvisTheme.Success
                        )
                        for (saved in savedDocs) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        saved.title + if (saved.pinned) " · Pinned" else "",
                                        fontSize = 12.sp, fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "${SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(saved.createdAtMs))} · ${saved.charCount} chars · ${saved.source}",
                                        fontSize = 11.sp, color = JarvisTheme.Muted
                                    )
                                }
                                // M4: pin — a pinned doc is never evicted.
                                Text(
                                    if (saved.pinned) "Pinned ✓" else "Pin",
                                    fontSize = 12.sp, color = JarvisTheme.Success,
                                    modifier = Modifier.clickable {
                                        val id = saved.id
                                        val pinned = saved.pinned
                                        uiScope.launch {
                                            withContext(Dispatchers.IO) {
                                                if (pinned) docStore.unpinDocument(id)
                                                else docStore.pinDocument(id)
                                            }
                                            docListVersion++
                                        }
                                    }
                                )
                                Text(
                                    "Delete",
                                    fontSize = 12.sp, color = JarvisTheme.Primary,
                                    modifier = Modifier.clickable {
                                        val id = saved.id
                                        uiScope.launch {
                                            withContext(Dispatchers.IO) {
                                                docStore.deleteDocument(id)
                                            }
                                            // 1.40.0 (M1): the deleted
                                            // doc's vectors go too.
                                            SemanticMemoryCoordinator.getInstance(
                                                appContext
                                            ).deleteForRefAsync(id)
                                            docListVersion++
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The doc-confirm card (3b /docs/confirm), shared by Jarvis Home
 * (where the extract is started) and Command (transient,
 * active-only, so a pending confirm is never hidden behind a tab
 * switch). Renders nothing when no confirm is pending. Confirm
 * behaviour is unchanged: server confirm, chat line, and the
 * confirmed fields are also saved on-device (source "doc-confirm")
 * so a later turn can recall them offline. [onConfirmed] lets the
 * Home saved-docs list refresh in place; from Command the list
 * re-reads on entry, so no callback is needed there.
 */
@Composable
fun DocConfirmTransientCard(onConfirmed: () -> Unit = {}) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val docConfirm by JarvisStateRepository.docConfirm.collectAsState()
    val docStore = remember {
        DocumentMemoryStore(FileDocumentStorage(context))
    }
    if (docConfirm != null) {
        val doc = docConfirm!!
        ConfirmCard(
            state = doc,
            onConfirm = { fields ->
                // 2.3.9 checker RE-GATE M4-bacha: doc-confirm
                // fields seedha saveDocument jate the. Ab
                // password/OTP/key/Aadhaar jaisa field ho to
                // hard rok — confirm/save dono nahi, sach line
                // chat + card par (funnel jaisa hi).
                val inputText = fields.entries
                    .joinToString("\n") { "${it.key}: ${it.value}" }
                val wajah = TrainedSach239
                    .personalDetailWajah(inputText)
                if (wajah != null) {
                    val rok = TrainedSach239.rokLine(wajah)
                    JarvisStateRepository.setDocConfirm(
                        doc.copy(
                            status = DocConfirmStatus.ERROR,
                            message = rok
                        )
                    )
                    JarvisStateRepository.addChatMessage(
                        "Jarvis", rok)
                } else uiScope.launch {
                    val result = DocConfirmClient.confirmDoc(
                        context, doc.docJobId, fields,
                        (doc.missing + doc.fields.keys.toList()).distinct()
                    )
                    when (result) {
                        is DocConfirmClient.ConfirmResult.Ok -> {
                            JarvisStateRepository.setDocConfirm(
                                doc.copy(
                                    status = DocConfirmStatus.CONFIRMED,
                                    fields = result.fields,
                                    message = "confirmed"
                                )
                            )
                            JarvisStateRepository.addChatMessage(
                                "Jarvis",
                                "Document confirm ho gaya — doc job #${doc.docJobId}."
                            )
                            val fieldsText = result.fields.entries
                                .joinToString("\n") { "${it.key}: ${it.value}" }
                            // Laute fields par bhi wahi hard rok
                            // save se pehle (M4-bacha).
                            val saveWajah = TrainedSach239
                                .personalDetailWajah(fieldsText)
                            if (saveWajah != null) {
                                JarvisStateRepository.addChatMessage(
                                    "Jarvis",
                                    TrainedSach239.rokLine(saveWajah))
                            } else {
                                withContext(Dispatchers.IO) {
                                    docStore.saveDocument(
                                        "Document #${doc.docJobId}",
                                        fieldsText,
                                        "doc-confirm"
                                    )
                                }
                                onConfirmed()
                            }
                        }
                        is DocConfirmClient.ConfirmResult.Missing -> {
                            JarvisStateRepository.setDocConfirm(
                                doc.copy(
                                    fields = result.fields, missing = result.missing,
                                    status = DocConfirmStatus.PENDING,
                                    message = "Kuch fields abhi bhi missing hain."
                                )
                            )
                        }
                        is DocConfirmClient.ConfirmResult.Err -> {
                            JarvisStateRepository.setDocConfirm(
                                doc.copy(status = DocConfirmStatus.ERROR, message = result.message)
                            )
                        }
                    }
                }
            },
            onDismiss = { JarvisStateRepository.setDocConfirm(null) }
        )
    }
}
