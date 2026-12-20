package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.AutomationNeev
import com.jarvis.autonomous.data.AutomationScheduler
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.ContextTriggerEngine
import com.jarvis.autonomous.data.MuseSurfaces
import com.jarvis.autonomous.skills.social.SocialPostPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.52.0 (Automation + Flow→post — LIVE_3D_PLAN P1-5 / P3-3):
 * the Automation tab (tab 14). One view for the whole
 * "set once, runs daily, fully" entity — the hub-cron
 * CronManagerCard and the local scheduler's "mere kaam" view
 * stay where they are (this tab does not replace them; it is
 * the Automation entity's own view, which fires THROUGH the
 * local scheduler).
 *
 * Sections: pending posts awaiting approval (SL-13 — a
 * prepared video is NEVER published from here without a tap),
 * per-platform 'Allow all time' grants (user Q6 — the only
 * lift of SL-13, revocable here), the automation list (next /
 * last run, enable, run now, delete), and the create form
 * (a daily command, or a Flow video → post chain).
 *
 * Self-contained like CronManagerCard: it reads
 * AutomationStore directly and fires runs / approvals through
 * [onSendTextCommand] (the FGS ACTION_TEXT_COMMAND path — the
 * same path an alarm firing takes), so the screen never talks
 * to the engine directly. Create / enable / delete go through
 * [AutomationScheduler] on Dispatchers.IO.
 *
 * Honest lines on the screen: Flow needs the user's Google
 * login + Google AI plan (credits spend hote hain) and is not
 * phone-proven yet; exact alarms need the Settings grant or
 * runs can be late; a run that hits the browser 12-min cap
 * ends honestly instead of silently.
 */
@Composable
fun AutomationScreen(
    onSendTextCommand: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var automations by remember { mutableStateOf<List<AutomationStore.Automation>>(emptyList()) }
    var pendingPosts by remember { mutableStateOf<List<AutomationStore.PendingPost>>(emptyList()) }
    var grants by remember { mutableStateOf<Set<String>>(emptySet()) }
    var statusText by remember { mutableStateOf("Automations load ho rahi hain…") }
    var alarmGuidance by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    // 1.83.0 (vc148): describe-to-automate + pending approvals.
    var describeText by remember { mutableStateOf("") }
    var described by remember { mutableStateOf<AutomationNeev.Described?>(null) }
    var pendingApprovals by remember {
        mutableStateOf<List<AutomationNeev.PendingApproval>>(emptyList())
    }
    var historyOpenId by remember { mutableStateOf<String?>(null) }

    // Create form.
    var kindFlowPost by remember { mutableStateOf(false) }
    var nameText by remember { mutableStateOf("") }
    var scheduleText by remember { mutableStateOf("08:00 daily") }
    var commandText by remember { mutableStateOf("") }
    var videoPromptText by remember { mutableStateOf("") }
    var durationText by remember { mutableStateOf("8") }
    var captionText by remember { mutableStateOf("") }
    var platformInstagram by remember { mutableStateOf(true) }
    var platformYoutube by remember { mutableStateOf(true) }
    var platformFacebook by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val list = AutomationStore.list(context)
            val pending = AutomationStore.listPendingPosts(context)
            val currentGrants = AutomationStore.getPostGrants(context)
            val guidance = AutomationScheduler.exactAlarmGuidance(context)
            val approvals = AutomationNeev.listPendingApprovals(context)
            withContext(Dispatchers.Main) {
                automations = list
                pendingApprovals = approvals
                pendingPosts = pending
                grants = currentGrants
                alarmGuidance = guidance
                statusText = if (list.isEmpty()) {
                    "Koi automation nahi hai — neeche se pehli banao."
                } else {
                    "${list.size} automation(s) — chalu: ${list.count { it.enabled }}, " +
                        "band: ${list.count { !it.enabled }}. " +
                        if (pending.isNotEmpty()) "${pending.size} post approval ka intezaar kar rahi hai." else ""
                }
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Automation", fontWeight = FontWeight.Bold, fontSize = 16.sp, fontFamily = JarvisTheme.DisplayFont)
        Text(
            text = "Ek baar set karo — Jarvis roz, background me, khud chalata hai. " +
                "Flow video → post wali automation pehle video banati hai, phir post ke liye " +
                "tumhari approval maangti hai (post bina approval ke kabhi nahi hoti).",
            fontSize = 12.sp
        )
        Text(
            text = "Flow ke liye Google login + Google AI plan chahiye (credits kharch hote hain) — " +
                "abhi tak phone par prove nahi hua. Pehle Browser tab me flow.google.com kholo aur login karo.",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        if (alarmGuidance.isNotBlank()) {
            Text(alarmGuidance, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(statusText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

        // ---- 1.83.0: ASK-mode pending approvals ----
        if (pendingApprovals.isNotEmpty()) {
            Text("Approval ka intezaar — automation runs", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            for (pending in pendingApprovals) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(pending.automationName, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Kaam: ${pending.command}", fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    onSendTextCommand(AutomationNeev.APPROVE_RUN_MARKER + pending.id)
                                    statusText = "Approve ho gaya — kaam chal raha hai, result chat me aayega."
                                }
                            ) { Text("Approve — Chalao") }
                            Button(
                                enabled = !busy,
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        AutomationNeev.removePendingApproval(context, pending.id)
                                        refresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                            ) { Text("Mat chalao") }
                        }
                    }
                }
            }
        }

        // ---- 1.83.0: describe-to-automate (Hinglish -> preview -> approve) ----
        Text("Apne shabdon me automation banao", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Jaise: 'roz subah 7 baje mausam batao' ya 'charger lagte hi battery batao' " +
                "ya 'wifi connect hote hi aaj ka brief batao'. Pehle preview dikhega — " +
                "Approve dabane par hi automation banegi. Paisa/OTP/PIN/captcha kabhi auto nahi hoga.",
            fontSize = 12.sp
        )
        OutlinedTextField(
            value = describeText,
            onValueChange = { describeText = it },
            label = { Text("Automation apne shabdon me likho") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && describeText.isNotBlank(),
            onClick = { described = AutomationNeev.describe(describeText) }
        ) { Text("Preview dekho") }
        described?.let { draft ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Preview — ye automation banegi:", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    draft.previewLines().forEach { Text(it, fontSize = 12.sp) }
                    val errors = AutomationNeev.validateSchema(
                        draft.name, draft.command, draft.mode,
                        AutomationNeev.DEFAULT_COOLDOWN_MIN, AutomationNeev.DEFAULT_DAILY_CAP,
                        draft.contextSpec, draft.scheduleRaw
                    )
                    errors.forEach {
                        Text(it, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !busy && errors.isEmpty(),
                            onClick = {
                                busy = true
                                scope.launch(Dispatchers.IO) {
                                    val result = AutomationScheduler.create(
                                        context,
                                        AutomationStore.Draft(
                                            name = draft.name,
                                            kind = AutomationStore.AutomationKind.COMMAND,
                                            scheduleRaw = draft.contextSpec?.humanLabel()
                                                ?: draft.scheduleRaw,
                                            command = draft.command,
                                            triggerKind = if (draft.contextSpec != null) "context" else "time",
                                            contextSpec = draft.contextSpec?.encode() ?: "",
                                            mode = draft.mode.id
                                        )
                                    )
                                    withContext(Dispatchers.Main) {
                                        busy = false
                                        when (result) {
                                            is AutomationScheduler.ScheduleResult.Ok -> {
                                                statusText = "Automation ban gayi — ${result.automation.name}."
                                                described = null
                                                describeText = ""
                                            }
                                            is AutomationScheduler.ScheduleResult.Err ->
                                                statusText = result.message
                                        }
                                    }
                                    refresh()
                                }
                            }
                        ) { Text("Approve — Banao") }
                        Button(
                            enabled = !busy,
                            onClick = { described = null },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Cancel") }
                    }
                }
            }
        }

        // ---- 1.83.0: India template gallery (personalised order) ----
        Text("Taiyaar templates (India)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        val templates = MuseSurfaces.personalisedTemplates(
            MuseSurfaces.loadPersonalisation(context)
        )
        for (template in templates) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(template.title, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(template.detail, fontSize = 12.sp)
                    Button(
                        enabled = !busy,
                        onClick = {
                            describeText = template.describeText
                            described = AutomationNeev.describe(template.describeText)
                            statusText = "Template ka preview upar hai — Approve dabao to banegi."
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) { Text("Preview dekho") }
                }
            }
        }

        // ---- Pending posts (SL-13 approval queue) ----
        if (pendingPosts.isNotEmpty()) {
            Text("Approval ka intezaar — taiyaar posts", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            for (post in pendingPosts) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            post.platforms.joinToString(", ") { SocialPostPolicy.displayName(it) } +
                                " — " + post.videoPath.substringAfterLast("/"),
                            fontSize = 12.sp, fontWeight = FontWeight.Bold
                        )
                        if (post.caption.isNotBlank()) {
                            Text("Caption: ${post.caption}", fontSize = 12.sp)
                        }
                        Text(
                            "Taiyaar: ${AutomationStore.formatTime(post.createdAtMs)}",
                            fontSize = 12.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    onSendTextCommand(
                                        AutomationStore.AUTOMATION_APPROVE_POST_MARKER + post.id
                                    )
                                    statusText = "Post kar raha hoon — result chat me aayega."
                                }
                            ) { Text("Approve — Post karo") }
                            Button(
                                enabled = !busy,
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        AutomationStore.removePendingPost(context, post.id)
                                        refresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                            ) { Text("Discard") }
                        }
                    }
                }
            }
        }

        // ---- 'Allow all time' grants (user Q6) ----
        Text("Posting approval — 'Allow all time'", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            text = "ON hai to is platform par automation bina poochhe post kar dega. " +
                "OFF hai to har post se pehle approval maangega (upar taiyaar post aayegi). " +
                "Kabhi bhi yahan se band kar sakte ho.",
            fontSize = 12.sp
        )
        for (platform in SocialPostPolicy.PLATFORMS) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(SocialPostPolicy.displayName(platform), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Switch(
                    checked = platform in grants,
                    onCheckedChange = { checked ->
                        scope.launch(Dispatchers.IO) {
                            val updated = if (checked) grants + platform else grants - platform
                            AutomationStore.setPostGrants(context, updated)
                            refresh()
                        }
                    }
                )
            }
        }

        // ---- Automation list ----
        Text("Meri automations", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        for (automation in automations) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(automation.name, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (automation.kind == AutomationStore.AutomationKind.FLOW_POST) {
                            "Flow video (${automation.videoDurationSec}s) → " +
                                automation.platforms.joinToString(", ") { SocialPostPolicy.displayName(it) }
                        } else {
                            automation.command
                        },
                        fontSize = 12.sp
                    )
                    Text("Schedule: ${automation.scheduleRaw}", fontSize = 12.sp)
                    Text(
                        "Mode: ${AutomationNeev.Mode.byId(automation.mode).label}" +
                            if (automation.triggerKind == "context") {
                                " • Trigger: " + (AutomationNeev.ContextSpec
                                    .decode(automation.contextSpec)?.humanLabel() ?: "context")
                            } else {
                                ""
                            } +
                            " • Roz limit: ${automation.dailyCap}, gap: ${automation.cooldownMin} min",
                        fontSize = 12.sp
                    )
                    if (automation.failureStreak >= AutomationStore.MAX_FAILURE_STREAK) {
                        Text(
                            "Fail hone par auto-pause hai — wajah theek karke Chalu karo.",
                            fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                    val nowMs = System.currentTimeMillis()
                    val next = AutomationStore.nextRunMs(automation, nowMs)
                    Text(
                        if (next != null) "Agla run: ${AutomationStore.formatTime(next)}"
                        else "Agla run: —",
                        fontSize = 12.sp
                    )
                    val lastRun = automation.runs.lastOrNull()
                    Text(
                        if (lastRun != null) {
                            "Pichla run: ${AutomationStore.formatTime(lastRun.startedAtMs)} (${lastRun.outcome})"
                        } else {
                            "Pichla run: abhi tak nahi chala"
                        },
                        fontSize = 12.sp
                    )
                    // F4: run-history sach line (RUNNING/BLOCKED/
                    // CANCELLED resume shabdon ke saath).
                    Text(
                        "History: ${AutomationStore.historyLine(automation)}",
                        fontSize = 12.sp
                    )
                    if (automation.lastError != null) {
                        Text("Aakhri dikkat: ${automation.lastError}", fontSize = 12.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch(Dispatchers.IO) {
                                    AutomationScheduler.setEnabled(context, automation.id, !automation.enabled)
                                    withContext(Dispatchers.Main) { busy = false }
                                    refresh()
                                }
                            }
                        ) { Text(if (automation.enabled) "Band karo" else "Chalu karo") }
                        Button(
                            enabled = !busy && automation.enabled,
                            onClick = {
                                onSendTextCommand(
                                    AutomationStore.AUTOMATION_RUN_MARKER + automation.id
                                )
                                statusText = "${automation.name} abhi chala raha hoon."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                        ) { Text("Abhi chalao") }
                        if (confirmDeleteId == automation.id) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    confirmDeleteId = null
                                    busy = true
                                    scope.launch(Dispatchers.IO) {
                                        AutomationScheduler.delete(context, automation.id)
                                        withContext(Dispatchers.Main) { busy = false }
                                        refresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Error)
                            ) { Text("Pakka hatao") }
                        } else {
                            Button(
                                enabled = !busy,
                                onClick = { confirmDeleteId = automation.id },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                            ) { Text("Hatao") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !busy,
                            onClick = {
                                historyOpenId =
                                    if (historyOpenId == automation.id) null else automation.id
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Run history (${automation.runs.size})") }
                        Button(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch(Dispatchers.IO) {
                                    AutomationNeev.takeSnapshot(context, automation, "mode badalne se pehle")
                                    val nextMode = when (AutomationNeev.Mode.byId(automation.mode)) {
                                        AutomationNeev.Mode.AUTO -> AutomationNeev.Mode.NOTIFY
                                        AutomationNeev.Mode.NOTIFY -> AutomationNeev.Mode.ASK
                                        AutomationNeev.Mode.ASK -> AutomationNeev.Mode.AUTO
                                    }
                                    AutomationStore.update(
                                        context, automation.copy(mode = nextMode.id)
                                    )
                                    withContext(Dispatchers.Main) {
                                        busy = false
                                        statusText = "${automation.name} ka mode: ${nextMode.label}"
                                    }
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Mode badlo") }
                        Button(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch(Dispatchers.IO) {
                                    val restored = AutomationNeev
                                        .latestSnapshotAutomation(context, automation.id)
                                    val message = if (restored == null) {
                                        "Rollback ke liye purana snapshot nahi hai."
                                    } else {
                                        automation.schedulerJobId?.let {
                                            com.jarvis.autonomous.data.LocalScheduler
                                                .cancelScheduled(context, it)
                                        }
                                        if (automation.triggerKind == "context") {
                                            ContextTriggerEngine.disarm(context, automation)
                                        }
                                        val toStore = restored.copy(schedulerJobId = null)
                                        AutomationStore.update(context, toStore)
                                        if (toStore.enabled) {
                                            AutomationScheduler.scheduleFiring(context, toStore)
                                        }
                                        "Rollback ho gaya — ${automation.name} purani haalat me hai."
                                    }
                                    withContext(Dispatchers.Main) {
                                        busy = false
                                        statusText = message
                                    }
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Rollback") }
                    }
                    if (historyOpenId == automation.id) {
                        if (automation.runs.isEmpty()) {
                            Text("Abhi tak koi run nahi hua.", fontSize = 12.sp)
                        }
                        automation.runs.reversed().forEach { run ->
                            Text(
                                "${AutomationStore.formatTime(run.startedAtMs)} — ${run.outcome} — ${run.detail}",
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // ---- Create form ----
        Text("Nayi automation", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { kindFlowPost = false },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (!kindFlowPost) JarvisTheme.Success else JarvisTheme.Muted
                )
            ) { Text("Roz ka kaam") }
            Button(
                onClick = { kindFlowPost = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (kindFlowPost) JarvisTheme.Success else JarvisTheme.Muted
                )
            ) { Text("Flow video → post") }
        }
        OutlinedTextField(
            value = nameText,
            onValueChange = { nameText = it },
            label = { Text("Naam (jaise: Subah video)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = scheduleText,
            onValueChange = { scheduleText = it },
            label = { Text("Schedule (jaise: 08:00 daily, 08:00 weekdays, 08:00 once)") },
            modifier = Modifier.fillMaxWidth()
        )
        if (!kindFlowPost) {
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Kaam — apne shabdon me (jaise: weather batao aur headlines padho)") },
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            OutlinedTextField(
                value = videoPromptText,
                onValueChange = { videoPromptText = it },
                label = { Text("Video ka prompt (jaise: ek royal golden Jarvis emblem, cinematic)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = durationText,
                onValueChange = { durationText = it.filter { c -> c.isDigit() }.take(1) },
                label = { Text("Clip seconds (4, 6 ya 8)") },
                modifier = Modifier.fillMaxWidth()
            )
            Text("Platforms:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = platformInstagram, onCheckedChange = { platformInstagram = it })
                Text("Instagram", fontSize = 12.sp)
                Checkbox(checked = platformYoutube, onCheckedChange = { platformYoutube = it })
                Text("YouTube", fontSize = 12.sp)
                Checkbox(checked = platformFacebook, onCheckedChange = { platformFacebook = it })
                Text("Facebook", fontSize = 12.sp)
            }
            OutlinedTextField(
                value = captionText,
                onValueChange = { captionText = it },
                label = { Text("Caption (khaali bhi chalega)") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch(Dispatchers.IO) {
                    val platforms = buildList {
                        if (platformInstagram) add("instagram")
                        if (platformYoutube) add("youtube")
                        if (platformFacebook) add("facebook")
                    }
                    val draft = AutomationStore.Draft(
                        name = nameText,
                        kind = if (kindFlowPost) AutomationStore.AutomationKind.FLOW_POST
                        else AutomationStore.AutomationKind.COMMAND,
                        scheduleRaw = scheduleText,
                        command = commandText,
                        videoPrompt = videoPromptText,
                        videoDurationSec = durationText.toIntOrNull() ?: 8,
                        platforms = platforms,
                        caption = captionText
                    )
                    val result = AutomationScheduler.create(context, draft)
                    withContext(Dispatchers.Main) {
                        busy = false
                        when (result) {
                            is AutomationScheduler.ScheduleResult.Ok -> {
                                statusText = "Automation ban gayi — ${result.automation.name}."
                                nameText = ""
                                commandText = ""
                                videoPromptText = ""
                                captionText = ""
                            }
                            is AutomationScheduler.ScheduleResult.Err -> {
                                statusText = result.message
                            }
                        }
                    }
                    refresh()
                }
            }
        ) { Text("Automation banao") }
        Text(
            text = "Note: ek lambi chain (Flow video + 3 posts) browser ke 12-minute cap se zyada le sakti hai — " +
                "aisa ho to run aadhura rukega aur Automation tab me aakhri dikkat dikhegi, chhup ke nahi.",
            fontSize = 12.sp
        )
    }
}
