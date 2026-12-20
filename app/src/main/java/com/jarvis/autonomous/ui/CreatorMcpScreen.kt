package com.jarvis.autonomous.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.CaptionAttach2030
import com.jarvis.autonomous.data.CreatorMcp
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.88.0-PRO (vc153) — Creator & MCP (section 25).
 * Creator caption pipeline (approval-gated upload),
 * suggested routines (capped, dismiss respect), MCP server
 * (opt-in, local-only, token auth, approval gate), audio
 * briefing, floating live mini-view patterns (ownership
 * colour, long-press takeover/stop, handoff, timeline).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CreatorMcpScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var topic by remember { mutableStateOf("") }
    var script by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<CreatorMcp.CreatorDraft?>(null) }
    var srt by remember { mutableStateOf("") }
    var uploadApproved by remember { mutableStateOf(false) }
    var patterns by remember { mutableStateOf<List<CreatorMcp.PatternAggregate>>(emptyList()) }
    var proposals by remember { mutableStateOf<List<CreatorMcp.RoutineProposal>>(emptyList()) }
    var patternInput by remember { mutableStateOf("") }
    var settings by remember { mutableStateOf(CreatorMcp.McpSettings()) }
    var shownToken by remember { mutableStateOf("") }
    var server by remember { mutableStateOf<CreatorMcp.McpLocalServer?>(null) }
    var briefLines by remember { mutableStateOf("") }
    var briefScript by remember { mutableStateOf("") }
    // 2.3.2 A-P0-2: mini-view asal haalat dikhaye — repository
    // ke live flow se, label-only nakli "kaam kar raha hai" nahi.
    val agentState by com.jarvis.autonomous.data.JarvisStateRepository
        .agentState.collectAsState()
    val currentGoal by com.jarvis.autonomous.data.JarvisStateRepository
        .currentGoal.collectAsState()
    val stepInfo by com.jarvis.autonomous.data.JarvisStateRepository
        .currentStepInfo.collectAsState()
    val kaamChalRaha = agentState !=
        com.jarvis.autonomous.data.AgentRunState.IDLE
    val mini = CreatorMcp.MiniViewState(
        owner = CreatorMcp.Owner.JARVIS,
        live = kaamChalRaha,
        label = if (kaamChalRaha) {
            currentGoal.ifBlank { stepInfo }.take(90)
        } else "Koi kaam nahi chal raha"
    )
    var timeline by remember { mutableStateOf<List<CreatorMcp.TimelineEvent>>(emptyList()) }
    // 2.0.3: caption asal video par attach (SAF picker, koi
    // storage permission nahi).
    var captionVideoUri by remember { mutableStateOf<Uri?>(null) }
    var captionVideoName by remember { mutableStateOf("") }
    var captionBusy by remember { mutableStateOf(false) }
    var captionOutput by remember { mutableStateOf<java.io.File?>(null) }
    val captionVideoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        captionVideoUri = uri
        captionOutput = null
        captionVideoName = if (uri == null) "" else {
            var name = "video.mp4"
            runCatching {
                context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                    null, null, null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                    }
                }
            }
            name
        }
        status = if (uri == null) "Video chuna nahi gaya."
            else "Video chuni: $captionVideoName — caption lines likhkar lagao."
    }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val s = CreatorMcp.loadSettings(context)
            val p = CreatorMcp.loadPatterns(context)
            val dismissed = CreatorMcp.loadDismissed(context)
            val props = CreatorMcp.suggestRoutines(
                p, dismissed, 0, System.currentTimeMillis()
            )
            val tl = CreatorMcp.loadTimeline(context)
            withContext(Dispatchers.Main) {
                settings = s
                patterns = p
                proposals = props
                timeline = tl
                status = "Creator & MCP taiyaar hai."
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }
    DisposableEffect(Unit) {
        onDispose { server?.stop() }
    }

    fun noteTimeline(what: String) {
        val event = CreatorMcp.timelineEvent(
            System.currentTimeMillis(), mini.owner, what
        )
        scope.launch(Dispatchers.IO) {
            CreatorMcp.addTimeline(context, event)
            val tl = CreatorMcp.loadTimeline(context)
            withContext(Dispatchers.Main) { timeline = tl }
        }
    }

    @Composable
    fun SectionCard(title: String, content: @Composable () -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink
                )
                content()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text(
            "Creator & MCP",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = JarvisTheme.Ink
        )
        Text(status, fontSize = 13.sp, color = JarvisTheme.Muted)

        SectionCard("Live mini-view (kis ka kaam, rang se pata)") {
            val colour = Color(
                android.graphics.Color.parseColor(mini.colour)
            )
            Column(
                modifier = Modifier.fillMaxWidth()
                    .background(colour.copy(alpha = 0.15f))
                    .combinedClickable(
                        onClick = { status = "Mini-view: ${mini.label}" },
                        onLongClick = {
                            when (CreatorMcp.longPressAction(mini)) {
                                CreatorMcp.LongPressAction.TAKEOVER -> {
                                    // Asal takeover: chalta kaam
                                    // service ko STOP bhej kar roko.
                                    runCatching {
                                        val stopIntent = Intent(
                                            context,
                                            com.jarvis.autonomous.service
                                                .JarvisForegroundService::class.java
                                        ).apply {
                                            action = com.jarvis.autonomous
                                                .service.JarvisForegroundService
                                                .ACTION_STOP_TASK
                                        }
                                        context.startService(stopIntent)
                                    }
                                    status = "Takeover — chalta kaam rok diya, ab tum chala rahe ho."
                                    noteTimeline("User ne takeover kiya (asal STOP)")
                                }
                                else -> status = "Koi kaam nahi chal raha, rokne ko kuch nahi."
                            }
                        }
                    )
                    .padding(12.dp)
            ) {
                Text(
                    "● ${mini.label}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = colour
                )
                Text(
                    "Long-press = takeover. Password/code hamesha " +
                        "main screen par aayega, yahan kabhi nahi.",
                    fontSize = 13.sp,
                    color = JarvisTheme.Muted
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    // Asal chalaye: topic wala kaam engine ko jaye.
                    if (topic.isBlank()) {
                        status = "Pehle neeche video ka topic likho, phir Jarvis chalaye dabao."
                    } else {
                        onSendTextCommand(
                            "Creator video ka kaam karo: topic '$topic' — " +
                                "script, caption aur upload ki taiyaari karo, " +
                                "upload se pehle mujhse poochho.")
                        status = "Kaam Jarvis ko bhej diya — haalat upar asal dikhegi."
                        noteTimeline("Jarvis ko creator kaam diya")
                    }
                }) { Text("Jarvis chalaye") }
                OutlinedButton(onClick = {
                    if (!kaamChalRaha) {
                        status = "Koi kaam nahi chal raha — rokne ko kuch nahi."
                    } else {
                        runCatching {
                            val stopIntent = Intent(
                                context,
                                com.jarvis.autonomous.service
                                    .JarvisForegroundService::class.java
                            ).apply {
                                action = com.jarvis.autonomous.service
                                    .JarvisForegroundService.ACTION_STOP_TASK
                            }
                            context.startService(stopIntent)
                        }
                        status = "STOP bhej diya — kaam rukega, haalat upar badlegi."
                        noteTimeline("Kaam roka gaya (asal STOP)")
                    }
                }) { Text("Stop") }
            }
            if (timeline.isNotEmpty()) {
                Text("Timeline (replay):", fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                CreatorMcp.replay(timeline).takeLast(8).forEach {
                    Text("• ${it.owner.name}: ${it.what}", fontSize = 13.sp, color = JarvisTheme.Muted)
                }
            }
        }

        SectionCard("Creator caption pipeline") {
            OutlinedTextField(
                value = topic,
                onValueChange = { topic = it },
                label = { Text("Video ka topic") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = script,
                onValueChange = { script = it },
                label = { Text("Caption lines (har line ek caption)") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                draft = CreatorMcp.generateDraft(topic)
                val cues = CreatorMcp.captionCues(script, 30_000)
                srt = CreatorMcp.toSrt(cues)
                uploadApproved = false
                status = if (draft == null) {
                    "Topic likho pehle."
                } else {
                    "Draft taiyaar hai — hook, title, caption neeche hai."
                }
            }) { Text("Hook + title + caption banao") }
            draft?.let { d ->
                Text("Hook: ${d.hook}", color = JarvisTheme.Ink)
                Text("Title: ${d.title}", color = JarvisTheme.Ink)
                Text("Caption: ${d.caption}", color = JarvisTheme.Ink)
                Text(d.hashtags.joinToString(" "), color = JarvisTheme.Muted)
                if (srt.isNotEmpty()) {
                    Text("SRT caption taiyaar hai.", color = JarvisTheme.Muted)
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = uploadApproved,
                        onCheckedChange = { uploadApproved = it }
                    )
                    Text(
                        "Upload ke liye meri manzoori hai",
                        color = JarvisTheme.Ink,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                Button(onClick = {
                    when (CreatorMcp.uploadDecision(d, uploadApproved)) {
                        CreatorMcp.UploadDecision.READY -> {
                            onSendTextCommand(
                                "Creator video upload karo approval ke saath. " +
                                    "Title: ${d.title}. Caption: ${d.caption} " +
                                    d.hashtags.joinToString(" ")
                            )
                            status = "Approval ke saath upload ka kaam bhej diya."
                            noteTimeline("Creator upload approval ke saath bheja")
                        }
                        else -> status = "Upload ruka hai — pehle manzoori tick karo."
                    }
                }) { Text("Upload karo (approval lazmi)") }
                OutlinedButton(onClick = {
                    onSendTextCommand(
                        "Is creator draft ko Hinglish me aur behtar karo, " +
                            "hook tez rakho: ${d.hook} | ${d.title} | ${d.caption}"
                    )
                }) { Text("Jarvis se polish karao") }
            }
        }

        SectionCard("Caption video par lagao (asal attach)") {
            Text(
                "Video chuno, upar caption lines likho (har line ek " +
                    "caption), phir lagao — caption subtitle track " +
                    "video ke saath jud jayega, nayi video taiyaar " +
                    "milegi. Upload phir bhi approval se hi hoga.",
                color = JarvisTheme.Muted, fontSize = 13.sp
            )
            OutlinedButton(onClick = {
                captionVideoLauncher.launch("video/*")
            }) {
                Text(if (captionVideoName.isBlank()) "Video chuno"
                    else "Video: $captionVideoName")
            }
            Button(
                enabled = !captionBusy,
                onClick = {
                    val uri = captionVideoUri
                    if (uri == null) {
                        status = "Pehle video chuno bhai."
                    } else if (script.isBlank()) {
                        status = "Caption lines likho pehle — har line ek caption."
                    } else {
                        captionBusy = true
                        status = "Caption video par laga raha hoon…"
                        scope.launch(Dispatchers.IO) {
                            val result = CaptionAttach2030.attach(
                                context, uri, captionVideoName, script)
                            withContext(Dispatchers.Main) {
                                captionBusy = false
                                captionOutput = result.outputFile
                                status = result.lineHinglish
                            }
                            noteTimeline(
                                if (result.ok) "Caption video par laga"
                                else "Caption attach atka")
                        }
                    }
                }
            ) { Text("Caption video par lagao") }
            captionOutput?.let { file ->
                OutlinedButton(onClick = {
                    runCatching {
                        val shareUri = FileProvider.getUriForFile(
                            context,
                            context.packageName + ".fileprovider", file)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "video/mp4"
                            putExtra(Intent.EXTRA_STREAM, shareUri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(
                            Intent.createChooser(intent, "Caption wali video bhejo"))
                    }.onFailure {
                        status = "Share nahi khula — video Movies/JarvisCaption me hai."
                    }
                }) { Text("Caption wali video share karo") }
            }
        }

        SectionCard("Suggested routines (hafte me zyada se zyada 3)") {
            OutlinedTextField(
                value = patternInput,
                onValueChange = { patternInput = it },
                label = { Text("Roz wala kaam note karo") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(onClick = {
                val key = patternInput.trim()
                if (key.isNotEmpty()) {
                    scope.launch(Dispatchers.IO) {
                        CreatorMcp.notePattern(
                            context, key, System.currentTimeMillis()
                        )
                        withContext(Dispatchers.Main) { refresh() }
                    }
                    patternInput = ""
                }
            }) { Text("Pattern note karo") }
            if (patterns.isNotEmpty()) {
                Text(
                    "Note kiye pattern: " + patterns.joinToString {
                        "${it.actionKey} (${it.count})"
                    },
                    fontSize = 13.sp,
                    color = JarvisTheme.Muted
                )
            }
            if (proposals.isEmpty()) {
                Text(
                    "Abhi koi sujhav nahi — ek kaam 3 baar hoga to sujhav aayega.",
                    color = JarvisTheme.Muted
                )
            }
            proposals.forEach { proposal ->
                Text(
                    "${proposal.actionKey}: ${proposal.reason}",
                    color = JarvisTheme.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        onSendTextCommand(
                            "Routine banao: ${proposal.actionKey}, " +
                                proposal.suggestedSchedule
                        )
                        status = "Routine ka kaam bhej diya."
                    }) { Text("Approve — routine banao") }
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            CreatorMcp.dismissProposal(
                                context, proposal.actionKey,
                                System.currentTimeMillis()
                            )
                            withContext(Dispatchers.Main) { refresh() }
                        }
                        status = "Theek hai, 30 din tak ye sujhav nahi aayega."
                    }) { Text("Dismiss") }
                }
            }
        }

        SectionCard("MCP server (dusra AI Jarvis chala sake)") {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "MCP chalu karo (default band, sirf phone ke andar)",
                    color = JarvisTheme.Ink,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = { on ->
                        val next = settings.copy(enabled = on, localOnly = true)
                        settings = next
                        scope.launch(Dispatchers.IO) {
                            CreatorMcp.saveSettings(context, next)
                        }
                        if (!on) {
                            server?.stop()
                            server = null
                            status = "MCP band kar diya."
                        } else {
                            status = "MCP manzoor hai — token banao, phir server chalao."
                        }
                    }
                )
            }
            Text(
                "Sirf 127.0.0.1 (phone ke andar), token lazmi, " +
                    "write kaam par phone approval lazmi. " +
                    "Paisa/PIN/OTP/captcha MCP se kabhi nahi.",
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
            OutlinedButton(onClick = {
                val token = CreatorMcp.newToken()
                scope.launch(Dispatchers.IO) {
                    CreatorMcp.saveTokenHash(context, token)
                }
                shownToken = token
                status = "Token ban gaya — sirf abhi dikh raha hai, sambhal ke rakho."
            }) { Text("Naya token banao") }
            if (shownToken.isNotEmpty()) {
                Text("Token: $shownToken", fontSize = 12.sp, color = JarvisTheme.Ink)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        val hash = CreatorMcp.loadTokenHash(context)
                        val started = if (hash == null) {
                            false
                        } else {
                            val srv = CreatorMcp.McpLocalServer(
                                settings,
                                CreatorMcp.AgentPermission(
                                    agentId = "local-agent",
                                    canRead = true,
                                    canWrite = true
                                ),
                                hash
                            )
                            val ok = srv.start()
                            if (ok) {
                                withContext(Dispatchers.Main) { server = srv }
                            }
                            ok
                        }
                        withContext(Dispatchers.Main) {
                            status = if (started) {
                                "MCP server phone ke andar chal raha hai."
                            } else {
                                "Server nahi chala — MCP chalu aur token dono chahiye."
                            }
                        }
                    }
                }) { Text("Server chalao") }
                OutlinedButton(onClick = {
                    server?.stop()
                    server = null
                    status = "MCP server band."
                }) { Text("Server band karo") }
            }
        }

        SectionCard("Audio briefing (sun sakte ho)") {
            OutlinedTextField(
                value = briefLines,
                onValueChange = { briefLines = it },
                label = { Text("Brief ki baatein (har line ek baat)") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                briefScript = CreatorMcp.audioBriefingScript(
                    "Aaj ki brief", briefLines.lines()
                )
                status = "Audio brief taiyaar hai."
            }) { Text("Brief script banao") }
            if (briefScript.isNotEmpty()) {
                Text(briefScript, color = JarvisTheme.Ink)
                OutlinedButton(onClick = {
                    onSendTextCommand(
                        "Ye audio briefing Swara awaaz me sunao: $briefScript"
                    )
                }) { Text("Sunao") }
            }
        }
    }
}
