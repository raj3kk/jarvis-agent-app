package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.JarvisPreferences

/**
 * 2.0.6 SDK pura test — phone par asal saboot ke liye (guide S0:
 * VM/mock asal provider proof nahi). Har kadam pass/fail + wajah,
 * password kabhi nahi manga jata; signin saved session se hi check.
 * Video credit kharch hai — alag approval wala kadam, khud nahi chalega.
 */
object BrainSdkTestRunner {

    data class Step(val name: String, val ok: Boolean, val detail: String)

    suspend fun runBasic(prefs: JarvisPreferences): List<Step> {
        val steps = mutableListOf<Step>()
        steps.add(Step("SDK version", BrainSdk.version().isNotBlank(),
            "v${BrainSdk.version()}"))
        steps.add(Step("Signin haalat (saved session)", true,
            if (BrainSdk.loggedIn()) "login hai — teeno session check aage"
            else "login nahi hai — guest test chalega, signin HUD/login se karo"))
        val adapter = BrainSdk.adapter(prefs)
        // Guest reply: explicit guest strict chat
        val guestAdapter = BrainAdapter(BrainSdk, { BrainLaneProvider.AUTO },
            { BrainMode.GUEST }, loggedIn = { BrainSdk.loggedIn() })
        val guest = guestAdapter.run(BrainWork.CHAT,
            "Namaste, ek chhoti line me jawab do: test ok hai?")
        steps.add(stepOf("Guest reply", guest))
        // Auto provider: kaam ke hisaab se khud select
        val auto = adapter.run(BrainWork.RESEARCH,
            "Ek line me batao: paani ka rasayanik sutra kya hai?")
        steps.add(stepOf("Auto provider research reply", auto))
        val live = adapter.run(BrainWork.LIVE_INFO,
            "Aaj ki ek taza khabar ek line me, source ke saath.")
        steps.add(stepOf("Auto live-info reply", live))
        // Image generate (asal file aaye tabhi pass)
        val image = adapter.run(BrainWork.IMAGE,
            "Chhota sa pahadi gaon, subah ki roshni, test image")
        steps.add(when (image) {
            is BrainOutcome.Success -> Step("Image generate",
                image.files.isNotEmpty(),
                if (image.files.isNotEmpty())
                    "file: " + image.files.joinToString { it.fileName }
                else "sirf text aaya, file nahi — pass nahi")
            is BrainOutcome.Failure -> Step("Image generate", false, image.line)
        })
        // Decide sahi API
        val decide = adapter.decide("test-lead", "Lead ne daam puchha hai")
        steps.add(stepOf("Decide API", decide))
        return steps
    }

    /** Video test alag — credit kharch, user dabaye tabhi. */
    suspend fun runVideo(prefs: JarvisPreferences): Step {
        if (!BrainSdk.loggedIn()) {
            return Step("Video generate", false,
                "Login nahi hai — pehle HUD/login se signin karo, video login bina nahi banti.")
        }
        val out = BrainSdk.adapter(prefs).run(BrainWork.VIDEO,
            "Baarish me chhota gaon, 4 second test video")
        return when (out) {
            is BrainOutcome.Success -> Step("Video generate",
                out.files.isNotEmpty(),
                if (out.files.isNotEmpty())
                    "file: " + out.files.joinToString { it.fileName }
                else "sirf text aaya, asal video file nahi — pass nahi")
            is BrainOutcome.Failure -> Step("Video generate", false, out.line)
        }
    }

    private fun stepOf(name: String, out: BrainOutcome): Step = when (out) {
        is BrainOutcome.Success -> Step(name, out.text.isNotBlank(),
            out.text.take(160).ifBlank { "khaali jawab" })
        is BrainOutcome.Failure -> Step(name, false, out.line)
    }

    fun report(steps: List<Step>): String =
        steps.joinToString("\n") {
            (if (it.ok) "✅ " else "❌ ") + it.name + " — " + it.detail
        }
}
