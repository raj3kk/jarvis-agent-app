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
import com.jarvis.autonomous.data.MemoryIndex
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
