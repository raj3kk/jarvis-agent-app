package com.jarvis.autonomous.browser

/**
 * 1.50.0-PRO (vc 115) — Browser agent P2: virtual-display /
 * hidden-background-screen SPIKE (plan §2, §8 P2(a) — Mika's
 * mechanism on Android 14+). Pure assessment + a CI-gated probe
 * ([VirtualDisplaySpike]); this file is the verdict, not a
 * feature.
 *
 * WHAT A VIRTUAL DISPLAY IS: DisplayManager.createVirtualDisplay
 * makes a second, hidden screen (its own Display + density).
 * An app can render its OWN content there (a WebView inside a
 * Presentation, or an ImageReader surface for capture) while the
 * user keeps the main screen. Android 14+ gives the virtual
 * display separate focus, so input on one screen does not steal
 * the other — that is the Mika property this spike checks.
 *
 * VERDICT (code + API level, phone proof still owed — see
 * BUILD_NOTES §2(a) and phone check V1):
 * - OWN WebView on a virtual display: VIABLE in principle
 *   (createVirtualDisplay + Presentation + WebView are all
 *   public APIs, no special permission for own content). The
 *   probe ([VirtualDisplaySpike.probe]) creates + releases the
 *   display; attaching a WebView via Presentation is the
 *   NEXT step, not proven here.
 * - THIRD-PARTY apps on the virtual display: NOT VIABLE without
 *   ADB/shell. Launching another app's Activity on a display
 *   needs `ActivityOptions.setLaunchDisplayId` (API 26+) from a
 *   context that may launch it — background activity launch is
 *   restricted, and Mika does it via one-time wireless-debug
 *   pairing. The unproven candidate for Jarvis is the Shizuku
 *   shell path (`am start --display <id>`); it is recorded
 *   here, not claimed.
 * - INPUT into a virtual display without Accessibility: the
 *   display gives EYES (capture), not HANDS. Injecting taps
 *   into another app's window still needs Accessibility or the
 *   Shizuku shell (P0) — the virtual display does not change
 *   that boundary.
 * - VIRTUAL_DISPLAY_FLAG_TRUSTED is NOT attempted: it needs
 *   system signature. The probe uses PUBLIC + OWN_CONTENT_ONLY
 *   only.
 */
object VirtualDisplayPolicy {

    enum class Verdict {
        /** Own WebView on a virtual display is viable in principle. */
        OWN_WEBVIEW_VIABLE,
        /** Third-party apps need ADB/shell — not viable from the app alone. */
        THIRD_PARTY_NEEDS_ADB,
        /** 1.65.0: third-party apps run via the helper process on its trusted virtual display. */
        THIRD_PARTY_VIA_HELPER,
        /** No launch-display support at all (API < 26). */
        NOT_VIABLE
    }

    data class Assessment(
        val verdict: Verdict,
        val apiLevel: Int,
        val separateFocus: Boolean,
        val notes: List<String>
    )

    /** Android 14: separate focus per display (Mika's key property). */
    const val MIN_API_SEPARATE_FOCUS: Int = 34

    /** setLaunchDisplayId arrived in API 26. */
    const val MIN_API_LAUNCH_DISPLAY: Int = 26

    /**
     * Assess the virtual-display mechanism for this phone.
     * [shizukuReady] names the unproven third-party candidate:
     * with Shizuku, `am start --display` MAY launch another
     * app's Activity on the display — recorded as a note, never
     * as a verdict, until the phone test proves it.
     * 1.65.0: [helperUp] names the PROVEN path — when the
     * helper process is alive with a trusted display, third-party
     * apps run on it (THIRD_PARTY_VIA_HELPER). The TRUSTED flag
     * is still never attempted by the app alone (system-only);
     * the helper resolves it by reflection and falls back to a
     * degraded non-trusted display with an honest reason.
     */
    fun assess(apiLevel: Int, shizukuReady: Boolean, helperUp: Boolean = false): Assessment {
        if (apiLevel < MIN_API_LAUNCH_DISPLAY) {
            return Assessment(
                verdict = Verdict.NOT_VIABLE,
                apiLevel = apiLevel,
                separateFocus = false,
                notes = listOf(
                    "API $apiLevel < 26: no setLaunchDisplayId — a virtual display cannot host activities at all."
                )
            )
        }
        val separateFocus = apiLevel >= MIN_API_SEPARATE_FOCUS
        val notes = ArrayList<String>()
        notes.add(
            if (separateFocus) "Android 14+ separate focus: the hidden screen keeps its own focus; the user keeps the main screen."
            else "API $apiLevel < 34: no separate focus — input on the virtual display can steal the main screen's focus."
        )
        notes.add("Own WebView via Presentation is viable in principle (public APIs, no special permission for own content).")
        if (helperUp) {
            notes.add("Third-party apps: RUN via the helper process on its trusted virtual display (one-time wireless-debugging pairing).")
        } else {
            notes.add(
                if (shizukuReady) "Third-party apps: unproven candidate is Shizuku shell `am start --display <id>` — phone test owed, not claimed."
                else "Third-party apps: need ADB/shell (Mika uses one-time wireless-debug pairing) — not viable from the app alone."
            )
        }
        notes.add("A virtual display gives EYES (capture), not HANDS — taps into another app still need Accessibility or the Shizuku shell (P0).")
        notes.add("VIRTUAL_DISPLAY_FLAG_TRUSTED is system-only and is never attempted by the app alone — the helper resolves it by reflection and degrades honestly when refused.")
        return Assessment(
            verdict = if (helperUp) Verdict.THIRD_PARTY_VIA_HELPER else Verdict.OWN_WEBVIEW_VIABLE,
            apiLevel = apiLevel,
            separateFocus = separateFocus,
            notes = notes
        )
    }
}
