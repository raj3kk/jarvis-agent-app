package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class UiTarsPolicyTest {

    @Test fun verdictIsRejectOnDevice() {
        assertEquals("REJECT_ON_DEVICE", UiTarsPolicy.VERDICT)
        assertFalse(UiTarsPolicy.shouldUseOnDevice())
        assertEquals("Apache-2.0", UiTarsPolicy.LICENSE)
    }

    @Test fun groundingRequestNeedsInstructionAndImage() {
        assertNull(UiTarsPolicy.groundingRequestJson("", "abc"))
        assertNull(UiTarsPolicy.groundingRequestJson("find login", ""))
        val req = UiTarsPolicy.groundingRequestJson("find the login button", "abc123")
        assertEquals("ByteDance-Seed/UI-TARS-1.5-7B", req!!.optString("model"))
        assertEquals("0-1000", req.optString("coordinate_space"))
    }

    @Test fun parseClickAction() {
        val a = UiTarsPolicy.parseAction("Thought: the login button is top right.\nclick(start_box='(712, 96)')")
        assertEquals("click", a!!.action)
        assertEquals(712, a.x)
        assertEquals(96, a.y)
    }

    @Test fun parseClickWithoutThought() {
        val a = UiTarsPolicy.parseAction("click(start_box='(0, 1000)')")
        assertEquals(0, a!!.x)
        assertEquals(1000, a.y)
    }

    @Test fun parseRejectsOutOfRangeCoords() {
        assertNull(UiTarsPolicy.parseAction("click(start_box='(1200, 50)')"))
        assertNull(UiTarsPolicy.parseAction("click(start_box='(50, -10)')"))
    }

    @Test fun parseRejectsNonClickActions() {
        assertNull(UiTarsPolicy.parseAction("type(start_box='(100, 100)', text='hello')"))
        assertNull(UiTarsPolicy.parseAction("scroll(start_box='(100, 100)', direction='down')"))
        assertNull(UiTarsPolicy.parseAction("wait()"))
    }

    @Test fun parseRejectsMalformed() {
        assertNull(UiTarsPolicy.parseAction(""))
        assertNull(UiTarsPolicy.parseAction("just some words"))
        assertNull(UiTarsPolicy.parseAction("click(start_box='(abc, 100)')"))
    }
}
