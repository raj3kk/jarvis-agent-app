package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppScreenMapTest {

    private fun el(anchor: String, label: String, role: String = "button") =
        AppScreenMap.AppElement(anchor, role, label, 0, 0, 100, 100)

    @Test fun `skeleton hash is order-independent and ignores digits`() {
        val a = AppScreenMap.skeletonHash("com.whatsapp", "Chat", listOf("Price 499", "Buy"))
        val b = AppScreenMap.skeletonHash("com.whatsapp", "Chat", listOf("Buy", "Price 599"))
        assertEquals(a, b)
    }

    @Test fun `screenKindFor names a login screen`() {
        assertEquals("login", AppScreenMap.screenKindFor("WhatsApp", listOf("Enter password", "Next")))
        assertEquals("settings", AppScreenMap.screenKindFor("Settings", listOf("About", "Help")))
    }

    @Test fun `matchEntry reuses the same screen and refuses a changed one`() {
        val elements = listOf(el("a1", "Search"), el("a2", "Buy"), el("a3", "Cart"), el("a4", "Profile"))
        val map = AppScreenMap.grow(
            AppScreenMap.AppMap(), "com.whatsapp", "Chat", "list",
            AppScreenMap.skeletonHash("com.whatsapp", "Chat", elements.map { it.anchor }),
            elements, 1000L
        )
        assertEquals(1, AppScreenMap.matchEntry(map, "com.whatsapp", "list", elements)?.useCount)
        assertNull(
            AppScreenMap.matchEntry(
                map, "com.whatsapp", "list",
                listOf(el("b1", "Settings"), el("b2", "About"), el("b3", "Help"), el("b4", "Logout"))
            )
        )
    }

    @Test fun `recognize names a known screen and reports a new one`() {
        val elements = listOf(el("a1", "Search"), el("a2", "Buy"), el("a3", "Cart"))
        val hash = AppScreenMap.skeletonHash("com.whatsapp", "Chat", elements.map { it.anchor })
        val map = AppScreenMap.grow(AppScreenMap.AppMap(), "com.whatsapp", "Chat", "list", hash, elements, 1000L)
        val (known, knownLine) = AppScreenMap.recognize(map, "com.whatsapp", hash, elements)
        assertEquals("list", known?.screenKind)
        assertTrue(knownLine.contains("Recognised"))
        val (unknown, unknownLine) = AppScreenMap.recognize(map, "com.whatsapp", "deadbeef", elements)
        assertNull(unknown)
        assertTrue(unknownLine.contains("New screen"))
    }

    @Test fun `store roundtrip preserves the map`() {
        val elements = listOf(el("a1", "Search"), el("a2", "Buy"), el("a3", "Cart"))
        val map = AppScreenMap.grow(
            AppScreenMap.AppMap(), "com.whatsapp", "Chat", "list",
            AppScreenMap.skeletonHash("com.whatsapp", "Chat", elements.map { it.anchor }),
            elements, 1000L
        )
        val json = AppScreenMapStore.toJson(map)
        val back = AppScreenMapStore.fromJson(json)
        assertEquals(1, back.entries.size)
        assertEquals("com.whatsapp", back.entries.values.first().pkg)
        assertEquals(3, back.entries.values.first().elements.size)
    }

    @Test fun `store fromJson is safe on garbage`() {
        assertTrue(AppScreenMapStore.fromJson("not json").entries.isEmpty())
        assertTrue(AppScreenMapStore.fromJson(null).entries.isEmpty())
        assertEquals("", AppScreenMapStore.toJson(AppScreenMap.AppMap()))
    }

    @Test fun `toContextText lists the elements`() {
        val entry = AppScreenMap.AppScreenEntry(
            "com.whatsapp", "Chat", "list", "abc",
            listOf(el("a1", "Search"), el("a2", "Buy")), 1000L, 2
        )
        val text = AppScreenMap.toContextText(entry)
        assertTrue(text.contains("App Screen Map"))
        assertTrue(text.contains("Search"))
        assertTrue(text.contains("2 baar"))
    }
}
