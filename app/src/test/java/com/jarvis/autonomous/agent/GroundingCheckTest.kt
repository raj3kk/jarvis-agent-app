package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundingCheckTest {

    @Test fun `normalize folds thousands separators and case`() {
        assertEquals("price 1000", GroundingCheck.normalize("Price 1,000"))
        assertEquals("price 499", GroundingCheck.normalize("PRICE\u200B 499"))
    }

    @Test fun `a quoted claim found on screen is grounded`() {
        val result = GroundingCheck.check(
            "The price is \"499\" rupees",
            listOf("Price 499", "Buy now")
        )
        assertEquals(1, result.checked)
        assertEquals(1, result.grounded)
        assertTrue(result.allGrounded)
    }

    @Test fun `a claim not on screen is ungrounded`() {
        val result = GroundingCheck.check(
            "The price is \"999\" rupees",
            listOf("Price 499", "Buy now")
        )
        assertEquals(1, result.checked)
        assertEquals(0, result.grounded)
        assertEquals(listOf("999"), result.ungrounded)
        assertFalse(result.allGrounded)
    }

    @Test fun `a bare year is not a claim`() {
        val result = GroundingCheck.check("Copyright 2026", listOf("Something else"))
        assertTrue(result.nothingToCheck)
    }

    @Test fun `claims are checked per line, never joined`() {
        val result = GroundingCheck.check(
            "It says \"499\" and \"Delhi\"",
            listOf("Price 499", "City Delhi")
        )
        assertEquals(2, result.checked)
        assertTrue(result.allGrounded)
    }

    @Test fun `extractClaims dedupes`() {
        val claims = GroundingCheck.extractClaims("Price \"499\" is 499")
        assertEquals(listOf("499"), claims)
    }
}
