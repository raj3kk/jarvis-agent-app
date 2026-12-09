package com.jarvis.autonomous.skills.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.42.0 (N7 translation — cat-translation): pure tag logic. */
class TranslatePolicyTest {

    @Test
    fun normalizeTagMapsFriendlyNames() {
        assertEquals("hi", TranslatePolicy.normalizeTag("Hindi"))
        assertEquals("hi", TranslatePolicy.normalizeTag(" hindi "))
        assertEquals("en", TranslatePolicy.normalizeTag("EN"))
        assertEquals("en", TranslatePolicy.normalizeTag("english"))
        assertEquals("auto", TranslatePolicy.normalizeTag("auto"))
        assertEquals("auto", TranslatePolicy.normalizeTag("AUTO"))
        assertEquals("mr", TranslatePolicy.normalizeTag("marathi"))
        assertEquals("", TranslatePolicy.normalizeTag(""))
        // Hinglish is deliberately NOT mapped (no ML Kit model;
        // mapping it to Hindi would guess wrong — see the policy).
        assertEquals("hinglish", TranslatePolicy.normalizeTag("hinglish"))
    }

    @Test
    fun tagShapeValidation() {
        assertTrue(TranslatePolicy.isValidTag("hi"))
        assertTrue(TranslatePolicy.isValidTag("en"))
        assertTrue(TranslatePolicy.isValidTag("en-US"))
        assertTrue(TranslatePolicy.isValidTag("auto"))
        assertFalse(TranslatePolicy.isValidTag(""))
        assertFalse(TranslatePolicy.isValidTag("hinglish"))
        // A friendly name normalises first, so "hindi" is valid.
        assertTrue(TranslatePolicy.isValidTag("hindi"))
        assertFalse(TranslatePolicy.isValidTag("e"))
        assertFalse(TranslatePolicy.isValidTag("english1"))
    }

    @Test
    fun pairValidation() {
        assertTrue(TranslatePolicy.isValidPair("auto", "hi"))
        assertTrue(TranslatePolicy.isValidPair("en", "hi"))
        assertTrue(TranslatePolicy.isValidPair("hi", "en"))
        assertFalse(TranslatePolicy.isValidPair("hi", "hi"))
        assertFalse(TranslatePolicy.isValidPair("hi", "auto"))
        assertFalse(TranslatePolicy.isValidPair("", "hi"))
        assertFalse(TranslatePolicy.isValidPair("hi", ""))
        assertFalse(TranslatePolicy.isValidPair("hinglish", "hi"))
    }

    @Test
    fun textValidation() {
        assertTrue(TranslatePolicy.isValidText("good morning"))
        assertFalse(TranslatePolicy.isValidText(""))
        assertFalse(TranslatePolicy.isValidText("   "))
        assertFalse(TranslatePolicy.isValidText("x".repeat(501)))
        assertTrue(TranslatePolicy.isValidText("x".repeat(500)))
    }

    @Test
    fun displayNames() {
        assertEquals("Hindi", TranslatePolicy.displayName("hi"))
        assertEquals("English", TranslatePolicy.displayName("en"))
        assertEquals("auto-detect", TranslatePolicy.displayName("auto"))
        assertEquals("xx", TranslatePolicy.displayName("xx"))
    }

    @Test
    fun modelMissingLineNamesLanguageAndDownload() {
        val line = TranslatePolicy.modelMissingLine("hi")
        assertTrue(line.contains("Hindi"))
        assertTrue(line.contains("download"))
    }

    @Test
    fun translatedLineNamesBothLanguages() {
        val line = TranslatePolicy.translatedLine("en", "hi", "सुप्रभात")
        assertTrue(line.contains("English"))
        assertTrue(line.contains("Hindi"))
        assertTrue(line.contains("सुप्रभात"))
    }
}
