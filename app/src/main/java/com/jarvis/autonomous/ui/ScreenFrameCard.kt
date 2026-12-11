package com.jarvis.autonomous.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.data.ChatExportText
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * 1.68.0 (§8.2) — the "Screen dikhao" picture: the retained
 * screen frame rendered under the OCR text line of the latest
 * SHOW_SCREEN result (image + time + source).
 *
 * Never fake: no static image, no placeholder, no "coming soon"
 * — when [frame] is null, or the JPEG does not decode, the card
 * renders nothing and the honest text line stands alone. The
 * pixels are on-device only (never uploaded, never synced,
 * never written to a file); the frame is published only after
 * the sensitive exclusions pass, so an OTP/banking/password
 * screen never produces an image.
 */
@Composable
fun ScreenFrameCard(frame: JarvisStateRepository.ScreenFrame) {
    val bitmap = remember(frame.jpegBytes) {
        runCatching {
            BitmapFactory.decodeByteArray(
                frame.jpegBytes, 0, frame.jpegBytes.size
            )
        }.getOrNull()
    }?.asImageBitmap() ?: return
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Surface),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Image(
                bitmap = bitmap,
                contentDescription = "Screen dikhao — ${frame.source}",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
            )
            Text(
                text = "${frame.source} • ${ChatExportText.formatDay(frame.atMs)}, " +
                    "${ChatExportText.formatTime(frame.atMs)}",
                fontSize = 11.sp,
                color = JarvisTheme.Muted,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}
