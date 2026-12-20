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
        assertTrue(LiveHaathPolicy.canvasTapFaisla245(
            true, true, true, false, "com.game", "com.game", true))
        // Package badla: purane snapshot par tap nahi.
        assertFalse(LiveHaathPolicy.canvasTapFaisla245(
            true, true, true, false, "com.game", "com.bank", true))
        // Fresh jaanch fail (null): fail-closed.
        assertFalse(LiveHaathPolicy.canvasTapFaisla245(
            true, true, true, false, "com.game", null, null))
        // Sensitive payment: canvas par bhi band.
        assertFalse(LiveHaathPolicy.canvasTapFaisla245(
            true, true, true, true, "com.game", "com.game", true))
        // Game mode nahi, element khaali: void tap band kayam.
        assertFalse(LiveHaathPolicy.canvasTapFaisla245(
            false, true, true, false, "com.game", "com.game", true))
    }

    @Test fun engineCallerWiring() {
        val e = src("app/src/main/java/com/jarvis/autonomous/agent/JarvisAgentEngine.kt")
        assertTrue(e.contains("LiveHaathPolicy.canvasTapAllowed("))
        assertTrue(e.contains("LiveHaathPolicy.canvasTapFaisla245("))
        assertTrue(e.contains("screen badal gayi bhai"))
    }
}
