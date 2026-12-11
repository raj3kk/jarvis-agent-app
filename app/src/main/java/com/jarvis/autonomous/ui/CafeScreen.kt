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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.cafe.CafeCase
import com.jarvis.autonomous.cafe.CafeCaseStore
import com.jarvis.autonomous.cafe.CafeEngine
import com.jarvis.autonomous.cafe.CafeFillResolver
import com.jarvis.autonomous.cafe.CafeServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Cafe 1 — CSC-on-phone section (tab 18).
 *
 * Services list, intake with explicit per-person consent, case
 * tracker with parked-step cards, per-person delete. Identifiers
 * are masked everywhere; OTP/captcha/payment/declaration are
 * always the person's own step. Intake/portal work fires through
 * [onSendTextCommand] (the planner CAFE action) so every gate
 * applies unchanged.
 */
@Composable
fun CafeScreen(
    onSendTextCommand: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cases by remember { mutableStateOf<List<CafeCase>>(emptyList()) }
    var statusText by remember { mutableStateOf("Cafe cases load ho rahe hain…") }
    var personName by remember { mutableStateOf("") }
    var district by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var selectedService by remember { mutableStateOf(CafeServices.RTPS_CERTIFICATES.serviceId) }
    var confirmDeletePerson by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                CafeCaseStore.purgeExpiredIdentifiers(context, System.currentTimeMillis())
                CafeCaseStore.list(context)
            }
            cases = loaded
            statusText = if (loaded.isEmpty()) {
                "Abhi koi case nahi hai. Neeche se naya case shuru karo — " +
                    "vyakti saamne ho aur uski anumati ho."
            } else "${loaded.size} case chal rahe hain."
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "Jarvis Cafe — form, certificate, scholarship",
            fontSize = 20.sp, fontWeight = FontWeight.Bold,
            fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Ink
        )
        Text(
            "Sarkari portal par apply karne me madad. OTP, captcha, payment aur " +
                "submit hamesha vyakti khud karega. Kisi aur ka Aadhaar/PAN " +
                "save nahi hota.",
            fontSize = 13.sp, color = JarvisTheme.Muted
        )
        Text(statusText, fontSize = 13.sp, color = JarvisTheme.Ink)

        // Intake
        Card(colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Naya case", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Ink
                )
                OutlinedTextField(
                    value = personName,
                    onValueChange = { personName = it },
                    label = { Text("Vyakti ka naam") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = district,
                    onValueChange = { district = it },
                    label = { Text("Jila (district)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                for (def in CafeServices.ALL) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = selectedService == def.serviceId,
                            onCheckedChange = { if (it) selectedService = def.serviceId }
                        )
                        Text(def.titleHinglish, fontSize = 14.sp, color = JarvisTheme.Ink)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = consent, onCheckedChange = { consent = it })
                    Text(
                        "Vyakti saamne hai aur usne is service ke liye anumati di hai",
                        fontSize = 13.sp, color = JarvisTheme.Ink
                    )
                }
                Button(
                    onClick = {
                        val def = CafeServices.byId(selectedService)
                        onSendTextCommand(
                            "Cafe intake karo: ${personName.trim()} ke liye " +
                                "${def?.titleHinglish ?: selectedService}, " +
                                "jila ${district.trim()}, anumati " +
                                if (consent) "hai" else "nahi hai"
                        )
                        refresh()
                    },
                    enabled = personName.isNotBlank()
                ) { Text("Case shuru karo") }
                if (!consent) {
                    Text(
                        "Anumati ke bina case nahi banega.",
                        fontSize = 12.sp, color = JarvisTheme.Error
                    )
                }
            }
        }

        // Cases / tracker
        for (c in cases) {
            val def = CafeServices.byId(c.serviceId)
            Card(colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${c.personDisplayName} — ${def?.titleHinglish ?: c.serviceId}",
                        fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Ink
                    )
                    Text(
                        "Status: ${c.status}" +
                            (if (c.ackNumber.isNotBlank()) " • Ack ${c.ackNumber}" else "") +
                            (if (c.portalHost.isNotBlank()) " • ${c.portalHost}" else ""),
                        fontSize = 13.sp, color = JarvisTheme.Muted
                    )
                    c.pendingStep?.let { step ->
                        Text(
                            "Ruka hai: ${step.detail}",
                            fontSize = 13.sp, color = JarvisTheme.Error
                        )
                    }
                    val masked = c.fields.entries
                        .filter { it.key in CafeFillResolver.IDENTIFIER_KEYS }
                        .joinToString(", ") { "${it.key} ${CafeFillResolver.mask(it.value)}" }
                    if (masked.isNotBlank()) {
                        Text(masked, fontSize = 12.sp, color = JarvisTheme.Muted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            onSendTextCommand(
                                "Cafe case ${c.caseId} ka status batao"
                            )
                        }) { Text("Status") }
                        Button(onClick = {
                            onSendTextCommand(
                                "Cafe case ${c.caseId} aage badhao"
                            )
                            refresh()
                        }) { Text("Aage badhao") }
                    }
                    if (!c.isSelf) {
                        if (confirmDeletePerson == c.personId) {
                            Button(onClick = {
                                scope.launch {
                                    val report = withContext(Dispatchers.IO) {
                                        CafeCaseStore.deletePerson(context, c.personId)
                                    }
                                    statusText = if (report.ok) {
                                        "${c.personDisplayName} ka data mita diya: " +
                                            "${report.casesDeleted} case, " +
                                            "${report.attachmentFilesDeleted} file."
                                    } else "Mitane me dikkat aayi."
                                    confirmDeletePerson = null
                                    refresh()
                                }
                            }) { Text("Pakka mitao — ${c.personDisplayName} ka saara data") }
                        } else {
                            Button(onClick = { confirmDeletePerson = c.personId }) {
                                Text("${c.personDisplayName} ka data mitao")
                            }
                        }
                    }
                }
            }
        }

        Text(
            "Dhyaan do: Jarvis koi sarkari daftar/CSC nahi hai — ye sirf official " +
                "portal par apply karne me madad karta hai. Certificate/scholarship " +
                "portal par muft hai; paisa maangne wala dhokha ho sakta hai.",
            fontSize = 12.sp, color = JarvisTheme.Muted
        )
    }
}
