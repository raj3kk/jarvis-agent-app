package com.jarvis.autonomous.voice

/**
 * 2.4.0 Swara simatna: PCM tap ka EK rasta. Pehle teen
 * jagah (call uplink, live stream, AEC far-end) seedha
 * SwaraTtsClient ke teen alag slot pakadti thi — duplicate
 * wiring teen file me. Ab sab yahi se lagta/hat-ta hai;
 * andar ke slot wahi purane hain, behaviour nahi badla
 * (owner-matched clear, drain thread par non-blocking —
 * listener bytes copy karke turant laute). System awaaz
 * is tap me nahi aati (sach kayam: fallback awaaz stream/
 * uplink me nahi jati).
 */
object AwaazTap240 {

    enum class Tap { CALL_UPLINK, LIVE_STREAM, FAR_END }

    /** PCM sunne wala: (bytes, sampleRateHz, channels). */
    fun interface PcmListener {
        fun onPcm(pcm: ByteArray, sampleRateHz: Int, channels: Int)
    }

    fun lagao(tap: Tap, listener: PcmListener, owner: Any?) {
        val wrap = SwaraTtsClient.FarEndListener { pcm, rate, ch ->
            listener.onPcm(pcm, rate, ch)
        }
        when (tap) {
            Tap.CALL_UPLINK ->
                SwaraTtsClient.setCallUplinkListener(wrap, owner)
            Tap.LIVE_STREAM ->
                SwaraTtsClient.setLiveStreamListener(wrap, owner)
            Tap.FAR_END ->
                SwaraTtsClient.setFarEndListener(wrap, owner)
        }
    }

    /** Fallback awaaz bolna bhi ek hi rasta (2.4.1):
     * LiveChat seedha client nahi pakadta. */
    suspend fun boloFallback(
        context: android.content.Context, text: String,
    ): Boolean = SwaraTtsClient.speak(context, text)

    /** 2.4.6 Swara simatna: voice/ ke bahar seedha client
     * call band — latch/reconnect/cleanup/failure yahi se.
     * Reason string waise ke waise, vyavhaar nahi badla. */
    fun latchSaaf(reason: String) =
        SwaraTtsClient.clearLatch(reason)

    fun fallbackReconnect() {
        SwaraTtsClient.resetConnection()
        SwaraTtsClient.clearLatch("settings-reset")
    }

    fun puranaModelSaaf(context: android.content.Context) =
        SwaraTtsClient.cleanupLegacyModelDir(context)

    fun fallbackFailure(): String? = SwaraTtsClient.lastFailure

    /** Sirf apna lagaya tap hat-ta hai (owner match). */
    fun hatao(tap: Tap, owner: Any?) {
        when (tap) {
            Tap.CALL_UPLINK ->
                SwaraTtsClient.clearCallUplinkListener(owner)
            Tap.LIVE_STREAM ->
                SwaraTtsClient.clearLiveStreamListener(owner)
            Tap.FAR_END ->
                SwaraTtsClient.clearFarEndListener(owner)
        }
    }
}
