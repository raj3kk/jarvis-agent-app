package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.ApiKeyConsentRecord243
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.LogBook1980
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.data.SelfExtensionStore
import com.jarvis.autonomous.live.LiveStreamCoordinator
import com.jarvis.autonomous.ui.BrainRefresh244
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.4.4 integrator — lane baki jad fix ke pure saboot:
 * github_pat_ seema mel, item12 naam=saboot, N1
 * signalsComplete fail-closed, N2 autoReply default/
 * load-fail OFF, BrainSettings P9 refresh faisla.
 * Phone proof baki (delivered != phone-verified).
 * Token tukde sirf "A" dohra kar bane hain, asal key
 * kabhi nahi.
 */
class Cycle244IntegratorTest {

    @Test fun githubPatSeemaDasSabJagahMel() {
        val das = "github_pat_" + "A".repeat(10)
        val nau = "github_pat_" + "A".repeat(9)
        // Rok (TrainedSach239): 10 = rok, 9 = rok nahi.
        assertNotNull(TrainedSach239.personalDetailWajah(
            "mera $das hai"))
        assertNull(TrainedSach239.personalDetailWajah(
            "mera $nau hai"))
        // Card mask (PlanHandler239.cardSaaf): 10 mask.
        assertFalse(PlanHandler239.cardSaaf("x $das y")
            .contains("github_pat_"))
        // Log mask (LogBook1980.redact): 10 mask, 9 seema
        // ke neeche (rok se mel).
        assertFalse(LogBook1980.redact("x $das y")
            .contains("github_pat_"))
        assertTrue(LogBook1980.redact("x $nau y")
            .contains("github_pat_"))
        // Diagnostic mask: 10 mask.
        assertFalse(JarvisStateRepository
            .sanitizeDiagnosticMessage("x $das y")
            .contains("github_pat_"))
    }

    @Test fun item12NaamSabootJitna() {
        val item12 = PhoneTest242.items[11]
        assertEquals(12, item12.number)
        assertEquals("live_awaaz", item12.signalId)
        assertTrue(item12.naam.contains("Live awaaz aayi"))
        // Achernar daava item12 naam me nahi; item31 alag.
        assertFalse(item12.naam.contains("Achernar awaaz"))
        assertEquals(31,
            PhoneTest242.itemForSignal("achernar_awaaz")?.number)
        assertEquals(12,
            PhoneTest242.itemForSignal("live_awaaz")?.number)
    }

    @Test fun signalsCompleteGayabFailClosed() {
        val dir = Files.createTempDirectory(
            "jarvis244-test").toFile()
        try {
            val store = SelfExtensionStore(dir)
            val candidate = ResearchCandidate(
                name = "pdfbox",
                sourceUrl = "https://example.invalid/pdfbox",
                licence = "Apache-2.0",
                costUsd = "\$0",
                needsCard = false,
                needsAccount = false,
                needsNetwork = false,
                lastUpdated = "2026-01-15",
                hostRequirements = emptyList(),
                kind = SkillKind.STEP,
                evidence = emptyList(),
                stale = false,
                suggestedSteps = emptyList(),
                signalsComplete = true)
            val json = store.reportToJson(
                capability = "convert-pdf",
                signature = "sig244",
                researchedAtMs = 1_700_000_000_000L,
                llmCalls = 1, fetches = 1, durationMs = 1L,
                outcome = "CANDIDATES_FOUND",
                failureReason = "",
                candidates = listOf(candidate))
            // Field hai to sach kayam.
            assertTrue(store.parseReport(
                json, "convert-pdf", "sig244")!!
                .candidates.first().signalsComplete)
            // Field gayab (purana/kharab record) = false,
            // approval kinara paar nahi (N1).
            val binaField = json.replace(
                "\"signalsComplete\":true,", "")
            assertFalse(binaField.contains("signalsComplete"))
            assertFalse(store.parseReport(
                binaField, "convert-pdf", "sig244")!!
                .candidates.first().signalsComplete)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun autoReplyDefaultAurLoadFailOff() {
        // Pehli baar saved nahi = OFF; saved haan = ON;
        // saved na = OFF. Load-fail raasta getOrDefault
        // (false) hai (caller LiveScreen loadAutoReply).
        assertFalse(LiveStreamCoordinator
            .autoReplyLoadFaisla(false, false))
        assertFalse(LiveStreamCoordinator
            .autoReplyLoadFaisla(false, true))
        assertTrue(LiveStreamCoordinator
            .autoReplyLoadFaisla(true, true))
        assertFalse(LiveStreamCoordinator
            .autoReplyLoadFaisla(true, false))
        assertFalse(LiveStreamCoordinator.PendingLiveConfig()
            .autoReply)
    }

    @Test fun brainRefreshTickFaisla() {
        val record = ApiKeyConsentRecord243.Record(
            1_700_000_000_000L, "card",
            ApiKeyConsentRecord243.VERSION)
        // Record wahi: user ka hataya tick kayam.
        assertFalse(BrainRefresh244.tickRefresh(
            record, record, puranaTick = false,
            keyLagi = true))
        assertTrue(BrainRefresh244.tickRefresh(
            record, record, puranaTick = true,
            keyLagi = true))
        // Dusri screen se naya record: tick record+key par.
        assertTrue(BrainRefresh244.tickRefresh(
            null, record, puranaTick = false,
            keyLagi = true))
        assertFalse(BrainRefresh244.tickRefresh(
            null, record, puranaTick = false,
            keyLagi = false))
        // Record gaya (key hati): tick band.
        assertFalse(BrainRefresh244.tickRefresh(
            record, null, puranaTick = true,
            keyLagi = false))
    }

}
