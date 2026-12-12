package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import com.jarvis.autonomous.agent.LlmClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.SubagentSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.92.0-PRO (vc157) — Subagent Team (section 28). Goal likho,
 * Planner team banata hai (jitna chahiye utna), parallel jahan
 * ho sake, phone-exclusive serial, heartbeat progress, Checker
 * jaanch, parent merge ek final jawab. Browser/Cafe/Automation
 * asal kaam parent engine ke maujuda raaste se karte hain
 * (dispatch, imaandaar PARTIAL jab tak wahan se saboot na aaye);
 * baaki role LLM se role-teaching prompt par asal jawab+saboot
 * laate hain. Safety: paisa/OTP/captcha/send/post auto nahi.
 */
@Composable
fun SubagentTeamScreen(onSendTextCommand: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var goal by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Team taiyaar hai. Kaam likho, Planner team banayega.") }
    var planLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var progress by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<List<SubagentSystem.Result>>(emptyList()) }
    var finalLine by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var history by remember {
        mutableStateOf<List<Pair<String, List<SubagentSystem.Result>>>>(emptyList())
    }

    LaunchedEffect(Unit) {
        history = withContext(Dispatchers.IO) { SubagentSystem.loadRuns(context) }
    }

    fun runTeam() {
        val g = goal.trim()
        if (g.isBlank() || running) return
        val plan = SubagentSystem.plan(g)
        planLines = plan.briefs.map {
            "${it.role.label}: ${it.goal} (done-bar: ${it.doneBar.take(80)}… budget ${it.callBudget})"
        }
        progress = emptyList(); results = emptyList(); finalLine = ""
        running = true
        status = "Team chal rahi hai — ${plan.briefs.size} subagent, kul budget ${plan.totalBudget}."
        scope.launch(Dispatchers.IO) {
            val prefs = JarvisPreferences(context)
            val executor = SubagentSystem.Executor { brief, attempt, failureNote, heartbeat ->
                heartbeat()
                if (brief.role.phoneExclusive) {
                    // Asal phone kaam parent engine karega (browser/
                    // cafe/automation raasta wahi hai) — dispatch
                    // imaandaar hai, jhootha done nahi.
                    withContext(Dispatchers.Main) { onSendTextCommand(brief.goal) }
                    heartbeat()
                    SubagentSystem.RawResult(
                        summary = "${brief.role.label} kaam parent engine ko diya gaya hai, wahi karke final batayega.",
                        dispatched = true
                    )
                } else {
                    val raw = runCatching {
                        LlmClient(prefs).researchCandidates(
                            SubagentSystem.rolePrompt(brief, failureNote)
                        )
                    }.getOrElse { e ->
                        return@Executor SubagentSystem.RawResult(
                            summary = "", transientFail = e.message ?: "model fail"
                        )
                    }
                    heartbeat()
                    SubagentSystem.parseModelResult(raw)
                        ?: SubagentSystem.RawResult(
                            summary = "", transientFail = "model jawab samajh nahi aaya"
                        )
                }
            }
            val keeper = SubagentSystem.Keeper(
                SubagentSystem.loadRuns(context).take(5).map { (g, rs) ->
                    SubagentSystem.Fact("pichla kaam", "$g: " +
                        rs.joinToString { it.role.label + "=" + it.status },
                        SubagentSystem.FactScope.SECTION, "default", "team-history")
                })
            val out = SubagentSystem.runTeam(plan, executor, keeper = keeper, onProgress = { line ->
                scope.launch(Dispatchers.Main) { progress = progress + line }
            })
            SubagentSystem.saveRun(context, g, out)
            val merged = SubagentSystem.mergeFinal(g, out)
            withContext(Dispatchers.Main) {
                results = out
                finalLine = merged
                running = false
                status = "Team ka kaam khatm. Checker jaanch ke baad final jawab neeche hai."
                history = SubagentSystem.loadRuns(context)
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Subagent Team", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "Planner kaam todta hai, sahi subagent parallel chalte hain " +
                "(Browser, Research, Builder, Automation, Cafe/Form, Content, " +
                "Triage, Memory), Context Keeper peeche se details deta hai, " +
                "Supervisor nazar rakhta hai, Checker jaanchta hai, phir ek final jawab. " +
                "Bina saboot done nahi, atke to dusra tareeka, safety line kabhi nahi tootti."
        )
        Text(status)
        OutlinedTextField(
            value = goal, onValueChange = { goal = it },
            label = { Text("Kaam likho — jaise: train status dekho aur caption likho") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(onClick = { runTeam() }, enabled = !running && goal.isNotBlank()) {
            Text(if (running) "Team chal rahi hai…" else "Team banao aur chalao")
        }
        if (planLines.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Planner ka plan", fontWeight = FontWeight.Bold)
                    planLines.forEach { Text("• $it") }
                }
            }
        }
        if (progress.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Progress (heartbeat)", fontWeight = FontWeight.Bold)
                    progress.forEach { Text("• $it") }
                }
            }
        }
        results.forEach { r ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${r.role.label} — ${r.status}", fontWeight = FontWeight.Bold)
                    Text(r.summary)
                    r.evidence.forEach { e ->
                        Text("Saboot [${e.kind}] ${e.ref} ${e.detail}".trim())
                    }
                    Text("Koshish ${r.attempts}, heartbeat ${r.heartbeatCount}")
                }
            }
        }
        if (finalLine.isNotBlank()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Jarvis ka final jawab", fontWeight = FontWeight.Bold)
                    Text(finalLine)
                }
            }
        }
        if (history.isNotEmpty()) {
            Text("Pichli team runs (phone par hi)", fontWeight = FontWeight.Bold)
            history.take(5).forEach { (g, rs) ->
                Text("• $g — ${rs.count { it.status == SubagentSystem.Status.DONE }}/${rs.size} done")
            }
        }
    }
}
