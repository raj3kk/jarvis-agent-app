package com.jarvis.autonomous.agent

/**
 * 2.3.2 C: 31 playbook skill ka EXECUTE_SKILL "playbook armed"
 * ok=true de deta tha bina kaam kiye — jhoothi safalta, DONE
 * usi par ban sakta tha. Ab armed = kaam BAKI: outcome ok=false,
 * summary me puri instructions + saaf nirdesh ki agla kadam
 * asal action ho. Wahi skill dobara armed maange to loop hai —
 * sach fail, teesri koshish nahi. Pure Kotlin.
 */
object PlaybookSach232 {

    data class ArmedOutcome(val ok: Boolean, val summary: String)

    /** Ek task me ek skill ek hi baar armed ho sakti hai. */
    fun mayArm(armedCountForSkill: Int): Boolean = armedCountForSkill < 1

    /**
     * Playbook padhne ka sach outcome. [instructions] puri —
     * 200-akshar katauti yahan nahi, chuni hui skill ki asal
     * baat planner tak puri jayegi.
     */
    fun armedOutcome(skillId: String, instructions: String): ArmedOutcome {
        val pura = instructions.trim().take(4000)
        return ArmedOutcome(
            ok = false,
            summary = "EXECUTE_SKILL('$skillId') -> playbook padh liya, " +
                "kaam abhi baki hai. Ye safalta NAHI hai — DONE mat bolo. " +
                "Agla kadam asal action se karo, in instructions par:\n" +
                pura
        )
    }

    fun loopFailLine(skillId: String): String =
        "EXECUTE_SKILL('$skillId') -> playbook dobara armed nahi hoga, " +
            "kaam asal action se karo ya sach blocker bolo."
}
