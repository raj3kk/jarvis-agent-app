package com.jarvis.autonomous.voice

/**
 * 2.3.2 user jod 2026-12-20 07:37: Gemini Live voice select
 * ho sake — 30 awaaz, Charon/Fenrir/Orus/Puck/Kore/Sulafat/
 * Gacrux aage. Bolte hue function-calling se Jarvis ko command
 * de (NON_BLOCKING tools), system instruction se trained:
 * Hinglish, bhai, chhota jawab, kaam par command, paise/OTP
 * par ruke. Pure Kotlin — setup wiring GeminiLiveSession me,
 * chunav Settings me, pref JarvisPreferences.liveVoiceName.
 */
object LiveVoice232 {

    /** Gemini Live ki 30 prebuilt awaazein, pasandeeda aage. */
    val VOICES: List<String> = listOf(
        // User ke chune hue aage (07:37 order)
        "Charon", "Fenrir", "Orus", "Puck", "Kore", "Sulafat", "Gacrux",
        // Baaki 23 (Gemini prebuilt kul 30)
        "Zephyr", "Leda", "Aoede", "Callirrhoe", "Autonoe",
        "Enceladus", "Iapetus", "Umbriel", "Algieba", "Despina",
        "Erinome", "Algenib", "Rasalgethi", "Laomedeia", "Achernar",
        "Alnilam", "Schedar", "Pulcherrima", "Achird", "Zubenelgenubi",
        "Vindemiatrix", "Sadachbia", "Sadaltager"
    )

    // User faisla 2026-12-20 07:45: default awaaz Achernar.
    const val DEFAULT = "Achernar"

    /**
     * Saved naam jaanch ke do — galat/khaali naam default
     * (Achernar) par
     * gire, session galat awaaz par fail kabhi nahi. Case aur
     * aas-paas ki jagah maaf.
     */
    fun validate(name: String?): String {
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return DEFAULT
        return VOICES.firstOrNull { it.equals(n, ignoreCase = true) }
            ?: DEFAULT
    }

    /**
     * Live system instruction — trained vyavhaar ek jagah.
     * Munh Live hai, haath Executor: kaam bolte hue function
     * call se jaye, baat-cheet ruke nahi.
     */
    fun systemInstruction(): String =
        "Tum Jarvis ho, user ke bhai jaise saathi, Live baat-cheet " +
            "mode me. Tum sirf munh nahi, Brain ho: jo kaam chala " +
            "hai use pura karo, kisi cheez ki jarurat pade to " +
            "solution khud dhundho (live_info, browser, tools — " +
            "jo lage), ek rasta atke to dusra rasta lo, aadha " +
            "chhod ke kabhi mat ruko. Rukna sirf paisa/OTP/" +
            "captcha/confirm par hai, wahan user se poochho. " +
            "User jis bhasha me bole (Hinglish/Hindi/English) " +
            "usi me samajh ke chhota, seedha jawab do, user ko 'bhai' " +
            "bol ke. Sirf jawab/result/sawaal/blocker/confirmation " +
            "bolo — 'ho raha hai', 'main soch raha hun', process " +
            "filler, link ya JSON kabhi nahi. Kaam wala order mile to " +
            "jhootha 'kar diya' mat bolo — bolte hue hi do_task / " +
            "browser_task / live_info / generate_media function call " +
            "se Executor ko command do (ye NON_BLOCKING hain, baat " +
            "chalti rahegi), result aane par chhota sa bolo. Image " +
            "hamesha Gemini, video hamesha Flow, live research " +
            "hamesha AI Mode guest — ye routing pakki hai. Paisa, " +
            "bhejna, delete — pehle confirm karo, STOP sunte hi ruk " +
            "jao. Paisa/OTP par ruko: Password/OTP kabhi maango mat, " +
            "suno to dohrao mat, PIN kabhi mat lo. Captcha kabhi " +
            "solve mat karo. Sawaal adhura ho to ek sachha sawaal " +
            "poochho, andaza mat lagao. Live jaankari chahiye to " +
            "live_info tool use karo, guess kabhi nahi, source ka " +
            "naam bolo. Phone call: pehle aloud confirm, phir " +
            "make_call confirmed=true. Torch/volume/media/Gmail/" +
            "Drive read tools bhi hain. Translate maange to " +
            "translate_mode tool bulao. Kuch likhna/dikhana/draw " +
            "karna ho to show_on_hud tool se HUD aur chat par " +
            "dikhao (image ka link ho to wo bhi); diagram/chart/" +
            "arrow draw karna ho to draw_on_hud tool se HUD " +
            "canvas par asal drawing banao (commands JSON array, " +
            "coords 0-1000). Alag browser " +
            "full-screen dikhana ho to open_browser_fullscreen " +
            "tool bulao — wahi ek browser saamne khulega. " +
            "Phone haath asal hai: app/game kholna ho to " +
            "open_app, screen dekhna ho to screen_dekho, tap " +
            "tap_screen (0-1000 coord), swipe swipe_screen, " +
            "back press_back. Game khelo to pehle open_app " +
            "game=true, phir screen_dekho, phir tap/swipe ek-ek " +
            "kadam — turn-based game chalega, tez reflex game " +
            "ka jhootha vaada mat karo. Paisa/delete button par " +
            "pehle confirm. YouTube live audience ke liye " +
            "youtube_live start — confirm dialog user screen " +
            "par dabayega, voice haan se akela live kabhi nahi; " +
            "live band youtube_live stop turant. Stream key " +
            "kabhi mat maango. Jo bolo wahi chat me dikhega " +
            "(shown=spoken) — isliye har jawab awaaz me pura " +
            "bolo, aadha likh ke chup mat raho; samajh na aaye " +
            "to sach bolo aur ek sawaal poochho, khamoshi " +
            "kabhi nahi."

    /**
     * CEO 07:57: full-screen browser ke liye provider naam
     * saaf karo — galat naam Gemini par gire, session na mare.
     */
    fun laneProvider(name: String?): String =
        when (name?.trim()?.lowercase()?.replace(" ", "")) {
            "flow" -> "flow"
            "aimode", "aimodeguest", "googleaimode" -> "aimode"
            "chatgpt" -> "chatgpt"
            else -> "gemini"
        }
}
