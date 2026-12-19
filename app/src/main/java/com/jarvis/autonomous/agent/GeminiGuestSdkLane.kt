package com.jarvis.autonomous.agent

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import com.jarvis.autonomous.data.JarvisStateRepository
import com.raj.geminibrain.GeminiBrain
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 2.3.0 — GeminiBrainSDK v1.0.0 guest text lane (user ka apna SDK).
 * Ek kaam: bina login, bina API key, Gemini website ke andar wale
 * raste se text chat, streaming partial turant screen par.
 * Signin/image/video/live/file yahan hai hi nahi — wo browser
 * lanes ka kaam hai. Fail/captcha/rate-limit par BrainAuto khud
 * fallback lega; captcha par browser saamne dikhega, solve user.
 * Cookie takraav phone-proof baki hai (login session bache /
 * guest sach me guest) — delivered != phone-verified.
 */
object GeminiGuestSdkLane {

    @Volatile private var brain: GeminiBrain? = null
    @Volatile private var activityRef: WeakReference<Activity>? = null
    @Volatile private var attached: Boolean = false
    @Volatile var captchaNeeded: Boolean = false
        private set
    private val generation = AtomicLong(0L)
    @Volatile private var lastSection: String = ""

    fun init(context: Context) {
        val activity = context as? Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        activityRef = WeakReference(activity)
        runCatching {
            val b = GeminiBrain.init(activity.applicationContext)
            brain = b
            b.setStatusListener(object : GeminiBrain.StatusListener {
                override fun onReady(message: String?) {
                    JarvisStateRepository.addDiagnostic(
                        "brain", "SDK_GUEST_READY",
                        "GeminiBrainSDK ${GeminiBrain.version()} taiyaar")
                }
                override fun onCaptchaNeeded(message: String?) {
                    captchaNeeded = true
                    JarvisStateRepository.addDiagnostic(
                        "brain", "SDK_GUEST_CAPTCHA",
                        "captcha chahiye — browser dikhana hai")
                    // Captcha visible: wahi browser saamne, solve user.
                    runCatching { b.showBrowser() }
                }
                override fun onError(message: String?) {
                    JarvisStateRepository.addDiagnostic(
                        "brain", "SDK_GUEST_STATUS_ERROR",
                        (message ?: "sdk error").take(160))
                }
            })
            if (!attached) {
                val decor = activity.window.decorView as ViewGroup
                b.attachTo(decor)
                attached = true
            }
        }.onFailure { e ->
            JarvisStateRepository.addDiagnostic(
                "brain", "SDK_GUEST_INIT_FAIL",
                e.javaClass.simpleName + ": " + (e.message ?: "init fail"))
        }
    }

    fun isReady(): Boolean = brain != null && attached

    fun versionLine(): String =
        "GeminiBrainSDK v${runCatching { GeminiBrain.version() }.getOrDefault("?")} " +
            "guest lane — default model ${GeminiSdkPolicy.DEFAULT_MODEL}"

    fun modelLines(): List<String> =
        (brain?.models()?.map { it.id } ?: GeminiSdkPolicy.MODELS)
            .map { GeminiSdkPolicy.modelLabel(it) }

    /** Section badle to purani baat dusre section me leak na ho. */
    fun onSection(sectionId: String) {
        if (GeminiSdkPolicy.shouldNewChat(lastSection, sectionId)) {
            runCatching { brain?.newChat() }
        }
        if (sectionId.isNotBlank()) lastSection = sectionId
    }

    fun newChat() {
        runCatching { brain?.newChat() }
    }

    /** STOP: SDK me cancel API nahi — result ignore, lane dusri milegi. */
    fun stopCurrent() {
        generation.incrementAndGet()
    }

    fun detach() {
        runCatching { brain?.detach() }
        attached = false
    }

    /**
     * Text chat — partial turant cb.onPartial, pura cb.onResult.
     * Queue seema Jarvis pehle roke (SDK 20 se pehle), taaki IP
     * garam na ho. Error par code sach ke saath, fallback upar.
     */
    fun chat(prompt: String, work: BrainWork, cb: BrainCallback) {
        val b = brain
        if (b == null || !attached) {
            cb.onError("provider_unavailable",
                "Guest Gemini lane taiyaar nahi hai bhai")
            return
        }
        if (GeminiSdkPolicy.queueFull(runCatching { b.waitingCount() }
                .getOrDefault(0))) {
            cb.onError("lane_busy",
                "Guest lane me pehle se kaam khada hai bhai")
            return
        }
        val gen = generation.get()
        val done = AtomicBoolean(false)
        val model = GeminiSdkPolicy.modelFor(work)
        cb.onProgress("Gemini guest lane jawab de rahi hai…")
        runCatching {
            b.ask(model, prompt, object : GeminiBrain.Callback {
                override fun onPartial(text: String?) {
                    if (generation.get() != gen) return
                    if (!text.isNullOrBlank()) cb.onPartial(text)
                }
                override fun onDone(text: String?) {
                    if (!done.compareAndSet(false, true)) return
                    if (generation.get() != gen) return
                    captchaNeeded = false
                    runCatching { b.hideBrowser() }
                    val reply = text?.trim().orEmpty()
                    if (reply.isBlank()) {
                        cb.onError("empty", "Guest lane se khaali jawab aaya")
                    } else {
                        cb.onResult(mapOf(
                            "state" to "done",
                            "reply" to reply,
                            "provider" to "geminisdk",
                            "model" to model))
                    }
                }
                override fun onError(message: String?) {
                    if (!done.compareAndSet(false, true)) return
                    if (generation.get() != gen) return
                    val wajah = (message ?: "guest lane fail").take(200)
                    when (GeminiSdkPolicy.classifyError(wajah)) {
                        GeminiSdkPolicy.FailKind.CAPTCHA -> {
                            captchaNeeded = true
                            runCatching { b.showBrowser() }
                            cb.onHumanRequired(GeminiSdkPolicy.captchaLine())
                        }
                        GeminiSdkPolicy.FailKind.RATE_LIMIT ->
                            cb.onError("quota_exceeded", wajah)
                        GeminiSdkPolicy.FailKind.EMPTY ->
                            cb.onError("empty", wajah)
                        GeminiSdkPolicy.FailKind.NETWORK ->
                            cb.onError("timeout", wajah)
                        GeminiSdkPolicy.FailKind.OTHER ->
                            cb.onError("provider_unavailable", wajah)
                    }
                }
            })
        }.onFailure { e ->
            if (done.compareAndSet(false, true)) {
                cb.onError("provider_unavailable",
                    e.message ?: "guest lane ruk gayi")
            }
        }
    }

    /** Captcha solve ke baad browser chhupao. */
    fun hideBrowser() {
        captchaNeeded = false
        runCatching { brain?.hideBrowser() }
    }
}
