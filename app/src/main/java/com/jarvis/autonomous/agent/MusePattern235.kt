package com.jarvis.autonomous.agent

/**
 * 2.3.5 — Muse-pattern bandhan (Audit D P1-P5, pattern samajh
 * ke, code copy nahi). Ek browser kai tab wala order isi se
 * juda hai: window=task, tab uske haath, profile shared.
 * Baki sanrachna (MemoryMap, tool schema, ApprovalCard,
 * engine kaatna) 2.3.6 sach partial naam se.
 */
object MusePattern235 {

    const val PARTIAL_236 =
        "2.3.6 partial naam se: MemoryMap ek jagah, tool schema " +
            "+ deferred prompt, ek ApprovalCard, engine tukdo me " +
            "kaatna, run-history sach, upkeep halka."

    /** 2.3.7 L4 + checker-fix sach: upkeep runner (lock ke
     * saath) + BLOCKED producer (purana-plan guard) + gate
     * record + FactRecord store/delete/citation UI + deferred
     * planner call-site (LlmClient) asal caller ke saath.
     * Baki naam se partial — engine poora kaatna,
     * BrainSettingsCard gate record UI, DELEGATE/UPDATE_PLAN/
     * HIDDEN_DISPLAY_RUN plan handler. */
    const val PARTIAL_237 =
        "2.3.7 partial naam se: engine poora kaatna baki " +
            "(pehla tukda EngineUpkeep237), BrainSettingsCard " +
            "gate record UI baki, teen plan handler baki. " +
            "Deferred planner call-site, citation UI aur fact " +
            "delete lag chuke hain."

    // ---- P1 TaskWindow bandhan ----
    enum class WindowDecision {
        /** Wahi window continue — context wahi, restart nahi. */
        CONTINUE_SAME,
        /** Naya kaam, nayi window/tab. */
        NEW_WINDOW,
        /** Background kaam user ke foreground tab ko kabhi na ghumaye. */
        HIJACK_BAND
    }

    fun windowDecision(
        taskId: String?,
        existingWindowTaskId: String?,
        isBackgroundWork: Boolean,
        targetIsUserForegroundTab: Boolean
    ): WindowDecision = when {
        isBackgroundWork && targetIsUserForegroundTab ->
            WindowDecision.HIJACK_BAND
        !taskId.isNullOrBlank() && taskId == existingWindowTaskId ->
            WindowDecision.CONTINUE_SAME
        else -> WindowDecision.NEW_WINDOW
    }

    /** Window-id kaam ke purpose se bandha, sthir. */
    fun windowId(purpose: String): String {
        val slug = purpose.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-").trim('-')
            .take(32).ifBlank { "kaam" }
        return "win-$slug"
    }

    // ---- P2 StatusBus ek sach ----
    data class StatusRecord(
        val lane: String,
        val haal: String,
        val atMs: Long,
        val agliChaal: String = ""
    ) {
        fun line(): String =
            "[$lane] $haal" +
                if (agliChaal.isBlank()) "" else " — agli: $agliChaal"
    }

    /**
     * Ek hi status record: har lane yahi likhe, HUD/chat/voice
     * yahi padhe. Haal badle tabhi naya record (filler band).
     */
    object StatusBus {
        @Volatile private var last: StatusRecord? = null
        private val history = ArrayDeque<StatusRecord>()

        @Synchronized
        fun publish(
            lane: String, haal: String,
            agliChaal: String = "",
            atMs: Long = System.currentTimeMillis()
        ): Boolean {
            val rec = StatusRecord(lane, haal, atMs, agliChaal)
            if (last?.lane == lane && last?.haal == haal) return false
            last = rec
            history.addLast(rec)
            while (history.size > 30) history.removeFirst()
            return true
        }

        fun current(): StatusRecord? = last
        @Synchronized fun recent(): List<StatusRecord> =
            history.toList()
        @Synchronized fun clearForTest() {
            last = null; history.clear()
        }
    }

    // ---- P3 Brief+Checker typed ----
    data class TypedSaboot(
        val kind: String, // test|file|status|screen
        val ref: String,
        val ok: Boolean
    )

    data class CheckerVerdict(val pass: Boolean, val wajah: String)

    /** Khaali/adhura saboot par pass kabhi nahi. */
    fun checkerTyped(saboot: List<TypedSaboot>): CheckerVerdict {
        if (saboot.isEmpty()) {
            return CheckerVerdict(false,
                "Checker: saboot khaali — done nahi mana.")
        }
        val kamzor = saboot.filter { !it.ok || it.ref.isBlank() }
        return if (kamzor.isEmpty()) {
            CheckerVerdict(true,
                "Checker: ${saboot.size} typed saboot pass.")
        } else {
            CheckerVerdict(false,
                "Checker: kamzor saboot " +
                    kamzor.joinToString(", ") { "${it.kind}:${it.ref}" } +
                    " — done nahi mana.")
        }
    }

    // ---- P4 DeliveryGate ----
    /**
     * Checklist tick + report line bina "delivered" ghoshna
     * nahi; delivered aur phone-verified alag shabd hamesha.
     */
    fun deliveryLine(
        version: String,
        checklistTicked: Int,
        checklistTotal: Int,
        reportReady: Boolean,
        phoneVerified: Boolean
    ): String = when {
        !reportReady || checklistTotal <= 0 ||
            checklistTicked < checklistTotal ->
            "$version abhi delivered nahi bhai — checklist " +
                "$checklistTicked/$checklistTotal, report " +
                (if (reportReady) "taiyaar" else "baki") + " hai."
        phoneVerified ->
            "$version delivered + phone-verified hai bhai."
        else ->
            "$version delivered hai bhai — phone-verified abhi " +
                "nahi, phone proof naam se baki hai. Install OVER " +
                "karna, uninstall kabhi nahi."
    }

    // ---- P5 Raasta-badal table ----
    enum class Atka { FETCH_FAIL, LANE_FAIL, LIVE_FAIL, MODEL_FAIL, BANDISH }

    /**
     * Pehle se likhi table: ek raasta band to dusra, par
     * bandish (captcha/OTP/paise/delete) par badlav nahi —
     * rukna + user ko naam se batana.
     */
    fun raastaBadal(atka: Atka): String = when (atka) {
        Atka.FETCH_FAIL ->
            "Fetch fail — asal browser tab me khol kar dekho; " +
                "fetch fail login-block ka saboot nahi hai."
        Atka.LANE_FAIL ->
            "Lane fail — dusri lane (guest/AI Mode) se koshish, " +
                "status me badlav dikhega."
        Atka.LIVE_FAIL ->
            "Live fail — Swara se baat, wajah ke saath, chup kabhi nahi."
        Atka.MODEL_FAIL ->
            "Model fail — fallback lane, jawab sach naam ke saath."
        Atka.BANDISH ->
            "Bandish hai (captcha/OTP/paise/delete) — raasta " +
                "badal kar ghusna nahi, ruk kar user ko batao."
    }
}
