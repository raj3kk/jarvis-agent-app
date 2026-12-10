package com.jarvis.autonomous.skills.flow

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.52.0 — Flow / Veo policy: durations, prompt validation,
 * aspect by platform, the browser-agent goal, and the newest
 * downloaded clip lookup.
 */
class FlowVideoPolicyTest {

    @Test
    fun validDurationsAreFourSixEight() {
        assertTrue(FlowVideoPolicy.VALID_DURATIONS_SEC.contains(4))
        assertTrue(FlowVideoPolicy.VALID_DURATIONS_SEC.contains(6))
        assertTrue(FlowVideoPolicy.VALID_DURATIONS_SEC.contains(8))
        assertNull(FlowVideoPolicy.validateDurationSec(4))
        assertNull(FlowVideoPolicy.validateDurationSec(6))
        assertNull(FlowVideoPolicy.validateDurationSec(8))
        assertNotNull(FlowVideoPolicy.validateDurationSec(5))
        assertNotNull(FlowVideoPolicy.validateDurationSec(10))
        assertNotNull(FlowVideoPolicy.validateDurationSec(0))
    }

    @Test
    fun promptValidationOnlyRefusesBlank() {
        assertNotNull(FlowVideoPolicy.validatePrompt(""))
        assertNotNull(FlowVideoPolicy.validatePrompt("   "))
        assertNull(FlowVideoPolicy.validatePrompt("Ek royal golden Jarvis emblem, cinematic"))
    }

    @Test
    fun aspectIsVerticalOnlyForInstagramOnly() {
        assertEquals("9:16", FlowVideoPolicy.aspectForPlatforms(listOf("instagram")))
        assertEquals("16:9", FlowVideoPolicy.aspectForPlatforms(listOf("youtube")))
        assertEquals("16:9", FlowVideoPolicy.aspectForPlatforms(listOf("instagram", "youtube")))
        assertEquals("16:9", FlowVideoPolicy.aspectForPlatforms(listOf("facebook")))
        assertEquals("16:9", FlowVideoPolicy.aspectForPlatforms(emptyList()))
    }

    @Test
    fun goalNamesPromptDurationAspectAndDownload() {
        val goal = FlowVideoPolicy.buildGoal("Ek royal video", 6, "9:16")
        assertTrue(goal.contains("Ek royal video"))
        assertTrue(goal.contains("6 second"))
        assertTrue(goal.contains("9:16"))
        assertTrue(goal.contains("flow.google.com"))
        assertTrue(goal.contains("Download"))
        // The agent must stop (not invent) at login / OTP / captcha / payment.
        assertTrue(goal.contains("login"))
        assertTrue(goal.contains("OTP"))
        assertTrue(goal.contains("captcha"))
    }

    @Test
    fun sessionMissingLineNamesFlowAndTheBrowserTab() {
        val line = FlowVideoPolicy.sessionMissingLine()
        assertTrue(line.contains("flow.google.com"))
        assertTrue(line.contains("Browser tab"))
        assertTrue(line.contains("login"))
    }

    @Test
    fun flowUrlIsTheWebApp() {
        assertEquals("https://flow.google.com", FlowVideoPolicy.FLOW_URL)
        assertEquals("https://flow.google.com/", FlowVideoPolicy.FLOW_HOST_URL)
    }

    @Test
    fun newestMp4FindsOnlyRecentMp4s() {
        val dir = File.createTempFile("flowtest", "").let {
            it.delete()
            it.mkdir()
            it
        }
        try {
            val old = File(dir, "old.mp4").apply {
                writeText("old")
                setLastModified(System.currentTimeMillis() - 60_000L)
            }
            val newer = File(dir, "new.mp4").apply {
                writeText("new")
                setLastModified(System.currentTimeMillis())
            }
            File(dir, "notes.txt").apply { writeText("not a video") }
            val since = System.currentTimeMillis() - 5_000L
            val found = FlowVideoPolicy.newestMp4(dir, since)
            assertNotNull(found)
            assertEquals(newer.absolutePath, found!!.absolutePath)
            assertEquals("new.mp4", FlowVideoPolicy.displayName(found))
            // Nothing new since a future instant.
            assertNull(FlowVideoPolicy.newestMp4(dir, System.currentTimeMillis() + 60_000L))
            // A missing dir is "no download", never a crash.
            assertNull(FlowVideoPolicy.newestMp4(File(dir, "nope"), since))
            old.delete()
        } finally {
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
    }
}
