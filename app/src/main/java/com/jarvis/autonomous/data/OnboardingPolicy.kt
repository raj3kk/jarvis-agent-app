package com.jarvis.autonomous.data

/**
 * 1.77.0-PRO (vc142) — first-run onboarding policy (pure, unit-tested).
 *
 * CEO blocker 3: a new user alone could not set Jarvis up — no
 * checklist, unguided BYOK key entry, unsequenced permissions,
 * invisible model downloads, no starter suggestions, pairing failure
 * in jargon. This object is the single source for the checklist
 * shape, the show/skip decision, the permission groups with their
 * Hinglish wajah, and the pairing recovery wording. The Compose
 * screen (ui/OnboardingScreen.kt) only renders it.
 *
 * Migration rule (point 4): an install that already has any real
 * setup signal (paired, licence activated, or an API key saved) is an
 * EXISTING user — onboarding is marked complete silently and never
 * shown. Only a truly fresh install sees the checklist.
 */
object OnboardingPolicy {

    enum class Step(val id: String, val title: String) {
        WELCOME("welcome", "Jarvis me swagat hai"),
        LICENCE_PAIRING("licence_pairing", "Licence aur phone jodo"),
        BYOK_KEY("byok_key", "Apni Gemini key lagao"),
        PERMISSIONS("permissions", "Permissions — ek-ek karke"),
        MODEL_DOWNLOAD("model_download", "Yaad wala model"),
        STARTERS("starters", "Pehla kaam try karo")
    }

    val STEPS: List<Step> = Step.entries

    enum class Decision { SHOW, SKIP_EXISTING_USER, SKIP_DONE, SKIP_SKIPPED }

    /**
     * [state] is the persisted onboarding state: "" (never decided),
     * "in_progress", "skipped" or "completed". Existing-user signals
     * only matter while state is "" — once onboarding has started,
     * pairing/key progress inside it must not make it vanish.
     */
    fun decide(
        state: String,
        paired: Boolean,
        licenceActivated: Boolean,
        apiKeySaved: Boolean
    ): Decision = when (state) {
        "completed" -> Decision.SKIP_DONE
        "skipped" -> Decision.SKIP_SKIPPED
        "in_progress" -> Decision.SHOW
        else ->
            if (paired || licenceActivated || apiKeySaved) {
                Decision.SKIP_EXISTING_USER
            } else {
                Decision.SHOW
            }
    }

    /** Resume position clamped to the checklist; done steps stay done. */
    fun resumeStep(savedStep: Int): Int =
        savedStep.coerceIn(0, STEPS.lastIndex)

    fun progressLabel(stepIndex: Int): String =
        "Step ${stepIndex + 1} / ${STEPS.size} — ${STEPS[resumeStep(stepIndex)].title}"

    // ---- BYOK Gemini key guide (point 1) ----

    const val AI_STUDIO_APIKEY_URL = "https://aistudio.google.com/apikey"

    val BYOK_STEPS: List<String> = listOf(
        "Neeche wala button dabao — Google AI Studio khulega. Apne Google account se sign in karo.",
        "Wahan \"Create API key\" dabao. Key bante hi \"Copy\" dabao.",
        "Wapas Jarvis me aao aur key neeche wale box me paste karke \"Key save karo\" dabao.",
        "Ye key tumhari apni hai — Jarvis ka dimaag isi se chalta hai. Key sirf is phone par rehti hai, kisi ko bhejna mat."
    )

    /** Loose shape check only — Google decides validity, we never fake it. */
    fun looksLikeApiKey(raw: String): Boolean {
        val k = raw.trim()
        return k.length >= 20 && !k.contains(' ') && !k.contains('\n')
    }

    // ---- Privacy card (point 1) ----

    val PRIVACY_LINES: List<String> = listOf(
        "Tumhari baatein, documents aur passwords is phone par rehte hain — hub par personal details nahi jati.",
        "Jo kaam ka pattern Jarvis seekhta hai, usme naam, number, email jaisi personal jaankari pehle hata di jati hai.",
        "Paisa, OTP aur PIN hamesha tum khud doge — Jarvis kabhi payment nahi karta, OTP/PIN kabhi nahi mangta.",
        "Captcha aaye to tum khud solve karoge — Jarvis chupke se captcha nahi todta.",
        "Update hamesha purane version ke upar install hota hai — app uninstall mat karna, warna data chala jayega."
    )

    // ---- Starter suggestions (point 1) ----

    val STARTER_SUGGESTIONS: List<String> = listOf(
        "Aaj ka mausam batao",
        "Kal subah 7 baje ka reminder lagao",
        "Meri yaad me likho ki mera pasandeeda khana dal-chawal hai",
        "Train ka PNR status kaise check karu, batao",
        "Ek chhoti si kahani sunao"
    )

    // ---- Permission sequence (point 1) ----
    // Every manifest permission sits in exactly one group, with the
    // wajah in plain Hinglish. RUNTIME groups are asked one group at
    // a time from the checklist; SETTINGS groups open the system page;
    // NORMAL permissions need no ask (Android grants them silently) —
    // they are still listed so nothing is hidden from the user.

    enum class PermKind { RUNTIME, SETTINGS, NORMAL }

    data class PermGroup(
        val id: String,
        val title: String,
        val wajah: String,
        val kind: PermKind,
        val permissions: List<String>
    )

    val PERMISSION_GROUPS: List<PermGroup> = listOf(
        PermGroup(
            "mic", "Microphone",
            "Tumhari awaaz sunne ke liye. Bina iske Jarvis sirf likhe hue kaam karega.",
            PermKind.RUNTIME,
            listOf("android.permission.RECORD_AUDIO")
        ),
        PermGroup(
            "notifications", "Notifications",
            "Kaam pura hone, reminder aur update ki khabar dene ke liye.",
            PermKind.RUNTIME,
            listOf("android.permission.POST_NOTIFICATIONS")
        ),
        PermGroup(
            "camera", "Camera",
            "Photo dikha kar sawal poochhne (See & Ask) aur document photo lene ke liye. Sirf jab tum photo bhejo.",
            PermKind.RUNTIME,
            listOf("android.permission.CAMERA")
        ),
        PermGroup(
            "contacts_calls", "Contacts aur call",
            "Naam bol kar call lagane ke liye — number contacts me dhoondhta hai. Call hamesha tumhare kehne par hi lagti hai.",
            PermKind.RUNTIME,
            listOf(
                "android.permission.READ_CONTACTS",
                "android.permission.CALL_PHONE"
            )
        ),
        PermGroup(
            "location", "Location",
            "Sirf location wale reminder/routine ke liye (\"ghar pahuncho to yaad dilao\"). Na do to baaki sab chalega.",
            PermKind.RUNTIME,
            listOf(
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.ACCESS_COARSE_LOCATION"
            )
        ),
        PermGroup(
            "sms", "SMS padhna",
            "Bank/UPI ke SMS se kharcha samajhne ke liye, sirf jab tum poochho. Jarvis kabhi paisa nahi bhejta.",
            PermKind.RUNTIME,
            listOf("android.permission.READ_SMS")
        ),
        PermGroup(
            "health", "Health (neend, steps, exercise)",
            "Health Connect se neend/steps bataane ke liye, sirf jab tum poochho.",
            PermKind.RUNTIME,
            listOf(
                "android.permission.health.READ_SLEEP",
                "android.permission.health.READ_STEPS",
                "android.permission.health.READ_EXERCISE"
            )
        ),
        PermGroup(
            "accessibility", "Accessibility (screen control)",
            "Doosri apps me tap, type aur scroll karne ke liye — ye Jarvis ke haath hain. Settings se ON hota hai; toggle grey ho to pehle \"Allow restricted settings\" karo (Permissions section me steps hain).",
            PermKind.SETTINGS,
            emptyList()
        ),
        PermGroup(
            "overlay", "Floating button (doosri apps ke upar)",
            "Chhota Jarvis button har app ke upar dikhane ke liye, taaki kabhi bhi bula sako aur STOP kar sako.",
            PermKind.SETTINGS,
            listOf("android.permission.SYSTEM_ALERT_WINDOW")
        ),
        PermGroup(
            "battery", "Battery — band na ho",
            "Screen band hone par Android Jarvis ko sula na de, isliye battery restriction hatana padta hai.",
            PermKind.SETTINGS,
            listOf("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS")
        ),
        PermGroup(
            "notif_listener", "Notification padhna",
            "WhatsApp/SMS notification bol kar sunane aur tumhare kehne par jawab dene ke liye. Settings se ON hota hai.",
            PermKind.SETTINGS,
            emptyList()
        ),
        PermGroup(
            "install_update", "Update install karna",
            "Jarvis ka naya version khud download karke install karne ke liye. Install hamesha tumhare confirm karne par, purane ke upar hota hai.",
            PermKind.SETTINGS,
            listOf("android.permission.REQUEST_INSTALL_PACKAGES")
        ),
        PermGroup(
            "background", "Background me chalna (automatic)",
            "Ye Android khud de deta hai, kuch dabana nahi: internet, background service, screen on rakhna jab kaam chal raha ho, reboot ke baad khud start, sahi time par reminder, torch, call-companion aur system settings ki khaas ijazat jo sirf Shizuku/setup se milti hai.",
            PermKind.NORMAL,
            listOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_MICROPHONE",
                "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
                "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
                "android.permission.FOREGROUND_SERVICE_CAMERA",
                "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
                "android.permission.VIBRATE",
                "android.permission.WAKE_LOCK",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.SCHEDULE_EXACT_ALARM",
                "android.permission.PACKAGE_USAGE_STATS",
                "android.permission.WRITE_SETTINGS",
                "android.permission.FLASHLIGHT",
                "android.permission.CALL_COMPANION_APP",
                "android.permission.WRITE_SECURE_SETTINGS"
            )
        )
    )

    // ---- Model download visibility (point 1) ----

    const val MODEL_WIFI_NOTE =
        "Ye model sirf Wi-Fi par download hota hai (lagbhag 35 MB) taaki mobile data kharch na ho. " +
            "Beech me ruke to wahi se aage badhta hai — shuru se nahi. " +
            "Bina model ke bhi Jarvis chalega; model sirf purani yaadon ko tez dhoondhne me madad karta hai."

    fun modelProgressLabel(doneBytes: Long, totalBytes: Long): String {
        if (totalBytes <= 0L) return "Download ki taiyaari ho rahi hai…"
        val pct = (doneBytes.coerceIn(0L, totalBytes) * 100 / totalBytes).toInt()
        val doneMb = doneBytes / (1024.0 * 1024.0)
        val totalMb = totalBytes / (1024.0 * 1024.0)
        return "Download ho raha hai: $pct%% (%.1f / %.1f MB)".format(doneMb, totalMb)
    }

    // ---- Pairing recovery (point 2) ----
    // Fail = saaf Hinglish wajah + retry raasta. No jargon: no
    // Ed25519/token/tenant/control-plane words reach the user.

    fun pairingRecoveryText(kind: PairingManager.PairingError): String = when (kind) {
        PairingManager.PairingError.NO_LICENCE ->
            "Licence key abhi lagi nahi hai. Pehle Licence section me key activate karo, phir yahan aakar dobara \"Phone jodo\" dabao."
        PairingManager.PairingError.LICENCE_INVALID ->
            "Licence active nahi lag rahi. Licence section me jaakar key dobara check karo, phir yahan dobara try karo."
        PairingManager.PairingError.DEVICE_MISMATCH ->
            "Ye licence pehle se kisi aur phone se judi hai. Purane phone se ya Licence page se use chhodo (Release), phir is phone par dobara try karo."
        PairingManager.PairingError.DEVICE_LIMIT ->
            "Is plan me phone ki limit poori ho gayi hai. Purana phone hatao ya plan badhao, phir dobara try karo."
        PairingManager.PairingError.RATE_LIMITED ->
            "Bahut jaldi-jaldi try ho gaya. Ek minute ruko, phir dobara \"Phone jodo\" dabao."
        PairingManager.PairingError.TOKEN_INVALID ->
            "Jodne ka code purana pad gaya (5 minute me khatam ho jata hai). Dobara \"Phone jodo\" dabao — naya code milega."
        PairingManager.PairingError.NO_PENDING ->
            "Jodna abhi shuru hi nahi hua tha. Dobara \"Phone jodo\" dabao, code aaye to \"Confirm karo\" dabao."
        PairingManager.PairingError.NETWORK ->
            "Internet nahi mil raha. Wi-Fi ya mobile data check karo, phir dobara try karo — tumhara data surakshit hai."
        PairingManager.PairingError.KEY_ERROR ->
            "Phone ki pehchan ban nahi payi. App band karke dobara kholo aur phir try karo. Phir bhi na ho to phone restart karke try karo."
        PairingManager.PairingError.CONFIG_MISSING,
        PairingManager.PairingError.BAD_REQUEST,
        PairingManager.PairingError.SERVER ->
            "Hamari taraf se kuch gadbad hui, tumhari galti nahi hai. Thodi der ruk kar dobara try karo."
    }

    val PAIRING_JARGON: List<String> = listOf(
        "ed25519", "token", "tenant", "control plane", "control-plane",
        "keystore", "public key", "private key", "hub ws", "hello_ack",
        "sign self-test", "pairing code expire"
    )
}
