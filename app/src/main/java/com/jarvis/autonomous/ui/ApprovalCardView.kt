package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.agent.ApprovalGate
import com.jarvis.autonomous.agent.EngineUpkeep237
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 2.3.6 ek ApprovalCard UI: kya/kisko/kya hoga/raqam,
 * [Haan, karo] [Nahi] [STOP] — har kind wahi card. */
@Composable
fun ApprovalCardView(
    request: ApprovalGate.Request,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onStop: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onReject,
        title = { Text(request.title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Kisko: ${request.kisko}", fontSize = 13.sp)
                Text("Kya hoga: ${request.kyaHoga}", fontSize = 13.sp)
                request.amountText?.let {
                    Text("Raqam: $it", fontSize = 14.sp,
                        fontWeight = FontWeight.Bold)
                }
                Text(
                    "Ye haan sirf isi ek kaam ke liye hai — dobara wahi haan kaam nahi karegi.",
                    fontSize = 12.sp)
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onStop) { Text("STOP") }
                TextButton(onClick = onReject) { Text("Nahi") }
                Button(onClick = onApprove) { Text("Haan, karo") }
            }
        },
        dismissButton = {},
    )
}

/** 2.3.6 F1 fix: ApprovalCard ka asal host (MainActivity root).
 * Pending card screen par dikhta hai; [Haan, karo] tap par
 * ApprovalGate.approve(id, hash, SCREEN_TAP) — safal ho tabhi
 * bandha kaam ek baar chalta hai, result chat me sach line.
 * Expire/galat approve par kaam kabhi nahi chalta. */
@Composable
fun ApprovalCardHost236(onStopTask: () -> Unit = {}) {
    val req by ApprovalGate.pendingFlow.collectAsState()
    val scope = rememberCoroutineScope()
    val current = req ?: return
    // Expiry par card khud hate — mara card screen par na rahe.
    LaunchedEffect(current.id) {
        val bacha = current.expiresAtMs - System.currentTimeMillis()
        if (bacha > 0) delay(bacha + 50)
        ApprovalGate.pending()
    }
    ApprovalCardView(
        request = current,
        onApprove = {
            val ok = ApprovalGate.approve(
                current.id, current.actionHash,
                ApprovalGate.Via.SCREEN_TAP)
            // 2.3.7 L4: gate faisla record (hash hi, text kabhi nahi)
            EngineUpkeep237.recordGateDecision(
                current.kind.name, "approval_card",
                current.actionHash, "SCREEN_TAP", ok)
            if (!ok) {
                ApprovalGate.takeWork(current.id)
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    "Card expire ho gaya ya haan nahi mili bhai — " +
                        "kaam nahi chalaya. Dobara bolo to naya card banega.")
                JarvisStateRepository.addDiagnostic(
                    "approval", "APPROVAL_EXPIRED_OR_BAD",
                    "id=${current.id} kind=${current.kind}")
            } else {
                val kaam = ApprovalGate.takeWork(current.id)
                JarvisStateRepository.addDiagnostic(
                    "approval", "APPROVAL_SCREEN_TAP_OK",
                    "id=${current.id} kind=${current.kind} work=${kaam != null}")
                if (kaam == null) {
                    JarvisStateRepository.addChatMessage(
                        "Jarvis",
                        "Haan mil gayi bhai, par is card ke saath kaam " +
                            "bandha nahi tha — kuch nahi chalaya. Dobara bolo.")
                } else {
                    scope.launch {
                        val result = runCatching { kaam() }
                            .getOrElse { "ERROR: kaam fail — ${it.message}" }
                        JarvisStateRepository.addChatMessage(
                            "Jarvis", result.take(600))
                    }
                }
            }
        },
        onReject = {
            EngineUpkeep237.recordGateDecision(
                current.kind.name, "approval_card",
                current.actionHash, "SCREEN_TAP", false)
            ApprovalGate.reject(current.id)
            JarvisStateRepository.addChatMessage(
                "Jarvis", "Theek hai bhai — wo kaam nahi kiya.")
        },
        onStop = {
            ApprovalGate.stopAll()
            onStopTask()
            JarvisStateRepository.addChatMessage(
                "Jarvis", "STOP — pending approval aur chalta kaam rok diya bhai.")
        },
    )
}
