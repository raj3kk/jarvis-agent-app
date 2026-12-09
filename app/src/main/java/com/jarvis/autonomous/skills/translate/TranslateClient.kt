package com.jarvis.autonomous.skills.translate

import android.content.Context
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await

/**
 * 1.42.0 (N7 translation — cat-translation): on-device
 * translation via ML Kit Translate (offline, free, proprietary-
 * but-free on-device — same standing as the ML Kit OCR already
 * in the app). Language packs download on first use, Wi-Fi-only,
 * one tap — the app never bundles them (a pack is ~30 MB; the
 * APK stays lean). Auto-detect uses ML Kit Language
 * Identification. CI-gated (ML Kit is not in the JVM harness
 * classpath) — the pure tag logic lives in [TranslatePolicy]
 * and is unit-tested there.
 *
 * A translation is never guessed: a missing pack, an unknown
 * source language, or an unsupported tag all fail with an honest
 * message instead of a wrong-language answer.
 */
class TranslateClient(private val context: Context) {

    sealed interface Result {
        /** The translated text + the source tag actually used (the detected one when source was "auto"). */
        data class Ok(val translated: String, val sourceUsed: String) : Result
        /** The target language pack is not on the phone yet (one-tap Wi-Fi download). */
        data class ModelMissing(val target: String) : Result
        /** Human-readable failure (never a guessed translation). */
        data class Error(val message: String) : Result
    }

    /**
     * Translate [text] from [source] ("auto" to detect) to
     * [target]. Downloads the needed packs first (Wi-Fi-only);
     * when a pack cannot be downloaded, the result is
     * [Result.ModelMissing] so the engine can offer the download
     * instead of failing silently.
     */
    suspend fun translate(text: String, source: String, target: String): Result {
        val srcTag = TranslatePolicy.normalizeTag(source)
        val dstTag = TranslatePolicy.normalizeTag(target)
        if (!TranslatePolicy.isValidText(text)) {
            return Result.Error("Translate karne wala text khaali hai ya bahut lamba (500 akshar se kam rakho).")
        }
        if (!TranslatePolicy.isValidPair(srcTag, dstTag)) {
            return Result.Error("Translation samajh nahi aaya — source aur target language sahi do (jaise 'hi' se 'en').")
        }
        val resolvedSource = if (srcTag == TranslatePolicy.AUTO) {
            detectLanguage(text) ?: return Result.Error("Language pehchan nahi paya — source language khud batao (jaise 'hi' ya 'en').")
        } else {
            srcTag
        }
        if (resolvedSource == dstTag) {
            return Result.Error("Dono language ek hi hain ('${TranslatePolicy.displayName(dstTag)}') — translate karne ko kuch nahi.")
        }
        val sourceLang = runCatching { TranslateLanguage.fromLanguageTag(resolvedSource) }.getOrNull()
            ?: return Result.Error("'${TranslatePolicy.displayName(resolvedSource)}' ka translation pack nahi milta — language tag check karo.")
        val targetLang = runCatching { TranslateLanguage.fromLanguageTag(dstTag) }.getOrNull()
            ?: return Result.Error("'${TranslatePolicy.displayName(dstTag)}' ka translation pack nahi milta — language tag check karo.")
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLang)
            .setTargetLanguage(targetLang)
            .build()
        val translator = Translation.getClient(options)
        try {
            val conditions = com.google.mlkit.common.model.DownloadConditions.Builder()
                .requireWifi()
                .build()
            val downloaded = runCatching { translator.downloadModelIfNeeded(conditions).await() }.isSuccess
            if (!downloaded) {
                return Result.ModelMissing(dstTag)
            }
            val translated = runCatching { translator.translate(text).await() }.getOrNull()
                ?: return Result.Error("Translation fail hua — dobara poochho.")
            return Result.Ok(translated, resolvedSource)
        } finally {
            runCatching { translator.close() }
        }
    }

    /** Detect the language of a text ("hi", "en", ...). Null when ML Kit cannot tell ("und" or an error). */
    private suspend fun detectLanguage(text: String): String? {
        val identifier = LanguageIdentification.getClient()
        return runCatching {
            val code = identifier.identifyLanguage(text).await()
            if (code == "und") null else code
        }.getOrNull()
    }
}
