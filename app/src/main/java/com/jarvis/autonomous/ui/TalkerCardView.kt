package com.jarvis.autonomous.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.TalkerCard
import com.jarvis.autonomous.data.TalkerCardKind

/**
 * R3.10: renders a [TalkerCard] on the Command tab.
 *
 * PROGRESS — display only (the stop is the existing stop button).
 * APPROVAL — Approve / Reject tap the engine's browser-approval
 * answer (the U8 phone-side record: the tap IS the recorded
 * approval, no server route exists). DOC — display only.
 */
@Composable
fun TalkerCardView(
    card: TalkerCard,
    onApprove: () -> Unit = {},
    onReject: () -> Unit = {},
    onDismiss: () -> Unit = {},
    onUploadFailure: () -> Unit = {}
) {
    val context = LocalContext.current
    val accent = when (card.kind) {
        TalkerCardKind.PROGRESS -> JarvisTheme.Primary
        TalkerCardKind.APPROVAL -> JarvisTheme.Success
        TalkerCardKind.DOC -> JarvisTheme.DocPurple
        TalkerCardKind.FAILURE -> JarvisTheme.Primary
    }
    val label = when (card.kind) {
        TalkerCardKind.PROGRESS -> "Kaam chal raha hai"
        TalkerCardKind.APPROVAL -> "Aapki marzi chahiye"
        TalkerCardKind.DOC -> "Yaad rakhe docs se"
        TalkerCardKind.FAILURE -> "Gadbad hui"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "$label — ${card.title}",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            if (card.body.isNotBlank()) {
                Text(text = card.body, fontSize = 13.sp, color = JarvisTheme.Ink)
            }
            if (card.sourceLabel.isNotBlank()) {
                Text(text = card.sourceLabel, fontSize = 12.sp, color = JarvisTheme.Muted)
            }
            if (card.kind == TalkerCardKind.FAILURE) {
                // 1.78.0 never-silent: COPY/share always; upload only
                // on this explicit tap (consent), dismiss hides card.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Jarvis bug", card.copyText))
                    }) { Text("COPY") }
                    OutlinedButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, card.copyText)
                        }
                        context.startActivity(Intent.createChooser(send, "Bug report bhejo"))
                    }) { Text("Share") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onUploadFailure) { Text("Report bhejo") }
                    OutlinedButton(onClick = onDismiss) { Text("Band karo") }
                }
            }
            if (card.kind == TalkerCardKind.APPROVAL) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onApprove) { Text("Khol do") }
                    OutlinedButton(onClick = onReject) { Text("Nahi") }
                }
            }
        }
    }
}
