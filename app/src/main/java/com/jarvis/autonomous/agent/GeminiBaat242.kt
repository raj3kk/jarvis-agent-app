package com.jarvis.autonomous.agent

/**
 * 2.4.2 P0 — Gemini baat ka ek sach rasta (pure policy,
 * har function ka asal caller; caller-0 = tick nahi).
 *
 * Jad (audit 2026-12-20 21:25): key save par Live start
 * trigger hi nahi tha; chat bolna purani fallback awaaz
 * primary thi, Live sirf toggle; key khana AI Brain
 * settings me chhupa tha; mic-off par startLive chup
 * refusal deta tha; setupComplete par greeting nahi thi.
 *
 * Sach kram ab: Gemini Live (Achernar) primary jab Live
 * chale; fallback awaaz sirf wajah ke saath, chup kabhi
 * nahi. Key ki value yahan kabhi nahi aati — sirf
 * hai/nahi sach. Delivered != phone-verified.
 */
object GeminiBaat242 {

    /** Key khane ka saaf label — pehli screen + settings. */
    fun keyKhanaLabel(): String = "Gemini API key yahan dalo"

    /**
     * Key hai/nahi sach line. Value kabhi nahi, aakhri
     * akshar bhi nahi — sirf hai/nahi + kahan dalna hai.
     */
    fun keySachLine(keyLagiHai: Boolean): String =
        if (keyLagiHai)
            "Tumhari Gemini key lagi hai ✅ — key kabhi " +
                "dikhayi nahi jati. Baat Gemini Live se hogi."
        else
            "Abhi koi Gemini key nahi lagi hai bhai — " +
                "upar wale khane me key dalo, dalte hi " +
                "Gemini bolegi. Tab tak fallback awaaz " +
                "bolegi, chup nahi rahunga."

    enum class SaveAction {
        /** Save safal — Live turant shuru + greeting. */
        LIVE_GREETING_START,
        /** Consent nahi — save roko, wajah dikhao. */
        CONSENT_ROK,
        /** Khana khaali — save ka koi matlab nahi. */
        KHALI_ROK,
        /** Vault readback mila nahi — save fail sach. */
        SAVE_FAIL,
    }

    /**
     * Save ke baad kya ho — ek jagah faisla, caller
     * (key card / AI Brain save) yahi chalata hai.
     * [readbackOk] = LiveKey232.saveOk(written, prefs.apiKey).
     */
    fun saveKeBaadAction(
        fieldBlank: Boolean,
        consentDiya: Boolean,
        readbackOk: Boolean,
    ): SaveAction = when {
        fieldBlank -> SaveAction.KHALI_ROK
        !consentDiya -> SaveAction.CONSENT_ROK
        !readbackOk -> SaveAction.SAVE_FAIL
        else -> SaveAction.LIVE_GREETING_START
    }

    /** Save safal line — key value kabhi nahi. */
    fun saveSafalLine(): String =
        "Key save ho gayi ✅ bhai — Gemini Live shuru " +
            "kar raha hun, abhi bolegi."

    enum class FallbackWajah {
        MIC_OFF, NO_KEY, NO_NET, KEY_GALAT, QUOTA,
        PROJECT_PERMISSION, LIVE_FAIL, LIVE_SEND_FAIL,
    }

    /**
     * Fallback wajah line: kyun Gemini nahi boli, ab kaun
     * bolega, aur dobara rasta kahan hai — chup kabhi
     * nahi, jhoothi wajah kabhi nahi.
     */
    fun fallbackWajahLine(wajah: FallbackWajah): String =
        when (wajah) {
            FallbackWajah.MIC_OFF ->
                "Mic band hai bhai, isliye Gemini Live " +
                    "shuru nahi hui — mic on karo, phir " +
                    "key wale khane se Save dabao ya mic " +
                    "tap karo, Gemini bolegi. Tab tak " +
                    "fallback awaaz se bol raha hun."
            FallbackWajah.NO_KEY ->
                "Gemini key nahi lagi hai bhai — pehli " +
                    "screen ke key khane me key dalo, " +
                    "dalte hi Gemini bolegi. Tab tak " +
                    "fallback awaaz se bol raha hun."
            FallbackWajah.NO_NET ->
                "Net nahi hai bhai, isliye Gemini Live " +
                    "nahi chali — net aate hi mic tap " +
                    "karo. Tab tak fallback awaaz se " +
                    "bol raha hun."
            FallbackWajah.KEY_GALAT ->
                "Key galat lagti hai bhai — pehli screen " +
                    "ke key khane me sahi key dobara " +
                    "dalo. Tab tak fallback awaaz se " +
                    "bol raha hun."
            FallbackWajah.QUOTA ->
                "Key ki quota/seema khatm lagti hai " +
                    "bhai — thodi der baad try karo ya " +
                    "nayi key dalo. Tab tak fallback " +
                    "awaaz se bol raha hun."
            FallbackWajah.PROJECT_PERMISSION ->
                "Key sahi hai par project ko Gemini API " +
                    "ki permission nahi hai bhai — AI " +
                    "Studio me naya project/key banao " +
                    "aur yahan dalo. Tab tak fallback " +
                    "awaaz se bol raha hun."
            FallbackWajah.LIVE_FAIL ->
                "Gemini Live shuru nahi ho payi bhai — " +
                    "mic tap karke dobara try karo. " +
                    "Tab tak fallback awaaz se bol " +
                    "raha hun."
            FallbackWajah.LIVE_SEND_FAIL ->
                "Gemini Live tak baat nahi pahunchi " +
                    "bhai — wahi baat fallback awaaz " +
                    "se bol raha hun."
        }

    /**
     * Key dalte hi pehli awaaz: setupComplete par ye
     * prompt sendText se jata hai; Gemini Achernar awaaz
     * me chhota Hinglish salaam bolegi aur wahi shabd
     * transcript se chat me dikhenge (shown=spoken).
     * Prompt khud chat me nahi dikhta — sirf jawab.
     */
    fun greetingPrompt(): String =
        "User ne abhi-abhi apni Gemini API key dali hai " +
            "aur tum pehli baar bol rahi ho. Achernar " +
            "awaaz me, bhai wale tone me, Hinglish me " +
            "sirf ek-do chhoti line ka salaam bolo: key " +
            "mil gayi, ab baat mujhse hogi, kuch bolo ya " +
            "kaam do. Lamba bhashan nahi, process wali " +
            "baat nahi."

    enum class SpeakPath { GEMINI_LIVE, FALLBACK }

    /**
     * Bolne ka kram sach: Live chal raha ho to chat ki
     * baat bhi Gemini bole (sendText), purani fallback
     * awaaz skip. Live band ho ya send fail ho to
     * fallback — wajah line ke saath, chup kabhi nahi.
     */
    fun speakPath(
        liveActive: Boolean,
        liveSendOk: Boolean,
    ): SpeakPath =
        if (liveActive && liveSendOk) SpeakPath.GEMINI_LIVE
        else SpeakPath.FALLBACK

    /**
     * Live ko bheji baat ka prompt: wahi line Gemini apni
     * awaaz me bole, shabd badle nahi — chat me dikhi
     * line aur boli line ek rahe (shown=spoken).
     */
    fun liveSpeakPrompt(text: String): String =
        "Ye baat bilkul inhi shabdon me, kuch jode-ghatae " +
            "bina, bol do: " + text.trim()

    /** Checker B2: Live start Android ne roka to sach. */
    fun liveStartFailLine(): String =
        "Key save ho gayi bhai, par Live abhi shuru nahi " +
            "ho paya — app khula rakh ke Live on karo, " +
            "Gemini wahi bolegi. Chup nahi rahunga, " +
            "fallback awaaz chalegi."

    /**
     * Checker M2: Live ko sirf chat jawab jaye. Stop/
     * signin/test/push jaisi suraksha line fallback awaaz
     * se hi boli jayegi — Live prompt me ghus ke unka
     * matlab badalna ya der karna kabhi nahi.
     */
    fun liveSpeakOrigin(origin: String): Boolean =
        origin == "reply" || origin == "speak_text"

    /** Pehla audio frame signal ek hi baar jaye. */
    fun pehlaFrameSignal(pehleSignalHua: Boolean): Boolean =
        !pehleSignalHua

    // ---- 2.4.3 L1: pending greeting / STOP tick / restart /
    // liveStartFail awaaz — pure faisle, har ek ka asal
    // service caller (caller-dead = tick nahi). ----

    enum class PendingGreetingEvent {
        /** Start refusal: task/no-net/no-key/mic/cooldown. */
        REFUSAL,
        /** Async abort: gen badla/live band/task beech me/
         *  snapshot-record-track-arbiter fail. */
        ABORT,
        /** Naya session setupComplete — greeting bolo. */
        SETUP_COMPLETE,
        /** Session band (stopLiveInternal har rasta). */
        STOP,
        /** Already-live: greeting send fail / setup baki —
         *  pending usi session ke setupComplete ka hai,
         *  isliye jaisa hai waisa rahe. */
        ALREADY_LIVE_RAHE,
    }

    /** Pending greeting nahi hai — generation token khaali. */
    const val PENDING_GREETING_NONE: Long = -1L

    /**
     * 2.4.3 jad fix + checker M3: pending greeting sirf
     * usi start-generation ka hai jiske liye set hua
     * ([currentGen] = pending kis gen se bandha hai,
     * [PENDING_GREETING_NONE] = pending hai hi nahi).
     * Refusal/abort sirf APNI generation ki pending saaf
     * kare — STOP-ke-baad-turant-START par purana coroutine
     * gen-mismatch abort se nayi generation ki greeting
     * saaf kar deta tha, salaam gayab. Stop/setupComplete
     * hamesha saaf (band session / bol chuka greeting
     * bacha na rahe). Already-live send-fail par bacha
     * rahe (setupComplete abhi aana hai, stop saaf karega)
     * — aur pending tha hi nahi to naya bhi nahi banta.
     */
    fun pendingGreetingGenAfter(
        currentGen: Long,
        eventGen: Long,
        event: PendingGreetingEvent,
    ): Long = when (event) {
        PendingGreetingEvent.ALREADY_LIVE_RAHE -> currentGen
        PendingGreetingEvent.STOP,
        PendingGreetingEvent.SETUP_COMPLETE ->
            PENDING_GREETING_NONE
        PendingGreetingEvent.REFUSAL,
        PendingGreetingEvent.ABORT ->
            if (currentGen == eventGen)
                PENDING_GREETING_NONE else currentGen
    }

    /**
     * Checker M2: Live start coroutine asal me chal raha
     * hai ya nahi. [inFlightGen] = chal rahe start ki
     * generation (-1 = koi start nahi), [currentGen] =
     * ab ki liveStartGen. Purana start STOP/restart se
     * gen peeche reh gaya ho to wo abort hone wala hai,
     * chal raha nahi gina jayega — naya start uske
     * khatam hone ka intezaar kiye bina chal sakta hai,
     * aur purana coroutine gen-check par khud rukega.
     */
    fun liveStartChalRaha(
        inFlightGen: Long,
        currentGen: Long,
    ): Boolean = inFlightGen >= 0L && inFlightGen == currentGen

    /**
     * Start coroutine khatam: inFlight nishaan sirf apni
     * generation ka saaf ho. Purana (abort hua) coroutine
     * der se khatam hoke naye start ka nishaan saaf kar
     * de to dobara double-start ka darwaza khul jayega.
     */
    fun liveStartInFlightKhatam(
        currentInFlightGen: Long,
        khatamGen: Long,
    ): Long =
        if (currentInFlightGen == khatamGen)
            PENDING_GREETING_NONE else currentInFlightGen

    /**
     * 2.4.3: nayi key greeting + Live pehle se chal raha ho
     * to purana session (purani key par bandha) band karke
     * naya session nayi key se — greeting purani key se
     * kabhi nahi, nayi key galat ho to salaam jhooth nahi.
     * Checker M2: async-start window (liveActive=false,
     * session=null, start coroutine chal raha) bhi restart
     * hai — warna dusra startLive launch hoke dono
     * coroutine session banayenge, pehla leak hoga.
     * Restart ka stop gen badha ke purana start abort
     * karta hai, ek hi naya start nayi key se chalta hai.
     */
    fun nayiKeyRestartChahiye(
        keyGreeting: Boolean,
        liveActive: Boolean,
        liveSessionHai: Boolean,
        liveStartInFlight: Boolean = false,
    ): Boolean =
        keyGreeting &&
            (liveActive || liveSessionHai || liveStartInFlight)

    /**
     * 2.4.3 STOP tick sach: tick asal ruka par hi, iraade
     * par nahi. STOP_TASK tabhi jab kaam tha, Executor
     * command tha, ya bol raha tha aur stop ne roka.
     * Teeno nahi to STOP dabna tick nahi hai.
     */
    fun stopTaskTickSach(
        hadWork: Boolean,
        hadExecutor: Boolean,
        bolRoka: Boolean,
    ): Boolean = hadWork || hadExecutor || bolRoka

    /**
     * STOP_LIVE tick tabhi jab pehle asal session tha.
     * Settings me Live-off karke Save karna STOP tick
     * nahi hai — wo toggle band hai, user STOP nahi.
     */
    fun stopLiveTickSach(
        liveTha: Boolean,
        settingsLiveOff: Boolean,
    ): Boolean = liveTha && !settingsLiveOff

    /**
     * 2.4.3 liveStartFail awaaz: UI team ACTION_SPEAK_TEXT
     * intent me ye extra bheje —
     * putExtra(GeminiBaat242.EXTRA_SPEAK_ORIGIN,
     * GeminiBaat242.SPEAK_ORIGIN_LIVE_START_FAIL).
     * Naam/value yahi ek jagah hai, UI apna string na
     * banaye.
     */
    const val EXTRA_SPEAK_ORIGIN = "extra_speak_origin"
    const val SPEAK_ORIGIN_LIVE_START_FAIL = "live-start-fail"
    const val SPEAK_ORIGIN_SPEAK_TEXT = "speak_text"

    /**
     * ACTION_SPEAK_TEXT origin allowlist: sirf
     * live-start-fail aur speak_text. Kuch aur (ya khaali)
     * aaye to purana speak_text sach — koi bahari origin
     * Live-suppress bypass ya fallback force nahi karega.
     */
    fun speakTextOriginSach(raw: String?): String =
        when (raw?.trim()) {
            SPEAK_ORIGIN_LIVE_START_FAIL ->
                SPEAK_ORIGIN_LIVE_START_FAIL
            else -> SPEAK_ORIGIN_SPEAK_TEXT
        }

    /**
     * Live-start-fail line Live chalte hue bhi boli jaye
     * (shown=spoken, chup kabhi nahi) — suppress bypass
     * sirf isi origin par. speakWrapped origin wahi
     * rahega, liveSpeakOrigin use Live prompt me nahi
     * bhejta, fallback awaaz bolegi.
     */
    fun liveStartFailBypass(origin: String): Boolean =
        origin == SPEAK_ORIGIN_LIVE_START_FAIL

    // ---- 2.4.4 Lane B: G2/G3/k1/k2/P1-P5/m4/m6 pure
    // faisle, har ek ka asal service caller
    // (caller-dead = tick nahi). ----

    /**
     * G2: achernar tick asal session awaaz par — session
     * start par bandha (validated) voiceName, frame ke
     * samay ka pref nahi. Beech me pref badlo to tick
     * jhootha/miss nahi hoga.
     */
    fun achernarTickSach(sessionVoiceName: String?): Boolean =
        sessionVoiceName?.trim() == "Achernar"

    /**
     * k1: session event pehchan token — purane session
     * ka der se aaya onEnded/onSetupComplete/frame naye
     * session ko na chhede. Band session ka token 0 hai,
     * wo kabhi sach nahi.
     */
    fun liveSessionEventSach(
        eventToken: Long,
        currentToken: Long,
    ): Boolean = eventToken > 0L && eventToken == currentToken

    /**
     * P1: setupComplete sirf apne session ka pehla wala
     * chale — duplicate setupComplete capture/cap/
     * silence-checker dobara na banaye, purane session
     * ka setupComplete naye par na chale.
     */
    fun setupCompleteChale(
        eventToken: Long,
        currentToken: Long,
        setupToken: Long,
    ): Boolean =
        liveSessionEventSach(eventToken, currentToken) &&
            setupToken != eventToken

    /** G3 abort safai ka faisla — identity service deta hai. */
    data class AbortSafaiPlan(
        val snapshotResume: Boolean,
        val snapshotFieldSaaf: Boolean,
        val recordBand: Boolean,
        val trackBand: Boolean,
    )

    /**
     * G3: arbiter/record/track fail par poori safai.
     * Record/track sirf tab band jab field me wahi
     * (identity) hon — purana abort naye session ke
     * record/track na mare. Snapshot resume ek hi baar:
     * field me wahi ho to field pehle saaf (dobara
     * resume nahi), field khaali ho to local snapshot
     * resume, field me dusra (naya) snapshot ho to
     * purana resume kabhi nahi.
     */
    fun abortSafaiPlan(
        snapshotHai: Boolean,
        snapshotFieldMe: Boolean,
        fieldSnapshotHai: Boolean,
        recordFieldMe: Boolean,
        trackFieldMe: Boolean,
    ): AbortSafaiPlan = AbortSafaiPlan(
        snapshotResume = snapshotHai &&
            (snapshotFieldMe || !fieldSnapshotHai),
        snapshotFieldSaaf = snapshotFieldMe,
        recordBand = recordFieldMe,
        trackBand = trackFieldMe,
    )

    /**
     * k2: nayi key restart par purani fallback pre-line
     * band — Live greeting uske upar overlap na bole.
     * Bina restart aam bolna band nahi hota.
     */
    fun preLineCancelChahiye(
        keyGreeting: Boolean,
        restartHai: Boolean,
    ): Boolean = keyGreeting && restartHai

    /**
     * m4/P4: STOP_TASK bol-roka asal saboot par — asal
     * fallback speak chal raha tha AUR stop epoch badla
     * (stopSpeaking asal chala). Stale non-IDLE
     * playbackState par jhootha tick nahi.
     */
    fun stopTaskBolRokaSach(
        asalBolRahaTha: Boolean,
        epochPehle: Long,
        epochBaad: Long,
    ): Boolean =
        asalBolRahaTha && epochBaad != epochPehle

    /**
     * P3: STOP_LIVE settings-off andaza sirf tab jab
     * session settings se chala tha. Mic-tap session ko
     * settings off se band karna asal STOP hai — tick
     * miss nahi hoga. Session tha hi nahi to liveTha
     * gate tick rokta hai (stopLiveTickSach kayam).
     */
    fun stopLiveSettingsOffSach(
        prefLiveOff: Boolean,
        sessionSettingsSe: Boolean,
    ): Boolean = prefLiveOff && sessionSettingsSe

    /** P2: asal cooldown seema 15s hai, 60s jhooth tha. */
    const val LIVE_COOLDOWN_MS: Long = 15_000L

    /** Fallback end ke [LIVE_COOLDOWN_MS] andar re-toggle roka. */
    fun cooldownRokaSach(
        lastFallbackMs: Long,
        nowMs: Long,
    ): Boolean =
        lastFallbackMs > 0L &&
            nowMs - lastFallbackMs in 0 until LIVE_COOLDOWN_MS

    /**
     * m6/P5: live-start-fail line launch-bounce dedupe
     * se nahi rukegi — 2s me dusra asal fail bhi
     * bolega, chup nahi. Aam speak_text par dedupe
     * kayam hai.
     */
    fun speakDedupeChale(originRaw: String?): Boolean =
        speakTextOriginSach(originRaw) !=
            SPEAK_ORIGIN_LIVE_START_FAIL
}
