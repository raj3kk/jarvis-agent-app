package com.jarvis.autonomous.agent

/**
 * 2.3.2 CEO Phase 1 chhota asal hissa: checkpoint likhna +
 * restart card + supervisor attempt-cancel faisla + HUD drag
 * bounds. Pura verifier loop 2.4.0 ka hai (CEO plan) — yahan
 * sirf itna ki lamba kaam chup mare nahi: har attempt par
 * checkpoint disk par, process mare to khulte hi adhura kaam
 * card dikhe, atka attempt beech me cancel hoke agla rasta
 * chale. Pure Kotlin — store JarvisBrain/MainActivity me.
 */
object TaskCheckpoint232 {

    data class Checkpoint(
        val work: String,
        val goal: String,
        val attempt: Int,
        val lastOutcome: String,
        val atMs: Long
    )

    private const val SEP = "\u001F"

    fun encode(cp: Checkpoint): String = listOf(
        cp.work, cp.goal.take(300), cp.attempt.toString(),
        cp.lastOutcome.take(200), cp.atMs.toString()
    ).joinToString(SEP) { it.replace(SEP, " ") }

    fun decode(raw: String?): Checkpoint? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(SEP)
        if (parts.size != 5) return null
        val attempt = parts[2].toIntOrNull() ?: return null
        val atMs = parts[4].toLongOrNull() ?: return null
        if (parts[0].isBlank() || parts[1].isBlank()) return null
        return Checkpoint(parts[0], parts[1], attempt, parts[3], atMs)
    }

    /** 2 ghante se purana checkpoint card nahi banega (basi kaam). */
    fun fresh(cp: Checkpoint, nowMs: Long): Boolean =
        nowMs - cp.atMs in 0..2 * 3600_000L

    fun restartCardLine(cp: Checkpoint): String =
        "Bhai, ek kaam adhura ruka tha: \"${cp.goal.take(120)}\" " +
            "(koshish ${cp.attempt}, aakhiri haalat: " +
            "${cp.lastOutcome.take(80)}). Bolo to wahi se " +
            "aage badhau, ya chhod dun?"

    /**
     * Supervisor attempt-cancel: pehla stuck episode sirf
     * status; dusra episode ya 60s se zyada atka = chal raha
     * attempt cancel, agla rasta (retry/helper/alternative)
     * turant. Attempt timeout (90-600s) tak atka rehna band.
     */
    fun shouldCancelAttempt(stuckEpisodes: Int, stuckForMs: Long): Boolean =
        stuckEpisodes >= 2 || stuckForMs >= 60_000L

    /** HUD drag bounds: view screen ke andar hi rahe. */
    fun clampHud(x: Int, screen: Int, view: Int): Int {
        val max = (screen - view).coerceAtLeast(0)
        return x.coerceIn(0, max)
    }
}
