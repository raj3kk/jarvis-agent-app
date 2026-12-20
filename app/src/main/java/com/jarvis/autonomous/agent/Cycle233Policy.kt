package com.jarvis.autonomous.agent

/**
 * 2.3.3 Lane-3 (plan CEO_PLAN_AGLA_RELEASE §3) — bina-ruke
 * long steps ke pure faisle. Wiring BrainAdapter/BrainWorkQueue
 * me asal hai; yahan sirf faisla + sach line, Android nahi.
 *
 * 1. LongTask233: step/budget paar kaam tukdo me checkpoint +
 *    resume, har tukde sach status.
 * 2. StuckRetry233: stuck par asal beech-rok (attempt cancel)
 *    + helper/retry doosre raaste se, cap ke saath.
 * 3. ParallelBaant233: kaam tukdo me baant, checker har tukde
 *    ka result jode, ek cancel par baki na mare.
 * 4. IdleFetch233: idle poll band, kaam-chalte poll alag sach,
 *    HubWs ping hisaab sach line.
 */

object LongTask233 {

    /** Ek kaam me zyada se zyada itne resume-tukde (quota seema). */
    const val MAX_CHUNKS = 3

    data class Checkpoint(
        val goal: String,
        val chunk: Int,
        val doneSummary: String,
        val remaining: String,
        val atMs: Long
    )

    private const val SEP = "\u001F"

    fun encode(cp: Checkpoint): String = listOf(
        cp.goal.take(300), cp.chunk.toString(),
        cp.doneSummary.take(600), cp.remaining.take(300),
        cp.atMs.toString()
    ).joinToString(SEP) { it.replace(SEP, " ") }

    fun decode(raw: String?): Checkpoint? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split(SEP)
        if (parts.size != 5) return null
        val chunk = parts[1].toIntOrNull() ?: return null
        val atMs = parts[4].toLongOrNull() ?: return null
        if (parts[0].isBlank() || chunk < 1) return null
        return Checkpoint(parts[0], chunk, parts[2], parts[3], atMs)
    }

    /** 2 ghante se purana checkpoint basi — resume nahi. */
    fun fresh(cp: Checkpoint, nowMs: Long): Boolean =
        nowMs - cp.atMs in 0..2 * 3600_000L

    /** Sirf lamba likha-kaam tukdo me badhega; media/chat nahi. */
    fun eligible(work: BrainWork): Boolean = work in setOf(
        BrainWork.RESEARCH, BrainWork.LONGTERM, BrainWork.WEBSITE,
        BrainWork.CODE, BrainWork.DETAILS)

    /**
     * Resume tabhi jab budget/timeout par aadha jawab catch hua
     * ho (state partial_catch_*) — pura jawab ya khaali fail par
     * tukda banana jhooth hoga. [chunk] = ab tak hue tukde.
     */
    fun shouldResume(work: BrainWork, state: String, chunk: Int): Boolean =
        eligible(work) && state.startsWith("partial_catch") &&
            chunk in 1..MAX_CHUNKS

    fun resumePrompt(cp: Checkpoint): String =
        "TUKDA-RESUME: Ye ek lambe kaam ka agla tukda hai.\n" +
            "Asal goal: ${cp.goal.take(300)}\n" +
            "Ho gaya hissa (dobara mat likho): ${cp.doneSummary.take(600)}\n" +
            "Baki kaam: ${cp.remaining.take(300)}\n" +
            "Sirf baki hissa pura karke do, ho gaya hissa dohrana mat."

    fun chunkStatusLine(chunk: Int): String =
        "Lamba kaam tukda $chunk chal raha hai bhai — " +
            "ho gaya hissa sambhal liya hai, baki wahi se aage badha raha hun."

    /** Tukde jodo; wahi text dobara aaye to dohra mat karo. */
    fun merge(done: String, next: String): String {
        val d = done.trim()
        val n = next.trim()
        return when {
            d.isBlank() -> n
            n.isBlank() || n == d || d.endsWith(n) -> d
            n.startsWith(d) -> n
            else -> "$d\n$n"
        }
    }
}

object StuckRetry233 {

    /** Signal aane ke baad itni khamoshi = atka, beech-rok. */
    const val SIGNAL_KE_BAAD_MS = 20_000L

    /**
     * 2.3.4 L3: shuru se bilkul khamoshi (koi partial/progress
     * signal nahi) par seema 20s — cold 60s gap band. Zinda
     * lane progress signal bhejti hai (signalAaya=true, seema
     * wahi 20s khamoshi); 20s tak ek bhi signal na aaye to
     * attempt atka mana jayega, beech-rok + helper/retry dusre
     * raaste se (aglaKadam, cap MAX_STUCK_CANCELS quota raksha).
     * Sach seema: bahut thandi lane ka pehla signal 20s se der
     * aaye to jhootha cancel ho sakta hai — retry usi ka ilaaj
     * hai, 60s andhere me atke rehna nahi.
     */
    const val BINA_SIGNAL_MS = 20_000L

    /** Bina-signal sach status itne par (cancel se pehle). */
    const val BINA_SIGNAL_STATUS_MS = 10_000L

    /**
     * Status ek baar, sirf bina-signal haalat me. Media par
     * nahi — generation me khamoshi aam hai aur cancel seema
     * 60s hai, 20s wali line wahan jhooth hogi.
     */
    fun shouldBinaSignalStatus(
        work: BrainWork, silenceMs: Long,
        signalAaya: Boolean, alreadySent: Boolean
    ): Boolean = work !in setOf(BrainWork.IMAGE, BrainWork.VIDEO,
        BrainWork.FILE) && !signalAaya && !alreadySent &&
        silenceMs >= BINA_SIGNAL_STATUS_MS

    fun binaSignalStatusLine(silenceMs: Long): String =
        "Pehla signal ${silenceMs / 1000} second se nahi aaya " +
            "bhai — lane atki lagti hai, 20 second tak na aaya " +
            "to supervisor rok kar dusre raaste se chalega."

    /** Image/video/file generation me partial nahi aata — 60s. */
    const val MEDIA_MS = 60_000L

    /** Ek kaam me stuck-cancel cap — uske baad sach blocker. */
    const val MAX_STUCK_CANCELS = 2

    fun silenceLimitMs(work: BrainWork, signalAaya: Boolean): Long =
        when {
            work in setOf(BrainWork.IMAGE, BrainWork.VIDEO,
                BrainWork.FILE) -> MEDIA_MS
            signalAaya -> SIGNAL_KE_BAAD_MS
            else -> BINA_SIGNAL_MS
        }

    /**
     * Beech-rok tabhi jab khamoshi seema paar ho AUR attempt
     * timeout seema se bada ho (chhota attempt khud timeout
     * par khatm hoga — watchdog bekaar nahi chalega).
     */
    fun shouldCancel(
        work: BrainWork, silenceMs: Long, signalAaya: Boolean,
        attemptTimeoutMs: Long
    ): Boolean {
        val limit = silenceLimitMs(work, signalAaya)
        return attemptTimeoutMs > limit && silenceMs >= limit
    }

    enum class Kadam { HELPER_SALAH_PHIR_RETRY, RETRY_ALT, SACH_BLOCKER }

    /** Stuck-cancel ke baad ka kadam, cap ke saath. */
    fun aglaKadam(stuckCancels: Int, work: BrainWork): Kadam = when {
        stuckCancels <= 1 -> Kadam.HELPER_SALAH_PHIR_RETRY
        stuckCancels == 2 -> Kadam.RETRY_ALT
        else -> Kadam.SACH_BLOCKER
    }

    fun cancelLine(silenceMs: Long): String =
        "Ye rasta ${silenceMs / 1000} second se atka tha bhai — " +
            "supervisor ne beech me rok diya, helper salah lekar " +
            "dusre raaste se chal raha hun."
}

object ParallelBaant233 {

    /** Ek saath zyada tukde = RAM/heat; cap pakka. */
    const val MAX_PARALLEL = 3

    data class Tukda(val id: Int, val label: String)

    data class TukdaResult(
        val id: Int, val label: String, val ok: Boolean, val text: String
    )

    data class Jod(val sabOk: Boolean, val line: String, val merged: String)

    /** Khaali/dohra hatao, cap lagao, kram wahi rakho. */
    fun baant(parts: List<String>): List<Tukda> =
        parts.map { it.trim() }.filter { it.isNotBlank() }
            .distinct().take(MAX_PARALLEL)
            .mapIndexed { i, label -> Tukda(i + 1, label) }

    /** Ek tukda cancel ho to baki zinda — unke id naam se. */
    fun survivors(cancelledId: Int, ids: List<Int>): List<Int> =
        ids.filter { it != cancelledId }

    /**
     * Checker jod: safal tukde jodo, fail tukda naam+wajah se
     * line me — partial ko sab-safal kabhi mat bolo.
     */
    fun checkerJod(results: List<TukdaResult>): Jod {
        val ok = results.filter { it.ok }
        val fail = results.filter { !it.ok }
        val merged = ok.joinToString("\n\n") { it.text.trim() }
            .trim()
        val line = when {
            results.isEmpty() -> "Koi tukda chala hi nahi bhai."
            fail.isEmpty() ->
                "Sab ${results.size} tukde ho gaye bhai, checker ne jod diya."
            ok.isEmpty() ->
                "Sab tukde fail hue bhai: " + fail.joinToString("; ") {
                    "${it.label.take(40)} — ${it.text.take(80)}"
                }
            else ->
                "${ok.size}/${results.size} tukde ho gaye bhai; " +
                    "fail tukda: " + fail.joinToString("; ") {
                        "${it.label.take(40)} — ${it.text.take(80)}"
                    }
        }
        return Jod(fail.isEmpty() && results.isNotEmpty(), line, merged)
    }
}

object IdleFetch233 {

    /** Poll sirf kaam chalte hue — idle me fetch 0. */
    fun pollChale(workRunning: Boolean): Boolean = workRunning

    /**
     * BrowserScreen stall-watchdog (1s poll) ka tick antar;
     * 0 = poll band (idle). Load chal raha / fresh tab load
     * shuru nahi / reload ke baad stall error abhi dikhna
     * baki — ye kaam hai, poll chale. Page pura load
     * (progress 100) ya stall error dikh chuka — idle, band.
     * Wiring BrowserScreen me hai (Lane-2), faisla yahan.
     */
    fun browserWatchdogTickMs(
        progress: Int, loadStarted: Boolean,
        alreadyReloaded: Boolean, stalledShown: Boolean
    ): Long = when {
        progress >= 100 && loadStarted -> 0L
        alreadyReloaded && stalledShown -> 0L
        else -> 1_000L
    }

    /**
     * HubWs ping hisaab sach: socket juda ho to keepalive ping
     * idle me bhi jata hai (half-open pakad ke liye) — ye
     * fetch nahi hai par chhupana bhi nahi; band ho to zero.
     */
    fun hubPingSachLine(connected: Boolean, intervalMs: Long): String =
        if (connected)
            "Hub socket juda hai — har ${intervalMs / 1000} second " +
                "ek chhota ping jata hai (connection zinda rakhne " +
                "ko), iske alawa idle me koi fetch nahi."
        else
            "Hub socket band hai — ping bhi band, idle me zero fetch."
}
