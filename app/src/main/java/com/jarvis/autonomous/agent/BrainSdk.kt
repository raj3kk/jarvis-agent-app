package com.jarvis.autonomous.agent

import android.app.Activity
import android.content.Context
import android.net.Uri
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import java.lang.ref.WeakReference
import com.raj.alagbrain.Brain

/**
 * 2.0.5-PRO (vc170) — PURA Brain SDK Jarvis ke ANDAR (alag app nahi).
 * Embedded AAR ke saare kaam yahan se chalte hain: init/keepAlive,
 * login/loggedIn/state, chat (simple + provider/mode + settings +
 * profile), decide, image/video (simple + settings), file
 * (chatWithFiles/chatWithFilesGuest/chatWithUris/analyze), section,
 * flowSettings, library, selfHelp, command/commandPlan, control,
 * version, replyText/resultFiles, gadbadiReport, killAll.
 * BrainClient (127.0.0.1 node) jaan-bujh kar NAHI use hota — uske
 * liye alag app/server chahiye hota, embedded SDK wahi kaam andar
 * karta hai.
 */
object BrainSdk : BrainTransport {

    @Volatile private var inited = false
    // 2.1.0 F-07: purani Activity pakde rehna jad tha — rotation
    // par nayi Activity aaye to re-init, band Activity par nahi.
    @Volatile private var activityRef: WeakReference<Activity>? = null
    @Volatile var lastInitError: String? = null
        private set

    fun init(context: Context) {
        val activity = context as? Activity
        val purani = activityRef?.get()
        if (inited && activity == null) return
        if (inited && activity != null && purani === activity &&
            !activity.isFinishing && !activity.isDestroyed) return
        if (activity != null && (activity.isFinishing || activity.isDestroyed)) {
            JarvisStateRepository.addDiagnostic(
                "brain", "BRAIN_INIT_SKIP",
                "Brain init band hoti Activity par nahi kiya — nayi screen par hoga.")
            return
        }
        runCatching {
            Brain.init(activity ?: context.applicationContext)
            Brain.keepAlive(true)
            inited = true
            lastInitError = null
            if (activity != null) activityRef = WeakReference(activity)
        }.onFailure { e ->
            // Silent fail band: wajah diagnostic + stateLine me.
            inited = false
            lastInitError = e.javaClass.simpleName + ": " +
                (e.message ?: "init fail")
            JarvisStateRepository.addDiagnostic(
                "brain", "BRAIN_INIT_FAIL",
                "Brain SDK init fail: $lastInitError")
        }
    }

    // 2.1.2 silent-fail fix: SDK padhai fail ho to diagnostic
    // me wajah — status jhootha saaf kabhi nahi dikhega.
    private fun <T> sdkRead(name: String, fallback: T, block: () -> T): T =
        runCatching(block).getOrElse { e ->
            JarvisStateRepository.addDiagnostic(
                "brain", "BRAIN_SDK_READ_FAIL",
                "$name fail: ${e.message}")
            fallback
        }

    fun version(): String = sdkRead("version", "?") { Brain.version() }
    fun loggedIn(): Boolean = sdkRead("loggedIn", false) { Brain.loggedIn() }
    fun state(): Map<String, Any?> =
        sdkRead("state", emptyMap()) { Brain.state() }
    fun gadbadiReport(): String =
        sdkRead("gadbadiReport", "Report nahi mili bhai — SDK " +
            "se report padhna fail hua, dobara try karo.") {
            Brain.gadbadiReport()
        }
    fun killAll() {
        runCatching { Brain.killAll() }.onFailure {
            JarvisStateRepository.addDiagnostic(
                "brain", "BRAIN_KILL_FAIL", "killAll fail: ${it.message}")
        }
    }

    /** Brain OFF = keepAlive band + killAll (guide S1 optional, battery). */
    fun setEnabled(enabled: Boolean) {
        runCatching { Brain.keepAlive(enabled) }
        if (!enabled) killAll()
    }

    /** State kaccha dump nahi — saaf Hinglish haalat (M-8). */
    fun stateLine(): String {
        val st = state()
        val login = loggedIn()
        val lanes = (st["lanes"] as? Map<*, *>)?.keys?.joinToString(", ") ?: ""
        return "Brain haalat: " + (if (login) "login hai, teeno jud sakte hain"
            else "login nahi hai, guest chalega") +
            (if (lanes.isNotBlank()) "; lane: $lanes" else "") +
            "; SDK v${version()}" +
            (lastInitError?.let { "; init gadbadi: $it" } ?: "") + "."
    }
    fun commandPlan(command: String): Map<String, Any?> =
        sdkRead("commandPlan", emptyMap()) { Brain.commandPlan(command) }
    fun replyText(result: Map<String, Any?>): String =
        sdkRead("replyText", "") { Brain.replyText(result) }
    fun resultFiles(result: Map<String, Any?>): List<Map<String, Any?>> =
        sdkRead("resultFiles", emptyList()) { Brain.resultFiles(result) }

    /** Login screen — signin/OTP/captcha user khud karega. */
    fun login(activity: Activity, cb: BrainCallback) {
        init(activity)
        runCatching { Brain.login(activity, sdkCallback(cb)) }
            .onFailure { cb.onError("provider_unavailable", it.message ?: "login screen nahi khuli") }
    }

    private fun sdkCallback(cb: BrainCallback): Brain.Callback =
        object : Brain.Callback {
            override fun onResult(result: Map<String, Any>) {
                @Suppress("UNCHECKED_CAST")
                cb.onResult(result as Map<String, Any?>)
            }
            override fun onPartial(text: String, meta: Map<String, Any>) {
                cb.onPartial(text)
            }
            override fun onProgress(haalat: String) { cb.onProgress(haalat) }
            override fun onError(code: String, wajah: String) { cb.onError(code, wajah) }
            override fun onHumanRequired(wajah: String) { cb.onHumanRequired(wajah) }
        }

    private fun filespecs(files: List<Pair<String, ByteArray>>): List<Brain.FileSpec> =
        files.map { Brain.FileSpec(it.first, it.second) }

    @Suppress("UNCHECKED_CAST")
    private fun settingsMap(settings: Map<String, Any?>): Map<String, Any> =
        settings as Map<String, Any>

    override fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback) {
        Brain.chat(provider, mode, prompt, sdkCallback(cb))
    }

    override fun chatSimple(prompt: String, cb: BrainCallback) {
        Brain.chat(prompt, sdkCallback(cb))
    }

    override fun chatWithSettings(provider: String, mode: String, prompt: String,
        settings: Map<String, Any?>, cb: BrainCallback) {
        Brain.chatWithSettings(provider, mode, prompt, settingsMap(settings), sdkCallback(cb))
    }

    override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) {
        Brain.image(provider, mode, prompt, sdkCallback(cb))
    }

    override fun imageSimple(prompt: String, cb: BrainCallback) {
        Brain.image(prompt, sdkCallback(cb))
    }

    override fun imageWithSettings(prompt: String, settings: Map<String, Any?>, cb: BrainCallback) {
        Brain.imageWithSettings(prompt, settingsMap(settings), sdkCallback(cb))
    }

    override fun video(prompt: String, cb: BrainCallback) {
        Brain.video(prompt, sdkCallback(cb))
    }

    override fun videoWithSettings(prompt: String, settings: Map<String, Any?>, cb: BrainCallback) {
        Brain.videoWithSettings(prompt, settingsMap(settings), sdkCallback(cb))
    }

    override fun decide(trigger: String, context: String, cb: BrainCallback) {
        Brain.decide(trigger, context, sdkCallback(cb))
    }

    override fun chatWithFiles(provider: String, mode: String, prompt: String,
        files: List<Pair<String, ByteArray>>, cb: BrainCallback) {
        Brain.chatWithFiles(provider, mode, prompt, filespecs(files), sdkCallback(cb))
    }

    fun chatWithFilesSimple(prompt: String, files: List<Pair<String, ByteArray>>, cb: BrainCallback) {
        Brain.chatWithFiles(prompt, filespecs(files), sdkCallback(cb))
    }

    override fun chatWithFilesGuest(prompt: String,
        files: List<Pair<String, ByteArray>>, cb: BrainCallback) {
        Brain.chatWithFilesGuest(prompt, filespecs(files), sdkCallback(cb))
    }

    fun chatWithUris(context: Context, provider: String, mode: String,
        prompt: String, uris: List<Uri>, cb: BrainCallback) {
        Brain.chatWithUris(context, provider, mode, prompt, uris, sdkCallback(cb))
    }

    override fun analyze(fileName: String, bytes: ByteArray, question: String, cb: BrainCallback) {
        Brain.analyze(fileName, bytes, question, sdkCallback(cb))
    }

    override fun section(provider: String, mode: String, section: String, cb: BrainCallback) {
        Brain.section(provider, mode, section, sdkCallback(cb))
    }

    override fun flowSettings(settings: Map<String, Any?>, cb: BrainCallback) {
        Brain.flowSettings(settingsMap(settings), sdkCallback(cb))
    }

    override fun library(provider: String, mode: String, cb: BrainCallback) {
        Brain.library(provider, mode, sdkCallback(cb))
    }

    override fun selfHelp(goal: String, cb: BrainCallback) {
        Brain.selfHelp(goal, sdkCallback(cb))
    }

    override fun command(command: String, confirmed: Boolean, cb: BrainCallback) {
        Brain.command(command, confirmed, sdkCallback(cb))
    }

    fun commandSimple(command: String, cb: BrainCallback) {
        Brain.command(command, sdkCallback(cb))
    }

    override fun control(action: String, params: Map<String, Any?>, cb: BrainCallback) {
        Brain.control(action, settingsMap(params), sdkCallback(cb))
    }

    override fun saveSettingProfile(profile: Map<String, Any?>, cb: BrainCallback) {
        Brain.saveSettingProfile(settingsMap(profile), sdkCallback(cb))
    }

    override fun settingProfiles(cb: BrainCallback) {
        Brain.settingProfiles(sdkCallback(cb))
    }

    override fun applySettingProfile(name: String, cb: BrainCallback) {
        Brain.applySettingProfile(name, sdkCallback(cb))
    }

    override fun chatWithSettingProfile(profileName: String, prompt: String, cb: BrainCallback) {
        // Guide S6: profile naam PEHLE (G-1 fix).
        Brain.chatWithSettingProfile(profileName, prompt, sdkCallback(cb))
    }

    /**
     * Prefs se adapter — choice/mode har call par taaza; 2.0.6 Auto
     * health prefs se padh kar har badlav par wapas save (cooldown
     * restart ke baad bhi yaad), login haalat SDK se.
     */
    @Volatile private var sharedHealth: BrainHealth? = null

    fun adapter(prefs: JarvisPreferences): BrainAdapter {
        // Ek hi health object — parallel call cooldown overwrite nahi karega.
        val health = sharedHealth ?: synchronized(this) {
            sharedHealth ?: BrainHealth.parse(prefs.brainHealthRaw).also { sharedHealth = it }
        }
        return BrainAdapter(
            this,
            { prefs.brainLaneProvider },
            { prefs.brainMode },
            health = health,
            onHealthChanged = { prefs.brainHealthRaw = it.serialize() },
            loggedIn = { loggedIn() },
            onLoginNeeded = { BrainSigninGate.request(prefs) }
        )
    }

    /**
     * 2.0.8 Brain Test adapter — hamesha AUTO/AUTO (settings strict
     * choice yahan lagu nahi, jod 06:48): login/guest haalat dekh
     * ke jo chal sakta hai wahi khud chune, fail par 1-min try
     * window ke andar agla feasible rasta, chosen provider/mode
     * onAttempt se live dikhe.
     */
    fun adapterAuto(
        prefs: JarvisPreferences,
        onAttempt: ((BrainAttempt) -> Unit)? = null
    ): BrainAdapter {
        val health = sharedHealth ?: synchronized(this) {
            sharedHealth ?: BrainHealth.parse(prefs.brainHealthRaw).also { sharedHealth = it }
        }
        return BrainAdapter(
            this,
            { BrainLaneProvider.AUTO },
            { BrainMode.AUTO },
            timeoutOverrideMs = BrainTestPolicy.TRY_WINDOW_MS,
            health = health,
            onHealthChanged = { prefs.brainHealthRaw = it.serialize() },
            loggedIn = { loggedIn() },
            onLoginNeeded = { BrainSigninGate.request(prefs) },
            onAttempt = onAttempt
        )
    }
}
