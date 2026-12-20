package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.4.3 L1 (Live/service lane) behaviour test.
 * Jad: pending greeting stale refusal par, FallbackWajah
 * 6/8 caller-dead, STOP tick iraade par, purana session
 * nayi key greeting, liveStartFail line chup.
 * Pure faisle GeminiBaat242 me hain, asal caller
 * JarvisForegroundService hai — caller grep saboot
 * report me, ye test faisla table hai.
 */
class Cycle243L1Test {

    @Test fun pendingGreetingApniGenParSaafDusriGenRahe() {
        // Checker M3 table: pending gen 5 se bandha hai.
        // Apni generation ka refusal/abort saaf kare —
        // purani greeting baad me achanak nahi bolegi.
        listOf(
            GeminiBaat242.PendingGreetingEvent.REFUSAL,
            GeminiBaat242.PendingGreetingEvent.ABORT,
        ).forEach { event ->
            assertEquals(
                "apni gen ka $event pending saaf kare",
                GeminiBaat242.PENDING_GREETING_NONE,
                GeminiBaat242.pendingGreetingGenAfter(
                    currentGen = 5L, eventGen = 5L,
                    event = event))
            // Dusri (purani) generation ka $event nayi
            // pending ko chhuo nahi — M3 jad yahi thi.
            assertEquals(
                "purani gen ka $event nayi pending na saaf kare",
                5L,
                GeminiBaat242.pendingGreetingGenAfter(
                    currentGen = 5L, eventGen = 4L,
                    event = event))
            // Pending tha hi nahi to $event naya na banaye.
            assertEquals(
                GeminiBaat242.PENDING_GREETING_NONE,
                GeminiBaat242.pendingGreetingGenAfter(
                    currentGen =
                        GeminiBaat242.PENDING_GREETING_NONE,
                    eventGen = 5L, event = event))
        }
        // Stop/setupComplete hamesha saaf kayam — gen jo
        // bhi ho, band/bol chuka greeting bacha na rahe.
        listOf(
            GeminiBaat242.PendingGreetingEvent.STOP,
            GeminiBaat242.PendingGreetingEvent.SETUP_COMPLETE,
        ).forEach { event ->
            assertEquals(
                "$event apni gen par saaf",
                GeminiBaat242.PENDING_GREETING_NONE,
                GeminiBaat242.pendingGreetingGenAfter(
                    currentGen = 5L, eventGen = 5L,
                    event = event))
            assertEquals(
                "$event dusri gen par bhi saaf kayam",
                GeminiBaat242.PENDING_GREETING_NONE,
                GeminiBaat242.pendingGreetingGenAfter(
                    currentGen = 5L, eventGen = 4L,
                    event = event))
            assertEquals(
                GeminiBaat242.PENDING_GREETING_NONE,
                GeminiBaat242.pendingGreetingGenAfter(
                    currentGen =
                        GeminiBaat242.PENDING_GREETING_NONE,
                    eventGen = 5L, event = event))
        }
    }

    @Test fun pendingGreetingAlreadyLiveSendFailRahe() {
        // Already-live send-fail/setup-baki: pending usi
        // session ke setupComplete ka hai, bacha rahe.
        assertEquals(
            5L,
            GeminiBaat242.pendingGreetingGenAfter(
                currentGen = 5L, eventGen = 5L,
                event = GeminiBaat242.PendingGreetingEvent
                    .ALREADY_LIVE_RAHE))
        // Pending tha hi nahi to already-live naya na banaye.
        assertEquals(
            GeminiBaat242.PENDING_GREETING_NONE,
            GeminiBaat242.pendingGreetingGenAfter(
                currentGen =
                    GeminiBaat242.PENDING_GREETING_NONE,
                eventGen = 5L,
                event = GeminiBaat242.PendingGreetingEvent
                    .ALREADY_LIVE_RAHE))
    }

    @Test fun m3StopKeBaadStartPuranaAbortNayiGreetingRahe() {
        // Checker M3 kram pure faislo se: START gen5
        // pending5 -> STOP saaf -> turant START gen6
        // pending6 -> purana coroutine gen5 abort ->
        // nayi greeting bachi rahe -> setupComplete bol
        // ke saaf.
        var pending = 5L
        pending = GeminiBaat242.pendingGreetingGenAfter(
            currentGen = pending, eventGen = 6L,
            event = GeminiBaat242.PendingGreetingEvent.STOP)
        assertEquals(
            GeminiBaat242.PENDING_GREETING_NONE, pending)
        pending = 6L
        pending = GeminiBaat242.pendingGreetingGenAfter(
            currentGen = pending, eventGen = 5L,
            event = GeminiBaat242.PendingGreetingEvent.ABORT)
        assertEquals(
            "purana abort nayi greeting saaf na kare",
            6L, pending)
        pending = GeminiBaat242.pendingGreetingGenAfter(
            currentGen = pending, eventGen = 6L,
            event = GeminiBaat242.PendingGreetingEvent
                .SETUP_COMPLETE)
        assertEquals(
            GeminiBaat242.PENDING_GREETING_NONE, pending)
    }

    @Test fun nayiKeyRestartSirfGreetingAurLivePar() {
        // key_greeting + Live chal raha -> purana band,
        // naya session nayi key se.
        assertTrue(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = true,
            liveSessionHai = true))
        assertTrue(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = true,
            liveSessionHai = false))
        assertTrue(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = false,
            liveSessionHai = true))
        // Live band hai to seedha naya start, restart nahi.
        assertFalse(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = false,
            liveSessionHai = false))
        // Bina key greeting ke chalta session kabhi band
        // nahi (aam START_LIVE idempotent rahe).
        assertFalse(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = false, liveActive = true,
            liveSessionHai = true))
        assertFalse(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = false, liveActive = false,
            liveSessionHai = false))
        // Checker M2: async-start window — liveActive
        // false, session null, par start coroutine chal
        // raha hai. Nayi key par restart lazmi hai, warna
        // double-start/session leak hoga.
        assertTrue(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = false,
            liveSessionHai = false, liveStartInFlight = true))
        // Bina key greeting ke inFlight start bhi band
        // nahi hoga (aam double START guard rokega).
        assertFalse(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = false, liveActive = false,
            liveSessionHai = false, liveStartInFlight = true))
        // Kuch chal hi nahi raha to seedha naya start.
        assertFalse(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = false,
            liveSessionHai = false, liveStartInFlight = false))
    }

    @Test fun liveStartChalRahaSirfApniGenPar() {
        // Koi start nahi chal raha.
        assertFalse(GeminiBaat242.liveStartChalRaha(
            inFlightGen =
                GeminiBaat242.PENDING_GREETING_NONE,
            currentGen = 5L))
        // Isi generation ka start chal raha — guard roke,
        // nayi key restart maange.
        assertTrue(GeminiBaat242.liveStartChalRaha(
            inFlightGen = 5L, currentGen = 5L))
        assertTrue(GeminiBaat242.liveStartChalRaha(
            inFlightGen = 0L, currentGen = 0L))
        // Purana start gen peeche reh gaya (STOP/restart
        // ne gen badhaya) — wo abort hone wala hai, naya
        // start uska intezaar na kare.
        assertFalse(GeminiBaat242.liveStartChalRaha(
            inFlightGen = 4L, currentGen = 5L))
    }

    @Test fun liveStartInFlightKhatamSirfApnaNishaanSaaf() {
        // Apna start khatam — nishaan saaf.
        assertEquals(
            GeminiBaat242.PENDING_GREETING_NONE,
            GeminiBaat242.liveStartInFlightKhatam(
                currentInFlightGen = 5L, khatamGen = 5L))
        // Purana abort coroutine der se khatam — naye
        // start (gen6) ka nishaan bacha rahe, warna
        // double-start ka darwaza phir khul jayega.
        assertEquals(
            6L,
            GeminiBaat242.liveStartInFlightKhatam(
                currentInFlightGen = 6L, khatamGen = 5L))
        // Nishaan tha hi nahi — khatam naya na banaye.
        assertEquals(
            GeminiBaat242.PENDING_GREETING_NONE,
            GeminiBaat242.liveStartInFlightKhatam(
                currentInFlightGen =
                    GeminiBaat242.PENDING_GREETING_NONE,
                khatamGen = 5L))
    }

    @Test fun m2AsyncWindowNayiKeyEkHiStartBache() {
        // Checker M2 kram pure faislo se: start gen5 chal
        // raha (liveActive/session abhi nahi) -> nayi key
        // restart sach -> stop gen6 -> purana inFlight
        // stale, naya start chal sakta hai -> inFlight
        // gen6, pending gen6 -> purana coroutine abort +
        // finally: pending aur inFlight dono bache rahein
        // -> ek hi naya start nayi key session banayega.
        assertTrue(GeminiBaat242.liveStartChalRaha(
            inFlightGen = 5L, currentGen = 5L))
        assertTrue(GeminiBaat242.nayiKeyRestartChahiye(
            keyGreeting = true, liveActive = false,
            liveSessionHai = false,
            liveStartInFlight = GeminiBaat242
                .liveStartChalRaha(
                    inFlightGen = 5L, currentGen = 5L)))
        // Stop ke baad gen6: purana inFlight guard nahi
        // rokega.
        assertFalse(GeminiBaat242.liveStartChalRaha(
            inFlightGen = 5L, currentGen = 6L))
        var pending = 6L
        var inFlight = 6L
        pending = GeminiBaat242.pendingGreetingGenAfter(
            currentGen = pending, eventGen = 5L,
            event = GeminiBaat242.PendingGreetingEvent.ABORT)
        inFlight = GeminiBaat242.liveStartInFlightKhatam(
            currentInFlightGen = inFlight, khatamGen = 5L)
        assertEquals("nayi greeting bachi", 6L, pending)
        assertEquals("naya inFlight bacha", 6L, inFlight)
    }

    @Test fun stopTaskTickAsalRukaParHi() {
        // Kuch chal hi nahi raha, sirf STOP daba -> tick nahi.
        assertFalse(GeminiBaat242.stopTaskTickSach(
            hadWork = false, hadExecutor = false,
            bolRoka = false))
        // Har asal ruka akela tick ke liye kaafi hai.
        assertTrue(GeminiBaat242.stopTaskTickSach(
            hadWork = true, hadExecutor = false,
            bolRoka = false))
        assertTrue(GeminiBaat242.stopTaskTickSach(
            hadWork = false, hadExecutor = true,
            bolRoka = false))
        assertTrue(GeminiBaat242.stopTaskTickSach(
            hadWork = false, hadExecutor = false,
            bolRoka = true))
        assertTrue(GeminiBaat242.stopTaskTickSach(
            hadWork = true, hadExecutor = true,
            bolRoka = true))
    }

    @Test fun stopLiveTickSessionThaTabhiSettingsOffParNahi() {
        // Pehle session tha + user STOP -> tick.
        assertTrue(GeminiBaat242.stopLiveTickSach(
            liveTha = true, settingsLiveOff = false))
        // Session tha hi nahi -> tick nahi.
        assertFalse(GeminiBaat242.stopLiveTickSach(
            liveTha = false, settingsLiveOff = false))
        // Settings Live-off Save -> tick kabhi nahi,
        // session raha ho tab bhi.
        assertFalse(GeminiBaat242.stopLiveTickSach(
            liveTha = true, settingsLiveOff = true))
        assertFalse(GeminiBaat242.stopLiveTickSach(
            liveTha = false, settingsLiveOff = true))
    }

    @Test fun k3AsyncStartStopTickSach() {
        // Checker k3: async start chal raha (liveActive
        // false, session null, inFlight apni gen par) —
        // user STOP asal me start abort karta hai, isliye
        // liveTha sach aur asal-ruka tick milega.
        val liveThaInFlight = false || false ||
            GeminiBaat242.liveStartChalRaha(
                inFlightGen = 5L, currentGen = 5L)
        assertTrue(liveThaInFlight)
        assertTrue(GeminiBaat242.stopLiveTickSach(
            liveTha = liveThaInFlight,
            settingsLiveOff = false))
        // Koi start nahi (-1) ya purana start gen peeche
        // (4<5, abort hone wala) — liveTha jhooth, tick
        // nahi. Iraade par jhootha tick kabhi nahi.
        assertFalse(GeminiBaat242.liveStartChalRaha(
            inFlightGen = -1L, currentGen = 5L))
        assertFalse(GeminiBaat242.liveStartChalRaha(
            inFlightGen = 4L, currentGen = 5L))
        assertFalse(GeminiBaat242.stopLiveTickSach(
            liveTha = false || false ||
                GeminiBaat242.liveStartChalRaha(
                    inFlightGen = -1L, currentGen = 5L),
            settingsLiveOff = false))
        assertFalse(GeminiBaat242.stopLiveTickSach(
            liveTha = false || false ||
                GeminiBaat242.liveStartChalRaha(
                    inFlightGen = 4L, currentGen = 5L),
            settingsLiveOff = false))
        // Settings Live-off Save par inFlight hote hue
        // bhi tick nahi — toggle band user STOP nahi hai.
        assertFalse(GeminiBaat242.stopLiveTickSach(
            liveTha = liveThaInFlight,
            settingsLiveOff = true))
        // Caller wiring saboot: STOP_LIVE hisse me hi
        // liveTha inFlight se banta hai (pure faisla
        // akela kaafi nahi). Pehle service me
        // liveStartChalRaha( kul 2 jagah tha, ab kam se
        // kam 3 — teesri jagah yahi STOP wali hai.
        val rel = "src/main/java/com/jarvis/autonomous/" +
            "service/JarvisForegroundService.kt"
        val svc = listOf(File(rel), File("app/$rel"),
            File("../app/$rel")).firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("source not found: $rel")
        assertTrue(
            svc.split("liveStartChalRaha(").size - 1 >= 3)
        val stopHissa = svc
            .substringAfter("ACTION_STOP_LIVE ->")
            .substringBefore("ACTION_STOP_TASK ->")
        assertTrue(stopHissa.contains(
            "liveStartChalRaha(\n" +
                "                        " +
                "liveStartInFlightGen, liveStartGen)"))
        assertTrue(stopHissa.contains(
            "settingsLiveOff = settingsLiveOff"))
    }

    @Test fun speakOriginAllowlistSirfDo() {
        // UI team ka constant naam/value yahi hai.
        assertEquals(
            "extra_speak_origin",
            GeminiBaat242.EXTRA_SPEAK_ORIGIN)
        assertEquals(
            "live-start-fail",
            GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL)
        assertEquals(
            GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL,
            GeminiBaat242.speakTextOriginSach(
                "live-start-fail"))
        assertEquals(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT,
            GeminiBaat242.speakTextOriginSach("speak_text"))
        // Khaali/ajnabi origin purane speak_text par gire —
        // bahari origin bypass force nahi karega.
        assertEquals(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT,
            GeminiBaat242.speakTextOriginSach(null))
        assertEquals(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT,
            GeminiBaat242.speakTextOriginSach(""))
        assertEquals(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT,
            GeminiBaat242.speakTextOriginSach("reply"))
        assertEquals(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT,
            GeminiBaat242.speakTextOriginSach(
                "live-start-fail-jhooth"))
    }

    @Test fun liveStartFailBypassAurLivePromptMeNahi() {
        // Bypass sirf live-start-fail origin par.
        assertTrue(GeminiBaat242.liveStartFailBypass(
            GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL))
        assertFalse(GeminiBaat242.liveStartFailBypass(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT))
        assertFalse(GeminiBaat242.liveStartFailBypass("reply"))
        // Wahi origin speakWrapped me jayega aur Live
        // prompt me kabhi nahi — fallback awaaz bolegi.
        assertFalse(GeminiBaat242.liveSpeakOrigin(
            GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL))
        assertTrue(GeminiBaat242.liveSpeakOrigin("speak_text"))
    }

    @Test fun fallbackWajahChhahMareWajahLineSach() {
        // 2.4.3 me asal caller mile 6 wajah: line wajah +
        // fallback awaaz + dobara rasta bole, chup nahi.
        val chhah = listOf(
            GeminiBaat242.FallbackWajah.NO_KEY,
            GeminiBaat242.FallbackWajah.NO_NET,
            GeminiBaat242.FallbackWajah.KEY_GALAT,
            GeminiBaat242.FallbackWajah.QUOTA,
            GeminiBaat242.FallbackWajah.PROJECT_PERMISSION,
            GeminiBaat242.FallbackWajah.LIVE_FAIL,
        )
        chhah.forEach { wajah ->
            val line = GeminiBaat242.fallbackWajahLine(wajah)
            assertTrue("$wajah line khaali nahi",
                line.isNotBlank())
            assertTrue("$wajah fallback awaaz sach",
                line.contains("fallback awaaz"))
            // Purana signin-se-key vaada kisi line me nahi.
            assertFalse("$wajah purana vaada nahi",
                line.contains("signin"))
        }
        assertTrue(GeminiBaat242.fallbackWajahLine(
            GeminiBaat242.FallbackWajah.NO_KEY)
            .contains("key khane"))
        assertTrue(GeminiBaat242.fallbackWajahLine(
            GeminiBaat242.FallbackWajah.NO_NET)
            .contains("Net nahi"))
        assertTrue(GeminiBaat242.fallbackWajahLine(
            GeminiBaat242.FallbackWajah.LIVE_FAIL)
            .contains("mic tap"))
    }
}
