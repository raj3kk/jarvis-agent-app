package com.jarvis.autonomous.live

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.jarvis.autonomous.agent.EkFallback238
import com.jarvis.autonomous.agent.LlmClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.voice.SwaraTtsClient

/**
 * 1.53.0 (Live L2 — Jarvis speaks + listens) — the live-chat
 * hub. The Live tab collects [messages]; [LiveStreamService]
 * starts/stops the poller with the stream.
 *
 * Flow: poll `liveChat/messages.list` server pollingInterval se while LIVE →
 * dedupe by id → show in the Live tab → worth-answering messages
 * (a question, or addressed to Jarvis) get a VOICE reply spoken
 * into the stream (LLM short answer → Swara TTS → the v1 tap).
 * A TEXT reply to the chat is never automatic: the Live tab's
 * "Chat me jawab do" button + confirm dialog is the SL-13
 * per-message approval, and only then does [postChatReply] call
 * `liveChat/messages.insert`.
 *
 * Token sach (2.3.7 checker minor fix): [tokenProvider]
 * [wireTokenProvider] se encrypted store par wire hai; user
 * ne setup nahi kiya to token null aur [startPolling]
 * NOT_CONFIGURED sach bolta hai, network call nahi. Token
 * kabhi show/log nahi.
 */
object LiveChatCoordinator {

    enum class ChatState {
        /** No YouTube OAuth token (API not set up yet). */
        NOT_CONFIGURED,
        IDLE,
        POLLING,
        ERROR
    }

    data class ChatStatus(
        val state: ChatState,
        val lastError: String = "",
    )

    private val _messages = MutableStateFlow<List<LiveChatMessage>>(emptyList())
    val messages: StateFlow<List<LiveChatMessage>> = _messages.asStateFlow()

    private val _status = MutableStateFlow(ChatStatus(ChatState.NOT_CONFIGURED))
    val status: StateFlow<ChatStatus> = _status.asStateFlow()

    /** [wireTokenProvider] se lagta hai; client har request par
     *  fresh bulata hai. Token kabhi log/show nahi. */
    var tokenProvider: (() -> String?)? = null

    /** 2.3.6 L1: asal wire — encrypted store se valid token.
     * Ek hi jagah assignment; token kabhi log/show nahi. */
    /** Token nahi/expire — wajah sach: setup tha to EXPIRED
     * line, setup hi nahi to NOT_SETUP. Token value nahi,
     * sirf meta (has/expiry). */
    private fun noTokenSachLine(context: Context): String {
        val m = YouTubeTokenStore.meta(context)
        // getValid 30s pehle null deta hai — wahi seema
        // EXPIRED hisaab me bhi, warna aakhri 30s me
        // NOT_SETUP jhooth padta tha.
        val state = YouTubeOAuthPolicy.setupState(
            m.has, m.expiryMs, m.scopes,
            System.currentTimeMillis() + 30_000L)
        return YouTubeOAuthPolicy.sachLine(
            if (state == YouTubeOAuthPolicy.SetupState.EXPIRED)
                state
            else YouTubeOAuthPolicy.SetupState.NOT_SETUP)
    }

    fun wireTokenProvider(context: Context) {
        val app = context.applicationContext
        tokenProvider = { YouTubeTokenStore.getValid(app) }
    }

    /** 2.3.6: chatId khaali ho to pehle auto-resolve
     * (liveBroadcasts active/upcoming), phir poll. Manual chatId
     * diya ho to wahi jeet-ta hai. Idle par fetch 0 — sirf
     * live-start / setup-tap par chalta hai. */
    fun startPollingAuto(
        manualChatId: String, autoReply: Boolean, context: Context,
        onResolved: (String) -> Unit = {},
    ) {
        wireTokenProvider(context)
        if (manualChatId.isNotBlank() && LiveChatPolicy.isValidChatId(manualChatId)) {
            startPolling(manualChatId, autoReply, context); return
        }
        if (tokenProvider?.invoke().isNullOrBlank()) {
            _status.value = ChatStatus(
                ChatState.NOT_CONFIGURED,
                noTokenSachLine(context)
            ); return
        }
        val app = context.applicationContext
        // 2.4.0 A3: broadcast live hone me der ho to pehla
        // resolve khaali aata tha aur chat kabhi shuru nahi
        // hoti thi (chup IDLE park). Ab seema ke andar
        // dobara koshish (YouTube240), sach line ke saath;
        // HTTP galti par retry nahi. stopPolling is job ko
        // bhi band karta hai. Token value yahan log/show
        // kabhi nahi — sirf hai/nahi hai ka sach.
        resolveJob?.cancel()
        resolveJob = scope.launch {
            val client = YouTubeBroadcastClient(tokenProvider ?: { null })
            var koshish = 0
            while (isActive) {
                koshish++
                val r = client.resolveLiveChatId()
                // Blocking call ke beech stop ho to band ke
                // baad status/polling zinda na ho (checker).
                if (!isActive) return@launch
                when (r) {
                    is YouTubeBroadcastClient.Result.Ok -> {
                        val id = r.value
                        if (!id.isNullOrBlank()) {
                            onResolved(id)
                            startPolling(id, autoReply, app)
                            return@launch
                        }
                        if (com.jarvis.autonomous.agent.YouTube240
                                .aglaKadam(koshish,
                                    com.jarvis.autonomous.agent
                                        .YouTube240.Natija.KHAALI) ==
                            com.jarvis.autonomous.agent.YouTube240
                                .Kadam.DOBARA_KOSHISH) {
                            _status.value = ChatStatus(
                                ChatState.IDLE,
                                com.jarvis.autonomous.agent
                                    .YouTube240.retrySachLine(koshish))
                            delay(com.jarvis.autonomous.agent
                                .YouTube240.RESOLVE_GAP_MS)
                            continue
                        }
                        _status.value = ChatStatus(ChatState.IDLE,
                            "Active/upcoming broadcast nahi mila — chatId haath se daalo ya broadcast banao.")
                        return@launch
                    }
                    is YouTubeBroadcastClient.Result.HttpError -> {
                        _status.value = ChatStatus(ChatState.ERROR,
                            YouTubeOAuthPolicy.errorSach(r.code, r.reason))
                        return@launch
                    }
                    is YouTubeBroadcastClient.Result.NoToken -> {
                        // Token beech me gaya — network galti
                        // maan kar retry jhooth hoga. Sach:
                        // NOT_CONFIGURED, setup dobara.
                        _status.value = ChatStatus(
                            ChatState.NOT_CONFIGURED,
noTokenSachLine(app))
                        return@launch
                    }
                    else -> {
                        if (com.jarvis.autonomous.agent.YouTube240
                                .aglaKadam(koshish,
                                    com.jarvis.autonomous.agent
                                        .YouTube240.Natija.NETWORK_GALTI) ==
                            com.jarvis.autonomous.agent.YouTube240
                                .Kadam.DOBARA_KOSHISH) {
                            _status.value = ChatStatus(
                                ChatState.IDLE,
                                com.jarvis.autonomous.agent
                                    .YouTube240.networkRetrySachLine(koshish))
                            delay(com.jarvis.autonomous.agent
                                .YouTube240.RESOLVE_GAP_MS)
                            continue
                        }
                        _status.value = ChatStatus(ChatState.ERROR,
                            "ChatId auto nahi mila — haath se daalo (manual fallback).")
                        return@launch
                    }
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null
    private var resolveJob: Job? = null
    private var replyJob: Job? = null
    private var lastReplyAtMs: Long = 0L
    private var consecutiveNetFailures: Int = 0

    /** Starts polling [chatId] while the stream is live.
     *  [autoReply] is the Live tab toggle (default ON). No token
     *  → NOT_CONFIGURED, no network call. */
    fun startPolling(chatId: String, autoReply: Boolean, context: Context) {
        stopPolling()
        if (!LiveChatPolicy.isValidChatId(chatId)) {
            _status.value = ChatStatus(
                ChatState.ERROR, "Live Chat ID galat hai — YouTube Studio se sahi ID daalo."
            )
            return
        }
        if (tokenProvider?.invoke().isNullOrBlank()) {
            _status.value = ChatStatus(
                ChatState.NOT_CONFIGURED,
                noTokenSachLine(context)
            )
            return
        }
        _status.value = ChatStatus(ChatState.POLLING)
        val appContext = context.applicationContext
        pollJob = scope.launch {
            val client = LiveChatClient(tokenProvider ?: { null })
            var pageToken: String? = null
            var nextDelayMs = LiveChatPolicy.POLL_INTERVAL_MS
            while (isActive) {
                when (val result = client.listMessages(chatId, pageToken)) {
                    is LiveChatClient.ListResult.Success -> {
                        consecutiveNetFailures = 0
                        // 2.3.5: nextPageToken aage, server
                        // pollingInterval maano (quota sach).
                        pageToken = result.nextPageToken
                        nextDelayMs = LiveChatPolicy
                            .pollDelayMs(result.pollingIntervalMs)
                        onNewMessages(result.messages, autoReply, appContext)
                    }
                    is LiveChatClient.ListResult.NoToken -> {
                        _status.value = ChatStatus(
                            ChatState.NOT_CONFIGURED,
                            noTokenSachLine(appContext)
                        )
                        break
                    }
                    is LiveChatClient.ListResult.HttpError -> {
                        _status.value = ChatStatus(
                            ChatState.ERROR,
                            YouTubeOAuthPolicy.errorSach(
                                result.code,
                                YouTubeOAuthPolicy.parseReason(result.detail))
                        )
                        break
                    }
                    is LiveChatClient.ListResult.NetworkError -> {
                        consecutiveNetFailures++
                        if (consecutiveNetFailures >= 3) {
                            _status.value = ChatStatus(
                                ChatState.ERROR,
                                "Chat se jud nahi paya (network) — polling ruk gaya."
                            )
                            break
                        }
                    }
                }
                delay(nextDelayMs)
            }
        }
    }

    fun stopPolling() {
        resolveJob?.cancel()
        resolveJob = null
        pollJob?.cancel()
        pollJob = null
        replyJob?.cancel()
        replyJob = null
        // Band par chalti hui retry line zinda na rahe.
        if (_status.value.state == ChatState.POLLING ||
            _status.value.state == ChatState.IDLE) {
            _status.value = ChatStatus(ChatState.IDLE)
        }
    }

    fun clearMessages() {
        _messages.value = emptyList()
    }

    private fun onNewMessages(
        incoming: List<LiveChatMessage>,
        autoReply: Boolean,
        context: Context,
    ) {
        val fresh = LiveChatPolicy.dedupe(
            _messages.value.map { it.id }.toSet(), incoming
        )
        if (fresh.isEmpty()) return
        _messages.update { current ->
            (current + fresh).takeLast(LiveChatPolicy.MAX_MESSAGES)
        }
        if (!autoReply) return
        // At most one auto-reply per poll round (the throttle in
        // the policy caps it further to one per 15 s).
        val candidate = fresh.firstOrNull {
            LiveChatPolicy.shouldAutoReply(it.text, lastReplyAtMs, System.currentTimeMillis())
        } ?: return
        if (LiveStreamCoordinator.status.value.state != LiveState.LIVE) return
        replyJob = scope.launch {
            answerMessage(candidate, context)
        }
    }

    /** Voice reply for one chat message (auto or the Live tab's
     *  "Jawab do" button). The answer is spoken into the stream
     *  via the TTS tap — nothing is posted to the chat. Returns
     *  true when at least one sentence was spoken. The throttle
     *  lives in the AUTO path (onNewMessages); a manual tap
     *  answers immediately. One reply at a time — a second
     *  request while one is speaking returns false. */
    @Volatile
    private var answering: Boolean = false

    suspend fun answerMessage(message: LiveChatMessage, context: Context): Boolean {
        if (!LiveChatPolicy.worthAnswering(message.text)) return false
        if (answering) return false
        answering = true
        try {
            lastReplyAtMs = System.currentTimeMillis()
            // B1: viewer text Live session ko nahi — sirf
            // LLM+Swara (tool-bina rasta). Upar header sach.
            val prompt = "You are Jarvis, live on YouTube. A viewer named ${message.author} " +
                "asked in the live chat: \"${message.text}\". Answer in 1-2 short sentences " +
                "in Hinglish, under 200 characters. No links, no JSON, no process talk."
            var spokenAny = false
            var spokenChars = 0
            runCatching {
                val llm = LlmClient(JarvisPreferences(context))
                llm.streamChatReply(prompt, 20_000L) { sentence ->
                    if (spokenChars >= LiveChatPolicy.MAX_REPLY_CHARS) return@streamChatReply
                    val clean = LiveChatPolicy.sanitizeReply(sentence)
                    if (clean.isEmpty()) return@streamChatReply
                    // 2.3.9 Swara ek rasta: LiveChat seedha
                    // Swara nahi — EkFallback238 kram se hi
                    // (Live Achernar yahan nahi, PCM tap par
                    // Swara; system awaaz PCM tap me ja nahi
                    // sakti, isliye Swara OFF par stream me
                    // jawab nahi bolega — message Live tab me
                    // dikhta rahega, chuppi ka jhooth nahi).
                    val rasta = EkFallback238.rasta(
                        liveOk = false,
                        swaraOk = JarvisPreferences(context)
                            .swaraEnabled,
                        systemOk = false)
                    val ok = if (rasta == EkFallback238.Rasta.SWARA) {
                        SwaraTtsClient.speak(context, clean)
                    } else false
                    if (ok) {
                        spokenAny = true
                        spokenChars += clean.length
                    }
                }
            }.onFailure {
                // LLM/speak failure is silent in the stream — the
                // message stays visible in the Live tab for a manual
                // answer. Never speak an error into a live.
            }
            if (spokenAny) {
                _messages.update { current ->
                    current.map {
                        if (it.id == message.id) it.copy(voiceAnswered = true) else it
                    }
                }
            }
            return spokenAny
        } finally {
            answering = false
        }
    }

    /** Posts [text] as a chat reply (SL-13: call ONLY after the
     *  user's per-message approval in the Live tab). Returns true
     *  on success and marks the message chatAnswered. */
    suspend fun postChatReply(
        message: LiveChatMessage,
        text: String,
        chatId: String,
    ): Boolean {
        val client = LiveChatClient(tokenProvider ?: { null })
        val ok = when (client.postReply(chatId, text)) {
            is LiveChatClient.PostResult.Success -> true
            else -> false
        }
        if (ok) {
            _messages.update { current ->
                current.map {
                    if (it.id == message.id) it.copy(chatAnswered = true) else it
                }
            }
        }
        return ok
    }
}
