package com.jarvis.autonomous.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.agent.SigninVerifyPolicy
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.PhoneTest242
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 2.4.2 P1 — Phone Test checklist screen (section 30).
 * Number + naam + tick, hua/bacha alag hisse. Khud-tick asal
 * signal se (PhoneTest242), haath-tick row tap se, nishan
 * alag dikhta hai. Copy/Share pura hisaab ek tap me —
 * key/OTP/personal copy me kabhi nahi.
 *
 * Screen khulna asal hai, isliye khulte hi "checklist_khuli"
 * signal sach hai. Login maujooda verify record
 * (JarvisPreferences.brainTeenoVerifyRaw, SigninActivity/
 * BrainTestScreen pakka probe par likhte hain) padh ke —
 * 2.4.3 L3: har provider alag signal (login_gemini/
 * login_flow/login_chatgpt, item 36-38), jo pakka wahi
 * tick, baki bacha saaf dikhega. 2.4.4: purana ghula
 * login_teeno signal band (item 7 sirf haath tick).
 * Seema sach (P11): tick verify RECORD ka hai, session
 * zinda ka saboot nahi — item naam aur screen line dono
 * wahi bolte hain, record purana ho sakta hai.
 */
@Composable
fun PhoneTestScreen242() {
    val context = LocalContext.current
    var states by remember {
        mutableStateOf<Map<Int, PhoneTest242.TickState>>(emptyMap())
    }
    var loginLine by remember { mutableStateOf("") }
    var statusLine by remember { mutableStateOf("") }

    fun refresh() {
        states = PhoneTest242.states(context)
    }

    LaunchedEffect(Unit) {
        // Screen asal khuli — item 32 ka saboot yahi hai.
        PhoneTest242.signal(context, "checklist_khuli")
        // Login alag-alag: verify record me jo provider
        // pakka hai, sirf usi ka signal/tick (36-38).
        val verified = SigninVerifyPolicy.decodeState(
            JarvisPreferences(context).brainTeenoVerifyRaw)
        SigninVerifyPolicy.TEENO.forEach { naam ->
            if (naam in verified) {
                PhoneTest242.loginSignal(naam)?.let { signalId ->
                    PhoneTest242.signal(context, signalId)
                }
            }
        }
        loginLine = "Login verify record tick (36-38): " +
            SigninVerifyPolicy.TEENO.joinToString(", ") { naam ->
                "$naam " + if (naam in verified) "✓" else "✗"
            } + " — ye tick record ka hai bhai, session " +
            "zinda saboot nahi; record purana ho sakta " +
            "hai, expire lage to signin dobara check karo."
        refresh()
    }

    fun hisaabText(): String = PhoneTest242.copyText(
        version = BuildConfig.VERSION_NAME,
        date = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            .format(Date()),
        states = PhoneTest242.states(context))

    val huaItems = PhoneTest242.items.filter {
        PhoneTest242.hua(it, states[it.number])
    }
    val bakiItems = PhoneTest242.items.filter {
        !PhoneTest242.hua(it, states[it.number])
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Phone Test Checklist", fontWeight = FontWeight.Bold,
            fontSize = 18.sp, fontFamily = JarvisTheme.DisplayFont)
        Text(
            "Hua ${huaItems.size}/${PhoneTest242.items.size}, " +
                "bacha ${bakiItems.size}. Khud-tick asal signal " +
                "par hota hai, haath-tick row tap karke. " +
                "Jhootha tick kabhi nahi bhai.",
            fontSize = 13.sp, color = JarvisTheme.Muted)
        if (loginLine.isNotBlank()) {
            Text(loginLine, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    val cm = context.getSystemService(
                        Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(
                        "phone-test-hisaab", hisaabText()))
                    statusLine = "Hisaab copy ho gaya bhai — " +
                        "Muse ko paste karke bhej do."
                },
                modifier = Modifier.weight(1f)
            ) { Text("Hisaab Copy") }
            OutlinedButton(
                onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, hisaabText())
                    }
                    context.startActivity(Intent.createChooser(
                        send, "Phone test hisaab bhejo"))
                },
                modifier = Modifier.weight(1f)
            ) { Text("Share") }
        }
        if (statusLine.isNotBlank()) {
            Text(statusLine, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = JarvisTheme.Success)
        }

        Text("HUA (${huaItems.size})", fontWeight = FontWeight.Bold,
            fontSize = 15.sp, fontFamily = JarvisTheme.DisplayFont)
        huaItems.forEach { item ->
            PhoneTestRow(item, states[item.number]) {
                statusLine = rowTap(context, item, states[item.number])
                refresh()
            }
        }
        Text("BACHA (${bakiItems.size})", fontWeight = FontWeight.Bold,
            fontSize = 15.sp, fontFamily = JarvisTheme.DisplayFont)
        if (bakiItems.isEmpty()) {
            Text("Sab hua bhai — kuch bacha nahi.",
                fontSize = 13.sp, color = JarvisTheme.Success)
        }
        bakiItems.forEach { item ->
            PhoneTestRow(item, states[item.number]) {
                statusLine = rowTap(context, item, states[item.number])
                refresh()
            }
        }
    }
}

/** Row tap = haath tick/untick. Khud-tick mit-ta nahi. */
private fun rowTap(
    context: Context,
    item: PhoneTest242.Item,
    state: PhoneTest242.TickState?
): String = when {
    item.pehleHua ->
        "${item.number} pehle se hua record hai bhai — " +
            "haath se nahi badlega."
    state?.haath == true -> {
        PhoneTest242.haathTick(context, item.number, false)
        if (state.autoSignal != null)
            "${item.number} haath tick hata diya — khud tick " +
                "(${state.autoSignal}) asal signal se hai, wahi rahega."
        else "${item.number} haath tick hata diya bhai."
    }
    else -> {
        PhoneTest242.haathTick(context, item.number, true)
        "${item.number} haath tick ho gaya bhai."
    }
}

@Composable
private fun PhoneTestRow(
    item: PhoneTest242.Item,
    state: PhoneTest242.TickState?,
    onTap: () -> Unit
) {
    val nishan = PhoneTest242.nishan(item, state)
    val tickShabd = when (nishan) {
        PhoneTest242.Nishan.PEHLE_HUA -> "✓ pehle se hua"
        PhoneTest242.Nishan.KHUD -> "✓ khud tick (${state?.autoSignal})"
        PhoneTest242.Nishan.HAATH -> "✓ haath tick"
        PhoneTest242.Nishan.KHUD_HAATH ->
            "✓ khud tick (${state?.autoSignal}) + haath tick"
        PhoneTest242.Nishan.BAKI -> "○ bacha — tap karke haath tick"
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onTap() },
        colors = CardDefaults.cardColors(
            containerColor = JarvisTheme.Cream)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text("${item.number}. ${item.naam}", fontSize = 14.sp,
                fontWeight = if (nishan == PhoneTest242.Nishan.BAKI)
                    FontWeight.Normal else FontWeight.SemiBold)
            Text(tickShabd, fontSize = 12.sp,
                color = if (nishan == PhoneTest242.Nishan.BAKI)
                    JarvisTheme.Muted else JarvisTheme.Success)
        }
    }
}
