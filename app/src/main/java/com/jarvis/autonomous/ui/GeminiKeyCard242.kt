package com.jarvis.autonomous.ui

import android.content.Context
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
import com.jarvis.autonomous.data.ApiKeyConsentRecord243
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
 *
 * 2.4.3 L3: Command launch par bhi card (commandLaunch=
 * true) — key blank ho tab pura card sabse upar, key
 * lagi ho tab chhoti sach line (chat ghire nahi). Home
 * wala pura card kayam. Consent asal record vault me
 * (source "card"), default tick record+key par, nayi
 * key text par tick reset, save ke baad har haal reset.
 * Status rang haalat se (Banner243) — fail hari rang me
 * kabhi nahi. Live start fail line boli bhi jati hai
 * (ACTION_SPEAK_TEXT + EXTRA_SPEAK_ORIGIN
 * live-start-fail).
 */

/**
 * 2.4.3 L3 — banner/status haalat ka ek sach (pure).
 * Jad: fail line bhi Success rang me dikhti thi aur
 * rok/readback par neeche success banner aa jata tha;
 * bachav string-contains par tika tha. Ab haalat enum
 * se rang + line, contains-shart gayi.
 */
object Banner243 {

    enum class Haalat { SAFAL, FAIL, PARTIAL }

    /**
     * Settings banner faisla: rok/readback-fail/live-fail
     * me se kuch bhi ho to PARTIAL (baki settings save
     * hue, key/Live wala hissa nahi) — success banner
     * kabhi nahi. Sab sach ho tabhi SAFAL. Pure.
     */
    fun settingsHaalat(
        rok: Boolean,
        readbackFail: Boolean,
        liveFail: Boolean,
        recordFail: Boolean = false
    ): Haalat =
        if (rok || readbackFail || liveFail || recordFail)
            Haalat.PARTIAL
        else Haalat.SAFAL

    /**
     * Settings banner line: fail/rok wajah line hi banner
     * hai (pehli wajah), success line sirf sab-sach par.
     * Pure.
     */
    fun settingsLine(
        rokLine: String?,
        readbackLine: String?,
        liveLine: String?,
        recordLine: String? = null
    ): String =
        rokLine ?: readbackLine ?: liveLine ?: recordLine
            ?: "Settings Saved & Applied Successfully ✅"

    /** Card status haalat: rok/readback = FAIL, Live
     *  start fail/record fail = PARTIAL (key save hai),
     *  sab sach = SAFAL. Pure. */
    fun cardHaalat(
        rok: Boolean,
        readbackFail: Boolean,
        liveFail: Boolean,
        recordFail: Boolean = false
    ): Haalat = when {
        rok || readbackFail -> Haalat.FAIL
        liveFail || recordFail -> Haalat.PARTIAL
        else -> Haalat.SAFAL
    }

    /** Haalat se rang ka naam — UI wahi rang lagati hai
     *  (SAFAL Success, FAIL Error, PARTIAL Accent/
     *  warning). Pure, test ke liye naam. */
    fun rangNaam(haalat: Haalat): String = when (haalat) {
        Haalat.SAFAL -> "Success"
        Haalat.FAIL -> "Error"
        Haalat.PARTIAL -> "Warning"
    }

    /**
     * Live start fail + awaaz bhi fail: vaada jhooth
     * nahi — "fallback awaaz chalegi" nahi, sach ye hai
     * awaaz bhi nahi chali. Pure.
     */
    fun liveFailAwaazFailLine(): String =
        "Key save ho gayi bhai, par Live bhi shuru nahi " +
            "hua aur awaaz bhi nahi chali — app khula " +
            "rakh ke Live on karo, Gemini wahi bolegi."
}

/**
 * 2.4.3 L3: liveStartFail line bolna (shown=spoken) —
 * ACTION_SPEAK_TEXT ke saath GeminiBaat242
 * EXTRA_SPEAK_ORIGIN = SPEAK_ORIGIN_LIVE_START_FAIL
 * (L1 constant, naam/value wahi ek jagah). Intent gaya
 * to true; Android ne roka to false — caller line sach
 * badlega, vaada jhooth nahi.
 */
fun liveStartFailBolo243(context: Context, line: String): Boolean {
    val speakIntent = Intent(
        context, JarvisForegroundService::class.java
    ).apply {
        action = JarvisForegroundService.ACTION_SPEAK_TEXT
        putExtra(JarvisForegroundService.EXTRA_SPEAK_TEXT, line)
        putExtra(
            GeminiBaat242.EXTRA_SPEAK_ORIGIN,
            GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL)
    }
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(speakIntent)
        } else {
            context.startService(speakIntent)
        }
    }.isSuccess
}

@Composable
fun GeminiKeyCard242(
    prefs: JarvisPreferences,
    commandLaunch: Boolean = false
) {
    val context = LocalContext.current
    var keyText by remember { mutableStateOf("") }
    var dikhao by remember { mutableStateOf(false) }
    // 2.4.3 L3: consent default asal record se — record
    // + key dono ho tabhi tick; purani key lagi hona
    // akela consent saboot nahi (Checker M5 kayam), nayi
    // key text likhte hi tick reset hoga.
    var consentRecord by remember {
        mutableStateOf(prefs.apiKeyConsent())
    }
    var keyConsent by remember {
        mutableStateOf(
            ApiKeyConsentRecord243.defaultTick(
                prefs.apiKeyConsent(),
                prefs.apiKey.isNotBlank()))
    }
    var keyLagi by remember {
        mutableStateOf(prefs.apiKey.isNotBlank())
    }
    var status by remember { mutableStateOf("") }
    var statusHaalat by remember {
        mutableStateOf(Banner243.Haalat.SAFAL)
    }

    // Command launch + key lagi: chhoti sach line hi —
    // pura khana chat ke upar ghire nahi. Save ke baad
    // status line yahi dikhegi (rang haalat se).
    if (commandLaunch && keyLagi) {
        Card(
            modifier = Modifier.fillMaxWidth()
                .padding(bottom = 12.dp),
            colors = CardDefaults.cardColors(
                containerColor = JarvisTheme.Cream
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    GeminiBaat242.keySachLine(true),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    ApiKeyConsentRecord243.sachLine(
                        consentRecord, true),
                    fontSize = 12.sp
                )
                Text(
                    "Key badalni ho to Jarvis Home ya AI " +
                        "Brain settings ke khane se dalo bhai.",
                    fontSize = 12.sp
                )
                if (status.isNotBlank()) {
                    Text(
                        status,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when (statusHaalat) {
                            Banner243.Haalat.SAFAL ->
                                JarvisTheme.Success
                            Banner243.Haalat.FAIL ->
                                JarvisTheme.Error
                            Banner243.Haalat.PARTIAL ->
                                JarvisTheme.Accent
                        }
                    )
                }
            }
        }
        return
    }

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
            Text(
                ApiKeyConsentRecord243.sachLine(
                    consentRecord, keyLagi),
                fontSize = 12.sp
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
                onValueChange = {
                    keyText = it
                    // Nayi key text = nayi haan lagegi.
                    keyConsent = ApiKeyConsentRecord243
                        .tickAfterKeyEdit(
                            keyConsent, it, prefs.apiKey)
                },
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
                            statusHaalat = Banner243.cardHaalat(
                                rok = true, readbackFail = false,
                                liveFail = false)
                            keyConsent = false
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
                            statusHaalat = Banner243.cardHaalat(
                                rok = false, readbackFail = true,
                                liveFail = false)
                            keyConsent = false
                            return@Button
                        }
                        // Save+readback safal ke baad hi
                        // consent asal record (source card).
                        val recordOk = ApiKeyConsentRecord243
                            .recordBanega(
                                consentDiya = keyConsent,
                                saveSafal = true,
                                readbackOk = true,
                                source = "card") &&
                            prefs.recordApiKeyConsent("card")
                        consentRecord = prefs.apiKeyConsent()
                        keyText = ""
                        keyConsent = false
                        dikhao = false
                        keyLagi = true
                        // Checker B1: provider user ka chat
                        // chunav hai, Live ka gate nahi
                        // (LiveKey232) — override kabhi nahi.
                        prefs.liveModeEnabled = true
                        status = GeminiBaat242.saveSafalLine() +
                            if (recordOk) ""
                            else " Par consent record nahi " +
                                "ban paya bhai — tick karke " +
                                "dobara Save kar do."
                        statusHaalat = Banner243.cardHaalat(
                            rok = false, readbackFail = false,
                            liveFail = false,
                            recordFail = !recordOk)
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
                            // Line boli bhi jaye
                            // (shown=spoken); awaaz intent
                            // bhi fail ho to line sach
                            // badlo — vaada jhooth nahi.
                            var failLine = GeminiBaat242
                                .liveStartFailLine()
                            if (!liveStartFailBolo243(
                                    context, failLine)) {
                                failLine = Banner243
                                    .liveFailAwaazFailLine()
                            }
                            status = failLine
                            statusHaalat = Banner243
                                .cardHaalat(
                                    rok = false,
                                    readbackFail = false,
                                    liveFail = true,
                                    recordFail = !recordOk)
                            com.jarvis.autonomous.data
                                .JarvisStateRepository
                                .addChatMessage(
                                    "Jarvis", failLine)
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
                    fontWeight = FontWeight.SemiBold,
                    color = when (statusHaalat) {
                        Banner243.Haalat.SAFAL ->
                            JarvisTheme.Success
                        Banner243.Haalat.FAIL ->
                            JarvisTheme.Error
                        Banner243.Haalat.PARTIAL ->
                            JarvisTheme.Accent
                    }
                )
            }
        }
    }
}
