package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.ui.Banner243
import com.jarvis.autonomous.ui.KeyHaalatRefresh244
import com.jarvis.autonomous.ui.overlay.HudDrawTick244
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.4.4 Lane C — G6/P6-P13 pure faisla test.
 * Phone proof naam se baki (delivered != phone-verified).
 */
class Cycle244CTest {

    // P7: consent version mel + aage tarikh reject.
    @Test fun consentVersionMelAurTarikhGate() {
        val now = 1_700_000_100_000L
        assertNotNull(ApiKeyConsentRecord243.validRecord(
            now - 1000, "card",
            ApiKeyConsentRecord243.VERSION, now))
        // Purana/naya version = naye shabd par purani haan
        // nahi chalegi.
        assertNull(ApiKeyConsentRecord243.validRecord(
            now - 1000, "card",
            ApiKeyConsentRecord243.VERSION + 1, now))
        assertNull(ApiKeyConsentRecord243.validRecord(
            now - 1000, "card", 0, now))
        // Aage ki tarikh (clock galat) record nahi.
        assertNull(ApiKeyConsentRecord243.validRecord(
            now + 60_000, "card",
            ApiKeyConsentRecord243.VERSION, now))
        // Version mel na ho to default tick bhi nahi,
        // sach line nayi haan bolegi.
        val purana = ApiKeyConsentRecord243.Record(
            now - 1000, "card",
            ApiKeyConsentRecord243.VERSION + 1)
        assertFalse(ApiKeyConsentRecord243.defaultTick(
            purana, true))
        assertTrue(ApiKeyConsentRecord243.sachLine(
            purana, true).contains("nayi haan"))
    }

    // G6: Command par key lagi ho tab bhi badalna mumkin
    // wali sach line; khana wahi card hai.
    @Test fun commandParKeyBadalnaMumkinLine() {
        val line = Banner243.commandBadalLine(
            commandLaunch = true, keyLagi = true)
        assertNotNull(line)
        assertTrue(line!!.contains("yahi"))
        assertNull(Banner243.commandBadalLine(
            commandLaunch = false, keyLagi = true))
        assertNull(Banner243.commandBadalLine(
            commandLaunch = true, keyLagi = false))
    }

    // P6: settings nayi key par Live skip wajah sach.
    @Test fun settingsLiveSkipWajahSach() {
        assertNull(Banner243.liveSkipWajah(
            "GEMINI", liveBandChuna = false))
        val providerLine = Banner243.liveSkipWajah(
            "BRAIN", liveBandChuna = false)
        assertNotNull(providerLine)
        assertTrue(providerLine!!.contains("Live"))
        val bandLine = Banner243.liveSkipWajah(
            "GEMINI", liveBandChuna = true)
        assertNotNull(bandLine)
        assertTrue(bandLine!!.contains("band"))
    }

    // P8: record-fail retry bina key dobara dale, par
    // consent tick bina kabhi nahi.
    @Test fun recordRetryConsentGateKayam() {
        assertTrue(Banner243.recordRetryChale(
            keyLagi = true, consentDiya = true,
            recordHai = false))
        assertFalse(Banner243.recordRetryChale(
            keyLagi = true, consentDiya = false,
            recordHai = false))
        assertFalse(Banner243.recordRetryChale(
            keyLagi = false, consentDiya = true,
            recordHai = false))
        assertFalse(Banner243.recordRetryChale(
            keyLagi = true, consentDiya = true,
            recordHai = true))
    }

    // P9: dusri screen badlav refresh; user ka likha
    // field/tick refresh se na mite.
    @Test fun refreshDusriScreenBadlavDikhe() {
        val record = ApiKeyConsentRecord243.Record(
            1_700_000_000_000L, "settings",
            ApiKeyConsentRecord243.VERSION)
        // Field khaali: tick asal record+key se refresh.
        assertTrue(KeyHaalatRefresh244.tickRefresh(
            puranaTick = false, keyText = "",
            record = record, keyLagi = true))
        assertFalse(KeyHaalatRefresh244.tickRefresh(
            puranaTick = true, keyText = "",
            record = null, keyLagi = false))
        // User nayi key likh raha hai: tick uska hi rahe.
        assertFalse(KeyHaalatRefresh244.tickRefresh(
            puranaTick = false, keyText = "nayi",
            record = record, keyLagi = true))
        // Settings field: chhua nahi to saved naya le lo,
        // chhua hai to user ka likha kayam.
        assertEquals("nayi-saved",
            KeyHaalatRefresh244.fieldRefresh(
                field = "purani-saved",
                snapshot = "purani-saved",
                saved = "nayi-saved"))
        assertEquals("user-likha",
            KeyHaalatRefresh244.fieldRefresh(
                field = "user-likha",
                snapshot = "purani-saved",
                saved = "nayi-saved"))
    }

    // P10: AiStudio purani-key verify bhi consent gate se.
    @Test fun aiStudioVerifyConsentGate() {
        assertTrue(AiStudioConsent243.verifyChale(
            "aistudio_brain"))
        assertTrue(AiStudioConsent243.verifyChale(
            "aistudio_signin"))
        assertFalse(AiStudioConsent243.verifyChale(null))
        assertFalse(AiStudioConsent243.verifyChale("card"))
    }

    // P11 + login_teeno: item 7 ghula signal band,
    // 36-38 naam saboot jitna (record, session nahi).
    @Test fun loginTickNaamSabootJitna() {
        assertNull(PhoneTest242.itemForSignal("login_teeno"))
        assertNull(PhoneTest242.items[6].signalId)
        listOf(36, 37, 38).forEach { number ->
            val naam = PhoneTest242.items
                .first { it.number == number }.naam
            assertTrue(naam, naam.contains("record"))
            assertTrue(naam,
                naam.contains("session zinda saboot nahi"))
        }
    }

    // P12: video 0-byte tick band; HUD tick kinara naam.
    @Test fun videoAurHudTickSaboot() {
        assertFalse(BrainMediaSaver.tickChale("video/mp4", 0L))
        assertTrue(BrainMediaSaver.tickChale("video/mp4", 1L))
        assertFalse(BrainMediaSaver.tickChale("image/png", 10L))
        assertFalse(BrainMediaSaver.saveSafal(0L))
        assertTrue(BrainMediaSaver.saveSafal(5L))
        val naam17 = PhoneTest242.items
            .first { it.number == 17 }.naam
        assertTrue(naam17, naam17.contains("0-byte"))
        assertFalse(HudDrawTick244.chale(
            shapeCount = 1, containerDikha = true,
            rootAttached = false))
        assertFalse(HudDrawTick244.chale(
            shapeCount = 0, containerDikha = true,
            rootAttached = true))
        assertTrue(HudDrawTick244.chale(
            shapeCount = 1, containerDikha = true,
            rootAttached = true))
    }

    // P13: decodeAuto item-signal mel — dusre item ka
    // signal is khane me tick nahi banega.
    @Test fun decodeAutoItemMelJaanch() {
        assertEquals("login_gemini",
            PhoneTest242.decodeAuto("login_gemini|123", 36))
        assertNull(PhoneTest242.decodeAuto(
            "login_gemini|123", 37))
        assertNull(PhoneTest242.decodeAuto(
            "video_bana|123", 36))
        assertNull(PhoneTest242.decodeAuto(
            "login_teeno|123", 7))
        assertNull(PhoneTest242.decodeAuto("ajnabi|123", 36))
    }
}
