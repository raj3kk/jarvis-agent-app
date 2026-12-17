package com.jarvis.autonomous.agent

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.2.0 emulator apna-system test — asal lane call (provider par khud nahi),
 * har test samay naap ke log. Guest/auto/image/decide; signin saved
 * session emulator me nahi hota (fresh), video login bina saaf fail.
 * Asal login/image/video saboot phone par hi (guide S0).
 */
@RunWith(AndroidJUnit4::class)
class JarvisBrainEmulatorTest {

    private fun timed(name: String, block: suspend () -> BrainOutcome): BrainOutcome =
        runBlocking {
            val start = System.currentTimeMillis()
            val out = block()
            val sec = (System.currentTimeMillis() - start) / 1000.0
            val detail = when (out) {
                is BrainOutcome.Success -> "OK text=${out.text.take(120)} files=${out.files.size}"
                is BrainOutcome.Failure -> "FAIL code=${out.code} line=${out.line.take(160)}"
            }
            Log.i("OWN_TEST", "$name samay=${sec}s $detail")
            println("OWN_TEST $name samay=${sec}s $detail")
            out
        }

    @Test fun apnaGuestAutoImageDecide() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        // Host screen kholo (guide: Brain.init(activity)).
        val intent = android.content.Intent(ctx,
            com.jarvis.autonomous.ui.MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = inst.startActivitySync(intent)
        Thread.sleep(3000)
        JarvisBrain.init(activity)
        Log.i("OWN_TEST", "version=${JarvisBrain.version()} loggedIn=${JarvisBrain.loggedIn()}")
        assertTrue("Apna system chahiye, mila ${JarvisBrain.version()}",
            JarvisBrain.version().contains("apna"))

        val guest = BrainAdapter(JarvisBrain, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, loggedIn = { JarvisBrain.loggedIn() })
        // 2.0.7 bada order: har 1 second status refresh ginna hai.
        var statusTicks = 0
        val guestOut = timed("guest-reply") {
            guest.run(BrainWork.CHAT, "Namaste, ek line me jawab do: test ok?",
                onProgress = { statusTicks++ })
        }
        Log.i("OWN_TEST", "status-ticks=$statusTicks (har 1s)")
        println("OWN_TEST status-ticks=$statusTicks")
        // Text auto-catch (deterministic, provider call nahi).
        assertTrue(BrainMediaPolicy.catchWork("image generate karo billi") ==
            BrainWork.IMAGE)
        assertTrue(BrainMediaPolicy.catchWork("video banao baarish") ==
            BrainWork.VIDEO)
        // Chup kabhi nahi: jawab ya saaf wajah, dono me se ek pakka.
        assertTrue(when (guestOut) {
            is BrainOutcome.Success -> guestOut.text.isNotBlank()
            is BrainOutcome.Failure -> guestOut.line.isNotBlank()
        })

        val auto = BrainAdapter(JarvisBrain, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, loggedIn = { JarvisBrain.loggedIn() })
        val autoOut = timed("auto-research") {
            auto.run(BrainWork.RESEARCH, "Ek line: paani ka sutra kya hai?")
        }
        assertTrue(when (autoOut) {
            is BrainOutcome.Success -> autoOut.text.isNotBlank()
            is BrainOutcome.Failure -> autoOut.line.isNotBlank()
        })

        val imageOut = timed("image-generate") {
            auto.run(BrainWork.IMAGE, "Chhota pahadi gaon, test image")
        }
        assertTrue(when (imageOut) {
            is BrainOutcome.Success -> imageOut.files.isNotEmpty() ||
                imageOut.text.isNotBlank()
            is BrainOutcome.Failure -> imageOut.line.isNotBlank()
        })

        // File analysis AI Mode guest (bina login) — chhoti text file.
        val fileOut = timed("file-analysis-aimode") {
            auto.fileChat(
                BrainMediaPolicy.analysisQuestion("text/plain", "note.txt"),
                listOf("note.txt" to
                    "Jarvis test note: kal subah 7 baje meeting hai."
                        .toByteArray()))
        }
        assertTrue(when (fileOut) {
            is BrainOutcome.Success -> fileOut.text.isNotBlank()
            is BrainOutcome.Failure -> fileOut.line.isNotBlank()
        })

        val decideOut = timed("decide") {
            auto.decide("test-lead", "Lead ne daam puchha")
        }
        assertTrue(when (decideOut) {
            is BrainOutcome.Success -> decideOut.text.isNotBlank()
            is BrainOutcome.Failure -> decideOut.line.isNotBlank()
        })

        // Video: emulator me login session nahi — credit kharch kiye
        // bina saaf login line hi sahi natija hai.
        if (!JarvisBrain.loggedIn()) {
            val videoOut = timed("video-login-check") {
                auto.run(BrainWork.VIDEO, "test video")
            }
            assertTrue(videoOut is BrainOutcome.Failure)
        }
    }
}
