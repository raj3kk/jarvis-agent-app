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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.live.LiveState
import com.jarvis.autonomous.live.LiveStreamConfig
import com.jarvis.autonomous.live.LiveStreamCoordinator
import com.jarvis.autonomous.live.LiveStreamKeyStore
import kotlinx.coroutines.delay

/**
 * 1.37.0 (YouTube Live v1) — the streaming Live tab (tab 14).
 * This is the LIVE STREAM control panel — NOT the "liveTab" in
 * BrowserScreen.kt (that is a live *browser* tab).
 *
 * The screen itself shows nothing of the stream (no GL preview
 * in v1): it controls the stream and reports its status. What
 * goes live is the phone screen — the user switches to the
 * Browser tab (5) to show Jarvis's browser.
 *
 * Going live needs the user's explicit per-session approval:
 * Go Live -> confirm gate (this dialog) -> system screen-
 * capture consent -> service starts. The tab never starts a
 * public live on its own, and the stream key is never shown,
 * logged or spoken — the key field is write-only (it is never
 * pre-filled from storage).
 */
@Composable
fun LiveScreen() {
    val context = LocalContext.current
    val status by LiveStreamCoordinator.status.collectAsState()
    var settings by remember { mutableStateOf(LiveStreamCoordinator.loadSettings(context)) }
    var keyInput by remember { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(LiveStreamKeyStore.has(context)) }
    var showConfirm by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    // Live elapsed ticker (1 s) — only while live.
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status.state) {
        if (status.state == LiveState.LIVE) {
            while (true) {
                delay(1000)
                nowMs = System.currentTimeMillis()
            }
        }
    }

    val isBusy = status.state == LiveState.LIVE ||
        status.state == LiveState.PREPARING ||
        status.state == LiveState.RECONNECTING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Jarvis LIVE — YouTube",
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF3B2F2A)
        )
        Text(
            text = "Jarvis ki screen YouTube par live jati hai. " +
                "Browser tab kholo — jo screen par dikhega, wahi live jayega.",
            fontSize = 13.sp,
            color = Color(0xFF8A7A70)
        )

        // ---- Status card ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1DC))
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = when (status.state) {
                        LiveState.IDLE -> "Band hai"
                        LiveState.PREPARING -> "Taiyaar ho raha hai…"
                        LiveState.LIVE -> "● LIVE"
                        LiveState.RECONNECTING -> "Dobara jud raha hai…"
                        LiveState.ERROR -> "Error"
                    },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (status.state == LiveState.LIVE) Color(0xFFC62828)
                    else Color(0xFF3B2F2A)
                )
                Text(
                    text = LiveStreamConfig.describe(status, nowMs),
                    fontSize = 13.sp,
                    color = Color(0xFF3B2F2A)
                )
                if (!status.lastError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = status.lastError,
                        fontSize = 13.sp,
                        color = Color(0xFFC62828)
                    )
                }
            }
        }

        // ---- Go Live / Stop ----
        if (isBusy) {
            Button(
                onClick = {
                    LiveStreamCoordinator.stopLive(context)
                    message = "Live band ho raha hai…"
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8A7A70))
            ) { Text("Stop Live") }
        } else {
            Button(
                onClick = {
                    if (!keySaved) {
                        message = "Pehle stream key daalo (neeche Settings me)."
                    } else {
                        showConfirm = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
            ) { Text("Go Live") }
        }

        message?.let {
            Text(text = it, fontSize = 13.sp, color = Color(0xFF3B2F2A))
        }

        // ---- Settings ----
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFFFF))
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Settings",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF3B2F2A)
                )
                Text(
                    text = if (keySaved) "Stream key save hai (encrypted). Key kabhi dikhayi nahi jati."
                    else "Stream key abhi save nahi hai.",
                    fontSize = 13.sp,
                    color = Color(0xFF8A7A70)
                )
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text("YouTube stream key") },
                    placeholder = { Text("YouTube Studio → Go Live → Stream key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (keyInput.isBlank()) {
                                message = "Key khaali hai — pehle key daalo."
                            } else {
                                LiveStreamKeyStore.put(context, keyInput)
                                keyInput = ""
                                keySaved = true
                                message = "Key save ho gayi (encrypted)."
                            }
                        }
                    ) { Text("Key Save Karo") }
                    if (keySaved) {
                        OutlinedButton(
                            onClick = {
                                LiveStreamKeyStore.clear(context)
                                keySaved = false
                                message = "Key hata di gayi."
                            }
                        ) { Text("Key Hatao") }
                    }
                }
                Text(
                    text = "Key kabhi log nahi hoti, boli nahi jati, aur kisi ko dikhayi nahi jati. " +
                        "Sirf tum ek baar daalte ho — phir har Go Live par wahi key use hoti hai.",
                    fontSize = 12.sp,
                    color = Color(0xFF8A7A70)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "1080p (default 720p)",
                        fontSize = 13.sp,
                        color = Color(0xFF3B2F2A)
                    )
                    Switch(
                        checked = settings.use1080p,
                        onCheckedChange = { checked ->
                            settings = settings.copy(use1080p = checked)
                            LiveStreamCoordinator.saveSettings(context, settings)
                        }
                    )
                }
                Text(
                    text = "720p default hai (battery/thermal sane). 1080p sirf YouTube-only " +
                        "live ke liye — zyada battery aur garam phone.",
                    fontSize = 12.sp,
                    color = Color(0xFF8A7A70)
                )
            }
        }

        // ---- How it works ----
        Text(
            text = "Kaise kaam karta hai:\n" +
                "1. Go Live dabao → confirm karo → screen-capture ki permission do.\n" +
                "2. Browser tab (5) kholo — jo screen par dikhega wahi live jayega.\n" +
                "3. Landscape me phone ghumao to 720p view sahi rahega.\n" +
                "4. Jarvis jo bolega, wahi awaaz stream me jayegi. " +
                "Live-mode (Gemini Live) ki awaaz v1 me stream me nahi aati.\n" +
                "5. Network tutne par khud dobara judta hai (10 koshish tak).",
            fontSize = 12.sp,
            color = Color(0xFF8A7A70)
        )
    }

    // ---- Confirm gate (per-session approval) ----
    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("YouTube par LIVE jao?") },
            text = {
                Text(
                    "Ye PUBLIC live hoga — screen par jo kuch dikh raha hai " +
                        "(browser, chats, notifications) sab YouTube par dikhega. " +
                        "Resolution: ${settings.width}x${settings.height}. " +
                        "Rokne ke liye Stop Live dabao ya notification se Stop karo."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirm = false
                        when (LiveStreamCoordinator.requestGoLive(context, settings)) {
                            LiveStreamCoordinator.GoLiveCheck.Ready -> {
                                message = "Screen-capture ki permission maangi ja rahi hai…"
                            }
                            LiveStreamCoordinator.GoLiveCheck.NoKey -> {
                                message = "Stream key nahi hai — pehle key daalo."
                            }
                            LiveStreamCoordinator.GoLiveCheck.AlreadyLive -> {
                                message = "Live pehle se chal raha hai."
                            }
                            LiveStreamCoordinator.GoLiveCheck.NoLauncher -> {
                                message = "Live abhi taiyaar nahi — app dobara kholo."
                            }
                        }
                    }
                ) { Text("Haan, Go Live") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
