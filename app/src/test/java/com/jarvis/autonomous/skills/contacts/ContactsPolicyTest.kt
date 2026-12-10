package com.jarvis.autonomous.skills.contacts

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsPolicyTest {

    private fun ms(year: Int, month: Int, day: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day, 0, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun `lookup strips number phrasing`() {
        val q = ContactsPolicy.parseQuery("Raj ka number do")
        assertEquals(ContactsPolicy.Kind.LOOKUP, q.kind)
        assertEquals("Raj", q.name)
    }

    @Test
    fun `birthday list defaults to thirty days`() {
        val q = ContactsPolicy.parseQuery("agle mahine kiske birthday hain")
        assertEquals(ContactsPolicy.Kind.BIRTHDAYS, q.kind)
        assertEquals(30, q.days)
        assertEquals("", q.name)
    }

    @Test
    fun `birthday week window is seven days`() {
        val q = ContactsPolicy.parseQuery("is hafte kiska birthday hai")
        assertEquals(ContactsPolicy.Kind.BIRTHDAYS, q.kind)
        assertEquals(7, q.days)
    }

    @Test
    fun `named birthday narrows to one person`() {
        val q = ContactsPolicy.parseQuery("Raj ka birthday kab hai")
        assertEquals(ContactsPolicy.Kind.BIRTHDAYS, q.kind)
        assertEquals("Raj", q.name)
    }

    @Test
    fun `explicit note shape saves`() {
        val q = ContactsPolicy.parseQuery("NOTE:Raj Kumar:FormMitra, SCI window closed")
        assertEquals(ContactsPolicy.Kind.NOTE_SAVE, q.kind)
        assertEquals("Raj Kumar", q.name)
        assertEquals("FormMitra, SCI window closed", q.note)
    }

    @Test
    fun `free-text note shape saves`() {
        val q = ContactsPolicy.parseQuery("Raj ke liye note: SCI window closed")
        assertEquals(ContactsPolicy.Kind.NOTE_SAVE, q.kind)
        assertEquals("Raj", q.name)
        assertEquals("SCI window closed", q.note)
    }

    @Test
    fun `note read parses`() {
        val q = ContactsPolicy.parseQuery("Raj ka note dikhao")
        assertEquals(ContactsPolicy.Kind.NOTE_READ, q.kind)
        assertEquals("Raj", q.name)
    }

    @Test
    fun `days until birthday counts forward only`() {
        val now = ms(2026, 12, 9)
        assertEquals(0, ContactsPolicy.daysUntilBirthday(12, 9, now))
        assertEquals(6, ContactsPolicy.daysUntilBirthday(12, 15, now))
        assertEquals(27, ContactsPolicy.daysUntilBirthday(1, 5, now))
        // A passed date rolls to next year, never negative.
        assertTrue(ContactsPolicy.daysUntilBirthday(12, 1, now) > 300)
    }

    @Test
    fun `upcoming lists soonest first and formats honestly`() {
        val now = ms(2026, 12, 9)
        val birthdays = listOf(
            ContactsPolicy.ContactBirthday("Amit", 12, 20),
            ContactsPolicy.ContactBirthday("Raj", 12, 9),
            ContactsPolicy.ContactBirthday("Neha", 1, 15)
        )
        val list = ContactsPolicy.upcoming(birthdays, 30, now)
        assertEquals(2, list.size)
        assertEquals("Raj", list[0].name)
        assertEquals("aaj", list[0].whenWord)
        assertEquals("Amit", list[1].name)
        val line = ContactsPolicy.formatUpcoming(list, 30, "")
        assertTrue(line.contains("Raj — aaj"))
        assertTrue(line.contains("Amit — 11 din me"))
    }

    @Test
    fun `empty birthday list says so honestly`() {
        val line = ContactsPolicy.formatUpcoming(emptyList(), 30, "")
        assertTrue(line.contains("kisi ka birthday nahi hai"))
        val named = ContactsPolicy.formatUpcoming(emptyList(), 30, "Raj")
        assertTrue(named.contains("Raj ka birthday save nahi hai"))
    }

    @Test
    fun `notes round-trip case-insensitively and malformed reads empty`() {
        val notes = mapOf("Raj Kumar" to "FormMitra, SCI window closed")
        val json = ContactsPolicy.encodeNotes(notes)
        val back = ContactsPolicy.decodeNotes(json)
        assertEquals("FormMitra, SCI window closed", ContactsPolicy.noteFor(back, "raj kumar"))
        assertNull(ContactsPolicy.noteFor(back, "Amit"))
        assertTrue(ContactsPolicy.decodeNotes("{bad").isEmpty())
        assertTrue(ContactsPolicy.decodeNotes("").isEmpty())
    }
}
