package com.jarvis.autonomous.ui

/**
 * 1.54.0 — Royal palette: the SINGLE source of truth for Jarvis colours.
 *
 * Royal / trusted / beautiful vibe (LIVE_3D_PLAN Phase 4, P4-1): royal deep
 * navy + gold accents on the creamy whitish base the user asked to keep
 * (standing order 2026-11-02). This replaces the old warm/earthy palette
 * (terracotta #B85C38, leaf green #2E7D5B, warm grey #8A7A70, dark brown
 * #3B2F2A) — no token here equals any of those legacy values.
 *
 * PURE Kotlin: no Android, no Compose imports, so it compiles in the local
 * JVM harness and in CI alike. The values are plain `val`s (not `const`):
 * Kotlin does not let a 0xFF...... hex literal conform to Int, so each
 * value is `0xFF......toInt()` — the same pattern WhiteboardView uses for
 * its pen colours. [JarvisTheme] (Compose) maps these ints to
 * [androidx.compose.ui.graphics.Color]; every UI file references the theme,
 * never a raw hex. [contrastRatio] is the WCAG relative-luminance ratio,
 * used by [RoyalPaletteTest] to prove text stays readable on cream.
 */
object RoyalPalette {
    // Royal core (LIVE_3D_PLAN §7c: navy #0A1128, gold #C9A227,
    // cream #FFF8E7, ink #1A1A2E).
    val ROYAL_NAVY: Int = 0xFF0A1128.toInt()
    val ROYAL_GOLD: Int = 0xFFC9A227.toInt()
    val GOLD_DARK: Int = 0xFF8A6D1B.toInt()
    val CREAM: Int = 0xFFFFF8E7.toInt()
    val SURFACE: Int = 0xFFFFFFFF.toInt()
    val INK: Int = 0xFF1A1A2E.toInt()
    val MUTED: Int = 0xFF5B6478.toInt()
    val BORDER: Int = 0xFFE7E0D2.toInt()

    // Semantic roles.
    val SUCCESS: Int = 0xFF047857.toInt()
    val SUCCESS_TINT: Int = 0xFFE6F2ED.toInt()
    val SPEAKING: Int = 0xFF1E40AF.toInt()
    val THINKING: Int = 0xFFD500F9.toInt()
    val EXECUTING: Int = 0xFFFFAB00.toInt()
    val AMBER_TINT: Int = 0xFFFFF3D6.toInt()
    val ERROR: Int = 0xFFB3261E.toInt()
    val ERROR_TINT: Int = 0xFFFDECEA.toInt()
    val STOP_RED: Int = 0xFFD32F2F.toInt()

    // Kept values (persona / state colours the plan documents as-is).
    val PERSONA_PINK: Int = 0xFFFF6EC7.toInt()
    val TERTIARY_PINK: Int = 0xFFE75480.toInt()
    val LAVENDER_TINT: Int = 0xFFF3E5F5.toInt()
    val DEEP_PURPLE: Int = 0xFF6A1B9A.toInt()
    val TEAL_SOFT: Int = 0xFF80CBC4.toInt()
    val DOC_PURPLE: Int = 0xFF5B4A8A.toInt()

    /** Every token, for the "no legacy warm value survives" test. */
    val ALL: List<Int> = listOf(
        ROYAL_NAVY, ROYAL_GOLD, GOLD_DARK, CREAM, SURFACE, INK, MUTED, BORDER,
        SUCCESS, SUCCESS_TINT, SPEAKING, THINKING, EXECUTING, AMBER_TINT,
        ERROR, ERROR_TINT, STOP_RED, PERSONA_PINK, TERTIARY_PINK,
        LAVENDER_TINT, DEEP_PURPLE, TEAL_SOFT, DOC_PURPLE
    )

    /**
     * WCAG 2.x contrast ratio between two ARGB colours (alpha ignored —
     * all tokens are opaque). 1.0 = identical, 21.0 = black on white.
     * Normal text needs >= 4.5, large/bold text >= 3.0.
     */
    fun contrastRatio(foreground: Int, background: Int): Double {
        fun luminance(argb: Int): Double {
            fun channel(c: Int): Double {
                val s = c / 255.0
                return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
            }
            val r = channel((argb shr 16) and 0xFF)
            val g = channel((argb shr 8) and 0xFF)
            val b = channel(argb and 0xFF)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        val l1 = luminance(foreground)
        val l2 = luminance(background)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
