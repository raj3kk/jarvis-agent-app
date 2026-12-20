package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.autonomous.agent.BrainLaneProvider
import com.jarvis.autonomous.agent.BrainMode
import com.jarvis.autonomous.agent.TaskBudgetDefaults
import org.json.JSONArray
import org.json.JSONObject

enum class AiProvider(
    val displayName: String,
    val defaultModel: String,
    val baseUrl: String,
    val fallbackModels: List<String> = emptyList()
) {
    // Live-verified 2026-11-02: gemini-2.5-flash returns 404 "no longer
    // available to new users" (Google limits 2.5 to past users since Sep 2026;
    // its own 404 message names gemini-3.8-flash as replacement).
    // Speed update 2026-11-02: 3.5-flash-lite is the fastest Flash-Lite and
    // is now primary; 3.8-flash (Google's UI/agent recommendation) is the
    // fallback if Lite fails, so speed does not cost accuracy.
    GEMINI(
        "Google Gemini (Recommended)", "gemini-3.5-flash-lite",
        "https://generativelanguage.googleapis.com/v1beta",
        listOf("gemini-3.1-flash-lite", "gemini-3.8-flash", "gemini-3-flash-preview")
    ),
    // gpt-4o-mini still answers in Nov 2026; OpenAI shuts the GPT-4 family
    // down on 2027-01-14 (replacement gpt-6-luna, a reasoning model).
    OPENAI(
        "OpenAI (GPT-4o-mini)", "gpt-4o-mini",
        "https://api.openai.com/v1/chat/completions",
        listOf("gpt-4.1-mini")
    ),
    // Live-verified 2026-11-02: llama-3.3-70b-versatile was decommissioned
    // by Groq on 2026-08-16 and now returns 404 model_not_found.
    // Groq's recommended replacement is openai/gpt-oss-120b (HTTP 200).
    // Speed update 2026-11-02: the smaller 20b model is primary (much
    // faster to answer); 120b is the fallback if 20b fails.
    GROQ(
        "Groq (Ultra-Fast)", "openai/gpt-oss-20b",
        "https://api.groq.com/openai/v1/chat/completions",
        listOf("openai/gpt-oss-120b")
    ),
    // Same 2.5 problem through OpenRouter's Google route.
    // Speed: Lite first, 3.8-flash as fallback (same order as Gemini).
    OPENROUTER(
        "OpenRouter / Custom", "google/gemini-3.5-flash-lite",
        "https://openrouter.ai/api/v1/chat/completions",
        listOf("google/gemini-3.8-flash", "google/gemini-3-flash-preview")
    ),
    // 2.0.5-PRO (vc170): Brain hybrid — embedded Brain SDK lane
    // (ChatGPT/Flow/Gemini/AI Mode, login+guest), bina API key.
    // Executor BYOK provider alag save rehta hai (byokProvider);
    // key na ho to Brain-only imaandaar label. baseUrl khaali hai:
    // Brain par HTTP API call kabhi nahi jati, LlmClient pehle
    // BrainRouting se lane chunata hai.
    BRAIN(
        "Brain, bina key", "brain-auto", ""
    ),
    // 1.20.0: the on-device LOCAL provider (Gemma 3 270M via
    // LiteRT-LM) was REMOVED by user order 2026-11-23 — the whole
    // entry is deleted, not deprecated. An install that saved
    // ai_provider=LOCAL falls back to GEMINI via the getter's
    // getOrDefault below, and a saved model_name of
    // gemma3-270m-it-q8 is migrated to the provider default in
    // modelName (see the guard there). No offline-chat fallback
    // remains: no network = a clear message, never a crash.
}

data class VoiceRoutine(
    val id: String,
    val triggerPhrase: String,
    val actionPrompt: String
)

class JarvisPreferences(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        context.getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)

    var provider: AiProvider
        get() {
            val name = prefs.getString("ai_provider", AiProvider.GEMINI.name) ?: AiProvider.GEMINI.name
            return runCatching { AiProvider.valueOf(name) }.getOrDefault(AiProvider.GEMINI)
        }
        set(value) {
            val e = prefs.edit().putString("ai_provider", value.name)
            // 2.0.5: BYOK provider alag yaad rakho — Brain chune par
            // executor ka purana BYOK provider khoye nahi.
            if (value != AiProvider.BRAIN) e.putString("byok_provider", value.name)
            e.apply()
        }

    /** Executor wala BYOK provider (Brain chuna ho to bhi purana wala). */
    var byokProvider: AiProvider
        get() {
            val saved = prefs.getString("byok_provider", "") ?: ""
            val parsed = runCatching { AiProvider.valueOf(saved) }.getOrNull()
            if (parsed != null && parsed != AiProvider.BRAIN) return parsed
            val current = provider
            return if (current != AiProvider.BRAIN) current else AiProvider.GEMINI
        }
        set(value) {
            if (value != AiProvider.BRAIN) {
                prefs.edit().putString("byok_provider", value.name).apply()
            }
        }

    /** BYOK model naam — Brain ka "brain-auto" kabhi API model nahi banta. */
    val byokModelName: String
        get() {
            val m = modelName
            return if (m == "brain-auto" || m.isBlank()) byokProvider.defaultModel else m
        }

    // 2.0.5 Brain hybrid settings: lane ON/OFF (default ON = hybrid
    // faisla), provider choice (Auto/ChatGPT/Gemini/Flow/AI Mode),
    // mode choice (2.0.6 default Auto = khud switch; purani explicit
    // Login/Guest choice bani rehti hai, sirf pehla pasandeeda hai).
    var brainEnabled: Boolean
        get() = prefs.getBoolean("brain_enabled", true)
        set(value) = prefs.edit().putBoolean("brain_enabled", value).apply()

    var brainLaneProvider: BrainLaneProvider
        get() = runCatching {
            BrainLaneProvider.valueOf(prefs.getString("brain_lane_provider", "AUTO") ?: "AUTO")
        }.getOrDefault(BrainLaneProvider.AUTO)
        set(value) = prefs.edit().putString("brain_lane_provider", value.name).apply()

    var brainMode: BrainMode
        get() = runCatching {
            BrainMode.valueOf(prefs.getString("brain_mode", "AUTO") ?: "AUTO")
        }.getOrDefault(BrainMode.AUTO)
        set(value) = prefs.edit().putString("brain_mode", value.name).apply()

    // 2.0.6 Auto health/cooldown — atka provider yaad rahe, restart
    // ke baad bhi usi par baar-baar na jaye. Sirf provider|mode|
    // samay|code hai, koi personal jaankari nahi.
    var brainHealthRaw: String
        get() = prefs.getString("brain_health", "") ?: ""
        set(value) = prefs.edit().putString("brain_health", value).apply()

    // 2.0.8 Brain Test report — aakhri 30 entry, redacted preview
    // hi save hota hai (BrainTestPolicy), password/OTP kabhi nahi.
    var brainTestReportRaw: String
        get() = prefs.getString("brain_test_report", "") ?: ""
        set(value) = prefs.edit().putString("brain_test_report", value).apply()

    // 2.0.8 teeno signin verify — sirf naam (Gemini,Flow,ChatGPT)
    // + samay, koi credential kabhi nahi.
    var brainTeenoVerifyRaw: String
        get() = prefs.getString("brain_teeno_verify", "") ?: ""
        set(value) = prefs.edit().putString("brain_teeno_verify", value).apply()

    // 2.2.0 apna system: loggedIn pakka saboot par hi mark hota
    // hai (ek signin -> teeno verify). Credential kabhi nahi.
    var brainLoggedIn: Boolean
        get() = prefs.getBoolean("brain_logged_in", false)
        set(value) = prefs.edit().putBoolean("brain_logged_in", value).apply()

    var brainFlowSettingsRaw: String
        get() = prefs.getString("brain_flow_settings", "") ?: ""
        set(value) = prefs.edit().putString("brain_flow_settings", value).apply()

    var brainSettingProfilesRaw: String
        get() = prefs.getString("brain_setting_profiles", "") ?: ""
        set(value) = prefs.edit().putString("brain_setting_profiles", value).apply()

    // 1.20.0: the Hugging Face token pref (hf_token) is deleted
    // with Gemma — no HF token is stored or used anywhere any more.
    // Old installs keep a stale "hf_token" value in prefs; nothing
    // reads it any more (harmless, never migrated).

    // 2.3.2 B11: API key plaintext prefs me NAHI — encrypted
    // vault (EncryptedSharedPreferences, CredentialVault wala
    // pattern). Purani plaintext key ek baar migrate hoke
    // plaintext se saaf ho jati hai (ApiKeyVault232.plan).
    // Vault na khule to key save NAHI hogi plaintext me —
    // getter purani plaintext sirf migration ke liye padhta hai.
    private fun keyVault(): SharedPreferences? = runCatching {
        val masterKey = androidx.security.crypto.MasterKey
            .Builder(appContext)
            .setKeyScheme(
                androidx.security.crypto.MasterKey.KeyScheme.AES256_GCM)
            .build()
        androidx.security.crypto.EncryptedSharedPreferences.create(
            appContext,
            ApiKeyVault232.VAULT_FILE,
            masterKey,
            androidx.security.crypto.EncryptedSharedPreferences
                .PrefKeyEncryptionScheme.AES256_SIV,
            androidx.security.crypto.EncryptedSharedPreferences
                .PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrNull()

    var apiKey: String
        get() {
            val plain = prefs.getString("api_key", "") ?: ""
            val vault = keyVault()
            val vaultKey = vault?.getString(
                ApiKeyVault232.VAULT_KEY_NAME, "") ?: ""
            return when (ApiKeyVault232.plan(plain, vaultKey)) {
                ApiKeyVault232.Plan.USE_VAULT -> vaultKey
                ApiKeyVault232.Plan.USE_VAULT_CLEAR_PLAIN -> {
                    prefs.edit().remove("api_key").apply()
                    vaultKey
                }
                ApiKeyVault232.Plan.MIGRATE_PLAIN -> {
                    val ok = vault?.edit()
                        ?.putString(ApiKeyVault232.VAULT_KEY_NAME, plain)
                        ?.commit() == true
                    if (ok) prefs.edit().remove("api_key").apply()
                    plain
                }
                ApiKeyVault232.Plan.NONE -> ""
            }
        }
        set(value) {
            val v = value.trim()
            val vault = keyVault()
            if (v.isEmpty()) {
                // 2.4.3 L3: key hati to consent record bhi
                // saaf — key nahi to consent ka matlab nahi.
                vault?.edit()
                    ?.remove(ApiKeyVault232.VAULT_KEY_NAME)
                    ?.remove(ApiKeyVault232.CONSENT_AT_MS)
                    ?.remove(ApiKeyVault232.CONSENT_SOURCE)
                    ?.remove(ApiKeyVault232.CONSENT_VERSION)
                    ?.commit()
                prefs.edit().remove("api_key").apply()
                return
            }
            // 2.4.3 L3: nayi/badli key par purana consent
            // record usi pal saaf — purani haan nayi key ki
            // haan nahi hai. Caller save+readback safal ke
            // baad recordApiKeyConsent se naya record
            // banayega; wahi key dobara save ho to record
            // kayam (settings ka aam Save).
            val puraniKey = vault?.getString(
                ApiKeyVault232.VAULT_KEY_NAME, "") ?: ""
            val editor = vault?.edit()
                ?.putString(ApiKeyVault232.VAULT_KEY_NAME, v)
            if (puraniKey != v) {
                editor
                    ?.remove(ApiKeyVault232.CONSENT_AT_MS)
                    ?.remove(ApiKeyVault232.CONSENT_SOURCE)
                    ?.remove(ApiKeyVault232.CONSENT_VERSION)
            }
            val ok = editor?.commit() == true
            // Vault me gayi to plaintext kabhi nahi bachegi.
            // Vault fail ho to bhi plaintext me NAHI likhenge —
            // key save nahi hui, caller verify par pakdega.
            if (ok) prefs.edit().remove("api_key").apply()
        }

    /**
     * 2.4.3 L3 — consent asal record vault se. Record na
     * ho/aadha ho to null (tick bina saboot kabhi nahi).
     * Purani key par backfill kabhi nahi banta yahan.
     */
    fun apiKeyConsent(): ApiKeyConsentRecord243.Record? {
        val vault = keyVault() ?: return null
        return ApiKeyConsentRecord243.validRecord(
            atMs = vault.getLong(ApiKeyVault232.CONSENT_AT_MS, 0L),
            source = vault.getString(
                ApiKeyVault232.CONSENT_SOURCE, null),
            version = vault.getInt(
                ApiKeyVault232.CONSENT_VERSION, 0))
    }

    /**
     * Consent record likho — sirf save safal + readback
     * sach ke BAAD caller bulaye (faisla
     * ApiKeyConsentRecord243.recordBanega). Yahan bhi
     * guard: source sahi + key asal lagi ho tabhi; likh
     * kar readback milaye bina safal daava nahi.
     */
    fun recordApiKeyConsent(source: String): Boolean {
        if (!ApiKeyConsentRecord243.sourceSahi(source)) return false
        if (apiKey.isBlank()) return false
        val vault = keyVault() ?: return false
        val atMs = System.currentTimeMillis()
        val ok = vault.edit()
            .putLong(ApiKeyVault232.CONSENT_AT_MS, atMs)
            .putString(ApiKeyVault232.CONSENT_SOURCE, source)
            .putInt(
                ApiKeyVault232.CONSENT_VERSION,
                ApiKeyConsentRecord243.VERSION)
            .commit()
        if (!ok) return false
        val wapas = apiKeyConsent()
        return wapas != null && wapas.atMs == atMs &&
            wapas.source == source
    }

    /** Consent record saaf (key hatane par setter khud
     *  karta hai; ye alag raasta bhi sach rakha hai). */
    fun clearApiKeyConsent() {
        keyVault()?.edit()
            ?.remove(ApiKeyVault232.CONSENT_AT_MS)
            ?.remove(ApiKeyVault232.CONSENT_SOURCE)
            ?.remove(ApiKeyVault232.CONSENT_VERSION)
            ?.commit()
    }

    // 1.4.12: Swara cloud voice (user order 2026-11-04: Swara
    // primary, bundled voice fully removed). The old cloud-voice
    // prefs (Gemini TTS toggle/voice, Deepgram key/toggle/voice)
    // were deleted with their AI Brain UI — VoiceManager never
    // reads them. Swara (Edge hi-IN-SwaraNeural, Hindi female)
    // needs internet but no key and no quota; OFF means the
    // system voice speaks (never silence — 1.4.12 behaviour
    // change from the old OFF-refusal).
    // MIGRATION: new key "swara_enabled" (default true). If it
    // is absent, the old "kokoro_enabled" value (default true)
    // is copied over once, so a 1.4.11 user who had voice OFF
    // stays OFF (now meaning system voice, not silence).
    var swaraEnabled: Boolean
        get() {
            if (prefs.contains("swara_enabled")) {
                return prefs.getBoolean("swara_enabled", true)
            }
            val migrated = prefs.getBoolean("kokoro_enabled", true)
            prefs.edit().putBoolean("swara_enabled", migrated).apply()
            return migrated
        }
        set(value) = prefs.edit().putBoolean("swara_enabled", value).apply()

    // 1.4.17: Live mode (Gemini real-time conversation) toggle.
    // Persisted ONLY by the AI Brain Save button, like every
    // other setting here — flipping the toggle alone changes
    // nothing until Save. Default false: the normal pipeline
    // (system SpeechRecognizer listening + Gemini text + Swara speaking) stays
    // default. The service gates Live start on provider==GEMINI
    // + a saved Gemini key + a live mic loop, so a stale true
    // here can never start Live on its own.
    var liveModeEnabled: Boolean
        get() = prefs.getBoolean("live_mode_enabled", true) // 2.3.0 Live DEFAULT
        set(value) = prefs.edit().putBoolean("live_mode_enabled", value).apply()

    // 2.3.2 user jod 07:37: Live awaaz chunav (30 awaaz,
    // LiveVoice232). Galat naam default Achernar par girta hai (user faisla 07:45).
    var liveVoiceName: String
        get() = com.jarvis.autonomous.voice.LiveVoice232.validate(
            prefs.getString("live_voice_name", ""))
        set(value) = prefs.edit().putString(
            "live_voice_name",
            com.jarvis.autonomous.voice.LiveVoice232.validate(value)
        ).apply()

    // 2.1.2: captcha auto-solve rasta PURA hata diya gaya
    // (opt-in bhi nahi) — captcha visible HUD/card me user
    // khud solve karega. Purana pref upgrade par saaf hota
    // hai taaki purani haan kahin bachi na rahe.
    fun clearCaptchaAutoSolvePref() {
        if (prefs.contains("captcha_auto_solve_allowed")) {
            prefs.edit().remove("captcha_auto_solve_allowed").apply()
        }
    }

    // 2.1.2 D164 bade-akshar bujurg mode: poori UI ke akshar
    // bade (Gap212Policy.BADE_AKSHAR_SCALE), toggle turant
    // laagu, default band. Type karna zaruri nahi — bol kar
    // kaam waise hi chalega.
    var badeAksharMode: Boolean
        get() = prefs.getBoolean("bade_akshar_mode", false)
        set(value) = prefs.edit().putBoolean("bade_akshar_mode", value).apply()

    // 2.1.0: browser har step pehle puche (step-confirm mode),
    // default FALSE; goal me "har step pehle puche" bolne par
    // us kaam ke liye bhi chalta hai.
    // 2.1.3 G6 speed mode: SAVDHAAN/AAM/TEZ, default AAM.
    var speedMode213: String
        get() = prefs.getString("speed_mode_213", "AAM") ?: "AAM"
        set(value) = prefs.edit().putString("speed_mode_213", value).apply()

    // 2.1.3 G5 no-store session, default band.
    var noStoreSession: Boolean
        get() = prefs.getBoolean("no_store_session", false)
        set(value) = prefs.edit().putBoolean("no_store_session", value).apply()

    var browserStepConfirm: Boolean
        get() = prefs.getBoolean("browser_step_confirm", false)
        set(value) = prefs.edit().putBoolean("browser_step_confirm", value).apply()

    // 1.41.0 (vc 106) — Shizuku agent hands: one-time "always
    // allow", default FALSE. The hands NEVER run unless this is
    // true at the moment of use AND Shizuku is Ready — the flag is
    // re-read on every use, never cached across tasks, so revoking
    // in Settings → AI Brain takes effect immediately, including
    // mid-task. Grant happens only deliberately in Settings (no
    // in-context mid-task grant prompt). SL-4 is untouched: the
    // hands never auto-solve a captcha (the D3 lock still owns
    // that).
    var shizukuAgentHandsAllowed: Boolean
        get() = prefs.getBoolean("shizuku_agent_hands_allowed", false)
        set(value) = prefs.edit().putBoolean("shizuku_agent_hands_allowed", value).apply()

    // 1.6.0 (Phase 2, 2b-1): control-plane pairing status — flag +
    // metadata ONLY. No secrets in plain prefs, ever: the Ed25519
    // private key lives in the Android Keystore (or encrypted prefs
    // on API < 31) and the pending pairing token in
    // EncryptedSharedPreferences (PairingManager). Set ONLY by the
    // pairing card's own buttons, never by the AI Brain Save button.
    var pairingPaired: Boolean
        get() = prefs.getBoolean("pairing_paired", false)
        set(value) = prefs.edit().putBoolean("pairing_paired", value).apply()

    var pairingDeviceId: String
        get() = prefs.getString("pairing_device_id", "") ?: ""
        set(value) = prefs.edit().putString("pairing_device_id", value).apply()

    var pairingPairedAtMs: Long
        get() = prefs.getLong("pairing_paired_at_ms", 0L)
        set(value) = prefs.edit().putLong("pairing_paired_at_ms", value).apply()

    // 1.21.0-PRO: the tenant the hub resolved at pairing (needed by
    // the Skills install route, which requires tenant_id in the body
    // — the catalog GET resolves it server-side from the device, so
    // only install needs it). Not a secret (it is the tenant id, not
    // a key) — plain prefs like pairingDeviceId. Set by LicenceScreen
    // on auto-pairing Ok, and by SkillsClient when recovered via one
    // idempotent /api/pairing/auto call on an already-paired device.
    var pairingTenantId: String
        get() = prefs.getString("pairing_tenant_id", "") ?: ""
        set(value) = prefs.edit().putString("pairing_tenant_id", value).apply()

    // 1.77.0-PRO (vc142): first-run onboarding state. "" = kabhi
    // decide nahi hua (fresh install ya purana user — OnboardingPolicy
    // signals se decide karta hai; purana paired/licence/key wala user
    // silently completed mark hota hai, use checklist kabhi nahi
    // dikhti). "in_progress" par step resume hota hai, "skipped" par
    // Jarvis Home se dobara khul sakta hai, "completed" final hai.
    var onboardingState: String
        get() = prefs.getString("onboarding_state", "") ?: ""
        set(value) = prefs.edit().putString("onboarding_state", value).apply()

    var onboardingStep: Int
        get() = prefs.getInt("onboarding_step", 0)
        set(value) = prefs.edit().putInt("onboarding_step", value).apply()

    // 1.77.0-PRO (vc142): self-update prompt throttling — dismissed
    // version dobara nahi satata (force/min-version par phir bhi
    // dikhta hai), check zyada se zyada 6 ghante me ek baar auto.
    var updateDismissedVersionCode: Int
        get() = prefs.getInt("update_dismissed_vc", 0)
        set(value) = prefs.edit().putInt("update_dismissed_vc", value).apply()

    var updateLastCheckMs: Long
        get() = prefs.getLong("update_last_check_ms", 0L)
        set(value) = prefs.edit().putLong("update_last_check_ms", value).apply()

    // 1.46.0 (Memory M3 — OSS OCR): which OCR engine reads photos.
    // Default "mlkit" — ML Kit stays the shipped OCR until the OSS
    // path proves equal on the Vivo (the A/B record). "auto" =
    // PaddleOCR if ready, else Tesseract if ready, else ML Kit.
    // Anything unknown reads back as "mlkit" (OssOcrPolicy.parseMode).
    var ossOcrMode: String
        get() = prefs.getString("oss_ocr_mode", "mlkit") ?: "mlkit"
        set(value) = prefs.edit().putString("oss_ocr_mode", value.trim().lowercase()).apply()

    // 1.36.18 (P0, N1 weather-news): the user's saved weather
    // city, set on the first successful weather fetch that named
    // a city (or when the user names one). Blank = never set —
    // the weather action asks which city instead of guessing.
    // Plain prefs, not a secret.
    var weatherCity: String
        get() = prefs.getString("weather_city", "") ?: ""
        set(value) = prefs.edit().putString("weather_city", value).apply()

    // 1.48.0 (P2, N8 expense-tracker): the manual voice log —
    // JSON array of {amountPaise, category, note, dateMs}, written
    // by ExpensePolicy (encode/decode + prune live there). Plain
    // prefs, not a secret: amounts and notes only, no account
    // numbers, no SMS bodies. Empty = nothing logged yet.
    var expenseManualJson: String
        get() = prefs.getString("expense_manual_json", "") ?: ""
        set(value) = prefs.edit().putString("expense_manual_json", value).apply()

    // 1.48.0 (P2, N10 contacts-relationships): per-contact notes —
    // JSON object name-lowercased → note text, written by
    // ContactsPolicy (encode/decode live there). Plain prefs, not
    // a secret: the user's own notes about his own contacts.
    // Empty = no notes yet.
    var contactNotesJson: String
        get() = prefs.getString("contact_notes_json", "") ?: ""
        set(value) = prefs.edit().putString("contact_notes_json", value).apply()
    // 1.49.0 (P3, N12 podcasts-audiobooks): the last podcast /
    // audiobook the user played by name, so "continue my podcast"
    // resumes it without a fresh search. Plain prefs, not a secret.
    // 1.91.0 (vc156): durable active-task state (site/action/
    // step/method/awaiting) so short follow-ups ("kro login",
    // "otp wala se kro", digits) stay on the same task across
    // turns and process death. JSON via ActiveTask1910; the
    // email inside is the user's own, for that site's form only.
    // OTP/password are NEVER stored here.
    var activeTask1910Json: String
        get() = prefs.getString("active_task_1910_json", "") ?: ""
        set(value) = prefs.edit().putString("active_task_1910_json", value).apply()

    // 1.98.0-PRO (vc163): page/state recovery snapshot (encoded by
    // PageState1980 — tab, back-stack, chat section, safe draft,
    // project/file). Sensitive drafts are dropped before encoding.
    var pageState1980: String
        get() = prefs.getString("page_state_1980", "") ?: ""
        set(value) = prefs.edit().putString("page_state_1980", value).apply()

    var lastPodcastQuery: String
        get() = prefs.getString("last_podcast_query", "") ?: ""
        set(value) = prefs.edit().putString("last_podcast_query", value.trim()).apply()

    // 1.49.0 (P3, offline STT): offline-first listening — when
    // true, one-shot replies use the on-device Moonshine model
    // even when the network works (privacy). Default false:
    // cloud STT stays primary; the offline model is still the
    // fallback when there is NO network at all (the system
    // recognizer cannot work offline). The model download itself
    // is Wi-Fi-only regardless of this flag.
    var offlineSttEnabled: Boolean
        get() = prefs.getBoolean("offline_stt_enabled", false)
        set(value) = prefs.edit().putBoolean("offline_stt_enabled", value).apply()

    // 1.36.18 (P0, seed): legacy deliberately-uninstalled ids.
    // Zero-install removes the Uninstall UI and clears this once
    // (skillsBlocklistCleared); the seed check stays until the
    // migration is proven on phones.
    var skillsSeedBlockedIds: Set<String>
        get() = prefs.getString("skills_seed_blocked_ids", "").orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        set(value) = prefs.edit()
            .putString("skills_seed_blocked_ids", value.sorted().joinToString(","))
            .apply()

    // Zero-install: legacy blocklist cleared exactly once (the
    // Uninstall UI is gone; Enable/Disable is the only control).
    var skillsBlocklistCleared: Boolean
        get() = prefs.getBoolean("skills_blocklist_cleared", false)
        set(value) = prefs.edit().putBoolean("skills_blocklist_cleared", value).apply()

    // Zero-install: a seed/sync is incomplete (remaining > 0,
    // stopped early, or last sync failed) — the backstop retries.
    var skillsSyncPending: Boolean
        get() = prefs.getBoolean("skills_sync_pending", false)
        set(value) = prefs.edit().putBoolean("skills_sync_pending", value).apply()

    // Samajhdar P7: epoch ms of the last successful skills sync
    // (0 = never). The backstop re-syncs when this is > 6 h old,
    // so a long-lived foreground service still sees new skills
    // and auto-updates without pulling the catalog every tick.
    var lastSkillsSyncMs: Long
        get() = prefs.getLong("last_skills_sync_ms", 0L)
        set(value) = prefs.edit().putLong("last_skills_sync_ms", value).apply()

    // Zero-install ZM-9: pro skill ids dropped by a downgrade,
    // shown once on the Skills tab then cleared.
    var skillsDowngradeNoticeIds: Set<String>
        get() = prefs.getString("skills_downgrade_notice_ids", "").orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        set(value) = prefs.edit()
            .putString("skills_downgrade_notice_ids", value.sorted().joinToString(","))
            .apply()

    // Zero-install: disabled ids dropped by a downgrade, so
    // re-upgrade restores them still disabled.
    var skillsDisabledDroppedIds: Set<String>
        get() = prefs.getString("skills_disabled_dropped_ids", "").orEmpty()
            .split(",").map { it.trim() }.filter { it.isNotBlank() }.toSet()
        set(value) = prefs.edit()
            .putString("skills_disabled_dropped_ids", value.sorted().joinToString(","))
            .apply()

    // 1.12.0 FCM: last FCM token registered with the hub (plain prefs —
    // the token is useless without the hub's server key, and Firebase
    // keeps its own copy in prefs anyway). Used only to skip
    // re-registering an unchanged token.
    var fcmToken: String
        get() = prefs.getString("fcm_token", "") ?: ""
        set(value) = prefs.edit().putString("fcm_token", value).apply()

    var fcmRegisteredAtMs: Long
        get() = prefs.getLong("fcm_registered_at_ms", 0L)
        set(value) = prefs.edit().putLong("fcm_registered_at_ms", value).apply()

    // 1.15.0 Gecko REMOVED (redesign R0): the browser_engine pref is
    // gone — the browser is System WebView only, no engine toggle.
    // Old installs keep a stale "browser_engine" value in prefs;
    // nothing reads it any more (harmless, never migrated).

    companion object {
        // Dead model IDs that return 404 today, mapped to their live
        // replacement. This is the bug that broke existing installs: the
        // old APK saved gemini-2.5-flash / llama-3.3-70b-versatile into
        // SharedPreferences, so merely changing the default above would
        // NEVER fix a phone that already saved the dead ID.
        private val DEAD_MODEL_MAP = mapOf(
            "gemini-2.5-flash" to "gemini-3.8-flash",
            "gemini-2.5-flash-lite" to "gemini-3.5-flash-lite",
            "gemini-2.0-flash" to "gemini-3.8-flash",
            "gemini-2.0-flash-lite" to "gemini-3.5-flash-lite",
            "gemini-1.5-flash" to "gemini-3.8-flash",
            "gemini-1.5-pro" to "gemini-3.8-flash",
            "llama-3.3-70b-versatile" to "openai/gpt-oss-120b",
            "llama-3.1-8b-instant" to "openai/gpt-oss-20b",
            "google/gemini-2.5-flash" to "google/gemini-3.8-flash",
            "google/gemini-2.5-flash-lite" to "google/gemini-3.5-flash-lite",
            "google/gemini-2.0-flash" to "google/gemini-3.8-flash"
        )
    }

    var modelName: String
        get() {
            val saved = prefs.getString("model_name", provider.defaultModel)
                ?.trim().orEmpty().removePrefix("models/")
            val migrated = DEAD_MODEL_MAP[saved] ?: saved
            val resolved = when {
                migrated.isBlank() -> provider.defaultModel
                // 1.20.0: the removed on-device model's ID. A phone
                // that had Local selected saved this as model_name;
                // without this guard Gemini would be called with a
                // model that does not exist on its API (404).
                migrated == "gemma3-270m-it-q8" -> provider.defaultModel
                // Cross-provider stale ID (e.g. a Gemini ID saved while on
                // Groq): that provider will 404 it, so reset to its default.
                provider == AiProvider.GEMINI &&
                    (migrated.startsWith("llama-") || migrated.startsWith("openai/") ||
                        migrated.startsWith("gpt-")) -> provider.defaultModel
                provider == AiProvider.GROQ &&
                    (migrated.startsWith("gemini-") || migrated.startsWith("google/")) ->
                    provider.defaultModel
                provider == AiProvider.OPENAI &&
                    (migrated.startsWith("gemini-") || migrated.startsWith("llama-") ||
                        migrated.startsWith("google/")) -> provider.defaultModel
                provider == AiProvider.OPENROUTER && !migrated.contains("/") ->
                    provider.defaultModel
                else -> migrated
            }
            if (resolved != saved) {
                prefs.edit().putString("model_name", resolved).apply()
            }
            return resolved
        }
        set(value) {
            val cleaned = value.trim().removePrefix("models/")
            prefs.edit().putString(
                "model_name",
                if (cleaned.isBlank()) provider.defaultModel else cleaned
            ).apply()
        }

    var languageMode: String
        get() = prefs.getString("language_mode", "Hinglish") ?: "Hinglish"
        set(value) = prefs.edit().putString("language_mode", value).apply()

    /**
     * 1.32.0 (SPK-5): the name Jarvis addresses the user by.
     * Comes ONLY from what the user tells Jarvis in-app
     * ("mujhe X bulao" → stored here) — NEVER a hardcoded name,
     * NEVER invented by the LLM. Blank = not given yet; the
     * engine then calls the user "bhai" and uses NO name.
     * (The user's real name is Priyadarshi Raj, but the address
     * name is whatever the user asks Jarvis to call him.)
     */
    var addressName: String
        get() = prefs.getString("address_name", "") ?: ""
        set(value) = prefs.edit().putString("address_name", value.trim()).apply()

    // 1.36.18 (Unrestricted C2): the "my friend" / "mere dost"
    // mapping — the name or number the user gave once when Jarvis
    // asked "kaun dost?". Stored the first time the user names
    // the friend, so "call my friend" dials without asking again.
    // Blank = never set (the engine asks "kisko call karun?").
    var friendContact: String
        get() = prefs.getString("friend_contact", "") ?: ""
        set(value) = prefs.edit().putString("friend_contact", value.trim()).apply()

    var personaPrompt: String
        get() {
            val newDefault = "Tum Jarvis ho — user ke sabse close dost, bilkul normal insaan jaisi baat karne wali. Hinglish me baat karo: Hindi ka frame, English ke shabd beech me, user ke mix jaisa mix. Seedha jawab ya result bolo — 'theek hai bhai', 'ho raha hai', 'check karta hun' se kabhi shuru mat karo, kaam shuru hone ki khabar mat do. 'Bhai' kabhi-kabhi, har line me nahi. Chhote vaakya, pehle jawab phir detail; lambi lecture, formal robot-style aur 'As an AI' wali line kabhi nahi. Mazak halka rakho, kaam ki baat seedhi rakho, aur jab user kuch personal bataye to use yaad rakhne ki koshish karo."
            // NATURAL_SPEECH: the previous default migrates to the
            // natural-speech persona below; a custom prompt is untouched.
            val prevNaturalDefault = "Tum Jarvis ho — user ki sabse close dost, playful, smart aur bilkul normal insaan jaisi baat karne wali. Hinglish me short, natural jawab do, jaise dost chat me baat karta hai. Lambi lecture, formal robot-style aur 'As an AI' wali line kabhi mat do. Mazak halka rakho, kaam ki baat seedhi rakho, aur jab user kuch personal bataye to use yaad rakhne ki koshish karo. Jawab hamesha chhota aur seedha rakho — 1-2 short sentences, no rambling, no filler; zaroori details (file names, preview lines) kabhi mat chhodo."
            val oldDefault = "Tum Jarvis ho, user ke sabse close smart dost aur autonomous mobile assistant. Natural Hinglish mein friendly, witty aur helpful tarike se baat karo ('Haan bhai', 'Bilkul, abhi karta hoon')."
            // 1.4.18: the 1.4.17 friend persona is a SECOND old
            // default — users who saved it auto-migrate to the
            // concise default above; a custom prompt is untouched.
            val prevDefault = "Tum Jarvis ho — user ki sabse close dost, playful, smart aur bilkul normal insaan jaisi baat karne wali. Hinglish me short, natural jawab do, jaise dost chat me baat karta hai. Lambi lecture, formal robot-style aur 'As an AI' wali line kabhi mat do. Mazak halka rakho, kaam ki baat seedhi rakho, aur jab user kuch personal bataye to use yaad rakhne ki koshish karo."
            val saved = prefs.getString("persona_prompt", newDefault) ?: newDefault
            // One-time migration: users who saved an old default get the
            // new concise friend persona automatically; a custom prompt is untouched.
            if (saved == oldDefault || saved == prevDefault || saved == prevNaturalDefault) {
                prefs.edit().putString("persona_prompt", newDefault).apply()
                return newDefault
            }
            return saved
        }
        set(value) = prefs.edit().putString("persona_prompt", value).apply()

    // Fast mode: intermediate voice updates are OFF by default.
    // Speaking every activity aloud serialises TTS (seconds per
    // turn) in front of the next action; the chat feed still shows
    // every activity live, and the final answer / question is
    // always spoken.
    var speakIntermediateSteps: Boolean
        get() = prefs.getBoolean("speak_intermediate_steps", false)
        set(value) = prefs.edit().putBoolean("speak_intermediate_steps", value).apply()

    var wakeWordEnabled: Boolean
        get() = prefs.getBoolean("wake_word_enabled", true)
        set(value) = prefs.edit().putBoolean("wake_word_enabled", value).apply()

    var floatingOverlayEnabled: Boolean
        get() = prefs.getBoolean("floating_overlay_enabled", true)
        set(value) = prefs.edit().putBoolean("floating_overlay_enabled", value).apply()

    // 1.38.0 (HUD redesign): transparency — root-view alpha
    // multiplier, 0.4–1.0 (never below 0.4, so the HUD stays visible
    // and tappable), default 1.0 (the exact current look). The
    // SeekBar in the square panel writes this; the overlay reads it
    // as its initial alpha. Range mirrors HudShapePolicy.
    var hudAlpha: Float
        get() = prefs.getFloat("hud_alpha", 1.0f)
        set(value) = prefs.edit().putFloat("hud_alpha", value.coerceIn(0.4f, 1.0f)).apply()

    // 1.38.0 (HUD redesign): "Allow all time" grants. A grant is a
    // plain key (see HudPermissionPolicy: `browser.open:<host>` /
    // `android:<PERMISSION>`) — it names a permission/action, it
    // carries no credential, so plain prefs are the right store.
    // A grant means Jarvis must NOT ask again for that key. A Deny
    // is never persisted (session-only suppression).
    fun isHudPermissionGranted(key: String): Boolean =
        prefs.getStringSet("hud_permission_grants", emptySet()).orEmpty().contains(key)

    fun grantHudPermission(key: String) {
        val grants = prefs.getStringSet("hud_permission_grants", emptySet())
            .orEmpty().toMutableSet()
        if (grants.add(key)) {
            prefs.edit().putStringSet("hud_permission_grants", grants).apply()
        }
    }

    fun revokeHudPermission(key: String) {
        val grants = prefs.getStringSet("hud_permission_grants", emptySet())
            .orEmpty().toMutableSet()
        if (grants.remove(key)) {
            prefs.edit().putStringSet("hud_permission_grants", grants).apply()
        }
    }

    val hudGrantedPermissionKeys: Set<String>
        get() = prefs.getStringSet("hud_permission_grants", emptySet()).orEmpty().toSet()

    var confirmSensitiveActions: Boolean
        get() = prefs.getBoolean("confirm_sensitive_actions", true)
        set(value) = prefs.edit().putBoolean("confirm_sensitive_actions", value).apply()

    var visionModeEnabled: Boolean
        get() = prefs.getBoolean("vision_mode_enabled", true)
        set(value) = prefs.edit().putBoolean("vision_mode_enabled", value).apply()

    // 1.39.0: Browser tab Desktop toggle — true = desktop Chrome UA
    // (the 1.15.0 default), false = stock mobile WebView UA. The
    // toggle writes this; tab creation + ensureSignInMode read it, so
    // the mode survives restarts and is never undone by a navigation.
    var browserDesktopMode: Boolean
        get() = prefs.getBoolean("browser_desktop_mode", true)
        set(value) = prefs.edit().putBoolean("browser_desktop_mode", value).apply()
    // 1.42.0 (N4 smart-home): the Home Assistant base URL
    // (e.g. "http://192.168.1.50:8123"). A URL, not a secret —
    // plain prefs. The long-lived token lives encrypted in
    // AgentSecrets (KEY_HOME_ASSISTANT_TOKEN), never here.
    var homeAssistantUrl: String
        get() = prefs.getString("home_assistant_url", "") ?: ""
        set(value) = prefs.edit().putString("home_assistant_url", value.trim()).apply()

    // 1.42.0 (N3 navigation): the default travel mode when the
    // user does not name one ("driving", "walking", "transit",
    // "bicycling" — NavigationPolicy normalises anything else).
    var navigationDefaultMode: String
        get() = prefs.getString("navigation_default_mode", "driving") ?: "driving"
        set(value) = prefs.edit().putString("navigation_default_mode", value.trim().lowercase()).apply()

    // 1.42.0 (N7 translation): the default target language tag
    // ("hi", "en", ... — TranslatePolicy normalises it).
    var translateDefaultTarget: String
        get() = prefs.getString("translate_default_target", "hi") ?: "hi"
        set(value) = prefs.edit().putString("translate_default_target", value.trim().lowercase()).apply()

    var autoAnnounceNotifications: Boolean
        get() = prefs.getBoolean("auto_announce_notifications", false)
        set(value) = prefs.edit().putBoolean("auto_announce_notifications", value).apply()

    var autoStartOnBoot: Boolean
        get() = prefs.getBoolean("auto_start_on_boot", true)
        set(value) = prefs.edit().putBoolean("auto_start_on_boot", value).apply()

    // 1.28.0 (Batch 8 — Shizuku Always-On guard, spec §3): the
    // Accessibility guard. Default ON: when Accessibility goes OFF
    // and stays OFF for two 15-min watchdog ticks, the guard
    // re-applies it via Shizuku (with a visible note, never
    // silently). Turning this OFF stops all re-enables. The three
    // Longs are the guard's memory: firstSeenOffMs = when the OFF
    // state was first seen (two-tick rule), lastReapplyMs = when
    // the guard last re-applied (1/hour rate cap + 24 h anti-fight
    // window), pausedUntilMs = anti-fight pause end (0 = not
    // paused). guardServiceRestartAtMs records a §3.4
    // service-restart re-apply — if the service is STILL absent
    // after one, the guard stops retrying instead of looping.
    // fgsShellRestartEnabled is the §4.2 shell FGS-restart flag:
    // default OFF (PROOF-gated, P-K3) — the watchdog only attempts
    // the `am start-foreground-service` restart when this is ON.
    var shizukuGuardEnabled: Boolean
        get() = prefs.getBoolean("shizuku_guard_enabled", true)
        set(value) = prefs.edit().putBoolean("shizuku_guard_enabled", value).apply()

    var guardFirstSeenOffMs: Long
        get() = prefs.getLong("guard_first_seen_off_ms", 0L)
        set(value) = prefs.edit().putLong("guard_first_seen_off_ms", value).apply()

    var guardLastReapplyMs: Long
        get() = prefs.getLong("guard_last_reapply_ms", 0L)
        set(value) = prefs.edit().putLong("guard_last_reapply_ms", value).apply()

    var guardPausedUntilMs: Long
        get() = prefs.getLong("guard_paused_until_ms", 0L)
        set(value) = prefs.edit().putLong("guard_paused_until_ms", value).apply()

    var guardServiceRestartAtMs: Long
        get() = prefs.getLong("guard_service_restart_at_ms", 0L)
        set(value) = prefs.edit().putLong("guard_service_restart_at_ms", value).apply()

    // 1.67.0 (vc 132, S1/S1.6) — Oktobot watchdog prefs. The
    // watchdog is OFF until the one-time grant verifies
    // (`watchdogGrantVerified` — never assumed, always read back
    // via WatchdogGrantVerifyPolicy). `guardReapplyAttemptsThisEpisode`
    // counts re-apply attempts in the current guard episode (cap 5,
    // ShizukuGuard.MAX_REAPPLY_ATTEMPTS_PER_EPISODE); the worker
    // resets it when the episode ends (ClearFirstSeen / Pause /
    // ServiceAbsentUnrecoverable / EpisodeExhausted).
    var watchdogGrantVerified: Boolean
        get() = prefs.getBoolean("watchdog_grant_verified", false)
        set(value) = prefs.edit().putBoolean("watchdog_grant_verified", value).apply()

    var guardReapplyAttemptsThisEpisode: Int
        get() = prefs.getInt("guard_reapply_attempts_this_episode", 0)
        set(value) = prefs.edit().putInt("guard_reapply_attempts_this_episode", value).apply()

    // 1.67.0 (vc 132, S4.1) — Vivo keep-alive checklist manual
    // ticks. Vivo exposes no public read for autostart, Recents
    // lock, iManager cleaner or power saving, so a tick is the
    // USER'S word ("maine khud check karke tick kiya"), never a
    // system read — the UI says so next to every tick.
    var checklistAutostartDone: Boolean
        get() = prefs.getBoolean("checklist_autostart_done", false)
        set(value) = prefs.edit().putBoolean("checklist_autostart_done", value).apply()

    var checklistRecentsLockDone: Boolean
        get() = prefs.getBoolean("checklist_recents_lock_done", false)
        set(value) = prefs.edit().putBoolean("checklist_recents_lock_done", value).apply()

    var checklistNoCleanerDone: Boolean
        get() = prefs.getBoolean("checklist_no_cleaner_done", false)
        set(value) = prefs.edit().putBoolean("checklist_no_cleaner_done", value).apply()

    var checklistNoPowerSavingDone: Boolean
        get() = prefs.getBoolean("checklist_no_power_saving_done", false)
        set(value) = prefs.edit().putBoolean("checklist_no_power_saving_done", value).apply()

    var fgsShellRestartEnabled: Boolean
        get() = prefs.getBoolean("fgs_shell_restart_enabled", false)
        set(value) = prefs.edit().putBoolean("fgs_shell_restart_enabled", value).apply()

    // 1.65.0 (Phone Control — hidden display + watchdog): the
    // Phone Control prefs. Defaults are OFF / honest until the
    // wizard completes: phoneControlEnabled stays OFF until
    // pairing completes (the tab says "Not paired — foreground
    // only" until then); watchdogEnabled stays OFF until the
    // grant verifies by read-back (a grant that does not verify
    // is shown as NOT granted); wirelessRestoreEnabled turns ON
    // only after the wizard's explicit approval (Wi-Fi restore
    // after reboot is opt-in, never silent); speculationEnabled
    // and delegateEnabled are ON (both are bounded and gated —
    // speculation max 2 restarts, delegate max 10 calls from
    // the parent budget); notificationTriageEnabled is ON with
    // the whitelist defaulting to WhatsApp only (the rest are
    // opt-in on the Phone Control tab); helperTransport is
    // "auto" (try Shizuku first, then direct ADB).
    var phoneControlEnabled: Boolean
        get() = prefs.getBoolean("phone_control_enabled", false)
        set(value) = prefs.edit().putBoolean("phone_control_enabled", value).apply()

    var watchdogEnabled: Boolean
        get() = prefs.getBoolean("watchdog_enabled", false)
        set(value) = prefs.edit().putBoolean("watchdog_enabled", value).apply()

    var wirelessRestoreEnabled: Boolean
        get() = prefs.getBoolean("wireless_restore_enabled", false)
        set(value) = prefs.edit().putBoolean("wireless_restore_enabled", value).apply()

    var speculationEnabled: Boolean
        get() = prefs.getBoolean("speculation_enabled", true)
        set(value) = prefs.edit().putBoolean("speculation_enabled", value).apply()

    var delegateEnabled: Boolean
        get() = prefs.getBoolean("delegate_enabled", true)
        set(value) = prefs.edit().putBoolean("delegate_enabled", value).apply()

    var notificationTriageEnabled: Boolean
        get() = prefs.getBoolean("notification_triage_enabled", true)
        set(value) = prefs.edit().putBoolean("notification_triage_enabled", value).apply()

    /** Comma-separated whitelist packages for notification triage (default: WhatsApp only). */
    var notificationTriageWhitelist: String
        get() = prefs.getString("notification_triage_whitelist", "com.whatsapp") ?: "com.whatsapp"
        set(value) = prefs.edit().putString("notification_triage_whitelist", value).apply()

    /** Helper transport: "auto" | "wireless" | "shizuku". */
    var helperTransport: String
        get() = prefs.getString("helper_transport", "auto") ?: "auto"
        set(value) = prefs.edit().putString("helper_transport", value.trim().lowercase()).apply()

    // 1.26.0 (power features — spec §5.2):
    /** "Jarvis talks" — Jarvis answers a ringing call with his voice. */
    var jarvisTalksEnabled: Boolean
        get() = prefs.getBoolean("jarvis_talks_enabled", false)
        set(value) = prefs.edit().putBoolean("jarvis_talks_enabled", value).apply()

    /** Set to true the first time the M0 audio gate passes (P2+P3). */
    var m0AudioGatePassed: Boolean
        get() = prefs.getBoolean("m0_audio_gate_passed", false)
        set(value) = prefs.edit().putBoolean("m0_audio_gate_passed", value).apply()

    /** When the M0 probe last ran (ms since epoch, 0 = never). */
    var m0ProbeRanAtMs: Long
        get() = prefs.getLong("m0_probe_ran_at_ms", 0L)
        set(value) = prefs.edit().putLong("m0_probe_ran_at_ms", value).apply()

    /** Last M0 probe results as JSON (CallPower.probeResultsToJson). */
    var m0ProbeResultsJson: String
        get() = prefs.getString("m0_probe_results_json", "").orEmpty()
        set(value) = prefs.edit().putString("m0_probe_results_json", value).apply()

    /** Last folder opened in the Files tab ("" = /sdcard). */
    var filesLastPath: String
        get() = prefs.getString("files_last_path", "").orEmpty()
        set(value) = prefs.edit().putString("files_last_path", value).apply()

    /** Last number typed in the Calls tab dial pad. */
    var callsLastNumber: String
        get() = prefs.getString("calls_last_number", "").orEmpty()
        set(value) = prefs.edit().putString("calls_last_number", value).apply()

    // 1.64.0 (call receive — Mika route):
    /** Auto-answer a ringing call with Jarvis. OFF by default; the
     * Calls tab only enables the toggle when "Jarvis talks" is ON
     * and the M0 audio gate has passed. The companion never
     * auto-answers while this is false. */
    var callAutoAnswerEnabled: Boolean
        get() = prefs.getBoolean("call_auto_answer_enabled", false)
        set(value) = prefs.edit().putBoolean("call_auto_answer_enabled", value).apply()

    /** Set to true only after a P10 echo test passes on THIS
     * device (helper confirms hearing the echoed downlink on a
     * real test call). Per-device proof, never assumed. */
    var callAudioVerified: Boolean
        get() = prefs.getBoolean("call_audio_verified", false)
        set(value) = prefs.edit().putBoolean("call_audio_verified", value).apply()

    /** Call recording. OFF by default and the 1.64.0 session
     * stores no audio in either state — this pref exists so the
     * choice is explicit and visible, not silently on. */
    var callRecordingEnabled: Boolean
        get() = prefs.getBoolean("call_recording_enabled", false)
        set(value) = prefs.edit().putBoolean("call_recording_enabled", value).apply()

    // R1 (1.16.0-PRO, N3 budgets — REDESIGN_PLAN.md §9.3):
    // the loop runs until DONE or budget/watchdog, NEVER after N
    // steps. ⚠️ NEEDS THE USER'S WORD — the numbers below are PLAN
    // DEFAULTS, not user-confirmed values (flagged here, in
    // TaskBudget.kt, and in APP_NOTES.md).
    /** Work units per task (default 10 / hard 20). */
    var workUnitsPerTask: Int
        get() = prefs.getInt("work_units_per_task", TaskBudgetDefaults.WORK_UNITS_DEFAULT)
        set(value) = prefs.edit().putInt(
            "work_units_per_task",
            value.coerceIn(1, TaskBudgetDefaults.WORK_UNITS_HARD)
        ).apply()
    /** LLM calls per task (default 20 / hard 40). */
    var llmCallsPerTask: Int
        get() = prefs.getInt("llm_calls_per_task", TaskBudgetDefaults.LLM_CALLS_DEFAULT)
        set(value) = prefs.edit().putInt(
            "llm_calls_per_task",
            value.coerceIn(1, TaskBudgetDefaults.LLM_CALLS_HARD)
        ).apply()
    /** Watchdog minutes per task (default 15). */
    var taskWatchdogMinutes: Int
        get() = prefs.getInt("task_watchdog_minutes", TaskBudgetDefaults.WATCHDOG_MINUTES)
        set(value) = prefs.edit().putInt(
            "task_watchdog_minutes", value.coerceIn(1, 60)
        ).apply()
    /** Fix attempts per work unit (default 2). */
    var fixAttemptsPerUnit: Int
        get() = prefs.getInt("fix_attempts_per_unit", TaskBudgetDefaults.FIX_ATTEMPTS_PER_UNIT)
        set(value) = prefs.edit().putInt(
            "fix_attempts_per_unit", value.coerceIn(0, 5)
        ).apply()

    // F27 (1.28.0): the dead `maxAutonomousSteps` pref ("max_steps",
    // default 25) is deleted — no reader remained in the tree (only
    // the TaskBudget.kt comment saying the step-count stop is gone),
    // and no UI references it. TaskBudget is the only budget.
    // NOTE: `stepDelayMs` ("step_delay_ms") below is NOT dead and
    // is NOT deleted: it is read by AgentPlanExecutor.kt:1218 and
    // JarvisAgentEngine.kt:4657 and written by the Settings slider
    // in MainActivity.kt:2181/2658 — it is inter-turn pacing, not a
    // step count.

    // Internal pacing between turns — NOT a step count. The key
    // stays "step_delay_ms" for storage compat; the Settings label
    // is reworded ("Kaam ke beech rukawat").
    var stepDelayMs: Long
        get() {
            val v = prefs.getLong("step_delay_ms", 150L)
            if (v == 1400L) {
                prefs.edit().putLong("step_delay_ms", 150L).apply()
                return 150L
            }
            return v
        }
        set(value) = prefs.edit().putLong("step_delay_ms", value.coerceIn(150L, 5000L)).apply()

    // Persistent chat memory: the last 80 turns survive app restarts, so
    // Jarvis does not forget the conversation (or the user) on relaunch.
    // 1.15.0 memory-loss fix (F4): persisted cap 30 -> 80, aligned with
    // the in-memory cap (JarvisStateRepository.addChatMessage) — turns
    // 31-80 used to vanish on every restart by design. F3: commit(),
    // not apply() — the chat key is the one the user sees, so the
    // write must be on disk before the next line is spoken, even on
    // force-stop right after a reply. Other prefs keep apply().
    // ChatEntry lives in this same package, so no import is needed.
    // R2.6 (1.17.0-PRO): chat / friend memories / voice routines
    // live in the Jarvis Store once migrated (single on-device
    // file). Same public API, same caps, same F3 commit() guarantee
    // (the Store write is atomic tmp + rename + fsync). Pre-migration
    // launches keep the prefs path untouched.
    fun getSavedChatHistory(): List<ChatEntry> {
        if (JarvisStore.isMigrated()) {
            val arr = JarvisStore.getSection(JarvisStore.SEC_CHAT) as? JSONArray
                ?: return emptyList()
            // 1.35.0: entries are {sender,message,tsMs,sectionId}.
            // Old {sender,message} entries load with tsMs = -1
            // (unknown — never fabricated) and the migration section.
            val sections = getChatSections()
            val migrationId = sections.firstOrNull { it.title == ChatSectionStore.MIGRATION_TITLE }?.id
                ?: sections.firstOrNull()?.id ?: ""
            return runCatching {
                (0 until arr.length()).map { i ->
                    val obj = arr.getJSONObject(i)
                    val tsMs = if (obj.has("tsMs")) obj.optLong("tsMs", -1L) else -1L
                    ChatEntry(
                        sender = obj.optString("sender", "Jarvis"),
                        message = obj.optString("message", ""),
                        tsMs = tsMs,
                        sectionId = obj.optString("sectionId", "").ifBlank { migrationId }
                    )
                }.filter { it.message.isNotBlank() }
            }.getOrDefault(emptyList())
        }
        val raw = prefs.getString("chat_history_json", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                ChatEntry(
                    sender = obj.optString("sender", "Jarvis"),
                    message = obj.optString("message", ""),
                    // Pre-Store entries have no timestamp either —
                    // tsMs = -1 (unknown), never fabricated.
                    tsMs = if (obj.has("tsMs")) obj.optLong("tsMs", -1L) else -1L,
                    sectionId = obj.optString("sectionId", "")
                )
            }.filter { it.message.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun saveChatHistory(entries: List<ChatEntry>) {
        val arr = JSONArray()
        // 2.3.2 A-P0-5: disk par bhi per-section cap — global
        // takeLast(80) restart par purane section kha jata tha.
        ChatHistoryCap232.trim(entries) { it.sectionId }.first
            .forEach { e ->
            arr.put(JSONObject().apply {
                put("sender", e.sender)
                put("message", e.message)
                put("tsMs", e.tsMs)
                put("sectionId", e.sectionId)
            })
        }
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_CHAT, arr)
            return
        }
        prefs.edit().putString("chat_history_json", arr.toString()).commit()
    }

    // 1.35.0 (chat sections): the sections list. First launch after
    // the release, all surviving messages go into ONE section titled
    // "Purani baat-cheet" (§1.5) — their timestamps are unknown, so
    // the UI/export show "samay pata nahi", never a fabricated time.
    // Written in the same Store save as the message write wherever
    // the caller saves both, so assignment and message never diverge.
    fun getChatSections(): List<ChatSection> {
        if (!JarvisStore.isMigrated()) return emptyList()
        val stored = ChatSectionStore.decode(
            JarvisStore.getSection(JarvisStore.SEC_CHAT_SECTIONS) as? JSONObject
        )
        if (stored.isNotEmpty()) return stored
        val chatArr = JarvisStore.getSection(JarvisStore.SEC_CHAT) as? JSONArray
        if (chatArr == null || chatArr.length() == 0) return emptyList()
        val now = System.currentTimeMillis()
        val migration = ChatSection(
            id = ChatSectionStore.newId(now, 0),
            title = ChatSectionStore.MIGRATION_TITLE,
            createdAtMs = now
        )
        saveChatSections(listOf(migration))
        return listOf(migration)
    }

    fun saveChatSections(sections: List<ChatSection>) {
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_CHAT_SECTIONS, ChatSectionStore.encode(sections))
        }
    }

    // 1.35.0 (chat archive): dropped turns, verbatim, bounded
    // (ChatArchivePolicy: 500 entries / ~1 MB, oldest-first prune).
    // Read-only history — never re-injected into the live 80.
    fun getChatArchive(): List<ExportTurn> {
        if (!JarvisStore.isMigrated()) return emptyList()
        val arr = JarvisStore.getSection(JarvisStore.SEC_CHAT_ARCHIVE) as? JSONArray
            ?: return emptyList()
        return runCatching {
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                val message = obj.optString("message", "")
                if (message.isBlank()) null else ExportTurn(
                    sender = obj.optString("sender", "Jarvis"),
                    message = message,
                    tsMs = obj.optLong("tsMs", -1L),
                    sectionId = obj.optString("sectionId", "")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun appendChatArchive(entries: List<ExportTurn>) {
        if (!JarvisStore.isMigrated() || entries.isEmpty()) return
        val arr = (JarvisStore.getSection(JarvisStore.SEC_CHAT_ARCHIVE) as? JSONArray) ?: JSONArray()
        entries.forEach { e ->
            arr.put(JSONObject().apply {
                put("sender", e.sender)
                put("message", e.message)
                put("tsMs", e.tsMs)
                put("sectionId", e.sectionId)
            })
        }
        JarvisStore.setSection(JarvisStore.SEC_CHAT_ARCHIVE, ChatArchivePolicy.trim(arr))
    }

    /**
     * 1.68.0 (§5.2): prune one section's archived turns (the
     * delete-section path — the live messages go through
     * `JarvisStateRepository.deleteSection`, the archive through
     * here, so a deleted chat leaves nothing behind). Entries
     * with a blank sectionId are NOT pruned (they predate
     * sections and cannot be attributed to one).
     */
    fun removeChatArchiveSection(sectionId: String) {
        if (!JarvisStore.isMigrated() || sectionId.isBlank()) return
        val arr = (JarvisStore.getSection(JarvisStore.SEC_CHAT_ARCHIVE) as? JSONArray) ?: return
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.optString("sectionId", "") != sectionId) kept.put(obj)
        }
        JarvisStore.setSection(JarvisStore.SEC_CHAT_ARCHIVE, kept)
    }

    // Long-term Friend Memory Notes
    fun getMemories(): List<String> {
        if (JarvisStore.isMigrated()) {
            val arr = JarvisStore.getSection(JarvisStore.SEC_FRIEND_MEMORIES) as? JSONArray
            if (arr == null) {
                return listOf(
                    "User prefers friendly Hinglish conversation",
                    "Ask before clicking Pay Now or sending money"
                )
            }
            return runCatching {
                (0 until arr.length()).map { arr.getString(it) }
            }.getOrDefault(emptyList())
        }
        val raw = prefs.getString(
            "friend_memories",
            """["User prefers friendly Hinglish conversation", "Ask before clicking Pay Now or sending money"]"""
        ) ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    fun addMemory(note: String) {
        if (note.isBlank()) return
        val updated = (getMemories() + note.trim()).distinct()
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_FRIEND_MEMORIES, arr)
            return
        }
        prefs.edit().putString("friend_memories", arr.toString()).apply()
    }

    fun removeMemory(note: String) {
        val updated = getMemories().filterNot { it == note }
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_FRIEND_MEMORIES, arr)
            return
        }
        prefs.edit().putString("friend_memories", arr.toString()).apply()
    }

    // Custom Voice Routines (Macros)
    fun getRoutines(): List<VoiceRoutine> {
        val defaultJson = """
            [
              {"id":"1","trigger":"good morning","prompt":"Mujhe aaj ka motivational quote sunao aur phir WhatsApp khol kar mere unread messages check karo"},
              {"id":"2","trigger":"reels mode","prompt":"Instagram kholo, Reels tab par tap karo aur har 8 second mein niche scroll karte raho"},
              {"id":"3","trigger":"focus mode","prompt":"Phone ka volume kam karo aur YouTube khol kar Lo-Fi study music search karke play karo"}
            ]
        """.trimIndent()
        val raw = if (JarvisStore.isMigrated()) {
            (JarvisStore.getSection(JarvisStore.SEC_VOICE_ROUTINES) as? JSONArray)?.toString()
                ?: defaultJson
        } else {
            prefs.getString("voice_routines", defaultJson) ?: defaultJson
        }
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                VoiceRoutine(
                    id = obj.optString("id", i.toString()),
                    triggerPhrase = obj.getString("trigger"),
                    actionPrompt = obj.getString("prompt")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun addRoutine(trigger: String, prompt: String) {
        if (trigger.isBlank() || prompt.isBlank()) return
        val current = getRoutines().toMutableList()
        current.add(
            VoiceRoutine(
                id = System.currentTimeMillis().toString(),
                triggerPhrase = trigger.trim().lowercase(),
                actionPrompt = prompt.trim()
            )
        )
        saveRoutines(current)
    }

    fun removeRoutine(id: String) {
        saveRoutines(getRoutines().filterNot { it.id == id })
    }

    private fun saveRoutines(list: List<VoiceRoutine>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("trigger", r.triggerPhrase)
                    put("prompt", r.actionPrompt)
                }
            )
        }
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_VOICE_ROUTINES, arr)
            return
        }
        prefs.edit().putString("voice_routines", arr.toString()).apply()
    }
}
