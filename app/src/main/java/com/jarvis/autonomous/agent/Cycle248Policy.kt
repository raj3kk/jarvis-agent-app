package com.jarvis.autonomous.agent

/** 2.4.8 pure faisle — har naam ka asal caller service/engine/
 *  receiver me hai, test Cycle248Test pin karta hai. */
object Cycle248Policy {

    /** Wake-lock signal poora: live/engine/mic-loop/wake-word/
     *  one-shot/TTS me se ek bhi, ya grace bacha ho = chahiye.
     *  2.4.7 me wake/one-shot/TTS gayab the — sunna/boli beech
     *  me lock chhut sakta tha. */
    fun wakeLockChahiye248(
        live: Boolean,
        engineKaam: Boolean,
        micLoop: Boolean,
        wakeWord: Boolean,
        oneShot: Boolean,
        ttsBolRaha: Boolean,
        graceBachaMs: Long
    ): Boolean = live || engineKaam || micLoop || wakeWord ||
        oneShot || ttsBolRaha || graceBachaMs > 0L

    const val WAKE_GRACE_MS: Long = 120_000L

    /** Grace bacha hisaab: aakhri kaam se kitna bacha. */
    fun graceBacha248(lastKaamAtMs: Long, nowMs: Long): Long =
        if (lastKaamAtMs <= 0L) 0L
        else (WAKE_GRACE_MS - (nowMs - lastKaamAtMs))
            .coerceAtLeast(0L)

    /** Boot kul deadline onReceive-start se: sync kaam jitna
     *  khaye, worker budget utna ghate. Kabhi negative nahi. */
    const val BOOT_KUL_BUDGET_MS: Long = 8_500L

    fun bootBachaMs248(shuruMs: Long, nowMs: Long): Long =
        (BOOT_KUL_BUDGET_MS - (nowMs - shuruMs)).coerceAtLeast(0L)

    /** Boot natija naam sach: timeout aur exception alag. */
    enum class BootNatija248 { OK, TIMEOUT, FAIL, RUKA }

    fun bootDiagnosticNaam248(
        natija: BootNatija248,
        kaam: String
    ): String = when (natija) {
        BootNatija248.OK -> "BOOT_248_OK_$kaam"
        BootNatija248.TIMEOUT -> "BOOT_248_TIMEOUT_$kaam"
        BootNatija248.FAIL -> "BOOT_248_FAIL_$kaam"
        BootNatija248.RUKA -> "BOOT_248_RUKA_$kaam"
    }

    /** Exception wajah chhoti + saaf (cap, control/newline hata). */
    fun bootWajah248(e: Throwable?): String {
        val raw = (e?.javaClass?.simpleName ?: "Unknown") +
            ": " + (e?.message ?: "")
        return saafCap248(raw, 160)
    }

    /** Selling Err detail cap: control/newline saaf, 180 akshar
     *  cap, kata ho to … sach se. "paisa mat bhejo" kayam. */
    fun sellingErrLine248(wajah: String?): String {
        val w = saafCap248(wajah?.trim().orEmpty(), 180)
        return if (w.isEmpty()) {
            "Payment haalat abhi confirm nahi ho payi bhai " +
                "(wajah server se nahi mili) — paisa mat bhejo, " +
                "thodi der me dobara dekho."
        } else {
            "Payment haalat confirm nahi ho payi bhai: $w — " +
                "paisa mat bhejo, thodi der me dobara dekho."
        }
    }

    fun saafCap248(raw: String, cap: Int): String {
        val saaf = raw.map { c ->
            if (c.isISOControl() || c == '\n' || c == '\r') ' '
            else c
        }.joinToString("")
            .replace(Regex("\\s+"), " ").trim()
        return if (saaf.length <= cap) saaf
        else saaf.take(cap).trimEnd() + "…"
    }

    /** Joystick/gesture fresh fail-closed: snap null, package
     *  unknown/badla, naya sensitive, ya beech-point sensitive
     *  = band. Approval sirf wahi sensitive par chale jiska
     *  label pehle wala hi ho (naya dialog chhup nahi sakta). */
    fun gestureBand248(
        prePackage: String?,
        freshPackage: String?,
        preSensitiveLabel: String?,
        freshSensitiveLabel: String?,
        beechSensitive: Boolean,
        approvalMila: Boolean
    ): Boolean = when {
        prePackage.isNullOrBlank() || prePackage == "unknown" ->
            true
        freshPackage.isNullOrBlank() ||
            freshPackage == "unknown" -> true
        freshPackage != prePackage -> true
        beechSensitive && !approvalMila -> true
        freshSensitiveLabel != null && !approvalMila -> true
        freshSensitiveLabel != null && approvalMila &&
            freshSensitiveLabel != preSensitiveLabel -> true
        else -> false
    }

    /** Ek hi sensitive-shabd sach (canvas keyword jad): pehle
     *  accessibility 8-phrase aur LiveHaath 13-shabd do list
     *  drift karti thi. Chhote shabd word-boundary se, taaki
     *  "display"/"payment" me "pay" galat na pakde — par
     *  "pay now"/"payment" apne phrase se pakde jayein. */
    val SENSITIVE_PHRASE_248: List<String> = listOf(
        "upi pin", "enter pin", "pay ₹", "send money",
        "confirm payment", "proceed to pay", "delete account",
        "uninstall", "pay now", "place order", "buy now",
        "payment", "otp", "password", "cvv", "pin code",
        "₹", "rs.", "kharido", "paisa bhejo"
    )
    val SENSITIVE_SHABD_248: List<String> = listOf(
        "pay", "delete", "confirm", "buy", "transfer",
        "withdraw", "purchase"
    )

    fun sensitiveLabel248(label: String?): Boolean {
        val l = label?.lowercase()?.trim().orEmpty()
        if (l.isEmpty()) return false
        if (SENSITIVE_PHRASE_248.any { l.contains(it) }) {
            return true
        }
        val shabd = l.split(Regex("[^a-z0-9₹]+"))
            .filter { it.isNotEmpty() }.toSet()
        return SENSITIVE_SHABD_248.any { it in shabd }
    }
}
