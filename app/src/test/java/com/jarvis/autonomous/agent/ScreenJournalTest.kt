package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenJournalTest {

    @Test fun `skeleton strips digits and sorts`() {
        assertEquals(listOf("buy", "search"), ScreenJournal.skeleton(listOf("Search", "Buy 2")))
    }

    @Test fun `isRevisit at 0_6 similarity`() {
        val skel = ScreenJournal.skeleton(listOf("Search", "Buy", "Cart"))
        assertTrue(ScreenJournal.isRevisit(skel, listOf("Search", "Buy", "Cart")))
        assertFalse(ScreenJournal.isRevisit(skel, listOf("Settings", "About")))
        assertFalse(ScreenJournal.isRevisit(emptyList(), listOf("Search")))
    }

    @Test fun `fold merges a revisit into one digest with visit count 2`() {
        val digests = ScreenJournal.fold(
            listOf(
                "com.whatsapp" to listOf("Search", "Buy", "Cart"),
                "com.whatsapp" to listOf("Search", "Buy", "Cart")
            )
        )
        assertEquals(1, digests.size)
        assertEquals(2, digests[0].visitCount)
    }

    @Test fun `toContextText marks a revisit`() {
        val digests = ScreenJournal.fold(
            listOf(
                "com.whatsapp" to listOf("Search", "Buy"),
                "com.whatsapp" to listOf("Search", "Buy")
            )
        )
        assertTrue(ScreenJournal.toContextText(digests).contains("Seen before, 2 visits"))
    }

    @Test fun `fold keeps at most 8 digests`() {
        val screens = (1..20).map { "app" to listOf("Screen $it") }
        assertTrue(ScreenJournal.fold(screens).size <= 8)
    }
}
