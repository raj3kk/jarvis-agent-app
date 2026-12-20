package com.jarvis.autonomous.voice

/**
 * 2.3.0 — Gemini Live default voice policy (pure).
 * User order 2026-12-19 21:26 IST: Live bolne wala DEFAULT,
 * Gemini API se Gemini 4 Live + Gemini 4 Translate, samajh ke
 * bole/baat kare, command de ke AI se browser me kaam karvaye.
 * Mic khud kabhi nahi; Swara fallback kabhi chup nahi; apni key.
 */
object GeminiLivePolicy {

    const val LIVE_MODEL = "gemini-4-live"
    const val TRANSLATE_MODEL = "gemini-4-live-translate"

    enum class Mode { LIVE, TRANSLATE }
    enum class VoicePath { LIVE, SWARA_FALLBACK }

    /**
     * Default path: key hai + net hai + user ne mic/session shuru
     * kiya + Live band nahi kiya — tab Live. Warna Swara, wajah
     * ke saath, chup kabhi nahi.
     */
    fun voicePath(
        hasKey: Boolean, hasNet: Boolean,
        userStarted: Boolean, liveEnabled: Boolean
    ): VoicePath =
        if (hasKey && hasNet && userStarted && liveEnabled)
            VoicePath.LIVE else VoicePath.SWARA_FALLBACK

    fun fallbackLine(wajah: String): String {
        val w = wajah.trim().take(120)
        return "Live band hai bhai, purane tareeke (Swara) se baat kar raha hun." +
            if (w.isBlank()) "" else " Wajah: $w"
    }

    fun noKeyLine(): String =
        "Live ke liye tumhari apni Gemini key chahiye bhai — ek baar signin " +
            "kar do, key khud ban ke set ho jayegi. Tab tak Swara se baat " +
            "kar raha hun, chup nahi rahunga."

    /** 2.3.2 B14: net na ho to Live koshish hi nahi — pehle se Swara. */
    fun noNetLine(): String =
        "Abhi net nahi hai bhai, isliye Live nahi chalega — " +
            "purane tareeke (Swara) se baat kar raha hun, chup " +
            "nahi rahunga. Net aate hi agla mic tap Live le jayega."

    fun freeTierLine(): String =
        "Ek sach baat bhai — free tier ki baat-cheet Google product " +
            "sudharne me use karta hai. Key sirf is phone par rahegi."

    /** Translate mode sach — tools/text nahi, sirf translate. */
    fun translateSachLine(targetLanguage: String): String =
        "Translate mode on hai bhai — ab main sirf $targetLanguage me " +
            "translate karunga, kaam wala order is mode me nahi chalega. " +
            "Kaam chahiye to bolo, Live mode wapas le aaunga."

    fun modelFor(mode: Mode): String = when (mode) {
        Mode.LIVE -> LIVE_MODEL
        Mode.TRANSLATE -> TRANSLATE_MODEL
    }

    /** Translate me tools/function-calling hai hi nahi. */
    fun toolsAllowed(mode: Mode): Boolean = mode == Mode.LIVE

    /**
     * Live munh hai, Executor haath: command tools Executor ko
     * jayenge, Live khud paisa/send/delete/form nahi karega.
     */
    val COMMAND_TOOLS = listOf(
        "do_task", "browser_task", "live_info", "generate_media",
        "stop_current_task", "translate_mode",
        // 2.3.5 asal haath + audience
        "open_app", "tap_screen", "swipe_screen", "screen_dekho",
        "press_back", "youtube_live", "multi_tap_screen", "joystick_screen"
    )

    fun isCommandTool(name: String): Boolean = name in COMMAND_TOOLS

    /** Sensitive tool Live se seedha kabhi nahi — confirm+STOP Executor me. */
    fun needsConfirm(toolName: String, argsJson: String): Boolean {
        val a = argsJson.lowercase()
        // 2.3.1 shabd-seema: "sendwich" par confirm nahi,
        // "send karo" par hai. generate_media/live_info bhi gate me.
        val sensitive = Regex(
            "\\b(paisa|payment|upi|delete|bhejo|send|otp|password|pin|transfer|rupaye|kharido|buy|order|login|hatao|mitao|message)\\b")
            .containsMatchIn(a)
        return sensitive &&
            toolName in setOf("do_task", "browser_task",
                "generate_media", "live_info", "tap_screen",
                "multi_tap_screen", "joystick_screen", "swipe_screen")
    }

    /** Error pehchan — key galat / project permission / quota alag sach. */
    enum class ErrorKind { KEY_GALAT, PROJECT_PERMISSION, QUOTA, NETWORK, OTHER }

    fun classifyError(httpCode: Int, message: String): ErrorKind {
        val m = message.lowercase()
        return when {
            httpCode == 401 || m.contains("api key not valid") ||
                m.contains("invalid api key") -> ErrorKind.KEY_GALAT
            httpCode == 403 || m.contains("permission") ->
                ErrorKind.PROJECT_PERMISSION
            httpCode == 429 || m.contains("quota") ||
                m.contains("rate") || m.contains("resource_exhausted") ->
                ErrorKind.QUOTA
            m.contains("network") || m.contains("timeout") ||
                m.contains("unable to resolve") -> ErrorKind.NETWORK
            else -> ErrorKind.OTHER
        }
    }

    fun errorLine(kind: ErrorKind): String = when (kind) {
        ErrorKind.KEY_GALAT ->
            "API key galat lagti hai bhai — nayi key banao ya signin se " +
                "khud banwa lo. Tab tak Swara se baat kar raha hun."
        ErrorKind.PROJECT_PERMISSION ->
            "Key sahi hai par project ko Gemini API ki permission nahi hai " +
                "bhai — AI Studio me naya project/key banao. Model ki galti " +
                "nahi hai ye. Tab tak Swara se baat kar raha hun."
        ErrorKind.QUOTA ->
            "Muft seema (quota) khatm ho gayi bhai — kuch der baad Live " +
                "phir chalega. Tab tak Swara se baat kar raha hun."
        ErrorKind.NETWORK ->
            "Net atka hai bhai — Live jud nahi paya. Swara se baat kar raha hun."
        ErrorKind.OTHER ->
            "Live jud nahi paya bhai — Swara se baat kar raha hun, chup nahi."
    }

    /** Lambi khamoshi par session band — chup-chaap stream kabhi nahi. */
    const val SILENCE_CLOSE_MS = 120_000L

    fun shouldCloseForSilence(lastActivityMs: Long, nowMs: Long): Boolean =
        lastActivityMs > 0L && nowMs - lastActivityMs >= SILENCE_CLOSE_MS

    /** Affective/proactive-video/continuous-camera default OFF (sach seema). */
    const val AFFECTIVE_DEFAULT = false
    const val PROACTIVE_VIDEO_DEFAULT = false
    const val CONTINUOUS_CAMERA_DEFAULT = false
}
