package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.agent.Battery239
import com.jarvis.autonomous.agent.Battery241
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.CallPower
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.shizuku.ShizukuManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 1.26.0 (power features) — Phone Health card (Memory & Logs, tab 3):
 * the M0 probe (§5.5). It runs P1–P10 on THIS phone through the
 * 1.25.0 Shizuku bridge and shows every result (pass/fail + raw
 * output), so the user can run it and report back.
 *
 * The gate: the 1.64.0 call-audio engine opens ONLY if P2 AND P3
 * pass. P10 (the echo test) is PENDING until a live test call
 * proves it — it runs on a Jarvis-answered call (Calls tab,
 * "Echo test") and only the helper's confirmation passes it; the
 * card says so honestly instead of faking a result.
 */
@Composable
fun PhoneHealthCard(prefs: JarvisPreferences) {
    val scope = rememberCoroutineScope()
    val results by JarvisStateRepository.probeResults.collectAsState()
    val shizukuState by ShizukuManager.state.collectAsState()
    val agentState by JarvisStateRepository.agentState.collectAsState()
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    // Restore the last saved probe run (so the Calls tab can read
    // the gate without re-running the probe).
    LaunchedEffect(Unit) {
        if (JarvisStateRepository.probeResults.value.isEmpty()) {
            val saved = prefs.m0ProbeResultsJson
            if (saved.isNotBlank()) {
                JarvisStateRepository.setProbeResults(CallPower.probeResultsFromJson(saved))
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Phone Health — M0 probe", fontWeight = FontWeight.Bold, fontSize = 14.sp, fontFamily = JarvisTheme.DisplayFont, color = JarvisTheme.Primary)
            Text(
                text = "Ye probe batata hai ki is phone par call-audio tap possible hai ya nahi. " +
                    "P2 + P3 dono PASS hon to 1.64.0 ka audio engine khulta hai. " +
                    "Probe chalane ke liye Shizuku server chahiye (Permissions tab).",
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            // 2.3.9: battery/idle sach — kaam chal raha hai ya
            // idle, poll/fetch ki haalat ek sach line me.
            // Checker minor partial sach: pollChale ka asal
            // poll-gate caller nahi hai, sirf ye sach line hai;
            // userDekhRaha=true isliye kyunki card screen par
            // dikh raha hai tabhi ye line padhi jati hai —
            // idle wali line yahan kabhi nahi dikhegi, ye
            // "idle fetch zero" ka naya saboot nahi hai.
            Text(
                text = Battery239.sachStatus(
                    kaamChalRaha = agentState != AgentRunState.IDLE,
                    userDekhRaha = true),
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            // 2.4.1 14:04 asal naap: BatteryManager sticky
            // intent + Runtime heap, andaza nahi. Card
            // screen par hai tabhi padha jata hai — poll
            // nahi, ek baar ka naap (idle kharch nahi).
            val healthCtx = androidx.compose.ui.platform
                .LocalContext.current
            Text(
                text = run {
                    val bm = healthCtx.getSystemService(
                        android.content.Context.BATTERY_SERVICE)
                        as? android.os.BatteryManager
                    val level = bm?.getIntProperty(
                        android.os.BatteryManager
                            .BATTERY_PROPERTY_CAPACITY) ?: -1
                    val charging = bm?.isCharging ?: false
                    val rt = Runtime.getRuntime()
                    Battery241.naapSachLine(
                        levelPct = level, charging = charging,
                        kaamChalRaha =
                            agentState != AgentRunState.IDLE,
                        heapUsedMb = (rt.totalMemory() -
                            rt.freeMemory()) / 1048576L,
                        heapMaxMb = rt.maxMemory() / 1048576L)
                },
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            // 2.4.6 idle drain naap: pehla sample prefs me,
            // baad me delta sach line. Naya poll nahi.
            Text(
                text = run {
                    val bm2 = healthCtx.getSystemService(
                        android.content.Context.BATTERY_SERVICE)
                        as? android.os.BatteryManager
                    val level2 = bm2?.getIntProperty(
                        android.os.BatteryManager
                            .BATTERY_PROPERTY_CAPACITY) ?: -1
                    val pm2 = healthCtx.getSystemService(
                        android.content.Context.POWER_SERVICE)
                        as? android.os.PowerManager
                    val thermal2 = if (
                        android.os.Build.VERSION.SDK_INT >= 29)
                        pm2?.currentThermalStatus ?: -1
                    else -1
                    val sp = healthCtx.getSharedPreferences(
                        "idle_naap_246",
                        android.content.Context.MODE_PRIVATE)
                    val nowMs = System.currentTimeMillis()
                    var firstLevel = sp.getInt("level", -1)
                    var firstMs = sp.getLong("samay", 0L)
                    // 2.4.8 stamp: charging haalat bhi likho —
                    // charging window ko idle naap mat kaho.
                    val charging248 = bm2?.isCharging == true
                    if (firstLevel < 0 || firstMs == 0L ||
                        nowMs - firstMs > 7L * 24 * 3600_000L) {
                        sp.edit().putInt("level", level2)
                            .putLong("samay", nowMs)
                            .putBoolean("charging", charging248)
                            .apply()
                        // reset-bug sudhaar: naya stamp wahi
                        // vars me, delta purane se nahi chalega.
                        firstLevel = level2
                        firstMs = nowMs
                    }
                    com.jarvis.autonomous.agent.IdleNaap246
                        .deltaLine(
                            firstLevel, firstMs,
                            level2, nowMs, thermal2) +
                        if (charging248 ||
                            sp.getBoolean("charging", false))
                            " (charging window — kul drain, " +
                                "idle alag nahi naapa)"
                        else " (idle naap phone par baki)" 
                },
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            if (prefs.m0ProbeRanAtMs > 0) {
                Text(
                    text = "Last run: " + SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                        .format(Date(prefs.m0ProbeRanAtMs)),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    color = JarvisTheme.Muted
                )
            }
            Button(
                onClick = {
                    scope.launch {
                        running = true
                        message = ""
                        val r = CallPower.runProbes(echoVerified = prefs.callAudioVerified)
                        prefs.m0ProbeResultsJson = CallPower.probeResultsToJson(r)
                        prefs.m0ProbeRanAtMs = System.currentTimeMillis()
                        val gate = CallPower.audioGatePassed(r)
                        prefs.m0AudioGatePassed = gate
                        message = if (gate) {
                            "Gate PASS — P2+P3 dono pass hain. 1.64.0 ka audio engine khul sakta hai. " +
                                "Result mujhe bhej do (screenshot ya Copy)."
                        } else {
                            "Gate pass nahi hua — neeche dekho kaunsi probe fail hui. " +
                                "Result mujhe bhej do (screenshot ya Copy)."
                        }
                        running = false
                    }
                },
                enabled = !running && shizukuState is ShizukuManager.ShizukuState.Ready,
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
            ) {
                Text("Probe chalao", color = JarvisTheme.OnDark, fontSize = 12.sp)
            }
            // 1.36.10 (audit 0031 §3 gap #5): Health Connect jodo
            // — the HEALTH_READ skill needs the Health Connect
            // read permissions. The button raises the same
            // one-shot request the engine raises; MainActivity
            // launches the system permission UI. Grant once, then
            // "meri neend kaisi rahi?" works by voice.
            Button(
                onClick = {
                    JarvisStateRepository.requestPermission(
                        JarvisStateRepository.PermissionKind.HEALTH
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
            ) {
                Text("Health Connect jodo", color = JarvisTheme.OnDark, fontSize = 12.sp)
            }
            Text(
                text = "Neend, steps aur workout poochhne ke liye Health Connect jodo — ek baar allow karo, phir voice se poochho.",
                fontSize = 12.sp,
                color = JarvisTheme.Muted
            )
            if (shizukuState !is ShizukuManager.ShizukuState.Ready) {
                Text(
                    text = "Shizuku ready nahi hai — pehle Shizuku server start karo (Permissions tab, Shizuku card).",
                    fontSize = 12.sp,
                    color = JarvisTheme.Primary
                )
            }
            if (running) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator()
                    Text("Probe chal raha hai… (30–60s lag sakta hai)", fontSize = 12.sp, color = JarvisTheme.Ink)
                }
            }
            if (message.isNotBlank()) {
                Text(message, fontSize = 12.sp, color = JarvisTheme.Success)
            }
            results.forEach { result ->
                val (badge, badgeColor) = when (result.status) {
                    CallPower.ProbeStatus.PASS -> "PASS" to JarvisTheme.Success
                    CallPower.ProbeStatus.FAIL -> "FAIL" to JarvisTheme.Primary
                    CallPower.ProbeStatus.UNKNOWN -> "UNKNOWN" to JarvisTheme.Muted
                    CallPower.ProbeStatus.PENDING -> "PENDING" to JarvisTheme.Muted
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "[$badge]",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                        Text(
                            text = "${result.id} — ${result.title}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = JarvisTheme.Ink
                        )
                    }
                    Text(result.detail, fontSize = 12.sp, color = JarvisTheme.Ink)
                    if (result.raw.isNotBlank()) {
                        Text(
                            text = result.raw.take(500),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = JarvisTheme.Muted
                        )
                    }
                }
            }
        }
    }
}
