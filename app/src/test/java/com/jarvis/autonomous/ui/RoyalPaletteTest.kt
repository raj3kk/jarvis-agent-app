package com.jarvis.autonomous.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.54.0 — pure JVM tests for the royal palette (LIVE_3D_PLAN Phase 4).
 * No Android, no I/O: the palette is plain ints + WCAG contrast math.
 */
class RoyalPaletteTest {

    @Test
    fun royalCoreIsExact() {
        assertEquals(0xFF0A1128.toInt(), RoyalPalette.ROYAL_NAVY)
        assertEquals(0xFFC9A227.toInt(), RoyalPalette.ROYAL_GOLD)
        assertEquals(0xFFFFF8E7.toInt(), RoyalPalette.CREAM)
        assertEquals(0xFF1A1A2E.toInt(), RoyalPalette.INK)
    }

    @Test
    fun noTokenEqualsALegacyWarmValue() {
        // Old warm/earthy palette (terracotta, leaf green, warm grey,
        // dark brown + their tints) must not survive anywhere in the
        // theme — a token equal to one of these is a missed replacement.
        val legacy = setOf<Int>(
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
        for (token in RoyalPalette.ALL) {
            assertFalse(
                "token 0x%08X is a legacy warm value".format(token),
                legacy.contains(token)
            )
        }
    }

    @Test
    fun allTokensAreOpaqueAndDistinct() {
        assertTrue(RoyalPalette.ALL.isNotEmpty())
        for (token in RoyalPalette.ALL) {
            assertEquals("token 0x%08X must be opaque".format(token), 0xFF, (token ushr 24) and 0xFF)
        }
        assertEquals(
            "two tokens share a value — one is redundant",
            RoyalPalette.ALL.size, RoyalPalette.ALL.toSet().size
        )
    }

    @Test
    fun bodyTextContrastOnCreamAndSurface() {
        // WCAG AA normal text (>= 4.5) for the two main text colours.
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.INK, RoyalPalette.CREAM) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.INK, RoyalPalette.SURFACE) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.MUTED, RoyalPalette.CREAM) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.MUTED, RoyalPalette.SURFACE) >= 4.5)
    }

    @Test
    fun whiteOnNavyAndGoldDarkOnCreamAreReadable() {
        // Primary buttons (white text on navy) and gold-dark text on cream.
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.SURFACE, RoyalPalette.ROYAL_NAVY) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.GOLD_DARK, RoyalPalette.CREAM) >= 4.5)
    }

    @Test
    fun semanticTextColoursAreReadableOnCream() {
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.SUCCESS, RoyalPalette.CREAM) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.SPEAKING, RoyalPalette.CREAM) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.ERROR, RoyalPalette.CREAM) >= 4.5)
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.DEEP_PURPLE, RoyalPalette.CREAM) >= 4.5)
    }

    @Test
    fun goldAccentOnNavyIsReadable() {
        // Gold accents (selected tab, badges) on navy surfaces.
        assertTrue(RoyalPalette.contrastRatio(RoyalPalette.ROYAL_GOLD, RoyalPalette.ROYAL_NAVY) >= 4.5)
    }

    @Test
    fun contrastRatioIsSymmetricAndBounded() {
        val ratio = RoyalPalette.contrastRatio(RoyalPalette.INK, RoyalPalette.CREAM)
        assertEquals(ratio, RoyalPalette.contrastRatio(RoyalPalette.CREAM, RoyalPalette.INK), 0.001)
        assertTrue(ratio > 1.0 && ratio <= 21.0)
        assertEquals(1.0, RoyalPalette.contrastRatio(RoyalPalette.INK, RoyalPalette.INK), 0.001)
    }
}
