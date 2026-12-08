package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.9.0 (v2) — Talker progress throttling/dedupe/stale/stalled
 * (DESIGN §3.3). Pure JVM tests.
 *
 * 1.36.14 (F2): progress is VISUAL ONLY — it is never spoken, so
 * shouldSpeak (and its 30 s / 60 s speak tests) is GONE. The chat
 * throttle, stale, stalled, and ETA rules below are unchanged.
 */
class TalkerProgressPolicyTest {

    private fun progress(label: String = "Kaam A", emittedAtMs: Long = 0L) =
        ExecutorProgress(
            commandId = "c", stepIndex = 1, stepTotal = 3, stepLabel = label,
            isMilestone = true, emittedAtMs = emittedAtMs
        )

    @Test
    fun chatAllowedAfterFiveSecondsWhenLabelOrFractionChanged() {
        val p = progress()
        assertTrue(TalkerProgressPolicy.shouldPostToChat(p, 5_000L, 0L, null, -1.0))
        assertFalse(TalkerProgressPolicy.shouldPostToChat(p, 4_999L, 0L, null, -1.0))
        // Same label AND same fraction → no re-post.
        assertFalse(TalkerProgressPolicy.shouldPostToChat(p, 60_000L, 0L, "Kaam A", -1.0))
        // Same label but a new fraction → post.
        assertTrue(
            TalkerProgressPolicy.shouldPostToChat(
                p.copy(progressFraction = 0.5), 60_000L, 0L, "Kaam A", -1.0
            )
        )
    }

    @Test
    fun staleAndStalledBoundaries() {
        assertFalse(TalkerProgressPolicy.isStale(progress(emittedAtMs = 0L), 120_000L))
        assertTrue(TalkerProgressPolicy.isStale(progress(emittedAtMs = 0L), 120_001L))
        assertFalse(TalkerProgressPolicy.isStalled(1L, 300_000L))
        assertTrue(TalkerProgressPolicy.isStalled(0L, 300_000L))
        assertTrue(TalkerProgressPolicy.isStalled(0L, 600_000L))
    }

    @Test
    fun stalledLineIsHonestAndHasNoHoGaya() {
        val line = TalkerProgressPolicy.stalledLine()
        assertTrue(line.contains("5 minute"))
        assertFalse(line.lowercase().contains("ho gaya"))
    }

    @Test
    fun etaClauseOnlyWhenEtaPositive() {
        assertEquals("", TalkerProgressPolicy.etaClause(-1L))
        assertEquals("", TalkerProgressPolicy.etaClause(0L))
        assertTrue(TalkerProgressPolicy.etaClause(45L).contains("45 second"))
        assertTrue(TalkerProgressPolicy.etaClause(90L).contains("1 minute"))
        assertTrue(TalkerProgressPolicy.etaClause(150L).contains("2 minute"))
    }
}
