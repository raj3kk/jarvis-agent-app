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
import com.jarvis.autonomous.data.CreatorMcp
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
    var mini by remember {
        mutableStateOf(
            CreatorMcp.MiniViewState(CreatorMcp.Owner.JARVIS, true, "Jarvis kaam kar raha hai")
        )
    }
    var timeline by remember { mutableStateOf<List<CreatorMcp.TimelineEvent>>(emptyList()) }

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
                                    mini = mini.copy(
                                        owner = CreatorMcp.Owner.USER,
                                        label = "Tumne takeover kiya"
                                    )
                                    status = "Takeover ho gaya — ab tum chala rahe ho."
                                    noteTimeline("User ne takeover kiya")
                                }
                                else -> status = "Ye tumhara hi kaam hai, roka nahi jayega."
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
                    mini = CreatorMcp.MiniViewState(
                        CreatorMcp.Owner.JARVIS, true, "Jarvis kaam kar raha hai"
                    )
                    noteTimeline("Jarvis ne kaam shuru kiya")
                }) { Text("Jarvis chalaye") }
                OutlinedButton(onClick = {
                    mini = mini.copy(live = false, label = "Kaam ruka")
                    status = "Kaam rok diya."
                    noteTimeline("Kaam roka gaya")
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
