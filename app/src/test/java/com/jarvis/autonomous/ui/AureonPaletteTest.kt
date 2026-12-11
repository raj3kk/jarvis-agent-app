package com.jarvis.autonomous.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.68.0 — pure JVM tests for the AUREON palette (replaces the
 * 1.54.0 RoyalPaletteTest). No Android, no I/O: the palette is
 * plain ints + WCAG contrast math.
 */
class AureonPaletteTest {

    @Test
    fun aureonCoreIsExact() {
        // Black + beige + maroon. Maroon #7E101D is sampled from
        // the user's screenshot (median AND mode of the maroon
        // pixels — see AureonPalette header), per the 2026-12-11
        // ~13:08 IST clarification: third colour as displayed.
        assertEquals(0xFF000000.toInt(), AureonPalette.AUREON_BLACK)
        assertEquals(0xFFECD3B5.toInt(), AureonPalette.AUREON_BEIGE)
        assertEquals(0xFF7E101D.toInt(), AureonPalette.AUREON_MAROON)
        assertEquals(0xFF000000.toInt(), AureonPalette.AUREON_INK)
        assertEquals(0xFFECD3B5.toInt(), AureonPalette.AUREON_ON_DARK)
        assertEquals(0xFFECD3B5.toInt(), AureonPalette.AUREON_ON_ACCENT)
    }

    @Test
    fun noTokenEqualsARoyalValue() {
        // The retired royal palette (navy, gold, gold-dark, cream,
        // ink, muted, border, white surface) must not survive
        // anywhere in the theme — a token equal to one of these is
        // a missed replacement. The old warm/earthy values stay
        // forbidden too (they were forbidden before 1.68.0).
        val forbidden = setOf<Int>(
            0xFF0A1128.toInt(),
            0xFFC9A227.toInt(),
            0xFF8A6D1B.toInt(),
            0xFFFFF8E7.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF1A1A2E.toInt(),
            0xFF5B6478.toInt(),
            0xFFE7E0D2.toInt(),
            0xFFB85C38.toInt(),
            0xFF2E7D5B.toInt(),
            0xFF8A7A70.toInt(),
            0xFF3B2F2A.toInt(),
            0xFFFFF1DC.toInt(),
            0xFF8D4A2B.toInt(),
            0xFF5C4A3A.toInt(),
            0xFFFFF8ED.toInt(),
            0xFFEAF3EC.toInt(),
            0xFF5C7A4A.toInt(),
            0xFFD9EAD3.toInt(),
            0xFFF5D6C6.toInt(),
            0xFFFFE0B2.toInt(),
            0xFFFFD54F.toInt(),
            0xFFFFF8F0.toInt(),
            0xFF8A2F2F.toInt(),
            0xFF1A1423.toInt(),
            0xFFF5D6D6.toInt(),
            0xFFFCE8E6.toInt(),
            0xFF78909C.toInt(),
            0xFFB0BEC5.toInt(),
            0xFF2979FF.toInt(),
            0xFFCFD8DC.toInt(),
            0xFF7A5A00.toInt(),
            0xFFFF5252.toInt(),
            0xFFE8DCC8.toInt(),
        )
        for (token in AureonPalette.ALL) {
            assertFalse(
                "token 0x%08X is a forbidden royal/legacy value".format(token),
                forbidden.contains(token)
            )
        }
    }

    @Test
    fun allTokensAreOpaqueAndDistinct() {
        assertTrue(AureonPalette.ALL.isNotEmpty())
        for (token in AureonPalette.ALL) {
            assertEquals("token 0x%08X must be opaque".format(token), 0xFF, (token ushr 24) and 0xFF)
        }
        assertEquals(
            "two tokens share a value — one is redundant",
            AureonPalette.ALL.size, AureonPalette.ALL.toSet().size
        )
    }

    @Test
    fun bodyTextContrastOnBeige() {
        // WCAG AA normal text (>= 4.5) on the beige surface:
        // black/beige = 14.55, muted (#5E5448)/beige = 5.13.
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_INK, AureonPalette.AUREON_BEIGE) >= 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.MUTED, AureonPalette.AUREON_BEIGE) >= 4.5)
        assertEquals(
            14.55,
            AureonPalette.contrastRatio(AureonPalette.AUREON_BLACK, AureonPalette.AUREON_BEIGE),
            0.05
        )
    }

    @Test
    fun onDarkAndOnAccentTextIsReadable() {
        // Primary buttons / black surfaces: beige text on black.
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_ON_DARK, AureonPalette.AUREON_BLACK) >= 4.5)
        // Maroon (Accent) surfaces — selected drawer item/chip,
        // user chat bubble, 3D box: beige text on maroon = 7.35.
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_ON_ACCENT, AureonPalette.AUREON_MAROON) >= 4.5)
        assertEquals(
            7.35,
            AureonPalette.contrastRatio(AureonPalette.AUREON_BEIGE, AureonPalette.AUREON_MAROON),
            0.05
        )
        // Maroon text/borders on beige = 7.35 (Accent headings,
        // TrustStrip border, current-chat marker).
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_MAROON, AureonPalette.AUREON_BEIGE) >= 4.5)
    }

    @Test
    fun blackOnMaroonIsUnreadableSoItIsNeverUsedForText() {
        // Black on maroon (#7E101D) is 1.98:1 — this test pins WHY
        // the theme never puts black text on maroon (OnAccent is
        // beige) and never maroon text on black. If this ever
        // passes 4.5, the rule changes.
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_BLACK, AureonPalette.AUREON_MAROON) < 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_MAROON, AureonPalette.AUREON_BLACK) < 4.5)
        assertEquals(
            1.98,
            AureonPalette.contrastRatio(AureonPalette.AUREON_BLACK, AureonPalette.AUREON_MAROON),
            0.05
        )
    }

    @Test
    fun semanticTextColoursAreReadableOnBeige() {
        // Success darkened to #065F46 in the amendment (5.32:1 on
        // beige; the old #047857 was 3.80:1). StopRed darkened to
        // #B71C1C so beige STOP text is 4.55:1.
        assertTrue(AureonPalette.contrastRatio(AureonPalette.SUCCESS, AureonPalette.AUREON_BEIGE) >= 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.SPEAKING, AureonPalette.AUREON_BEIGE) >= 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.ERROR, AureonPalette.AUREON_BEIGE) >= 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.DEEP_PURPLE, AureonPalette.AUREON_BEIGE) >= 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_BEIGE, AureonPalette.STOP_RED) >= 4.5)
        assertTrue(AureonPalette.contrastRatio(AureonPalette.AUREON_BEIGE, AureonPalette.SUCCESS) >= 4.5)
    }

    @Test
    fun contrastRatioIsSymmetricAndBounded() {
        val ratio = AureonPalette.contrastRatio(AureonPalette.AUREON_INK, AureonPalette.AUREON_BEIGE)
        assertEquals(ratio, AureonPalette.contrastRatio(AureonPalette.AUREON_BEIGE, AureonPalette.AUREON_INK), 0.001)
        assertTrue(ratio > 1.0 && ratio <= 21.0)
        assertEquals(1.0, AureonPalette.contrastRatio(AureonPalette.AUREON_INK, AureonPalette.AUREON_INK), 0.001)
    }
}
