package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.4.2 P0 behaviour test — Gemini baat policy.
 * Key literal kabhi nahi; sirf hai/nahi sach jaancha.
 */
class Cycle242P0Test {

    @Test fun keyKhanaLabelSaaf() {
        assertEquals(
            "Gemini API key yahan dalo",
            GeminiBaat242.keyKhanaLabel())
    }

    @Test fun keySachLineHaiNahiValueKabhiNahi() {
        val hai = GeminiBaat242.keySachLine(true)
        val nahi = GeminiBaat242.keySachLine(false)
        assertTrue(hai.contains("lagi hai"))
        assertTrue(hai.contains("kabhi"))
        assertTrue(nahi.contains("nahi lagi"))
        assertTrue(nahi.contains("dalte hi"))
        assertTrue(nahi.contains("chup nahi"))
    }

    @Test fun saveKeBaadActionKram() {
        // Khaali khana — consent ho tab bhi rok.
        assertEquals(
            GeminiBaat242.SaveAction.KHALI_ROK,
            GeminiBaat242.saveKeBaadAction(
                fieldBlank = true, consentDiya = true,
                readbackOk = true))
        // Consent bina save kabhi nahi.
        assertEquals(
            GeminiBaat242.SaveAction.CONSENT_ROK,
            GeminiBaat242.saveKeBaadAction(
                fieldBlank = false, consentDiya = false,
                readbackOk = true))
        // Vault readback mila nahi — fail sach, Live nahi.
        assertEquals(
            GeminiBaat242.SaveAction.SAVE_FAIL,
            GeminiBaat242.saveKeBaadAction(
                fieldBlank = false, consentDiya = true,
                readbackOk = false))
        // Sab sach — Live greeting turant.
        assertEquals(
            GeminiBaat242.SaveAction.LIVE_GREETING_START,
            GeminiBaat242.saveKeBaadAction(
                fieldBlank = false, consentDiya = true,
                readbackOk = true))
    }

    @Test fun fallbackWajahHarEkSachAurRasta() {
        GeminiBaat242.FallbackWajah.entries.forEach { w ->
            val line = GeminiBaat242.fallbackWajahLine(w)
            assertTrue(line.isNotBlank())
            assertTrue(
                "fallback awaaz ka sach har line me: $w",
                line.contains("fallback awaaz"))
        }
        assertTrue(
            GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.MIC_OFF)
                .contains("Mic band"))
        assertTrue(
            GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.NO_KEY)
                .contains("key khane"))
        assertTrue(
            GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.KEY_GALAT)
                .contains("dobara"))
        assertTrue(
            GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.QUOTA)
                .contains("quota"))
    }

    @Test fun greetingPromptAchernarHinglishChhota() {
        val p = GeminiBaat242.greetingPrompt()
        assertTrue(p.contains("Achernar"))
        assertTrue(p.contains("Hinglish"))
        assertTrue(p.contains("salaam"))
        assertTrue(p.contains("key"))
    }

    @Test fun speakPathLivePrimaryFallbackWajahSe() {
        assertEquals(
            GeminiBaat242.SpeakPath.GEMINI_LIVE,
            GeminiBaat242.speakPath(
                liveActive = true, liveSendOk = true))
        // Send fail — fallback, chup nahi.
        assertEquals(
            GeminiBaat242.SpeakPath.FALLBACK,
            GeminiBaat242.speakPath(
                liveActive = true, liveSendOk = false))
        // Live band — fallback hi bolega.
        assertEquals(
            GeminiBaat242.SpeakPath.FALLBACK,
            GeminiBaat242.speakPath(
                liveActive = false, liveSendOk = true))
        assertEquals(
            GeminiBaat242.SpeakPath.FALLBACK,
            GeminiBaat242.speakPath(
                liveActive = false, liveSendOk = false))
    }

    @Test fun liveSpeakPromptWahiShabd() {
        val p = GeminiBaat242.liveSpeakPrompt("  Kaam ho gaya bhai.  ")
        assertTrue(p.contains("Kaam ho gaya bhai."))
        assertTrue(p.contains("inhi shabdon"))
    }

    @Test fun pehlaFrameSignalEkBaar() {
        assertTrue(GeminiBaat242.pehlaFrameSignal(false))
        assertFalse(GeminiBaat242.pehlaFrameSignal(true))
    }

    @Test fun gateLineNayiJagahSach() {
        val line = LiveKey232.gateLine(LiveKey232.Gate.NO_KEY)
        assertTrue(line.contains("key"))
        assertTrue(line.contains("pehli screen"))
        assertTrue(line.contains("Gemini API key yahan dalo"))
    }

    @Test fun liveSpeakOriginSirfChatJawab() {
        // Checker M2: suraksha line Live prompt me nahi.
        assertTrue(GeminiBaat242.liveSpeakOrigin("reply"))
        assertTrue(GeminiBaat242.liveSpeakOrigin("speak_text"))
        assertFalse(GeminiBaat242.liveSpeakOrigin("stop-confirm"))
        assertFalse(GeminiBaat242.liveSpeakOrigin("signin-gate"))
        assertFalse(GeminiBaat242.liveSpeakOrigin("test"))
        assertFalse(GeminiBaat242.liveSpeakOrigin("fcm_push"))
        assertFalse(GeminiBaat242.liveSpeakOrigin("live-fallback"))
    }

    @Test fun liveStartFailLineSachChupNahi() {
        val line = GeminiBaat242.liveStartFailLine()
        assertTrue(line.contains("Key save ho gayi"))
        assertTrue(line.contains("fallback"))
    }
}
