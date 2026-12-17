package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.PopupPolicy2100
import com.jarvis.autonomous.data.SubagentSystem
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.1.2-PRO vc177 — baki-gap pura (cross-check 2026-12-16).
 * Captcha auto-solve band, ek-kaam cancel, bade-akshar,
 * quota/restrict saaf line, skills ginati sach, checker asal.
 */
class Gap212Test {

    // 1) Captcha: opt-in ho ya na ho, auto-solve kabhi nahi.
    @Test fun captchaAutoSolveKabhiNahi() {
        assertFalse(Gap212Policy.captchaAutoSolveAllowed())
        assertFalse(PopupPolicy2100.captchaAutoSolveAllowed(
            optIn = true, silent = false))
        assertFalse(PopupPolicy2100.captchaAutoSolveAllowed(
            optIn = true, silent = true))
        assertFalse(PopupPolicy2100.captchaAutoSolveAllowed(
            optIn = false, silent = false))
        val line = Gap212Policy.captchaLine("example.in")
        assertTrue(line.contains("example.in"))
        assertTrue(line.contains("khud"))
    }

    // 3) Bade-akshar bujurg mode pakka scale.
    @Test fun badeAksharScale() {
        assertEquals(1.0f, Gap212Policy.fontScale(false), 0.001f)
        assertTrue(Gap212Policy.fontScale(true) >= 1.3f)
        assertTrue(Gap212Policy.badeAksharLine(true).contains("bade"))
    }

    // 4) Quota/restrict pehchan + saaf line + dusra rasta.
    @Test fun quotaRestrictClassify() {
        assertEquals(Gap212Policy.FailKind.QUOTA,
            Gap212Policy.classify("quota_exceeded", ""))
        assertEquals(Gap212Policy.FailKind.QUOTA,
            Gap212Policy.classify("failed", "Rate limit reached, try later"))
        assertEquals(Gap212Policy.FailKind.QUOTA,
            Gap212Policy.classify("failed", "Too many requests"))
        assertEquals(Gap212Policy.FailKind.RESTRICT,
            Gap212Policy.classify("failed", "Account restricted for unusual activity"))
        assertEquals(Gap212Policy.FailKind.RESTRICT,
            Gap212Policy.classify("account_restricted", ""))
        assertEquals(Gap212Policy.FailKind.OTHER,
            Gap212Policy.classify("timeout", ""))
    }

    @Test fun quotaLineDusraRasta() {
        val q = BrainAuto.finalLine(BrainWork.CHAT, "quota_exceeded", "")
        assertTrue(q.contains("quota"))
        assertTrue(q.contains("API key") || q.contains("dusra"))
        val r = BrainAuto.finalLine(BrainWork.VIDEO, "failed",
            "account restricted")
        assertTrue(r.contains("restrict") || r.contains("rok"))
        assertTrue(r.contains("dusra") || r.contains("key") ||
            r.contains("account"))
        // Restrict par lamba cooldown — baar-baar try account
        // aur bigaad sakta hai.
        assertTrue(BrainAuto.cooldownMs("account_restricted") >=
            12 * 60 * 60_000L)
    }

    // 5) Skills ginati sach + attribution naye 2.
    @Test fun skillsGinatiAurAttribution() {
        assertEquals("cat-flow-video",
            SkillAttribution.skillForAction("FLOW_VIDEO")?.id)
        assertEquals("cat-social-post",
            SkillAttribution.skillForAction("POST_SOCIAL")?.id)
        assertEquals(84, SkillAttribution.CATALOG_TOTAL)
        assertEquals(53, SkillAttribution.DETERMINISTIC_COUNT)
        assertEquals(31, SkillAttribution.PLAYBOOK_COUNT)
        assertEquals(SkillAttribution.CATALOG_TOTAL,
            SkillAttribution.DETERMINISTIC_COUNT +
                SkillAttribution.PLAYBOOK_COUNT)
    }

    // 7) Checker deterministic verdict — LLM bina.
    @Test fun checkerVerdictAsal() {
        val ok = SubagentSystem.checkerVerdict(
            "Research: DONE — jawab mila saboot=2\n" +
                "Browser: DONE — page khula saboot=1")
        assertTrue(ok.first)
        assertTrue(ok.second.contains("saboot"))
        val weak = SubagentSystem.checkerVerdict(
            "Research: DONE — jawab saboot=0\n" +
                "Content: PARTIAL — draft saboot=1")
        assertFalse(weak.first)
        assertTrue(weak.second.contains("Research") ||
            weak.second.contains("Content"))
        val khaali = SubagentSystem.checkerVerdict("")
        assertFalse(khaali.first)
    }

    // 2) Queue: khada kaam cancel, chalta bache, ginati sahi.
    @Test fun queueKhadaCancel() = runBlocking {
        val pehla = async {
            BrainWorkQueue.enqueue("VIDEO") { delay(400); "pehla" }
        }
        delay(80)
        val dusra = async {
            runCatching {
                BrainWorkQueue.enqueue("IMAGE") { "dusra" }
            }
        }
        delay(80)
        val snap = BrainWorkQueue.snapshot()
        assertEquals(2, snap.size)
        val waiting = snap.first { it.state ==
            BrainWorkQueue.EntryState.WAITING }
        assertTrue(BrainWorkQueue.cancel(waiting.id))
        val dusraNatija = dusra.await()
        assertTrue(dusraNatija.isFailure)
        assertEquals("pehla", pehla.await())
        assertTrue(BrainWorkQueue.snapshot().isEmpty())
        assertEquals(0, BrainWorkQueue.waitingCount())
        assertEquals(0, BrainWorkQueue.runningCount())
    }

    // 2) Chalta kaam cancel — registry sach, dusra kaam chale.
    @Test fun queueChaltaCancel() = runBlocking {
        val chalta = async {
            runCatching {
                BrainWorkQueue.enqueue("VIDEO") {
                    delay(5_000); "nahi"
                }
            }
        }
        delay(80)
        val running = BrainWorkQueue.snapshot().first {
            it.state == BrainWorkQueue.EntryState.RUNNING }
        assertTrue(BrainWorkQueue.cancel(running.id))
        assertTrue(chalta.await().isFailure)
        assertTrue(BrainWorkQueue.snapshot().isEmpty())
        val agla = BrainWorkQueue.enqueue("IMAGE") { "agla-ok" }
        assertEquals("agla-ok", agla)
    }

    @Test fun cancelLineSeemaSaaf() {
        val line = Gap212Policy.cancelLine(running = true)
        assertTrue(line.contains("killAll") || line.contains("sab"))
        val waiting = Gap212Policy.cancelLine(running = false)
        assertTrue(waiting.contains("queue"))
        assertNotNull(Gap212Policy.cancelledFailureLine("VIDEO"))
        assertTrue(Gap212Policy.cancelledFailureLine("VIDEO")
            .contains("roka"))
    }
}
