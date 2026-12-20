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
        // 2.3.0: text kaam SDK guest lane pehle, fail par browser lane.
        assertEquals("geminisdk", plan(BrainWork.CHAT).first().provider)
        assertEquals("geminisdk", plan(BrainWork.CODE).first().provider)
        assertEquals("geminisdk", plan(BrainWork.WEBSITE).first().provider)
        assertEquals("geminisdk", plan(BrainWork.LONGTERM).first().provider)
        assertEquals("geminisdk", plan(BrainWork.RESEARCH).first().provider)
        assertEquals("aimode", plan(BrainWork.LIVE_INFO).first().provider)
        assertEquals("guest", plan(BrainWork.LIVE_INFO).first().mode)
        assertEquals("gemini", plan(BrainWork.IMAGE).first().provider)
        // 2.3.0: video Flow fix — bina login bhi Flow lane, human
        // par full-screen signin khulega; login ke saath Flow x2.
        assertEquals(listOf("flow", "flow"),
            plan(BrainWork.VIDEO).map { it.provider })
        assertEquals(listOf("flow", "flow"),
            plan(BrainWork.VIDEO, loggedIn = true).map { it.provider })
        assertTrue(plan(BrainWork.VIDEO, loggedIn = true).all { it.mode == "login" })
        assertTrue(plan(BrainWork.FILE).isEmpty()) // 2.3.1 file login bina nahi
        assertEquals("gemini", plan(BrainWork.FILE, loggedIn = true).first().provider)
        assertEquals("geminisdk", plan(BrainWork.EXECUTOR).first().provider)
        // Har kaam me rasta hai; login ke saath backup bhi
        // (2.0.7: bina login image/file guest-ekmatra sach hai).
        for (w in BrainWork.entries) {
            if (w != BrainWork.VIDEO && w != BrainWork.FILE)
                assertTrue("$w rasta", plan(w).isNotEmpty())
            assertTrue("$w backup login-ke-saath", plan(w, loggedIn = true).size >= 2)
        }
    }

    @Test fun modeAutoLoginHaalatDekhKar() {
        assertEquals("guest", plan(BrainWork.CHAT, loggedIn = false).first().mode)
        // SDK guest pehla rasta login ho tab bhi (live partial tez).
        assertEquals("guest", plan(BrainWork.CHAT, loggedIn = true).first().mode)
        assertEquals("geminisdk", plan(BrainWork.CHAT, loggedIn = true).first().provider)
        // Guide-fix G-8: explicit mode STRICT, dusra mode backup nahi
        val guestFirst = plan(BrainWork.CHAT, mode = BrainMode.GUEST, loggedIn = true)
        assertTrue(guestFirst.all { it.mode == "guest" })
        val loginFirst = plan(BrainWork.CHAT, mode = BrainMode.LOGIN, loggedIn = false)
        assertTrue(loginFirst.all { it.mode == "login" })
    }

    @Test fun explicitProviderStrict() {
        val p = plan(BrainWork.CHAT, choice = BrainLaneProvider.CHATGPT)
        assertTrue(p.all { it.provider == "chatgpt" })
        // 2.3.0: image Gemini fix explicit Flow choice se upar hai.
        val img = plan(BrainWork.IMAGE, choice = BrainLaneProvider.FLOW, mode = BrainMode.GUEST)
        assertTrue(img.isNotEmpty() && img.all { it.provider == "gemini" })
        // File LOGIN strict: guest upload kabhi nahi (G-9 privacy)
        val file = plan(BrainWork.FILE, mode = BrainMode.LOGIN)
        assertTrue(file.isNotEmpty() && file.all { it.mode == "login" })
        assertFalse(file.any { it.provider == "aimode" })
        // 2.3.0: live research AI Mode guest fix — explicit Gemini
        // choice bhi aimode guest hi chalega.
        val live = plan(BrainWork.LIVE_INFO, choice = BrainLaneProvider.GEMINI)
        assertTrue(live.isNotEmpty() &&
            live.all { it.provider == "aimode" && it.mode == "guest" })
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
        assertEquals(BrainAttempt("geminisdk", "guest"), later.first()) // SDK pehla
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
        // script AAKHRI param — trailing lambda wale caller
        // script ko hi bandhein, humanWajah ko nahi (CI jad).
        val humanWajah: String = "login karo",
        val script: (provider: String, mode: String) -> String
    ) : BrainTransport {
        val calls = mutableListOf<String>()
        private fun handle(provider: String, mode: String, cb: BrainCallback) {
            calls.add("$provider/$mode")
            when (val r = script(provider, mode)) {
                "ok" -> cb.onResult(mapOf("reply" to "jawab $provider"))
                "empty" -> cb.onResult(mapOf("reply" to ""))
                "human" -> cb.onHumanRequired(humanWajah)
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
        val fake = ScriptTransport { p, _ -> if (p in setOf("geminisdk", "gemini")) "provider_unavailable" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO }, timeoutOverrideMs = 5000)
            .run(BrainWork.CHAT, "namaste")
        assertTrue(out is BrainOutcome.Success)
        assertEquals("jawab chatgpt", (out as BrainOutcome.Success).text)
        assertEquals(listOf("geminisdk/guest", "gemini/guest", "chatgpt/guest"), fake.calls)
    }

    @Test fun quotaParSwitchAurCooldownYaad() = runBlocking {
        val health = BrainHealth()
        var saved = ""
        val fake = ScriptTransport { p, _ -> if (p in setOf("geminisdk", "gemini")) "quota_exceeded" else "ok" }
        val adapter = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000,
            health = health, onHealthChanged = { saved = it.serialize() })
        assertTrue(adapter.run(BrainWork.CHAT, "hi") is BrainOutcome.Success)
        assertTrue(health.cooldownUntil(BrainAttempt("gemini", "guest")) >
            System.currentTimeMillis())
        assertTrue(saved.contains("gemini"))
        // Agli baar atka provider pehle try hi nahi hoga
        val fake2 = ScriptTransport { _, _ -> "ok" }
        val out2 = BrainAdapter(fake2, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000, health = health).run(BrainWork.CHAT, "hi")
        assertTrue(out2 is BrainOutcome.Success)
        assertFalse(fake2.calls.first() == "gemini/guest")
    }

    @Test fun humanParRukoDusraLoginTryNahi() = runBlocking {
        // Guide R1/R6 G-11: human par wahi ruko, captcha dobara mat bulao
        val fake = ScriptTransport { _, _ -> "human" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 1000).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(1, fake.calls.size)
        assertTrue((out as BrainOutcome.Failure).line.contains("login", true))
    }

    @Test fun videoAsalLoginWajahParSigninEkBaar() = runBlocking {
        // Checker Bug-1: asal videoLoginLine generic captcha
        // shabd rakhti hai — signin khulna chahiye, ek call.
        var signin = 0
        val fake = ScriptTransport(script = { _, _ -> "human" },
            humanWajah = RootFix235.videoLoginLine())
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            onLoginNeeded = { signin++ })
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(1, fake.calls.size)
        assertEquals(1, signin)
    }

    @Test fun parallelVideoOpenSigninBaadDusraLoginNahi() = runBlocking {
        // Checker round-6: OPEN_SIGNIN_ONCE par shared flag
        // set nahi hota tha — queue wala dusra tukda dusra
        // flow/login dispatch kar deta tha. Ab ek hi call.
        var signin = 0
        val fake = ScriptTransport(script = { _, _ -> "human" },
            humanWajah = RootFix235.videoLoginLine())
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            onLoginNeeded = { signin++ })
            .runParallel(BrainWork.VIDEO,
                listOf("tukdaA video", "tukdaB video"))
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(listOf("flow/login"), fake.calls)
        assertEquals(1, signin)
    }

    @Test fun parallelVideoCaptchaBaadDusraLoginNahi() = runBlocking {
        // Checker round-6: CAPTCHA_VISIBLE par bhi flag set —
        // dusra tukda captcha dobara nahi bulayega (G-11),
        // signin screen bhi nahi khulegi.
        var signin = 0
        val fake = ScriptTransport(script = { _, _ -> "human" },
            humanWajah = "captcha hai, khud solve karo")
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            onLoginNeeded = { signin++ })
            .runParallel(BrainWork.VIDEO,
                listOf("tukdaA video", "tukdaB video"))
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(listOf("flow/login"), fake.calls)
        assertEquals(0, signin)
    }

    @Test fun loginHumanGuestFailDusraLoginNahi() = runBlocking {
        // Checker Bug-2: gemini/login human -> gemini/guest
        // quota -> chatgpt/login kabhi nahi, guest hi chalega.
        var signin = 0
        val fake = ScriptTransport { p, m ->
            when {
                p == "geminisdk" -> "quota_exceeded"
                p == "gemini" && m == "login" -> "human"
                p == "gemini" && m == "guest" -> "quota_exceeded"
                p == "chatgpt" && m == "login" -> "human"
                else -> "ok"
            }
        }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            loggedIn = { true }, onLoginNeeded = { signin++ })
            .run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertFalse(fake.calls.contains("chatgpt/login"))
        assertEquals(0, signin)
    }

    @Test fun loginHumanGuestEmptyDusraLoginNahi() = runBlocking {
        // Checker re-gate residual bypass: guest alternative
        // khaali (empty) jawab de to purana filter chalta hi
        // nahi tha aur chatgpt/login chal padta tha.
        var signin = 0
        val fake = ScriptTransport { p, m ->
            when {
                p == "geminisdk" -> "quota_exceeded"
                p == "gemini" && m == "login" -> "human"
                p == "gemini" && m == "guest" -> "empty"
                p == "chatgpt" && m == "login" -> "human"
                else -> "ok"
            }
        }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            loggedIn = { true }, onLoginNeeded = { signin++ })
            .run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertFalse(fake.calls.contains("chatgpt/login"))
        assertEquals(0, signin)
    }

    @Test fun loginHumanGuestEmptySabKhatmSigninEkBaar() = runBlocking {
        // Guest alternative empty + baki guest bhi empty:
        // dusra login kabhi nahi, signin sirf ek baar.
        var signin = 0
        val fake = ScriptTransport { p, m ->
            when {
                p == "geminisdk" -> "quota_exceeded"
                p == "gemini" && m == "login" -> "human"
                m == "guest" -> "empty"
                else -> "human"
            }
        }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            loggedIn = { true }, onLoginNeeded = { signin++ })
            .run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals("human_required", (out as BrainOutcome.Failure).code)
        assertFalse(fake.calls.contains("chatgpt/login"))
        assertEquals(1, signin)
    }

    @Test fun loginHumanGuestBadRequestRetryDusraLoginNahi() = runBlocking {
        // Checker re-gate FAIL: guest alternative bad_request
        // par run() fresh autoLoop chalata tha, flag reset,
        // chatgpt/login pehla attempt ban jata tha (prompt
        // >120 chars). Ab flag run-scope hai.
        var signin = 0
        var geminiGuestCalls = 0
        val fake = ScriptTransport { p, m ->
            when {
                p == "geminisdk" -> "quota_exceeded"
                p == "gemini" && m == "login" -> "human"
                // Pehli baar bad_request (retry trigger), retry
                // me wahi guest ok — success + no-login dono saboot.
                p == "gemini" && m == "guest" ->
                    if (++geminiGuestCalls == 1) "bad_request" else "ok"
                p == "chatgpt" && m == "login" -> "human"
                else -> "ok"
            }
        }
        val lamba = "bhai ye lamba sawal hai ".repeat(10)
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 5000,
            loggedIn = { true }, onLoginNeeded = { signin++ })
            .run(BrainWork.CHAT, lamba)
        assertTrue(out is BrainOutcome.Success)
        assertFalse(fake.calls.contains("chatgpt/login"))
        assertEquals(0, signin)
    }

    @Test fun parallelRaceFlagBaadLoginStartNahi() = runBlocking {
        // Checker round-3 race: tukda-B login chun kar
        // retry-wait me soya, tukda-A human se flag set,
        // B jaag kar login start na kare.
        val calls = java.util.Collections.synchronizedList(
            mutableListOf<String>())
        val releaseB = kotlinx.coroutines.CompletableDeferred<Unit>()
        val bSleeperEntered =
            kotlinx.coroutines.CompletableDeferred<Unit>()
        val sleeperCalls = java.util.concurrent.atomic.AtomicInteger(0)
        val fake = object : BrainTransport {
            override fun chat(provider: String, mode: String,
                prompt: String, cb: BrainCallback) {
                val tukda = if (prompt.contains("tukdaA")) "A" else "B"
                calls.add("$tukda:$provider/$mode")
                when {
                    provider == "geminisdk" && tukda == "A" ->
                        Thread {
                            // Timing nahi, latch: A tabhi aage
                            // jab B sleeper me ghus chuka ho.
                            kotlinx.coroutines.runBlocking {
                                bSleeperEntered.await() }
                            cb.onError("quota_exceeded", "seema")
                        }.start()
                    provider == "geminisdk" ->
                        cb.onError("quota_exceeded", "seema")
                    provider == "gemini" && mode == "login" &&
                        tukda == "A" -> cb.onHumanRequired("login karo")
                    provider == "gemini" && mode == "guest" &&
                        tukda == "A" -> {
                        releaseB.complete(Unit)
                        cb.onResult(mapOf("reply" to "jawab A"))
                    }
                    mode == "login" -> cb.onHumanRequired("login karo")
                    else -> cb.onResult(mapOf("reply" to "jawab $tukda"))
                }
            }
            override fun image(provider: String, mode: String,
                prompt: String, cb: BrainCallback) =
                chat(provider, mode, prompt, cb)
            override fun video(prompt: String, cb: BrainCallback) =
                chat("flow", "login", prompt, cb)
            override fun decide(trigger: String, context: String,
                cb: BrainCallback) = chat("auto", "guest", trigger, cb)
            override fun chatWithFiles(provider: String, mode: String,
                prompt: String, files: List<Pair<String, ByteArray>>,
                cb: BrainCallback) = chat(provider, mode, prompt, cb)
            override fun chatWithFilesGuest(prompt: String,
                files: List<Pair<String, ByteArray>>,
                cb: BrainCallback) =
                chat("aimode", "guest", prompt, cb)
        }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, loggedIn = { true },
            sleeper = {
                if (sleeperCalls.incrementAndGet() == 1) {
                    bSleeperEntered.complete(Unit)
                    releaseB.await()
                }
            }).runParallel(
                BrainWork.CHAT, listOf("tukdaA sawal", "tukdaB sawal"))
        assertTrue(out is BrainOutcome.Success)
        assertFalse(calls.contains("B:gemini/login"))
        assertFalse(calls.contains("B:chatgpt/login"))
    }

    @Test fun parallelAtomicGuardCheckpointRace() =
        runBlocking(kotlinx.coroutines.Dispatchers.Default) {
        // Checker round-5: B pre-check pass karke checkpoint
        // (disk-write window) me ruka, A flag set kare, phir
        // B dispatch — atomic guard login start roke. Bina
        // lock wale code par B login dispatch karke fail hoga.
        val calls = java.util.Collections.synchronizedList(
            mutableListOf<String>())
        val bCheckpointEntered =
            kotlinx.coroutines.CompletableDeferred<Unit>()
        val releaseB = kotlinx.coroutines.CompletableDeferred<Unit>()
        val bBlocked = java.util.concurrent.atomic.AtomicBoolean(false)
        val fake = object : BrainTransport {
            override fun chat(provider: String, mode: String,
                prompt: String, cb: BrainCallback) {
                val tukda = if (prompt.contains("tukdaA")) "A" else "B"
                calls.add("$tukda:$provider/$mode")
                when {
                    provider == "geminisdk" && tukda == "A" ->
                        Thread {
                            kotlinx.coroutines.runBlocking {
                                bCheckpointEntered.await() }
                            cb.onError("quota_exceeded", "seema")
                        }.start()
                    provider == "geminisdk" ->
                        cb.onError("quota_exceeded", "seema")
                    provider == "gemini" && mode == "login" &&
                        tukda == "A" -> cb.onHumanRequired("login karo")
                    provider == "gemini" && mode == "guest" &&
                        tukda == "A" -> {
                        releaseB.complete(Unit)
                        cb.onResult(mapOf("reply" to "jawab A"))
                    }
                    mode == "login" -> cb.onHumanRequired("login karo")
                    else -> cb.onResult(mapOf("reply" to "jawab $tukda"))
                }
            }
            override fun image(provider: String, mode: String,
                prompt: String, cb: BrainCallback) =
                chat(provider, mode, prompt, cb)
            override fun video(prompt: String, cb: BrainCallback) =
                chat("flow", "login", prompt, cb)
            override fun decide(trigger: String, context: String,
                cb: BrainCallback) = chat("auto", "guest", trigger, cb)
            override fun chatWithFiles(provider: String, mode: String,
                prompt: String, files: List<Pair<String, ByteArray>>,
                cb: BrainCallback) = chat(provider, mode, prompt, cb)
            override fun chatWithFilesGuest(prompt: String,
                files: List<Pair<String, ByteArray>>,
                cb: BrainCallback) =
                chat("aimode", "guest", prompt, cb)
        }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, loggedIn = { true }, sleeper = {},
            onCheckpoint = { cp ->
                if (cp != null && cp.goal.contains("tukdaB") &&
                    cp.attempt == 2 &&
                    bBlocked.compareAndSet(false, true)) {
                    bCheckpointEntered.complete(Unit)
                    kotlinx.coroutines.runBlocking {
                        kotlinx.coroutines.withTimeout(10_000) {
                            releaseB.await() } }
                }
            }).runParallel(
                BrainWork.CHAT, listOf("tukdaA sawal", "tukdaB sawal"))
        assertTrue(out is BrainOutcome.Success)
        assertFalse(calls.contains("B:gemini/login"))
        assertFalse(calls.contains("B:chatgpt/login"))
    }

    @Test fun badRequestParSaareProviderNahiGhume() = runBlocking {
        val fake = ScriptTransport { _, _ -> "bad_request" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 1000).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(1, fake.calls.size)
    }

    @Test fun killSwitchParTurantRuko() = runBlocking {
        val fake = ScriptTransport { _, _ -> "kill_switch" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 1000).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(1, fake.calls.size)
    }

    @Test fun khaaliJawabParSwitch() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p in setOf("geminisdk", "gemini")) "empty" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO }, timeoutOverrideMs = 5000)
            .run(BrainWork.RESEARCH, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertEquals("jawab chatgpt", (out as BrainOutcome.Success).text)
    }

    @Test fun timeoutParSwitch() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p in setOf("geminisdk", "gemini")) "never" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 400).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Success)
        assertEquals("jawab chatgpt", (out as BrainOutcome.Success).text)
    }

    @Test fun sabFailEkSaafLine() = runBlocking {
        val fake = ScriptTransport { _, _ -> "quota_exceeded" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000).run(BrainWork.CHAT, "hi")
        assertTrue(out is BrainOutcome.Failure)
        val f = out as BrainOutcome.Failure
        assertEquals("quota_exceeded", f.code)
        assertFalse(f.line.contains("provider chuno", ignoreCase = true))
        assertTrue(fake.calls.size >= 2) // khud saare raste try kiye
    }

    @Test fun videoGuestExplicitStrictUnavailable() = runBlocking {
        // 2.3.1: video fix routing mode se upar — Flow chalega.
        val fake = ScriptTransport { _, _ -> "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.GUEST })
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Success)
        assertTrue(fake.calls.isNotEmpty())
    }

    @Test fun videoLoginNaHoToEkSaafLine() = runBlocking {
        val fake = ScriptTransport { _, _ -> "human" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO }, timeoutOverrideMs = 5000)
            .run(BrainWork.VIDEO, "baarish")
        assertTrue(out is BrainOutcome.Failure)
        assertTrue((out as BrainOutcome.Failure).line.contains("login", ignoreCase = true))
    }

    @Test fun fileFailParDusraRasta() = runBlocking {
        val fake = ScriptTransport { p, _ -> if (p == "gemini") "provider_unavailable" else "ok" }
        // 2.0.7: login backup raste tabhi jab session ho; bina
        // login file guest-ekmatra hai (login lane HUMAN_SIGNIN).
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = 5000, loggedIn = { true })
            .fileChat("saar", listOf("a.pdf" to byteArrayOf(1)))
        assertTrue(out is BrainOutcome.Success)
        assertEquals("gemini/login", fake.calls.first())
        assertTrue(fake.calls.size >= 2)
    }

    @Test fun decideFailParChatBackupNahi() = runBlocking {
        // Guide S7: decide fail = saaf fail, chat-JSON dusra quota nahi
        val fake = ScriptTransport { p, _ -> if (p == "decide") "provider_unavailable" else "ok" }
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO }, { BrainMode.AUTO }, timeoutOverrideMs = 5000)
            .decide("lead", "ctx")
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(listOf("decide/guest"), fake.calls)
    }
}
