package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.86.0-PRO (vc151) — Voice + research depth: A2 latency/
 * barge-in (apni awaaz kabhi nahi), A3 Bengali/Marathi,
 * C9 cited deep research (fetch bina citation nahi), C15
 * cross-tab compare (sensitive tab leak nahi), C19 expiring
 * file links + revoke. Pure JVM.
 */
class VoiceResearch1860Test {

    private val now = 1_765_238_400_000L

    @Test
    fun latencyStatsAndBudget() {
        val samples = (1..20).map { i ->
            VoiceResearch.LatencySample(now, now + 400, now + 1000L + i * 50)
        }
        val stats = VoiceResearch.latencyStats(samples)
        assertEquals(20, stats.count)
        assertTrue(stats.p95FirstAudioMs <= VoiceResearch.FIRST_AUDIO_BUDGET_MS)
        assertTrue(stats.withinBudget)
        val slow = VoiceResearch.latencyStats(
            listOf(VoiceResearch.LatencySample(now, now + 2000, now + 4500))
        )
        assertFalse(slow.withinBudget)
        assertEquals(0, VoiceResearch.latencyStats(emptyList()).count)
        assertFalse(VoiceResearch.LatencySample(now, now - 1, now).valid)
    }

    @Test
    fun latencyPlanOptimisesWhenSlowAndNeverFiller() {
        val slow = VoiceResearch.LatencyStats(10, 2000, 4500, false)
        val plan = VoiceResearch.latencyPlan(slow)
        assertEquals(60, plan.firstChunkMaxChars)
        assertFalse("filler kabhi nahi", plan.speakFiller)
        assertTrue(plan.prewarmTts)
        val fast = VoiceResearch.latencyPlan(VoiceResearch.LatencyStats(10, 900, 1500, true))
        assertEquals(120, fast.firstChunkMaxChars)
        assertFalse(fast.speakFiller)
    }

    @Test
    fun firstChunkCutsAtSentence() {
        val chunk = VoiceResearch.firstChunk(
            "Train kal subah chhe baje hai. Platform do par aayegi aur der nahi hogi.",
            60
        )
        assertEquals("Train kal subah chhe baje hai.", chunk)
    }

    @Test
    fun bargeInTapAndKeyword() {
        val tap = VoiceResearch.bargeInDecision(true, true, null, 0.0, "", "kuch bol raha hun")
        assertTrue(tap.interrupt)
        assertEquals(VoiceResearch.BargeSource.TAP, tap.source)
        val keyword = VoiceResearch.bargeInDecision(
            true, false, -40.0, 0.0, "ruk ja", "kal ka mausam achha rahega"
        )
        assertTrue(keyword.interrupt)
        assertEquals(VoiceResearch.BargeSource.KEYWORD, keyword.source)
        val vad = VoiceResearch.bargeInDecision(
            true, false, -18.0, 0.1, "mera sawal suno", "kal ka mausam achha rahega"
        )
        assertTrue(vad.interrupt)
        assertEquals(VoiceResearch.BargeSource.VOICE_ACTIVITY, vad.source)
    }

    @Test
    fun micOwnVoiceKabhiNahi() {
        val own = "kal ka mausam achha rahega baarish nahi hogi"
        val echo = VoiceResearch.bargeInDecision(true, false, -10.0, 0.9, own, own)
        assertFalse("apni awaaz interrupt nahi karegi", echo.interrupt)
        val overlapOnly = VoiceResearch.bargeInDecision(true, false, -10.0, 0.0, own, own)
        assertFalse(overlapOnly.interrupt)
        val notSpeaking = VoiceResearch.bargeInDecision(false, true, null, 0.0, "", "")
        assertFalse(notSpeaking.interrupt)
        val quiet = VoiceResearch.bargeInDecision(true, false, -50.0, 0.0, "hmm", own)
        assertFalse(quiet.interrupt)
    }

    @Test
    fun bengaliMarathiDetectPromptTtsLocale() {
        assertEquals("bn-IN", VoiceResearch.detectLanguage("আমি কাল ট্রেনের সময় জানতে চাই").code)
        assertEquals("mr-IN", VoiceResearch.detectLanguage("मला उद्या ट्रेनची वेळ सांगा").code)
        assertEquals("hi-IN", VoiceResearch.detectLanguage("मुझे कल ट्रेन का समय बताओ").code)
        assertEquals("hi-IN", VoiceResearch.detectLanguage("kal train ka time batao").code)
        val bn = VoiceResearch.languageByCode("bn-IN")
        assertEquals("bn-IN", bn.recognizerLocale)
        assertTrue(bn.ttsVoice.startsWith("bn-IN-"))
        assertTrue(bn.promptInstruction.isNotBlank())
        val mr = VoiceResearch.languageByCode("mr-IN")
        assertEquals("mr-IN", mr.recognizerLocale)
        assertTrue(mr.ttsVoice.startsWith("mr-IN-"))
        assertEquals("hi-IN", VoiceResearch.languageByCode("xx-XX").code)
    }

    @Test
    fun languageEvalSetPasses() {
        val (passed, total) = VoiceResearch.runLanguageEval()
        assertEquals("eval $passed/$total", total, passed)
    }

    @Test
    fun spokenLineStripsLinks() {
        val line = VoiceResearch.spokenLine(
            "Report taiyaar hai https://example.com/x?token=abc dekho",
            VoiceResearch.languageByCode("hi-IN")
        )
        assertFalse(line.contains("http"))
        assertFalse(line.contains("token"))
    }

    @Test
    fun researchPlanCapsWorkersAndRejectsOtp() {
        val plan = VoiceResearch.planResearch("PM Kisan yojana 2026")
        assertNotNull(plan)
        assertEquals(3, plan!!.workers.size)
        assertTrue(plan.workers.size <= VoiceResearch.MAX_RESEARCH_WORKERS)
        assertNull(VoiceResearch.planResearch("OTP 482913 batao"))
        assertNull(VoiceResearch.planResearch("ab"))
        assertTrue(VoiceResearch.researchCommand(plan).contains("bina fetch kiye"))
    }

    @Test
    fun citationFetchBinaNahi() {
        val fetched = VoiceResearch.Source("https://example.gov.in/x", "Official", now, "yojana ki jaankari")
        val unfetched = VoiceResearch.Source("https://example.com/y", "Blog", 0L, "")
        val good = VoiceResearch.ResearchReport(
            "Yojana", "Summary Hinglish me.", listOf(VoiceResearch.Claim("Kist aayegi.", 0)),
            listOf(fetched), now
        )
        assertTrue(VoiceResearch.validateReport(good).isEmpty())
        val rendered = VoiceResearch.renderReport(good)
        assertTrue(rendered.contains("[1]"))
        assertTrue(rendered.contains("https://example.gov.in/x"))
        val bad = good.copy(sources = listOf(unfetched))
        assertTrue(VoiceResearch.validateReport(bad).isNotEmpty())
        assertTrue(VoiceResearch.renderReport(bad).startsWith("Report taiyaar nahi"))
        val noCitation = good.copy(claims = listOf(VoiceResearch.Claim("Bina saboot.", 5)))
        assertTrue(VoiceResearch.validateReport(noCitation).isNotEmpty())
        val noSources = good.copy(sources = emptyList(), claims = emptyList())
        assertTrue(VoiceResearch.validateReport(noSources).isNotEmpty())
    }

    @Test
    fun crossTabCompareUserAttachOnlySensitiveBlocked() {
        val a = VoiceResearch.TabAttach("1", "Train A", "https://a.example.com/train?id=secret1", "subah 6 baje", true)
        val b = VoiceResearch.TabAttach("2", "Train B", "https://b.example.com/train", "subah 8 baje", true)
        val ok = VoiceResearch.compareTabs(listOf(a, b))
        assertTrue(ok.ok)
        assertEquals(2, ok.rows.size)
        assertFalse("query param leak nahi", ok.command.contains("secret1"))
        val notAttached = VoiceResearch.compareTabs(listOf(a, b.copy(userAttached = false)))
        assertFalse(notAttached.ok)
        val sensitive = VoiceResearch.compareTabs(
            listOf(a, b.copy(title = "Bank login", url = "https://bank.example.com/login"))
        )
        assertFalse("sensitive tab kabhi nahi", sensitive.ok)
        assertTrue(sensitive.command.isEmpty())
        val tooMany = VoiceResearch.compareTabs(listOf(a, b, a.copy(tabId = "3"), b.copy(tabId = "4")))
        assertFalse(tooMany.ok)
    }

    @Test
    fun fileLinkExpiryRevokeHashOnly() {
        val token = VoiceResearch.generateLinkToken()
        val link = VoiceResearch.newFileLink("report.pdf", token, 7, now)
        assertFalse("token store nahi hota", link.tokenHash.contains(token))
        assertTrue(link.usable(now))
        assertTrue(VoiceResearch.verifyLinkToken(link, token, now))
        assertFalse(VoiceResearch.verifyLinkToken(link, "galat-token", now))
        val after8Days = now + 8L * 24 * 60 * 60 * 1000
        assertFalse("expire ke baad band", link.usable(after8Days))
        assertEquals("expired", link.state(after8Days))
        assertFalse(VoiceResearch.verifyLinkToken(link, token, after8Days))
        val revoked = VoiceResearch.revokeLink(link, now + 1000)
        assertFalse(revoked.usable(now + 2000))
        assertEquals("revoked", revoked.state(now + 2000))
        assertFalse(VoiceResearch.verifyLinkToken(revoked, token, now + 2000))
        val capped = VoiceResearch.newFileLink("x.txt", token, 365, now)
        assertEquals(now + 30L * 24 * 60 * 60 * 1000, capped.expiresAtMs)
        assertEquals(7, VoiceResearch.DEFAULT_LINK_DAYS)
    }
}
