package com.jarvis.autonomous.ui

/**
 * 1.68.0 — AUREON palette: the SINGLE source of truth for Jarvis colours.
 *
 * Replaces the 1.54.0 royal palette (royal deep navy #0A1128, gold
 * #C9A227, cream #FFF8E7 — all retired by the 2026-12-11 user order
 * "whole app in the 3 AUREON colours").
 *
 * Third colour = MAROON (user clarification 2026-12-11 ~13:08 IST,
 * amendment to PR #70): the third swatch as DISPLAYED is maroon,
 * not the written light-grey code next to it. Sampled from the
 * user's screenshot (IMG_20261211_130652.jpg, 296x1088): maroon-ish
 * pixels (R>60, R>2G, R>1.5B) = 71,502 of 322,048; per-channel
 * median AND mode are both (126, 16, 29) = #7E101D (the single
 * most common pixel, 36,109 occurrences). [AUREON_MAROON] is that
 * sampled value — no eyeball adjustment.
 *
 * Roles after the amendment (a value swap alone would have put
 * black text on maroon at 1.98:1 — unreadable — so the roles were
 * re-assigned, not just re-valued):
 * - Primary / Ink = black #000000 (app bars, primary buttons, body
 *   text). Black on beige = 14.55:1.
 * - Cream / Surface / tints = beige #ECD3B5 (default surface / card
 *   background). Black text on it = 14.55:1.
 * - Accent = maroon #7E101D (borders that matter, highlights,
 *   selected states, the user chat bubble, the 3D box). Maroon on
 *   beige = 7.35:1; beige on maroon = 7.35:1.
 * - OnDark = beige (text/icons on black). Beige on black = 14.55:1.
 * - OnAccent = beige (text/icons on maroon). Beige on maroon =
 *   7.35:1. Black on maroon (1.98:1) is NEVER used for text —
 *   [AureonPaletteTest] pins that.
 *
 * PURE Kotlin: no Android, no Compose imports, so it compiles in the
 * local JVM harness and in CI alike. The values are plain `val`s
 * (not `const`): Kotlin does not let a 0xFF...... hex literal
 * conform to Int, so each value is `0xFF......toInt()` — the same
 * pattern WhiteboardView uses for its pen colours. [JarvisTheme]
 * (Compose) maps these ints to [androidx.compose.ui.graphics.Color];
 * every UI file references the theme, never a raw hex. [contrastRatio]
 * is the WCAG relative-luminance ratio, used by [AureonPaletteTest]
 * to prove text stays readable on beige / maroon / black.
 *
 * Aliases are deliberate, not duplicates: [AUREON_INK] and
 * [AUREON_BLACK] share a value today (body text may soften
 * independently of the primary), and [AUREON_ON_DARK] /
 * [AUREON_ON_ACCENT] share [AUREON_BEIGE]'s value (on-dark and
 * on-maroon text may change independently of surfaces). They are
 * separate tokens so either can move without touching the other.
 * [ALL] lists each DISTINCT value once, so the distinctness test
 * stays meaningful.
 *
 * Derived values are composites, not new colours: [MUTED] is black
 * at 60% composited over beige (#5E5448); [BORDER] is black at 12%
 * composited over beige (#D0BA9F). The Compose side uses the same
 * composites (see JarvisTheme).
 */
object AureonPalette {
    // AUREON core — black + beige + maroon (see header).
    val AUREON_BLACK: Int = 0xFF000000.toInt()
    val AUREON_BEIGE: Int = 0xFFECD3B5.toInt()
    /** Third colour: maroon as displayed, sampled #7E101D. */
    val AUREON_MAROON: Int = 0xFF7E101D.toInt()
    /** Text/icons on black surfaces — beige today. */
    val AUREON_ON_DARK: Int = 0xFFECD3B5.toInt()
    /** Text/icons on maroon (Accent) surfaces — beige today. */
    val AUREON_ON_ACCENT: Int = 0xFFECD3B5.toInt()
    /** Body text — same value as black today. */
    val AUREON_INK: Int = 0xFF000000.toInt()

    // Derived (composites, not new colours).
    /** Black at 60% over beige. */
    val MUTED: Int = 0xFF5E5448.toInt()
    /** Black at 12% over beige. */
    val BORDER: Int = 0xFFD0BA9F.toInt()

    // Semantic / state colours (1.68.0 §2.6 named exception — they
    // encode live machine state, not decoration, so they keep their
    // state colours: a red error that turns beige stops being
    // readable as an error). Amendment: SUCCESS and STOP_RED are
    // darkened one step so they stay >= 4.5:1 on the new beige
    // surface (the old #047857 was 3.80:1 on beige; beige text on
    // the old #D32F2F STOP button was 3.45:1). #065F46 on beige =
    // 5.32:1; beige on #B71C1C = 4.55:1.
    val SUCCESS: Int = 0xFF065F46.toInt()
    val SPEAKING: Int = 0xFF1E40AF.toInt()
    val THINKING: Int = 0xFFD500F9.toInt()
    val EXECUTING: Int = 0xFFFFAB00.toInt()
    val ERROR: Int = 0xFFB3261E.toInt()
    val STOP_RED: Int = 0xFFB71C1C.toInt()

    // Kept values (persona / state colours, as-is).
    val PERSONA_PINK: Int = 0xFFFF6EC7.toInt()
    val TERTIARY_PINK: Int = 0xFFE75480.toInt()
    val DEEP_PURPLE: Int = 0xFF6A1B9A.toInt()
    val TEAL_SOFT: Int = 0xFF80CBC4.toInt()
    val DOC_PURPLE: Int = 0xFF5B4A8A.toInt()

    /** Every DISTINCT token value, for the "no legacy value survives" test. */
    val ALL: List<Int> = listOf(
        AUREON_BLACK, AUREON_BEIGE, AUREON_MAROON, MUTED, BORDER,
        SUCCESS, SPEAKING, THINKING, EXECUTING, ERROR, STOP_RED,
        PERSONA_PINK, TERTIARY_PINK, DEEP_PURPLE, TEAL_SOFT, DOC_PURPLE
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
