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
}
