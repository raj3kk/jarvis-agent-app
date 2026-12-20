package com.jarvis.autonomous.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.agent.ApiKeyConsent239
import com.jarvis.autonomous.agent.GeminiBaat242
import com.jarvis.autonomous.agent.LiveKey232
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.service.JarvisForegroundService

/**
 * 2.4.2 P0 — pehli screen par saaf Gemini key khana.
 * Jad: key khana AI Brain settings me chhupa tha aur save
 * par Live start trigger hi nahi tha, isliye "key hai
 * fir bhi Gemini bolti nahi".
 *
 * Save safal (consent + vault readback sach) par turant:
 * liveModeEnabled=true + service ACTION_START_LIVE
 * extra "key_greeting"=true — setupComplete par Gemini
 * Achernar awaaz me salaam bolegi (shown=spoken
 * transcript se). Key value kabhi show/log/copy nahi:
 * khana hamesha khaali shuru hota hai, save ke baad
 * saaf ho jata hai, sach line sirf hai/nahi bolti hai.
 */
@Composable
fun GeminiKeyCard242(prefs: JarvisPreferences) {
    val context = LocalContext.current
    var keyText by remember { mutableStateOf("") }
    var dikhao by remember { mutableStateOf(false) }
    // Checker M5: consent har nayi key par khud tick —
    // purani key lagi hona consent saboot nahi.
    var keyConsent by remember { mutableStateOf(false) }
    var keyLagi by remember {
        mutableStateOf(prefs.apiKey.isNotBlank())
    }
    var status by remember { mutableStateOf("") }

    // Checker M1: khana dikhna phone-test pass nahi —
    // key khana dikha haath tick hi rahega, khud tick nahi.

    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        colors = CardDefaults.cardColors(
            containerColor = JarvisTheme.Cream
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                GeminiBaat242.keyKhanaLabel(),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Key dalte hi Gemini Live bolegi bhai — " +
                    "baat ab Gemini se hogi.",
                fontSize = 12.sp
            )
            Text(
                GeminiBaat242.keySachLine(keyLagi),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            ApiKeyConsent239.chetaavniLines().forEach { line ->
                Text("• $line", fontSize = 12.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = keyConsent,
                    onCheckedChange = { keyConsent = it }
                )
                Text(
                    ApiKeyConsent239.consentLabel(),
                    fontSize = 12.sp
                )
            }
            if (!ApiKeyConsent239.saveChale(keyConsent)) {
                Text(ApiKeyConsent239.rokLine(), fontSize = 12.sp)
            }
            OutlinedTextField(
                value = keyText,
                onValueChange = { keyText = it },
                label = { Text(GeminiBaat242.keyKhanaLabel()) },
                placeholder = {
                    Text("Key yahan paste karo…")
                },
                visualTransformation = if (dikhao)
                    VisualTransformation.None
                else PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { dikhao = !dikhao }) {
                    Text(if (dikhao) "Key chhupao" else "Key dikhao")
                }
                Button(
                    enabled = keyText.isNotBlank() &&
                        ApiKeyConsent239.saveChale(keyConsent),
                    onClick = {
                        val likhi = keyText.trim()
                        // Consent/rok ka faisla ek jagah
                        // (GeminiBaat242); readback save ke
                        // baad hi sach hota hai.
                        if (GeminiBaat242.saveKeBaadAction(
                                fieldBlank = likhi.isBlank(),
                                consentDiya = keyConsent,
                                readbackOk = true,
                            ) != GeminiBaat242.SaveAction
                                .LIVE_GREETING_START
                        ) {
                            status = ApiKeyConsent239.rokLine()
                            return@Button
                        }
                        prefs.apiKey = likhi
                        val saveAction = GeminiBaat242
                            .saveKeBaadAction(
                                fieldBlank = false,
                                consentDiya = keyConsent,
                                readbackOk = LiveKey232.saveOk(
                                    likhi, prefs.apiKey),
                            )
                        if (saveAction != GeminiBaat242.SaveAction
                                .LIVE_GREETING_START
                        ) {
                            status = LiveKey232.saveFailLine()
                            return@Button
                        }
                        keyText = ""
                        keyConsent = false
                        dikhao = false
                        keyLagi = true
                        // Checker B1: provider user ka chat
                        // chunav hai, Live ka gate nahi
                        // (LiveKey232) — override kabhi nahi.
                        prefs.liveModeEnabled = true
                        status = GeminiBaat242.saveSafalLine()
                        PhoneTest242.signal(context, "key_dala")
                        val liveIntent = Intent(
                            context,
                            JarvisForegroundService::class.java
                        ).apply {
                            action = JarvisForegroundService
                                .ACTION_START_LIVE
                            putExtra("key_greeting", true)
                        }
                        // Checker B2: background se FGS
                        // start par Android rok sakta hai —
                        // crash kabhi nahi, sach line hamesha.
                        val liveShuru = runCatching {
                            if (Build.VERSION.SDK_INT >=
                                Build.VERSION_CODES.O
                            ) {
                                context.startForegroundService(
                                    liveIntent)
                            } else {
                                context.startService(liveIntent)
                            }
                        }.isSuccess
                        if (!liveShuru) {
                            status = GeminiBaat242
                                .liveStartFailLine()
                            com.jarvis.autonomous.data
                                .JarvisStateRepository
                                .addChatMessage(
                                    "Jarvis",
                                    GeminiBaat242
                                        .liveStartFailLine())
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisTheme.Primary
                    )
                ) {
                    Text(
                        "Save karo — Gemini bolegi",
                        color = JarvisTheme.OnDark
                    )
                }
            }
            if (status.isNotBlank()) {
                Text(
                    status,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
