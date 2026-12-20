package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.PhoneTest242
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.4.2 P1 phone-test checklist pure logic test.
 * Store (SharedPreferences) Android hai — uska encode/decode
 * aur saara tick faisla pure hai, wahi yahan naapa gaya.
 * Jhootha tick nahi: ajnabi signal, khaali saboot, galat
 * store value — kuch bhi tick nahi banega.
 */
class Cycle242P1Test {

    @Test fun items89NumberKramSahi() {
        // 2.4.3 iraada: 1-34 purane + 35-52 (2.3.5 ke
        // 16 check = 18 tick-item) + 53-89 (2.3.6 ke 37).
        assertEquals(89, PhoneTest242.items.size)
        assertEquals((1..89).toList(),
            PhoneTest242.items.map { it.number })
        // 1-6 pehle se hua, baaki nahi.
        assertTrue(PhoneTest242.items.take(6).all { it.pehleHua })
        assertTrue(PhoneTest242.items.drop(6).none { it.pehleHua })
        // Signal id dohra nahi — ek signal, ek item.
        val ids = PhoneTest242.items.mapNotNull { it.signalId }
        assertEquals(ids.size, ids.toSet().size)
        // Login teen alag tick, alag signal, kram pakka.
        assertEquals(36,
            PhoneTest242.itemForSignal("login_gemini")?.number)
        assertEquals(37,
            PhoneTest242.itemForSignal("login_flow")?.number)
        assertEquals(38,
            PhoneTest242.itemForSignal("login_chatgpt")?.number)
        // 35 = 2.3.5#1, sirf haath tick, signal nahi.
        assertEquals(35, PhoneTest242.items[34].number)
        assertNull(PhoneTest242.items[34].signalId)
        // Hisse ki ginti number range se naapi gayi.
        assertEquals(18, PhoneTest242.items.count {
            it.number in 35..52 })
        assertEquals(37, PhoneTest242.items.count {
            it.number in 53..89 })
    }

    @Test fun signalMappingAsalNaam() {
        // 2.4.4: ghula login_teeno band — item7 sirf
        // haath tick, asal login saboot 36-38 alag.
        assertNull(PhoneTest242.itemForSignal("login_teeno"))
        assertNull(PhoneTest242.items[6].signalId)
        assertTrue(PhoneTest242.items[6].naam
            .contains("ghula tick band"))
        assertTrue(PhoneTest242.items[11].naam
            .contains("Live awaaz aayi"))
        assertFalse(PhoneTest242.items[11].naam
            .contains("Achernar awaaz"))
        assertEquals(12, PhoneTest242.itemForSignal("live_awaaz")?.number)
        assertEquals(16, PhoneTest242.itemForSignal("stop_ruka")?.number)
        assertEquals(17, PhoneTest242.itemForSignal("video_bana")?.number)
        assertEquals(19, PhoneTest242.itemForSignal("sdk_jawab")?.number)
        assertEquals(20, PhoneTest242.itemForSignal("hud_draw")?.number)
        // 29 key khana dikha sirf haath-tick, signal nahi.
        assertNull(PhoneTest242.items[28].signalId)
        assertNull(PhoneTest242.itemForSignal("key_khana_dikha"))
        assertEquals(30, PhoneTest242.itemForSignal("key_dala")?.number)
        assertEquals(31,
            PhoneTest242.itemForSignal("achernar_awaaz")?.number)
        assertEquals(32,
            PhoneTest242.itemForSignal("checklist_khuli")?.number)
        assertEquals(33, PhoneTest242.itemForSignal("haath_tick")?.number)
        // 34 copy hisaab sahi — app khud saboot nahi jaan
        // sakta, signal hai hi nahi, sirf haath-tick.
        assertNull(PhoneTest242.items[33].signalId)
    }

    @Test fun jhoothaTickNahi() {
        // Ajnabi signal id tick nahi banega.
        assertNull(PhoneTest242.itemForSignal("sab_pass"))
        assertNull(PhoneTest242.itemForSignal(""))
        // Khaali saboot = bacha, chahe item signal wala ho.
        val item7 = PhoneTest242.items[6]
        assertEquals(PhoneTest242.Nishan.BAKI,
            PhoneTest242.nishan(item7, null))
        assertEquals(PhoneTest242.Nishan.BAKI,
            PhoneTest242.nishan(item7, PhoneTest242.TickState()))
        assertFalse(PhoneTest242.hua(item7, PhoneTest242.TickState()))
        // Store me haath ka likha ajnabi signal decode nahi hoga.
        assertNull(PhoneTest242.decodeAuto("sab_pass|123", 7))
        assertNull(PhoneTest242.decodeAuto("login_teeno|123", 7))
        assertNull(PhoneTest242.decodeAuto("login_gemini|123", 7))
        assertNull(PhoneTest242.decodeAuto("", 7))
        assertNull(PhoneTest242.decodeAuto(null, 7))
        assertFalse(PhoneTest242.decodeHaath("0|123"))
        assertFalse(PhoneTest242.decodeHaath(null))
    }

    @Test fun khudHaathNishanAlag() {
        val item = PhoneTest242.items[16] // 17 video
        assertEquals(PhoneTest242.Nishan.KHUD,
            PhoneTest242.nishan(item,
                PhoneTest242.TickState(autoSignal = "video_bana")))
        assertEquals(PhoneTest242.Nishan.HAATH,
            PhoneTest242.nishan(item,
                PhoneTest242.TickState(haath = true)))
        assertEquals(PhoneTest242.Nishan.KHUD_HAATH,
            PhoneTest242.nishan(item, PhoneTest242.TickState(
                autoSignal = "video_bana", haath = true)))
        // 1-6 pehle se hua — saboot kuch bhi ho, nishan wahi.
        assertEquals(PhoneTest242.Nishan.PEHLE_HUA,
            PhoneTest242.nishan(PhoneTest242.items[0], null))
        assertTrue(PhoneTest242.hua(PhoneTest242.items[5], null))
    }

    @Test fun storeEncodeDecodeRoundTrip() {
        assertEquals("sdk_jawab",
            PhoneTest242.decodeAuto(
                PhoneTest242.encodeAuto("sdk_jawab", 12345L), 19))
        assertTrue(PhoneTest242.decodeHaath(
            PhoneTest242.encodeHaath(12345L)))
    }

    @Test fun copyTextHisaabSahi() {
        val states = mapOf(
            7 to PhoneTest242.TickState(haath = true),
            16 to PhoneTest242.TickState(haath = true),
            20 to PhoneTest242.TickState(
                autoSignal = "hud_draw", haath = true))
        val text = PhoneTest242.copyText("2.4.2", "2026-12-20", states)
        assertTrue(text.contains("Version: 2.4.2"))
        assertTrue(text.contains("Tareekh: 2026-12-20"))
        // Hua: 1-6 pehle + 7,16,20 = 9/89, bacha 80.
        assertTrue(text.contains("Hua: 9/89"))
        assertTrue(text.contains("Bacha: 80"))
        assertTrue(text.contains("[x]"))
        assertFalse(text.contains("login_teeno"))
        assertTrue(text.lines().any {
            it.startsWith("7. [x]") && it.contains("haath tick") })
        assertTrue(text.contains("haath tick"))
        assertTrue(text.contains("khud tick (hud_draw) + haath tick"))
        assertTrue(text.contains("pehle se hua"))
        // Bacha wala item [ ] ke saath, hua me nahi.
        assertTrue(text.lines().any { it.startsWith("8. [ ]") })
        assertFalse(text.lines().any { it.startsWith("7. [ ]") })
        assertTrue(text.lines().any { it.startsWith("7. [x]") })
        // Naye hisse bacha me naam se: 36 login Gemini
        // aur aakhri 89 dono [ ] — copy se gayab nahi.
        assertTrue(text.lines().any { it.startsWith("36. [ ]") })
        assertTrue(text.lines().any { it.startsWith("89. [ ]") })
        // Personal/key value copy me aa hi nahi sakti.
        assertFalse(text.contains("@"))
        assertFalse(text.contains("OTP"))
    }

    @Test fun copyTextKhaaliStates() {
        val text = PhoneTest242.copyText("2.4.2", "2026-12-20",
            emptyMap())
        // Sirf 1-6 pehle se hua, baaki 83 bacha.
        assertTrue(text.contains("Hua: 6/89"))
        assertTrue(text.contains("Bacha: 83"))
    }
}
