package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 2.4.4 Lane B (live/service) behaviour test.
 * Jad: G2 achernar tick frame-samay pref par, G3
 * arbiter-fail record/track leak + stale snapshot,
 * k1/P1 purana session event naye session ko chhede +
 * duplicate cap/silence, k2 pre-line overlap restart par,
 * m4/P4 STOP_TASK stale bol-roka tick, m6/P5
 * liveStartFail dedupe chup, P2 cooldown 60s jhooth +
 * shown!=spoken, P3 STOP_LIVE tick-miss, P19 purana
 * "Swara primary" comment.
 * Pure faisle GeminiBaat242 me, asal caller
 * JarvisForegroundService — wiring grep saboot neeche,
 * caller-dead = tick nahi.
 */
class Cycle244BTest {

    private fun source(rel: String): String =
        listOf(File(rel), File("app/$rel"), File("../app/$rel"))
            .firstOrNull { it.isFile }
            ?.readText(Charsets.UTF_8)
            ?: error("source not found: $rel")

    private fun service(): String = source(
        "src/main/java/com/jarvis/autonomous/" +
            "service/JarvisForegroundService.kt")

    @Test fun g2AchernarTickSessionAwaazParPrefParNahi() {
        // Session start par bandhi awaaz hi saboot hai.
        assertTrue(GeminiBaat242.achernarTickSach("Achernar"))
        assertFalse(GeminiBaat242.achernarTickSach("Charon"))
        assertFalse(GeminiBaat242.achernarTickSach(null))
        assertFalse(GeminiBaat242.achernarTickSach(""))
        // Wiring: frame par pref nahi, bandhi session awaaz.
        val svc = service()
        assertFalse(svc.contains(
            "prefs.liveVoiceName == \"Achernar\""))
        assertTrue(svc.contains(
            "achernarTickSach(liveSessionVoiceName)"))
        // Bandha naam validated session naam hai (galat/
        // khaali pref session me Achernar banta hai, tick
        // bhi wahi sach bole).
        assertTrue(svc.contains("LiveVoice232.validate("))
        assertTrue(svc.contains(
            "voiceName = sessionVoiceName"))
    }

    @Test fun g3AbortSafaiPlanLeakAurDobaraResumeRoke() {
        // Arbiter-fail: snapshot/record/track teeno field
        // me apne — record/track band, snapshot field
        // saaf + ek baar resume.
        val arbiterFail = GeminiBaat242.abortSafaiPlan(
            snapshotHai = true, snapshotFieldMe = true,
            fieldSnapshotHai = true,
            recordFieldMe = true, trackFieldMe = true)
        assertTrue(arbiterFail.snapshotResume)
        assertTrue(arbiterFail.snapshotFieldSaaf)
        assertTrue(arbiterFail.recordBand)
        assertTrue(arbiterFail.trackBand)
        // Record/track fail: snapshot local hai, field
        // khaali — resume ho, field saaf ka kaam nahi,
        // record/track field me hain hi nahi.
        val recordFail = GeminiBaat242.abortSafaiPlan(
            snapshotHai = true, snapshotFieldMe = false,
            fieldSnapshotHai = false,
            recordFieldMe = false, trackFieldMe = false)
        assertTrue(recordFail.snapshotResume)
        assertFalse(recordFail.snapshotFieldSaaf)
        assertFalse(recordFail.recordBand)
        assertFalse(recordFail.trackBand)
        // Field me DUSRA (naya) snapshot/record/track hai:
        // purana abort naye ko resume/band na kare.
        val nayaFieldMe = GeminiBaat242.abortSafaiPlan(
            snapshotHai = true, snapshotFieldMe = false,
            fieldSnapshotHai = true,
            recordFieldMe = false, trackFieldMe = false)
        assertFalse(nayaFieldMe.snapshotResume)
        assertFalse(nayaFieldMe.snapshotFieldSaaf)
        assertFalse(nayaFieldMe.recordBand)
        assertFalse(nayaFieldMe.trackBand)
        // Snapshot hai hi nahi: resume kabhi nahi.
        assertFalse(GeminiBaat242.abortSafaiPlan(
            snapshotHai = false, snapshotFieldMe = false,
            fieldSnapshotHai = false,
            recordFieldMe = false, trackFieldMe = false)
            .snapshotResume)
        // Wiring: abort identity se plan chalata hai.
        val svc = service()
        assertTrue(svc.contains("abortSafaiPlan("))
        assertTrue(svc.contains("liveRecord === record"))
        assertTrue(svc.contains("liveTrack === track"))
        assertTrue(svc.contains("liveSnapshot === snapshot"))
    }

    @Test fun k1PuranaSessionEventNayeKoNaChhede() {
        // Apna token hi chale; purana (peeche) ya band
        // (0) token kabhi nahi.
        assertTrue(GeminiBaat242.liveSessionEventSach(7L, 7L))
        assertFalse(GeminiBaat242.liveSessionEventSach(6L, 7L))
        assertFalse(GeminiBaat242.liveSessionEventSach(7L, 0L))
        assertFalse(GeminiBaat242.liveSessionEventSach(0L, 0L))
        // Wiring: har session ka apna listener token ke
        // saath, shared listener gaya.
        val svc = service()
        assertTrue(svc.contains("fun liveListenerBanao("))
        assertFalse(svc.contains("private val liveListener"))
        assertTrue(svc.contains("liveSessionEventSach("))
    }

    @Test fun p1SetupCompleteDuplicateCapSilenceNaBanaye() {
        // Pehla setupComplete apne token par chale.
        assertTrue(GeminiBaat242.setupCompleteChale(
            eventToken = 7L, currentToken = 7L,
            setupToken = 0L))
        // Wahi session dobara setupComplete bheje to
        // capture/cap/silence-checker dobara nahi.
        assertFalse(GeminiBaat242.setupCompleteChale(
            eventToken = 7L, currentToken = 7L,
            setupToken = 7L))
        // Purane session ka der se aaya setupComplete
        // naye session par kabhi nahi.
        assertFalse(GeminiBaat242.setupCompleteChale(
            eventToken = 6L, currentToken = 7L,
            setupToken = 0L))
        assertTrue(service().contains("setupCompleteChale("))
    }

    @Test fun k2RestartParPreLineCancel() {
        // Nayi key restart par purani pre-line band —
        // Live greeting overlap nahi.
        assertTrue(GeminiBaat242.preLineCancelChahiye(
            keyGreeting = true, restartHai = true))
        // Bina restart ya bina key-greeting aam bolna
        // band nahi hota.
        assertFalse(GeminiBaat242.preLineCancelChahiye(
            keyGreeting = true, restartHai = false))
        assertFalse(GeminiBaat242.preLineCancelChahiye(
            keyGreeting = false, restartHai = true))
        assertFalse(GeminiBaat242.preLineCancelChahiye(
            keyGreeting = false, restartHai = false))
        val svc = service()
        assertTrue(svc.contains("preLineCancelChahiye("))
        assertTrue(svc.contains(
            "stopSpeaking(\"nayi-key-live-restart\")"))
    }

    @Test fun m4StopTaskBolRokaAsalSabootPar() {
        // Asal bol raha tha + stop epoch badla = roka.
        assertTrue(GeminiBaat242.stopTaskBolRokaSach(
            asalBolRahaTha = true,
            epochPehle = 3L, epochBaad = 4L))
        // Stale non-IDLE (asal bol nahi raha) par tick
        // nahi, epoch badle tab bhi.
        assertFalse(GeminiBaat242.stopTaskBolRokaSach(
            asalBolRahaTha = false,
            epochPehle = 3L, epochBaad = 4L))
        // Stop asal chala hi nahi (epoch wahi) to tick
        // nahi.
        assertFalse(GeminiBaat242.stopTaskBolRokaSach(
            asalBolRahaTha = true,
            epochPehle = 3L, epochBaad = 3L))
        // Wiring: bol-raha saboot playbackState andaza
        // nahi, asal fallback speak ginti hai.
        val svc = service()
        assertTrue(svc.contains("stopTaskBolRokaSach("))
        assertTrue(svc.contains("fallbackSpeakChalRaha"))
    }

    @Test fun p3StopLiveTickMissMicTapSessionParNahi() {
        // Settings se chala session + settings off Save:
        // purana sach, tick nahi.
        assertTrue(GeminiBaat242.stopLiveSettingsOffSach(
            prefLiveOff = true, sessionSettingsSe = true))
        // Mic-tap (settings se nahi) session settings
        // off par band ho to asal STOP hai — andaza
        // tick nahi rokega.
        assertFalse(GeminiBaat242.stopLiveSettingsOffSach(
            prefLiveOff = true, sessionSettingsSe = false))
        // Pref on hai to settings-off hai hi nahi.
        assertFalse(GeminiBaat242.stopLiveSettingsOffSach(
            prefLiveOff = false, sessionSettingsSe = true))
        assertFalse(GeminiBaat242.stopLiveSettingsOffSach(
            prefLiveOff = false, sessionSettingsSe = false))
        assertTrue(service().contains(
            "stopLiveSettingsOffSach("))
    }

    @Test fun p2Cooldown15sSach60sJhoothNahi() {
        assertEquals(15_000L, GeminiBaat242.LIVE_COOLDOWN_MS)
        // Fallback ke 14s baad roka, 15s par chale.
        assertTrue(GeminiBaat242.cooldownRokaSach(
            lastFallbackMs = 100_000L, nowMs = 114_000L))
        assertFalse(GeminiBaat242.cooldownRokaSach(
            lastFallbackMs = 100_000L, nowMs = 115_000L))
        assertFalse(GeminiBaat242.cooldownRokaSach(
            lastFallbackMs = 100_000L, nowMs = 160_000L))
        // Fallback hua hi nahi to cooldown nahi.
        assertFalse(GeminiBaat242.cooldownRokaSach(
            lastFallbackMs = 0L, nowMs = 100_000L))
        val svc = service()
        assertTrue(svc.contains("cooldownRokaSach("))
        assertFalse(svc.contains("within 60s"))
        assertFalse(svc.contains("60 s cooldown"))
        assertFalse(svc.contains("within 60 s"))
    }

    @Test fun p2ShownSpokenFallbackLineChatMeBhi() {
        // chatMeDikhao flag hi gaya — har fallback line
        // chat + awaaz dono, shown=spoken bandish se.
        val svc = service()
        assertFalse(svc.contains("chatMeDikhao"))
        // Task-refusal aur cooldown line bhi chat me.
        val taskHissa = svc.substringAfter(
            "\"live-task-running\"")
        assertTrue(svc.contains("Ek kaam abhi chal raha hai"))
        assertTrue(taskHissa.isNotEmpty())
        assertTrue(svc.split("addChatMessage(\"Jarvis\", line)")
            .size - 1 >= 3)
    }

    @Test fun m6LiveStartFailDedupeChupNaKare() {
        // Live-start-fail line dedupe se nahi rukegi —
        // dusra asal fail bhi bolega.
        assertFalse(GeminiBaat242.speakDedupeChale(
            GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL))
        // Aam speak_text par launch-bounce dedupe kayam.
        assertTrue(GeminiBaat242.speakDedupeChale(
            GeminiBaat242.SPEAK_ORIGIN_SPEAK_TEXT))
        assertTrue(GeminiBaat242.speakDedupeChale(null))
        assertTrue(GeminiBaat242.speakDedupeChale("ajnabi"))
        assertTrue(service().contains("speakDedupeChale("))
    }

    @Test fun p19VoiceManagerCommentSach() {
        val vm = source(
            "src/main/java/com/jarvis/autonomous/" +
                "voice/VoiceManager.kt")
        assertFalse(vm.contains("Swara primary"))
        assertTrue(vm.contains("fallback awaaz"))
    }
}
