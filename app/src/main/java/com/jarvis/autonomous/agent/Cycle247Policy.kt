package com.jarvis.autonomous.agent

/** 2.4.7 pure faisla — har tick ka asal caller service/engine me. */
object Cycle247Policy {

    /** Wake-lock sirf asal kaam par: idle = release, renewal band.
     * Mic sun raha ho to kaam hai (wake-word bina lock marega). */
    fun wakeLockChahiye247(
        liveActive: Boolean,
        engineKaam: Boolean,
        micSunRaha: Boolean
    ): Boolean = liveActive || engineKaam || micSunRaha

    /** Renewal kinara: lock held par kaam band = renew NAHI,
     * release karo; kaam hai tabhi renew. */
    enum class WakeKadam247 { RENEW, RELEASE, ACQUIRE, KUCH_NAHI }

    fun wakeKadam247(held: Boolean, kaam: Boolean): WakeKadam247 =
        when {
            held && kaam -> WakeKadam247.RENEW
            held && !kaam -> WakeKadam247.RELEASE
            !held && kaam -> WakeKadam247.ACQUIRE
            else -> WakeKadam247.KUCH_NAHI
        }

    /** Epoch marker line-identity: marker sirf wahi line roke
     * jiske liye bana tha — global timestamp doosri line ko
     * galti se nahi rokega. lineId khaali = purana vyavhaar
     * nahi, fail-closed band (identity bina daava nahi). */
    fun epochDrop247(
        markerLineId: String,
        lineId: String,
        markerEpoch: Long,
        lineEpoch: Long
    ): Boolean =
        markerLineId.isNotBlank() && markerLineId == lineId &&
            markerEpoch > lineEpoch

    /** STOP note kram: pehle STOP sach, phir line kahan hai —
     * ulta kram user ko pehle "chat me hai" sunata tha. */
    fun stopNote247(lineChatMeHai: Boolean): String =
        if (lineChatMeHai) {
            "STOP dab gaya bhai, isliye ye line boli nahi gayi — " +
                "poori line chat me hai."
        } else {
            "STOP dab gaya bhai, isliye ye line boli nahi gayi."
        }

    /** Canvas-dialog seema: keyword list node text par hi chalta
     * hai; canvas (node khaali) par dialog dikhe to package
     * badla/elements aaye bina pakad nahi — seema sach naam.
     * Fresh recheck har gesture (tap/swipe/multi) se pehle. */
    fun gestureFreshBand247(
        freshPackage: String?,
        prePackage: String,
        freshSensitive: Boolean?,
        freshElementsEmpty: Boolean,
        canvasMode: Boolean
    ): Boolean = when {
        freshPackage == null -> true
        freshPackage == "unknown" -> true
        freshPackage != prePackage -> true
        freshSensitive != false -> true
        canvasMode && !freshElementsEmpty -> true
        else -> false
    }

    fun canvasSeemaLine247(): String =
        "Sach seema bhai: canvas game me dialog ke shabd node " +
            "se nahi dikhte — package badle ya node aaye tabhi " +
            "pakad hota hai, isliye har tap/swipe se turant " +
            "pehle fresh jaanch hoti hai aur shaq par gesture " +
            "ruk jata hai."

    /** Selling Err wajah: Err aaye to wajah naam se, "confirm
     * karo" ghuma-phira nahi. Wajah khaali = unknown sach. */
    fun sellingErrLine247(wajah: String?): String {
        val w = wajah?.trim().orEmpty()
        return if (w.isEmpty()) {
            "Payment haalat abhi confirm nahi ho payi bhai " +
                "(wajah server se nahi mili) — paisa mat bhejo, " +
                "thodi der me dobara dekho."
        } else {
            "Payment haalat confirm nahi ho payi bhai: $w — " +
                "paisa mat bhejo, thodi der me dobara dekho."
        }
    }

    /** App-jod ticket faisla (CEO): backend banne tak app ke
     * andar jawab ka vaada band; hub ticket hi asal rasta,
     * naam se. Naya backend bina user haan/public nahi. */
    fun appJodFaislaLine247(): String =
        "Faisla pakka bhai: app ke andar support jawab abhi " +
            "nahi aayega (backend jod baki hai) — hub support " +
            "page par ticket banao, jawab wahi 'Mere ticket' " +
            "me milega."

    /** YouTube GCP user setup naam se + refresh seema. */
    fun youtubeSetupLine247(): String =
        "YouTube Live ke liye GCP setup tumhara kadam hai " +
            "bhai: Google Cloud project, YouTube Data API v3 " +
            "ON, OAuth consent + client, phir Jarvis me " +
            "Connect. Refresh token nahi hai — token ~55 min " +
            "chalta hai, expire par dobara Connect karna hoga; " +
            "screen band ho to chupke refresh nahi hoga."

    /** 2.4.7 move-only Engine se. */
    fun isOnline247(context: android.content.Context): Boolean {
        return try {
            val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        } catch (e: Exception) {
            // A-M7: a connectivity-check throw must NEVER assume
            // online — a failed check means "unknown", and the safe
            // reading is offline (pause, warn, do not complete).
            com.jarvis.autonomous.data.JarvisStateRepository.addLog("isOnline check failed (${e.message}) — treating as offline.")
            false
        }
    }
}
