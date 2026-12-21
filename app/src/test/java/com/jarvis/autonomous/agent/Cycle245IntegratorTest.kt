package com.jarvis.autonomous.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2.4.5 integrator: engine canvas caller + race wiring pin. */
class Cycle245IntegratorTest {
    private fun src(path: String): String {
        val roots = listOf("", "app/", "../")
        for (r in roots) {
            val f = File(r + path)
            if (f.exists()) return f.readText()
        }
        // Gradle test working dir app/ hota hai; repo root se bhi.
        var dir: File? = File(".").canonicalFile
        while (dir != null) {
            val f = File(dir, path)
            if (f.exists()) return f.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source nahi mila: $path")
    }

    @Test fun canvasRaceFaisla() {
        // Screen wahi, game canvas khaali: chalega.
        assertTrue(LiveHaathPolicy.canvasTapFaisla246(
            true, true, true, "com.game", "com.game", true, false))
        // Package badla: purane snapshot par tap nahi.
        assertFalse(LiveHaathPolicy.canvasTapFaisla246(
            true, true, true, "com.game", "com.bank", true, false))
        // Fresh jaanch fail (null): fail-closed.
        assertFalse(LiveHaathPolicy.canvasTapFaisla246(
            true, true, true, "com.game", null, null, false))
        // Sensitive payment: canvas par bhi band.
        assertFalse(LiveHaathPolicy.canvasTapFaisla246(
            true, true, true, "com.game", "com.game", true, true))
        // Game mode nahi, element khaali: void tap band kayam.
        assertFalse(LiveHaathPolicy.canvasTapFaisla246(
            false, true, true, "com.game", "com.game", true, false))
    }

    @Test fun engineCallerWiring() {
        val e = src("app/src/main/java/com/jarvis/autonomous/agent/JarvisAgentEngine.kt")
        assertTrue(e.contains("LiveHaathPolicy.canvasTapAllowed("))
        assertTrue(e.contains("LiveHaathPolicy.canvasTapFaisla246("))
        assertTrue(e.contains("screen badal gayi bhai"))
    }
}
