package com.jarvis.autonomous.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.6 Auto provider — kaam-anusar khud switch, user ko pata nahi. */
class Brain2060Test {

    private fun plan(
        work: BrainWork,
        choice: BrainLaneProvider = BrainLaneProvider.AUTO,
        mode: BrainMode = BrainMode.AUTO,
        loggedIn: Boolean = false,
        health: BrainHealth = BrainHealth(),
        now: Long = 1_000_000L
    ) = BrainAuto.plan(work, choice, mode, loggedIn, health, now)

    @Test fun kaamAnusarKram() {
        assertEquals("gemini", plan(BrainWork.CHAT).first().provider)
        assertEquals("chatgpt", plan(BrainWork.CODE).first().provider)
        assertEquals("chatgpt", plan(BrainWork.WEBSITE).first().provider)
        assertEquals("chatgpt", plan(BrainWork.LONGTERM).first().provider)
        assertEquals("gemini", plan(BrainWork.RESEARCH).first().provider)
        assertEquals("aimode", plan(BrainWork.LIVE_INFO).first().provider)
        assertEquals("guest", plan(BrainWork.LIVE_INFO).first().mode)
        assertEquals("gemini", plan(BrainWork.IMAGE).first().provider)
        assertEquals(listOf("flow", "flow"), plan(BrainWork.VIDEO).map { it.provider })
        assertTrue(plan(BrainWork.VIDEO).all { it.mode == "login" })
        assertEquals("aimode", plan(BrainWork.FILE).first().provider)
        assertEquals("gemini", plan(BrainWork.EXECUTOR).first().provider)
        // Har kaam me backup rasta hai (video chhod kar dusra provider)
        for (w in BrainWork.entries) {
            assertTrue("$w backup", plan(w).size >= 2)
        }
    }

    @Test fun modeAutoLoginHaalatDekhKar() {
        assertEquals("guest", plan(BrainWork.CHAT, loggedIn = false).first().mode)
        assertEquals("login", plan(BrainWork.CHAT, loggedIn = true).first().mode)
        // Explicit choice pehle, dusra mode backup me maujood
        val guestFirst = plan(BrainWork.CHAT, mode = BrainMode.GUEST, loggedIn = true)
        assertEquals("guest", guestFirst.first().mode)
        assertTrue(guestFirst.any { it.mode == "login" })
        val loginFirst = plan(BrainWork.CHAT, mode = BrainMode.LOGIN, loggedIn = false)
        assertEquals("login", loginFirst.first().mode)
        assertTrue(loginFirst.any { it.mode == "guest" })
    }

    @Test fun explicitProviderPehleBackupKhud() {
        val p = plan(BrainWork.CHAT, choice = BrainLaneProvider.CHATGPT)
        assertEquals("chatgpt", p.first().provider)
        assertTrue(p.any { it.provider == "gemini" })
        val img = plan(BrainWork.IMAGE, choice = BrainLaneProvider.FLOW, mode = BrainMode.GUEST)
        // Flow guest image nahi ban sakta — pehle chalne wala rasta, Flow login backup
        assertEquals("gemini", img.first().provider)
        assertTrue(img.any { it.provider == "flow" && it.mode == "login" })
    }

    @Test fun cooldownWalaPeecheAurYaadPersist() {
        val health = BrainHealth()
        val now = 5_000_000L
        health.record(BrainAttempt("gemini", "guest"), "quota_exceeded", now)
        val p = plan(BrainWork.CHAT, health = health, now = now + 1000)
        assertFalse(p.first() == BrainAttempt("gemini", "guest"))
        // Persist round-trip (restart ke baad bhi yaad)
        val restored = BrainHealth.parse(health.serialize())
        assertTrue(restored.cooldownUntil(BrainAttempt("gemini", "guest")) > now)
        // Cooldown khatm hone par wapas pehle
        val later = plan(BrainWork.CHAT, health = health,
            now = now + BrainAuto.cooldownMs("quota_exceeded") + 1)
        assertEquals(BrainAttempt("gemini", "guest"), later.first())
        // Safalta cooldown saaf kar deti hai
        health.record(BrainAttempt("gemini", "guest"), null, now + 2000)
        assertEquals(0L, health.cooldownUntil(BrainAttempt("gemini", "guest")))
    }

    @Test fun cooldownSamaySahi() {
        assertTrue(BrainAuto.cooldownMs("quota_exceeded") >= 3_600_000L)
        assertTrue(BrainAuto.cooldownMs("human_required") in 60_000L..3_600_000L)
        assertTrue(BrainAuto.cooldownMs("timeout") in 60_000L..3_600_000L)
        assertEquals(0L, BrainAuto.cooldownMs("bad_request"))
        assertEquals(0L, BrainAuto.cooldownMs("kill_switch"))
    }

    @Test fun sabCooldownToBhiRastaMile() {
        val health = BrainHealth()
        val now = 9_000_000L
        plan(BrainWork.CHAT).forEach { health.record(it, "quota_exceeded", now) }
        val p = plan(BrainWork.CHAT, health = health, now = now + 1000)
        assertTrue(p.isNotEmpty())
    }

    @Test fun finalLineProviderNaamBina() {
        for (code in listOf("quota_exceeded", "timeout", "human_required",
            "provider_unavailable", "lane_busy", "empty", "kuch_bhi")) {
            val line = BrainAuto.finalLine(BrainWork.CHAT, code, "")
            assertTrue(line.isNotBlank())
            for (name in listOf("ChatGPT", "Gemini", "Flow", "AI Mode",
                "dusra provider chuno", "provider chuno")) {
                assertFalse("$code line me $name", line.contains(name, ignoreCase = true))
            }
        }
        assertTrue(BrainAuto.finalLine(BrainWork.VIDEO, "human_required", "")
            .contains("login", ignoreCase = true))
    }

    @Test fun attemptBudgetFallbackKeLiyeSamayBache() {
        // Pehla attempt pura budget nahi kha sakta
        assertTrue(BrainAuto.attemptTimeoutMs(BrainWork.CHAT, BrainAuto.totalBudgetMs(BrainWork.CHAT)) <
            BrainAuto.totalBudgetMs(BrainWork.CHAT))
        assertTrue(BrainAuto.attemptTimeoutMs(BrainWork.CHAT, 500L) in 1L..499L)
    }

    // ---- Mock lane: khud switch asal chala kar ----

    private class ScriptTransport(
        val script: (provider: String, mode: String) -> String
    ) : BrainTransport {
        val calls = mutableListOf<String>()
        private fun handle(provider: String, mode: String, cb: BrainCallback) {
            calls.add("$provider/$mode")
            when (val r = script(provider, mode)) {
                "ok" -> cb.onResult(mapOf("reply" to "jawab $provider"))
                "empty" -> cb.onResult(mapOf("reply" to ""))
                "human" -> cb.onHumanRequired("login karo")
                "never" -> Unit
                else -> cb.onError(r, "wajah $r")
            }
        }
        override fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback) =
            handle(provider, mode, cb)
        override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) =
            handle(provider, mode, cb)
        override fun video(prompt: String, cb: BrainCallback) = handle("flow", "login", cb)
        override fun decide(trigger: String, context: String, cb: BrainCallback) =
            handle("decide", "guest", cb)
        override fun chatWithFiles(provider: String, mode: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) = handle(provider, mode, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) = handle("aimode", "guest", cb)
    }

    @Test fun failParKhudDusraProvider() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p == "gemini") "provider_unavailable" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .run(BrainWork.CHAT, "namaste")
        assertTrue(out is BrainOutcome.Success)
        assertEquals("jawab chatgpt", (out as BrainOutcome.Success).text)
        assertEquals(listOf("gemini/guest", "chatgpt/guest"), fake.calls)
    }

    @Test fun quotaParSwitchAurCooldownYaad() = runBlocking {
        val health = BrainHealth()
        var saved = ""
        val fake = ScriptTransport { p, _ -> if (p == "gemini") "quota_exceeded" else "ok" }
        val adapter = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            health = health, onHealthChanged = { saved = it.serialize() })
        assertTrue(adapter.run(BrainWork.CHAT, "hi") is BrainOutcome.Success)
        assertTrue(health.cooldownUntil(BrainAttempt("gemini", "guest")) >
            System.currentTimeMillis())
        assertTrue(saved.contains("gemini"))
        // Agli baar atka provider pehle try hi nahi hoga
        val fake2 = ScriptTransport { _, _ -> "ok" }
        val out2 = BrainAdapter(fake2, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            health = health).run(BrainWork.CHAT, "hi")
        assertTrue(out2 is BrainOutcome.Success)
        assertFalse(fake2.calls.first() == "gemini/guest")
    }

    @Test fun humanParGuestBackup() = runBlocking {
        val fake = ScriptTransport { _, m -> if (m == "login") "human" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.LOGIN })
            .run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertTrue(fake.calls.any { it.endsWith("/guest") })
    }

    @Test fun khaaliJawabParSwitch() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p == "gemini") "empty" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .run(BrainWork.RESEARCH, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertEquals("jawab chatgpt", (out as BrainOutcome.Success).text)
    }

    @Test fun timeoutParSwitch() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p == "gemini") "never" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 400).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertEquals("jawab chatgpt", (out as BrainOutcome.Success).text)
    }

    @Test fun sabFailEkSaafLine() = runBlocking {
        val fake = ScriptTransport { _, _ -> "quota_exceeded" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        val f = out as BrainOutcome.Failure
        assertEquals("quota_exceeded", f.code)
        assertFalse(f.line.contains("provider chuno", ignoreCase = true))
        assertTrue(fake.calls.size >= 2) // khud saare raste try kiye
    }

    @Test fun videoGuestModeParBhiLoginTry() = runBlocking {
        val fake = ScriptTransport { _, _ -> "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.GUEST })
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Success)
        assertEquals(listOf("flow/login"), fake.calls)
    }

    @Test fun videoLoginNaHoToEkSaafLine() = runBlocking {
        val fake = ScriptTransport { _, _ -> "human" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Failure)
        assertTrue((out as BrainOutcome.Failure).line.contains("login", ignoreCase = true))
    }

    @Test fun fileFailParDusraRasta() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p == "aimode") "provider_unavailable" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .fileChat("saar", listOf("a.pdf" to byteArrayOf(1)))
        assertTrue(out is BrainOutcome.Success)
        assertEquals("aimode/guest", fake.calls.first())
        assertTrue(fake.calls.size >= 2)
    }

    @Test fun decideFailParChatBackup() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p == "decide") "provider_unavailable" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO })
            .decide("lead", "ctx")
        assertTrue(out is BrainOutcome.Success)
    }
}
