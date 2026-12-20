package com.jarvis.autonomous.live

import android.content.Context

/**
 * 2.3.7 L1: broadcast transition ka asal caller-driver.
 * 2.3.6 tak transition() ka caller 0 tha — broadcast taiyaar
 * hota tha, LIVE Studio se karna padta tha, STOP par complete
 * kabhi nahi jata tha. Ab:
 * - Go Live (confirm dialog ke baad) RTMP judte hi
 *   [BroadcastLifecycleDriver.awaitStreamAndGoLive] stream
 *   active hone ka intezaar karke transition "live" bhejta hai.
 * - Stop Live par [BroadcastLifecycleDriver.completeOnStop]
 *   transition "complete" bhejta hai (sirf jab broadcast asal
 *   LIVE hua ho; privacy-pause par kabhi nahi — resume wahi
 *   broadcast chalata hai).
 * Driver blocking hai — caller IO dispatcher par chalaye.
 * Stream key/token yahan aata hi nahi, log kahin nahi.
 */
object BroadcastTransitionPolicy {
    const val STATE_PREPARED = "prepared"
    const val STATE_LIVE = "live"
    const val STATE_COMPLETED = "completed"
    const val STATE_INVALID = "invalid"

    /** Taiyaar broadcast kitni der tak auto-LIVE ke layak hai.
     * Isse purana ho to Go Live use chhuega nahi (Studio sach) —
     * purani taiyaari par galti se public live na ho jaye. */
    const val PREPARED_MAX_AGE_MS = 12L * 60L * 60L * 1000L

    enum class GoLiveDecision { WAIT_STREAM, TRANSITION_LIVE, ALREADY_LIVE, GIVE_UP }

    /** streamStatus: inactive/ready/active/error (liveStreams).
     * lifeCycle: created/ready/testStarting/liveStarting/live/
     * complete/revoked (liveBroadcasts). */
    fun decideGoLive(streamStatus: String, lifeCycle: String): GoLiveDecision = when {
        lifeCycle == "live" || lifeCycle == "liveStarting" ->
            GoLiveDecision.ALREADY_LIVE
        lifeCycle == "complete" || lifeCycle == "revoked" ->
            GoLiveDecision.GIVE_UP
        streamStatus == "active" -> GoLiveDecision.TRANSITION_LIVE
        else -> GoLiveDecision.WAIT_STREAM
    }

    /** Auto-transition sirf taaza taiyaar broadcast par. Haath se
     * key badli gayi ho to state invalid ho jata hai (key aur
     * broadcast ka mel pakka nahi rehta). */
    fun shouldAutoTransition(state: String, preparedAtMs: Long, nowMs: Long): Boolean =
        state == STATE_PREPARED && preparedAtMs > 0L &&
            nowMs - preparedAtMs in 0..PREPARED_MAX_AGE_MS

    /** Complete sirf tab jab is session me broadcast asal LIVE
     * hua ho. Ready broadcast ko complete bhejna galat hai —
     * wo Studio me taiyaar pada rehta hai, sach bolna hai. */
    fun shouldComplete(state: String, liveConfirmed: Boolean): Boolean =
        liveConfirmed && (state == STATE_LIVE || state == STATE_PREPARED)
}

class BroadcastLifecycleDriver(private val api: BroadcastApi) {

    sealed class Outcome {
        object Live : Outcome()
        object AlreadyLive : Outcome()
        object Completed : Outcome()
        object AlreadyCompleted : Outcome()
        object Cancelled : Outcome()
        object NoToken : Outcome()
        data class Skipped(val sach: String) : Outcome()
        data class Failed(val sach: String) : Outcome()
    }

    /**
     * PREPARING -> live: pehle lifeCycle dekho (pehle se live ho
     * to kuch mat bhejo), phir stream active hone tak poll karo
     * (RTMP judna != YouTube stream active), tab transition
     * "live". invalidTransition aaye to lifeCycle dobara dekho —
     * live ho gaya ho to safal, warna poll jaari. Koshish seemit.
     */
    fun awaitStreamAndGoLive(
        broadcastId: String,
        streamId: String,
        maxAttempts: Int = 30,
        delayMs: Long = 2_000L,
        sleeper: (Long) -> Unit = { Thread.sleep(it) },
        isCancelled: () -> Boolean = { false },
    ): Outcome {
        if (broadcastId.isBlank()) return Outcome.Skipped("Taiyaar broadcast nahi hai.")
        when (val life = api.broadcastStatus(broadcastId)) {
            is YouTubeBroadcastClient.Result.NoToken -> return Outcome.NoToken
            is YouTubeBroadcastClient.Result.Ok -> when (
                BroadcastTransitionPolicy.decideGoLive("", life.value)
            ) {
                BroadcastTransitionPolicy.GoLiveDecision.ALREADY_LIVE ->
                    return Outcome.AlreadyLive
                BroadcastTransitionPolicy.GoLiveDecision.GIVE_UP ->
                    return Outcome.Failed(
                        "Taiyaar broadcast khatam ho chuka hai — naya broadcast banao.")
                else -> Unit
            }
            is YouTubeBroadcastClient.Result.HttpError ->
                if (life.code == 401) return Outcome.Failed(
                    YouTubeOAuthPolicy.errorSach(life.code, life.reason))
            is YouTubeBroadcastClient.Result.NetworkError -> Unit
        }
        repeat(maxAttempts) {
            if (isCancelled()) return Outcome.Cancelled
            val streamStatus = if (streamId.isBlank()) "" else when (
                val s = api.streamStatus(streamId)
            ) {
                is YouTubeBroadcastClient.Result.Ok -> s.value
                is YouTubeBroadcastClient.Result.NoToken -> return Outcome.NoToken
                else -> ""
            }
            if (streamStatus == "active") {
                when (val t = api.transition(broadcastId, "live")) {
                    is YouTubeBroadcastClient.Result.Ok -> return Outcome.Live
                    is YouTubeBroadcastClient.Result.NoToken -> return Outcome.NoToken
                    is YouTubeBroadcastClient.Result.HttpError -> {
                        if (t.code == 401) return Outcome.Failed(
                            YouTubeOAuthPolicy.errorSach(t.code, t.reason))
                        // invalidTransition: ya stream abhi pakka
                        // active nahi, ya broadcast pehle se live.
                        val life = api.broadcastStatus(broadcastId)
                        if (life is YouTubeBroadcastClient.Result.Ok &&
                            (life.value == "live" || life.value == "liveStarting")
                        ) return Outcome.AlreadyLive
                        if (!t.reason.contains("invalidTransition", true)) {
                            return Outcome.Failed(
                                YouTubeOAuthPolicy.errorSach(t.code, t.reason))
                        }
                    }
                    is YouTubeBroadcastClient.Result.NetworkError -> Unit
                }
            }
            if (isCancelled()) return Outcome.Cancelled
            sleeper(delayMs)
        }
        return Outcome.Failed(
            "YouTube stream active nahi hua — broadcast LIVE nahi hua. " +
                "Stream chal raha hai; YouTube Studio me jaakar LIVE karo ya Stop karke dobara koshish karo.")
    }

    /**
     * STOP -> complete: pehle lifeCycle (complete ho to kuch
     * nahi; ready ho to skip-sach), phir transition "complete",
     * network par seemit retry. Local stream band hona iska
     * intezaar kabhi nahi karta — caller pehle band karta hai.
     */
    fun completeOnStop(
        broadcastId: String,
        maxAttempts: Int = 3,
        delayMs: Long = 2_000L,
        sleeper: (Long) -> Unit = { Thread.sleep(it) },
    ): Outcome {
        if (broadcastId.isBlank()) return Outcome.Skipped("Taiyaar broadcast nahi hai.")
        when (val life = api.broadcastStatus(broadcastId)) {
            is YouTubeBroadcastClient.Result.NoToken -> return Outcome.NoToken
            is YouTubeBroadcastClient.Result.Ok -> when (life.value) {
                "complete", "revoked" -> return Outcome.AlreadyCompleted
                "live", "liveStarting", "testStarting" -> Unit
                else -> return Outcome.Skipped(
                    "Broadcast LIVE hua hi nahi tha — YouTube par taiyaar pada hai, " +
                        "Studio me hata sakte ho.")
            }
            is YouTubeBroadcastClient.Result.HttpError ->
                if (life.code == 401) return Outcome.Failed(
                    YouTubeOAuthPolicy.errorSach(life.code, life.reason))
            is YouTubeBroadcastClient.Result.NetworkError -> Unit
        }
        repeat(maxAttempts) { attempt ->
            when (val t = api.transition(broadcastId, "complete")) {
                is YouTubeBroadcastClient.Result.Ok -> return Outcome.Completed
                is YouTubeBroadcastClient.Result.NoToken -> return Outcome.NoToken
                is YouTubeBroadcastClient.Result.HttpError -> {
                    val life = api.broadcastStatus(broadcastId)
                    if (life is YouTubeBroadcastClient.Result.Ok &&
                        life.value == "complete"
                    ) return Outcome.AlreadyCompleted
                    if (!t.reason.contains("invalidTransition", true)) {
                        return Outcome.Failed(
                            YouTubeOAuthPolicy.errorSach(t.code, t.reason))
                    }
                }
                is YouTubeBroadcastClient.Result.NetworkError -> Unit
            }
            if (attempt < maxAttempts - 1) sleeper(delayMs)
        }
        return Outcome.Failed(
            "YouTube par broadcast band nahi hua — YouTube Studio se End karo.")
    }
}

/**
 * Taiyaar broadcast ka record (plain prefs — isme koi secret
 * nahi: broadcast/stream id, chat id, RTMPS address, state).
 * Stream key sirf LiveStreamKeyStore (encrypted) me rehti hai,
 * bind safal hone ke baad hi wahan jati hai.
 */
object BroadcastStore {
    private const val FILE = "jarvis_live_broadcast"

    data class Prepared(
        val broadcastId: String,
        val streamId: String,
        val chatId: String,
        val rtmpsAddress: String,
        val preparedAtMs: Long,
        val state: String,
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun savePrepared(
        context: Context,
        broadcastId: String,
        streamId: String,
        chatId: String,
        rtmpsAddress: String,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        runCatching {
            prefs(context).edit()
                .putString("broadcast_id", broadcastId)
                .putString("stream_id", streamId)
                .putString("chat_id", chatId)
                .putString("rtmps", rtmpsAddress)
                .putLong("prepared_at", nowMs)
                .putString("state", BroadcastTransitionPolicy.STATE_PREPARED)
                .apply()
        }
    }

    fun load(context: Context): Prepared? = runCatching {
        val p = prefs(context)
        val id = p.getString("broadcast_id", "") ?: ""
        if (id.isBlank()) null else Prepared(
            broadcastId = id,
            streamId = p.getString("stream_id", "") ?: "",
            chatId = p.getString("chat_id", "") ?: "",
            rtmpsAddress = p.getString("rtmps", "") ?: "",
            preparedAtMs = p.getLong("prepared_at", 0L),
            state = p.getString("state", "") ?: "",
        )
    }.getOrNull()

    private fun setState(context: Context, state: String) {
        runCatching { prefs(context).edit().putString("state", state).apply() }
    }

    fun markLive(context: Context) =
        setState(context, BroadcastTransitionPolicy.STATE_LIVE)

    fun markCompleted(context: Context) =
        setState(context, BroadcastTransitionPolicy.STATE_COMPLETED)

    /** Haath se YouTube key badli/hatayi gayi — taiyaar broadcast
     * aur key ka mel ab pakka nahi, auto-transition band. */
    fun invalidate(context: Context) =
        setState(context, BroadcastTransitionPolicy.STATE_INVALID)
}
