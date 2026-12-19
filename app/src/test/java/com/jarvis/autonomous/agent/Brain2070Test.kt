package com.jarvis.autonomous.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.7 Brain gadbadi root fix — phone report 2026-12-15 19:17 IST:
 * guest reply 20s fetch fail, phir SDK login lane HUMAN_SIGNIN
 * "password sirf tum daloge" aur HUD popup kabhi nahi aaya.
 */
class Brain2070Test {

    private fun plan(
        work: BrainWork,
        choice: BrainLaneProvider = BrainLaneProvider.AUTO,
        mode: BrainMode = BrainMode.AUTO,
        loggedIn: Boolean = false
    ) = BrainAuto.plan(work, choice, mode, loggedIn, BrainHealth(), 1_000_000L)

    @Test fun autoBinaLoginPlanMeLoginAttemptNahi() {
        // J3: session hai hi nahi to login lane pakka HUMAN_SIGNIN deta hai.
        // 2.3.1 FILE bina login khaali plan (guest upload band).
        assertTrue(plan(BrainWork.FILE, loggedIn = false).isEmpty())
        for (w in listOf(BrainWork.CHAT, BrainWork.RESEARCH, BrainWork.CODE,
            BrainWork.LIVE_INFO, BrainWork.IMAGE,
            BrainWork.LONGTERM, BrainWork.WEBSITE, BrainWork.DETAILS,
            BrainWork.EXECUTOR, BrainWork.DECIDE)) {
            val p = plan(w, loggedIn = false)
            assertTrue("$w guest rasta mile", p.isNotEmpty())
            assertTrue("$w login attempt nahi: $p", p.none { it.mode == "login" })
        }
    }

    @Test fun videoBinaLoginKhaaliPlanLoginKeSaathFlow() {
        // 2.3.0 video Flow fix plan bina login bhi Flow hi hai;
        // asal lane human_required dega to signin khulega.
        assertEquals(listOf("flow", "flow"),
            plan(BrainWork.VIDEO, loggedIn = false).map { it.provider })
        val p = plan(BrainWork.VIDEO, loggedIn = true)
        assertEquals(listOf("flow", "flow"), p.map { it.provider })
        assertTrue(p.all { it.mode == "login" })
    }

    @Test fun explicitStrictLoginChoiceBaniRahe() {
        // User ne khud LOGIN chuna to wahi strict — chup switch nahi (G-8).
        val p = plan(BrainWork.CHAT, mode = BrainMode.LOGIN, loggedIn = false)
        assertTrue(p.isNotEmpty() && p.all { it.mode == "login" })
    }

    @Test fun guestSamayBudgetBada() {
        // J6: thandi guest lane 20s se kahin dheemi (emulator 97s saboot).
        assertTrue(BrainAuto.totalBudgetMs(BrainWork.CHAT) >= 180_000L)
        assertTrue(BrainAuto.attemptTimeoutMs(
            BrainWork.CHAT, BrainAuto.totalBudgetMs(BrainWork.CHAT)) >= 90_000L)
        assertTrue(BrainAuto.totalBudgetMs(BrainWork.RESEARCH) >= 240_000L)
    }

    @Test fun finalLineFullBrowserKaNaam() {
        // 2.3.0: HUD popup remove, pura browser sach line.
        val line = BrainAuto.finalLine(BrainWork.CHAT, "human_required", "")
        assertTrue(line.contains("pura browser", ignoreCase = true))
        assertFalse(line.contains("HUD popup", ignoreCase = true))
    }

    @Test fun popupThrottlePolicy() {
        val now = 10_000_000L
        assertTrue(SigninVerifyPolicy.shouldAutoOpen(
            lastShownMs = 0L, nowMs = now, loggedIn = false, alreadyOpen = false))
        // Band karne ke baad 10min tak tang nahi
        assertFalse(SigninVerifyPolicy.shouldAutoOpen(
            lastShownMs = now - 60_000L, nowMs = now,
            loggedIn = false, alreadyOpen = false))
        assertTrue(SigninVerifyPolicy.shouldAutoOpen(
            lastShownMs = now - 11 * 60_000L, nowMs = now,
            loggedIn = false, alreadyOpen = false))
        // Login hai ya popup chal raha hai to nahi
        assertFalse(SigninVerifyPolicy.shouldAutoOpen(
            lastShownMs = 0L, nowMs = now, loggedIn = true, alreadyOpen = false))
        assertFalse(SigninVerifyPolicy.shouldAutoOpen(
            lastShownMs = 0L, nowMs = now, loggedIn = false, alreadyOpen = true))
    }

    private class ScriptTransport(
        val script: (provider: String, mode: String) -> String
    ) : BrainTransport {
        val calls = mutableListOf<String>()
        private fun handle(provider: String, mode: String, cb: BrainCallback) {
            calls.add("$provider/$mode")
            when (val r = script(provider, mode)) {
                "ok" -> cb.onResult(mapOf("reply" to "jawab $provider"))
                "human" -> cb.onHumanRequired("login karo")
                else -> cb.onError(r, r)
            }
        }
        override fun chat(p: String, m: String, prompt: String, cb: BrainCallback) =
            handle(p, m, cb)
        override fun image(p: String, m: String, prompt: String, cb: BrainCallback) =
            handle(p, m, cb)
        override fun video(prompt: String, cb: BrainCallback) = handle("flow", "login", cb)
        override fun decide(t: String, c: String, cb: BrainCallback) =
            handle("decide", "guest", cb)
        override fun chatWithFiles(p: String, m: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) = handle(p, m, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            handle("aimode", "guest", cb)
    }

    @Test fun guestFailKeBaadLoginTryNahi() = runBlocking {
        // Phone sequence dobara nahi: guest fail -> login HUMAN_SIGNIN band.
        val fake = ScriptTransport { _, _ -> "provider_unavailable" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertTrue("calls=${fake.calls}", fake.calls.none { it.endsWith("/login") })
        assertTrue(fake.calls.size >= 2) // dusra guest rasta khud try hua
    }

    @Test fun videoBinaLoginHumanRequiredAurPopupTrigger() = runBlocking {
        // Asal Flow lane bina login human_required deti hai.
        val fake = ScriptTransport { p, _ -> if (p == "flow") "human" else "ok" }
        var popup = 0
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000, onLoginNeeded = { popup++ })
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals("human_required", (out as BrainOutcome.Failure).code)
        assertEquals(listOf("flow/login"), fake.calls) // Flow fix lane hi chali
        assertEquals(1, popup)
    }

    @Test fun humanRequiredParPopupTriggerEkBaar() = runBlocking {
        val fake = ScriptTransport { _, _ -> "human" }
        var popup = 0
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000, onLoginNeeded = { popup++ })
            .run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals("human_required", (out as BrainOutcome.Failure).code)
        assertEquals(1, popup)
    }
}
