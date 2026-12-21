package com.jarvis.autonomous.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.0.7 bada order 2026-12-15 19:33 IST: simple-best routing
 * (chat Gemini/ChatGPT, image Gemini/ChatGPT login, video Flow,
 * file analysis AI Mode), text auto-catch image/video, gallery
 * save/show, har 1 second status, AI Mode guest helper live-ask.
 */
class Brain2070BadaTest {

    private fun plan(work: BrainWork, loggedIn: Boolean) =
        BrainAuto.plan(work, BrainLaneProvider.AUTO, BrainMode.AUTO,
            loggedIn, BrainHealth(), 1_000_000L)

    @Test fun simpleBestRouting() {
        // 2.3.0 image Gemini fix hi, dusra provider nahi.
        val img = plan(BrainWork.IMAGE, loggedIn = true)
        assertEquals(listOf("gemini"),
            img.map { it.provider }.distinct())
        assertTrue(img.first().mode == "login")
        // Bina login: guest jo chal sake wahi (gemini guest), login nahi.
        val imgGuest = plan(BrainWork.IMAGE, loggedIn = false)
        assertTrue(imgGuest.isNotEmpty() && imgGuest.none { it.mode == "login" })
        // Video: Flow hi.
        assertTrue(plan(BrainWork.VIDEO, true).all { it.provider == "flow" })
        // 2.3.1 File: login lane hi (guest upload hota nahi tha).
        assertTrue(plan(BrainWork.FILE, loggedIn = false).isEmpty())
        val file = plan(BrainWork.FILE, loggedIn = true)
        assertEquals("gemini", file.first().provider)
        assertEquals("login", file.first().mode)
        // Chat: SDK guest pehle, phir Gemini/ChatGPT browser lane.
        assertEquals(listOf("geminisdk", "gemini", "chatgpt"),
            plan(BrainWork.CHAT, true).map { it.provider }.distinct())
    }

    @Test fun textAutoCatchImageVideo() {
        assertEquals(BrainWork.IMAGE,
            BrainMediaPolicy.catchWork("image generate karo ek billi ki"))
        assertEquals(BrainWork.IMAGE,
            BrainMediaPolicy.catchWork("photo banao pahad ki"))
        assertEquals(BrainWork.VIDEO,
            BrainMediaPolicy.catchWork("video banao baarish ka"))
        assertEquals(BrainWork.VIDEO,
            BrainMediaPolicy.catchWork("ek reel generate karo"))
        // Chalana/dikhana generate nahi hai; negation bhi nahi.
        assertNull(BrainMediaPolicy.catchWork("video chalao gaana"))
        assertNull(BrainMediaPolicy.catchWork("meri photo dikhao"))
        assertNull(BrainMediaPolicy.catchWork("image mat banao"))
        assertNull(BrainMediaPolicy.catchWork("aaj mausam kaisa hai"))
    }

    @Test fun galleryPathAurMime() {
        assertEquals("Pictures/Jarvis",
            BrainMediaPolicy.galleryRelativePath("image/png", "x.png"))
        assertEquals("Movies/Jarvis",
            BrainMediaPolicy.galleryRelativePath("video/mp4", "x.mp4"))
        assertEquals("image/png", BrainMediaPolicy.mimeFor("a.png", ""))
        assertEquals("video/mp4", BrainMediaPolicy.mimeFor("a.mp4", ""))
        assertTrue(BrainMediaPolicy.isGalleryMedia("image/jpeg", "a.jpg"))
        assertTrue(BrainMediaPolicy.isGalleryMedia("video/mp4", "a.mp4"))
    }

    @Test fun statusLineHarSecondFormat() {
        val line = BrainMediaPolicy.statusLine(BrainWork.IMAGE, 12_000L)
        assertTrue(line.contains("12s"))
        assertTrue(line.contains("Image", ignoreCase = true))
        val v = BrainMediaPolicy.statusLine(BrainWork.VIDEO, 65_000L)
        assertTrue(v.contains("65s") || v.contains("1m"))
    }

    @Test fun mediaReplyLineGalleryKeSaath() {
        val line = BrainMediaPolicy.mediaLine(
            BrainWork.IMAGE, listOf("billi.png"),
            listOf("Pictures/Jarvis/billi.png"), "")
        assertTrue(line.contains("Gallery"))
        assertTrue(line.contains("billi.png"))
    }

    @Test fun analysisSawalHarFileKind() {
        assertTrue(BrainMediaPolicy.analysisQuestion("audio/mpeg", "a.mp3")
            .contains("audio", ignoreCase = true))
        assertTrue(BrainMediaPolicy.analysisQuestion("video/mp4", "a.mp4")
            .contains("video", ignoreCase = true))
        assertTrue(BrainMediaPolicy.analysisQuestion("application/pdf", "a.pdf")
            .isNotBlank())
        assertTrue(BrainMediaPolicy.analysisQuestion("image/jpeg", "a.jpg")
            .isNotBlank())
    }

    private class SlowTransport : BrainTransport {
        override fun chat(p: String, m: String, prompt: String, cb: BrainCallback) {
            Thread {
                Thread.sleep(650)
                cb.onResult(mapOf("reply" to "jawab"))
            }.start()
        }
        override fun image(p: String, m: String, prompt: String, cb: BrainCallback) =
            chat(p, m, prompt, cb)
        override fun video(prompt: String, cb: BrainCallback) =
            chat("flow", "login", prompt, cb)
        override fun decide(t: String, c: String, cb: BrainCallback) =
            chat("decide", "guest", t, cb)
        override fun chatWithFiles(p: String, m: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat(p, m, prompt, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat("aimode", "guest", prompt, cb)
    }

    @Test fun harSecondStatusRefresh() = runBlocking {
        val seen = mutableListOf<String>()
        val out = BrainAdapter(SlowTransport(), { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 10_000,
            statusTickMs = 150L, screenParHai = { true })
            .run(BrainWork.CHAT, "hi", onProgress = { seen.add(it) })
        assertTrue(out is BrainOutcome.Success)
        assertTrue("status ticks=${seen.size} $seen", seen.size >= 3)
    }

    // 2.4.6: peeche (screen band) antar 5 guna — wahi 650ms
    // kaam me tick kam, battery sach pin. Default false hai,
    // isliye haalat declare karna test ki zimmedari hai.
    @Test fun peecheStatusTickKam() = runBlocking {
        val seen = mutableListOf<String>()
        val out = BrainAdapter(SlowTransport(), { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 10_000,
            statusTickMs = 150L, screenParHai = { false })
            .run(BrainWork.CHAT, "hi-peeche", onProgress = { seen.add(it) })
        assertTrue(out is BrainOutcome.Success)
        assertTrue("peeche ticks=${seen.size} $seen", seen.size < 3)
    }

    private class AiModeFailTransport : BrainTransport {
        var selfHelpCalls = 0
        override fun chat(p: String, m: String, prompt: String, cb: BrainCallback) {
            if (p == "aimode") cb.onError("provider_unavailable", "atka")
            else cb.onResult(mapOf("reply" to "live jawab"))
        }
        override fun image(p: String, m: String, prompt: String, cb: BrainCallback) =
            chat(p, m, prompt, cb)
        override fun video(prompt: String, cb: BrainCallback) =
            chat("flow", "login", prompt, cb)
        override fun decide(t: String, c: String, cb: BrainCallback) =
            chat("decide", "guest", t, cb)
        override fun chatWithFiles(p: String, m: String, prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            chat(p, m, prompt, cb)
        override fun chatWithFilesGuest(prompt: String,
            files: List<Pair<String, ByteArray>>, cb: BrainCallback) =
            cb.onError("provider_unavailable", "atka")
        override fun selfHelp(goal: String, cb: BrainCallback) {
            selfHelpCalls++
            cb.onResult(mapOf("reply" to "helper salah: dusra rasta lo"))
        }
    }

    @Test fun aiModeAtkeToHelperLiveAsk() = runBlocking {
        val fake = AiModeFailTransport()
        val progress = mutableListOf<String>()
        val out = BrainAdapter(fake, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, timeoutOverrideMs = 10_000)
            .run(BrainWork.LIVE_INFO, "aaj ka bhav",
                onProgress = { progress.add(it) })
        // Live AI Mode guest fix: helper+retry ke baad bhi fail
        // ho to sach failure, SDK/gemini jawab live bol ke nahi.
        assertTrue(out is BrainOutcome.Failure)
        assertEquals(1, fake.selfHelpCalls)
        assertTrue("progress=$progress",
            progress.any { it.contains("helper", ignoreCase = true) })
    }
}
