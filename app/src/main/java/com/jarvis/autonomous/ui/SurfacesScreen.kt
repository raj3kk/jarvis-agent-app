package com.jarvis.autonomous.ui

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
import com.jarvis.autonomous.data.AutomationNeev
import com.jarvis.autonomous.data.AutomationScheduler
import com.jarvis.autonomous.data.AutomationStore
import com.jarvis.autonomous.data.LocalScheduler
import com.jarvis.autonomous.data.MuseSurfaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.83.0-PRO (vc148) — Muse surfaces v1 (section 19):
 * Daily Brief, Goals (object + check-in), Tracking
 * (auto-close), Watch (change-only notify), aur onboarding
 * personalisation. Sab on-device; Jarvis sirf asal badlaav
 * ya due check-in par bolta hai — spam nahi.
 */
@Composable
fun SurfacesScreen(
    onSendTextCommand: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var goals by remember { mutableStateOf<List<MuseSurfaces.Goal>>(emptyList()) }
    var tracking by remember { mutableStateOf<List<MuseSurfaces.TrackingItem>>(emptyList()) }
    var watches by remember { mutableStateOf<List<MuseSurfaces.Watch>>(emptyList()) }
    var personalisation by remember { mutableStateOf(MuseSurfaces.Personalisation()) }
    var briefText by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Load ho raha hai…") }
    var busy by remember { mutableStateOf(false) }

    var goalTitle by remember { mutableStateOf("") }
    var goalWhy by remember { mutableStateOf("") }
    var goalCheckInDays by remember { mutableStateOf("7") }
    var progressText by remember { mutableStateOf("") }

    var trackTitle by remember { mutableStateOf("") }
    var trackKind by remember { mutableStateOf("parcel") }
    var trackStatus by remember { mutableStateOf("") }

    var watchTitle by remember { mutableStateOf("") }
    var watchKind by remember { mutableStateOf(MuseSurfaces.WatchKind.BATTERY) }
    var watchHours by remember { mutableStateOf("6") }
    var customValue by remember { mutableStateOf("") }

    var callName by remember { mutableStateOf("") }
    var briefTime by remember { mutableStateOf("07:00") }

    fun refresh() {
        scope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            MuseSurfaces.runTrackingAutoClose(context, now)
            val g = MuseSurfaces.listGoals(context)
            val t = MuseSurfaces.listTracking(context)
            val w = MuseSurfaces.listWatches(context)
            val p = MuseSurfaces.loadPersonalisation(context)
            val dayStart = AutomationNeev.dayStartMs(
                now, AutomationScheduler.deviceTzOffsetMinutes()
            )
            val brief = MuseSurfaces.composeBrief(
                p, g, t, w, AutomationStore.list(context), now, dayStart
            )
            withContext(Dispatchers.Main) {
                goals = g; tracking = t; watches = w
                personalisation = p; briefText = brief
                if (callName.isBlank()) callName = p.callName
                briefTime = p.briefTime
                statusText = "Goals ${g.count { it.status == "active" }} chalu, " +
                    "tracking ${t.count { it.isOpen }} khula, watch ${w.count { it.enabled }} chalu."
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Goals, Tracking, Watch", fontWeight = FontWeight.Bold, fontSize = 16.sp, fontFamily = JarvisTheme.DisplayFont)
        Text(statusText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

        // ---- Daily Brief ----
        Text("Aaj ka brief", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(briefText, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy,
                        onClick = { onSendTextCommand(MuseSurfaces.DAILY_BRIEF_MARKER) }
                    ) { Text("Brief sunao") }
                    Button(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch(Dispatchers.IO) {
                                val result = AutomationScheduler.create(
                                    context,
                                    AutomationStore.Draft(
                                        name = "Subah ka brief",
                                        kind = AutomationStore.AutomationKind.COMMAND,
                                        scheduleRaw = "${personalisation.briefTime} daily",
                                        command = "aaj ka brief batao"
                                    )
                                )
                                withContext(Dispatchers.Main) {
                                    busy = false
                                    statusText = when (result) {
                                        is AutomationScheduler.ScheduleResult.Ok ->
                                            "Roz ${personalisation.briefTime} par brief ki automation ban gayi."
                                        is AutomationScheduler.ScheduleResult.Err -> result.message
                                    }
                                }
                                refresh()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) { Text("Roz brief lagao") }
                }
            }
        }

        // ---- Goals ----
        Text("Mere goals", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        for (goal in goals) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(goal.title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (goal.why.isNotBlank()) Text("Kyun: ${goal.why}", fontSize = 12.sp)
                    Text(
                        "Haalat: ${goal.status}" +
                            if (goal.checkInEveryDays > 0) {
                                " • check-in har ${goal.checkInEveryDays} din" +
                                    if (MuseSurfaces.goalCheckInDue(goal, System.currentTimeMillis())) {
                                        " (due hai)"
                                    } else {
                                        ""
                                    }
                            } else {
                                ""
                            },
                        fontSize = 12.sp
                    )
                    goal.progress.takeLast(3).forEach { Text("• $it", fontSize = 12.sp) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !busy && goal.status == "active",
                            onClick = {
                                busy = true
                                scope.launch(Dispatchers.IO) {
                                    val note = progressText.ifBlank { "Check-in ho gaya" }
                                    MuseSurfaces.updateGoal(
                                        context,
                                        goal.copy(
                                            lastCheckInMs = System.currentTimeMillis(),
                                            progress = (goal.progress + note).takeLast(50)
                                        )
                                    )
                                    withContext(Dispatchers.Main) {
                                        busy = false; progressText = ""
                                        statusText = "'${goal.title}' ka check-in save ho gaya."
                                    }
                                    refresh()
                                }
                            }
                        ) { Text("Check-in") }
                        Button(
                            enabled = !busy && goal.status == "active",
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    MuseSurfaces.updateGoal(context, goal.copy(status = "done"))
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Success)
                        ) { Text("Poora hua") }
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    MuseSurfaces.deleteGoal(context, goal.id)
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Hatao") }
                    }
                }
            }
        }
        OutlinedTextField(
            value = progressText,
            onValueChange = { progressText = it },
            label = { Text("Check-in progress (khaali = 'check-in ho gaya')") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = goalTitle,
            onValueChange = { goalTitle = it },
            label = { Text("Naya goal (jaise: 3 mahine me English seekhna)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = goalWhy,
            onValueChange = { goalWhy = it },
            label = { Text("Kyun (wajah)") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = goalCheckInDays,
            onValueChange = { goalCheckInDays = it.filter { c -> c.isDigit() }.take(2) },
            label = { Text("Check-in har kitne din (0 = band)") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && goalTitle.isNotBlank(),
            onClick = {
                busy = true
                scope.launch(Dispatchers.IO) {
                    val days = goalCheckInDays.toIntOrNull() ?: 0
                    val error = MuseSurfaces.validateGoal(goalTitle, days)
                    if (error == null) {
                        MuseSurfaces.addGoal(
                            context,
                            MuseSurfaces.Goal(
                                id = MuseSurfaces.newId("goal"),
                                title = goalTitle.trim(),
                                why = goalWhy.trim(),
                                targetDateMs = null,
                                checkInEveryDays = days,
                                createdAtMs = System.currentTimeMillis(),
                                lastCheckInMs = null,
                                progress = emptyList(),
                                status = "active"
                            )
                        )
                    }
                    withContext(Dispatchers.Main) {
                        busy = false
                        statusText = error ?: "Goal ban gaya — $goalTitle"
                        if (error == null) { goalTitle = ""; goalWhy = "" }
                    }
                    refresh()
                }
            }
        ) { Text("Goal banao") }

        // ---- Tracking ----
        Text("Tracking (parcel / form / bill)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Status me 'delivered / ho gaya / paid' jaisa shabd aate hi tracking khud band ho jati hai.",
            fontSize = 12.sp
        )
        for (item in tracking) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${item.kind} • " + if (item.isOpen) {
                            "khula hai" + if (item.statusText.isNotBlank()) " — ${item.statusText}" else ""
                        } else {
                            "band — ${item.closeReason}"
                        },
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item.isOpen) {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        MuseSurfaces.updateTracking(
                                            context,
                                            item.copy(
                                                closedAtMs = System.currentTimeMillis(),
                                                closeReason = "Tumne band kiya."
                                            )
                                        )
                                        refresh()
                                    }
                                }
                            ) { Text("Band karo") }
                        } else {
                            Button(
                                enabled = !busy,
                                onClick = {
                                    scope.launch(Dispatchers.IO) {
                                        MuseSurfaces.updateTracking(
                                            context,
                                            item.copy(closedAtMs = null, closeReason = "")
                                        )
                                        refresh()
                                    }
                                }
                            ) { Text("Dobara kholo") }
                        }
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    MuseSurfaces.deleteTracking(context, item.id)
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Hatao") }
                    }
                }
            }
        }
        OutlinedTextField(
            value = trackTitle,
            onValueChange = { trackTitle = it },
            label = { Text("Kya track karna hai (jaise: Amazon parcel)") },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in listOf("parcel", "form", "bill", "recharge", "other")) {
                Button(
                    onClick = { trackKind = kind },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (trackKind == kind) JarvisTheme.Success else JarvisTheme.Muted
                    )
                ) { Text(kind) }
            }
        }
        OutlinedTextField(
            value = trackStatus,
            onValueChange = { trackStatus = it },
            label = { Text("Abhi ka status (jaise: raaste me hai)") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && trackTitle.isNotBlank(),
            onClick = {
                busy = true
                scope.launch(Dispatchers.IO) {
                    MuseSurfaces.addTracking(
                        context,
                        MuseSurfaces.TrackingItem(
                            id = MuseSurfaces.newId("track"),
                            title = trackTitle.trim(),
                            kind = trackKind,
                            expectedMs = null,
                            statusText = trackStatus.trim(),
                            createdAtMs = System.currentTimeMillis(),
                            closedAtMs = null,
                            closeReason = ""
                        )
                    )
                    withContext(Dispatchers.Main) {
                        busy = false; trackTitle = ""; trackStatus = ""
                        statusText = "Tracking shuru ho gayi."
                    }
                    refresh()
                }
            }
        ) { Text("Tracking shuru karo") }

        // ---- Watch ----
        Text("Watch — sirf badlaav par batao", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            "Jarvis tay samay par check karega; value badli tabhi bolega, warna chup. Spam nahi.",
            fontSize = 12.sp
        )
        for (watch in watches) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(watch.title, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${MuseSurfaces.WatchKind.byId(watch.kind).label} • har ${watch.checkEveryHours} ghante" +
                            " • aakhri value: ${watch.lastValue.ifBlank { "abhi check nahi hua" }}" +
                            if (watch.enabled) "" else " • band hai",
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = !busy && watch.enabled,
                            onClick = {
                                onSendTextCommand(MuseSurfaces.WATCH_CHECK_MARKER + watch.id)
                                statusText = "Watch check ho raha hai — badlaav hoga tabhi bolega."
                            }
                        ) { Text("Abhi check") }
                        Button(
                            enabled = !busy,
                            onClick = {
                                busy = true
                                scope.launch(Dispatchers.IO) {
                                    if (watch.enabled) {
                                        watch.schedulerJobId?.let {
                                            LocalScheduler.cancelScheduled(context, it)
                                        }
                                        MuseSurfaces.updateWatch(
                                            context,
                                            watch.copy(enabled = false, schedulerJobId = null)
                                        )
                                    } else {
                                        MuseSurfaces.updateWatch(
                                            context, watch.copy(enabled = true)
                                        )
                                        scheduleWatch(context, watch.copy(enabled = true))
                                    }
                                    withContext(Dispatchers.Main) { busy = false }
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text(if (watch.enabled) "Band karo" else "Chalu karo") }
                        Button(
                            enabled = !busy,
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    watch.schedulerJobId?.let {
                                        LocalScheduler.cancelScheduled(context, it)
                                    }
                                    MuseSurfaces.deleteWatch(context, watch.id)
                                    refresh()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Muted)
                        ) { Text("Hatao") }
                    }
                }
            }
        }
        OutlinedTextField(
            value = watchTitle,
            onValueChange = { watchTitle = it },
            label = { Text("Watch ka naam (jaise: Battery nazar)") },
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (kind in listOf(
                MuseSurfaces.WatchKind.BATTERY,
                MuseSurfaces.WatchKind.WIFI,
                MuseSurfaces.WatchKind.CUSTOM
            )) {
                Button(
                    onClick = { watchKind = kind },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (watchKind == kind) JarvisTheme.Success else JarvisTheme.Muted
                    )
                ) { Text(kind.label) }
            }
        }
        if (watchKind == MuseSurfaces.WatchKind.CUSTOM) {
            OutlinedTextField(
                value = customValue,
                onValueChange = { customValue = it },
                label = { Text("Abhi ki value (badalne par Jarvis batayega)") },
                modifier = Modifier.fillMaxWidth()
            )
        }
        OutlinedTextField(
            value = watchHours,
            onValueChange = { watchHours = it.filter { c -> c.isDigit() }.take(3) },
            label = { Text("Har kitne ghante check (1–168)") },
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !busy && watchTitle.isNotBlank(),
            onClick = {
                busy = true
                scope.launch(Dispatchers.IO) {
                    val hours = (watchHours.toIntOrNull() ?: 6).coerceIn(1, 168)
                    val watch = MuseSurfaces.Watch(
                        id = MuseSurfaces.newId("watch"),
                        title = watchTitle.trim(),
                        kind = watchKind.id,
                        entityId = "",
                        checkEveryHours = hours,
                        lastValue = if (watchKind == MuseSurfaces.WatchKind.CUSTOM) {
                            customValue.trim()
                        } else {
                            ""
                        },
                        lastHash = if (watchKind == MuseSurfaces.WatchKind.CUSTOM &&
                            customValue.isNotBlank()
                        ) {
                            MuseSurfaces.valueHash(customValue)
                        } else {
                            ""
                        },
                        lastCheckedMs = null,
                        lastChangedMs = null,
                        enabled = true,
                        schedulerJobId = null
                    )
                    MuseSurfaces.addWatch(context, watch)
                    scheduleWatch(context, watch)
                    withContext(Dispatchers.Main) {
                        busy = false; watchTitle = ""; customValue = ""
                        statusText = "Watch ban gaya — sirf badlaav par bolega."
                    }
                    refresh()
                }
            }
        ) { Text("Watch banao") }

        // ---- Personalisation ----
        Text("Meri pasand (personalisation)", fontWeight = FontWeight.Bold, fontSize = 13.sp)
        OutlinedTextField(
            value = callName,
            onValueChange = { callName = it },
            label = { Text("Jarvis tumhe kya bulaye") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = briefTime,
            onValueChange = { briefTime = it },
            label = { Text("Brief ka samay (HH:MM)") },
            modifier = Modifier.fillMaxWidth()
        )
        Text("Dilchaspi (templates isi hisaab se upar aayenge):", fontSize = 12.sp)
        for (interest in MuseSurfaces.INTEREST_OPTIONS) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = interest in personalisation.interests,
                    onCheckedChange = { checked ->
                        val updated = personalisation.copy(
                            interests = if (checked) {
                                personalisation.interests + interest
                            } else {
                                personalisation.interests - interest
                            }
                        )
                        personalisation = updated
                        scope.launch(Dispatchers.IO) {
                            MuseSurfaces.savePersonalisation(context, updated)
                        }
                    }
                )
                Text(interest, fontSize = 12.sp)
            }
        }
        Text("Jarvis kitna bole (proactivity):", fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((id, label) in listOf(
                "kam" to "Kam (sirf chat)",
                "normal" to "Normal",
                "zyada" to "Zyada"
            )) {
                Button(
                    onClick = {
                        val updated = personalisation.copy(proactivity = id)
                        personalisation = updated
                        scope.launch(Dispatchers.IO) {
                            MuseSurfaces.savePersonalisation(context, updated)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (personalisation.proactivity == id) {
                            JarvisTheme.Success
                        } else {
                            JarvisTheme.Muted
                        }
                    )
                ) { Text(label) }
            }
        }
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch(Dispatchers.IO) {
                    val updated = personalisation.copy(
                        callName = callName.trim(),
                        briefTime = briefTime.trim().ifBlank { "07:00" }
                    )
                    MuseSurfaces.savePersonalisation(context, updated)
                    withContext(Dispatchers.Main) {
                        busy = false
                        statusText = "Pasand save ho gayi."
                    }
                    refresh()
                }
            }
        ) { Text("Pasand save karo") }
    }
}

/** Schedule a watch's recurring check through LocalScheduler (cron, UTC). */
private fun scheduleWatch(context: android.content.Context, watch: MuseSurfaces.Watch) {
    val cron = if (watch.checkEveryHours >= 24) {
        "0 3 * * *"
    } else {
        "0 */${watch.checkEveryHours.coerceIn(1, 23)} * * *"
    }
    val result = LocalScheduler.createCron(
        context,
        MuseSurfaces.WATCH_CHECK_MARKER + watch.id,
        cron,
        "Watch: ${watch.title}"
    )
    if (result is LocalScheduler.ScheduleResult.Ok) {
        MuseSurfaces.updateWatch(context, watch.copy(schedulerJobId = result.job.id))
    }
}
