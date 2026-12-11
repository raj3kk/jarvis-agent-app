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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.data.AppUpdateClient
import com.jarvis.autonomous.data.AppUpdatePolicy
import com.jarvis.autonomous.data.JarvisPreferences
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.77.0-PRO (vc142) — self-update prompt/card (CEO blocker 4).
 * Auto mode (MainActivity): 6 ghante me ek baar hub check; update
 * ho to prompt, "Baad me" us version ko chup kar deta hai — lekin
 * min-version (force) par prompt har baar aata hai. Manual mode
 * (Jarvis Home): button se kabhi bhi check. Download ke baad
 * SHA-256 verify hota hai, phir install tumhare confirm par,
 * purane version ke upar. Kill-switch par offer hi nahi hota,
 * sirf wajah dikhti hai (manual check par).
 */
@Composable
fun AppUpdateCard(prefs: JarvisPreferences, autoCheck: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf<AppUpdatePolicy.Check?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var readyFile by remember { mutableStateOf<File?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    var manualResult by remember { mutableStateOf("") }

    fun runCheck(manual: Boolean) {
        if (busy) return
        busy = true
        if (manual) manualResult = "Update check ho raha hai…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                AppUpdateClient.check(BuildConfig.VERSION_CODE)
            }
            busy = false
            prefs.updateLastCheckMs = System.currentTimeMillis()
            when (result) {
                is AppUpdateClient.CheckResult.Ok -> {
                    check = result.check
                    dismissed = false
                    if (manual) {
                        manualResult = when {
                            AppUpdatePolicy.shouldOffer(
                                result.check, BuildConfig.VERSION_CODE
                            ) -> ""
                            result.check.updateBlocked ->
                                AppUpdatePolicy.blockedNote(result.check)
                            else ->
                                "Jarvis up-to-date hai ✅ (${BuildConfig.VERSION_NAME})"
                        }
                    }
                }
                is AppUpdateClient.CheckResult.Err -> {
                    if (manual) manualResult = result.hinglish
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (autoCheck) {
            val due = System.currentTimeMillis() - prefs.updateLastCheckMs >
                6 * 60 * 60 * 1000L
            if (due) runCheck(manual = false)
        }
    }

    val currentCheck = check
    val offer = currentCheck != null &&
        AppUpdatePolicy.shouldOffer(currentCheck, BuildConfig.VERSION_CODE)
    val force = currentCheck != null &&
        AppUpdatePolicy.isForce(currentCheck, BuildConfig.VERSION_CODE)
    val latest = currentCheck?.latest
    val silenced = !force && latest != null &&
        prefs.updateDismissedVersionCode == latest.versionCode

    if (!offer || dismissed || silenced || latest == null || currentCheck == null) {
        if (!autoCheck) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Jarvis update",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Abhi ka version: ${BuildConfig.VERSION_NAME} (vc ${BuildConfig.VERSION_CODE}). " +
                            "Naya version purane ke upar install hota hai — uninstall kabhi mat karna.",
                        fontSize = 12.sp
                    )
                    if (manualResult.isNotBlank()) {
                        Text(manualResult, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        enabled = !busy,
                        onClick = { runCheck(manual = true) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisTheme.Primary
                        )
                    ) { Text("Update check karo", color = JarvisTheme.OnDark) }
                }
            }
        }
        return
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(if (autoCheck) 12.dp else 0.dp),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                AppUpdatePolicy.promptTitle(currentCheck),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            if (force) {
                Text(
                    "Tumhara version bahut purana ho gaya hai — sahi chalne ke liye ye update zaroori hai.",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                "Size: ${latest.sizeLabel}. ${currentCheck.installNote}",
                fontSize = 12.sp
            )
            latest.changelog.take(5).forEach { line ->
                Text("• $line", fontSize = 12.sp)
            }
            if (currentCheck.rollbackNote.isNotBlank()) {
                Text(currentCheck.rollbackNote, fontSize = 12.sp)
            }
            if (status.isNotBlank()) {
                Text(status, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (readyFile == null) {
                    Button(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            status = "Download ho raha hai…"
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    AppUpdateClient.download(context, latest) { done, total ->
                                        progress = if (total > 0) {
                                            (done.toFloat() / total).coerceIn(0f, 1f)
                                        } else {
                                            null
                                        }
                                    }
                                }
                                busy = false
                                progress = null
                                when (result) {
                                    is AppUpdateClient.DownloadResult.Ready -> {
                                        readyFile = result.file
                                        status =
                                            "Download ho gaya aur file check bhi pass ✅ — ab install karo."
                                    }
                                    is AppUpdateClient.DownloadResult.Err ->
                                        status = result.hinglish
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisTheme.Primary
                        )
                    ) { Text("Download karo", color = JarvisTheme.OnDark) }
                } else {
                    Button(
                        enabled = !busy,
                        onClick = {
                            val file = readyFile ?: return@Button
                            if (!AppUpdateClient.canInstall(context)) {
                                status =
                                    "Pehle Android ko bolo ki Jarvis update install kar sakta hai — settings khul rahi hai, wahan allow karke wapas aao."
                                runCatching {
                                    context.startActivity(
                                        AppUpdateClient.installPermissionIntent(context)
                                    )
                                }
                            } else {
                                status =
                                    "Installer khul raha hai — wahan Install dabao. Purane ke upar lagega, data bacha rahega."
                                runCatching {
                                    context.startActivity(
                                        AppUpdateClient.installIntent(context, file)
                                    )
                                }.onFailure {
                                    status =
                                        "Installer nahi khula — dobara \"Install karo\" dabao."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisTheme.Primary
                        )
                    ) { Text("Install karo", color = JarvisTheme.OnDark) }
                }
                if (!force) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            prefs.updateDismissedVersionCode = latest.versionCode
                            dismissed = true
                        }
                    ) { Text("Baad me") }
                }
            }
        }
    }
}
