package com.jarvis.autonomous.agent

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.PhoneTest242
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
    // 2.3.1 captcha dobara-ask: solve ke baad wahi sawal ek baar.
    private data class PendingCaptcha(
        val prompt: String, val work: BrainWork,
        val cb: BrainCallback, val deep: Boolean, val gen: Long)
    @Volatile private var pendingCaptcha: PendingCaptcha? = null
    @Volatile private var activeDone: AtomicBoolean? = null
    @Volatile private var activeCb: BrainCallback? = null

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
                    // Captcha solve hua: browser chhupao, wahi
                    // sawal dobara chalao (jhoothi line sach bani).
                    val pending = pendingCaptcha
                    if (pending != null && captchaNeeded) {
                        pendingCaptcha = null
                        captchaNeeded = false
                        runCatching { b.hideBrowser() }
                        pending.cb.onProgress(
                            "Captcha ho gaya — wahi sawal dobara " +
                                "bhej raha hun…")
                        chatInternal(pending.prompt, pending.work,
                            pending.cb, pending.deep, captchaRetries = 1)
                    }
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
            // 2.3.1: activity recreate ho to mare decor par atka
            // na rahe — har init par taaza decor se attach.
            runCatching { b.detach() }
            val decor = activity.window.decorView as ViewGroup
            b.attachTo(decor)
            attached = true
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

    /** STOP asal: generation badhe + active callback ko cancelled
     *  turant mile (adapter 90s atka na rahe), peeche ka result
     *  generation se ignore hoga. */
    fun stopCurrent() {
        generation.incrementAndGet()
        pendingCaptcha = null
        val done = activeDone; val cb = activeCb
        activeDone = null; activeCb = null
        if (done != null && cb != null &&
            done.compareAndSet(false, true)) {
            runCatching { cb.onError("cancelled", "Kaam rok diya bhai.") }
        }
        runCatching { brain?.hideBrowser() }
        captchaNeeded = false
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
    fun chat(
        prompt: String, work: BrainWork, cb: BrainCallback,
        deep: Boolean = false
    ) = chatInternal(prompt, work, cb, deep, captchaRetries = 0)

    private fun chatInternal(
        prompt: String, work: BrainWork, cb: BrainCallback,
        deep: Boolean, captchaRetries: Int
    ) {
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
        // 2.3.2 B3: parallel chat purane callback ko chup
        // overwrite nahi karega — purane ko sach band milega.
        val puranaDone = activeDone; val puranaCb = activeCb
        if (puranaDone != null && puranaCb != null &&
            puranaDone.compareAndSet(false, true)) {
            runCatching {
                puranaCb.onError("cancelled", SdkLane232.supersedeLine())
            }
        }
        activeDone = done; activeCb = cb
        val model = GeminiSdkPolicy.modelFor(work, deep)
        cb.onProgress("Model: " +
            GeminiSdkPolicy.modelLabel(model))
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
                    runCatching {
                        cb.onProgress(GeminiSdkPolicy.sachLine())
                    }
                    when (GeminiSdkPolicy.classifyError(wajah)) {
                        GeminiSdkPolicy.FailKind.CAPTCHA -> {
                            captchaNeeded = true
                            runCatching { b.showBrowser() }
                            if (MissFix231Policy.captchaRetryAllowed(
                                    captchaRetries)) {
                                // Callback zinda rakho: solve par
                                // onReady wahi sawal dobara chalega.
                                // Signin screen nahi khulegi.
                                done.set(false)
                                pendingCaptcha = PendingCaptcha(
                                    prompt, work, cb, deep, gen)
                                cb.onProgress(
                                    GeminiSdkPolicy.captchaLine())
                            } else {
                                cb.onHumanRequired(
                                    "Captcha dobara aaya bhai — " +
                                        "browser me solve karke " +
                                        "phir bolo, main kabhi " +
                                        "solve nahi karta.")
                            }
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

    /**
     * 2.3.2 SDK asal test: guest lane se asal sawal bhej ke
     * jawab naapo (bina login/key). Result line sach — pass
     * tabhi jab asal jawab aaya.
     */
    fun asalTest(onLine: (String) -> Unit) {
        val shuru = System.currentTimeMillis()
        if (!isReady()) {
            onLine(SdkLane232.testResultLine(false, 0) +
                " Lane taiyaar nahi hai.")
            return
        }
        chat(SdkLane232.testPrompt(), BrainWork.CHAT,
            object : BrainCallback {
                override fun onResult(result: Map<String, Any?>) {
                    val reply = (result["reply"] as? String) ?: ""
                    // 2.4.2 P1: SDK asal test jawab pass ho tabhi
                    // phone-test item 19 khud-tick (asal caller).
                    if (SdkLane232.testPass(reply)) {
                        activityRef?.get()?.applicationContext?.let {
                            PhoneTest242.signal(it, "sdk_jawab")
                        }
                    }
                    onLine(SdkLane232.testResultLine(
                        SdkLane232.testPass(reply),
                        System.currentTimeMillis() - shuru) +
                        " Jawab: " + reply.take(120))
                }
                override fun onError(code: String, wajah: String) {
                    onLine(SdkLane232.testResultLine(false,
                        System.currentTimeMillis() - shuru) +
                        " Wajah: " + wajah.take(120))
                }
                override fun onHumanRequired(wajah: String) {
                    onLine(SdkLane232.testResultLine(false,
                        System.currentTimeMillis() - shuru) +
                        " Captcha saamne hai, solve karke phir test karo.")
                }
            })
    }

    /** Captcha solve ke baad browser chhupao. */
    fun hideBrowser() {
        captchaNeeded = false
        runCatching { brain?.hideBrowser() }
    }
}
