package com.jarvis.autonomous.service

/**
 * 1.65.0-PRO (vc 130) — Phone Control §6.3: the compatibility
 * self-check.
 *
 * Runs on demand and after every helper restart; each line is
 * PASS / FAIL with the exact reason and the fix (deep-link
 * where one exists). Lines: (1) Android 14+ (separate focus
 * available); (2) wireless debugging reachable (paired, port
 * found); (3) helper process alive (UID 2000, handshake token
 * valid); (4) trusted virtual display created (flags verified,
 * or `degraded` with the reason); (5) Jarvis Accessibility ON
 * and bound (service instance non-null); (6) watchdog grant
 * held (WRITE_SECURE_SETTINGS verified by read-back); (7)
 * restricted-settings app-op allowed; (8) battery exemption
 * Unrestricted (existing check, reused); (9) FGS alive. A FAIL
 * never blocks the wizard — it names the step to redo. This is
 * the diagnostic surface the phone checks (§11) read.
 *
 * Pure evaluation half: [evaluate] takes a [Snapshot] of live
 * state (the Android collector builds it); the 9 lines are
 * deterministic from it. Pure Kotlin — no Android imports.
 */
object PhoneControlSelfCheck {

    /** The live state the check reads (built by the Android collector in PhoneControlScreen). */
    data class Snapshot(
        val apiLevel: Int,
        val wirelessDebuggingPaired: Boolean,
        val wirelessDebuggingPortFound: Boolean,
        val helperAlive: Boolean,
        val helperUid2000: Boolean,
        val displayId: Int,
        val displayTrusted: Boolean,
        val displayDegradedReason: String,
        val accessibilityOn: Boolean,
        val accessibilityBound: Boolean,
        val watchdogGrantHeld: Boolean,
        val restrictedSettingsAllowed: Boolean,
        val batteryUnrestricted: Boolean,
        val fgsAlive: Boolean
    )

    data class Line(
        val number: Int,
        val name: String,
        val passed: Boolean,
        /** The exact reason / fix (plain words, no codes in the UI). */
        val detail: String
    )

    data class Report(val lines: List<Line>) {
        val allPass: Boolean get() = lines.all { it.passed }
        /** The wizard's gate: lines 1–5 must pass before "ready" is claimed. */
        val wizardReady: Boolean get() = lines.filter { it.number <= 5 }.all { it.passed }
        val failedLines: List<Line> get() = lines.filter { !it.passed }
    }

    /** Evaluate the 9 lines from [snapshot]. Deterministic — the same snapshot always gives the same report. */
    fun evaluate(s: Snapshot): Report {
        val lines = listOf(
            Line(
                1, "Android 14+ (separate focus)",
                s.apiLevel >= 34,
                if (s.apiLevel >= 34) "Android ${s.apiLevel} — hidden display ka apna focus hai"
                else "Android ${s.apiLevel} < 14 — hidden display focus share karega; is phone par nahi hona chahiye"
            ),
            Line(
                2, "Wireless debugging reachable",
                s.wirelessDebuggingPaired && s.wirelessDebuggingPortFound,
                when {
                    !s.wirelessDebuggingPaired -> "Pair nahi hua — wizard se ek baar pair karo"
                    !s.wirelessDebuggingPortFound -> "Paired hai, lekin port nahi mila — Wi-Fi check karo aur Retry dabao"
                    else -> "Paired, port mila"
                }
            ),
            Line(
                3, "Helper process alive (UID 2000)",
                s.helperAlive && s.helperUid2000,
                when {
                    !s.helperAlive -> "Helper nahi chal raha — Phone Control se Restart karo"
                    !s.helperUid2000 -> "Helper UID 2000 nahi hai — helper galat tareeke se start hua"
                    else -> "Helper alive, handshake token valid"
                }
            ),
            Line(
                4, "Trusted virtual display",
                s.displayId >= 0 && s.displayTrusted,
                when {
                    s.displayId < 0 -> "Display bana hi nahi — helper restart karo"
                    !s.displayTrusted -> "Degraded: ${s.displayDegradedReason.ifBlank { "trusted flags refused" }} — hidden-display runs band hain"
                    else -> "Trusted display, id=${s.displayId}"
                }
            ),
            Line(
                5, "Jarvis Accessibility ON + bound",
                s.accessibilityOn && s.accessibilityBound,
                when {
                    !s.accessibilityOn -> "Accessibility OFF hai — wizard step 3 dekho (skip karke pairing ke baad khud ON hoga)"
                    !s.accessibilityBound -> "Setting ON hai, lekin service bound nahi — phone restart karo"
                    else -> "Accessibility ON aur bound hai"
                }
            ),
            Line(
                6, "Watchdog grant held",
                s.watchdogGrantHeld,
                if (s.watchdogGrantHeld) "WRITE_SECURE_SETTINGS grant verified (read-back)"
                else "Grant nahi hai — wizard se 'Grant karo' dobara chalao"
            ),
            Line(
                7, "Restricted-settings app-op allowed",
                s.restrictedSettingsAllowed,
                if (s.restrictedSettingsAllowed) "ACCESS_RESTRICTED_SETTINGS allow hai"
                else "App-op allow nahi hai — grant step dobara chalao"
            ),
            Line(
                8, "Battery exemption Unrestricted",
                s.batteryUnrestricted,
                if (s.batteryUnrestricted) "Battery Unrestricted hai — Vivo kill kam karega"
                else "Battery optimised hai — Settings se Unrestricted karo (Vivo kill karega)"
            ),
            Line(
                9, "Foreground service alive",
                s.fgsAlive,
                if (s.fgsAlive) "Foreground service chal rahi hai"
                else "Foreground service band hai — Jarvis kholo"
            )
        )
        return Report(lines)
    }
}
