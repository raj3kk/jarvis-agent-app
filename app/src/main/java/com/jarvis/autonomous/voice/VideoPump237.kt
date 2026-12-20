package com.jarvis.autonomous.voice

import android.graphics.Bitmap
import android.util.Base64
import com.jarvis.autonomous.agent.FrameDiffPolicy
import com.jarvis.autonomous.agent.Privacy240
import com.jarvis.autonomous.agent.PrivacyBlur239
import com.jarvis.autonomous.agent.GameLoopPolicy
import com.jarvis.autonomous.service.JarvisAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 2.3.7 L2b: sendVideoFrame ka asal caller (2.3.6 me caller 0).
 * Consent bina frame KABHI nahi: pump sirf consentAurShuru()
 * (user ka UI tap) se khulta hai, consentWapas() / Live band
 * (GeminiLiveSession.stop) par turant band. Rate seema 1fps
 * (GameLoopPolicy.maySendFrame), frame badla tabhi, sensitive
 * screen (payment prompt / password field) par frame nahi.
 * Capture wahi maujooda rasta: a11y takeScreenshot
 * (captureScreenshotBitmap) — MediaProjection naya nahi banaya.
 * Frame kahin save/log nahi hota, sirf Live session ko jata hai.
 */
object VideoPump237 {

    const val PRIVACY_SACH =
        "Screen video sirf tumhari haan par Live ko jayega bhai — " +
            "max 1 frame/sekand, paisa/password screen par frame " +
            "nahi jayega, kahin save nahi hoga. Band karte hi " +
            "turant ruk jayega."

    private val consent = AtomicBoolean(false)
    // 2.3.9 A4: privacy blur toggle (LiveScreen switch).
    // Consent se alag hai — blur on ho tab bhi bina consent
    // frame kabhi nahi (PrivacyBlur239 fail-closed).
    private val privacyBlur = AtomicBoolean(false)

    fun privacyBlurHai(): Boolean = privacyBlur.get()
    fun privacyBlurSet(on: Boolean) { privacyBlur.set(on) }
    @Volatile private var job: Job? = null

    fun consentHai(): Boolean = consent.get()
    fun chalRahaHai(): Boolean = job?.isActive == true

    /** Consent wapas: pump turant band, agla frame nahi jayega.
     * UI switch off + GeminiLiveSession.stop() dono yahi. */
    fun consentWapas() {
        consent.set(false)
        job?.cancel()
        job = null
    }

    /**
     * Ek-line hook: user ne consent UI me haan kaha tabhi bulana.
     * sessionProvider har frame par taza session deta hai (Live
     * band/dobara khule to purana session frame nahi lega).
     * onLine: sach line (shuru/band/fail) bolna-dikhana hook ka.
     */
    fun consentAurShuru(
        scope: CoroutineScope,
        sessionProvider: () -> GeminiLiveSession?,
        onLine: (String) -> Unit,
    ): String {
        if (chalRahaHai()) return "Screen video pehle se chal raha hai bhai."
        consent.set(true)
        onLine(PRIVACY_SACH)
        job = scope.launch {
            var lastSentMs = 0L
            var lastGray: IntArray? = null
            var failLagatar = 0
            var privacyLineBoli = false
            var liveBandSachBola = false
            var lastCaptureMs = 0L
            try {
                while (isActive && consent.get()) {
                    delay(250)
                    if (!consent.get()) break
                    // M1: capture SABSE BAAD — pehle session/
                    // videoReady + 1fps rate jaanch. Live band
                    // ya rate seema me screenshot hi nahi hoga
                    // (battery + privacy: bina wajah capture 0).
                    val session = sessionProvider()
                    if (session == null || !session.videoReady()) {
                        if (!liveBandSachBola) {
                            liveBandSachBola = true
                            onLine("Screen video consent on hai bhai, " +
                                "par Live band hai — frame capture " +
                                "hi nahi ho raha. Live shuru hote " +
                                "hi frame jayega.")
                        }
                        continue
                    }
                    liveBandSachBola = false
                    val now = System.currentTimeMillis()
                    // Capture bhi max 1/sec (frame na badle/
                    // sensitive ho tab bhi 4fps screenshot nahi).
                    if (now - lastSentMs < 1000L ||
                        now - lastCaptureMs < 1000L) continue
                    lastCaptureMs = now
                    // 2.3.9 A4: frame bhejne se pehle privacy
                    // gate — blur on ho to capture hi dhundla
                    // (chhota) banta hai, asal frame banta hi nahi.
                    val blurChahiye = PrivacyBlur239.faisla(
                        consentHai = consent.get(),
                        privacyBlurOn = privacyBlur.get(),
                        sensitiveScreen = false,
                    ) == PrivacyBlur239.Faisla.BLUR_KARKE_BHEJO
                    val frame = captureFrame(blurChahiye)
                    if (frame == null) {
                        // Capture fail (a11y band / snapshot
                        // fail) bhi 3-fail band me gino — switch
                        // ON jhootha zinda nahi dikhega.
                        if (++failLagatar >= 3) {
                            onLine("Screen frame capture nahi ho " +
                                "raha bhai (Accessibility/snapshot " +
                                "jaanch) — video pump band kar " +
                                "diya, switch off karke phir on karo.")
                            break
                        }
                        continue
                    }
                    // Sensitive screen par blur bhi nahi —
                    // frame pura roko (fail-closed). 2.4.0:
                    // ye jaanch diff se PEHLE hai kyunki
                    // sensitive frame ab banta hi nahi
                    // (khaali frame, gray khaali).
                    val privacyFaisla = PrivacyBlur239.faisla(
                        consentHai = consent.get(),
                        privacyBlurOn = privacyBlur.get(),
                        sensitiveScreen = frame.sensitive)
                    if (privacyFaisla ==
                        PrivacyBlur239.Faisla.ROKO) {
                        if (!privacyLineBoli) {
                            privacyLineBoli = true
                            // Wajah pal ka sach: consent wapas
                            // on ho to "band hai" jhooth tha.
                            onLine(com.jarvis.autonomous.agent
                                .Privacy241.rokoLine(
                                    frame.wajah.name,
                                    consent.get()))
                        }
                        continue
                    }
                    privacyLineBoli = false
                    val badla = lastGray == null ||
                        FrameDiffPolicy.isChanged(
                            FrameDiffPolicy.diff(lastGray!!, frame.gray))
                    val bhejein = VideoPumpGate237.bhejein(
                        nowMs = now, lastSentMs = lastSentMs,
                        liveZinda = session.videoReady(),
                        consent = consent.get(),
                        sensitive = frame.sensitive,
                        frameBadla = badla)
                    if (!bhejein) continue
                    if (!consent.get()) break
                    if (session.sendVideoFrame(frame.jpegBase64)) {
                        lastSentMs = now
                        lastGray = frame.gray
                        failLagatar = 0
                    } else if (++failLagatar >= 3) {
                        onLine("Live video frame nahi ja raha bhai — " +
                            "pump band kar diya, awaaz chalti rahegi.")
                        break
                    }
                }
            } finally {
                // M8: purana finally naye pump ko na mare.
                if (job === currentCoroutineContext()[Job]) {
                    consent.set(false)
                    job = null
                }
            }
        }
        return "Screen video shuru bhai — band karna ho to switch off."
    }

    internal enum class FrameWajah { OK, CONSENT_BAND, SENSITIVE }

    internal data class Frame(
        val jpegBase64: String, val gray: IntArray,
        val sensitive: Boolean,
        val wajah: FrameWajah = FrameWajah.OK,
    )

    /** A11y screenshot -> max 768 chauda JPEG q70 + 64x36 gray
     * (frame-badla hisaab) + sensitive pehchan. Bitmap recycle
     * har rasta; frame save/log kabhi nahi. */
    private suspend fun captureFrame(blur: Boolean): Frame? = runCatching {
        val acc = JarvisAccessibilityService.instance
            ?: return@runCatching null
        val snap = runCatching { acc.captureScreenSnapshot() }.getOrNull()
            // B3 fail-closed: snapshot na mile = sensitive
            // jaanch nahi hui = frame hi nahi (capture fail
            // ginati me jayega, password/payment screen ka
            // frame Live ko kabhi nahi).
            ?: return@runCatching null
        val sensitive = snap.hasSensitivePaymentPrompt ||
            snap.elements.any { it.isPassword }
        // 2.4.0 A4: sensitive/consent gate capture se PEHLE —
        // sensitive screen ka bitmap banta hi nahi. Frame
        // khaali + sensitive=true, caller ROKO par rukega.
        val consentSnapshot = consent.get()
        if (Privacy240.captureKadam(
                consentHai = consentSnapshot,
                sensitiveScreen = sensitive) ==
            Privacy240.Kadam.CAPTURE_HI_NAHI) {
            // Wajah frame ke saath, wahi consent snapshot —
            // dusri jaanch race me wajah badal deti thi.
            return@runCatching Frame("", IntArray(0), true,
                if (!consentSnapshot) FrameWajah.CONSENT_BAND
                else FrameWajah.SENSITIVE)
        }
        val bmp = acc.captureScreenshotBitmap() ?: return@runCatching null
        // 2.4.1 A4 race band (jitna ho sake): bitmap ke
        // BAAD dusra snapshot — beech me sensitive screen
        // aa gayi ho ya consent band ho gaya ho to frame
        // yahi phenko, compress/bhejna nahi. Dusri jaanch
        // ke baad ka chhota pal partial naam se kayam.
        val snap2 = runCatching {
            acc.captureScreenSnapshot() }.getOrNull()
        val sensitiveAb = snap2 == null ||
            snap2.hasSensitivePaymentPrompt ||
            snap2.elements.any { it.isPassword }
        if (sensitiveAb || !consent.get()) {
            bmp.recycle()
            return@runCatching Frame("", IntArray(0), true,
                if (!consent.get()) FrameWajah.CONSENT_BAND
                else FrameWajah.SENSITIVE)
        }
        try {
            val small = Bitmap.createScaledBitmap(bmp, 64, 36, true)
            val px = IntArray(64 * 36)
            small.getPixels(px, 0, 64, 0, 0, 64, 36)
            if (small !== bmp) small.recycle()
            val gray = FrameDiffPolicy.toGray(px)
            // Blur = max 64 chauda frame: likha padha nahi
            // jayega, sirf dhundla aakaar dikhega.
            val w = minOf(if (blur) 64 else 768, bmp.width)
            val h = (bmp.height.toLong() * w / bmp.width).toInt()
                .coerceAtLeast(1)
            val scaled = if (w == bmp.width) bmp
                else Bitmap.createScaledBitmap(bmp, w, h, true)
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, if (blur) 50 else 70, out)
            if (scaled !== bmp) scaled.recycle()
            Frame(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP),
                gray, sensitive)
        } finally {
            bmp.recycle()
        }
    }.getOrNull()
}

/** Pure gate (test yahi sabit karta hai): consent/live/rate/
 * sensitive/badla — ek bhi galat to frame nahi. */
object VideoPumpGate237 {
    fun bhejein(
        nowMs: Long, lastSentMs: Long, liveZinda: Boolean,
        consent: Boolean, sensitive: Boolean, frameBadla: Boolean,
    ): Boolean = GameLoopPolicy.maySendFrame(
        nowMs, lastSentMs, liveZinda, consent, sensitive, frameBadla)
}
