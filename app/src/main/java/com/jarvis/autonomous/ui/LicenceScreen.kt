package com.jarvis.autonomous.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.agent.Support238
import com.jarvis.autonomous.agent.Support239
import com.jarvis.autonomous.agent.Support240
import com.jarvis.autonomous.data.GmailDriveActivity
import com.jarvis.autonomous.data.GoogleClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.LicenceKeyStore
import com.jarvis.autonomous.data.PairingManager
import com.jarvis.autonomous.data.SellingPolicy2000
import com.jarvis.autonomous.data.SkillsClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Licence tab (Jarvis 1.4.0, S6). Built ONLY as a screen — the
 * coordinator wires it into MainActivity's tab bar; this file does
 * not touch MainActivity, version numbers, or any other app file.
 *
 * GRACE RULE (concrete, 2026-11-02 amendment — replaces any vague
 * grace wording, and NO day-count deadline is invented here):
 *   This screen is WARN-ONLY until BOTH conditions hold:
 *     (1) the licence-server signup bug is verified fixed, AND
 *     (2) the user (owner) orders enforcement.
 *   Until both hold, a missing/inactive licence shows only the
 *   banner below and the app keeps working fully. NOTHING on this
 *   screen locks, gates, or disables any existing feature.
 *
 * Server (2b-3, 2026-11-21 — D1 migration; Vercel server SUPERSEDED, 402-down):
 * https://jarvis-licence.rajraj3kk.workers.dev (Cloudflare Worker + D1)
 *   Web signup / dashboard abhi nahi hai (Phase 2 me aayega) — licence
 *   abhi owner se milti hai. Key milne par:
 *   1. Paste the key here -> Activate
 *
 * Device binding: device_id is ANDROID_ID
 * (Settings.Secure.ANDROID_ID), the same id sent on every verify.
 *
 * Release — HONEST DEVIATION, documented (no session store in app):
 *   The app holds no Supabase session, so it cannot normally send
 *   the Bearer token the original /api/licence/release required.
 *   This screen therefore offers BOTH paths, in order:
 *     a. If the optional session-token field is filled, Release sends
 *        it as `Authorization: Bearer <token>` (original server path).
 *     b. Otherwise Release sends { key, device_id } — the server
 *        (release route, updated 2026-11-02) clears the binding ONLY
 *        when the key is active AND bound to exactly this device.
 *   No web dashboard exists on the Worker (Phase 2) — release is
 *   in-app only (this screen's Release section). No path releases a
 *   licence bound to a different device.
 *
 * 1.4.1 fixes in this file (C-B11/C-B3/C-B15):
 *   - Session-token field is MASKED (PasswordVisualTransformation)
 *     and is NEVER persisted: it lives only in composable state and
 *     is never written to SharedPreferences (grep-verified).
 *   - Licence-server calls use postLicence(): the Worker URL, up to
 *     2 attempts (initial + one retry) on network failure only.
 *     (2b-3: the dead Vercel fallback deployment was removed.)
 *   - Activation writes use commit() + read-back verify: the key +
 *     activated flag are read back and confirmed before "Activated"
 *     is shown; a save failure is surfaced, never silently assumed.
 *   - Recovery card (C-B3): explains the debug->release ANDROID_ID
 *     change lockout honestly and gives in-app release + re-activate
 *     steps (no dashboard link — none exists on the Worker yet).
 *     Grace stays WARN-ONLY — no enforcement/lockout UI was added.
 *
 * Global-learning opt-out:
 *   SharedPreferences file "jarvis_agent_prefs" (the app's main prefs
 *   file), key "global_learning_opt_out", default false.
 *   false (default) = uploads allowed ONLY as anonymized templates
 *     (enum action + target-kind steps, no user text — see server
 *     lib/patterns.ts). true = this device uploads nothing at all.
 *   The coordinator / upload code MUST read this key before any
 *   pattern upload; this screen only stores the choice.
 */
object LicencePrefs {
    const val PREFS_NAME = "jarvis_agent_prefs"
    const val KEY_OPT_OUT = "global_learning_opt_out"
    // U10 (R1): KEY_LICENCE is now the MIGRATION-ONLY plain-prefs
    // key name. New reads/writes go through LicenceKeyStore
    // (EncryptedSharedPreferences); this constant is kept so the
    // one-time migration in LicenceKeyStore.get() finds the 1.14.0
    // value. Nothing in this file reads/writes the key in plain
    // prefs any more.
    const val KEY_LICENCE = "licence_key"
    const val KEY_ACTIVATED = "licence_activated"
}

const val LICENCE_SERVER_URL = "https://jarvis-licence.rajraj3kk.workers.dev"

// 2b-3 (D1 migration, 2026-11-21): the licence server is now the Cloudflare
// Worker (D1-backed) at the URL above. The old Vercel deployment is 402-down
// and SUPERSEDED, and its fallback deployment is dead too — so there is NO
// fallback base any more: LICENCE_SERVER_URLS has one entry. postLicence()
// still retries (initial + one retry) on NETWORK failure only; an HTTP error
// code (404/409/...) from the Worker is authoritative and is never retried.
// Change this one constant to point the app at a new deployment; no other
// file needs editing for the LicenceScreen's own calls (JarvisAgentEngine.kt
// imports this constant for its /api/patterns calls too).
private val LICENCE_SERVER_URLS = listOf(LICENCE_SERVER_URL)

private val licenceHttp = OkHttpClient()

private fun deviceId(context: Context): String {
    return Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ANDROID_ID
    ) ?: ""
}

/** R4.1 — one-line reason when auto-pairing fails (activation stays). */
private fun autoPairingErrorText(kind: PairingManager.PairingError): String {
    return when (kind) {
        PairingManager.PairingError.DEVICE_LIMIT ->
            "device limit khatam hai"
        PairingManager.PairingError.NETWORK ->
            "network fail hua"
        PairingManager.PairingError.RATE_LIMITED ->
            "bahut jaldi try hua"
        // 1.32.0 (PAIR-7): a KEY_ERROR is a LOCAL key problem —
        // never "server ne pair nahi kiya" (the server was never
        // reached; the device key could not even be loaded).
        PairingManager.PairingError.KEY_ERROR ->
            "device key kharab hai — Pairing card check karo"
        else -> "server ne pair nahi kiya"
    }
}

// One licence-server call with primary→fallback failover (C-B11).
// Fallback triggers ONLY on network failure (exception / no
// response). An HTTP response — success or error — is returned
// immediately and is never retried on the other base, because
// verify/release are not safe to blindly replay after an unknown
// outcome, and a 409/404 from the primary is the true answer.
private suspend fun postLicence(
    path: String,
    json: JSONObject,
    bearerToken: String? = null
): Pair<Int, String> = withContext(Dispatchers.IO) {
    var lastError = "network error"
    for (base in LICENCE_SERVER_URLS) {
        for (attempt in 0 until 2) {
            val body = json.toString().toRequestBody("application/json".toMediaType())
            val builder = Request.Builder().url("$base$path").post(body)
            if (!bearerToken.isNullOrBlank()) {
                builder.header("Authorization", "Bearer ${bearerToken.trim()}")
            }
            val result = runCatching {
                licenceHttp.newCall(builder.build()).execute().use { resp ->
                    resp.code to (resp.body?.string() ?: "")
                }
            }
            if (result.isSuccess) return@withContext result.getOrThrow()
            lastError = result.exceptionOrNull()?.message ?: "network error"
        }
    }
    -1 to lastError
}

@Composable
fun LicenceScreen() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences(
            LicencePrefs.PREFS_NAME,
            Context.MODE_PRIVATE
        )
    }
    val scope = rememberCoroutineScope()

    var licenceKey by remember { mutableStateOf("") }
    // U10 (R1): the key lives encrypted now (LicenceKeyStore).
    // Loaded once on IO — the first load also runs the one-time
    // migration of a 1.14.0 plain-prefs value, so an
    // already-activated user never re-activates.
    LaunchedEffect(Unit) {
        licenceKey = withContext(Dispatchers.IO) { LicenceKeyStore.get(context) }
    }
    var sessionToken by remember { mutableStateOf("") }
    // 1.4.5 (item 8): licence-key field masked by default (the
    // session-token field was already masked in 1.4.1; the key
    // field itself was NOT — a shoulder-surfer could read the
    // full key off the screen). SHOW/HIDE toggle, same pattern
    // as the AI Brain key fields.
    var showLicenceKey by remember { mutableStateOf(false) }
    var activated by remember {
        mutableStateOf(prefs.getBoolean(LicencePrefs.KEY_ACTIVATED, false))
    }
    var optOut by remember {
        mutableStateOf(prefs.getBoolean(LicencePrefs.KEY_OPT_OUT, false))
    }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SectionTitle("Licence")

        // GRACE BANNER — warn-only, never a gate. Exact rule text:
        // warn-only until BOTH (signup bug verified fixed) AND
        // (owner orders enforcement). No deadline is stated because
        // none exists.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (activated) JarvisTheme.SuccessTint else JarvisTheme.Cream
            )
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = if (activated) {
                        "Licence activated ✅ — this device is bound."
                    } else {
                        "Licence not yet activated — app continues in grace mode"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Ink
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Grace mode is warn-only until BOTH conditions hold: " +
                        "(1) the licence-server signup bug is verified fixed, AND " +
                        "(2) you (the owner) order enforcement. " +
                        "No deadline, no lockout before then — everything keeps working.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Ink
                )
            }
        }

        // Server link + steps
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Get your free licence:",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(text = SellingPolicy2000.SIGNUP_URL, fontSize = 13.sp, color = JarvisTheme.Primary)
                SellingPolicy2000.SIGNUP_LINES.forEach { line ->
                    Text(text = "• $line", fontSize = 12.sp, color = JarvisTheme.Muted)
                }
                Button(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(SellingPolicy2000.SIGNUP_URL))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("Free licence banao — email code se") }
                Text(
                    text = "Key mil jaye to neeche paste karke Activate dabao.",
                    fontSize = 13.sp
                )
                Text(
                    text = "One licence = one device at a time. " +
                        "Moving to a new phone? Tap Release below, " +
                        "then Activate on the new phone.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }
        }

        // 2.0.0 selling launch: plan / trial / payment-state / support.
        // Asli signup-trial-billing hub dashboard par hai; app sach
        // dikhata hai aur sahi page kholta hai. Paisa user hi deta hai.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(text = "Plan aur 7-din Pro trial", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                SellingPolicy2000.PLANS.forEach { plan ->
                    Text(text = "${plan.name} — ${plan.priceLine}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    plan.lines.forEach { line ->
                        Text(text = "• $line", fontSize = 12.sp, color = JarvisTheme.Muted)
                    }
                }
                SellingPolicy2000.TRIAL_LINES.forEach { line ->
                    Text(text = line, fontSize = 12.sp)
                }
                // 2.4.5: payment haalat hub ready-state se
                // sach, hardcode false nahi. Jawab na mile
                // to unknown sach line (paymentLine245).
                // 2.4.6: poora ready-state (gate teeno), retry ke
                // saath — unpaired/network fail par unknown sach,
                // dobara check ka rasta.
                var ready246 by remember {
                    mutableStateOf<GmailDriveActivity
                        .BillingReady?>(null) }
                var retry246 by remember {
                    mutableIntStateOf(0) }
                // 2.4.7: Err wajah naam se dikhegi, ghuma
                // "confirm karo" nahi.
                var errWajah247 by remember {
                    mutableStateOf<String?>(null) }
                LaunchedEffect(retry246) {
                    if (retry246 > 0) {
                        ready246 = null
                        errWajah247 = null
                    }
                    val r = GoogleClient
                        .billingReadyState(context)
                    if (r is GoogleClient
                            .BillingReadyResult.Ok) {
                        ready246 = r.ready
                    } else if (r is GoogleClient
                            .BillingReadyResult.Err) {
                        errWajah247 = r.message
                    }
                }
                Text(
                    text = if (errWajah247 != null) {
                        com.jarvis.autonomous.agent
                            .Cycle247Policy
                            .sellingErrLine247(errWajah247)
                    } else {
                        SellingPolicy2000
                            .paymentLine246(ready246)
                    },
                    fontSize = 12.sp)
                Text(
                    text = com.jarvis.autonomous.agent
                        .Cycle247Policy.appJodFaislaLine247(),
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted)
                TextButton(onClick = { retry246++ }) {
                    Text("Payment haalat dobara check karo")
                }
                Text(text = SellingPolicy2000.REFUND_LINE, fontSize = 12.sp, color = JarvisTheme.Muted)
                SellingPolicy2000.SUPPORT_LINES.forEach { line ->
                    Text(text = "• $line", fontSize = 12.sp, color = JarvisTheme.Muted)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(SellingPolicy2000.DASHBOARD_URL))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("Trial / dashboard") }
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(SellingPolicy2000.SUPPORT_URL))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }) { Text("Hub ticket — jawab wahi milega") }
                }
                // 2.3.8 L3: support app ke andar — samasya yahin
                // likho, save yahin, bhejna share tap se. Jawab
                // app me aane ka jhootha daava nahi (sach line).
                // 2.4.1: purana saved secret pehle frame me
                // bhi na dikhe — remember banne se pehle
                // jaanch, mile to saaf + sach line.
                val puranaSaved = remember {
                    prefs.getString("support_sandesh_238", "") ?: "" }
                val puranaSaaf = remember {
                    !com.jarvis.autonomous.agent.Support241
                        .puranaSavedChale(puranaSaved) }
                var supportText by remember {
                    mutableStateOf(
                        if (puranaSaaf) "" else puranaSaved) }
                var supportStatus by remember {
                    mutableStateOf(
                        if (puranaSaaf) com.jarvis.autonomous
                            .agent.Support241.puranaSaafLine()
                        else "") }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    if (puranaSaaf) prefs.edit().remove(
                        "support_sandesh_238").apply()
                }
                Text("Support — app ke andar", fontSize = 13.sp,
                    fontWeight = FontWeight.Bold)
                // 2.3.9: support backend sach pehle se saaf —
                // sirf save+share hai, jawab ka vaada nahi.
                Text(Support240.sachLine(),
                    fontSize = 12.sp, color = JarvisTheme.Muted)
                OutlinedTextField(
                    value = supportText,
                    onValueChange = { supportText = it },
                    label = { Text("Samasya likho (password/OTP kabhi nahi)") },
                    modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = supportText.isNotBlank(),
                        onClick = {
                            // 2.4.0 14:06: password/OTP/key
                            // support text me ho to save/share
                            // HARD rok (pehle bina jaanch share
                            // ho jata tha).
                            val rok = Support240.rokWajah(supportText)
                            if (rok != null) {
                                supportStatus = rok
                                return@Button
                            }
                            val sandesh = Support238.sandesh(
                                supportText, BuildConfig.VERSION_NAME,
                                java.text.SimpleDateFormat(
                                    "yyyy-MM-dd HH:mm", java.util.Locale.US)
                                    .format(java.util.Date()))
                            // 2.4.5 B: save commit+read-back
                            // verify — apply par "save ho
                            // gaya" bina saboot tha.
                            val saveHua = prefs.edit()
                                .putString("support_sandesh_238", supportText)
                                .commit() &&
                                prefs.getString(
                                    "support_sandesh_238", null) ==
                                    supportText
                            supportStatus = Support239.sachStatus(
                                backendJawabAaya = false,
                                saveHua = saveHua)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT,
                                    "Jarvis support")
                                putExtra(Intent.EXTRA_TEXT, sandesh)
                            }
                            // 2.4.5 B: chooser khule hi na
                            // to bheja nahi gaya — sach line,
                            // "Share dabao" jhooth nahi.
                            val shareKhula = runCatching {
                                context.startActivity(
                                    Intent.createChooser(
                                        send, "Support sandesh bhejo"))
                            }.isSuccess
                            if (!shareKhula) {
                                supportStatus =
                                    Support240.shareFailLine(saveHua)
                            }
                        }) { Text("Save + Share se bhejo") }
                }
                if (supportStatus.isNotBlank()) {
                    Text(supportStatus, fontSize = 12.sp,
                        color = JarvisTheme.Muted)
                }
            }
        }

        // RECOVERY (C-B3) — debug->release ANDROID_ID lockout, honestly.
        // ANDROID_ID is tied to the app's signing key: moving from a
        // debug-signed build to a release-signed build (or a reinstall
        // that resets it) can CHANGE the device id, so the licence
        // stays bound to the OLD id and the new build gets
        // device_mismatch (409) on Activate. That is not an app
        // lockout and not a lost licence — it is the old binding,
        // and it is fixed by releasing the old binding, then
        // activating again. Grace mode still applies throughout:
        // warn-only, nothing stops working while this is sorted out.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Naye build / reinstall ke baad Activate fail ho raha hai?",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Debug build se release build par jaane par phone ka " +
                        "ANDROID_ID badal sakta hai. Licence purani id se bound " +
                        "rehti hai, isliye naya build \"kisi aur device se bound hai\" " +
                        "batayega. Licence khatam nahi hui hai — purani binding " +
                        "release karo, phir wahi key dobara Activate karo. " +
                        "Tab tak app grace mode me poora chalta rahega.",
                    fontSize = 13.sp
                )
                Text(
                    text = "Kaise karein: 1. Neeche Release section se purani binding release karo. " +
                        "2. Is app me wahi licence key se dobara Activate karo.",
                    fontSize = 13.sp
                )
                Text(
                    text = "Release is phone par hi hota hai — neeche Release section dekho. " +
                        "Web dashboard abhi nahi hai (Phase 2 me aayega).",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }
        }

        // Activate
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = licenceKey,
                    onValueChange = { licenceKey = it },
                    label = { Text("Licence key (JARVIS-XXXX-XXXX-XXXX-XXXX)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = if (showLicenceKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(
                            text = if (showLicenceKey) "HIDE" else "SHOW",
                            fontSize = 11.sp,
                            color = JarvisTheme.Primary,
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .clickable { showLicenceKey = !showLicenceKey }
                        )
                    }
                )
                Button(
                    enabled = !busy,
                    onClick = {
                        val key = licenceKey.trim()
                        if (key.isBlank()) {
                            status = "Pehle licence key paste karo."
                            return@Button
                        }
                        val id = deviceId(context)
                        if (id.isBlank()) {
                            status = "Device id (ANDROID_ID) nahi mila — dobara try karo."
                            return@Button
                        }
                        busy = true
                        status = "Activating…"
                        scope.launch {
                            val json = JSONObject().apply {
                                put("key", key)
                                put("device_id", id)
                            }
                            val (code, bodyText) = postLicence(
                                "/api/licence/verify",
                                json
                            )
                            busy = false
                            if (code == 200) {
                                // C-B15: commit() + read-back verify.
                                // apply() is fire-and-forget; a failed
                                // or lost write used to show "Activated"
                                // anyway. Now the key + flag are read
                                // back and confirmed on IO first, and
                                // a save failure is shown as a failure.
                                // U10 (R1): the key is saved ENCRYPTED
                                // (LicenceKeyStore); only the activated
                                // flag stays in plain prefs.
                                val saved = withContext(Dispatchers.IO) {
                                    val keyOk = LicenceKeyStore.put(context, key)
                                    val flagOk = prefs.edit()
                                        .putBoolean(LicencePrefs.KEY_ACTIVATED, true)
                                        .commit()
                                    keyOk && flagOk &&
                                        LicenceKeyStore.get(context) == key &&
                                        prefs.getBoolean(LicencePrefs.KEY_ACTIVATED, false)
                                }
                                if (saved) {
                                    activated = true
                                    status = "Activated ✅ — licence is bound to this device."
                                    // R4.1 — pairing auto-flow: licence
                                    // activate hote hi device ko pair
                                    // karne ki koshish karo (ek call:
                                    // /api/pairing/auto). Ye activation
                                    // ka bonus hai, gate nahi — auto
                                    // fail ho to activation phir bhi
                                    // Activated rehti hai, aur manual
                                    // code path (PairingCard) fallback
                                    // rehta hai. Status line saaf
                                    // batati hai kya hua.
                                    val auto = withContext(Dispatchers.IO) {
                                        PairingManager.autoPairing(context, id, key)
                                    }
                                    when (auto) {
                                        is PairingManager.AutoResult.Ok -> {
                                            val jp = JarvisPreferences(context)
                                            jp.pairingPaired = true
                                            jp.pairingDeviceId = id
                                            jp.pairingPairedAtMs = System.currentTimeMillis()
                                            // 1.21.0-PRO: remember the
                                            // tenant the hub resolved —
                                            // the Skills install route
                                            // needs it in the body.
                                            if (auto.tenantId.isNotBlank()) {
                                                jp.pairingTenantId = auto.tenantId
                                            }
                                            status = "Activated ✅ — licence is bound to this device. " +
                                                "Paired bhi ho gaya ✅ — ab code type karne ki zaroorat nahi."
                                            // Zero-install A5: setup moment —
                                            // skills provision automatically,
                                            // zero extra action.
                                            scope.launch {
                                                SkillsClient.syncInstalled(context.applicationContext)
                                            }
                                            status += " Skills automatic taiyaar ho rahi hain."
                                        }
                                        is PairingManager.AutoResult.Err -> {
                                            status = "Activated ✅ — licence is bound to this device. " +
                                                "Pairing auto nahi hua (${autoPairingErrorText(auto.kind)}) — " +
                                                "AI Brain > Pairing me 'Pair karo' dabao, code se pair hoga."
                                        }
                                    }
                                } else {
                                    activated = false
                                    status = "Server ne activate kar diya, par is phone par " +
                                        "licence save nahi hui — dobara Activate dabao."
                                }
                            } else if (code == 409) {
                                status = "Ye licence kisi aur device se bound hai. " +
                                    "Pehle us device se Release karo (us phone ki app me Release dabao), phir yahan dobara Activate karo."
                            } else if (code == 404) {
                                status = "Invalid licence — key dobara check karo."
                            } else if (code == -1) {
                                status = "Network error: $bodyText (grace mode me app chalta rahega)."
                            } else {
                                status = "Activate fail (HTTP $code): $bodyText"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (busy) "Please wait…" else "Activate")
                }
                // 1.4.5 (item 8): RE-VERIFY — never trust the local
                // activated flag alone. This re-checks the saved
                // key + this device against the server (same verify
                // endpoint as Activate, no new binding created when
                // already bound to this device) and CORRECTS the
                // local flag from the live answer: 200 -> activated,
                // 409 -> bound to another device (flag cleared),
                // 404 -> invalid/revoked (flag cleared), network
                // failure -> flag UNCHANGED (offline proves nothing).
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val key = licenceKey.trim()
                        if (key.isBlank()) {
                            status = "Re-verify ke liye licence key chahiye."
                            return@OutlinedButton
                        }
                        val id = deviceId(context)
                        if (id.isBlank()) {
                            status = "Device id (ANDROID_ID) nahi mila — dobara try karo."
                            return@OutlinedButton
                        }
                        busy = true
                        status = "Licence status dobara check ho raha hai…"
                        scope.launch {
                            val json = JSONObject().apply {
                                put("key", key)
                                put("device_id", id)
                            }
                            val (code, bodyText) = postLicence(
                                "/api/licence/verify",
                                json
                            )
                            busy = false
                            if (code == 200) {
                                val saved = withContext(Dispatchers.IO) {
                                    val ok = prefs.edit()
                                        .putBoolean(LicencePrefs.KEY_ACTIVATED, true)
                                        .commit()
                                    ok && prefs.getBoolean(LicencePrefs.KEY_ACTIVATED, false)
                                }
                                activated = saved
                                status = if (saved) {
                                    "Licence valid ✅ — is device se bound hai (server se verify hua)."
                                } else {
                                    "Server ne valid bataya, par flag save nahi hua — dobara dabao."
                                }
                            } else if (code == 409) {
                                withContext(Dispatchers.IO) {
                                    prefs.edit().putBoolean(LicencePrefs.KEY_ACTIVATED, false).commit()
                                }
                                activated = false
                                status = "Ye licence kisi aur device se bound hai — local flag clear kar diya gaya hai."
                            } else if (code == 404) {
                                withContext(Dispatchers.IO) {
                                    prefs.edit().putBoolean(LicencePrefs.KEY_ACTIVATED, false).commit()
                                }
                                activated = false
                                status = "Licence invalid/revoked hai — local flag clear kar diya gaya hai."
                            } else if (code == -1) {
                                status = "Network error: $bodyText — local status nahi badla (offline kuch prove nahi karta)."
                            } else {
                                status = "Re-verify fail (HTTP $code): $bodyText — local status nahi badla."
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Licence status dobara check karo (server se)")
                }
            }
        }

        // Release (session token optional; key+device fallback)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Release this device",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = sessionToken,
                    onValueChange = { sessionToken = it },
                    label = { Text("Server session token (optional — khali chhodo to key se release hoga)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    // C-B11: masked, and NEVER persisted — this value
                    // lives only in composable state and is never
                    // written to SharedPreferences.
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                Text(
                    text = "Khali chhodne par release licence key + is device se hota hai " +
                        "(server sirf tab clear karta hai jab key isi device se bound ho). " +
                        "Token bharne par server ke original Bearer-token path se release hota hai.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val key = licenceKey.trim()
                        if (key.isBlank()) {
                            status = "Release ke liye licence key chahiye."
                            return@OutlinedButton
                        }
                        val id = deviceId(context)
                        if (id.isBlank()) {
                            status = "Device id (ANDROID_ID) nahi mila — dobara try karo."
                            return@OutlinedButton
                        }
                        busy = true
                        status = "Releasing…"
                        scope.launch {
                            val json = JSONObject().apply {
                                put("key", key)
                                put("device_id", id)
                            }
                            val token = sessionToken.trim().ifBlank { null }
                            val (code, bodyText) = postLicence(
                                "/api/licence/release",
                                json,
                                bearerToken = token
                            )
                            busy = false
                            if (code == 200) {
                                // Same commit() + read-back rule as
                                // Activate (C-B15): confirm the flag
                                // really cleared before showing success.
                                val cleared = withContext(Dispatchers.IO) {
                                    val ok = prefs.edit()
                                        .putBoolean(LicencePrefs.KEY_ACTIVATED, false)
                                        .commit()
                                    ok && !prefs.getBoolean(LicencePrefs.KEY_ACTIVATED, true)
                                }
                                if (cleared) {
                                    activated = false
                                    status = "Released ✅ — ye licence ab naye device par activate ho sakti hai."
                                } else {
                                    status = "Server par release ho gaya, par is phone par " +
                                        "flag save nahi hua — app dobara kholo ya dobara Release dabao."
                                }
                            } else if (code == 401) {
                                status = "Release fail: session token ya key/device match nahi hua."
                            } else if (code == 409) {
                                status = "Ye licence is device se bound nahi hai — release ki zaroorat nahi."
                            } else if (code == 404) {
                                status = "Invalid licence — key dobara check karo."
                            } else if (code == -1) {
                                status = "Network error: $bodyText"
                            } else {
                                status = "Release fail (HTTP $code): $bodyText"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Release")
                }
            }
        }

        // Global-learning opt-out toggle
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Opt out of global learning uploads",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = optOut,
                        onCheckedChange = { value ->
                            optOut = value
                            prefs.edit()
                                .putBoolean(LicencePrefs.KEY_OPT_OUT, value)
                                .apply()
                            status = if (value) {
                                "Global-learning uploads OFF — is device se kuch upload nahi hoga."
                            } else {
                                "Global-learning uploads ON — sirf anonymized templates upload honge, koi user text nahi."
                            }
                        }
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "OFF (default) = uploads allowed ONLY as anonymized templates " +
                        "(sirf action + target-kind kaam — koi baat-cheet, message, contact, " +
                        "URL ya file content kabhi upload nahi hota). " +
                        "ON = is device se koi pattern upload nahi hota.",
                    fontSize = 12.sp,
                    color = JarvisTheme.Muted
                )
            }
        }

        // 1.81.0 (vc146): privacy/terms/DPDP + licence attribution
        // + real on-device summary delete (ui/LegalScreen.kt).
        LegalSection()

        if (status.isNotBlank()) {
            Text(status, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}
