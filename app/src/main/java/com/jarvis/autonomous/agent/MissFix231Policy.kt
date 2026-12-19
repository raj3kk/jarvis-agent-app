package com.jarvis.autonomous.agent

/**
 * 2.3.1-PRO vc181 — Miss-fix policy (pure, wiring test ke saath).
 * Audit A/B/C 2026-12-19: policy-only nahi — har function ka
 * asal call-site hai (HUD, media finish, helper, key line,
 * SDK captcha/model, settings, memory, transcript).
 */
object MissFix231Policy {

    // ---- HUD live line (P0 clear bug) ----
    /** Status line (bina "Naam:" prefix) ek hi rahegi — nayi purani
     *  ko badlegi, jama nahi hogi. "" status saaf karega, naam wali
     *  subagent linein bani rahengi. */
    fun hudUpdate(existing: List<String>, line: String): List<String> {
        val clean = line.trim().take(90)
        val isStatus = clean.isNotBlank() && !clean.contains(":")
        val kept = existing.filter { old ->
            when {
                clean.isBlank() -> old.contains(":")
                isStatus -> old.contains(":")
                else -> old.substringBefore(":") != clean.substringBefore(":")
            }
        }
        val out = if (clean.isBlank()) kept else kept + clean
        return out.takeLast(4)
    }

    // ---- Media finish (P0) ----
    fun newMediaUrls(baseline: Collection<String>, current: List<String>): List<String> {
        val base = baseline.toSet()
        return current.filter { it.isNotBlank() && it !in base }.distinct()
    }

    /** Text bina bhi media-ready + sthir (2 poll) + generating band = finish. */
    fun mediaFinishReady(
        kind: String, newMedia: List<String>,
        mediaStableCount: Int, generating: Boolean
    ): Boolean {
        if (kind != "image" && kind != "video") return false
        if (generating) return false
        val ready = newMedia.any {
            OwnBrainPolicy.mediaKind(it) == kind || it.startsWith("blob:") ||
                it.startsWith("data:")
        }
        return ready && mediaStableCount >= 2
    }

    // ---- Helper salah -> action (duplicate resend band) ----
    enum class HelperAction { WAIT, CLOSE_POPUPS, RESEND_ONCE, NO_RESEND }

    fun helperAction(salah: String): HelperAction {
        val s = salah.lowercase()
        return when {
            s.isBlank() -> HelperAction.NO_RESEND
            listOf("dobara bhejo", "phir bhejo", "resend", "retry",
                "again send", "dobara try").any { s.contains(it) } ->
                HelperAction.RESEND_ONCE
            listOf("popup", "band karo", "close", "dismiss", "cookie")
                .any { s.contains(it) } -> HelperAction.CLOSE_POPUPS
            listOf("rukho", "ruko", "wait", "intezaar", "thodi der")
                .any { s.contains(it) } -> HelperAction.WAIT
            else -> HelperAction.NO_RESEND
        }
    }

    // ---- Live default (P0 marna band) ----
    /** Session band karna default band karna NAHI hai. Default sirf
     *  Settings toggle badlega; manual stop/task/mic-off pref nahi chhuege. */
    fun liveDefaultAfterSessionStop(prefEnabled: Boolean): Boolean = prefEnabled

    // ---- Key sach line (P1 jhooth band) ----
    enum class KeyState { NAYI_BANI, PURANI_VERIFY, FAIL, NAHI }

    fun keySuccessLine(state: KeyState, pendingDone: Boolean): String =
        "Teeno login ho gaya bhai — Gemini, Flow, ChatGPT." +
            when (state) {
                KeyState.NAYI_BANI -> " API key bhi khud ban ke set ho gayi."
                KeyState.PURANI_VERIFY ->
                    " Pehle wali API key check karke sahi mili, wahi rakhi hai."
                KeyState.FAIL ->
                    " API key abhi set nahi ho payi — wajah upar di hai."
                KeyState.NAHI -> ""
            } +
            if (pendingDone) " Ruka hua kaam bhi pura kar diya." else ""

    // ---- SDK captcha / model (P1) ----
    /** Captcha ke baad wahi sawal ek baar dobara — dusri baar captcha
     *  aaye to human_required sach, loop nahi. */
    fun captchaRetryAllowed(captchaRetriesDone: Int): Boolean =
        captchaRetriesDone < 1

    fun deepAsked(prompt: String): Boolean {
        val p = prompt.lowercase()
        return listOf("deep think", "gehri soch", "thinking model",
            "pro model", "deep research", "gehra jawab").any { p.contains(it) }
    }

    // ---- Settings asal (P1) ----
    /** "ratio=9:16;count=x1" -> map. Profile raw bhi isi roop me. */
    fun parseSettingsRaw(raw: String): Map<String, String> =
        raw.split(";").mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null
            else part.substring(0, i).trim() to part.substring(i + 1).trim()
        }.filter { it.first.isNotBlank() && it.second.isNotBlank() }.toMap()

    fun flowSettingsPromptSuffix(settings: Map<String, String>): String {
        if (settings.isEmpty()) return ""
        val parts = settings.entries.joinToString(", ") { "${it.key}: ${it.value}" }
        return "\n(Flow settings lagu karo: $parts)"
    }

    fun chatSettingsPromptSuffix(settings: Map<String, Any?>): String {
        val clean = settings.entries
            .filter { it.value != null && it.value.toString().isNotBlank() }
        if (clean.isEmpty()) return ""
        return "\n(Settings lagu karo: " +
            clean.joinToString(", ") { "${it.key}: ${it.value}" } + ")"
    }

    // ---- Memory pattern (P1 dedup + kaam-anusar) ----
    fun patternLine(
        provider: String, kind: String, mediaCount: Int, textLen: Int
    ): String =
        "$provider par $kind kaam apni lane se pura hua " +
            "(media $mediaCount, jawab $textLen akshar); turant fetch " +
            "se pakda gaya, $kind kaam me yahi lane pehle chalao."

    // ---- Live transcript jodna (P2 spam band) ----
    fun transcriptJoin(prev: String, next: String): String {
        val a = prev.trim(); val b = next.trim()
        if (a.isBlank()) return b
        if (b.isBlank() || a.endsWith(b)) return a
        if (b.startsWith(a)) return b
        return "$a $b"
    }

    // ---- Fast naap (daava nahi, number) ----
    fun timingLine(work: BrainWork, firstPartialMs: Long, totalMs: Long): String =
        "Samay naap: ${work.name} pehla jawab ${firstPartialMs}ms, " +
            "pura ${totalMs}ms."
}
