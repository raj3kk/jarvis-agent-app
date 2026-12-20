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
import com.jarvis.autonomous.data.VoiceResearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.86.0-PRO (vc151) — Voice & Research (section 23).
 * Pehli-awaaz latency measure + tap interrupt, Bengali/Marathi
 * bhasha, cited deep research, cross-tab compare, expiring
 * file link + revoke. Bolna sirf result — link/raw data nahi.
 */
@Composable
fun VoiceResearchScreen(
    onSendTextCommand: (String) -> Unit,
    onStopSpeaking: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("Load ho raha hai…") }
    var stats by remember { mutableStateOf<VoiceResearch.LatencyStats?>(null) }
    var language by remember { mutableStateOf(VoiceResearch.languageByCode("hi-IN")) }
    var evalResult by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var planText by remember { mutableStateOf("") }
    var tab1Title by remember { mutableStateOf("") }
    var tab1Url by remember { mutableStateOf("") }
    var tab1Text by remember { mutableStateOf("") }
    var tab2Title by remember { mutableStateOf("") }
    var tab2Url by remember { mutableStateOf("") }
    var tab2Text by remember { mutableStateOf("") }
    var compareText by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("") }
    var shownToken by remember { mutableStateOf("") }
    var links by remember { mutableStateOf<List<VoiceResearch.FileLink>>(emptyList()) }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val s = VoiceResearch.latencyStats(VoiceResearch.listLatency(context))
            val lang = VoiceResearch.loadLanguage(context)
            val l = VoiceResearch.listFileLinks(context)
            withContext(Dispatchers.Main) {
                stats = s; language = lang; links = l
                status = "Voice & Research taiyaar hai."
            }
        }
    }
    LaunchedEffect(Unit) { refresh() }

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
        Text("Voice & Research", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Ink)
        Text(status, fontSize = 13.sp, color = JarvisTheme.Muted)

        // A2: latency + barge-in
        SectionCard("Pehli awaaz aur beech me rokna") {
            val s = stats
            if (s == null || s.count == 0) {
                Text(
                    "Abhi latency measure nahi hua. Baat karne par pehli awaaz ka samay yahan dikhega " +
                        "(lakshya ${VoiceResearch.FIRST_AUDIO_BUDGET_MS / 1000} second ke andar).",
                    fontSize = 13.sp, color = JarvisTheme.Muted
                )
            } else {
                Text(
                    "${s.count} baar naapa: aam taur par ${s.p50FirstAudioMs}ms, " +
                        "dheere wala ${s.p95FirstAudioMs}ms — " +
                        if (s.withinBudget) "budget ke andar." else "budget se upar, pehla chunk chhota rakha jayega.",
                    fontSize = 13.sp, color = JarvisTheme.Ink
                )
            }
            Text(
                "Jarvis bol raha ho to tap karke ya \"ruk ja\" bolke roko. " +
                    "Jarvis apni awaaz sunkar khud nahi rukega.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            Button(onClick = {
                val decision = VoiceResearch.bargeInDecision(
                    isSpeaking = true, tap = true, vadEnergyDb = null,
                    echoSimilarity = 0.0, transcript = "", ownSpeech = ""
                )
                if (decision.interrupt) onStopSpeaking()
                status = decision.reason
            }) { Text("Tap karke roko") }
        }

        // A3: regional language
        SectionCard("Bhasha — Bengali aur Marathi nayi") {
            Text(
                "Abhi ki bhasha: ${language.name} (${language.code}). " +
                    "Bengali ya Marathi me bolo, jawab usi bhasha me milega.",
                fontSize = 13.sp, color = JarvisTheme.Ink
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (lang in VoiceResearch.LANGUAGES) {
                    OutlinedButton(onClick = {
                        language = lang
                        scope.launch(Dispatchers.IO) { VoiceResearch.saveLanguage(context, lang.code) }
                        status = "Bhasha ${lang.name} set ho gayi."
                    }) { Text(lang.code) }
                }
            }
            OutlinedButton(onClick = {
                val (passed, total) = VoiceResearch.runLanguageEval()
                evalResult = "Bhasha pehchan test: $passed/$total sahi."
            }) { Text("Bhasha test chalao") }
            if (evalResult.isNotBlank()) Text(evalResult, fontSize = 13.sp, color = JarvisTheme.Ink)
        }

        // C9: deep research
        SectionCard("Deep research — citation ke saath") {
            OutlinedTextField(
                value = topic, onValueChange = { topic = it },
                label = { Text("Kis par research karni hai?") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                val plan = VoiceResearch.planResearch(topic)
                if (plan == null) {
                    status = "Topic saaf likho — OTP/password wala topic nahi chalega."
                } else {
                    planText = plan.workers.joinToString("\n") { "• ${it.angle}: ${it.query}" } +
                        "\nZyada se zyada ${plan.maxSources} source. Bina fetch kiye citation nahi banega."
                    onSendTextCommand(VoiceResearch.researchCommand(plan))
                    status = "Research shuru — report citation ke saath aayegi."
                }
            }) { Text("Research shuru karo") }
            if (planText.isNotBlank()) Text(planText, fontSize = 13.sp, color = JarvisTheme.Muted)
        }

        // C15: cross-tab compare
        SectionCard("Do page ka compare") {
            Text(
                "Sirf jo page tum khud attach karoge wahi compare hoga. " +
                    "Bank/login/OTP wala page kabhi nahi jayega.",
                fontSize = 13.sp, color = JarvisTheme.Muted
            )
            OutlinedTextField(tab1Title, { tab1Title = it }, label = { Text("Pehla page — naam") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tab1Url, { tab1Url = it }, label = { Text("Pehla page — link") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tab1Text, { tab1Text = it }, label = { Text("Pehla page — khaas baat") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tab2Title, { tab2Title = it }, label = { Text("Dusra page — naam") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tab2Url, { tab2Url = it }, label = { Text("Dusra page — link") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(tab2Text, { tab2Text = it }, label = { Text("Dusra page — khaas baat") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val result = VoiceResearch.compareTabs(
                    listOf(
                        VoiceResearch.TabAttach("tab1", tab1Title, tab1Url, tab1Text, userAttached = true),
                        VoiceResearch.TabAttach("tab2", tab2Title, tab2Url, tab2Text, userAttached = true)
                    )
                )
                compareText = if (result.ok) result.rows.joinToString("\n") else result.reason
                if (result.ok) onSendTextCommand(result.command)
                status = result.reason
            }) { Text("Compare karo") }
            if (compareText.isNotBlank()) Text(compareText, fontSize = 13.sp, color = JarvisTheme.Ink)
        }

        // C19: expiring file access-code (2.3.2: link nahi, sach)
        SectionCard("File access-code — samay ke saath band") {
            Text(VoiceResearch.LINK_WARNING, fontSize = 13.sp, color = JarvisTheme.Muted)
            OutlinedTextField(
                value = fileName, onValueChange = { fileName = it },
                label = { Text("File ka naam") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(onClick = {
                val token = VoiceResearch.generateLinkToken()
                val link = VoiceResearch.newFileLink(
                    fileName, token, VoiceResearch.DEFAULT_LINK_DAYS, System.currentTimeMillis()
                )
                shownToken = token
                scope.launch(Dispatchers.IO) {
                    VoiceResearch.saveFileLink(context, link)
                    withContext(Dispatchers.Main) { refresh() }
                }
                status = "Access-code bana — ${VoiceResearch.DEFAULT_LINK_DAYS} din me khud band ho jayega. " +
                    "Ye khulne wala link nahi hai, sirf is phone ka code hai."
            }) { Text("7 din wala access-code banao") }
            if (shownToken.isNotBlank()) {
                Text("Code (ek baar): $shownToken", fontSize = 12.sp, color = JarvisTheme.Ink)
            }
            val now = System.currentTimeMillis()
            for (link in links) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${link.fileName} — ${link.state(now)}",
                        fontSize = 13.sp, color = JarvisTheme.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    if (link.usable(now)) {
                        OutlinedButton(onClick = {
                            scope.launch(Dispatchers.IO) {
                                VoiceResearch.saveFileLink(
                                    context, VoiceResearch.revokeLink(link, System.currentTimeMillis())
                                )
                                withContext(Dispatchers.Main) { refresh() }
                            }
                            status = "Access-code band kar diya."
                        }) { Text("Band karo") }
                    }
                }
            }
        }
    }
}
