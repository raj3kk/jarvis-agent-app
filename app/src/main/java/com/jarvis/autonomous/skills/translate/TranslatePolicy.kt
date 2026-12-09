package com.jarvis.autonomous.skills.translate

/**
 * 1.42.0 (N7 translation — cat-translation): the pure half of
 * on-device translation. Language-tag normalisation, friendly
 * names, and validation — the ML Kit calls live in
 * [TranslateClient]. Pure Kotlin — zero Android imports — so it
 * unit-tests on a plain JVM.
 *
 * ML Kit Translate works on BCP-47 tags ("hi", "en", "en-US").
 * The planner emits lowercase tags; this policy normalises the
 * user's words ("hindi", "Hindi", "hi") to the same tags. A tag
 * ML Kit has no model for is refused honestly at the engine
 * (never a guessed translation, never a silent fallback to
 * another language).
 */
object TranslatePolicy {

    /** "auto" = detect the source language (ML Kit Language Identification). */
    const val AUTO = "auto"

    /** Friendly names the user may say, mapped to BCP-47 tags. */
    private val FRIENDLY_NAMES: Map<String, String> = mapOf(
        "hindi" to "hi",
        "english" to "en",
        // NOTE: "hinglish" is deliberately NOT mapped — ML Kit has
        // no Hinglish model, and silently mapping it to Hindi
        // (Devanagari) would guess wrong for a user who wants
        // Roman Hindi. The engine refuses it honestly instead.
        "urdu" to "ur",
        "bengali" to "bn",
        "bangla" to "bn",
        "marathi" to "mr",
        "tamil" to "ta",
        "telugu" to "te",
        "gujarati" to "gu",
        "punjabi" to "pa",
        "kannada" to "kn",
        "malayalam" to "ml",
        "spanish" to "es",
        "french" to "fr",
        "german" to "de",
        "arabic" to "ar",
        "chinese" to "zh",
        "japanese" to "ja",
        "korean" to "ko",
        "portuguese" to "pt",
        "russian" to "ru",
        "italian" to "it",
        "dutch" to "nl",
        "turkish" to "tr",
        "thai" to "th",
        "vietnamese" to "vi",
        "indonesian" to "id",
        "nepali" to "ne"
    )

    /**
     * Normalise a language the user or the model named: trim,
     * lowercase, friendly name -> tag, "auto" stays "auto".
     * Returns "" when nothing usable was given.
     */
    fun normalizeTag(raw: String): String {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty()) return ""
        if (clean == AUTO) return AUTO
        FRIENDLY_NAMES[clean]?.let { return it }
        return clean
    }

    /** True when the tag is a usable BCP-47 language tag (2–3 letter language, optional region) or "auto". */
    fun isValidTag(tag: String): Boolean {
        val clean = normalizeTag(tag)
        if (clean.isEmpty()) return false
        if (clean == AUTO) return true
        return Regex("^[a-z]{2,3}(-[a-z]{2})?$").matches(clean)
    }

    /** True when the pair can translate: both tags valid, source != target ("hi" -> "hi" is not a translation). */
    fun isValidPair(source: String, target: String): Boolean {
        val src = normalizeTag(source)
        val dst = normalizeTag(target)
        if (src.isEmpty() || dst.isEmpty()) return false
        if (!isValidTag(src) || !isValidTag(dst)) return false
        if (dst == AUTO) return false
        if (src != AUTO && src == dst) return false
        return true
    }

    /** True when the text is translatable: non-blank and short enough for an on-device call (ML Kit caps at 5,000 chars — 500 is the honest chat limit). */
    fun isValidText(text: String): Boolean =
        text.isNotBlank() && text.length <= 500

    /** The display name for a tag in a chat line ("hi" -> "Hindi", "en" -> "English", unknown -> the tag itself). */
    fun displayName(tag: String): String {
        val clean = normalizeTag(tag)
        if (clean == AUTO) return "auto-detect"
        FRIENDLY_NAMES.entries.firstOrNull { it.value == clean }?.let {
            return it.key.replaceFirstChar { c -> c.uppercaseChar() }
        }
        return clean
    }

    /** The chat line for a missing language pack (names the language + the one-tap download, never a guessed translation). */
    fun modelMissingLine(target: String): String =
        "'${displayName(target)}' ka translation pack phone me nahi hai — ek baar Wi-Fi par download karna hoga. Download kar dun?"

    /** The chat line for a successful translation (names both languages). */
    fun translatedLine(source: String, target: String, translated: String): String =
        "${displayName(source)} se ${displayName(target)}:\n$translated"
}
