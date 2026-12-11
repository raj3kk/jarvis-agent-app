package com.jarvis.autonomous.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.shizuku.ExtraGrantVerifyPolicy
import com.jarvis.autonomous.shizuku.ShizukuGuard
import com.jarvis.autonomous.shizuku.ShizukuManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 1.25.0 (Shizuku): the one-tap card on the Permissions screen.
 *
 * Honest framing, right in the UI: Shizuku is a SEPARATE app (already
 * on the user's phone) — it is NOT inside Jarvis and cannot be. This
 * card only binds to it so Jarvis can enable its own Accessibility
 * service + battery whitelist itself, once, instead of the user
 * tapping through Settings. If Shizuku is not running or not
 * authorized, the card says so and the manual cards above/below keep
 * working — nothing here replaces them.
 *
 * @param onApplied called after a protection run finishes, so the
 * parent screen can re-read the permission states (the Accessibility
 * card above flips to GRANTED when the shell run enabled it).
 *
 * 1.28.0 (Batch 8 — Shizuku Always-On guard, spec §3): the card
 * also shows the guard switch (default ON — turning it OFF stops
 * all re-enables), the visible re-enable note, the "Guard paused"
 * state, and the "Extra grants" group (P-09/P-10, listed separately
 * so a failure there never blocks the core steps).
 */
@Composable
fun ShizukuCard(onApplied: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ShizukuManager.state.collectAsState()
    var running by remember { mutableStateOf(false) }
    var lastSteps by remember { mutableStateOf<List<ShizukuManager.ProtectionStep>?>(null) }
    var lastError by remember { mutableStateOf<String?>(null) }
    // Guard state — all declared above every callback that uses
    // them (declaration order). The guard check is app-side only
    // (no shell), so recomputing it on state/run changes is cheap.
    val prefs = remember { JarvisPreferences(context) }
    var guardEnabled by remember { mutableStateOf(prefs.shizukuGuardEnabled) }
    var guardPausedUntil by remember { mutableStateOf(prefs.guardPausedUntilMs) }
    var guardLastReapply by remember { mutableStateOf(prefs.guardLastReapplyMs) }
    val guardCheck = remember(state, guardEnabled, guardPausedUntil, guardLastReapply, lastSteps) {
        ShizukuGuard.checkAppSide(context, prefs.guardPausedUntilMs)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Ink),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Shizuku — Accessibility khud ON karo (ek baar)",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = JarvisTheme.OnDark
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Shizuku ek alag app hai (aapke phone me pehle se hai) — Jarvis usse judkar apni Accessibility + battery whitelist khud ON kar leta hai. Shizuku Jarvis ke andar nahi hota; uska server har reboot ke baad dobara start karna padta hai (wireless debugging se).",
                fontSize = 12.sp,
                color = JarvisTheme.Border
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Notification listener se Jarvis notification padh sakta hai — content phone par hi rehta hai, kabhi upload nahi hota.",
                fontSize = 12.sp,
                color = JarvisTheme.Border
            )
            Spacer(modifier = Modifier.height(10.dp))
            // ---- Accessibility guard (1.28.0, Batch 8, §3.3) ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Accessibility guard — band ho jaye to dobara ON karo",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.OnDark,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = guardEnabled,
                    onCheckedChange = { on ->
                        guardEnabled = on
                        prefs.shizukuGuardEnabled = on
                        // OFF = guard kabhi dobara ON nahi karega
                        // (one-tap button aur manual cards chalte
                        // rahenge).
                    }
                )
            }
            if (guardPausedUntil > System.currentTimeMillis()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = ShizukuGuard.GUARD_PAUSED_NOTE,
                    fontSize = 12.sp,
                    color = JarvisTheme.Executing
                )
            }
            if (guardLastReapply > 0L) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = ShizukuGuard.GUARD_REENABLE_NOTE + " (" +
                        SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                            .format(Date(guardLastReapply)) + ")",
                    fontSize = 12.sp,
                    color = JarvisTheme.Success
                )
            }
            when (guardCheck.state) {
                ShizukuGuard.GuardState.SETTING_OFF -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Accessibility OFF hai — Guard do tick (lagbhag 30 min) ke baad dobara ON karega, ya neeche wala button dabao.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Executing
                    )
                }
                ShizukuGuard.GuardState.SERVICE_ABSENT -> {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Accessibility ON hai, lekin service chal nahi rahi — phone restart karke dekho.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Executing
                    )
                }
                else -> Unit
            }
            Spacer(modifier = Modifier.height(6.dp))
            when (val s = state) {
                is ShizukuManager.ShizukuState.NotInstalled -> {
                    Text(
                        text = "Shizuku installed nahi hai.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Executing
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { openPlayStore(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text(
                            text = "Shizuku install karo",
                            color = JarvisTheme.OnDark,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                is ShizukuManager.ShizukuState.ServerNotRunning -> {
                    Text(
                        text = "Shizuku server band hai. Shizuku app kholo → Start karo (wireless debugging). Har reboot ke baad dobara start karna padta hai.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Executing
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { openShizukuApp(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisTheme.Primary
                            )
                        ) {
                            Text(
                                text = "Shizuku kholo",
                                color = JarvisTheme.OnDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(onClick = { ShizukuManager.refreshState() }) {
                            Text(
                                text = "Dobara check karo",
                                color = JarvisTheme.Primary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                is ShizukuManager.ShizukuState.Unsupported -> {
                    Text(
                        text = "Shizuku bahut purana hai (v${s.version}) — v11+ chahiye. Shizuku update karo.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Executing
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { openShizukuApp(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisTheme.Primary)
                    ) {
                        Text(
                            text = "Shizuku kholo",
                            color = JarvisTheme.OnDark,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                is ShizukuManager.ShizukuState.NeedsPermission -> {
                    if (s.permanentlyDenied) {
                        Text(
                            text = "Permission 'don't ask again' ke saath deny hui hai. Shizuku app kholo → Authorized apps → Jarvis ko allow karo.",
                            fontSize = 12.sp,
                            color = JarvisTheme.Executing
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = { openShizukuApp(context) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisTheme.Primary
                            )
                        ) {
                            Text(
                                text = "Shizuku kholo",
                                color = JarvisTheme.OnDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Text(
                            text = "Shizuku se judne ki permission do — ek baar allow karo, phir Jarvis khud kaam karega.",
                            fontSize = 12.sp,
                            color = JarvisTheme.Border
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            onClick = {
                                scope.launch { ShizukuManager.requestPermission() }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisTheme.Primary
                            )
                        ) {
                            Text(
                                text = "Shizuku permission do",
                                color = JarvisTheme.OnDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                is ShizukuManager.ShizukuState.Ready -> {
                    Text(
                        text = "Shizuku ready ✓ — " +
                            (if (s.uid == 0) "root (UID 0)" else "shell (UID 2000)") +
                            ", server v${s.version}.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Success
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                scope.launch {
                                    running = true
                                    lastError = null
                                    lastSteps = null
                                    val steps = runCatching {
                                        ShizukuManager.applyProtections(context)
                                    }.getOrElse {
                                        lastError = it.message ?: it.javaClass.simpleName
                                        null
                                    }
                                    lastSteps = steps
                                    running = false
                                    guardPausedUntil = prefs.guardPausedUntilMs
                                    guardLastReapply = prefs.guardLastReapplyMs
                                    if (steps != null) onApplied()
                                }
                            },
                            enabled = !running,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisTheme.Primary
                            )
                        ) {
                            Text(
                                text = if (running) {
                                    "Shizuku se ON kar raha hoon…"
                                } else {
                                    "Shizuku se Accessibility ON karo"
                                },
                                color = JarvisTheme.OnDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (running) {
                            Spacer(modifier = Modifier.width(10.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = JarvisTheme.Primary,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }
            lastError?.let { error ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "✗ $error",
                    fontSize = 12.sp,
                    color = JarvisTheme.Executing
                )
            }
            lastSteps?.let { steps ->
                Spacer(modifier = Modifier.height(8.dp))
                // Core steps first; "Extra grants" (P-09/P-10) listed
                // separately, so a failure there never blocks the core.
                val coreSteps = steps.filter { it.group != "extra" }
                val extraSteps = steps.filter { it.group == "extra" }
                for (step in coreSteps) {
                    ProtectionStepLine(step)
                }
                if (extraSteps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Extra grants",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = JarvisTheme.OnDark
                    )
                    for (step in extraSteps) {
                        ProtectionStepLine(step)
                    }
                }
                // 1.36.15: when an Extra grant failed, the shell
                // path did not land — show the official Settings
                // button for that grant (the path that always
                // works on Vivo), so the user is never stuck on a
                // bare ✗. After allowing in Settings, the main
                // button above re-verifies.
                val fallbacks = steps
                    .mapNotNull {
                        ExtraGrantVerifyPolicy.fallbackFor(it.title, it.ok)
                    }.distinct()
                if (fallbacks.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Shizuku se grant nahi hua — Settings se ek baar allow karo, phir upar wala button dobara dabao.",
                        fontSize = 12.sp,
                        color = JarvisTheme.Executing
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    for (fb in fallbacks) {
                        val (label, intent) = when (fb) {
                            ExtraGrantVerifyPolicy.FallbackAction.USAGE_ACCESS_SETTINGS ->
                                "Settings me Usage access do" to Intent(
                                    Settings.ACTION_USAGE_ACCESS_SETTINGS
                                )
                            ExtraGrantVerifyPolicy.FallbackAction.MANAGE_WRITE_SETTINGS ->
                                "Settings me Modify system settings do" to Intent(
                                    Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                    Uri.parse("package:${context.packageName}")
                                )
                        }
                        Button(
                            onClick = {
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisTheme.Primary
                            )
                        ) {
                            Text(
                                text = label,
                                color = JarvisTheme.OnDark,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Vivo par aur bhi (ye aapke taps hain — Shizuku se nahi hote): Settings → Battery → Background power consumption management → Jarvis → allow; Settings me Autostart → Jarvis ON; recents me Jarvis card ko lock karo. Force Stop ko koi nahi rok sakta — uske baad Jarvis khud kholna padta hai.",
                fontSize = 12.sp,
                color = JarvisTheme.Border
            )
        }
    }
}

@Composable
private fun ProtectionStepLine(step: ShizukuManager.ProtectionStep) {
    Text(
        text = (if (step.ok) "✓ " else "✗ ") + step.title +
            " — " + step.detail,
        fontSize = 12.sp,
        color = if (step.ok) JarvisTheme.Success else JarvisTheme.Executing
    )
    Spacer(modifier = Modifier.height(2.dp))
}

private fun openShizukuApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(
        ShizukuManager.SHIZUKU_PACKAGE
    )
    if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(launch) }.isSuccess) return
    }
    openPlayStore(context)
}

private fun openPlayStore(context: Context) {
    val market = Intent(
        Intent.ACTION_VIEW,
        Uri.parse("market://details?id=${ShizukuManager.SHIZUKU_PACKAGE}")
    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    if (runCatching { context.startActivity(market) }.isSuccess) return
    val web = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(ShizukuManager.SHIZUKU_PLAY_STORE_URL)
    ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    runCatching { context.startActivity(web) }
}
