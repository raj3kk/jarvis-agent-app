package com.jarvis.autonomous.data

/**
 * 1.90.0-PRO (vc155) — Gmail/Drive search + unified Activity +
 * WS-reconnect/background residual + billing ready-state.
 *
 * Pure policy (JVM testable, koi Android import nahi):
 * - Gmail/Drive search user ke apne OAuth session se hi; Google
 *   juda na ho to imaandaar "connect nahi hai" — fake connected
 *   kabhi nahi. Query cap + saaf-suthra.
 * - Unified Activity: tasks / automations / watches / goals /
 *   tracking ek hi list me, samay ke hisaab se, filter ke saath.
 *   Koi nayi copy nahi banti — asli stores se padh kar dikhaya
 *   jaata hai, khaali ho to khaali hi dikhega.
 * - WS reconnect root-cause policy: hello_timeout jaisi aarzi
 *   bandish terminal nahi hai; asli auth bandish (bad signature,
 *   device disabled) par hi terminal latch. PONG deadline se
 *   half-open socket pakda jaata hai. Backoff jitter ke saath.
 * - Background imaandaari: FGS/backstop/boot/FCM jo hai wahi
 *   dikhega; literal 24/7 ka jhootha daava kabhi nahi.
 * - Billing ready-state: VPA unset imaandaar, activation gated
 *   jab tak server gate na khole; payment button tabhi jab
 *   server ready bole (abhi kabhi nahi).
 * SL-1..17 + speaking rules: pattern hi seekha jaata hai,
 * personal details kabhi hub par nahi.
 */
object GmailDriveActivity {

    // ---- Search query policy ----

    const val MAX_QUERY_CHARS = 200
    const val GMAIL_MAX_RESULTS = 10
    const val DRIVE_MAX_RESULTS = 50

    /** Query saaf: newline/control hatao, cap lagao. Khaali = list mode. */
    fun cleanQuery(raw: String): String =
        raw.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAX_QUERY_CHARS)

    fun clampGmailResults(n: Int): Int = n.coerceIn(1, GMAIL_MAX_RESULTS)
    fun clampDriveResults(n: Int): Int = n.coerceIn(1, DRIVE_MAX_RESULTS)

    /**
     * Google connection ki imaandaar haalat. Connected SIRF tab
     * jab hub ne ok + connected dono bole; configured-na-ho,
     * jawab-na-mile, ya connected=false — teeno alag dikhenge.
     */
    enum class GoogleState { CONNECTED, NOT_CONNECTED, NOT_CONFIGURED, UNKNOWN }

    fun googleState(ok: Boolean, connected: Boolean, configured: Boolean): GoogleState = when {
        !ok -> GoogleState.UNKNOWN
        connected -> GoogleState.CONNECTED
        !configured -> GoogleState.NOT_CONFIGURED
        else -> GoogleState.NOT_CONNECTED
    }

    fun googleStateLine(state: GoogleState, email: String?): String = when (state) {
        GoogleState.CONNECTED ->
            "Google juda hai" + if (!email.isNullOrBlank()) " ($email)" else ""
        GoogleState.NOT_CONNECTED ->
            "Google connect nahi hai — AI Brain > Google me Connect dabao. Bina connect ke Gmail/Drive search nahi chalega."
        GoogleState.NOT_CONFIGURED ->
            "Hub par Google OAuth configure nahi hai — setup baaki hai, search abhi nahi chalega."
        GoogleState.UNKNOWN ->
            "Google ki haalat pata nahi chali — pairing ya network check karke dobara dekho."
    }

    /** Search chal sakta hai ya nahi + wajah (imaandaar gate). */
    fun searchGate(state: GoogleState): String? = when (state) {
        GoogleState.CONNECTED -> null
        else -> googleStateLine(state, null)
    }

    // ---- Unified Activity ----

    enum class ActivityKind(val id: String, val label: String) {
        TASK("task", "Task"),
        AUTOMATION("automation", "Automation"),
        WATCH("watch", "Watch"),
        GOAL("goal", "Goal"),
        TRACKING("tracking", "Tracking");

        companion object {
            fun byId(id: String): ActivityKind? = entries.firstOrNull { it.id == id }
        }
    }

    data class ActivityItem(
        val kind: ActivityKind,
        val id: String,
        val title: String,
        val detail: String,
        val status: String,
        /** Sort key: aakhri badlav / aane wala samay (epoch ms, 0 = pata nahi). */
        val atMs: Long,
        /** Chalu/khula hai ya band/pura — upar dikhane ke liye. */
        val open: Boolean
    )

    /**
     * Ek jagah merge: khule pehle, phir samay ulta (naya pehle),
     * band/pure baad me. Duplicate (kind+id) ek hi baar.
     */
    fun mergeActivity(items: List<ActivityItem>): List<ActivityItem> =
        items.filter { it.id.isNotBlank() && it.title.isNotBlank() }
            .distinctBy { it.kind.id + "|" + it.id }
            .sortedWith(
                compareByDescending<ActivityItem> { it.open }
                    .thenByDescending { it.atMs }
                    .thenBy { it.title.lowercase() }
            )

    fun filterActivity(items: List<ActivityItem>, kind: ActivityKind?): List<ActivityItem> =
        if (kind == null) items else items.filter { it.kind == kind }

    fun activityCounts(items: List<ActivityItem>): Map<ActivityKind, Int> =
        ActivityKind.entries.associateWith { k -> items.count { it.kind == k } }

    fun activitySummaryLine(items: List<ActivityItem>): String {
        if (items.isEmpty()) {
            return "Abhi koi activity nahi hai — task, automation, watch, goal ya tracking bante hi yahan dikhega."
        }
        val open = items.count { it.open }
        return "Kul ${items.size} cheezein, $open chalu/khuli hain."
    }

    // ---- WS reconnect policy (root-cause fix) ----

    /**
     * Close reason terminal hai ya aarzi?
     * Root cause: pehle har 4401 terminal latch ho jaata tha —
     * hello_timeout (network dheema) bhi 1 ghante ke liye band.
     * Ab aarzi wajahen reconnect karengi; asli auth bandish
     * (bad_signature, device_disabled, device_not_found,
     * device_mismatch) par hi terminal.
     */
    fun isTerminalClose(code: Int, reason: String): Boolean {
        if (code == 403) return true // device_not_paired upgrade mana
        if (code != 4401) return false
        return when (reason.trim().lowercase()) {
            "hello_timeout", "stale_timestamp", "nonce_replay", "" -> false
            else -> true
        }
    }

    private val BACKOFF_MS = longArrayOf(5_000L, 10_000L, 20_000L, 30_000L)

    /**
     * Backoff jitter ke saath: base ka 80%..120%, cap 36s.
     * [jitter01] 0..1 bahar se (test me pakka, asal me random) —
     * saare phone ek saath hub par nahi tootenge.
     */
    fun backoffMs(attempt: Int, jitter01: Double): Long {
        val base = BACKOFF_MS[minOf(attempt.coerceAtLeast(0), BACKOFF_MS.lastIndex)]
        val j = jitter01.coerceIn(0.0, 1.0)
        return (base * (0.8 + 0.4 * j)).toLong().coerceIn(1_000L, 36_000L)
    }

    /** PING ke baad PONG ki deadline; isse zyada chup = half-open. */
    const val PONG_DEADLINE_MS = 90_000L

    fun isHalfOpen(lastPongOrMessageMs: Long, nowMs: Long): Boolean =
        lastPongOrMessageMs > 0 && nowMs - lastPongOrMessageMs > PONG_DEADLINE_MS

    // ---- Background / 24-7 imaandaari ----

    data class BackgroundFacts(
        val wsState: String,
        val wsAttempt: Int,
        val fgsRunning: Boolean,
        val backstopMinutes: Int,
        val autoStartOnBoot: Boolean,
        val fcmRegistered: Boolean,
        val paired: Boolean
    )

    /**
     * Jo hai wahi line-by-line. Literal 24/7 ka daava nahi —
     * Vivo/OEM band kar sakta hai, ye saaf likha rahega.
     */
    fun backgroundLines(f: BackgroundFacts): List<String> = listOf(
        "Hub connection: ${f.wsState}" +
            if (f.wsAttempt > 0) " (dobara judne ki koshish #${f.wsAttempt})" else "",
        if (f.fgsRunning) "Background service chalu hai."
        else "Background service band hai — app kholne par chalu hoga.",
        "Backstop har ${f.backstopMinutes} minute me jaanchta hai (network ho tab).",
        if (f.autoStartOnBoot) "Phone restart par auto-start chalu hai."
        else "Phone restart par auto-start band hai — chaahe to Phone Control me chalu karo.",
        if (f.fcmRegistered) "Push (FCM) registered hai — hub jaga sakta hai."
        else "Push (FCM) registered nahi hai — hub turant nahi jaga payega.",
        if (f.paired) "Device paired hai." else "Device paired nahi hai — hub wala kaam nahi chalega.",
        "Sach ye hai: phone ki battery/OEM setting Jarvis ko band kar sakti hai — " +
            "literal 24/7 ki guarantee koi app nahi de sakta. Upar wali jaanch hi asal haalat hai."
    )

    // ---- Billing ready-state ----

    data class BillingReady(
        val vpaConfigured: Boolean,
        val activation: String,
        val launch: String,
        val note: String,
        val gates: List<Pair<String, String>>
    )

    /**
     * Payment/activation tabhi jab server VPA set + activation
     * ready + launch khula bole. Ek bhi gated = band, imaandaar.
     */
    fun canActivate(b: BillingReady?): Boolean =
        b != null && b.vpaConfigured &&
            b.activation.equals("ready", ignoreCase = true) &&
            // 2.4.6 checker: launch khaali/unknown = fail-closed,
            // sirf spasht OPEN par khula (fail-open kinara band).
            b.launch.equals("OPEN", ignoreCase = true)

    fun billingLines(b: BillingReady?): List<String> {
        if (b == null) {
            return listOf(
                "Billing ki haalat hub se nahi mili — pairing/network check karo.",
                "Tab tak payment band hi maano; koi paisa mat bhejo."
            )
        }
        val lines = mutableListOf<String>()
        lines += if (b.vpaConfigured) "UPI VPA set hai (value yahan kabhi nahi dikhti)."
        else "UPI VPA abhi set nahi hai — admin panel se set hone tak payment chalu nahi hoga."
        lines += "Activation: ${b.activation} • Launch: ${b.launch}"
        if (b.note.isNotBlank()) lines += b.note
        lines += if (canActivate(b)) "Payment chalu karne ke liye taiyaar hai."
        else "Payment abhi band hai — gate khulne par hi chalu hoga, pehle paisa mat bhejo."
        b.gates.forEach { (gate, status) -> lines += "Gate $gate: $status" }
        return lines
    }
}
