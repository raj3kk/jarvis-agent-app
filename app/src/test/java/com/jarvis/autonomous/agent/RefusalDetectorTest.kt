package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — RefusalDetector unit tests (pure JVM).
 * The U1 re-ask fires only on a real refusal phrase — a line
 * that merely mentions "nahi" is not a refusal.
 */
class RefusalDetectorTest {

    @Test
    fun hinglishRefusalsDetected() {
        assertTrue(RefusalDetector.isRefusalLine("Main nahi kar sakta, ye mere bas ki baat nahi."))
        assertTrue(RefusalDetector.isRefusalLine("Mere paas iska option nahi hai."))
        assertTrue(RefusalDetector.isRefusalLine("Main call nahi kar sakta."))
        assertTrue(RefusalDetector.isRefusalLine("Mujhse nahi hoga bhai."))
        assertEquals("main nahi kar sakta", RefusalDetector.findRefusal("Main nahi kar sakta."))
    }

    @Test
    fun englishRefusalsDetected() {
        assertTrue(RefusalDetector.isRefusalLine("I can't do that."))
        assertTrue(RefusalDetector.isRefusalLine("I don't have the option to call."))
        assertTrue(RefusalDetector.isRefusalLine("I have no option here."))
        assertTrue(RefusalDetector.isRefusalLine("I'm not able to open it."))
        assertEquals("i can't", RefusalDetector.findRefusal("Sorry, I can't help with that."))
    }

    @Test
    fun nonRefusalsNotDetected() {
        // "nahi" alone is not a refusal — a missing file, a
        // failed lookup, a question about ability.
        assertFalse(RefusalDetector.isRefusalLine("Ye file nahi mili."))
        assertFalse(RefusalDetector.isRefusalLine("Kya tum ye kar sakte ho?"))
        assertFalse(RefusalDetector.isRefusalLine("Ho gaya bhai, kaam khatm."))
        assertFalse(RefusalDetector.isRefusalLine(""))
        assertFalse(RefusalDetector.isRefusalLine("   "))
        assertNull(RefusalDetector.findRefusal("Kaam ho raha hai."))
    }

    @Test
    fun curlyApostropheNormalised() {
        assertTrue(RefusalDetector.isRefusalLine("I can’t do that."))
    }
}
