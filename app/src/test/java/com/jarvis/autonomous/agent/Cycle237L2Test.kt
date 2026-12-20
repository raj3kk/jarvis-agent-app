package com.jarvis.autonomous.agent

import com.jarvis.autonomous.voice.VideoPump237
import com.jarvis.autonomous.voice.VideoPumpGate237
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.7 L2: GameLoop caller wiring + STOP har phase +
 * video consent gate. Phone proof naam se alag. */
class Cycle237L2Test {

    @Test fun actionParseMultiJoystickGatePoints() {
        assertEquals(GameLoopPolicy.GameAction.Tap(500, 600),
            GameLoopPolicy.parseAction("tap 500 600"))
        val multi = GameLoopPolicy.parseAction(
            "multi_tap 100,200;800,200 150")
        assertTrue(multi is GameLoopPolicy.GameAction.MultiTap)
        assertEquals(2, GameLoopPolicy.pointsOf(multi!!).size)
        val joy = GameLoopPolicy.parseAction("joystick 200 800 150 -50 900")
        assertTrue(joy is GameLoopPolicy.GameAction.Joystick)
        // gate point: shuru + ant (clamp screen andar)
        assertEquals(listOf(200 to 800, 350 to 750),
            GameLoopPolicy.pointsOf(joy!!))
        // galat/bahar coord = null, act kabhi nahi
        assertNull(GameLoopPolicy.parseAction("tap 1001 5"))
        assertNull(GameLoopPolicy.parseAction("tap -1 5"))
        assertNull(GameLoopPolicy.parseAction("joystick 200 800 0 0"))
        assertNull(GameLoopPolicy.parseAction("multi_tap 1,1;2,2;3,3;4,4;5,5"))
        assertNull(GameLoopPolicy.parseAction("kuch bhi"))
        assertNull(GameLoopPolicy.parseAction(null))
        assertTrue(GameLoopPolicy.REFLEX_SACH.contains("reflex/FPS"))
    }

    @Test fun consentGateBinaFrameNahi() {
        // consent nahi = frame nahi, baaki sab sahi ho tab bhi
        assertFalse(VideoPumpGate237.bhejein(
            10_000, 0, liveZinda = true, consent = false,
            sensitive = false, frameBadla = true))
        // sensitive screen = nahi; live band = nahi; wahi frame = nahi
        assertFalse(VideoPumpGate237.bhejein(
            10_000, 0, true, consent = true,
            sensitive = true, frameBadla = true))
        assertFalse(VideoPumpGate237.bhejein(
            10_000, 0, liveZinda = false, consent = true,
            sensitive = false, frameBadla = true))
        assertFalse(VideoPumpGate237.bhejein(
            10_000, 0, true, consent = true,
            sensitive = false, frameBadla = false))
        // 1fps seema: 999ms par nahi, 1000ms par haan
        assertFalse(VideoPumpGate237.bhejein(
            1_999, 1_000, true, consent = true,
            sensitive = false, frameBadla = true))
        assertTrue(VideoPumpGate237.bhejein(
            2_000, 1_000, true, consent = true,
            sensitive = false, frameBadla = true))
        // consent wapas = haal turant band (pump job cancel rasta)
        VideoPump237.consentWapas()
        assertFalse(VideoPump237.consentHai())
        assertFalse(VideoPump237.chalRahaHai())
        assertTrue(VideoPump237.PRIVACY_SACH.contains("save nahi"))
    }

    @Test fun gameLoopStopDecideKeBaadActNahi() = runBlocking {
        var stopped = false
        var actCount = 0
        val loop = GameLoop(
            captureGray = { IntArray(64 * 36) { 7 } },
            decide = { stopped = true; "tap 500 500" },
            act = { actCount++; true },
            isStopped = { stopped },
        )
        val r = loop.run()
        assertEquals(0, actCount)
        assertTrue(r.sach.contains("STOP"))
    }

    @Test fun gameLoopPooraChaleDonePar() = runBlocking {
        var actCount = 0
        val actions = mutableListOf<String>()
        var frame = 0
        val loop = GameLoop(
            captureGray = { IntArray(64 * 36) { frame++ * 40 } },
            decide = { kadam ->
                if (kadam < 2) "multi_tap 100,200;800,200" else "done"
            },
            act = { a -> actCount++; actions.add(a); true },
            isStopped = { false },
        )
        val r = loop.run()
        assertEquals(2, actCount)
        assertEquals(2, r.kadam)
        assertTrue(r.sach.contains("pura"))
        // runner ek-tap band idempotent, chal nahi raha to sach
        assertFalse(GameLoopRunner237.isRunning())
        assertTrue(GameLoopRunner237.bandKaro()
            .contains("chal hi nahi"))
    }
}
