package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.JarvisPreferences

/**
 * 2.0.6 SDK pura test — phone par asal saboot ke liye (guide S0:
 * VM/mock asal provider proof nahi). Har kadam pass/fail + wajah,
 * password kabhi nahi manga jata; signin saved session se hi check.
 * Video credit kharch hai — alag approval wala kadam, khud nahi chalega.
 */
object JarvisBrainTestRunner {

    data class Step(val name: String, val ok: Boolean, val detail: String,
        val elapsedMs: Long = 0L)

    private suspend fun timed(name: String, block: suspend () -> Step): Step {
        val start = System.currentTimeMillis()
        val step = block()
        return step.copy(name = name,
            elapsedMs = System.currentTimeMillis() - start)
    }

    suspend fun runBasic(prefs: JarvisPreferences): List<Step> {
        val steps = mutableListOf<Step>()
        steps.add(Step("Apna system version", JarvisBrain.version().isNotBlank(),
            "v${JarvisBrain.version()}"))
        steps.add(Step("Signin haalat (saved session)", true,
            if (JarvisBrain.loggedIn()) "login hai — teeno session check aage"
            else "login nahi hai — guest test chalega, signin HUD/login se karo"))
        val adapter = JarvisBrain.adapter(prefs)
        // Guest reply: explicit guest strict chat
        val guestAdapter = BrainAdapter(JarvisBrain, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, loggedIn = { JarvisBrain.loggedIn() })
        steps.add(timed("Guest reply") {
            stepOf("Guest reply", guestAdapter.run(BrainWork.CHAT,
                "Namaste, ek chhoti line me jawab do: test ok hai?"))
        })
        // Auto provider: kaam ke hisaab se khud select
        steps.add(timed("Auto provider research reply") {
            stepOf("Auto provider research reply", adapter.run(BrainWork.RESEARCH,
                "Ek line me batao: paani ka rasayanik sutra kya hai?"))
        })
        steps.add(timed("Auto live-info reply") {
            stepOf("Auto live-info reply", adapter.run(BrainWork.LIVE_INFO,
                "Aaj ki ek taza khabar ek line me, source ke saath."))
        })
        // Image generate (asal file aaye tabhi pass)
        val imageStart = System.currentTimeMillis()
        val image = adapter.run(BrainWork.IMAGE,
            "Chhota sa pahadi gaon, subah ki roshni, test image")
        val imageStep = when (image) {
            is BrainOutcome.Success -> Step("Image generate",
                image.files.isNotEmpty(),
                if (image.files.isNotEmpty())
                    "file: " + image.files.joinToString { it.fileName }
                else "sirf text aaya, file nahi — pass nahi")
            is BrainOutcome.Failure -> Step("Image generate", false, image.line)
        }
        steps.add(imageStep.copy(
            elapsedMs = System.currentTimeMillis() - imageStart))
        // Decide sahi API
        steps.add(timed("Decide API") {
            stepOf("Decide API", adapter.decide("test-lead", "Lead ne daam puchha hai"))
        })
        return steps
    }

    /** Video test alag — credit kharch, user dabaye tabhi. */
    suspend fun runVideo(prefs: JarvisPreferences): Step {
        if (!JarvisBrain.loggedIn()) {
            return Step("Video generate", false,
                "Login nahi hai — pehle HUD/login se signin karo, video login bina nahi banti.")
        }
        val start = System.currentTimeMillis()
        val out = JarvisBrain.adapter(prefs).run(BrainWork.VIDEO,
            "Baarish me chhota gaon, 4 second test video")
        val step = when (out) {
            is BrainOutcome.Success -> Step("Video generate",
                out.files.isNotEmpty(),
                if (out.files.isNotEmpty())
                    "file: " + out.files.joinToString { it.fileName }
                else "sirf text aaya, asal video file nahi — pass nahi")
            is BrainOutcome.Failure -> Step("Video generate", false, out.line)
        }
        return step.copy(elapsedMs = System.currentTimeMillis() - start)
    }

    private fun stepOf(name: String, out: BrainOutcome): Step = when (out) {
        is BrainOutcome.Success -> Step(name, out.text.isNotBlank(),
            out.text.take(160).ifBlank { "khaali jawab" })
        is BrainOutcome.Failure -> Step(name, false, out.line)
    }

    fun report(steps: List<Step>): String =
        steps.joinToString("\n") {
            (if (it.ok) "✅ " else "❌ ") + it.name +
                " (" + (it.elapsedMs / 1000.0) + "s) — " + it.detail
        } + "\nKul samay: " + (steps.sumOf { it.elapsedMs } / 1000.0) + "s"
}
