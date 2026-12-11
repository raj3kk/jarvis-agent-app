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
 * 1.68.0 — AUREON UI theme: the ONE central theme for the whole app.
 * Every screen references these tokens; no UI file carries a raw hex
 * any more (see [AureonPalette]). Replaces the 1.54.0 royal theme
 * (navy #0A1128 / gold #C9A227 / cream #FFF8E7 — retired by the
 * 2026-12-11 user order).
 *
 * Token roles (AUREON, amendment 2026-12-11 ~13:08 IST — third
 * colour is MAROON as displayed, sampled #7E101D, see
 * [AureonPalette]): Primary = black (app bars, primary buttons,
 * headings); Accent = maroon (borders that matter, highlights,
 * selected states, the user chat bubble, the 3D box — the old
 * "gold" role); Cream/Surface = beige (default surface / card
 * background; the property names are kept as role aliases so the
 * call sites need no edit); Ink = black body text (14.55:1 on
 * beige); Muted = black at 60% over beige (derived, not a fourth
 * colour); Border = black at 12% over beige (derived). OnDark =
 * beige on black (14.55:1); OnAccent = beige on maroon (7.35:1).
 * Black text on maroon (1.98:1) is never used. Pure white survives
 * ONLY inside camera/photo content, where it is content, not chrome.
 *
 * State colours (Speaking/Thinking/Executing/Error/Success/StopRed
 * and the persona pinks) are the §2.6 named exception — they encode
 * live machine state, not decoration, so they keep their colours
 * (Success/StopRed darkened one step for beige contrast — see
 * [AureonPalette]). Tints (SuccessTint/AmberTint/ErrorTint/
 * LavenderTint) are beige with a maroon border at the call site —
 * the tint colour itself is beige now.
 *
 * Display font: Playfair Display (OFL-1.1, bundled in res/font —
 * never downloaded at runtime) Bold/ExtraBold/Black for headings,
 * the app title and selected tab labels. Body/UI font: Montserrat
 * (OFL-1.1, bundled) Regular/Medium/Bold/ExtraBold — key lines
 * (buttons, sender names) use Bold/ExtraBold, long body text uses
 * Regular/Medium (readability first). Devanagari falls back to the
 * system font per-glyph (neither family covers Devanagari) — an
 * honest limit, recorded, not hidden.
 */
object JarvisTheme {
    val Primary: Color = Color(AureonPalette.AUREON_BLACK)
    /** Accent role — maroon (amendment: third colour as displayed). */
    val Accent: Color = Color(AureonPalette.AUREON_MAROON)
    /** Cream role — beige (kept name, repointed value). */
    val Cream: Color = Color(AureonPalette.AUREON_BEIGE)
    /** Surface role — beige (kept name, repointed value). */
    val Surface: Color = Color(AureonPalette.AUREON_BEIGE)
    val Ink: Color = Color(AureonPalette.AUREON_INK)
    val Muted: Color = Color.Black.copy(alpha = 0.6f)
    /** Black at 12% composited over beige (#D0BA9F, opaque) — the
     *  palette composite, not a translucent black: this token is
     *  also used as secondary text on black cards, where a
     *  translucent black would be invisible. */
    val Border: Color = Color(AureonPalette.BORDER)
    val Success: Color = Color(AureonPalette.SUCCESS)
    /** Tint role — now beige (the maroon border lives at the call site). */
    val SuccessTint: Color = Color(AureonPalette.AUREON_BEIGE)
    val Speaking: Color = Color(AureonPalette.SPEAKING)
    val Thinking: Color = Color(AureonPalette.THINKING)
    val Executing: Color = Color(AureonPalette.EXECUTING)
    /** Tint role — now beige. */
    val AmberTint: Color = Color(AureonPalette.AUREON_BEIGE)
    val Error: Color = Color(AureonPalette.ERROR)
    /** Tint role — now beige. */
    val ErrorTint: Color = Color(AureonPalette.AUREON_BEIGE)
    val StopRed: Color = Color(AureonPalette.STOP_RED)
    val PersonaPink: Color = Color(AureonPalette.PERSONA_PINK)
    val Tertiary: Color = Color(AureonPalette.TERTIARY_PINK)
    /** Tint role — now beige. */
    val LavenderTint: Color = Color(AureonPalette.AUREON_BEIGE)
    val DeepPurple: Color = Color(AureonPalette.DEEP_PURPLE)
    val TealSoft: Color = Color(AureonPalette.TEAL_SOFT)
    val DocPurple: Color = Color(AureonPalette.DOC_PURPLE)

    /** Canonical AUREON token names (same values as the roles above). */
    val AureonBlack: Color = Color(AureonPalette.AUREON_BLACK)
    val AureonBeige: Color = Color(AureonPalette.AUREON_BEIGE)
    val AureonMaroon: Color = Color(AureonPalette.AUREON_MAROON)
    val AureonInk: Color = Color(AureonPalette.AUREON_INK)

    /** Text/icons on black surfaces (beige — never white-on-black chrome). */
    val OnDark: Color = Color(AureonPalette.AUREON_ON_DARK)

    /** On-maroon content (Accent buttons/badges/bubbles): beige
     *  (7.35:1), never black (black on maroon is 1.98:1). */
    val OnAccent: Color = Color(AureonPalette.AUREON_ON_ACCENT)

    /**
     * Display font for headings (Playfair Display Bold/ExtraBold/
     * Black, OFL-1.1 — see res/font/playfair_display.xml). Use for
     * headings, the app title and selected tab labels only.
     */
    val DisplayFont: FontFamily = FontFamily(
        Font(R.font.playfair_display, FontWeight.Bold),
        Font(R.font.playfair_display, FontWeight.ExtraBold),
        Font(R.font.playfair_display, FontWeight.Black)
    )

    /**
     * Body/UI font (Montserrat Regular/Medium/Bold/ExtraBold,
     * OFL-1.1 — see res/font/montserrat.xml). Key lines use
     * Bold/ExtraBold, long body text Regular/Medium.
     */
    val BodyFont: FontFamily = FontFamily(
        Font(R.font.montserrat, FontWeight.Normal),
        Font(R.font.montserrat, FontWeight.Medium),
        Font(R.font.montserrat, FontWeight.Bold),
        Font(R.font.montserrat, FontWeight.ExtraBold)
    )
}

/**
 * 1.54.0 (P4-1) — shared section heading: display font, extra bold,
 * AUREON black. One place to change every screen's heading style.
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
 * 1.54.0 (P4-2) — trust strip (Jarvis Home tab 17 since the
 * 1.68.0 amendment; Command is chat-only): a verified badge, the
 * app version, the "on-device" privacy line and a secure-connection
 * indicator. Everything it says is a standing product fact (on-device
 * data, no card, no hidden charges); the version comes from BuildConfig,
 * never a hardcoded string. 1.68.0: colours via AUREON tokens only
 * (maroon border, black badge, black lock — the green lock tint follows
 * the theme; the lock keeps its meaning, its colour follows the theme).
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
                    tint = JarvisTheme.Primary,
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
                    tint = JarvisTheme.Ink,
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
