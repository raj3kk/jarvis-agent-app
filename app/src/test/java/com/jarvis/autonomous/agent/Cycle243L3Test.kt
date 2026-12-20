package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.ui.Banner243
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.4.3 L3 behaviour test — PhoneTest 16+37 soochi,
 * consent asal record, banner haalat, AiStudio gate,
 * liveStartFail sach line. Pure faisla hi jaancha;
 * phone proof naam se baki (delivered != phone-verified).
 * Soochi gin-ti vidhi: work/243/CHECKLIST_16_37_SOOCHI.md
 */
class Cycle243L3Test {

    // ---- PhoneTest soochi count/duplicate/signal ----

    @Test fun phoneTestKul89Purane34Naye55() {
        assertEquals(89, PhoneTest242.items.size)
        // Purane number 1-34 kayam, naye aakhir me 35-89.
        assertEquals(
            (1..89).toList(),
            PhoneTest242.items.map { it.number })
    }

    @Test fun phoneTest235SolahNumbered18TickItem() {
        val items235 = PhoneTest242.items
            .filter { it.number in 35..52 }
        assertEquals(18, items235.size)
        // 16 numbered check #1..#16 saare naam me hain.
        (1..16).forEach { n ->
            assertTrue(
                "2.3.5#$n naam gayab",
                items235.any { it.naam.contains("2.3.5#$n ") })
        }
    }

    @Test fun phoneTest236SainteesLaneGinti() {
        fun lane(range: IntRange, tag: String) =
            PhoneTest242.items.count {
                it.number in range && it.naam.contains(tag)
            }
        assertEquals(11, lane(53..63, "2.3.6 L1"))
        assertEquals(8, lane(64..71, "2.3.6 L2"))
        assertEquals(11, lane(72..82, "2.3.6 L3"))
        assertEquals(7, lane(83..89, "2.3.6 L4"))
        assertEquals(
            37,
            PhoneTest242.items.count { it.number in 53..89 })
    }

    @Test fun phoneTestNaamDuplicateNahi() {
        val naam = PhoneTest242.items.map { it.naam }
        assertEquals(naam.size, naam.toSet().size)
        val signal = PhoneTest242.items
            .mapNotNull { it.signalId }
        assertEquals(signal.size, signal.toSet().size)
    }

    @Test fun loginTeenAlagSignalAlagItem() {
        assertEquals(
            "login_gemini", PhoneTest242.loginSignal("Gemini"))
        assertEquals(
            "login_flow", PhoneTest242.loginSignal("Flow"))
        assertEquals(
            "login_chatgpt", PhoneTest242.loginSignal("ChatGPT"))
        assertNull(PhoneTest242.loginSignal("Ajnabi"))
        assertEquals(
            36, PhoneTest242.itemForSignal("login_gemini")?.number)
        assertEquals(
            37, PhoneTest242.itemForSignal("login_flow")?.number)
        assertEquals(
            38,
            PhoneTest242.itemForSignal("login_chatgpt")?.number)
    }

    @Test fun puranaLoginTeenoTickNayeItemKoTickNahi() {
        // 2.4.4: ghula login_teeno signal band hi hai —
        // item7 sirf haath tick, purana auto_7 store tick
        // decode par reject, 36-38 usse tick nahi hote.
        // 36-38 naam record saboot jitna (session zinda
        // saboot nahi).
        assertNull(PhoneTest242.itemForSignal("login_teeno"))
        assertNull(PhoneTest242.items[6].signalId)
        listOf(36, 37, 38).forEach { number ->
            val naam = PhoneTest242.items
                .first { it.number == number }.naam
            assertTrue(naam, naam.contains("verify record tick"))
            assertTrue(naam, naam.contains(
                "session zinda saboot nahi"))
        }
        val puranaState = mapOf(
            7 to PhoneTest242.TickState(
                autoSignal = PhoneTest242.decodeAuto(
                    "login_teeno|123", 7)))
        listOf(36, 37, 38).forEach { number ->
            val item = PhoneTest242.items
                .first { it.number == number }
            assertFalse(
                "item $number purane tick se hua dikha",
                PhoneTest242.hua(item, puranaState[number]))
        }
        // Ajnabi signal tick kabhi nahi.
        assertNull(PhoneTest242.itemForSignal("login_sab"))
        assertNull(PhoneTest242.decodeAuto("login_sab|123", 36))
    }

    // ---- Consent asal record pure faisla ----

    @Test fun consentRecordValidSirfPuraSach() {
        val record = ApiKeyConsentRecord243.validRecord(
            1_700_000_000_000L, "card", 1)
        assertEquals("card", record?.source)
        assertNull(
            ApiKeyConsentRecord243.validRecord(0L, "card", 1))
        assertNull(
            ApiKeyConsentRecord243.validRecord(
                1_700_000_000_000L, "ajnabi", 1))
        assertNull(
            ApiKeyConsentRecord243.validRecord(
                1_700_000_000_000L, null, 1))
        assertNull(
            ApiKeyConsentRecord243.validRecord(
                1_700_000_000_000L, "card", 0))
    }

    @Test fun consentDefaultTickRecordAurKeyDonoPar() {
        val record = ApiKeyConsentRecord243.Record(
            1_700_000_000_000L, "settings", 1)
        assertTrue(
            ApiKeyConsentRecord243.defaultTick(record, true))
        // Record hai par key nahi — tick nahi.
        assertFalse(
            ApiKeyConsentRecord243.defaultTick(record, false))
        // Key hai par record nahi (purana user) — tick
        // nahi, backfill jhooth kabhi nahi.
        assertFalse(
            ApiKeyConsentRecord243.defaultTick(null, true))
        assertFalse(
            ApiKeyConsentRecord243.defaultTick(null, false))
    }

    @Test fun nayiKeyTextParTickReset() {
        // Nayi key likhi — purana tick gaya.
        assertFalse(
            ApiKeyConsentRecord243.tickAfterKeyEdit(
                true, "nayi-key-text", "purani-key"))
        // Wahi saved key field me hai (settings) — tick kayam.
        assertTrue(
            ApiKeyConsentRecord243.tickAfterKeyEdit(
                true, "purani-key", "purani-key"))
        // Khaali field — tick jaisa tha waisa.
        assertTrue(
            ApiKeyConsentRecord243.tickAfterKeyEdit(
                true, "", "purani-key"))
        assertFalse(
            ApiKeyConsentRecord243.tickAfterKeyEdit(
                false, "nayi-key-text", ""))
    }

    @Test fun consentRecordSirfSaveReadbackSafalBaad() {
        assertTrue(
            ApiKeyConsentRecord243.recordBanega(
                consentDiya = true, saveSafal = true,
                readbackOk = true, source = "card"))
        // Save fail / readback fail / consent nahi /
        // ajnabi source — record kabhi nahi.
        assertFalse(
            ApiKeyConsentRecord243.recordBanega(
                true, saveSafal = false,
                readbackOk = true, source = "card"))
        assertFalse(
            ApiKeyConsentRecord243.recordBanega(
                true, saveSafal = true,
                readbackOk = false, source = "card"))
        assertFalse(
            ApiKeyConsentRecord243.recordBanega(
                consentDiya = false, saveSafal = true,
                readbackOk = true, source = "card"))
        assertFalse(
            ApiKeyConsentRecord243.recordBanega(
                true, saveSafal = true,
                readbackOk = true, source = "ajnabi"))
    }

    @Test fun consentSachLineRecordSeBackfillNahi() {
        val record = ApiKeyConsentRecord243.Record(
            1_700_000_000_000L, "onboarding", 1)
        val haiLine = ApiKeyConsentRecord243
            .sachLine(record, true)
        assertTrue(haiLine.contains("Consent record hai"))
        assertTrue(haiLine.contains("onboarding"))
        // Tarikh record se (device timezone par din idhar-
        // udhar ho sakta hai, saal-mahina pakka hai).
        assertTrue(haiLine.contains("2023-11-1"))
        // Key lagi, record nahi — sach + raasta, daava nahi.
        val binaRecord = ApiKeyConsentRecord243
            .sachLine(null, true)
        assertTrue(binaRecord.contains("record nahi hai"))
        assertTrue(binaRecord.contains("jhootha record"))
        assertFalse(binaRecord.contains("record hai bhai —"))
        // Record purana, key nahi — tick nahi wala sach.
        val purana = ApiKeyConsentRecord243
            .sachLine(record, false)
        assertTrue(purana.contains("key lagi nahi"))
    }

    @Test fun aiStudioBinaConsentSourceRefuse() {
        assertTrue(AiStudioConsent243.saveChale("aistudio_brain"))
        assertTrue(
            AiStudioConsent243.saveChale("aistudio_signin"))
        assertFalse(AiStudioConsent243.saveChale(null))
        assertFalse(AiStudioConsent243.saveChale(""))
        assertFalse(AiStudioConsent243.saveChale("card"))
        assertTrue(
            AiStudioConsent243.rokLine().contains("consent"))
    }

    // ---- Banner haalat/rang/line ----

    @Test fun bannerFailParSuccessKabhiNahi() {
        // Rok / readback / live / record fail — har combo
        // PARTIAL, success banner line kabhi nahi.
        listOf(
            Triple(true, false, false),
            Triple(false, true, false),
            Triple(false, false, true),
            Triple(true, true, true)
        ).forEach { (rok, readback, live) ->
            assertEquals(
                Banner243.Haalat.PARTIAL,
                Banner243.settingsHaalat(rok, readback, live))
        }
        assertEquals(
            Banner243.Haalat.PARTIAL,
            Banner243.settingsHaalat(
                rok = false, readbackFail = false,
                liveFail = false, recordFail = true))
        assertEquals(
            Banner243.Haalat.SAFAL,
            Banner243.settingsHaalat(
                rok = false, readbackFail = false,
                liveFail = false))
        val rokLine = Banner243.settingsLine(
            "rok wajah", null, null)
        assertEquals("rok wajah", rokLine)
        assertFalse(rokLine.contains("Successfully"))
        assertEquals(
            "readback wajah",
            Banner243.settingsLine(null, "readback wajah", null))
        assertEquals(
            "live wajah",
            Banner243.settingsLine(null, null, "live wajah"))
        assertTrue(
            Banner243.settingsLine(null, null, null)
                .contains("Successfully"))
    }

    @Test fun bannerRangHaalatSeMel() {
        assertEquals(
            "Success", Banner243.rangNaam(Banner243.Haalat.SAFAL))
        assertEquals(
            "Error", Banner243.rangNaam(Banner243.Haalat.FAIL))
        assertEquals(
            "Warning",
            Banner243.rangNaam(Banner243.Haalat.PARTIAL))
        // Card: rok/readback FAIL, live/record PARTIAL.
        assertEquals(
            Banner243.Haalat.FAIL,
            Banner243.cardHaalat(
                rok = true, readbackFail = false,
                liveFail = false))
        assertEquals(
            Banner243.Haalat.FAIL,
            Banner243.cardHaalat(
                rok = false, readbackFail = true,
                liveFail = false))
        assertEquals(
            Banner243.Haalat.PARTIAL,
            Banner243.cardHaalat(
                rok = false, readbackFail = false,
                liveFail = true))
        assertEquals(
            Banner243.Haalat.SAFAL,
            Banner243.cardHaalat(
                rok = false, readbackFail = false,
                liveFail = false))
    }

    @Test fun liveFailAwaazFailLineVaadaJhoothNahi() {
        val line = Banner243.liveFailAwaazFailLine()
        assertTrue(line.contains("awaaz bhi nahi chali"))
        assertFalse(line.contains("fallback awaaz chalegi"))
        assertFalse(line.contains("abhi bolegi"))
    }
}
