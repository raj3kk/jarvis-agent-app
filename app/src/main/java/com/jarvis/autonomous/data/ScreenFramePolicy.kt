package com.jarvis.autonomous.data

/**
 * 1.68.0 (§8.2) — the publish rule for the retained screen
 * frame ("Screen dikhao"). Pure Kotlin, no Android — the
 * kotlinc+JUnit harness tests the rule, and both publish sites
 * (the Accessibility watcher's [readScreen] and the engine's
 * browser-tab fallback) call it, so the rule cannot drift
 * between the two paths.
 *
 * A frame is published ONLY when ALL of these hold:
 * - the screen was NOT excluded (OTP / banking / password /
 *   payment — the exclusion check runs BEFORE the copy, so an
 *   excluded frame never produces an image);
 * - the OCR text is NOT blank (an empty screen gets the honest
 *   "khali" line, no picture);
 * - the JPEG bytes exist and are non-empty (a corrupt/failed
 *   encode publishes nothing — the card is absent, never a
 *   placeholder).
 *
 * Anything else → null (the repository clears the published
 * frame, so no stale image ever stands under a refusal line).
 */
object ScreenFramePolicy {
    fun shouldPublish(
        excluded: Boolean,
        textBlank: Boolean,
        jpegBytes: ByteArray?
    ): Boolean =
        !excluded && !textBlank && jpegBytes != null && jpegBytes.isNotEmpty()
}
