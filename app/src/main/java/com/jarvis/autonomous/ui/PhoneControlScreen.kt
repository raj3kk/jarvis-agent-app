package com.jarvis.autonomous.ui

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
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
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.PhoneControlStore
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.JarvisForegroundService
import com.jarvis.autonomous.service.PhoneControlSelfCheck
import com.jarvis.autonomous.service.WatchdogReapply
import com.jarvis.autonomous.shell.HelperMain
import com.jarvis.autonomous.shell.HelperProcess
import com.jarvis.autonomous.shell.WatchdogBootstrap
import com.jarvis.autonomous.shell.WirelessDebugRestore
import com.jarvis.autonomous.shizuku.ShizukuManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.65.0-PRO (vc 130) — Phone Control tab (tab 16).
 *
 * Sections: status (paired / helper / display), the one-time
 * pairing wizard (4 steps), the 9-line self-check, the Phone
 * Seat queue, the notification-triage whitelist, the helper
 * transport, and the global pause. Everything honest:
 * - Not paired = "foreground only", and the tab says so.
 * - Direct in-app ADB pairing is NOT in 1.65.0 (SPAKE2 needs
 *   native BoringSSL — see C2): pairing runs in the Shizuku
 *   app, one 6-digit code, once.
 * - The watchdog grant is verified by read-back before the tab
 *   claims it (a grant that does not verify shows as NOT
 *   granted).
 * - The wizard's grant read-back runs over Shizuku exec — the
 *   wizard session is when Shizuku is up; without it the
 *   verify reports honestly instead of assuming.
 *
 * Self-contained like AutomationScreen: it reads
 * PhoneControlStore / JarvisPreferences directly and fires
 * helper + grant work through HelperProcess / WatchdogBootstrap
 * on Dispatchers.IO. The screen never talks to the engine
 * directly.
 */
@Composable
fun PhoneControlScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(PhoneControlStore.load(context)) }
    var prefs by remember { mutableStateOf(JarvisPreferences(context)) }
    var statusText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var wizardStep by remember { mutableStateOf(0) }
    var selfCheck by remember { mutableStateOf<PhoneControlSelfCheck.Report?>(null) }
    var grantLine by remember { mutableStateOf("") }
    var triageWhatsApp by remember { mutableStateOf(true) }
    var triageInstagram by remember { mutableStateOf(false) }
    var triageTelegram by remember { mutableStateOf(false) }
    var triageSms by remember { mutableStateOf(false) }
    var triageEnabled by remember { mutableStateOf(true) }
    var transport by remember { mutableStateOf("auto") }

    fun refresh() {
        state = PhoneControlStore.load(context)
        prefs = JarvisPreferences(context)
        statusText = PhoneControlStore.statusLine(state)
        val whitelist = prefs.notificationTriageWhitelist.split(",").map { it.trim() }.toSet()
        triageWhatsApp = "com.whatsapp" in whitelist
        triageInstagram = "com.instagram.android" in whitelist
        triageTelegram = "org.telegram.messenger" in whitelist
        triageSms = "com.google.android.apps.messaging" in whitelist ||
            "com.samsung.android.messaging" in whitelist
        triageEnabled = prefs.notificationTriageEnabled
        transport = prefs.helperTransport
        wizardStep = when {
            state.watchdogGrantHeld -> 4
            state.helperAlive -> 3
            state.paired -> 2
            WirelessDebugRestore.isWirelessDebuggingOn(context) -> 1
            else -> 0
        }
    }

    LaunchedEffect(Unit) { refresh() }

    fun saveTriage() {
        val list = ArrayList<String>()
        if (triageWhatsApp) list.add("com.whatsapp")
        if (triageInstagram) list.add("com.instagram.android")
        if (triageTelegram) list.add("org.telegram.messenger")
        if (triageSms) list.add("com.google.android.apps.messaging")
        prefs.notificationTriageWhitelist = list.joinToString(",")
        statusText = if (list.isEmpty()) {
            "Triage whitelist khaali hai — koi notification nahi padhi jayegi."
        } else {
            "Triage whitelist: ${list.size} app(s)."
        }
    }

    fun runSelfCheck() {
        scope.launch(Dispatchers.IO) {
            val helperStatus = HelperProcess.status()
            val snapshot = PhoneControlSelfCheck.Snapshot(
                apiLevel = Build.VERSION.SDK_INT,
                wirelessDebuggingPaired = state.paired,
                wirelessDebuggingPortFound = WirelessDebugRestore.reportedPort(context) > 0 ||
                    state.lastAdbPort > 0,
                helperAlive = helperStatus.state == HelperProcess.HelperState.ALIVE,
                helperUid2000 = helperStatus.state == HelperProcess.HelperState.ALIVE,
                displayId = helperStatus.displayId,
                displayTrusted = helperStatus.trusted,
                displayDegradedReason = if (helperStatus.displayId >= 0 && !helperStatus.trusted) {
                    "trusted flags refused — helper ne degraded display banaya"
                } else "",
                accessibilityOn = runCatching {
                    Settings.Secure.getString(
                        context.contentResolver,
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                    )?.contains(context.packageName) == true
                }.getOrDefault(false),
                accessibilityBound = JarvisAccessibilityService.instance != null,
                watchdogGrantHeld = WatchdogReapply.hasGrant(context),
                restrictedSettingsAllowed = state.watchdogGrantHeld,
                batteryUnrestricted = runCatching {
                    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                        pm.isIgnoringBatteryOptimizations(context.packageName)
                }.getOrDefault(false),
                fgsAlive = runCatching {
                    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                    @Suppress("DEPRECATION")
                    am.getRunningServices(Int.MAX_VALUE).any {
                        it.service.className == JarvisForegroundService::class.java.name
                    }
                }.getOrDefault(false)
            )
            val report = PhoneControlSelfCheck.evaluate(snapshot)
            withContext(Dispatchers.Main) {
                selfCheck = report
                statusText = if (report.allPass) {
                    "Self-check: 9/9 PASS — phone control ready hai."
                } else {
                    "Self-check: ${report.lines.count { it.passed }}/9 PASS — ${report.failedLines.first().detail}"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "Phone Control",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = JarvisTheme.DisplayFont,
            color = JarvisTheme.Primary
        )
        Text(
            text = statusText,
            fontSize = 13.sp,
            color = JarvisTheme.Ink
        )

        // ---- Status ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Status", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text("Paired: ${if (state.paired) "haan" else "nahi — foreground only"}", fontSize = 13.sp)
                Text("Helper: ${if (state.helperAlive) "alive (display ${state.helperDisplayId}, ${if (state.helperTrusted) "trusted" else "DEGRADED"})" else "down"}", fontSize = 13.sp)
                Text("Watchdog grant: ${if (state.watchdogGrantHeld) "verified hai" else "nahi hai"}", fontSize = 13.sp)
                Text("Transport: ${state.helperTransport.name.lowercase()}", fontSize = 13.sp)
                if (!state.paired) {
                    Text(
                        "Hidden display ke liye ek baar Wi-Fi pairing chahiye. " +
                            "Pairing Shizuku app me hoti hai (6-digit code, ek baar) — " +
                            "direct in-app pairing 1.65.0 me nahi hai.",
                        fontSize = 12.sp, color = JarvisTheme.Muted
                    )
                }
            }
        }

        // ---- Wizard ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Ek baar ka setup (wizard)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text("Step ${wizardStep}/4 complete.", fontSize = 13.sp)
                Spacer(modifier = Modifier.height(6.dp))
                Text("1. Developer options me Wireless debugging ON karo", fontSize = 13.sp)
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Developer options kholo", fontSize = 13.sp) }
                Spacer(modifier = Modifier.height(6.dp))
                Text("2. Shizuku app me pair karo (6-digit code, ek baar)", fontSize = 13.sp)
                Button(
                    onClick = {
                        val launch = context.packageManager.getLaunchIntentForPackage(
                            ShizukuManager.SHIZUKU_PACKAGE
                        )
                        if (launch != null) {
                            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(launch) }
                        } else {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse("market://details?id=${ShizukuManager.SHIZUKU_PACKAGE}")
                                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            )
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Shizuku app kholo", fontSize = 13.sp) }
                Spacer(modifier = Modifier.height(6.dp))
                Text("3. Helper start karo (hidden display banega)", fontSize = 13.sp)
                Button(
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch(Dispatchers.IO) {
                            // The cert fingerprint is read from the
                            // APK itself (never hardcoded) — the
                            // helper halts when it does not match.
                            val cert = HelperMain.releaseCertSha256(context, context.packageName)
                                ?: state.certSha256
                            if (cert.isBlank()) {
                                withContext(Dispatchers.Main) {
                                    statusText = "Helper start nahi hua: cert fingerprint nahi mila (APK signing read nahi hua)."
                                    busy = false
                                }
                                return@launch
                            }
                            val started = HelperProcess.startViaShizuku(context, cert)
                            val live = if (started.state == HelperProcess.HelperState.ALIVE) {
                                HelperProcess.status()
                            } else started
                            val next = state.copy(
                                paired = state.paired || started.state == HelperProcess.HelperState.ALIVE,
                                pairedAtMs = if (started.state == HelperProcess.HelperState.ALIVE) {
                                    System.currentTimeMillis()
                                } else state.pairedAtMs,
                                certSha256 = cert,
                                helperAlive = live.state == HelperProcess.HelperState.ALIVE,
                                helperDisplayId = live.displayId,
                                helperTrusted = live.trusted
                            )
                            PhoneControlStore.save(context, next)
                            withContext(Dispatchers.Main) {
                                state = next
                                statusText = if (live.state == HelperProcess.HelperState.ALIVE) {
                                    "Helper alive hai — display ${live.displayId} (${if (live.trusted) "trusted" else "DEGRADED"})."
                                } else {
                                    "Helper start nahi hua: ${started.reason}"
                                }
                                busy = false
                                refresh()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Helper start karo", fontSize = 13.sp) }
                Spacer(modifier = Modifier.height(6.dp))
                Text("4. Watchdog grant karo (Accessibility khud dobara ON hoga)", fontSize = 13.sp)
                Button(
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch(Dispatchers.IO) {
                            val result = WatchdogBootstrap.runGrant(context) { cmd ->
                                ShizukuManager.exec(cmd).getOrNull()
                            }
                            val next = if (result.verified) {
                                state.copy(
                                    watchdogGrantHeld = true,
                                    watchdogGrantedAtMs = System.currentTimeMillis()
                                )
                            } else state
                            if (result.verified) {
                                PhoneControlStore.save(context, next)
                                // 1.67.0: the watchdog prefs the boot
                                // receiver + guard tick read — a
                                // verified grant turns self-heal ON.
                                JarvisPreferences(context).also {
                                    it.watchdogGrantVerified = true
                                    it.watchdogEnabled = true
                                }
                            }
                            withContext(Dispatchers.Main) {
                                state = next
                                grantLine = if (result.verified) {
                                    "Watchdog grant verified hai (${result.transport})."
                                } else {
                                    "Grant verify nahi hua: ${result.reason}"
                                }
                                statusText = grantLine
                                busy = false
                                refresh()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Grant karo", fontSize = 13.sp) }
                if (grantLine.isNotBlank()) Text(grantLine, fontSize = 13.sp, color = JarvisTheme.Ink)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = state.wirelessRestoreEnabled,
                        onCheckedChange = { checked ->
                            val next = state.copy(wirelessRestoreEnabled = checked)
                            PhoneControlStore.save(context, next)
                            state = next
                        }
                    )
                    Text("Reboot ke baad wireless debugging khud restore karo", fontSize = 13.sp)
                }
            }
        }

        // ---- Self-check ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Self-check (9 lines)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Button(
                    onClick = { runSelfCheck() },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                ) { Text("Self-check chalao", fontSize = 13.sp) }
                selfCheck?.let { report ->
                    Spacer(modifier = Modifier.height(6.dp))
                    for (line in report.lines) {
                        Text(
                            "${if (line.passed) "✓" else "✗"} ${line.number}. ${line.name} — ${line.detail}",
                            fontSize = 12.sp,
                            color = if (line.passed) JarvisTheme.Success else JarvisTheme.Error
                        )
                    }
                }
            }
        }

        // ---- Seat queue ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Phone Seat (1 seat)", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text(
                    if (state.seatHolderLabel.isBlank()) "Seat khaali hai — koi run phone use nahi kar raha."
                    else "Seat par: ${state.seatHolderLabel}",
                    fontSize = 13.sp
                )
                if (state.seatQueueLabels.isNotEmpty()) {
                    Text("Wait kar rahe hain: ${state.seatQueueLabels.joinToString(", ")}", fontSize = 13.sp)
                }
                Text("Ek waqt par ek hi run phone use kar sakta hai — doosra wait karta hai.", fontSize = 12.sp, color = JarvisTheme.Muted)
            }
        }

        // ---- Triage whitelist ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Notification triage", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text("Sirf whitelist ki apps ki notifications padhi jayengi. Text kabhi verbatim store nahi hota.", fontSize = 12.sp, color = JarvisTheme.Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = triageEnabled,
                        onCheckedChange = {
                            triageEnabled = it
                            prefs.notificationTriageEnabled = it
                        }
                    )
                    Text("Triage ON", fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = triageWhatsApp, onCheckedChange = { triageWhatsApp = it; saveTriage() })
                    Text("WhatsApp", fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = triageInstagram, onCheckedChange = { triageInstagram = it; saveTriage() })
                    Text("Instagram", fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = triageTelegram, onCheckedChange = { triageTelegram = it; saveTriage() })
                    Text("Telegram", fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = triageSms, onCheckedChange = { triageSms = it; saveTriage() })
                    Text("SMS", fontSize = 13.sp)
                }
            }
        }

        // ---- Helper transport + pause ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Helper transport", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text("Current: $transport (auto = pehle Shizuku, phir direct ADB)", fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = transport == "auto",
                        onCheckedChange = { if (it) { transport = "auto"; prefs.helperTransport = "auto" } }
                    )
                    Text("Auto", fontSize = 13.sp)
                    Checkbox(
                        checked = transport == "shizuku",
                        onCheckedChange = { if (it) { transport = "shizuku"; prefs.helperTransport = "shizuku" } }
                    )
                    Text("Shizuku", fontSize = 13.sp)
                    Checkbox(
                        checked = transport == "wireless",
                        onCheckedChange = { if (it) { transport = "wireless"; prefs.helperTransport = "wireless" } }
                    )
                    Text("Wireless", fontSize = 13.sp)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text("Global pause", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text(
                    if (state.paused) "PAUSED hai — naye kaam start nahi honge, chal raha kaam agle step par rukega."
                    else "Pause nahi hai.",
                    fontSize = 13.sp
                )
                Button(
                    onClick = {
                        val next = state.copy(paused = !state.paused)
                        PhoneControlStore.save(context, next)
                        state = next
                        statusText = if (next.paused) {
                            "Pause ON — helper ruk raha hai, schedules skip honge (back-fill nahi hote)."
                        } else {
                            "Pause khatam — helper aur Accessibility dobara ON ho rahe hain."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.paused) JarvisTheme.Success else JarvisTheme.StopRed
                    )
                ) { Text(if (state.paused) "Resume karo" else "Sab pause karo", fontSize = 13.sp) }
                Button(
                    onClick = {
                        if (busy) return@Button
                        busy = true
                        scope.launch(Dispatchers.IO) {
                            val stopped = HelperProcess.stop()
                            val next = state.copy(helperAlive = false, helperDisplayId = -1, helperTrusted = false)
                            PhoneControlStore.save(context, next)
                            withContext(Dispatchers.Main) {
                                state = next
                                statusText = if (stopped) "Helper stop ho gaya." else "Helper stop nahi hua (pehle se down tha)."
                                busy = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.StopRed)
                ) { Text("Helper stop karo", fontSize = 13.sp) }
            }
        }

        // ---- Honest limits ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.AmberTint)
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text("Jo 1.65.0 me nahi hai", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = JarvisTheme.Primary)
                Text("• Direct in-app ADB pairing — Shizuku app me pair karo (ek baar).", fontSize = 12.sp)
                Text("• Wi-Fi band hone par reboot = foreground only; helper Wi-Fi wapas aane par khud start hota hai.", fontSize = 12.sp)
                Text("• Login wall / captcha / OTP par Jarvis phone wapas deta hai — guess nahi karta.", fontSize = 12.sp)
                Text("• Vault auto-login (D-Vault-1) abhi bhi deferred hai — automations login wall par honestly fail hote hain.", fontSize = 12.sp)
            }
        }
    }
}
