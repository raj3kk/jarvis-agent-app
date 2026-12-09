package com.jarvis.autonomous.browser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (a): Screen Map tests.
 */
class BrowserScreenMapTest {

    private fun inventory(
        url: String = "https://example.com/login",
        title: String = "Login",
        text: String = "Sign in to continue",
        forms: List<InventoryForm> = listOf(
            InventoryForm(0, "/login", listOf(InventoryField("email", "email", "email", "", "email")), "Sign in")
        ),
        links: List<InventoryLink> = emptyList(),
        searchJson: String = "[]"
    ) = PageInventory(
        url = url, title = title, text = text, forms = forms,
        links = links, searchResultsJson = searchJson
    )

    private fun el(selector: String, role: String = "button", label: String = "Login") =
        BrowserScreenMap.ScreenMapElement(selector, role, label, 100, 100, 200, 150)

    // ---- SCREEN_MAP_JS: never reads input values -----------------

    @Test
    fun `screen map JS never reads input values`() {
        assertFalse(BrowserScreenMap.SCREEN_MAP_JS.contains(".value"))
        assertFalse(BrowserScreenMap.SCREEN_MAP_JS.contains("input.value"))
    }

    @Test
    fun `screen map JS caps at 60 elements`() {
        assertTrue(BrowserScreenMap.SCREEN_MAP_JS.contains("out.length<60"))
    }

    // ---- screenKindFor -------------------------------------------

    @Test
    fun `search results page is search kind`() {
        val inv = inventory(
            url = "https://example.com/search?q=x", title = "Results",
            forms = emptyList(), searchJson = """[{"title":"a"}]"""
        )
        assertEquals("search", BrowserScreenMap.screenKindFor(inv))
    }

    @Test
    fun `page with a form is form kind`() {
        assertEquals("form", BrowserScreenMap.screenKindFor(inventory()))
    }

    @Test
    fun `checkout words plus pay action is checkout kind`() {
        val inv = inventory(
            url = "https://shop.example.com/checkout", title = "Checkout — pay now",
            text = "checkout pay now place order", forms = emptyList()
        )
        assertEquals("checkout", BrowserScreenMap.screenKindFor(inv))
    }

    @Test
    fun `payment words without a pay action are not checkout`() {
        // "price" alone is data, not a payment (same narrowing as
        // BrowserAgentPolicy 1.36.18 U7) — a price list is a list.
        val links = (1..12).map { InventoryLink(it, "item $it", "https://example.com/i$it") }
        val inv = inventory(
            url = "https://example.com/prices", title = "Prices",
            text = "price list", forms = emptyList(), links = links
        )
        assertEquals("list", BrowserScreenMap.screenKindFor(inv))
    }

    @Test
    fun `settings url is settings kind`() {
        val inv = inventory(
            url = "https://example.com/settings", title = "Settings",
            text = "", forms = emptyList()
        )
        assertEquals("settings", BrowserScreenMap.screenKindFor(inv))
    }

    @Test
    fun `bare page is unknown kind`() {
        val inv = inventory(url = "https://example.com/", title = "", text = "", forms = emptyList())
        assertEquals("unknown", BrowserScreenMap.screenKindFor(inv))
    }

    // ---- parseElements -------------------------------------------

    @Test
    fun `parseElements parses a JS result`() {
        val json = """[{"s":"#login","r":"button","l":"Login","x":100,"y":200,"x2":300,"y2":250}]"""
        val els = BrowserScreenMap.parseElements(json)
        assertNotNull(els)
        assertEquals(1, els!!.size)
        assertEquals("#login", els[0].selector)
        assertEquals("Login", els[0].label)
        assertNull(els[0].somNumber) // null until the P0 rebase fills it
    }

    @Test
    fun `parseElements drops out-of-range coords and blank labels`() {
        val json = """[
          {"s":"#a","r":"button","l":"Ok","x":0,"y":0,"x2":10,"y2":10},
          {"s":"#b","r":"button","l":"Bad","x":0,"y":0,"x2":9999,"y2":10},
          {"s":"#c","r":"button","l":"","x":0,"y":0,"x2":10,"y2":10}
        ]"""
        val els = BrowserScreenMap.parseElements(json)!!
        assertEquals(1, els.size)
        assertEquals("#a", els[0].selector)
    }

    @Test
    fun `parseElements returns null on malformed JSON`() {
        assertNull(BrowserScreenMap.parseElements("not json"))
        assertNull(BrowserScreenMap.parseElements(""))
        assertNull(BrowserScreenMap.parseElements(null))
    }

    // ---- matchEntry (reuse decision) ------------------------------

    private fun entry(site: String = "example.com", kind: String = "form") =
        BrowserScreenMap.ScreenMapEntry(
            site = site, url = "https://example.com/login", title = "Login",
            screenKind = kind,
            elements = listOf(el("#email", "input:email", "Email"), el("#pass", "input:password", "Password"), el("#go", "button", "Sign in")),
            useCount = 2
        )

    @Test
    fun `same screen reuses the map`() {
        val map = BrowserScreenMap.ScreenMap(
            mapOf(BrowserScreenMap.keyFor("example.com", "form") to entry())
        )
        val live = listOf(el("#email", "input:email", "Email"), el("#pass", "input:password", "Password"), el("#go", "button", "Sign in"))
        assertNotNull(BrowserScreenMap.matchEntry(map, "example.com", "form", live))
    }

    @Test
    fun `changed screen does not reuse`() {
        val map = BrowserScreenMap.ScreenMap(
            mapOf(BrowserScreenMap.keyFor("example.com", "form") to entry())
        )
        val live = listOf(el("#a", "button", "Alpha"), el("#b", "button", "Beta"), el("#c", "button", "Gamma"))
        assertNull(BrowserScreenMap.matchEntry(map, "example.com", "form", live))
    }

    @Test
    fun `different kind does not reuse`() {
        val map = BrowserScreenMap.ScreenMap(
            mapOf(BrowserScreenMap.keyFor("example.com", "form") to entry())
        )
        val live = listOf(el("#email", "input:email", "Email"), el("#pass", "input:password", "Password"), el("#go", "button", "Sign in"))
        assertNull(BrowserScreenMap.matchEntry(map, "example.com", "search", live))
    }

    @Test
    fun `fewer than 3 shared elements never reuses`() {
        val map = BrowserScreenMap.ScreenMap(
            mapOf(BrowserScreenMap.keyFor("example.com", "form") to entry())
        )
        val live = listOf(el("#email", "input:email", "Email"), el("#x", "button", "Other"))
        assertNull(BrowserScreenMap.matchEntry(map, "example.com", "form", live))
    }

    // ---- store JSON round-trip + LRU ------------------------------

    @Test
    fun `store JSON round-trips an entry with its somNumber`() {
        val withSom = entry().copy(
            elements = listOf(el("#go").copy(somNumber = 7))
        )
        val map = BrowserScreenMapStore.upsert(BrowserScreenMap.ScreenMap(), withSom)
        val json = BrowserScreenMapStore.toJson(map)
        val back = BrowserScreenMapStore.fromJson(json)
        val got = back.entries[BrowserScreenMap.keyFor("example.com", "form")]
        assertNotNull(got)
        assertEquals(7, got!!.elements[0].somNumber)
        assertEquals(2, got.useCount)
    }

    @Test
    fun `store fromJson is empty on malformed JSON`() {
        assertTrue(BrowserScreenMapStore.fromJson("{bad").entries.isEmpty())
        assertTrue(BrowserScreenMapStore.fromJson(null).entries.isEmpty())
        assertTrue(BrowserScreenMapStore.fromJson("").entries.isEmpty())
    }

    @Test
    fun `upsert evicts least-recently-updated past the cap`() {
        var map = BrowserScreenMap.ScreenMap()
        for (i in 0..BrowserScreenMap.MAX_ENTRIES) {
            map = BrowserScreenMapStore.upsert(
                map,
                BrowserScreenMap.ScreenMapEntry(
                    site = "site$i.com", url = "https://site$i.com/", title = "",
                    screenKind = "form", elements = listOf(el("#a")),
                    updatedAtMs = 1000L + i
                )
            )
        }
        assertEquals(BrowserScreenMap.MAX_ENTRIES, map.entries.size)
        assertNull(map.entries[BrowserScreenMap.keyFor("site0.com", "form")])
        assertNotNull(map.entries[BrowserScreenMap.keyFor("site${BrowserScreenMap.MAX_ENTRIES}.com", "form")])
    }

    @Test
    fun `toContextText numbers elements with selectors`() {
        val text = BrowserScreenMap.toContextText(entry())
        assertTrue(text.contains("1. [input:email] \"Email\" — #email"))
        assertTrue(text.contains("Screen Map (pehle dekha hua form screen, 2 baar use hua)"))
    }

    @Test
    fun `siteOf extracts the host`() {
        assertEquals("example.com", BrowserScreenMap.siteOf("https://example.com/login?x=1"))
        assertEquals("", BrowserScreenMap.siteOf("not a url"))
    }
}
