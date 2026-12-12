package com.jarvis.autonomous.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.jarvis.autonomous.data.GmailDriveActivity
import com.jarvis.autonomous.data.GoogleClient
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.MuseSurfaces
import com.jarvis.autonomous.data.TaskJournalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.90.0-PRO (vc155) — section 27: Gmail, Drive & Activity.
 * Gmail search + Drive list/search user ke apne OAuth session
 * se (juda na ho to imaandaar band), unified Activity ek jagah
 * (tasks/automations/watches/goals/tracking asli stores se),
 * background/WS imaandaar haalat, billing ready-state (VPA
 * unset imaandaar, activation gated — payment button nahi).
 */
@Composable
fun GmailDriveActivityScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val wsStatus by HubWsClient.statusFlow.collectAsState()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var googleState by remember {
        mutableStateOf(GmailDriveActivity.GoogleState.UNKNOWN)
    }
    var googleEmail by remember { mutableStateOf<String?>(null) }
    var gmailQuery by remember { mutableStateOf("") }
    var mails by remember { mutableStateOf<List<GoogleClient.GmailMessage>>(emptyList()) }
    var openMailId by remember { mutableStateOf<String?>(null) }
    var driveQuery by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<GoogleClient.DriveFileSummary>>(emptyList()) }
    var filePreview by remember { mutableStateOf("") }
    var activity by remember {
        mutableStateOf<List<GmailDriveActivity.ActivityItem>>(emptyList())
    }
    var filter by remember { mutableStateOf<GmailDriveActivity.ActivityKind?>(null) }
    var billing by remember { mutableStateOf<GmailDriveActivity.BillingReady?>(null) }
    var billingLoaded by remember { mutableStateOf(false) }

    fun loadActivity() {
        scope.launch(Dispatchers.IO) {
            val items = mutableListOf<GmailDriveActivity.ActivityItem>()
            runCatching {
                TaskJournalStore.load().forEach { e ->
                    items += GmailDriveActivity.ActivityItem(
                        GmailDriveActivity.ActivityKind.TASK, e.id, e.goal,
                        e.kind.name, e.status.name, e.updatedAtMs,
                        e.status.name != "DONE" && e.status.name != "FAILED"
                    )
                }
            }
            runCatching {
                AutomationStore.list(context).forEach { a ->
                    items += GmailDriveActivity.ActivityItem(
                        GmailDriveActivity.ActivityKind.AUTOMATION, a.id, a.name,
                        a.scheduleRaw,
                        if (a.enabled) "Chalu" else "Band",
                        a.lastRunMs ?: a.createdAtMs, a.enabled
                    )
                }
            }
            runCatching {
                MuseSurfaces.listWatches(context).forEach { w ->
                    items += GmailDriveActivity.ActivityItem(
                        GmailDriveActivity.ActivityKind.WATCH, w.id, w.title,
                        "Har ${w.checkEveryHours} ghante jaanch",
                        if (w.enabled) "Chalu" else "Band",
                        w.lastChangedMs ?: w.lastCheckedMs ?: 0L, w.enabled
                    )
                }
                MuseSurfaces.listGoals(context).forEach { g ->
                    items += GmailDriveActivity.ActivityItem(
                        GmailDriveActivity.ActivityKind.GOAL, g.id, g.title,
                        g.why, g.status,
                        g.lastCheckInMs ?: g.createdAtMs, g.status == "active"
                    )
                }
                MuseSurfaces.listTracking(context).forEach { t ->
                    items += GmailDriveActivity.ActivityItem(
                        GmailDriveActivity.ActivityKind.TRACKING, t.id, t.title,
                        t.kind, t.statusText.ifBlank { if (t.isOpen) "Khula" else "Band" },
                        t.expectedMs ?: t.createdAtMs, t.isOpen
                    )
                }
            }
            val merged = GmailDriveActivity.mergeActivity(items)
            withContext(Dispatchers.Main) { activity = merged }
        }
    }

    fun checkGoogle() {
        scope.launch {
            when (val r = GoogleClient.getStatus(context)) {
                is GoogleClient.StatusResult.Ok -> {
                    googleState = GmailDriveActivity.googleState(
                        true, r.connected, r.configured)
                    googleEmail = r.email
                    status = GmailDriveActivity.googleStateLine(googleState, r.email)
                }
                is GoogleClient.StatusResult.Err -> {
                    googleState = GmailDriveActivity.GoogleState.UNKNOWN
                    status = r.message
                }
            }
        }
    }

    fun loadBilling() {
        scope.launch {
            when (val r = GoogleClient.billingReadyState(context)) {
                is GoogleClient.BillingReadyResult.Ok -> {
                    billing = r.ready; billingLoaded = true
                }
                is GoogleClient.BillingReadyResult.Err -> {
                    billing = null; billingLoaded = true
                    status = r.message
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        checkGoogle(); loadActivity(); loadBilling()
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
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink)
                content()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text("Gmail, Drive & Activity", fontSize = 22.sp,
            fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
        Text(status, fontSize = 13.sp, color = JarvisTheme.Muted)

        SectionCard("Google connection") {
            Text(GmailDriveActivity.googleStateLine(googleState, googleEmail),
                fontSize = 13.sp, color = JarvisTheme.Ink)
            OutlinedButton(onClick = { checkGoogle() }) {
                Text("Dobara jaancho")
            }
        }

        SectionCard("Gmail search") {
            OutlinedTextField(
                value = gmailQuery, onValueChange = { gmailQuery = it },
                label = { Text("Khoj (jaise: invoice, from:bank)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Button(onClick = {
                val gate = GmailDriveActivity.searchGate(googleState)
                if (gate != null) { status = gate; return@Button }
                status = "Gmail khoj raha hun…"
                scope.launch {
                    when (val r = GoogleClient.gmailRead(
                        context,
                        GmailDriveActivity.cleanQuery(gmailQuery).ifBlank { null },
                        GmailDriveActivity.GMAIL_MAX_RESULTS)) {
                        is GoogleClient.ReadResult.Ok -> {
                            mails = r.messages
                            status = if (r.messages.isEmpty())
                                "Koi mail nahi mila — khoj badal kar dekho."
                            else "${r.messages.size} mail mile."
                        }
                        is GoogleClient.ReadResult.Err -> status = r.message
                    }
                }
            }) { Text("Gmail khojo") }
            mails.forEach { m ->
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .clickable {
                            openMailId = if (openMailId == m.id) null else m.id
                        }
                        .padding(vertical = 4.dp)
                ) {
                    Text(m.subject.ifBlank { "(bina subject)" },
                        fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        color = JarvisTheme.Ink)
                    Text("${m.from} • ${m.date}", fontSize = 12.sp,
                        color = JarvisTheme.Muted)
                    Text(if (openMailId == m.id) m.body.take(2000) else m.snippet,
                        fontSize = 13.sp, color = JarvisTheme.Ink)
                }
            }
        }

        SectionCard("Drive list / search") {
            OutlinedTextField(
                value = driveQuery, onValueChange = { driveQuery = it },
                label = { Text("File naam se khoj (khaali = haal ki files)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Button(onClick = {
                val gate = GmailDriveActivity.searchGate(googleState)
                if (gate != null) { status = gate; return@Button }
                status = "Drive dekh raha hun…"
                scope.launch {
                    when (val r = GoogleClient.driveList(
                        context, driveQuery, 20)) {
                        is GoogleClient.DriveListResult.Ok -> {
                            files = r.files
                            status = if (r.files.isEmpty())
                                "Koi file nahi mili."
                            else "${r.files.size} files mili."
                        }
                        is GoogleClient.DriveListResult.Err -> status = r.message
                    }
                }
            }) { Text("Drive dekho") }
            files.forEach { f ->
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .clickable {
                            status = "File padh raha hun…"
                            scope.launch {
                                when (val r = GoogleClient.driveRead(context, f.id)) {
                                    is GoogleClient.DriveResult.Ok -> {
                                        filePreview = (r.file.text
                                            ?: r.file.contentNote
                                            ?: "Is file ka text nahi padha ja saka.")
                                            .take(2000)
                                        status = r.file.name
                                    }
                                    is GoogleClient.DriveResult.Err ->
                                        status = r.message
                                }
                            }
                        }
                        .padding(vertical = 4.dp)
                ) {
                    Text(f.name, fontSize = 14.sp,
                        fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                    Text("${f.mimeType} • ${f.modifiedTime}",
                        fontSize = 12.sp, color = JarvisTheme.Muted)
                }
            }
            if (filePreview.isNotBlank()) {
                Text(filePreview, fontSize = 13.sp, color = JarvisTheme.Ink)
            }
        }

        SectionCard("Unified Activity — sab ek jagah") {
            Text(GmailDriveActivity.activitySummaryLine(activity),
                fontSize = 13.sp, color = JarvisTheme.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { filter = null }) { Text("Sab") }
                GmailDriveActivity.ActivityKind.entries.take(3).forEach { k ->
                    OutlinedButton(onClick = { filter = k }) { Text(k.label) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GmailDriveActivity.ActivityKind.entries.drop(3).forEach { k ->
                    OutlinedButton(onClick = { filter = k }) { Text(k.label) }
                }
                OutlinedButton(onClick = { loadActivity() }) { Text("Refresh") }
            }
            val shown = GmailDriveActivity.filterActivity(activity, filter)
            if (shown.isEmpty()) {
                Text("Is hisse me abhi kuch nahi hai.",
                    fontSize = 13.sp, color = JarvisTheme.Muted)
            }
            shown.take(50).forEach { item ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("${item.kind.label}: ${item.title}",
                        fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        color = JarvisTheme.Ink)
                    Text(
                        listOf(item.status, item.detail)
                            .filter { it.isNotBlank() }.joinToString(" • "),
                        fontSize = 12.sp, color = JarvisTheme.Muted
                    )
                }
            }
        }

        SectionCard("Background / hub connection — asal haalat") {
            val prefs = remember { JarvisPreferences(context) }
            val facts = GmailDriveActivity.BackgroundFacts(
                wsState = wsStatus.state.name +
                    if (wsStatus.detail.isNotBlank()) " (${wsStatus.detail})" else "",
                wsAttempt = wsStatus.reconnectAttempt,
                fgsRunning = HubWsClient.instance != null,
                backstopMinutes = 15,
                autoStartOnBoot = prefs.autoStartOnBoot,
                fcmRegistered = prefs.fcmToken.isNotBlank(),
                paired = prefs.pairingPaired
            )
            GmailDriveActivity.backgroundLines(facts).forEach { line ->
                Text(line, fontSize = 13.sp, color = JarvisTheme.Ink)
            }
            OutlinedButton(onClick = {
                HubWsClient.instance?.resetTerminalStop()
                status = "Hub se dobara judne ki koshish ho rahi hai."
            }) { Text("Hub se dobara judo") }
        }

        SectionCard("Admin / Billing — ready-state") {
            if (!billingLoaded) {
                Text("Hub se haalat aa rahi hai…", fontSize = 13.sp,
                    color = JarvisTheme.Muted)
            } else {
                GmailDriveActivity.billingLines(billing).forEach { line ->
                    Text(line, fontSize = 13.sp, color = JarvisTheme.Ink)
                }
            }
            OutlinedButton(onClick = { loadBilling() }) {
                Text("Dobara jaancho")
            }
            // Payment button jaan-bujh kar nahi hai: activation
            // gated hai, gate khulne par hi aayega.
        }
    }
}
