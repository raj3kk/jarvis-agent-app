package com.jarvis.autonomous.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.38.0 — pure JVM tests for the HUD shape state machine +
 * transparency mapping. No Android, no I/O.
 */
class HudShapePolicyTest {

    @Test
    fun circleTapExpandsToSquareAndStartsTimer() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.CIRCLE,
            HudShapePolicy.ShapeEvent.CIRCLE_TAP,
            permissionPending = false
        )
        assertEquals(HudShapePolicy.Shape.SQUARE, d.shape)
        assertTrue(d.timerRunning)
    }

    @Test
    fun squareTapRestartsTimer() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.SQUARE,
            HudShapePolicy.ShapeEvent.SQUARE_TAP,
            permissionPending = false
        )
        assertEquals(HudShapePolicy.Shape.SQUARE, d.shape)
        assertTrue(d.timerRunning)
    }

    @Test
    fun collapseTapShrinksImmediately() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.SQUARE,
            HudShapePolicy.ShapeEvent.COLLAPSE_TAP,
            permissionPending = false
        )
        assertEquals(HudShapePolicy.Shape.CIRCLE, d.shape)
        assertFalse(d.timerRunning)
    }

    @Test
    fun timerFiredCollapsesToCircle() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.SQUARE,
            HudShapePolicy.ShapeEvent.TIMER_FIRED,
            permissionPending = false
        )
        assertEquals(HudShapePolicy.Shape.CIRCLE, d.shape)
        assertFalse(d.timerRunning)
    }

    @Test
    fun pendingPermissionSuspendsTimerAndHoldsSquare() {
        // Circle tap while a permission is pending: expands, but
        // the timer does NOT start.
        val tap = HudShapePolicy.next(
            HudShapePolicy.Shape.CIRCLE,
            HudShapePolicy.ShapeEvent.CIRCLE_TAP,
            permissionPending = true
        )
        assertEquals(HudShapePolicy.Shape.SQUARE, tap.shape)
        assertFalse(tap.timerRunning)
        // A stale timer fire under a pending permission must NOT
        // collapse the HUD.
        val fired = HudShapePolicy.next(
            HudShapePolicy.Shape.SQUARE,
            HudShapePolicy.ShapeEvent.TIMER_FIRED,
            permissionPending = true
        )
        assertEquals(HudShapePolicy.Shape.SQUARE, fired.shape)
        assertFalse(fired.timerRunning)
    }

    @Test
    fun permissionArrivedAutoExpandsWithoutTimer() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.CIRCLE,
            HudShapePolicy.ShapeEvent.PERMISSION_ARRIVED,
            permissionPending = true
        )
        assertEquals(HudShapePolicy.Shape.SQUARE, d.shape)
        assertFalse(d.timerRunning)
    }

    @Test
    fun permissionAnsweredRestartsTimerInSquare() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.SQUARE,
            HudShapePolicy.ShapeEvent.PERMISSION_ANSWERED,
            permissionPending = false
        )
        assertEquals(HudShapePolicy.Shape.SQUARE, d.shape)
        assertTrue(d.timerRunning)
    }

    @Test
    fun permissionAnsweredInCircleStaysCircle() {
        val d = HudShapePolicy.next(
            HudShapePolicy.Shape.CIRCLE,
            HudShapePolicy.ShapeEvent.PERMISSION_ANSWERED,
            permissionPending = false
        )
        assertEquals(HudShapePolicy.Shape.CIRCLE, d.shape)
        assertFalse(d.timerRunning)
    }

    @Test
    fun autoCollapseDelayIsTenSeconds() {
        assertEquals(10_000L, HudShapePolicy.AUTO_COLLAPSE_MS)
    }

    @Test
    fun seekMapsToAlphaRange() {
        assertEquals(0.4f, HudShapePolicy.alphaFromSeek(0), 0.001f)
        assertEquals(1.0f, HudShapePolicy.alphaFromSeek(100), 0.001f)
        assertEquals(0.7f, HudShapePolicy.alphaFromSeek(50), 0.001f)
        // Out-of-range clamps, never below the 0.4 floor.
        assertEquals(0.4f, HudShapePolicy.alphaFromSeek(-10), 0.001f)
        assertEquals(1.0f, HudShapePolicy.alphaFromSeek(150), 0.001f)
    }

    @Test
    fun alphaMapsBackToSeek() {
        assertEquals(0, HudShapePolicy.seekFromAlpha(0.4f))
        assertEquals(100, HudShapePolicy.seekFromAlpha(1.0f))
        assertEquals(50, HudShapePolicy.seekFromAlpha(0.7f))
        assertEquals(0, HudShapePolicy.seekFromAlpha(0.1f))
        assertEquals(100, HudShapePolicy.seekFromAlpha(1.5f))
    }

    @Test
    fun clampAlphaKeepsVisibleRange() {
        assertEquals(0.4f, HudShapePolicy.clampAlpha(0.0f), 0.001f)
        assertEquals(1.0f, HudShapePolicy.clampAlpha(2.0f), 0.001f)
        assertEquals(0.85f, HudShapePolicy.clampAlpha(0.85f), 0.001f)
        assertEquals(1.0f, HudShapePolicy.DEFAULT_ALPHA, 0.001f)
    }
}
