package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.PageState1980
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * 2.0.9 — startup crash + signin teeno + reply catch + kaam queue.
 * Report 2026-12-16 10:48 IST "khulte hi band ho jata hai",
 * jod 10:52 IST teeno.
 */
class Brain2090Test {

    // ---------- Startup crash: Brain Test tab restore kabhi nahi ----------
    @Test fun brainTestTabStartupParRestoreNahi() {
        val valid = (0..30).toSet()
        val snap = PageState1980.Snapshot(
            tab = 30, updatedAtMs = 1_000_000L)
        assertEquals(0, PageState1980.restoreTab(
            snap, valid, 1_000_000L + 60_000L))
        // Aam section restore waisa hi chale.
        val snap2 = PageState1980.Snapshot(
            tab = 2, updatedAtMs = 1_000_000L)
        assertEquals(2, PageState1980.restoreTab(
            snap2, valid, 1_000_000L + 60_000L))
    }

    // ---------- J1 signin sequence policy ----------
    @Test fun googlePakkaSigninPehchan() {
        // Guest Gemini par textarea hota hai — wo signin nahi.
        assertFalse(SigninVerifyPolicy.pakka("Gemini",
            "gemini.google.com",
            mapOf("signedIn" to true, "accountBtn" to false,
                "signInButton" to true)))
        assertTrue(SigninVerifyPolicy.pakka("Gemini",
            "gemini.google.com",
            mapOf("signedIn" to true, "accountBtn" to true,
                "signInButton" to false)))
        assertFalse(SigninVerifyPolicy.pakka("Gemini",
            "accounts.google.com",
            mapOf("password" to true, "accountBtn" to false)))
    }

    @Test fun teenoKramAurMarkLoggedIn() {
        assertEquals(listOf("Gemini", "Flow", "ChatGPT"),
            SigninVerifyPolicy.TEENO)
        // 2.3.5: logged_in = Gemini pakka (Audit A Jad 5);
        // teeno daava teenoPakka par hi.
        assertTrue(SigninVerifyPolicy.shouldMarkLoggedIn(listOf("Gemini")))
        assertFalse(SigninVerifyPolicy.teenoPakka(listOf("Gemini")))
        assertTrue(SigninVerifyPolicy.shouldMarkLoggedIn(
            listOf("Gemini", "Flow", "ChatGPT")))
        assertFalse(SigninVerifyPolicy.shouldMarkLoggedIn(emptyList()))
    }

    // ---------- J2 reply catch policy ----------
    @Test fun partialCatchPolicy() {
        assertFalse(BrainCatchPolicy.catchable(""))
        assertFalse(BrainCatchPolicy.catchable("Soch raha hoon…"))
        assertFalse(BrainCatchPolicy.catchable("chhota"))
        assertTrue(BrainCatchPolicy.catchable(
            "Paani ka sutra H2O hai, do hydrogen aur ek oxygen."))
    }

    private fun mockTransport(
        onChat: (BrainCallback) -> Unit
    ): BrainTransport = object : BrainTransport {
        override fun chat(p: String, m: String, prompt: String, cb: BrainCallback) =
            onChat(cb)
        override fun image(p: String, m: String, prompt: String, cb: BrainCallback) =
            cb.onError("failed", "no")
        override fun video(prompt: String, cb: BrainCallback) =
            cb.onError("failed", "no")
        override fun decide(t: String, c: String, cb: BrainCallback) =
            cb.onError("failed", "no")
        override fun chatWithFiles(p: String, m: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            cb.onError("failed", "no")
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            cb.onError("failed", "no")
    }

    @Test fun partialReplyTimeoutParCatch() = runBlocking {
        // Reply browser par dikha (partial aaya), final callback
        // timeout tak nahi — partial hi result bane, fail nahi.
        val transport = mockTransport { cb ->
            cb.onPartial("Paani ka sutra H2O hai, do hydrogen " +
                "aur ek oxygen atom se banta hai.")
            // final kabhi nahi
        }
        val adapter = BrainAdapter(transport,
            { BrainLaneProvider.GEMINI }, { BrainMode.GUEST },
            timeoutOverrideMs = 600L, sleeper = { })
        val out = adapter.run(BrainWork.CHAT, "paani ka sutra?")
        assertTrue(out is BrainOutcome.Success)
        assertTrue((out as BrainOutcome.Success).text.contains("H2O"))
    }

    @Test fun partialReplyErrorParCatch() = runBlocking {
        val transport = mockTransport { cb ->
            cb.onPartial("Delhi Bharat ki rajdhani hai aur " +
                "Yamuna kinare basi hai.")
            cb.onError("timeout", "fetch atka")
        }
        val adapter = BrainAdapter(transport,
            { BrainLaneProvider.GEMINI }, { BrainMode.GUEST },
            timeoutOverrideMs = 5_000L, sleeper = { })
        val out = adapter.run(BrainWork.CHAT, "rajdhani?")
        assertTrue(out is BrainOutcome.Success)
        assertTrue((out as BrainOutcome.Success).text.contains("Delhi"))
    }

    // ---------- J3 kaam queue kram se, ek samay ek ----------
    @Test fun queueKramSeEkSamayEk() = runBlocking {
        val concurrent = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val order = mutableListOf<String>()
        val transport = mockTransport { cb ->
            val now = concurrent.incrementAndGet()
            maxConcurrent.updateAndGet { maxOf(it, now) }
            Thread.sleep(120)
            concurrent.decrementAndGet()
            cb.onResult(mapOf("reply" to "jawab pakka lamba wala hai bhai"))
        }
        fun adapter() = BrainAdapter(transport,
            { BrainLaneProvider.GEMINI }, { BrainMode.GUEST },
            timeoutOverrideMs = 10_000L, sleeper = { })
        val jobs = (1..3).map { i ->
            async {
                val out = adapter().run(BrainWork.CHAT, "sawal number $i alag")
                synchronized(order) { order.add("$i:${out is BrainOutcome.Success}") }
                out
            }
        }
        jobs.forEach { it.await() }
        assertEquals(1, maxConcurrent.get())
        assertEquals(listOf("1:true", "2:true", "3:true"), order)
    }

    @Test fun queuePositionDikhe() = runBlocking {
        val positions = mutableListOf<Int>()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val first = async {
            BrainWorkQueue.enqueue("pehla", null) { gate.await(); "a" }
        }
        delay(50)
        val second = async {
            BrainWorkQueue.enqueue("dusra", { p ->
                synchronized(positions) { positions.add(p) }
            }) { "b" }
        }
        delay(50)
        gate.complete(Unit)
        assertEquals("a", first.await())
        assertEquals("b", second.await())
        // 2.1.1: aage khade kaam ginati (0 = agla)
        assertTrue(positions.contains(0))
    }
}
