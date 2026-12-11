package com.jarvis.autonomous.ui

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.data.MuseSurfaces
import com.jarvis.autonomous.data.TriageTrust
import com.jarvis.autonomous.service.JarvisNotificationService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.84.0-PRO (vc149) — Triage & Trust (section 21).
 * Notification triage + draft confirm, variables, approval
 * modes (paisa/PIN/OTP/captcha hamesha Never), cost guard,
 * Feed (cited), Ideas (capped), proactivity controls,
 * Sentinel scopes + activity log, hooks, calendar trigger,
 * dry-run. Sab on-device.
 */
@Composable
fun TriageTrustScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var summary by remember { mutableStateOf("") }
    var drafts by remember { mutableStateOf<List<TriageTrust.Draft>>(emptyList()) }
    var variables by remember { mutableStateOf<List<TriageTrust.Variable>>(emptyList()) }
    var feedPosts by remember { mutableStateOf<List<TriageTrust.FeedPost>>(emptyList()) }
    var ideas by remember { mutableStateOf<List<TriageTrust.Idea>>(emptyList()) }
    var activity by remember { mutableStateOf<List<TriageTrust.ActivityEntry>>(emptyList()) }
    var hooks by remember { mutableStateOf<List<TriageTrust.Hook>>(emptyList()) }
    var automations by remember { mutableStateOf<List<AutomationStore.Automation>>(emptyList()) }
    var proactivity by remember { mutableStateOf(TriageTrust.ProactivitySettings()) }
    var costCapText by remember { mutableStateOf("") }
    var feedPrompt by remember { mutableStateOf("") }

    var varName by remember { mutableStateOf("") }
    var varValue by remember { mutableStateOf("") }
    var hookKeyword by remember { mutableStateOf("") }
    var feedTitle by remember { mutableStateOf("") }
    var feedSummary by remember { mutableStateOf("") }
    var feedSource by remember { mutableStateOf("") }
    var feedUrl by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val d = TriageTrust.listDrafts(context)
            val v = TriageTrust.listVariables(context)
            val f = TriageTrust.listFeedPosts(context)
            val goals = MuseSurfaces.listGoals(context).filter { it.status == "active" }
            val pers = MuseSurfaces.loadPersonalisation(context)
            val i = TriageTrust.generateIdeas(
                goals.map { it.title }, pers.interests,
                TriageTrust.dismissedIdeaIds(context)
            )
            val a = TriageTrust.listActivity(context).take(15)
            val h = TriageTrust.listHooks(context)
            val autos = AutomationStore.list(context)
            val pro = TriageTrust.loadProactivity(context)
            val cap = TriageTrust.costCap(context)
            val prompt = TriageTrust.feedPrompt(context)
            withContext(Dispatchers.Main) {
                drafts = d; variables = v; feedPosts = f; ideas = i
                activity = a; hooks = h; automations = autos
                proactivity = pro; costCapText = cap.toString(); feedPrompt = prompt
                status = "Triage & Trust taiyaar hai."
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Triage & Trust", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text(status, fontSize = 13.sp)

        // A4 triage + drafts
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aaj kya important aaya", fontWeight = FontWeight.Bold)
                Button(onClick = {
                    val now = System.currentTimeMillis()
                    val dayStart = com.jarvis.autonomous.data.AutomationNeev.dayStartMs(
                        now, com.jarvis.autonomous.data.AutomationScheduler.deviceTzOffsetMinutes()
                    )
                    val entries = JarvisStateRepository.recentNotifications.value.map {
                        TriageTrust.TriageEntry(it.packageName, it.title, it.text, it.timestamp)
                    }
                    summary = TriageTrust.composeTriageSummary(entries, dayStart)
                }) { Text("Triage summary dekho") }
                if (summary.isNotBlank()) Text(summary, fontSize = 13.sp)
                Text(
                    "Draft jawab bina tumhare confirm ke kabhi nahi jata. " +
                        "OTP main kabhi khud nahi bharta.",
                    fontSize = 12.sp
                )
                drafts.forEach { draft ->
                    Text(
                        "${TriageTrust.appLabel(draft.packageName)} • ${draft.sender}: ${draft.draftText}",
                        fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            scope.launch(Dispatchers.IO) {
                                val confirmed = TriageTrust.confirmDraft(context, draft.id)
                                val sent = confirmed != null &&
                                    TriageTrust.canSendDraft(confirmed) &&
                                    JarvisNotificationService.sendDirectReply(
                                        confirmed.sender, confirmed.draftText
                                    )
                                if (sent) {
                                    TriageTrust.removeDraft(context, draft.id)
                                    TriageTrust.logActivity(
                                        context,
                                        TriageTrust.ActivityEntry(
                                            System.currentTimeMillis(),
                                            "draft-reply:${draft.sender}", "SEND",
                                            "CONFIRMED", draft.draftText
                                        )
                                    )
                                }
                                withContext(Dispatchers.Main) {
                                    status = if (sent) "Draft bhej diya (tumhare confirm par)."
                                    else "Draft nahi gaya — notification ka reply option nahi mila, app khol ke bhejo."
                                }
                                refresh()
                            }
                        }) { Text("Confirm karke bhejo") }
                        Button(onClick = {
                            scope.launch(Dispatchers.IO) {
                                TriageTrust.removeDraft(context, draft.id); refresh()
                            }
                        }) { Text("Hatao") }
                    }
                }
            }
        }

        // B12 dry-run + B4 calendar
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dry-run (test mode) + Calendar trigger", fontWeight = FontWeight.Bold)
                Text(
                    "Dry-run me kuch bheja/delete/call nahi hota — sirf 'would do' dikhta hai.",
                    fontSize = 12.sp
                )
                automations.take(10).forEach { automation ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(automation.name, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Button(onClick = {
                            onSendTextCommand(TriageTrust.DRY_RUN_MARKER + automation.id)
                        }) { Text("Dry-run") }
                    }
                }
                Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        val result = LocalScheduler.createCron(
                            context, TriageTrust.CALENDAR_CHECK_MARKER,
                            "*/15 * * * *", "Calendar trigger check"
                        )
                        val hasPerm = TriageTrust.hasCalendarPermission(context)
                        withContext(Dispatchers.Main) {
                            status = when {
                                result !is LocalScheduler.ScheduleResult.Ok ->
                                    "Calendar check schedule nahi hua."
                                !hasPerm ->
                                    "Calendar check lag gaya, par Calendar permission nahi hai — " +
                                        "Settings se Jarvis ko Calendar permission do, tab meeting trigger chalega."
                                else -> "Calendar trigger chalu hai — har 15 minute me event check hoga."
                            }
                        }
                    }
                }) { Text("Calendar trigger chalu karo") }
            }
        }

        // B7 variables
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Variables", fontWeight = FontWeight.Bold)
                Text(
                    "Automation command me {{naam}} likho, value bhar jayegi. " +
                        "Constraint: command ke aakhir me [constraint: battery < 20 AND ghar == true]",
                    fontSize = 12.sp
                )
                variables.forEach { variable ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "{{${variable.name}}} = ${variable.value}",
                            fontSize = 13.sp, modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            scope.launch(Dispatchers.IO) {
                                TriageTrust.deleteVariable(context, variable.name); refresh()
                            }
                        }) { Text("Hatao") }
                    }
                }
                OutlinedTextField(varName, { varName = it }, label = { Text("Naam (jaise battery)") })
                OutlinedTextField(varValue, { varValue = it }, label = { Text("Value") })
                Button(onClick = {
                    val type = if (varValue.toDoubleOrNull() != null) {
                        TriageTrust.VarType.NUMBER
                    } else TriageTrust.VarType.TEXT
                    val error = TriageTrust.validateVariable(varName.trim(), type, varValue)
                    if (error != null) {
                        status = error
                    } else {
                        scope.launch(Dispatchers.IO) {
                            TriageTrust.saveVariable(
                                context,
                                TriageTrust.Variable(varName.trim(), type, varValue)
                            )
                            refresh()
                        }
                        varName = ""; varValue = ""
                    }
                }) { Text("Variable save karo") }
            }
        }

        // B15 approval modes + B19 cost guard
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Approval modes + Cost guard", fontWeight = FontWeight.Bold)
                Text(
                    "Paisa / PIN / OTP / captcha hamesha Never hai — ye badla nahi ja sakta.",
                    fontSize = 12.sp
                )
                TriageTrust.ActionCategory.entries.forEach { category ->
                    var mode by remember(category) {
                        mutableStateOf(TriageTrust.approvalModeFor(context, category))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(category.name, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Button(
                            enabled = category !in TriageTrust.NEVER_AUTO,
                            onClick = {
                                val modes = TriageTrust.ApprovalMode.entries
                                val next = modes[(modes.indexOf(mode) + 1) % modes.size]
                                mode = next
                                scope.launch(Dispatchers.IO) {
                                    TriageTrust.setApprovalMode(context, category, next)
                                }
                            }
                        ) { Text(mode.label) }
                    }
                }
                OutlinedTextField(
                    costCapText, { costCapText = it },
                    label = { Text("Roz ka token cap (per automation)") }
                )
                Button(onClick = {
                    val cap = costCapText.toIntOrNull()
                    if (cap == null || cap < 0) {
                        status = "Cap number me likho."
                    } else {
                        scope.launch(Dispatchers.IO) {
                            TriageTrust.setCostCap(context, cap); refresh()
                        }
                        status = "Cost cap $cap token set hai — cap poora ho to automation pause hoga."
                    }
                }) { Text("Cost cap save karo") }
            }
        }

        // C6 proactivity
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Proactivity controls", fontWeight = FontWeight.Bold)
                Text(
                    "Level: ${proactivity.level.label} • Quiet hours " +
                        "${proactivity.quietStartMin / 60}:00–${proactivity.quietEndMin / 60}:00 • " +
                        "Roz zyada se zyada ${proactivity.dailyCap} khabar. " +
                        "Har khabar ke saath wajah ('kyun bheja') aati hai.",
                    fontSize = 13.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TriageTrust.ProactivityLevel.entries.forEach { level ->
                        Button(onClick = {
                            val updated = proactivity.copy(level = level)
                            proactivity = updated
                            scope.launch(Dispatchers.IO) {
                                TriageTrust.saveProactivity(context, updated)
                            }
                        }) { Text(level.label) }
                    }
                }
            }
        }

        // C3 Feed + C5 Ideas
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Feed (cited) + Ideas", fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    feedPrompt, { feedPrompt = it },
                    label = { Text("Feed me kya chahiye (prompt)") }
                )
                Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        TriageTrust.setFeedPrompt(context, feedPrompt); refresh()
                    }
                    status = "Feed prompt save ho gaya. Bina citation ke post nahi banega."
                }) { Text("Feed prompt save karo") }
                feedPosts.forEach { post ->
                    Text(TriageTrust.feedPostLine(post), fontSize = 13.sp)
                }
                OutlinedTextField(feedTitle, { feedTitle = it }, label = { Text("Post title") })
                OutlinedTextField(feedSummary, { feedSummary = it }, label = { Text("Summary") })
                OutlinedTextField(feedSource, { feedSource = it }, label = { Text("Source naam") })
                OutlinedTextField(feedUrl, { feedUrl = it }, label = { Text("Source link (https://…)") })
                Button(onClick = {
                    scope.launch(Dispatchers.IO) {
                        val error = TriageTrust.addFeedPost(
                            context,
                            TriageTrust.FeedPost(
                                TriageTrust.newId("feed"), feedTitle, feedSummary,
                                feedSource, feedUrl, System.currentTimeMillis()
                            )
                        )
                        withContext(Dispatchers.Main) {
                            status = error ?: "Feed post jud gaya (citation ke saath)."
                        }
                        refresh()
                    }
                }) { Text("Cited post jodo") }
                Text("Ideas (hafte me zyada se zyada ${TriageTrust.IDEAS_WEEKLY_CAP})", fontWeight = FontWeight.Bold)
                if (ideas.isEmpty()) Text("Abhi koi idea nahi — goal ya interest set karo.", fontSize = 13.sp)
                ideas.forEach { idea ->
                    Text("• ${idea.title}\n  ${idea.why}", fontSize = 13.sp)
                    Button(onClick = {
                        scope.launch(Dispatchers.IO) {
                            TriageTrust.dismissIdea(context, idea.id); refresh()
                        }
                    }) { Text("Ye nahi chahiye") }
                }
            }
        }

        // C12 hooks + C10 activity log
        Card(colors = CardDefaults.cardColors()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Hooks + Activity log", fontWeight = FontWeight.Bold)
                Text(
                    "Hook: notification me keyword aaye to khabar. Debounce 1 minute, " +
                        "ghante me zyada se zyada 5 baar — spam nahi.",
                    fontSize = 12.sp
                )
                hooks.forEach { hook ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${hook.eventKind}: \"${hook.keyword}\"",
                            fontSize = 13.sp, modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            scope.launch(Dispatchers.IO) {
                                TriageTrust.saveHooks(
                                    context, hooks.filterNot { it.id == hook.id }
                                )
                                refresh()
                            }
                        }) { Text("Hatao") }
                    }
                }
                OutlinedTextField(hookKeyword, { hookKeyword = it }, label = { Text("Keyword (jaise delivered)") })
                Button(onClick = {
                    if (hookKeyword.isBlank()) {
                        status = "Keyword likho."
                    } else {
                        scope.launch(Dispatchers.IO) {
                            TriageTrust.saveHooks(
                                context,
                                hooks + TriageTrust.Hook(
                                    TriageTrust.newId("hook"), "notification", hookKeyword.trim()
                                )
                            )
                            refresh()
                        }
                        hookKeyword = ""
                    }
                }) { Text("Hook banao") }
                Text("Activity log (har outbound action)", fontWeight = FontWeight.Bold)
                if (activity.isEmpty()) Text("Abhi koi activity nahi.", fontSize = 13.sp)
                activity.forEach { entry ->
                    Text(TriageTrust.activityLine(entry), fontSize = 12.sp)
                }
                Text(
                    "Vault ka password model ko kabhi nahi dikhta — approval ke baad " +
                        "seedha field me bharta hai.",
                    fontSize = 12.sp
                )
            }
        }
    }
}
