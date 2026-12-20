package com.jarvis.autonomous.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.ShareSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 1.85.0-PRO (vc150) — Share & Surface (section 22).
 * Share-to-Jarvis pending card, webhook trigger (secret ek baar),
 * automation export/import preview, permission health, versions/
 * revert + kyun nahi chala, SKILL.md/MCP export, per-app
 * reliability matrix, Library shelves, native approval widget.
 * Approval card hamesha native — LLM HTML kabhi nahi.
 */
@Composable
fun ShareSurfaceScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var pending by remember { mutableStateOf<ShareSurface.SharedItem?>(null) }
    var webhook by remember { mutableStateOf<ShareSurface.WebhookConfig?>(null) }
    var shownSecret by remember { mutableStateOf("") }
    var automations by remember { mutableStateOf<List<AutomationStore.Automation>>(emptyList()) }
    var artifacts by remember { mutableStateOf<List<ShareSurface.LibraryArtifact>>(emptyList()) }
    var versions by remember { mutableStateOf<List<ShareSurface.AutomationVersion>>(emptyList()) }
    var importText by remember { mutableStateOf("") }
    var importPreview by remember { mutableStateOf<ShareSurface.ImportPreview?>(null) }
    var exportText by remember { mutableStateOf("") }
    var noteTitle by remember { mutableStateOf("") }
    var noteBody by remember { mutableStateOf("") }
    var skillExport by remember { mutableStateOf("") }
    var approvedHash by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val p = ShareSurface.pendingShare(context)
            val w = ShareSurface.loadWebhook(context)
            val a = AutomationStore.list(context)
            val lib = ShareSurface.listArtifacts(context)
            val v = ShareSurface.listVersions(context)
            withContext(Dispatchers.Main) {
                pending = p; webhook = w; automations = a; artifacts = lib; versions = v
                status = "Share & Surface taiyaar hai."
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    fun grantedPermissions(): Set<String> {
        val granted = HashSet<String>()
        fun has(perm: String) = ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        if (has(Manifest.permission.READ_CALENDAR)) granted.add("Calendar")
        if (has(Manifest.permission.RECORD_AUDIO)) granted.add("Microphone")
        if (has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)) granted.add("Location")
        if (has(Manifest.permission.READ_SMS)) granted.add("SMS padhna")
        granted.add("Internet (hub)")
        return granted
    }

    @Composable
    fun SectionCard(title: String, content: @Composable () -> Unit) {
        Card(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                content()
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp)
    ) {
        Text("Share & Surface", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
        Text(status, fontSize = 13.sp, color = JarvisTheme.Muted)

        // B5: share-to-Jarvis pending card
        SectionCard("Share kiya hua") {
            val item = pending
            if (item == null) {
                Text(
                    "Kisi app se text ya link Jarvis ko share karo — yahan card banega, khud kuch run nahi hoga.",
                    fontSize = 13.sp, color = JarvisTheme.Muted
                )
            } else {
                Text(item.title.ifBlank { item.body.take(80) }, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                if (item.url.isNotBlank()) Text(item.url, fontSize = 12.sp, color = JarvisTheme.Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((label, command) in ShareSurface.sharedItemActions(item)) {
                        OutlinedButton(onClick = {
                            scope.launch(Dispatchers.IO) { ShareSurface.clearPendingShare(context) }
                            pending = null
                            onSendTextCommand(command)
                        }) { Text(label, fontSize = 12.sp) }
                    }
                }
                OutlinedButton(onClick = {
                    scope.launch(Dispatchers.IO) { ShareSurface.clearPendingShare(context) }
                    pending = null
                }) { Text("Hata do", fontSize = 12.sp) }
            }
        }

        // B5: webhook trigger (auth-gated)
        SectionCard("Webhook trigger") {
            val w = webhook
            if (w == null) {
                Text(
                    "Bahar ki service (jaise form ya dusra app) secret ke saath Jarvis ko kaam bhej sakti hai. " +
                        "Bina sahi secret ke kuch nahi chalega, aur kaam approval chain se hi hoga.",
                    fontSize = 13.sp, color = JarvisTheme.Muted
                )
                Button(onClick = {
                    val secret = ShareSurface.generateWebhookSecret()
                    val config = ShareSurface.newWebhookConfig(
                        secret, "Webhook kaam", "{{command}}", System.currentTimeMillis()
                    )
                    scope.launch(Dispatchers.IO) { ShareSurface.saveWebhook(context, config) }
                    webhook = config
                    shownSecret = secret
                }) { Text("Webhook banao") }
            } else {
                Text("Webhook: ${w.id} • ${if (w.enabled) "on" else "band"}", fontSize = 13.sp, color = JarvisTheme.Ink)
                Text(
                    "Hub par POST /api/webhook/fire/${w.id} me header x-webhook-secret bhejo. " +
                        "Secret sirf hash me save hai — kho jaye to naya banao.",
                    fontSize = 12.sp, color = JarvisTheme.Muted
                )
                if (shownSecret.isNotBlank()) {
                    Text("Secret (sirf abhi dikh raha hai, copy kar lo):", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Accent)
                    Text(shownSecret, fontSize = 12.sp, color = JarvisTheme.Ink)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val secret = ShareSurface.generateWebhookSecret()
                        val config = w.copy(secretHash = ShareSurface.sha256Hex(secret))
                        scope.launch(Dispatchers.IO) { ShareSurface.saveWebhook(context, config) }
                        webhook = config; shownSecret = secret
                    }) { Text("Naya secret", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        val config = w.copy(enabled = !w.enabled)
                        scope.launch(Dispatchers.IO) { ShareSurface.saveWebhook(context, config) }
                        webhook = config
                    }) { Text(if (w.enabled) "Band karo" else "On karo", fontSize = 12.sp) }
                }
            }
        }

        // B11 + B14 + B16: export/import, permission health, versions
        SectionCard("Automation share, permission aur versions") {
            if (automations.isEmpty()) {
                Text("Abhi koi automation nahi hai — Automation tab me banao.", fontSize = 13.sp, color = JarvisTheme.Muted)
            }
            val granted = grantedPermissions()
            for (auto in automations.take(10)) {
                val required = ShareSurface.requiredPermissions(listOf(auto.command), auto.triggerKind)
                val health = ShareSurface.permissionHealth(required, granted)
                Text(auto.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                Text(
                    "Permission: ${health.line}",
                    fontSize = 12.sp,
                    color = if (health.healthy) JarvisTheme.Success else JarvisTheme.Error
                )
                Text(
                    ShareSurface.explainFailure(auto.lastError, auto.failureStreak, auto.enabled),
                    fontSize = 12.sp, color = JarvisTheme.Muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        exportText = ShareSurface.exportAutomation(
                            JSONObject().apply {
                                put("name", auto.name); put("command", auto.command)
                                put("triggerKind", auto.triggerKind); put("scheduleRaw", auto.scheduleRaw)
                                put("steps", org.json.JSONArray(listOf(auto.command)))
                            }
                        )
                        status = "Export taiyaar — secret isme kabhi nahi jata."
                    }) { Text("Export", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            val existing = ShareSurface.listVersions(context)
                            ShareSurface.saveVersion(
                                context,
                                ShareSurface.AutomationVersion(
                                    auto.name,
                                    ShareSurface.nextVersion(existing, auto.name),
                                    ShareSurface.exportAutomation(
                                        JSONObject().apply {
                                            put("name", auto.name); put("command", auto.command)
                                            put("triggerKind", auto.triggerKind)
                                        }
                                    ),
                                    System.currentTimeMillis(), "haath se save"
                                )
                            )
                            withContext(Dispatchers.Main) { refresh() }
                        }
                    }) { Text("Version save", fontSize = 12.sp) }
                    OutlinedButton(onClick = {
                        onSendTextCommand("Automation '${auto.name}' kyun nahi chali, theek karke proposal do — khud apply mat karo")
                    }) { Text("AI fix poochho", fontSize = 12.sp) }
                }
            }
            if (exportText.isNotBlank()) {
                OutlinedTextField(
                    value = exportText, onValueChange = { exportText = it },
                    label = { Text("Export JSON (copy karke share karo)") },
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8
                )
            }
            OutlinedTextField(
                value = importText, onValueChange = { importText = it },
                label = { Text("Import JSON yahan chipkao") },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 6
            )
            Button(onClick = { importPreview = ShareSurface.previewImport(importText) }) {
                Text("Import preview dekho")
            }
            importPreview?.let { preview ->
                if (!preview.ok) {
                    Text(preview.problem, fontSize = 13.sp, color = JarvisTheme.Error)
                } else {
                    Text("Automation: ${preview.name}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                    Text(
                        if (preview.sensitiveSteps.isEmpty()) "Sensitive step koi nahi."
                        else "Dhyaan do — sensitive steps: ${preview.sensitiveSteps.joinToString(" | ")}",
                        fontSize = 12.sp,
                        color = if (preview.sensitiveSteps.isEmpty()) JarvisTheme.Success else JarvisTheme.Error
                    )
                    Text(
                        "Chahiye permission: ${preview.permissions.ifEmpty { listOf("koi khaas nahi") }.joinToString(", ")}",
                        fontSize = 12.sp, color = JarvisTheme.Muted
                    )
                    Text(
                        "Import ke baad bhi har sensitive kaam approval se hi hoga.",
                        fontSize = 12.sp, color = JarvisTheme.Muted
                    )
                }
            }
            if (versions.isNotEmpty()) {
                Text("Saved versions:", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                for (v in versions.takeLast(10).reversed()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${v.automationName} v${v.version} — ${v.note}", fontSize = 12.sp, color = JarvisTheme.Ink)
                        OutlinedButton(onClick = {
                            exportText = v.snapshotJson
                            status = "${v.automationName} v${v.version} wapas laane ke liye taiyaar hai — import preview se check karke lagao."
                        }) { Text("Revert dekho", fontSize = 11.sp) }
                    }
                }
            }
        }

        // A8: SKILL.md / MCP export
        SectionCard("Skill format (SKILL.md / MCP)") {
            Text(
                "Apni skill dusre AI tools ke format me nikalo — SKILL.md wapas import bhi ho jata hai.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val doc = ShareSurface.SkillDoc(
                        "jarvis-automation", "Jarvis automation chalao approval ke saath", "1.0.0",
                        "User ka kaam samjho, plan banao, sensitive step par approval lo."
                    )
                    val md = ShareSurface.exportSkillMd(doc)
                    val back = ShareSurface.importSkillMd(md)
                    skillExport = md + "\n— Round-trip: " +
                        if (back?.name == doc.name && back.body == doc.body) "sahi, wahi skill wapas aayi." else "fail"
                }) { Text("SKILL.md export", fontSize = 12.sp) }
                OutlinedButton(onClick = {
                    skillExport = ShareSurface.exportMcpTool(
                        ShareSurface.SkillDoc("jarvis-automation", "Jarvis automation chalao approval ke saath", "1.0.0", "")
                    )
                }) { Text("MCP tool export", fontSize = 12.sp) }
            }
            if (skillExport.isNotBlank()) {
                OutlinedTextField(
                    value = skillExport, onValueChange = { skillExport = it },
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 10
                )
            }
        }

        // A9: reliability matrix
        SectionCard("Kaunsi app me Jarvis pakka chalta hai") {
            for (app in ShareSurface.defaultReliabilityMatrix()) {
                Text("${app.app}: ${app.scoreLine}", fontSize = 13.sp, color = JarvisTheme.Ink)
                if (app.note.isNotBlank()) Text(app.note, fontSize = 11.sp, color = JarvisTheme.Muted)
            }
        }

        // C7: Library
        SectionCard("Library — banaya hua yahan milega") {
            val shelves = ShareSurface.shelves(artifacts)
            if (artifacts.isEmpty()) {
                Text("Abhi Library khaali hai. Neeche note banao, ya Jarvis se doc/dashboard banwao.", fontSize = 13.sp, color = JarvisTheme.Muted)
            }
            for ((kind, items) in shelves) {
                Text(kind.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Accent)
                for (item in items.take(10)) {
                    Text("• ${item.title}", fontSize = 13.sp, color = JarvisTheme.Ink)
                    if (item.kind == ShareSurface.ArtifactKind.DASHBOARD) {
                        val violations = ShareSurface.htmlSandboxViolations(item.body)
                        Text(
                            if (violations.isEmpty()) "Dashboard surakshit hai (script/network band)."
                            else "Dashboard roka gaya: ${violations.joinToString(", ")}",
                            fontSize = 11.sp,
                            color = if (violations.isEmpty()) JarvisTheme.Success else JarvisTheme.Error
                        )
                    }
                }
            }
            OutlinedTextField(
                value = noteTitle, onValueChange = { noteTitle = it },
                label = { Text("Note ka naam") }, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = noteBody, onValueChange = { noteBody = it },
                label = { Text("Note") }, modifier = Modifier.fillMaxWidth(), minLines = 2
            )
            Button(onClick = {
                if (noteTitle.isBlank() || noteBody.isBlank()) {
                    status = "Naam aur note dono likho."
                } else {
                    scope.launch(Dispatchers.IO) {
                        ShareSurface.addArtifact(
                            context,
                            ShareSurface.newArtifact(
                                ShareSurface.ArtifactKind.NOTE, noteTitle, noteBody,
                                System.currentTimeMillis()
                            )
                        )
                        withContext(Dispatchers.Main) { noteTitle = ""; noteBody = ""; refresh() }
                    }
                }
            }) { Text("Library me rakho") }
        }

        // 2.3.2 A-P0-1: nakli demo cards HATE — chart asal
        // automation runs se, approval asal share kiye hue
        // item par (hash-bound, haan par asal command jata hai).
        SectionCard("Asal haalat (native cards)") {
            val dinMs = 24L * 60 * 60 * 1000
            val aajShuru = System.currentTimeMillis() -
                (System.currentTimeMillis() % dinMs)
            val labels = listOf("3 din pehle", "2 din pehle", "Kal", "Aaj")
            val values = (3 downTo 0).map { peeche ->
                val dinShuru = aajShuru - peeche * dinMs
                automations.sumOf { a ->
                    a.runs.count { it.startedAtMs in dinShuru until dinShuru + dinMs }
                }.toDouble()
            }
            val chart = ShareSurface.ChartWidget(
                "Automation run — pichhle 4 din (asal ginati)",
                labels, values)
            if (chart.valid) {
                Text(chart.title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                val fractions = chart.barFractions()
                for (i in chart.labels.indices) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(chart.labels[i], fontSize = 12.sp, color = JarvisTheme.Muted)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fractions[i].toFloat().coerceAtLeast(0.05f))
                                .height(12.dp)
                                .background(JarvisTheme.Accent)
                        )
                        Text(chart.values[i].toInt().toString(), fontSize = 12.sp, color = JarvisTheme.Ink)
                    }
                }
                if (values.all { it == 0.0 }) {
                    Text(
                        "Abhi tak koi automation run nahi hua bhai — ginati asal hai, demo nahi.",
                        fontSize = 12.sp, color = JarvisTheme.Muted)
                }
            }
            val shareItem = pending
            if (shareItem == null) {
                Text(
                    "Approval card tab aayega jab kuch Jarvis ko share karoge — nakli approval yahan nahi dikhega.",
                    fontSize = 12.sp, color = JarvisTheme.Muted)
            } else {
                val approval = ShareSurface.ApprovalWidget(
                    "Share kiya hua kaam karo",
                    (shareItem.title.ifBlank { shareItem.body }).take(120))
                Text("Approval card (native, nakli nahi ban sakta):", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
                Text("${approval.action} — ${approval.detail}", fontSize = 13.sp, color = JarvisTheme.Ink)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        approvedHash = approval.hash
                        if (ShareSurface.approvalMatches(approval, approval.hash)) {
                            onSendTextCommand(
                                "Share kiya hua ye kaam karo: " +
                                    shareItem.body.ifBlank { shareItem.url })
                            status = "Approval mil gayi — kaam Jarvis ko bhej diya."
                        }
                    }) {
                        Text("Haan, karo")
                    }
                    OutlinedButton(onClick = { approvedHash = ""; status = "Mana kar diya — kuch nahi hoga." }) {
                        Text("Nahi")
                    }
                }
            }
        }
    }
}
