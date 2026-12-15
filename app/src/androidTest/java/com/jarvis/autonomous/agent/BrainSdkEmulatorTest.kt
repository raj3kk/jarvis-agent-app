package com.jarvis.autonomous.agent

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.0.6 emulator SDK test — asal SDK call (provider par khud nahi),
 * har test samay naap ke log. Guest/auto/image/decide; signin saved
 * session emulator me nahi hota (fresh), video login bina saaf fail.
 * Asal login/image/video saboot phone par hi (guide S0).
 */
@RunWith(AndroidJUnit4::class)
class BrainSdkEmulatorTest {

    private fun timed(name: String, block: suspend () -> BrainOutcome): BrainOutcome =
        runBlocking {
            val start = System.currentTimeMillis()
            val out = block()
            val sec = (System.currentTimeMillis() - start) / 1000.0
            val detail = when (out) {
                is BrainOutcome.Success -> "OK text=${out.text.take(120)} files=${out.files.size}"
                is BrainOutcome.Failure -> "FAIL code=${out.code} line=${out.line.take(160)}"
            }
            Log.i("SDK_TEST", "$name samay=${sec}s $detail")
            println("SDK_TEST $name samay=${sec}s $detail")
            out
        }

    @Test fun sdkGuestAutoImageDecide() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        // Host screen kholo (guide: Brain.init(activity)).
        val intent = android.content.Intent(ctx,
            com.jarvis.autonomous.ui.MainActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = inst.startActivitySync(intent)
        Thread.sleep(3000)
        BrainSdk.init(activity)
        Log.i("SDK_TEST", "version=${BrainSdk.version()} loggedIn=${BrainSdk.loggedIn()}")
        assertTrue(BrainSdk.version().isNotBlank())

        val guest = BrainAdapter(BrainSdk, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, loggedIn = { BrainSdk.loggedIn() })
        val guestOut = timed("guest-reply") {
            guest.run(BrainWork.CHAT, "Namaste, ek line me jawab do: test ok?")
        }
        // Chup kabhi nahi: jawab ya saaf wajah, dono me se ek pakka.
        assertTrue(when (guestOut) {
            is BrainOutcome.Success -> guestOut.text.isNotBlank()
            is BrainOutcome.Failure -> guestOut.line.isNotBlank()
        })

        val auto = BrainAdapter(BrainSdk, { BrainLaneProvider.AUTO },
            { BrainMode.AUTO }, loggedIn = { BrainSdk.loggedIn() })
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

        val decideOut = timed("decide") {
            auto.decide("test-lead", "Lead ne daam puchha")
        }
        assertTrue(when (decideOut) {
            is BrainOutcome.Success -> decideOut.text.isNotBlank()
            is BrainOutcome.Failure -> decideOut.line.isNotBlank()
        })

        // Video: emulator me login session nahi — credit kharch kiye
        // bina saaf login line hi sahi natija hai.
        if (!BrainSdk.loggedIn()) {
            val videoOut = timed("video-login-check") {
                auto.run(BrainWork.VIDEO, "test video")
            }
            assertTrue(videoOut is BrainOutcome.Failure)
        }
    }
}
