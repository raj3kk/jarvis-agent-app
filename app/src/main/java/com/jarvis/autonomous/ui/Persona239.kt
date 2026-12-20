package com.jarvis.autonomous.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.R
import com.jarvis.autonomous.data.AgentRunState

/**
 * 2.3.9 R7 — MainActivity se persona visuals alag file me.
 * Caller wahi (Jarvis3DCharacter -> JarvisPersonaAvatar,
 * same package), behaviour bilkul wahi.
 */

/**
 * 1.68.0 — shared persona visuals: the 2D avatar and the 3D
 * character use the SAME ring colour, pulse and label, so a state
 * never looks different between the LIVE 3D view and its 2D
 * fallback. Ring colours by state (playback wins for speaking):
 * SPEAKING blue, PREPARING grey-blue, IDLE pink, LISTENING green,
 * THINKING purple, EXECUTING amber. State colours are the §2.6
 * named exception — they encode live machine state, not decoration.
 */
fun personaRingColor(
    state: AgentRunState,
    playbackState: com.jarvis.autonomous.data.PlaybackState
): Color = when (playbackState) {
    com.jarvis.autonomous.data.PlaybackState.SPEAKING -> JarvisTheme.Speaking
    com.jarvis.autonomous.data.PlaybackState.PREPARING -> JarvisTheme.Muted
    com.jarvis.autonomous.data.PlaybackState.IDLE -> when (state) {
        AgentRunState.IDLE -> JarvisTheme.PersonaPink
        AgentRunState.LISTENING -> JarvisTheme.Success
        AgentRunState.THINKING -> JarvisTheme.Thinking
        AgentRunState.EXECUTING_STEP -> JarvisTheme.Executing
        AgentRunState.WAITING_USER_REPLY -> JarvisTheme.Success
        AgentRunState.SPEAKING -> JarvisTheme.Speaking
    }
}

fun personaLabelText(
    state: AgentRunState,
    playbackState: com.jarvis.autonomous.data.PlaybackState
): String = when (playbackState) {
    com.jarvis.autonomous.data.PlaybackState.PREPARING -> "BOLNE KI TAYYARI…"
    com.jarvis.autonomous.data.PlaybackState.SPEAKING -> "TAP TO STOP"
    com.jarvis.autonomous.data.PlaybackState.IDLE ->
        if (state == AgentRunState.IDLE) "TAP TO SPEAK" else "TAP TO STOP"
}

@Composable
fun rememberPersonaPulseScale(
    state: AgentRunState,
    playbackState: com.jarvis.autonomous.data.PlaybackState
): Float {
    val infiniteTransition = rememberInfiniteTransition(label = "persona_pulse")
    // WAVE-2 (§D-8): a greeting speak runs with agentState
    // IDLE, so activity follows playback too, not state alone.
    val isActive = state != AgentRunState.IDLE ||
        playbackState != com.jarvis.autonomous.data.PlaybackState.IDLE
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.97f,
        targetValue = if (isActive) 1.09f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive) 650 else 1800,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "persona_scale"
    )
    return scale
}

@Composable
fun JarvisPersonaAvatar(
    state: AgentRunState,
    onClick: () -> Unit,
    // WAVE-2 (§D-8): true playback state (default IDLE keeps
    // any other caller compiling). Playback wins over
    // agentState for the speaking ring: SPEAKING (blue) only
    // while audio really plays; PREPARING gets its own
    // distinct grey-blue ring and is never shown as speaking.
    playbackState: com.jarvis.autonomous.data.PlaybackState =
        com.jarvis.autonomous.data.PlaybackState.IDLE
) {
    val scale = rememberPersonaPulseScale(state, playbackState)
    val ringColor by animateColorAsState(
        targetValue = personaRingColor(state, playbackState),
        label = "persona_ring"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 150.dp, height = 175.dp)
                .scale(scale)
                .shadow(28.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(JarvisTheme.Surface)
                .border(3.dp, ringColor, RoundedCornerShape(28.dp))
                .clickable { onClick() }
        ) {
            Image(
                painter = painterResource(id = R.drawable.jarvis_persona),
                contentDescription = "Jarvis",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            // WAVE-2 (§D-8): PREPARING is a distinct visible
            // label, not hidden and not "speaking"; it still
            // taps to stop (a speak is in flight).
            text = personaLabelText(state, playbackState),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = JarvisTheme.DisplayFont,
            color = JarvisTheme.Ink
        )
    }
}
