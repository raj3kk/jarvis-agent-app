package com.jarvis.autonomous.agent

import android.graphics.Rect
import com.jarvis.autonomous.service.ScreenElement
import com.jarvis.autonomous.service.ScreenSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — SenseRound (Mika §4.1 extraction, display-scoped).
 *
 * NOTE: these run on the JVM (CI unit tests) where android.jar is
 * a stub: Rect(left, top, right, bottom) constructs fine but its
 * fields read 0, so SoM coordinates are asserted as RANGE-only
 * (0..1000) here — the real coordinate math is proven on the
 * phone (check 65-15/65-16). Counts, labels, skeleton and the
 * blank / not-connected signals are real even on the JVM.
 */
class SenseRoundTest {

    private fun element(
        id: Int,
        text: String,
        clickable: Boolean,
        editable: Boolean = false,
        left: Int = 0,
        top: Int = 0,
        right: Int = 100,
        bottom: Int = 50
    ) = ScreenElement(
        id = id,
        text = text,
        contentDesc = "",
        viewId = "",
        className = "android.widget.Button",
        isClickable = clickable,
        isEditable = editable,
        isScrollable = false,
        isPassword = false,
        centerX = (left + right) / 2,
        centerY = (top + bottom) / 2,
        bounds = Rect(left, top, right, bottom)
    )

    private fun snapshot(vararg elements: ScreenElement) = ScreenSnapshot(
        packageName = "com.whatsapp",
        elements = elements.toList(),
        hasSensitivePaymentPrompt = false,
        formattedTree = "WhatsApp\n"
    )

    @Test
    fun `build numbers clickable elements and passes displayId through`() {
        val result = SenseRound.build(
            snapshot(
                element(1, "Chats", clickable = true),
                element(2, "Search", clickable = true, editable = true)
            ),
            displayId = 5,
            screenW = 1080,
            screenH = 1920
        )
        assertEquals(5, result.displayId)
        assertEquals("com.whatsapp", result.packageName)
        assertFalse(result.isBlank)
        assertFalse(result.notConnected)
        assertEquals(2, result.somElements.size)
        assertEquals(1, result.somElements[0].id)
        assertEquals(2, result.somElements[1].id)
        assertEquals("Chats", result.somElements[0].label)
        assertTrue(result.skeletonHash.isNotBlank())
        for (el in result.somElements) {
            assertTrue(el.x in 0..1000)
            assertTrue(el.y in 0..1000)
            assertTrue(el.w in 0..1000)
            assertTrue(el.h in 0..1000)
        }
    }

    @Test
    fun `non-clickable non-editable elements are in the tree but not in SoM`() {
        val result = SenseRound.build(
            snapshot(
                element(1, "Header", clickable = false),
                element(2, "Send", clickable = true)
            )
        )
        assertEquals(1, result.somElements.size)
        assertEquals("Send", result.somElements[0].label)
        assertFalse(result.isBlank)
        assertTrue(SenseRound.toContextText(result).contains("Header"))
    }

    @Test
    fun `empty snapshot is blank`() {
        val result = SenseRound.build(snapshot())
        assertTrue(result.isBlank)
        assertFalse(result.notConnected)
        assertTrue(result.somElements.isEmpty())
    }

    @Test
    fun `not-connected snapshot is blank and flagged`() {
        val result = SenseRound.build(
            snapshot().copy(packageName = "AccessibilityService_Not_Connected")
        )
        assertTrue(result.isBlank)
        assertTrue(result.notConnected)
    }

    @Test
    fun `toContextText carries the tree and the SoM list`() {
        val result = SenseRound.build(
            snapshot(element(1, "Chats", clickable = true))
        )
        val text = SenseRound.toContextText(result)
        assertTrue(text.contains("Chats"))
        assertTrue(text.contains("1"))
    }

    @Test
    fun `main display id is 0`() {
        assertEquals(0, SenseRound.MAIN_DISPLAY_ID)
    }
}
