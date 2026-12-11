package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.SectionMemoryPolicy
import com.jarvis.autonomous.voice.OfflineSttPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.81.0 (vc146): GPL-free runtime pin, legal surface, partition. */
class LegalPartition1810Test {

    @Test
    fun `offline STT runtime is the GPL-free 2x line`() {
        assertTrue(OfflineSttPolicy.SHERPA_VERSION.startsWith("2."))
    }

    @Test
    fun `attribution covers bundled and downloadable, no GPL`() {
        assertTrue(LegalInfo.BUNDLED.size >= 20)
        assertTrue(LegalInfo.DOWNLOADABLE.isNotEmpty())
        val all = LegalInfo.BUNDLED + LegalInfo.DOWNLOADABLE
        assertTrue(all.all { it.name.isNotBlank() && it.licence.isNotBlank() })
        assertFalse(all.any { it.licence.contains("GPL") && !it.licence.contains("removed") })
        assertTrue(all.any { it.name.contains("sherpa-onnx") })
        assertTrue(all.any { it.name.contains("Moonshine") })
        assertTrue(all.any { it.name.contains("Silero") })
    }

    @Test
    fun `privacy terms dpdp surfaces are present and honest`() {
        assertTrue(LegalInfo.PRIVACY_LINES.size >= 5)
        assertTrue(LegalInfo.TERMS_LINES.size >= 4)
        assertTrue(LegalInfo.DPDP_LINES.any { it.contains("Delete") })
        // vc147: unified erasure is real now, retained records named.
        assertTrue(LegalInfo.DPDP_LINES.any { it.contains("Unified erasure") })
        assertTrue(LegalInfo.DPDP_LINES.any { it.contains("billing record") })
    }

    @Test
    fun `summary partition - stamped summary stays in its section`() {
        assertTrue(SectionMemoryPolicy.summaryInSection("sec-a", "sec-a"))
        assertFalse(SectionMemoryPolicy.summaryInSection("sec-a", "sec-b"))
        assertFalse(SectionMemoryPolicy.summaryInSection("", "sec-b"))
        assertTrue(SectionMemoryPolicy.summaryInSection("sec-a", ""))
    }

    @Test
    fun `plan stamp survives json round trip, legacy plan parses`() {
        val plan = AgentPlan(
            planId = "p1", goal = "website banao",
            createdAtMs = 1L, updatedAtMs = 2L,
            currentStepId = null, answeredClarifications = emptyList(),
            steps = listOf(PlanStep(id = "s1", kind = "WEB", title = "kholo")),
            sectionId = "sec-a"
        )
        val back = AgentPlan.fromJson(plan.toJson().toString())
        assertEquals("sec-a", back?.sectionId)
        assertEquals("sec-a", plan.toView().sectionId)
        assertTrue(SectionMemoryPolicy.planInSection("sec-a", "sec-a"))
        assertFalse(SectionMemoryPolicy.planInSection("sec-a", "sec-b"))
        assertTrue(SectionMemoryPolicy.planInSection("", "sec-b"))
    }
}
