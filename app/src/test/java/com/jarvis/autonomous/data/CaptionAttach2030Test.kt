package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.3: caption sirf policy nahi — video par attach ka plan. */
class CaptionAttach2030Test {

    @Test fun samplesHarCueAurClearKeSaath() {
        val cues = listOf(
            CreatorMcp.CaptionCue(0, 2000, "Pehli line"),
            CreatorMcp.CaptionCue(2000, 4000, "Dusri line")
        )
        val samples = CaptionAttach2030.planSamples(cues, 10_000)
        // 2 cue + aakhri clear sample (caption gayab ho)
        assertEquals(3, samples.size)
        assertEquals("Pehli line", samples[0].text)
        assertEquals(0L, samples[0].ptsUs)
        assertEquals("", samples[2].text)
        assertEquals(4_000_000L, samples[2].ptsUs)
    }

    @Test fun videoDurationSeAageCueKatTaHai() {
        val cues = listOf(CreatorMcp.CaptionCue(8000, 20000, "Late"))
        val samples = CaptionAttach2030.planSamples(cues, 10_000)
        assertTrue(samples.all { it.ptsUs <= 10_000_000L })
        assertEquals("Late", samples[0].text)
    }

    @Test fun khaaliCueKoiSampleNahi() {
        assertTrue(CaptionAttach2030.planSamples(emptyList(), 5000).isEmpty())
        assertTrue(CaptionAttach2030.planSamples(
            listOf(CreatorMcp.CaptionCue(0, 1000, "  ")), 5000).isEmpty())
    }

    @Test fun outputNaamSaaf() {
        assertEquals("meri-reel-caption.mp4",
            CaptionAttach2030.outputName("meri reel.mp4"))
        assertEquals("video-caption.mp4",
            CaptionAttach2030.outputName(""))
    }
}
