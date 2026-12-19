package com.jarvis.autonomous.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.8 Brain Test section — user order 2026-12-16 06:46 + jod
 * 06:48 IST: alag section, result upar, input+upload+send, niche
 * live preview, per-second status, fail par 1 minute try phir
 * failed report save, signin+teeno status wahi section me, auto
 * provider login/guest haalat-anusar, chosen provider live dikhe.
 * Password/OTP save kabhi nahi.
 */
class Brain2080Test {

    // ---------- 1-minute try window ----------
    @Test fun tryWindowEkMinute() {
        assertEquals(60_000L, BrainTestPolicy.TRY_WINDOW_MS)
        assertEquals(60_000L, BrainTestPolicy.remainingMs(1_000L, 1_000L))
        assertEquals(30_000L, BrainTestPolicy.remainingMs(1_000L, 31_000L))
        assertEquals(0L, BrainTestPolicy.remainingMs(1_000L, 61_000L))
        assertEquals(0L, BrainTestPolicy.remainingMs(1_000L, 999_000L))
        assertFalse(BrainTestPolicy.windowKhatm(1_000L, 60_999L))
        assertTrue(BrainTestPolicy.windowKhatm(1_000L, 61_000L))
    }

    @Test fun windowLineSamayDikhe() {
        val line = BrainTestPolicy.windowLine(1_000L, 16_000L)
        assertTrue(line.contains("15s"))
        assertTrue(line.contains("45s"))
    }

    // ---------- Report save: redact + round-trip + cap ----------
    @Test fun reportEntrySecretKabhiSaveNahi() {
        val e = BrainTestPolicy.entry(
            nowMs = 1_700_000_000_000L, kind = "chat",
            prompt = "mera password hai hunter2secret aur otp 123456 " +
                "email test@example.com phone 9876543210 jawab do",
            provider = "gemini", mode = "guest", attempts = 2,
            elapsedMs = 61_000L, success = false, code = "timeout",
            line = "Jawab nahi aaya password=hunter2secret"
        )
        val raw = BrainTestPolicy.serialize(listOf(e))
        assertFalse(raw.contains("hunter2secret"))
        assertFalse(raw.contains("123456"))
        assertFalse(raw.contains("test@example.com"))
        assertFalse(raw.contains("9876543210"))
        val back = BrainTestPolicy.parse(raw)
        assertEquals(1, back.size)
        assertEquals("chat", back[0].kind)
        assertEquals("gemini", back[0].provider)
        assertEquals("guest", back[0].mode)
        assertEquals(2, back[0].attempts)
        assertEquals(61_000L, back[0].elapsedMs)
        assertFalse(back[0].success)
        assertEquals("timeout", back[0].code)
    }

    @Test fun reportCapTeesAurNayaPehle() {
        var list = emptyList<BrainTestPolicy.Entry>()
        for (i in 1..35) {
            list = BrainTestPolicy.addEntry(list, BrainTestPolicy.entry(
                nowMs = i * 1000L, kind = "chat", prompt = "sawal $i",
                provider = "gemini", mode = "guest", attempts = 1,
                elapsedMs = 100L, success = true, code = "",
                line = "jawab $i"))
        }
        assertEquals(30, list.size)
        assertEquals(35_000L, list.first().nowMs)
        assertEquals(6_000L, list.last().nowMs)
        // Kachra raw par crash nahi, khaali list
        assertTrue(BrainTestPolicy.parse("kachra|@@@").isEmpty())
        assertTrue(BrainTestPolicy.parse("").isEmpty())
    }

    @Test fun reportLineFailedSaaf() {
        val e = BrainTestPolicy.entry(
            nowMs = 1_700_000_000_000L, kind = "file", prompt = "pdf padho",
            provider = "aimode", mode = "guest", attempts = 3,
            elapsedMs = 60_000L, success = false, code = "timeout",
            line = "der ho gayi")
        val line = BrainTestPolicy.reportLine(e)
        assertTrue(line.contains("FAILED"))
        assertTrue(line.contains("60"))
        assertTrue(line.contains("aimode"))
    }

    // ---------- Live preview formatter (state map se sach) ----------
    @Test fun previewStateMapSeTabsAurLogin() {
        val state = mapOf<String, Any?>(
            "embedded" to true, "version" to "2.2.0-apna",
            "logged_in" to false, "keep_alive" to true,
            "tabs" to mapOf(
                "gemini|guest" to "khali",
                "Google Sign-in|login" to "khali"
            )
        )
        val lines = BrainTestPolicy.previewLines(state, loggedIn = false)
        val all = lines.joinToString("\n")
        assertTrue(all.contains("2.2.0-apna"))
        assertTrue(all.contains("guest", ignoreCase = true))
        assertTrue(all.contains("gemini|guest"))
        // Asal browser WebView hai, screenshot-mock nahi (07:07 order)
        val seema = BrainTestPolicy.previewSeemaLine()
        assertTrue(seema.contains("asal", ignoreCase = true))
        assertTrue(seema.contains("apni lane", ignoreCase = true))
    }

    @Test fun activeLaneChosenProviderSeFront() {
        val keys = listOf("gemini|guest", "Gemini|login",
            "Google Sign-in|login", "ChatGPT|guest")
        assertEquals("Gemini|login",
            BrainTestPolicy.activeLaneKey("gemini", "login", keys))
        assertEquals("ChatGPT|guest",
            BrainTestPolicy.activeLaneKey("chatgpt", "guest", keys))
        // Mode match na ho to wahi provider ki lane
        assertEquals("ChatGPT|guest",
            BrainTestPolicy.activeLaneKey("chatgpt", "login", keys))
        // Kuch match na ho to aakhri lane, khaali par null
        assertEquals("ChatGPT|guest",
            BrainTestPolicy.activeLaneKey("flow", "login", keys))
        assertEquals(null,
            BrainTestPolicy.activeLaneKey("gemini", "guest", emptyList()))
        // 2.1.1: chosen na ho to login lane pehle (guest purani
        // page front = "signin nahi hua" bhram tha)
        assertEquals("Gemini|login",
            BrainTestPolicy.activeLaneKey("", "", keys))
    }

    @Test fun previewKhaaliStateParSachLine() {
        val lines = BrainTestPolicy.previewLines(emptyMap(), loggedIn = true)
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.joinToString("\n").contains("login", ignoreCase = true))
    }

    // ---------- Teeno signin status ----------
    @Test fun teenoStatusBinaLoginGuest() {
        val st = BrainTestPolicy.teenoStatus(
            loggedIn = false, state = emptyMap(), verified = emptyList())
        assertEquals(listOf("Gemini", "Flow", "ChatGPT"), st.map { it.name })
        assertTrue(st.all { !it.signedIn })
    }

    @Test fun teenoStatusVerifyListSePakka() {
        val st = BrainTestPolicy.teenoStatus(
            loggedIn = true, state = emptyMap(),
            verified = listOf("Gemini", "Flow"))
        assertTrue(st.first { it.name == "Gemini" }.signedIn)
        assertTrue(st.first { it.name == "Flow" }.signedIn)
        // Verify nahi hua to pakka daava nahi — line me baki/verify
        val cg = st.first { it.name == "ChatGPT" }
        assertTrue(cg.line.contains("verify", ignoreCase = true) ||
            cg.line.contains("baki", ignoreCase = true))
    }

    @Test fun teenoStatusTabsSeSessionDikhe() {
        val state = mapOf<String, Any?>(
            "tabs" to mapOf("gemini|login" to "taiyaar",
                "flow|login" to "khali", "chatgpt|login" to "taiyaar"))
        val st = BrainTestPolicy.teenoStatus(
            loggedIn = true, state = state, verified = emptyList())
        assertTrue(st.first { it.name == "Gemini" }.signedIn)
        assertFalse(st.first { it.name == "Flow" }.signedIn)
        assertTrue(st.first { it.name == "ChatGPT" }.signedIn)
    }

    // ---------- Auto provider: haalat-anusar feasible ----------
    @Test fun autoPlanBinaLoginGuestOnly() {
        val p = BrainTestPolicy.autoPlan(BrainWork.CHAT, loggedIn = false)
        assertTrue(p.isNotEmpty())
        assertTrue(p.all { it.mode == "guest" })
        assertEquals("geminisdk", p.first().provider) // SDK guest pehle
    }

    @Test fun autoPlanLoginParLoginPehle() {
        val p = BrainTestPolicy.autoPlan(BrainWork.CHAT, loggedIn = true)
        assertEquals("geminisdk", p.first().provider)
        assertEquals("guest", p.first().mode)
    }

    @Test fun autoPlanFileAiModeGuestPehle() {
        // 2.3.1 naam purana, sach naya: file login lane hi.
        assertTrue(BrainTestPolicy.autoPlan(
            BrainWork.FILE, loggedIn = false).isEmpty())
        val p = BrainTestPolicy.autoPlan(BrainWork.FILE, loggedIn = true)
        assertEquals(BrainAttempt("gemini", "login"), p.first())
        assertTrue(p.all { it.mode == "login" })
    }

    @Test fun autoPlanVideoBinaLoginKhaali() {
        // Video Flow fix plan hai, asal lane human_required degi.
        assertEquals("flow",
            BrainTestPolicy.autoPlan(BrainWork.VIDEO, false).first().provider)
        val p = BrainTestPolicy.autoPlan(BrainWork.VIDEO, true)
        assertEquals("flow", p.first().provider)
        assertEquals("login", p.first().mode)
    }

    @Test fun autoPlanImageLoginHaalatAnusar() {
        // Bina login image: jo chal sakta hai wahi (guest gemini),
        // login lane zabardasti nahi.
        val guest = BrainTestPolicy.autoPlan(BrainWork.IMAGE, false)
        assertTrue(guest.isNotEmpty() && guest.all { it.mode == "guest" })
        val login = BrainTestPolicy.autoPlan(BrainWork.IMAGE, true)
        assertEquals("login", login.first().mode)
    }

    // ---------- Classify: upload/image/video/chat ----------
    @Test fun classifyKaam() {
        assertEquals(BrainWork.FILE,
            BrainTestPolicy.classify("ye padho", hasFiles = true))
        assertEquals(BrainWork.IMAGE,
            BrainTestPolicy.classify("image generate karo billi ki", false))
        assertEquals(BrainWork.VIDEO,
            BrainTestPolicy.classify("video banao baarish ka", false))
        assertEquals(BrainWork.CHAT,
            BrainTestPolicy.classify("namaste, kaise ho", false))
        assertEquals(BrainWork.FILE,
            BrainTestPolicy.classify("", hasFiles = true))
    }

    @Test fun defaultSawalFileBinaText() {
        assertTrue(BrainTestPolicy.effectivePrompt("", hasFiles = true)
            .isNotBlank())
        assertEquals("sawal", BrainTestPolicy.effectivePrompt("sawal", true))
        assertEquals("", BrainTestPolicy.effectivePrompt("  ", false))
    }

    // ---------- Adapter: chosen provider live + 60s window fallback ----------
    private class ScriptTransport(
        val failProviders: Set<String>
    ) : BrainTransport {
        val calls = mutableListOf<String>()
        override fun chat(provider: String, mode: String, prompt: String,
            cb: BrainCallback) {
            calls.add("$provider|$mode")
            if (provider in failProviders) cb.onError("timeout", "der")
            else cb.onResult(mapOf("state" to "done", "reply" to "jawab ok"))
        }
        override fun image(provider: String, mode: String, prompt: String,
            cb: BrainCallback) = chat(provider, mode, prompt, cb)
        override fun video(prompt: String, cb: BrainCallback) =
            cb.onError("human_required", "login chahiye")
        override fun decide(trigger: String, context: String,
            cb: BrainCallback) = chat("gemini", "guest", context, cb)
        override fun chatWithFiles(provider: String, mode: String,
            prompt: String, files: List<Pair<String, ByteArray>>,
            cb: BrainCallback) = chat(provider, mode, prompt, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat("aimode", "guest", prompt, cb)
    }

    @Test fun chosenProviderLiveAurFailParAglaRasta() = runBlocking {
        val transport = ScriptTransport(
            failProviders = setOf("geminisdk", "gemini"))
        val chosen = mutableListOf<String>()
        val start = System.currentTimeMillis()
        val adapter = BrainAdapter(
            transport, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = BrainTestPolicy.TRY_WINDOW_MS,
            loggedIn = { false },
            onAttempt = { a -> chosen.add("${a.provider}|${a.mode}") }
        )
        val out = adapter.run(BrainWork.CHAT, "namaste")
        val elapsed = System.currentTimeMillis() - start
        assertTrue(out is BrainOutcome.Success)
        // Pehla gemini guest fail, agla feasible chatgpt guest — dono
        // chosen live callback me, 60s window ke andar.
        assertEquals(
            listOf("geminisdk|guest", "gemini|guest", "chatgpt|guest"), chosen)
        assertEquals(chosen, transport.calls)
        assertTrue("elapsed ${elapsed}ms window andar", elapsed < 60_000L)
        val success = out as BrainOutcome.Success
        assertEquals("chatgpt", success.provider)
        assertEquals("guest", success.mode)
        assertEquals(3, success.attempts)
    }

    @Test fun sabFailToFailedAttemptsGine() = runBlocking {
        val transport = ScriptTransport(
            failProviders = setOf("geminisdk", "gemini", "chatgpt", "aimode"))
        val chosen = mutableListOf<String>()
        val adapter = BrainAdapter(
            transport, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = BrainTestPolicy.TRY_WINDOW_MS,
            loggedIn = { false },
            onAttempt = { a -> chosen.add("${a.provider}|${a.mode}") }
        )
        val out = adapter.run(BrainWork.CHAT, "namaste")
        assertTrue(out is BrainOutcome.Failure)
        assertTrue(chosen.isNotEmpty())
        assertTrue(chosen.all { it.endsWith("|guest") })
    }

    @Test fun fileAutoAiModeGuestChosen() = runBlocking {
        val transport = ScriptTransport(failProviders = emptySet())
        val chosen = mutableListOf<String>()
        val adapter = BrainAdapter(
            transport, { BrainLaneProvider.AUTO }, { BrainMode.AUTO },
            timeoutOverrideMs = BrainTestPolicy.TRY_WINDOW_MS,
            loggedIn = { false },
            onAttempt = { a -> chosen.add("${a.provider}|${a.mode}") }
        )
        val out = adapter.fileChat("ye padho",
            listOf("a.pdf" to byteArrayOf(1, 2, 3)))
        // 2.3.1 bina login file guest nahi jayegi — sach fail.
        assertTrue(out is BrainOutcome.Failure)
        assertTrue(chosen.isEmpty())
    }
}
