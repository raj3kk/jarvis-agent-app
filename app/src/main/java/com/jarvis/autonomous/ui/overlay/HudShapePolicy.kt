package com.jarvis.autonomous.ui.overlay

import kotlin.math.roundToInt

/**
 * 1.38.0 — HUD shape state machine + transparency mapping (pure).
 *
 * The user's spec: the HUD is a CIRCLE by default (small icon); tap it
 * -> it becomes a SQUARE (expanded); any tap inside the square
 * (re)starts a 10-second countdown -> it shrinks back to a small circle
 * icon. While a permission request is pending (unanswered), the
 * auto-collapse timer is SUSPENDED — the HUD must not vanish under a
 * question the user has not answered yet.
 *
 * Transparency is a root-view alpha multiplier, 0.4–1.0 (never below
 * 0.4, so the HUD stays visible and tappable), default 1.0 (the exact
 * current look). The SeekBar in the square panel maps 0..100 onto it.
 *
 * Pure so the harness can test it: no Android imports, no time source
 * (the overlay owns the Handler/coroutine that fires TIMER_FIRED).
 */
object HudShapePolicy {

    /** The two HUD shapes. */
    enum class Shape { CIRCLE, SQUARE }

    /** Auto-collapse delay after a tap inside the square. */
    const val AUTO_COLLAPSE_MS: Long = 10_000L

    /** Alpha floor / ceiling / default for the transparency control. */
    const val MIN_ALPHA: Float = 0.4f
    const val MAX_ALPHA: Float = 1.0f
    const val DEFAULT_ALPHA: Float = 1.0f

    /** Events the overlay feeds into [next]. */
    enum class ShapeEvent {
        CIRCLE_TAP,
        SQUARE_TAP,
        COLLAPSE_TAP,
        TIMER_FIRED,
        PERMISSION_ARRIVED,
        PERMISSION_ANSWERED
    }

    /** The shape after the event, and whether the auto-collapse timer
     *  should be (re)started. */
    data class ShapeDecision(val shape: Shape, val timerRunning: Boolean)

    /**
     * Pure transition. [permissionPending] is whether a permission
     * request is currently unanswered — it suspends the timer and
     * holds the square open.
     */
    fun next(current: Shape, event: ShapeEvent, permissionPending: Boolean): ShapeDecision {
        return when (event) {
            ShapeEvent.CIRCLE_TAP -> ShapeDecision(Shape.SQUARE, !permissionPending)
            ShapeEvent.SQUARE_TAP -> ShapeDecision(Shape.SQUARE, !permissionPending)
            ShapeEvent.COLLAPSE_TAP -> ShapeDecision(Shape.CIRCLE, false)
            ShapeEvent.TIMER_FIRED -> if (permissionPending) {
                // Defensive: the timer only runs when no permission
                // is pending, so this should not happen — but a
                // stale fire must never collapse under a question.
                ShapeDecision(Shape.SQUARE, false)
            } else {
                ShapeDecision(Shape.CIRCLE, false)
            }
            ShapeEvent.PERMISSION_ARRIVED -> ShapeDecision(Shape.SQUARE, false)
            ShapeEvent.PERMISSION_ANSWERED -> if (current == Shape.SQUARE) {
                ShapeDecision(Shape.SQUARE, true)
            } else {
                ShapeDecision(Shape.CIRCLE, false)
            }
        }
    }

    /** SeekBar 0..100 -> alpha 0.4..1.0 (linear). */
    fun alphaFromSeek(progress: Int): Float {
        val p = progress.coerceIn(0, 100) / 100f
        return MIN_ALPHA + p * (MAX_ALPHA - MIN_ALPHA)
    }

    /** Alpha 0.4..1.0 -> SeekBar 0..100. Rounds (never truncates):
     *  float arithmetic makes (0.7 - 0.4) / 0.6 * 100 come out as
     *  49.999996, which a toInt() would wrongly floor to 49. */
    fun seekFromAlpha(alpha: Float): Int {
        val a = alpha.coerceIn(MIN_ALPHA, MAX_ALPHA)
        return (((a - MIN_ALPHA) / (MAX_ALPHA - MIN_ALPHA)) * 100f).roundToInt()
    }

    /** Clamp a persisted / incoming alpha to the visible range. */
    fun clampAlpha(alpha: Float): Float = alpha.coerceIn(MIN_ALPHA, MAX_ALPHA)
}
