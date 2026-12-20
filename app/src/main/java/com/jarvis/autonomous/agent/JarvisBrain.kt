package com.jarvis.autonomous.agent

import android.app.Activity
import android.content.Context
import android.net.Uri
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import java.lang.ref.WeakReference
import kotlinx.coroutines.launch

/**
 * 2.2.0-PRO vc179 — Jarvis ka KHUD ka system (SDK pura hata,
 * user order 2026-12-17 13:51 IST). Gemini + AI Mode +
 * ChatGPT + Flow apni WebView lanes se (OwnLaneEngine), ek
 * signin se sab Sign in with Google, login baad API key khud
 * create+set, tab tak AI Mode guest. Fast turant fetch +
 * structured samajh/access (jod 13:52/13:53).
 */
object JarvisBrain : BrainTransport {

    @Volatile private var activityRef: WeakReference<Activity>? = null
    @Volatile private var appContext: Context? = null
    @Volatile var lastInitError: String? = null
        private set

    fun init(context: Context) {
        appContext = context.applicationContext
        val activity = context as? Activity
        if (activity != null && (activity.isFinishing || activity.isDestroyed)) {
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_INIT_SKIP",
                "Apna system band hoti screen par nahi khula.")
            return
        }
        runCatching {
            OwnLaneEngine.init(context)
            // 2.3.0: GeminiBrainSDK guest text lane (bina login).
            GeminiGuestSdkLane.init(context)
            // 2.3.5: Signin/Captcha host owner ko overwrite
            // nahi karega (container orphan jad).
            if (activity != null &&
                activity.javaClass.simpleName !in
                setOf("SigninActivity", "CaptchaLaneActivity")) {
                activityRef = WeakReference(activity)
            }
            lastInitError = null
        }.onFailure { e ->
            lastInitError = e.javaClass.simpleName + ": " + (e.message ?: "init fail")
            JarvisStateRepository.addDiagnostic(
                "brain", "OWN_INIT_FAIL", "Apna system init fail: $lastInitError")
        }
    }

    private fun prefs(): JarvisPreferences? =
        appContext?.let { JarvisPreferences(it) }

    fun version(): String = OwnBrainPolicy.VERSION

    /**
     * 2.3.5: loggedIn = Gemini pakka (persisted per-provider
     * state ya purana boolean). Teeno ka sach [verifiedProviders].
     */
    fun verifiedProviders(): Set<String> =
        SigninVerifyPolicy.decodeState(prefs()?.brainTeenoVerifyRaw)

    fun loggedIn(): Boolean =
        (prefs()?.brainLoggedIn ?: false) ||
            SigninVerifyPolicy.shouldMarkLoggedIn(verifiedProviders())

    fun markLoggedIn(value: Boolean) {
        prefs()?.brainLoggedIn = value
        JarvisStateRepository.addDiagnostic(
            "brain", "OWN_LOGIN_MARK", "logged_in=$value")
    }

    fun state(): Map<String, Any?> = mapOf(
        "logged_in" to loggedIn(),
        "verified_providers" to verifiedProviders().joinToString(","),
        "lanes" to OwnLaneEngine.laneKeys().associateWith { true },
        "version" to version(),
        "system" to "jarvis-apna",
        "last_fetch_provider" to (OwnLaneEngine.lastFetch["provider"] ?: "")
    )

    fun gadbadiReport(): String =
        "Jarvis apna system v${version()} — haalat: " +
            (if (loggedIn()) "login hai, teeno jud sakte hain"
             else "login nahi, AI Mode guest chalega") +
            "; lane: " + OwnLaneEngine.laneKeys().joinToString(", ")
                .ifBlank { "abhi koi nahi khuli" } +
            (lastInitError?.let { "; init gadbadi: $it" } ?: "") + "."

    fun killAll() {
        GeminiGuestSdkLane.stopCurrent()
        OwnLaneEngine.killAll()
    }

    fun setEnabled(enabled: Boolean) = OwnLaneEngine.setEnabled(enabled)

    fun stateLine(): String =
        "Jarvis apna system: " +
            (if (loggedIn()) "login hai, teeno jud sakte hain"
             else "login nahi hai, AI Mode guest chalega") +
            "; lane: " + OwnLaneEngine.laneKeys().joinToString(", ")
                .ifBlank { "abhi koi nahi" } +
            "; v${version()}" +
            (lastInitError?.let { "; init gadbadi: $it" } ?: "") + "."

    fun commandPlan(command: String): Map<String, Any?> = mapOf(
        "command" to command,
        "plan" to "Jarvis apna system: pehle samjho, phir sahi " +
            "provider lane, turant fetch, structured jawab.",
        "system" to "jarvis-apna"
    )

    fun replyText(result: Map<String, Any?>): String =
        BrainRouting.parseResult(result).text

    fun resultFiles(result: Map<String, Any?>): List<Map<String, Any?>> =
        BrainRouting.parseResult(result).files.map {
            mapOf<String, Any?>(
                "kind" to it.kind, "file_name" to it.fileName,
                "local_path" to it.localPath, "file_uri" to it.fileUri,
                "mime" to it.mime, "size" to it.size)
        }

    /**
     * 2.3.0: ek hi signin rasta — full-screen kaam wala browser,
     * user khud login, one tap teeno automatic. Purana HUD popup
     * aur load-karke-chhodne wala rasta pura remove hai.
     */
    fun login(activity: Activity, cb: BrainCallback) {
        init(activity)
        if (SigninCoordinator.start(activity)) {
            cb.onHumanRequired(SigninVerifyPolicy.startLine())
        } else {
            cb.onError("provider_unavailable",
                "Signin screen nahi khuli bhai — Jarvis dobara khol kar try karo")
        }
    }

    private fun resolve(provider: String, mode: String): Pair<String, String> {
        val p = when (provider.lowercase()) {
            "auto" -> if (loggedIn()) "gemini" else "aimode"
            else -> provider.lowercase()
        }
        return p to OwnBrainPolicy.resolveMode(p, mode, loggedIn())
    }

    override fun chat(provider: String, mode: String, prompt: String, cb: BrainCallback) =
        chatWork(BrainWork.CHAT, provider, mode, prompt, cb)

    override fun chatWork(
        work: BrainWork, provider: String, mode: String,
        prompt: String, cb: BrainCallback
    ) {
        // 2.3.1: asal chat section badla ho to SDK newChat.
        GeminiGuestSdkLane.onSection(
            JarvisStateRepository.currentSectionId())
        if (provider.lowercase() == "geminisdk") {
            GeminiGuestSdkLane.chat(prompt, work, cb,
                MissFix231Policy.deepAsked(prompt))
            return
        }
        val (p, m) = resolve(provider, mode)
        // C4: info apni language me convert — JSON/code bundle par nahi.
        // C12 jod 14:42: memory/context — pichhla fetch yaad,
        // zyada samjhane ki jarurat na ho.
        val pichhla = (OwnLaneEngine.lastFetch["text"] as? String)
            ?.take(600).orEmpty()
        val withCtx = if (pichhla.isNotBlank() &&
            prompt.length < 400 &&
            !prompt.contains("===FILE:") &&
            !prompt.contains("Sirf JSON"))
            "Pichhla context (yaad rakho): $pichhla\n\n" +
                "Ab ye karo: $prompt"
        else prompt
        val shaped = if (withCtx.contains("===FILE:") ||
            withCtx.contains("Sirf JSON")) withCtx
        else withCtx + "\n\n(Jawab simple Hinglish me do, " +
            "jarurat bhar, saaf aur seedha.)"
        OwnLaneEngine.run(p, m, shaped, "chat", cb = cb)
    }

    override fun chatSimple(prompt: String, cb: BrainCallback) =
        chat("auto", "auto", prompt, cb)

    override fun chatWithSettings(
        provider: String, mode: String, prompt: String,
        settings: Map<String, Any?>, cb: BrainCallback
    ) = chat(provider, mode,
        prompt + MissFix231Policy.chatSettingsPromptSuffix(settings), cb)

    override fun image(provider: String, mode: String, prompt: String, cb: BrainCallback) {
        // 2.3.0 routing pakki: image hamesha Gemini fix.
        val (p, m) = resolve("gemini", mode)
        if (!loggedIn() && m == "login") {
            cb.onHumanRequired("Image ke liye login chahiye bhai — " +
                "ek baar signin karo, phir khud bana dunga.")
            return
        }
        OwnLaneEngine.run(p, m, "Image banao: $prompt", "image", cb = cb)
    }

    override fun imageSimple(prompt: String, cb: BrainCallback) =
        image("gemini", "login", prompt, cb)

    override fun imageWithSettings(
        prompt: String, settings: Map<String, Any?>, cb: BrainCallback
    ) = image("gemini", "login",
        prompt + MissFix231Policy.chatSettingsPromptSuffix(settings), cb)

    override fun video(prompt: String, cb: BrainCallback) {
        // 2.3.5 root: gate Flow ka hai — Flow verified ho to
        // baki adhoora hone par bhi video chalega; purana
        // kul-login mark ho to lane probe sach batayega.
        if (RootFix235.videoGate(
                verifiedProviders(), prefs()?.brainLoggedIn ?: false
            ) == RootFix235.VideoGate.LOGIN_CHAAHIYE) {
            cb.onHumanRequired(RootFix235.videoLoginLine())
            return
        }
        OwnLaneEngine.run("flow", "login", prompt, "video", cb = cb)
    }

    override fun videoWithSettings(
        prompt: String, settings: Map<String, Any?>, cb: BrainCallback
    ) {
        // 2.3.1: save Flow settings padh kar lagu — naam-matra band.
        val saved = MissFix231Policy.parseSettingsRaw(
            prefs()?.brainFlowSettingsRaw.orEmpty())
        val given = (settings["flow_settings"] as? Map<*, *>)
            ?.entries?.associate { it.key.toString() to it.value.toString() }
            ?: settings.entries.associate { it.key to it.value.toString() }
        video(prompt + MissFix231Policy.flowSettingsPromptSuffix(
            saved + given), cb)
    }

    override fun decide(trigger: String, context: String, cb: BrainCallback) {
        val prompt = "Faisla karo. Sirf JSON do: " +
            "{\"action\":\"...\",\"reason\":\"...\",\"needs_human\":false}\n" +
            "Trigger: $trigger\nContext: $context"
        // 2.3.1: decide chhota kaam — SDK flash-lite pehle.
        if (GeminiGuestSdkLane.isReady())
            GeminiGuestSdkLane.chat(prompt, BrainWork.DECIDE, cb)
        else chat("auto", "auto", prompt, cb)
    }

    override fun chatWithFiles(
        provider: String, mode: String, prompt: String,
        files: List<Pair<String, ByteArray>>, cb: BrainCallback
    ) {
        val (p, m) = resolve(provider, mode)
        OwnLaneEngine.run(p, m, prompt, "file", files, cb)
    }

    fun chatWithFilesSimple(
        prompt: String, files: List<Pair<String, ByteArray>>, cb: BrainCallback
    ) = chatWithFiles("auto", "auto", prompt, files, cb)

    override fun chatWithFilesGuest(
        prompt: String, files: List<Pair<String, ByteArray>>, cb: BrainCallback
    ) {
        // 2.3.1 P0: guest lane file upload hota hi nahi tha —
        // bina-file jawab Success banta tha. Sach blocker.
        cb.onError("human_required",
            "File dekhne ke liye login chahiye bhai — guest lane " +
                "file upload nahi karti, bina file dekhe jawab " +
                "nahi dunga. Ek baar signin karo, phir file bhej do.")
    }

    fun chatWithUris(
        context: Context, provider: String, mode: String,
        prompt: String, uris: List<Uri>, cb: BrainCallback
    ) {
        val files = uris.mapNotNull { uri ->
            runCatching {
                val name = uri.lastPathSegment?.substringAfterLast('/')
                    ?: "file"
                val bytes = context.contentResolver.openInputStream(uri)
                    ?.use { it.readBytes() } ?: return@runCatching null
                name to bytes
            }.getOrNull()
        }
        chatWithFiles(provider, mode, prompt, files, cb)
    }

    override fun analyze(
        fileName: String, bytes: ByteArray, question: String, cb: BrainCallback
    ) {
        if ("Gemini" !in verifiedProviders() &&
            !(prefs()?.brainLoggedIn ?: false)) {
            cb.onHumanRequired(
                "File dekhne ke liye Gemini login chahiye bhai — " +
                    "ek baar signin karo, phir file khud dekh kar " +
                    "bataunga.")
            return
        }
        chatWithFiles("gemini", "login", question,
            listOf(fileName to bytes), cb)
    }

    override fun section(
        provider: String, mode: String, section: String, cb: BrainCallback
    ) {
        // 2.3.0: section badle to SDK purani baat leak na kare.
        GeminiGuestSdkLane.onSection(section)
        val (p, m) = resolve(provider, mode)
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() +
                kotlinx.coroutines.Dispatchers.Main).launch {
            val wv = OwnLaneEngine.lane(p, m)
            if (wv == null) {
                cb.onError("provider_unavailable", "Lane nahi khuli bhai")
                return@launch
            }
            OwnLaneEngine.loadAndWait(wv, OwnBrainPolicy.providerUrl(p))
            cb.onResult(mapOf(
                "state" to "done",
                "reply" to "Naya section khul gaya bhai — $p lane taaza hai."))
        }
    }

    override fun flowSettings(settings: Map<String, Any?>, cb: BrainCallback) {
        prefs()?.brainFlowSettingsRaw =
            settings.entries.joinToString(";") { "${it.key}=${it.value}" }
        cb.onResult(mapOf(
            "state" to "done",
            "reply" to "Flow settings save ho gayi bhai — agle video " +
                "me yahi settings lagu hongi.",
            "settings_report" to settings.keys.joinToString(",")))
    }

    override fun library(provider: String, mode: String, cb: BrainCallback) {
        val last = OwnLaneEngine.lastFetch
        val files = (last["files"] as? List<*>)?.size ?: 0
        cb.onResult(mapOf(
            "state" to "done",
            "reply" to if (files > 0)
                "Aakhri fetch me $files media file hai bhai — gallery/" +
                    "Brain Test me dikhegi."
            else "Abhi library khaali hai bhai — image/video banao, " +
                "yahan jud jayega."))
    }

    override fun selfHelp(goal: String, cb: BrainCallback) {
        // AI Mode guest helper — atke to live salah.
        OwnLaneEngine.run("aimode", "guest",
            "Main ek Android assistant hun, is kaam me atka hun: $goal. " +
                "Agla kadam kya karun? Chhota saaf jawab do.",
            "chat", cb = cb)
    }

    override fun command(command: String, confirmed: Boolean, cb: BrainCallback) {
        val sensitive = com.jarvis.autonomous.voice.GeminiLivePolicy
            .needsConfirm("do_task", command)
        if (sensitive && !confirmed) {
            cb.onHumanRequired(
                "Ye sensitive kaam hai bhai (paisa/send/delete jaisa) — " +
                    "haan bolo to pura karunga, bina haan ke nahi.")
            return
        }
        chatWork(BrainWork.EXECUTOR, "auto", "auto",
            "User command pura karo: $command", cb)
    }

    fun commandSimple(command: String, cb: BrainCallback) =
        command(command, false, cb)

    override fun control(
        action: String, params: Map<String, Any?>, cb: BrainCallback
    ) {
        when (action.lowercase()) {
            "kill", "stop" -> { killAll(); cb.onResult(mapOf(
                "state" to "done", "reply" to "Apni lanes rok di bhai.")) }
            "state", "status" -> cb.onResult(mapOf(
                "state" to "done", "reply" to stateLine()))
            else -> cb.onError("bad_request",
                "Ye control '$action' apne system me nahi hai bhai")
        }
    }

    // 2.3.1: profiles ek se zyada, apply asal pref badle.
    private fun profilesMap(): MutableMap<String, Map<String, String>> {
        val raw = prefs()?.brainSettingProfilesRaw.orEmpty()
        val out = mutableMapOf<String, Map<String, String>>()
        if (raw.isBlank()) return out
        if (!raw.contains("{")) {
            val name = raw.substringBefore("=", "jarvis-default")
            out[name] = MissFix231Policy.parseSettingsRaw(
                raw.substringAfter("=", ""))
            return out
        }
        Regex("([^{}]+)\\{([^{}]*)\\}").findAll(raw).forEach { m ->
            out[m.groupValues[1].trim()] =
                MissFix231Policy.parseSettingsRaw(m.groupValues[2])
        }
        return out
    }

    private fun saveProfilesMap(map: Map<String, Map<String, String>>) {
        prefs()?.brainSettingProfilesRaw = map.entries.joinToString("") {
            (name, settings) ->
                name + "{" + settings.entries.joinToString(";") {
                    "${it.key}=${it.value}" } + "}"
        }
    }

    override fun saveSettingProfile(profile: Map<String, Any?>, cb: BrainCallback) {
        val name = (profile["name"] as? String)?.ifBlank { "jarvis-default" }
            ?: "jarvis-default"
        val map = profilesMap()
        map[name] = profile.entries
            .filter { it.key != "name" && it.value != null }
            .associate { it.key to it.value.toString() }
        saveProfilesMap(map)
        cb.onResult(mapOf("state" to "done",
            "reply" to "Setting profile '$name' save ho gaya bhai."))
    }

    override fun settingProfiles(cb: BrainCallback) {
        val names = profilesMap().keys
        cb.onResult(mapOf("state" to "done",
            "reply" to if (names.isEmpty()) "Koi setting profile nahi hai bhai."
            else "Setting profile: " + names.joinToString(", ")))
    }

    override fun applySettingProfile(name: String, cb: BrainCallback) {
        val settings = profilesMap()[name]
        if (settings == null) {
            cb.onError("bad_request", "Profile '$name' mila nahi bhai")
            return
        }
        prefs()?.brainFlowSettingsRaw =
            settings.entries.joinToString(";") { "${it.key}=${it.value}" }
        cb.onResult(mapOf("state" to "done",
            "reply" to "Profile '$name' lagu ho gaya bhai — " +
                settings.entries.joinToString(", ") {
                    "${it.key}=${it.value}" } +
                ". Agla kaam inhi settings se hoga."))
    }

    override fun chatWithSettingProfile(
        profileName: String, prompt: String, cb: BrainCallback
    ) {
        val settings = profilesMap()[profileName]
        if (settings == null) {
            cb.onError("bad_request", "Profile '$profileName' mila nahi bhai")
            return
        }
        chat("auto", "auto", prompt +
            MissFix231Policy.chatSettingsPromptSuffix(
                settings.mapValues { it.value as Any? }), cb)
    }

    @Volatile private var sharedHealth: BrainHealth? = null

    fun adapter(prefs: JarvisPreferences): BrainAdapter {
        val health = sharedHealth ?: synchronized(this) {
            sharedHealth ?: BrainHealth.parse(prefs.brainHealthRaw)
                .also { sharedHealth = it }
        }
        return BrainAdapter(
            this,
            { prefs.brainLaneProvider },
            { prefs.brainMode },
            health = health,
            onHealthChanged = { prefs.brainHealthRaw = it.serialize() },
            loggedIn = { loggedIn() },
            onLoginNeeded = { BrainSigninGate.request(prefs) },
            onCheckpoint = { cp -> saveCheckpoint(cp) }
        )
    }

    // 2.3.2 CEO Phase 1 chhota: checkpoint Jarvis Store me —
    // process mare to restart card wahi se bane. Safalta par
    // saaf (null). Goal redact karke rakho.
    fun saveCheckpoint(cp: TaskCheckpoint232.Checkpoint?) {
        runCatching {
            if (cp == null) {
                com.jarvis.autonomous.data.JarvisStore
                    .setSection(CHECKPOINT_SECTION, null)
            } else {
                val safe = cp.copy(
                    goal = BrainTrainPolicy.redactForBrain(cp.goal).text)
                com.jarvis.autonomous.data.JarvisStore.setSection(
                    CHECKPOINT_SECTION,
                    org.json.JSONObject().put(
                        "data", TaskCheckpoint232.encode(safe)))
            }
        }
    }

    fun loadCheckpoint(): TaskCheckpoint232.Checkpoint? =
        runCatching {
            val raw = com.jarvis.autonomous.data.JarvisStore
                .getSection(CHECKPOINT_SECTION)
            val data = (raw as? org.json.JSONObject)
                ?.optString("data", "") ?: ""
            TaskCheckpoint232.decode(data)
        }.getOrNull()

    private const val CHECKPOINT_SECTION = "task_checkpoint_232"

    fun adapterAuto(
        prefs: JarvisPreferences,
        onAttempt: ((BrainAttempt) -> Unit)? = null
    ): BrainAdapter {
        val health = sharedHealth ?: synchronized(this) {
            sharedHealth ?: BrainHealth.parse(prefs.brainHealthRaw)
                .also { sharedHealth = it }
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
