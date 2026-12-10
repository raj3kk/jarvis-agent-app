package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.agent.WorkTaskPolicy
import com.jarvis.autonomous.data.BrowserTaskRecord
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * 1.36.7-PRO (vc 89) — Work tab (tab 13). One place that shows ALL
 * work: ACTIVE (what Jarvis is doing right now, live status) and
 * DONE (every completed task with its report as remarks).
 *
 * Data: `JarvisStateRepository.browserTasks` — published by the
 * engine's saveBrowserTaskRecord (every task write: start / every
 * step / finish), loaded from the Store on first open, so tasks
 * from a previous process run show immediately. No polling, no
 * manual refresh, no mock/fake data — an empty list says so.
 *
 * Actions route to the engine through the Activity's callbacks
 * (direct service actions for Resume/Discard/Restart — never
 * substring matching; the instruction goes as "[Kaam: <goal>]
 * <instruction>" through the single user-command choke point).
 */
@Composable
fun WorkScreen(
    onResumeTask: (String) -> Unit = {},
    onRestartTask: (String) -> Unit = {},
    onDiscardTask: (String) -> Unit = {},
    onSendTextCommand: (String) -> Unit = {}
) {
    val tasks by JarvisStateRepository.browserTasks.collectAsState()
    LaunchedEffect(Unit) { JarvisStateRepository.refreshBrowserTasks() }
    val (active, done) = WorkTaskPolicy.groupTasks(tasks)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(
            text = "Kaam",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = JarvisTheme.DisplayFont,
            color = JarvisTheme.Ink
        )
        Text(
            text = if (tasks.isEmpty()) {
                "Abhi koi kaam nahi hai — Jarvis se kuch karwao to yahan dikhega."
            } else {
                "${active.size} active · ${done.size} ho gaye"
            },
            fontSize = 13.sp,
            color = JarvisTheme.Muted
        )
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Active — chal raha hai",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = JarvisTheme.Primary
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (active.isEmpty()) {
            Text(
                text = "Koi active kaam nahi hai.",
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
        } else {
            active.forEach { record ->
                WorkTaskCard(
                    record = record,
                    isDone = false,
                    onResumeTask = onResumeTask,
                    onRestartTask = onRestartTask,
                    onDiscardTask = onDiscardTask,
                    onSendTextCommand = onSendTextCommand
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Ho gaya — report ke saath",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = JarvisTheme.Primary
        )
        Spacer(modifier = Modifier.height(8.dp))
        if (done.isEmpty()) {
            Text(
                text = "Abhi koi pura hua kaam nahi hai.",
                fontSize = 13.sp,
                color = JarvisTheme.Muted
            )
        } else {
            done.forEach { record ->
                WorkTaskCard(
                    record = record,
                    isDone = true,
                    onResumeTask = onResumeTask,
                    onRestartTask = onRestartTask,
                    onDiscardTask = onDiscardTask,
                    onSendTextCommand = onSendTextCommand
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun WorkTaskCard(
    record: BrowserTaskRecord,
    isDone: Boolean,
    onResumeTask: (String) -> Unit,
    onRestartTask: (String) -> Unit,
    onDiscardTask: (String) -> Unit,
    onSendTextCommand: (String) -> Unit
) {
    var instruction by remember(record.taskId) { mutableStateOf("") }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = record.goal.take(120),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.Ink
            )
            Text(
                text = "${record.kind} · ${record.displayStatus()}",
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isDone) WorkTaskPolicy.buildReport(record)
                else WorkTaskPolicy.statusLine(record),
                fontSize = 13.sp,
                color = JarvisTheme.Ink
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isDone) {
                    Button(onClick = { onResumeTask(record.taskId) }) {
                        Text("Resume")
                    }
                    OutlinedButton(onClick = { onDiscardTask(record.taskId) }) {
                        Text("Chhod do")
                    }
                }
                OutlinedButton(onClick = { onRestartTask(record.goal) }) {
                    Text("Phir se chalao")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Instruction likho — Jarvis aage badhayega") },
                    modifier = Modifier.weight(1f),
                    singleLine = false,
                    maxLines = 3
                )
                Button(
                    onClick = {
                        val text = instruction.trim()
                        if (text.isNotBlank()) {
                            onSendTextCommand("[Kaam: ${record.goal}] $text")
                            instruction = ""
                        }
                    }
                ) { Text("Bhejo") }
            }
        }
    }
}
