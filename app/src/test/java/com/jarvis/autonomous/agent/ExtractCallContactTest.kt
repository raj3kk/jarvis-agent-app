package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — TalkerDispatcher.extractCallContact
 * unit tests (pure JVM). The quick-path call routing (C2):
 * Hinglish + English phrasings, "my friend" passes through
 * as a generic word (the engine maps it via prefs), a bare
 * verb names nobody (the engine asks "kisko?"), and non-call
 * turns return null.
 */
class ExtractCallContactTest {

    @Test
    fun hinglishKoCallForms() {
        assertEquals("rahul", TalkerDispatcher.extractCallContact("Rahul ko call karo"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("Rahul ko call lagao"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("Rahul ko phone karo"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("rahul ko phone lagao"))
    }

    @Test
    fun englishCallForms() {
        assertEquals("rahul", TalkerDispatcher.extractCallContact("call karo Rahul"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("call lagao Rahul"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("phone karo Rahul"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("dial Rahul"))
        assertEquals("rahul", TalkerDispatcher.extractCallContact("call Rahul"))
    }

    @Test
    fun genericWordPassesThrough() {
        assertEquals("my friend", TalkerDispatcher.extractCallContact("my friend ko call karo"))
        assertEquals("mere dost", TalkerDispatcher.extractCallContact("mere dost ko call karo"))
        assertEquals("9876543210", TalkerDispatcher.extractCallContact("call 9876543210"))
    }

    @Test
    fun bareVerbNamesNobody() {
        assertEquals("", TalkerDispatcher.extractCallContact("call karo"))
        assertEquals("", TalkerDispatcher.extractCallContact("call lagao"))
        assertEquals("", TalkerDispatcher.extractCallContact("call"))
        assertEquals("", TalkerDispatcher.extractCallContact("phone"))
    }

    @Test
    fun nonCallTurnsReturnNull() {
        assertNull(TalkerDispatcher.extractCallContact("call kaise karte hain"))
        assertNull(TalkerDispatcher.extractCallContact("youtube kholo"))
        assertNull(TalkerDispatcher.extractCallContact("rahul ko message bhejo"))
        assertNull(TalkerDispatcher.extractCallContact(""))
    }
}
