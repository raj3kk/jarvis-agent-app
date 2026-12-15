package com.jarvis.autonomous.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.jarvis.autonomous.agent.AiStudioKeyFetcher
import com.jarvis.autonomous.agent.BrainCallback
import com.jarvis.autonomous.agent.BrainLaneProvider
import com.jarvis.autonomous.agent.BrainMode
import com.jarvis.autonomous.agent.BrainOutcome
import com.jarvis.autonomous.agent.BrainRouting
import com.jarvis.autonomous.agent.BrainSdk
import com.jarvis.autonomous.agent.BrainWork
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.JarvisPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 2.0.5-PRO (vc170) — Brain hybrid settings card.
 * Provider choice (Auto/ChatGPT/Gemini/Flow/AI Mode) + mode choice
 * (Login/Guest) user khud chunta hai; login button; loggedIn haalat;
 * AI Studio key khud ban ke set; guest key sach; SDK ke saare kaam
 * (library/section/flowSettings/selfHelp/command/profile/control/
 * file/analyze/gadbadi/killAll) Jarvis ke andar se.
 * Risk/quota/Brain-only label imaandaar saaf.
 */
@Composable
fun BrainSettingsCard(prefs: JarvisPreferences) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var brainOn by remember { mutableStateOf(prefs.brainEnabled) }
    var laneProvider by remember { mutableStateOf(prefs.brainLaneProvider) }
    var brainMode by remember { mutableStateOf(prefs.brainMode) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var commandText by remember { mutableStateOf("") }
    var loggedIn by remember { mutableStateOf(BrainSdk.loggedIn()) }

    fun showOutcome(outcome: BrainOutcome) {
        status = when (outcome) {
            is BrainOutcome.Success -> outcome.text.ifBlank {
                if (outcome.files.isNotEmpty()) {
                    "Taiyaar: " + outcome.files.joinToString { it.fileName }
                } else "Brain se khaali jawab aaya bhai."
            }
            is BrainOutcome.Failure -> outcome.line
        }
        busy = false
        loggedIn = BrainSdk.loggedIn()
    }

    fun runBrain(block: suspend () -> BrainOutcome) {
        if (busy) return
        busy = true
        status = "Brain kaam kar raha hai…"
        scope.launch(Dispatchers.IO) {
            val outcome = runCatching { block() }.getOrElse {
                BrainOutcome.Failure("failed", BrainRouting.errorLine("", it.message ?: ""))
            }
            withContext(Dispatchers.Main) { showOutcome(outcome) }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        status = "File Brain ko bheji ja rahi hai…"
        val provider = if (brainMode == BrainMode.LOGIN) {
            BrainRouting.sdkProvider(BrainWork.FILE, laneProvider)
        } else "aimode"
        BrainSdk.chatWithUris(
            context, provider,
            if (brainMode == BrainMode.LOGIN) "login" else "guest",
            "Is file ka saar batao, mukhya baatein saaf Hinglish me.",
            uris,
            object : BrainCallback {
                override fun onResult(result: Map<String, Any?>) {
                    val parsed = BrainRouting.parseResult(result)
                    scope.launch(Dispatchers.Main) {
                        status = parsed.text.ifBlank { "File ka jawab khaali aaya bhai." }
                        busy = false
                    }
                }
                override fun onError(code: String, wajah: String) {
                    scope.launch(Dispatchers.Main) {
                        status = BrainRouting.errorLine(code, wajah)
                        busy = false
                    }
                }
                override fun onHumanRequired(wajah: String) {
                    scope.launch(Dispatchers.Main) {
                        status = BrainRouting.errorLine("human_required", wajah)
                        busy = false
                    }
                }
            }
        )
    }

    val analyzeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runBrain {
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } ?: return@runBrain BrainOutcome.Failure(
                "bad_request", "File padhi nahi gayi bhai — dusri file chuno."
            )
            BrainSdk.adapter(prefs).analyze(
                "file", bytes, "Is file ka saar aur mukhya baatein batao."
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Brain, bina key (hybrid)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        "Chat/research/image/video/website/code/long-term Brain se; " +
                            "phone ke kaam (executor) tumhari API key se.",
                        fontSize = 12.sp
                    )
                }
                Switch(
                    checked = brainOn,
                    onCheckedChange = {
                        brainOn = it
                        prefs.brainEnabled = it
                        status = if (it) "Brain ON — chat/research/image/video Brain se chalega."
                        else "Brain OFF — sab kaam API key se chalega."
                    }
                )
            }
            Text(
                "Brain SDK v${BrainSdk.version()} Jarvis ke andar hai (alag app nahi). " +
                    "Login haalat: ${if (loggedIn) "login hai ✅" else "login nahi hai — guest chalega"}",
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold
            )
            BrainRouting.brainOnlyLabel(
                prefs.apiKey.isNotBlank(), brainOn, prefs.provider == AiProvider.BRAIN
            )?.let { Text(it, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            Text(
                "Sach seema: muft quota chhota hai (ChatGPT image ~2-3/roz, Flow ~50 credit/roz, " +
                    "watermark aa sakta hai). Automation se account restrict/ban ka risk asal hai — " +
                    "ho sake to alag (dedicated) account use karo. Password/OTP/captcha hamesha " +
                    "tum khud doge.",
                fontSize = 12.sp
            )

            Text("Provider (Auto = sifarish, kuch chunna zaroori nahi):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BrainLaneProvider.entries.forEach { p ->
                    FilterChip(
                        selected = laneProvider == p,
                        onClick = {
                            laneProvider = p
                            prefs.brainLaneProvider = p
                        },
                        label = { Text(p.displayName, fontSize = 12.sp) }
                    )
                }
            }
            Text("Mode (Auto = sifarish):", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BrainMode.entries.forEach { m ->
                    FilterChip(
                        selected = brainMode == m,
                        onClick = {
                            brainMode = m
                            prefs.brainMode = m
                        },
                        label = { Text(m.displayName, fontSize = 12.sp) }
                    )
                }
            }
            Text(
                "Auto me Jarvis kaam dekh kar khud sahi rasta chunta hai aur ek " +
                    "rasta atke to khud dusra chalata hai — aapko kuch chunna ya " +
                    "dekhna nahi padega, sirf jawab milega. Yahan choice sirf " +
                    "pehla pasandeeda hai.",
                fontSize = 12.sp
            )

            Button(
                enabled = !busy,
                onClick = {
                    val activity = context as? Activity
                    if (activity == null) {
                        status = "Login screen nahi khul payi bhai — Jarvis dobara kholo."
                    } else {
                        status = "Brain login screen khul rahi hai — signin khud karo."
                        BrainSdk.login(activity, object : BrainCallback {
                            override fun onResult(result: Map<String, Any?>) {
                                scope.launch(Dispatchers.Main) {
                                    loggedIn = BrainSdk.loggedIn()
                                    status = if (loggedIn) "Brain login ho gaya ✅"
                                    else "Login pura nahi hua bhai — dobara try karo."
                                }
                            }
                            override fun onError(code: String, wajah: String) {
                                scope.launch(Dispatchers.Main) {
                                    status = BrainRouting.errorLine(code, wajah)
                                }
                            }
                            override fun onHumanRequired(wajah: String) {
                                scope.launch(Dispatchers.Main) {
                                    status = BrainRouting.errorLine("human_required", wajah)
                                }
                            }
                        })
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Brain login karo (khud signin)") }

            Button(
                enabled = !busy,
                onClick = {
                    busy = true
                    status = "AI Studio khul raha hai background me — signin hua hoga to " +
                        "key khud ban ke set ho jayegi…"
                    scope.launch(Dispatchers.IO) {
                        val result = AiStudioKeyFetcher(context, prefs).fetchAndSave()
                        withContext(Dispatchers.Main) {
                            status = when (result) {
                                is AiStudioKeyFetcher.Result.Saved -> result.line
                                is AiStudioKeyFetcher.Result.Failed -> result.line
                            }
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("AI Studio se API key khud banao aur set karo") }

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    status = AiStudioKeyFetcher(context, prefs).guestKeyAttempt().let {
                        (it as AiStudioKeyFetcher.Result.Failed).line
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Guest helper se API key try karo") }

            OutlinedButton(
                enabled = !busy,
                onClick = {
                    runBrain {
                        BrainSdk.adapter(prefs).run(
                            BrainWork.CHAT, "Namaste, ek line me apna parichay do."
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Brain test — chat jawab lao") }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { runBrain { BrainSdk.adapter(prefs).library() } },
                    modifier = Modifier.weight(1f)
                ) { Text("Library", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { runBrain { BrainSdk.adapter(prefs).section("new") } },
                    modifier = Modifier.weight(1f)
                ) { Text("Naya section", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            BrainSdk.adapter(prefs).flowSettings(
                                mapOf("ratio" to "9:16", "count" to "x1",
                                    "model" to "Veo 3.1 Lite", "quality" to "720p")
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Flow setting", fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { fileLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("File sawal", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { analyzeLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier.weight(1f)
                ) { Text("File analyze", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            BrainSdk.adapter(prefs).selfHelp(
                                "Brain lane atki hai, aage badhne ke liye salah do."
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Helper salah", fontSize = 12.sp) }
            }

            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Brain command (jaise: Gemini par mausam batao)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy && commandText.isNotBlank(),
                    onClick = {
                        val cmd = commandText
                        runBrain { BrainSdk.adapter(prefs).command(cmd) }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Command chalao", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val plan = BrainSdk.commandPlan(commandText)
                        status = "Plan: " + (plan["plan_text"]?.toString()
                            ?: plan.toString().take(300))
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Command plan", fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            BrainSdk.adapter(prefs).control(
                                "library.list", mapOf("provider" to "Gemini")
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Control: library", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        status = "Brain haalat: " + BrainSdk.state().toString().take(300)
                        loggedIn = BrainSdk.loggedIn()
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Brain haalat", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { status = BrainSdk.gadbadiReport().take(600) },
                    modifier = Modifier.weight(1f)
                ) { Text("Gadbadi report", fontSize = 12.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            BrainSdk.adapter(prefs).saveSettingProfile(
                                mapOf("name" to "jarvis-default",
                                    "provider" to laneProvider.sdkName,
                                    "mode" to if (brainMode == BrainMode.LOGIN) "login" else "guest")
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Profile save", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { runBrain { BrainSdk.adapter(prefs).settingProfiles() } },
                    modifier = Modifier.weight(1f)
                ) { Text("Profile list", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        runBrain {
                            BrainSdk.adapter(prefs).applySettingProfile("jarvis-default")
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("Profile lagao", fontSize = 12.sp) }
            }
            OutlinedButton(
                enabled = !busy,
                onClick = {
                    BrainSdk.killAll()
                    status = "Brain band kar diya — dobara chalane ke liye Brain test dabao."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Brain band karo (killAll)") }

            if (status.isNotBlank()) {
                Text(status, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
