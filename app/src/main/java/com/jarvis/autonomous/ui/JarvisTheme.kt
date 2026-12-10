package com.jarvis.autonomous.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.autonomous.BuildConfig
import com.jarvis.autonomous.R

/**
 * 1.54.0 — Royal UI polish (LIVE_3D_PLAN Phase 4, P4-1/P4-2): the ONE
 * central theme for the whole app. Every screen references these tokens;
 * no UI file carries a raw hex any more (the old warm/earthy literals
 * are gone — see [RoyalPalette]).
 *
 * Palette: royal deep navy + gold accents on the creamy whitish base the
 * user asked to keep. NOT a dark-mode flip: surfaces stay cream/white,
 * the royal layer is the accents + typography.
 *
 * Display font: Poppins (OFL, bundled in res/font — never downloaded at
 * runtime) ExtraBold/Bold for headings, tab labels and the app title.
 * Body text stays the readable system font (readability first — the
 * "funky, stylish, bold" is the headings, not every line).
 */
object JarvisTheme {
    val Primary: Color = Color(RoyalPalette.ROYAL_NAVY)
    val Accent: Color = Color(RoyalPalette.ROYAL_GOLD)
    val GoldDark: Color = Color(RoyalPalette.GOLD_DARK)
    val Cream: Color = Color(RoyalPalette.CREAM)
    val Surface: Color = Color(RoyalPalette.SURFACE)
    val Ink: Color = Color(RoyalPalette.INK)
    val Muted: Color = Color(RoyalPalette.MUTED)
    val Border: Color = Color(RoyalPalette.BORDER)
    val Success: Color = Color(RoyalPalette.SUCCESS)
    val SuccessTint: Color = Color(RoyalPalette.SUCCESS_TINT)
    val Speaking: Color = Color(RoyalPalette.SPEAKING)
    val Thinking: Color = Color(RoyalPalette.THINKING)
    val Executing: Color = Color(RoyalPalette.EXECUTING)
    val AmberTint: Color = Color(RoyalPalette.AMBER_TINT)
    val Error: Color = Color(RoyalPalette.ERROR)
    val ErrorTint: Color = Color(RoyalPalette.ERROR_TINT)
    val StopRed: Color = Color(RoyalPalette.STOP_RED)
    val PersonaPink: Color = Color(RoyalPalette.PERSONA_PINK)
    val Tertiary: Color = Color(RoyalPalette.TERTIARY_PINK)
    val LavenderTint: Color = Color(RoyalPalette.LAVENDER_TINT)
    val DeepPurple: Color = Color(RoyalPalette.DEEP_PURPLE)
    val TealSoft: Color = Color(RoyalPalette.TEAL_SOFT)
    val DocPurple: Color = Color(RoyalPalette.DOC_PURPLE)

    /** On-gold content (gold buttons/badges): navy, never white (white on gold is unreadable). */
    val OnAccent: Color = Color(RoyalPalette.ROYAL_NAVY)

    /**
     * Display font for headings (Poppins ExtraBold/Bold, OFL — see
     * res/font/poppins_display.xml). Use for headings, the app title and
     * selected tab labels only; body text keeps the system font.
     */
    val DisplayFont: FontFamily = FontFamily(
        Font(R.font.poppins_display, FontWeight.Bold),
        Font(R.font.poppins_display, FontWeight.ExtraBold)
    )
}

/**
 * 1.54.0 (P4-1) — shared section heading: display font, extra bold,
 * royal navy. One place to change every screen's heading style.
 */
@Composable
fun SectionTitle(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 20.sp
) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold,
        fontFamily = JarvisTheme.DisplayFont,
        color = JarvisTheme.Primary
    )
}

/**
 * 1.54.0 (P4-2) — trust strip for the Command tab: a verified badge, the
 * app version, the "on-device" privacy line and a secure-connection
 * indicator. Everything it says is a standing product fact (on-device
 * data, no card, no hidden charges); the version comes from BuildConfig,
 * never a hardcoded string.
 */
@Composable
fun TrustStrip(modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisTheme.Cream),
        border = BorderStroke(1.dp, JarvisTheme.Accent),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = JarvisTheme.Accent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Verified",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = JarvisTheme.DisplayFont,
                    color = JarvisTheme.Primary
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "${BuildConfig.VERSION_NAME} (vc ${BuildConfig.VERSION_CODE})",
                    fontSize = 11.sp,
                    color = JarvisTheme.Muted
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 2.dp)
            ) {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = null,
                    tint = JarvisTheme.Success,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "On-device • No card • No hidden charges • Secure connection",
                    fontSize = 11.sp,
                    color = JarvisTheme.Muted
                )
            }
        }
    }
}
