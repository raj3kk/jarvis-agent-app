package com.jarvis.autonomous.ui

import android.content.Intent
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
import com.jarvis.autonomous.agent.MemoryExport238
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.MemoryMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.83.0-PRO (vc148) — Memory UI (section 20): kya yaad hai,
 * kyun yaad hai, edit, delete, sab bhool jao.
 *
 * Entries are the on-device chat summaries in [MemoryIndex]
 * (the same store recall reads). "Kyun" is honest: a summary
 * exists because that chat turn was summarised on-device;
 * the section it belongs to is shown. Edit re-indexes in
 * place; delete removes the summary + its index postings;
 * forget-all uses the existing DPDP delete. Nothing here
 * leaves the phone.
 */
@Composable
fun MemoryUiScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var sections by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var searchText by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Yaad load ho rahi hai…") }
    var busy by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    var confirmForgetAll by remember { mutableStateOf(false) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }
    // 2.3.7 L4 + M4: fact citation ke saath asal fact bhi,
    // taaki har fact hataya ja sake (sirf dikhana nahi).
    var facts by remember {
        mutableStateOf<List<MemoryMap.FactRecord>>(emptyList())
    }
    var confirmDeleteFact by remember {
        mutableStateOf<MemoryMap.FactRecord?>(null)
    }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val index = MemoryIndex(context)
            val loadedFacts = runCatching { MemoryMap.loadFacts() }
                .getOrDefault(emptyList())
            val summaries = index.summaries()
            val sectionMap = index.sectionsById()
            withContext(Dispatchers.Main) {
                facts = loadedFacts
                entries = summaries.entries
                    .map { it.key to it.value }
                    .sortedByDescending { it.first }
                sections = sectionMap
                statusText = if (summaries.isEmpty()) {
                    "Abhi kuch yaad nahi hai — chat karne par summary yahan dikhegi."
                } else {
                    "${summaries.size} yaadein is phone par hain. Edit/delete yahin se hota hai."
                }
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val visible = if (searchText.isBlank()) {
        entries
    } else {
        entries.filter { it.second.contains(searchText.trim(), ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Meri yaad", fontWeight = FontWeight.Bold, fontSize = 16.sp, fontFamily = JarvisTheme.DisplayFont)
        Text(
            "Jarvis ko jo yaad hai, wo yahan hai — kya yaad hai aur kyun. " +
                "Galat ho to badal do, nahi chahiye to hata do. Ye sab sirf is phone par hai.",
            fontSize = 12.sp
        )
        Text(statusText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        // 2.3.8 L3: memory export user ke haath me — share
        // chooser se, key/password/OTP kabhi nahi.
        Button(
            enabled = entries.isNotEmpty() || facts.isNotEmpty(),
            onClick = {
                val text = MemoryExport238.banao(
                    entries,
                    facts.map { it.text },
                    java.text.SimpleDateFormat(
                        "yyyy-MM-dd HH:mm", java.util.Locale.US)
                        .format(java.util.Date()))
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Jarvis meri yaad export")
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                runCatching {
                    context.startActivity(
                        Intent.createChooser(send, "Yaad export bhejo"))
                }
            }
        ) { Text("Yaad export karo (share)") }
        OutlinedTextField(
            value = searchText,
            onValueChange = { searchText = it },
            label = { Text("Yaad me khojo") },
            modifier = Modifier.fillMaxWidth()
        )

        for ((id, text) in visible.take(100)) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Kya yaad hai:", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(text, fontSize = 12.sp)
                    val section = sections[id]
                    Text(
                        "Kyun yaad hai: chat ki baat ka summary is phone par bana tha" +
                            if (!section.isNullOrBlank()) " (section: $section)." else ".",
                        fontSize = 12.sp
                    )
                    if (editingId == id) {
                        OutlinedTextField(
                            value = editText,
                            onValueChange = { editText = it },
                            label = { Text("Nayi yaad likho") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy && editText.isNotBlank(),
                                onClick = {
                                    busy = true
                                    scope.launch(Dispatchers.IO) {
                                        val ok = MemoryIndex(context).editOne(id, editText)
                                        withContext(Dispatchers.Main) {
                                            busy = false
                                            editingId = null
                                            statusText = if (ok) {
                                                "Yaad badal gayi."
                                            } else {
                                                "Yaad nahi badli — dobara koshish karo."
                                            }
                                        }
                                        refresh()
                                    }
                                }
                            ) { Text("Save karo") }
                            Button(
                                enabled = !busy,
                                onClick = { editingId = null },
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                            ) { Text("Cancel") }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    editingId = id
                                    editText = text
                                }
                            ) { Text("Badlo") }
                            if (confirmDeleteId == id) {
                                Button(
                                    enabled = !busy,
                                    onClick = {
                                        confirmDeleteId = null
                                        busy = true
                                        scope.launch(Dispatchers.IO) {
                                            val ok = MemoryIndex(context).deleteOne(id)
                                            withContext(Dispatchers.Main) {
                                                busy = false
                                                statusText = if (ok) {
                                                    "Ye yaad hata di gayi."
                                                } else {
                                                    "Yaad nahi hati — dobara koshish karo."
                                                }
                                            }
                                            refresh()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Error)
                                ) { Text("Pakka hatao") }
                            } else {
                                Button(
                                    enabled = !busy,
                                    onClick = { confirmDeleteId = id },
                                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                                ) { Text("Bhool jao") }
                            }
                        }
                    }
                }
            }
        }
        if (visible.size > 100) {
            Text("Pehli 100 yaadein dikh rahi hain — khoj se baaki dhundho.", fontSize = 12.sp)
        }

        // F4: MemoryMap asal caller — yaad ka naksha screen par:
        // kaunsi layer, malik kaun, kahan se dekho/hatao, personal
        // allowed hai ya nahi, hub sync hota hai ya nahi.
        Text("Yaad ka naksha", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Jarvis ki yaad in jagahon me rehti hai — har jagah ka " +
                "malik aur hatane ka rasta yahi hai. Trained pattern " +
                "me personal baat kabhi nahi jaati.",
            fontSize = 12.sp
        )
        for (entry in MemoryMap.REGISTRY) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "${entry.layer.name} — ${entry.section}",
                        fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Malik: ${entry.malik}", fontSize = 12.sp)
                    Text("Dekho/hatao: ${entry.viewDelete}", fontSize = 12.sp)
                    Text(
                        "Personal allowed: ${if (entry.personalAllowed) "haan" else "nahi"}; " +
                            "hub sync: ${if (entry.hubSync) "haan" else "nahi"}",
                        fontSize = 12.sp)
                }
            }
        }
        Text(
            "Naksha kul ${MemoryMap.coveredSections().size} section " +
                "dhakta hai (registry + wajah wale).",
            fontSize = 12.sp
        )

        // 2.3.7 L4 citation UI + M4 delete: har fact source
        // ke saath, har fact ke saath hatane ka asal button
        // (do-tap pakka, galti se delete nahi).
        if (facts.isNotEmpty()) {
            Text("Yaad ke saboot (kahan se aaya)",
                fontWeight = FontWeight.Bold, fontSize = 13.sp)
            for (fact in facts.take(50)) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = JarvisTheme.Surface)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(MemoryMap.citationLine(fact),
                            fontSize = 12.sp)
                        if (confirmDeleteFact == fact) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    confirmDeleteFact = null
                                    busy = true
                                    scope.launch(Dispatchers.IO) {
                                        val ok = MemoryMap
                                            .deleteFact(fact)
                                        withContext(Dispatchers.Main) {
                                            busy = false
                                            statusText = if (ok) {
                                                "Ye fact hata diya gaya."
                                            } else {
                                                "Fact nahi hata — " +
                                                    "dobara koshish karo."
                                            }
                                        }
                                        refresh()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JarvisTheme.Error)
                            ) { Text("Pakka hatao") }
                        } else {
                            Button(
                                enabled = !busy,
                                onClick = { confirmDeleteFact = fact },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JarvisTheme.Muted)
                            ) { Text("Ye fact bhool jao") }
                        }
                    }
                }
            }
        }

        Text("Sab bhool jao", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Saari chat-summary yaadein aur saare fact is phone " +
                "se hat jayenge. Chat history isse nahi hategi.",
            fontSize = 12.sp
        )
        if (confirmForgetAll) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmForgetAll = false
                        busy = true
                        scope.launch(Dispatchers.IO) {
                            val removed = MemoryIndex(context).deleteAllSummaries()
                            // M4: fact bhi — "sab" ka matlab sab.
                            val removedFacts = MemoryMap.clearAllFacts()
                            withContext(Dispatchers.Main) {
                                busy = false
                                statusText = "$removed yaadein aur " +
                                    "$removedFacts fact hata diye gaye."
                            }
                            refresh()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Error)
                ) { Text("Pakka, sab bhool jao") }
                Button(
                    enabled = !busy,
                    onClick = { confirmForgetAll = false },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                ) { Text("Rehne do") }
            }
        } else {
            Button(
                enabled = !busy &&
                    (entries.isNotEmpty() || facts.isNotEmpty()),
                onClick = { confirmForgetAll = true },
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
            ) { Text("Sab yaadein hatao") }
        }
    }
}
