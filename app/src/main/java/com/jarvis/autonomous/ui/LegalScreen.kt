package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LegalInfo
import com.jarvis.autonomous.data.BackupManager
import com.jarvis.autonomous.data.ErasureClient
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.UnifiedErasure
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.81.0-PRO (vc146) — licence attribution + privacy/terms/DPDP
 * surface, shown at the bottom of the Licence tab. Content lives
 * in data/LegalInfo (pure, tested). The delete buttons are real:
 * they erase on-device memory summaries through MemoryIndex with
 * a count confirm (SL-13 style) — no fake erasure claim; unified
 * phone+hub erasure is the vc147 slice and says so in the text.
 */
@Composable
fun LegalSection() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmDelete by remember { mutableStateOf<String?>(null) } // "section" | "all"
    var deleteStatus by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var backupStatus by remember { mutableStateOf("") }
    var erasureStatus by remember { mutableStateOf("") }
    var erasurePreview by remember { mutableStateOf<String?>(null) }
    var confirmErasure by remember { mutableStateOf(false) }

    val createBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) { backupStatus = "Backup cancel ho gaya."; return@rememberLauncherForActivityResult }
        scope.launch {
            backupStatus = withContext(Dispatchers.IO) {
                runCatching {
                    val (envelope, counts) = BackupManager.createBackup(context, passphrase)
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(envelope.toByteArray(Charsets.UTF_8))
                    } ?: error("file_write_failed")
                    "Encrypted backup ban gaya: ${counts.storeSections} store sections, " +
                        "${counts.settings} settings, ${counts.cafeCases} Cafe cases, " +
                        "${counts.vaultSites} vault sites (sirf naam — password nahi gaya). " +
                        "Passphrase yaad rakho, bina uske restore nahi hoga."
                }.getOrElse { "Backup nahi bana: ${it.message ?: "galti"} (passphrase kam se kam 8 akshar)" }
            }
        }
    }
    val openBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) { backupStatus = "Restore cancel ho gaya."; return@rememberLauncherForActivityResult }
        scope.launch {
            backupStatus = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText() ?: error("file_read_failed")
                    val report = BackupManager.restoreBackup(context, text, passphrase)
                    if (report.ok) {
                        "Restore ho gaya: ${report.counts.storeSections} sections, " +
                            "${report.counts.settings} settings, ${report.counts.cafeCases} Cafe cases. " +
                            if (report.vaultSitesNeedingReentry.isEmpty()) "Vault khaali tha."
                            else "In sites ka password dobara bharna hoga (backup me password kabhi nahi jata): " +
                                report.vaultSitesNeedingReentry.joinToString(", ")
                    } else "Restore nahi hua: ${report.error} — passphrase check karo, kuch bhi aadha restore nahi hua."
                }.getOrElse { "Restore nahi hua: ${it.message ?: "galti"}" }
            }
        }
    }

    fun runDelete(kind: String) {
        scope.launch {
            val removed = withContext(Dispatchers.IO) {
                val index = MemoryIndex(context)
                if (kind == "section") {
                    index.deleteSectionSummaries(JarvisStateRepository.currentSectionId())
                } else {
                    index.deleteAllSummaries()
                }
            }
            deleteStatus = if (removed > 0) {
                "$removed memory summaries is phone se delete ho gayi."
            } else {
                "Delete karne ko kuch tha hi nahi — summaries khaali hain."
            }
        }
    }

    LegalCard(LegalInfo.PRIVACY_TITLE, LegalInfo.PRIVACY_LINES)
    LegalCard(LegalInfo.TERMS_TITLE, LegalInfo.TERMS_LINES)
    LegalCard(LegalInfo.DPDP_TITLE, LegalInfo.DPDP_LINES)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Mera data delete karo", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Memory summaries = purani baat-cheet ke chhote note jo Jarvis yaad rakhne ke liye is phone par rakhta hai.",
                fontSize = 12.sp, color = JarvisTheme.Muted
            )
            Spacer(Modifier.height(8.dp))
            Row {
                OutlinedButton(onClick = { confirmDelete = "section" }) {
                    Text("Is section ki summaries")
                }
                Spacer(Modifier.padding(horizontal = 4.dp))
                OutlinedButton(onClick = { confirmDelete = "all" }) {
                    Text("Saari summaries")
                }
            }
            if (deleteStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(deleteStatus, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Encrypted backup / restore (naya phone)", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Store + settings + Cafe cases ek passphrase-encrypted file me. " +
                    "Password, API key aur pairing secret backup me KABHI nahi jaate. " +
                    "Cafe attachment files backup me nahi hain.",
                fontSize = 12.sp, color = JarvisTheme.Muted
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = passphrase, onValueChange = { passphrase = it },
                label = { Text("Backup passphrase (kam se kam 8 akshar)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Row {
                OutlinedButton(onClick = { createBackupLauncher.launch("jarvis-backup.json") }) {
                    Text("Backup banao")
                }
                Spacer(Modifier.padding(horizontal = 4.dp))
                OutlinedButton(onClick = { openBackupLauncher.launch(arrayOf("application/json", "*/*")) }) {
                    Text("Restore karo")
                }
            }
            if (backupStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(backupStatus, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Unified erasure — phone + hub + Qdrant", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Ek action me: phone ki summaries/chat/Cafe cases/vault passwords aur " +
                    "hub (D1 + Qdrant) ka user-data. Pehle counts dikhenge, confirm ke baad hi mitega. " +
                    "Licence, settings aur billing record account ke liye rehte hain.",
                fontSize = 12.sp, color = JarvisTheme.Muted
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                scope.launch {
                    val phone = withContext(Dispatchers.IO) { UnifiedErasure.previewPhone(context) }
                    val hub = ErasureClient(context).preview()
                    erasurePreview = buildString {
                        append("Phone: ${phone.storeSectionsPresent} data sections, ")
                        append("${phone.cafeCases} Cafe cases (${phone.cafePersons} vyakti), ")
                        append("${phone.vaultSites} vault sites. ")
                        when (hub) {
                            is ErasureClient.Result.Ok ->
                                append("Hub: kul ${hub.total} records " +
                                    hub.counts.filterValues { it > 0 }
                                        .entries.joinToString(", ") { "${it.key}=${it.value}" } +
                                    " (Qdrant: ${hub.qdrant}). Bachega: ${hub.retained.joinToString(", ")}.")
                            is ErasureClient.Result.Err ->
                                append("Hub counts nahi mile (${hub.reason}) — hub erasure confirm nahi ho sakta.")
                        }
                    }
                    confirmErasure = hub is ErasureClient.Result.Ok
                }
            }) { Text("Counts dekho, phir mitana hai to confirm karo") }
            if (erasureStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(erasureStatus, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                "Open-source licences — app me bundled",
                fontSize = 14.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            for (item in LegalInfo.BUNDLED) {
                Text(
                    "${item.name} — ${item.licence}",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Text(item.note, fontSize = 12.sp, color = JarvisTheme.Muted)
                Spacer(Modifier.height(4.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Download hone wale models (APK me nahi hain)",
                fontSize = 14.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            for (item in LegalInfo.DOWNLOADABLE) {
                Text(
                    "${item.name} — ${item.licence}",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
                Text(item.note, fontSize = 12.sp, color = JarvisTheme.Muted)
                Spacer(Modifier.height(4.dp))
            }
        }
    }

    val pending = confirmDelete
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Pakka delete karein?") },
            text = {
                Text(
                    if (pending == "section") {
                        "Is chat section ki memory summaries is phone se hamesha ke liye delete ho jayengi. Chat ki baat-cheet nahi hategi."
                    } else {
                        "Saari memory summaries is phone se hamesha ke liye delete ho jayengi. Chat ki baat-cheet nahi hategi."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    runDelete(pending)
                }) { Text("Delete karo") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Rehne do") }
            }
        )
    }

    if (confirmErasure && erasurePreview != null) {
        AlertDialog(
            onDismissRequest = { confirmErasure = false },
            title = { Text("Pakka sab mitayein?") },
            text = { Text(erasurePreview!! + "\nYe wapas nahi aayega. Backup chahiye to pehle backup banao.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmErasure = false
                    scope.launch {
                        val hub = ErasureClient(context).erase()
                        val phone = withContext(Dispatchers.IO) { UnifiedErasure.erasePhone(context) }
                        erasureStatus = buildString {
                            append("Phone: ${phone.summariesDeleted} summaries, ")
                            append("${phone.storeSectionsErased} sections, ")
                            append("${phone.cafeCasesDeleted} Cafe cases (${phone.cafeFilesDeleted} files), ")
                            append(if (phone.vaultCleared) "vault saaf. " else "vault saaf nahi hua. ")
                            when (hub) {
                                is ErasureClient.Result.Ok ->
                                    append("Hub: ${hub.total} records mite, Qdrant: ${hub.qdrant}.")
                                is ErasureClient.Result.Err ->
                                    append("Hub erasure NAHI hua (${hub.reason}) — phone wala hissa mit gaya hai, hub ke liye dobara koshish karo.")
                            }
                        }
                        erasurePreview = null
                    }
                }) { Text("Sab mitao") }
            },
            dismissButton = {
                TextButton(onClick = { confirmErasure = false }) { Text("Rehne do") }
            }
        )
    }
}

@Composable
private fun LegalCard(title: String, lines: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            for (line in lines) {
                Text("• $line", fontSize = 12.sp, color = JarvisTheme.Muted)
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
