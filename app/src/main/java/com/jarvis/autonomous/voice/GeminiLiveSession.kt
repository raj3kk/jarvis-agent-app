package com.jarvis.autonomous.voice

import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.jarvis.autonomous.data.JarvisStateRepository
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 1.4.17: Gemini Live API session — conversation + R3.6 live tools.
 *
 * R3.6 (1.18.0-PRO): the structural no-action boundary is LIFTED
 * for exactly 6 tools (3 registry SAFE tools + 3 local device
 * tools). The setup message now carries a function-calling field
 * with those declarations; a toolCall message is parsed and
 * delivered to [Listener.onToolCall] (call id + name + args JSON),
 * and the service answers with [sendFunctionResponse]. Everything
 * else stays: the class receives NO engine, LLM client,
 * accessibility service, or memory/routine reference — the
 * service (FGS) owns the dispatch through the engine's
 * executeLiveTool, which gate-checks through ToolRegistry.
 * CONFIRM / SENSITIVE registry tools are never declared here, so
 * the model cannot call them; a call for any undeclared name is
 * refused by the engine with an error functionResponse (PARK —
 * the 5 hard gates never run from live mode). An unknown toolCall
 * shape is logged LIVE_TOOLCALL_DROPPED and the session continues.
 *
 * Pinned model: gemini-2.5-flash-native-audio-dialog. Endpoint:
 * the Developer-API WebSocket BidiGenerateContent, auth via the
 * x-goog-api-key header ONLY — the key is NEVER in the URL,
 * NEVER logged, and NEVER put in a Diagnostics message (the
 * sanitizer redacts key-bearing values as a second line of
 * defence). Transcription is OFF in v1 (no input/output
 * transcription field), voice selection is omitted (server
 * default), and no session-resumption handle is sent or stored
 * (zero automatic reconnects in v1). Usage metadata is never
 * read, computed, or displayed here — no cost figure exists.
 *
 * Ownership: this class owns ONLY the WebSocket + protocol.
 * The service owns the Live AudioRecord (mic capture, fed via
 * [sendPcm]) and the Live AudioTrack (model PCM delivered via
 * [Listener.onAudioFrame]). Callbacks arrive on OkHttp threads
 * unless noted; the service hops to main where it needs to.
 */
class GeminiLiveSession {

    /** How a session ended — the service maps this to the exact
     * fallback wording + diagnostic code. MANUAL is service-side
     * only (toggle OFF, overlay tap, mic-off, destroy) and is
     * never delivered by the listener. */
    enum class EndKind {
        MANUAL, CAP, GOAWAY, TIMEOUT, NETWORK, LIMIT, ERROR,
        KEY_GALAT, PROJECT_PERMISSION, QUOTA
    }

    interface Listener {
        fun onSetupComplete()
        fun onAudioFrame(pcm: ByteArray)
        fun onInterrupted()
        /**
         * R3.6: the model called a declared function. [callId] is
         * the server's function-call id (echoed back in
         * [sendFunctionResponse]); [argsJson] is the call's args
         * object as JSON. The listener MUST answer every call with
         * sendFunctionResponse (even a refusal — an unanswered call
         * stalls the model's turn).
         */
        fun onToolCall(callId: String, name: String, argsJson: String)
        fun onEnded(kind: EndKind)
        /** 2.3.0 shown=spoken: transcript chat me dikhega. */
        fun onTranscript(isInput: Boolean, text: String) {}
        fun onResumptionHandle(handle: String) {}
        fun onToolCallCancellation(ids: List<String>) {}
        fun onUsage(totalTokens: Long) {}
        fun onTurnComplete() {}
    }

    companion object {
        /** Pinned Live model (see class doc). */
        const val LIVE_MODEL = GeminiLivePolicy.LIVE_MODEL
        const val TRANSLATE_MODEL = GeminiLivePolicy.TRANSLATE_MODEL

        /** Developer-API BidiGenerateContent WebSocket. */
        const val WS_URL =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"

        /** Setup handshake timeout, mirroring the Deepgram
         * CONNECT_TIMEOUT_MS (15 s). */
        const val SETUP_TIMEOUT_MS: Long = 15_000L

        /** Frozen setup-time system instruction (R3.6: live tools
         *  allowed — 3 read-only checks + 3 local device tools +
         *  1.36.18 make_call. Money / delete / login / OTP /
         *  biometric / sending messages / other app operations stay
         *  forbidden in live mode; if asked, reply conversationally
         *  that Live mode cannot do that and offer the normal
         *  command path. PHONE CALLS are the one exception: you CAN
         *  make calls in Live mode — ask the user aloud to confirm
         *  the person first, then call make_call with
         *  confirmed=true. Never dial without that confirmation. */
        // 2.3.2: trained instruction LiveVoice232 me hai
        // (Hinglish/bhai/chhota/kaam par command/paise-OTP par ruk).
        val SYSTEM_INSTRUCTION: String
            get() = LiveVoice232.systemInstruction()

        /**
         * R3.6: the 7 live tools, as Gemini function declarations.
         * Only SAFE (read-only / harmless local) tools are declared
         * — CONFIRM / SENSITIVE registry tools are never offered to
         * the model. The service dispatches through the engine,
         * which re-checks the gate per call. 1.36.18 (C3): make_call
         * is the one exception — a SENSITIVE action, but its
         * confirmation is built INTO the tool (the confirmed flag:
         * the model asks aloud first, dials only on confirmed=true),
         * so the engine branch below never dials unconfirmed.
         */
        val LIVE_TOOLS_JSON = """
            [{
                "functionDeclarations": [
                    {"name": "http_check", "description": "Kisi URL ko kholo aur status/content check karo (read-only).",
                     "parameters": {"type": "OBJECT", "properties": {
                         "url": {"type": "STRING", "description": "Poora http(s) URL"},
                         "expect": {"type": "STRING", "description": "Page me dhoondhne wala text (optional)"}},
                         "required": ["url"]}},
                    {"name": "gmail_read", "description": "Gmail inbox padho (read-only, hub OAuth).",
                     "parameters": {"type": "OBJECT", "properties": {
                         "query": {"type": "STRING", "description": "Search query (optional)"},
                         "limit": {"type": "INTEGER", "description": "Max messages, 1-10 (optional)"}},
                         "required": []}},
                    {"name": "drive_read", "description": "Google Drive se file padho (read-only, hub OAuth).",
                     "parameters": {"type": "OBJECT", "properties": {
                         "file_id": {"type": "STRING", "description": "Drive file id"}},
                         "required": ["file_id"]}},
                    {"name": "set_torch", "description": "Phone ki torch on/off karo.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "enable": {"type": "BOOLEAN", "description": "true = on, false = off"}},
                         "required": ["enable"]}},
                    {"name": "set_volume", "description": "Media volume set karo (percent).",
                     "parameters": {"type": "OBJECT", "properties": {
                         "percent": {"type": "INTEGER", "description": "0-100"}},
                         "required": ["percent"]}},
                    {"name": "media_control", "description": "Media play/pause/next/previous karo.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "action": {"type": "STRING", "description": "play, pause, next, ya previous"}},
                         "required": ["action"]}},
                    {"name": "make_call", "description": "Phone call lagao. Pehle confirmed=false se call karo (number resolve hota hai, confirm poochhne ke liye); user ke haan ke baad confirmed=true se dobara call karo to dial hota hai. Bina confirmation ke kabhi dial nahi hota.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "contact": {"type": "STRING", "description": "Contact ka naam ya phone number"},
                         "confirmed": {"type": "BOOLEAN", "description": "true sirf user ke haan ke baad"}},
                         "required": ["contact"]}},
                    {"name": "do_task", "description": "Kaam do: phone wala kaam (app kholo, tap, game khelo) asal phone loop chalega; browser wala kaam browser me. Result baad me milega, jhootha kar-diya kabhi nahi.",
                     "behavior": "NON_BLOCKING",
                     "parameters": {"type": "OBJECT", "properties": {
                         "goal": {"type": "STRING", "description": "Kaam saaf shabdon me"},
                         "confirmed": {"type": "BOOLEAN", "description": "true sirf user ke haan ke baad (sensitive kaam)"},
                         "details": {"type": "STRING", "description": "Zaruri detail (optional)"}},
                         "required": ["goal"]}},
                    {"name": "browser_task", "description": "Browser me kaam karvao — website/form/image/video/live page. Image Gemini, video Flow, live research AI Mode guest fix hai.",
                     "behavior": "NON_BLOCKING",
                     "parameters": {"type": "OBJECT", "properties": {
                         "goal": {"type": "STRING", "description": "Browser kaam"},
                         "confirmed": {"type": "BOOLEAN", "description": "true sirf user ke haan ke baad (sensitive kaam)"},
                         "url_hint": {"type": "STRING", "description": "URL ishara (optional)"}},
                         "required": ["goal"]}},
                    {"name": "live_info", "description": "Taaza live jaankari AI Mode guest se, source ke saath. Guess kabhi nahi.",
                     "behavior": "NON_BLOCKING",
                     "parameters": {"type": "OBJECT", "properties": {
                         "query": {"type": "STRING", "description": "Kya jaanna hai"}},
                         "required": ["query"]}},
                    {"name": "generate_media", "description": "Image (Gemini fix) ya video (Flow fix) banao, result screen par dikhega download ke saath.",
                     "behavior": "NON_BLOCKING",
                     "parameters": {"type": "OBJECT", "properties": {
                         "kind": {"type": "STRING", "description": "image ya video"},
                         "confirmed": {"type": "BOOLEAN", "description": "true sirf user ke haan ke baad"},
                         "prompt": {"type": "STRING", "description": "Kya banana hai"}},
                         "required": ["kind", "prompt"]}},
                    {"name": "open_app", "description": "Phone par asal app kholo (game/app). App khulne ke baad screen_dekho se dekho, phir tap_screen/swipe_screen se khelo/chalao.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "app": {"type": "STRING", "description": "App ka naam"},
                         "game": {"type": "BOOLEAN", "description": "true agar game hai (canvas tap khulega)"}},
                         "required": ["app"]}},
                    {"name": "tap_screen", "description": "Phone screen par asal tap. Coord 0-1000 (0,0 upar-bayein, 500,500 beech). Paisa/delete button par pehle confirm, phir confirmed=true.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "x": {"type": "INTEGER", "description": "0-1000"},
                         "y": {"type": "INTEGER", "description": "0-1000"},
                         "label": {"type": "STRING", "description": "Button ka naam (optional)"},
                         "game": {"type": "BOOLEAN", "description": "true agar game canvas hai"},
                         "confirmed": {"type": "BOOLEAN", "description": "true sirf user ke haan ke baad (sensitive)"}},
                         "required": ["x", "y"]}},
                    {"name": "swipe_screen", "description": "Phone screen par asal directional swipe, coord 0-1000. Game/menu ke liye.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "x1": {"type": "INTEGER"}, "y1": {"type": "INTEGER"},
                         "x2": {"type": "INTEGER"}, "y2": {"type": "INTEGER"},
                         "duration_ms": {"type": "INTEGER", "description": "80-2000, default 350"},
                         "game": {"type": "BOOLEAN"}},
                         "required": ["x1", "y1", "x2", "y2"]}},
                    {"name": "multi_tap_screen", "description": "Do-chaar jagah ek saath tap/hold (game: joystick+fire, do button). points JSON array string [{x,y,hold_ms}] coord 0-1000. Sensitive point par confirm pehle.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "points": {"type": "STRING", "description": "JSON array string"},
                         "game": {"type": "BOOLEAN"},
                         "confirmed": {"type": "BOOLEAN"}},
                         "required": ["points"]}},
                    {"name": "joystick_screen", "description": "Scripted joystick: centre (cx,cy) se (dx,dy) disha me hold_ms tak drag, coord 0-1000.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "cx": {"type": "INTEGER"}, "cy": {"type": "INTEGER"},
                         "dx": {"type": "INTEGER"}, "dy": {"type": "INTEGER"},
                         "hold_ms": {"type": "INTEGER"}, "game": {"type": "BOOLEAN"},
                         "confirmed": {"type": "BOOLEAN"}},
                         "required": ["cx", "cy", "dx", "dy"]}},
                    {"name": "screen_dekho", "description": "Phone screen par abhi kya hai — app naam + element unki 0-1000 jagah ke saath. Tap se pehle ye bulao.",
                     "parameters": {"type": "OBJECT", "properties": {}, "required": []}},
                    {"name": "press_back", "description": "Phone par back dabao.",
                     "parameters": {"type": "OBJECT", "properties": {}, "required": []}},
                    {"name": "youtube_live", "description": "YouTube live audience ke liye: action=start par confirm dialog khulega (user screen par haan dabayega, voice haan akela live nahi karega); action=stop par live turant band. Stream key kabhi mat maango.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "action": {"type": "STRING", "description": "start ya stop"}},
                         "required": ["action"]}},
                    {"name": "stop_current_task", "description": "Chalta kaam turant roko (STOP).",
                     "parameters": {"type": "OBJECT", "properties": {}, "required": []}},
                    {"name": "show_on_hud", "description": "HUD aur chat par kuch likho/dikhao — text, note, ya image ka link. Draw/image/likha hua dikhana ho to yahi use karo.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "text": {"type": "STRING", "description": "Dikhane wala text"},
                         "url": {"type": "STRING", "description": "Image/page ka link (optional)"}},
                         "required": ["text"]}},
                    {"name": "draw_on_hud", "description": "HUD canvas par asal drawing banao — line/circle/rect/text. commands ek JSON array string hai, coords 0-1000 (0,0 upar-bayein). Har command: {\"type\":\"line\",\"x1\":0,\"y1\":0,\"x2\":1000,\"y2\":0,\"color\":\"#FF5252\",\"width\":4} ya {\"type\":\"circle\",\"cx\":500,\"cy\":500,\"r\":150,\"fill\":true} ya {\"type\":\"rect\",\"x\":100,\"y\":100,\"w\":300,\"h\":200} ya {\"type\":\"text\",\"x\":50,\"y\":80,\"text\":\"likha hua\",\"size\":48} ya {\"type\":\"clear\"} purani drawing saaf karne ko. Diagram/chart/arrow samjhane me yahi use karo.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "commands": {"type": "STRING", "description": "Commands ka JSON array (string ke roop me)"},
                         "title": {"type": "STRING", "description": "Drawing ka chhota naam (optional)"}},
                         "required": ["commands"]}},
                    {"name": "open_browser_fullscreen", "description": "Alag kaam wala browser full-screen saamne kholo (Gemini/Flow/AI Mode/ChatGPT lane). User ko page dikhana ho tab.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "provider": {"type": "STRING", "description": "gemini, flow, aimode, ya chatgpt"}},
                         "required": []}},
                    {"name": "translate_mode", "description": "Translate mode shuru karo (Gemini 4 Live Translate). Is mode me sirf translate hoga, kaam nahi.",
                     "parameters": {"type": "OBJECT", "properties": {
                         "target_language": {"type": "STRING", "description": "BCP-47 code, jaise en, hi, ur"}},
                         "required": ["target_language"]}}
                ]
            }]
        """.trimIndent()
    }

    private var httpClient: OkHttpClient? = null
    private var webSocket: WebSocket? = null
    private val closed = AtomicBoolean(false)
    @Volatile
    private var setupComplete = false
    private var listener: Listener? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var watchdogRunnable: Runnable? = null
    private var endedDelivered = false
    @Volatile private var apiKey: String = ""
    @Volatile private var mode: GeminiLivePolicy.Mode = GeminiLivePolicy.Mode.LIVE
    @Volatile private var targetLanguage: String = "en"
    @Volatile private var voiceName: String = LiveVoice232.DEFAULT
    @Volatile private var resumeHandle: String? = null
    @Volatile private var resumeTries: Int = 0

    /**
     * Opens the session: sends the setup message FIRST on open
     * and waits for setupComplete (15 s watchdog — on timeout
     * the session ends TIMEOUT). Returns false only when the
     * socket could not even be created; handshake failures
     * arrive via [Listener.onEnded].
     */
    fun start(
        apiKey: String, listener: Listener,
        mode: GeminiLivePolicy.Mode = GeminiLivePolicy.Mode.LIVE,
        targetLanguage: String = "en",
        resumeHandle: String? = null,
        voiceName: String = LiveVoice232.DEFAULT
    ): Boolean {
        closed.set(false)
        endedDelivered = false
        setupComplete = false
        this.listener = listener
        this.apiKey = apiKey
        this.mode = mode
        this.targetLanguage = targetLanguage
        this.resumeHandle = resumeHandle
        this.voiceName = LiveVoice232.validate(voiceName)
        this.resumeTries = 0
        return connect()
    }

    private fun connect(): Boolean {
        val apiKey = this.apiKey
        val listener = this.listener ?: return false
        val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
        httpClient = client
        val request = Request.Builder()
            .url(WS_URL)
            .header("x-goog-api-key", apiKey)
            .build()
        val wsListener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                sendSetup(webSocket)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerText(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                // Model audio arrives as base64 inside JSON text
                // frames; a binary frame carries nothing usable.
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!closed.get()) {
                    // 2.3.1 asal wajah: 401 key / 403 project /
                    // 429 quota alag sach line, generic nahi.
                    val code = response?.code ?: 0
                    val kind = when (GeminiLivePolicy.classifyError(
                        code, t.message ?: "")) {
                        GeminiLivePolicy.ErrorKind.KEY_GALAT ->
                            EndKind.KEY_GALAT
                        GeminiLivePolicy.ErrorKind.PROJECT_PERMISSION ->
                            EndKind.PROJECT_PERMISSION
                        GeminiLivePolicy.ErrorKind.QUOTA -> EndKind.QUOTA
                        GeminiLivePolicy.ErrorKind.NETWORK -> EndKind.NETWORK
                        GeminiLivePolicy.ErrorKind.OTHER -> EndKind.ERROR
                    }
                    deliverEnded(kind)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!closed.get()) {
                    deliverEnded(EndKind.NETWORK)
                }
            }
        }
        val ws = runCatching { client.newWebSocket(request, wsListener) }.getOrNull()
            ?: return false
        webSocket = ws
        val watchdog = Runnable {
            watchdogRunnable = null
            if (!closed.get() && !setupComplete) {
                deliverEnded(EndKind.TIMEOUT)
                closeSocket()
            }
        }
        watchdogRunnable = watchdog
        mainHandler.postDelayed(watchdog, SETUP_TIMEOUT_MS)
        return true
    }

    /** Explicit stop: closes the socket and suppresses the end
     * event (a manual end is not a failure). Idempotent. */
    fun stop() {
        // 2.3.7 L2b: Live band = screen video consent bhi wapas,
        // pump turant band (frame agla nahi jayega).
        VideoPump237.consentWapas()
        // 2.3.3 L1: session band — HUD transcript line saaf.
        JarvisStateRepository.clearLiveTranscript()
        closed.set(true)
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        closeSocket()
        listener = null
    }

    /**
     * Sends one mic PCM chunk (16 kHz mono PCM_16BIT, the same
     * capture format as the Deepgram pump). Dropped silently
     * before setupComplete or after close — capture starts only
     * after setupComplete, so a drop here is a lifecycle bug
     * being contained, never a crash.
     */
    fun sendPcm(bytes: ByteArray, length: Int): Boolean {
        if (closed.get() || !setupComplete) return false
        val ws = webSocket ?: return false
        val chunk = JSONObject().apply {
            put("mimeType", "audio/pcm;rate=16000")
            put("data", Base64.encodeToString(bytes.copyOf(length), Base64.NO_WRAP))
        }
        val msg = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("audio", chunk)
            })
        }
        return runCatching { ws.send(msg.toString()) }.getOrDefault(false)
    }

    /** 2.3.7 L2b: pump gate ke liye — session asal zinda hai
     * tabhi frame bhejo (setupComplete + band nahi). */
    fun videoReady(): Boolean = !closed.get() && setupComplete

    /** 2.3.6 L2: realtimeInput.video JPEG frame (platform max
     * 1fps; pump rate/consent/sensitive gate caller policy me).
     * Caller 2.3.7 se VideoPump237 (consent bina frame nahi).
     * Model reject kare to caller pump band + sach line. */
    fun sendVideoFrame(jpegBase64: String): Boolean {
        if (closed.get() || !setupComplete || jpegBase64.isBlank()) return false
        val ws = webSocket ?: return false
        val msg = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("video", JSONObject().apply {
                    put("mimeType", "image/jpeg")
                    put("data", jpegBase64)
                })
            })
        }
        return runCatching { ws.send(msg.toString()) }.getOrDefault(false)
    }

    private fun sendSetup(ws: WebSocket) {
        // 2.3.0: Gemini 4 Live default / Translate alag mode.
        // Transcription dono (shown=spoken), VAD pin, resumption +
        // compression hamesha, tools sirf Live mode me (Translate
        // me tools hai hi nahi). Affective default OFF (error
        // report) — phone proof ke baad hi on hoga.
        val setup = JSONObject().apply {
            put("model", "models/" + GeminiLivePolicy.modelFor(mode))
            if (mode == GeminiLivePolicy.Mode.LIVE) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", org.json.JSONArray().put(
                        JSONObject().put("text", SYSTEM_INSTRUCTION)
                    ))
                })
                put("tools", org.json.JSONArray(LIVE_TOOLS_JSON))
            } else {
                put("translationConfig", JSONObject().apply {
                    put("targetLanguageCode", targetLanguage)
                })
            }
            put("generationConfig", JSONObject().apply {
                put("responseModalities", org.json.JSONArray().put("AUDIO"))
                // 2.3.2: chuni hui awaaz asal setup me jaye.
                put("speechConfig", JSONObject().apply {
                    if (mode == GeminiLivePolicy.Mode.TRANSLATE) {
                        put("languageCode", targetLanguage)
                    }
                    put("voiceConfig", JSONObject().apply {
                        put("prebuiltVoiceConfig", JSONObject().apply {
                            put("voiceName", voiceName)
                        })
                    })
                })
            })
            put("inputAudioTranscription", JSONObject())
            put("outputAudioTranscription", JSONObject())
            put("realtimeInputConfig", JSONObject().apply {
                put("automaticActivityDetection", JSONObject().apply {
                    put("disabled", false)
                    put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                    put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                    put("prefixPaddingMs", 100)
                    put("silenceDurationMs", 600)
                })
            })
            put("sessionResumption", JSONObject().apply {
                resumeHandle?.let { put("handle", it) }
            })
            put("contextWindowCompression", JSONObject().apply {
                put("triggerTokens", 100000)
                put("slidingWindow", JSONObject().apply {
                    put("targetTokens", 60000)
                })
            })
        }
        val msg = JSONObject().apply { put("setup", setup) }
        runCatching { ws.send(msg.toString()) }
    }

    /** Text/context Live ko bina bole ghusao (section memory saar). */
    fun sendText(text: String): Boolean {
        if (closed.get() || !setupComplete) return false
        val ws = webSocket ?: return false
        val msg = JSONObject().apply {
            put("clientContent", JSONObject().apply {
                put("turns", org.json.JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", org.json.JSONArray().put(
                        JSONObject().put("text", text)))
                }))
                put("turnComplete", true)
            })
        }
        return runCatching { ws.send(msg.toString()) }.getOrDefault(false)
    }

    /** Mic pause >1s par flush. */
    fun sendAudioStreamEnd(): Boolean {
        if (closed.get() || !setupComplete) return false
        val ws = webSocket ?: return false
        val msg = JSONObject().apply {
            put("realtimeInput", JSONObject().apply {
                put("audioStreamEnd", true)
            })
        }
        return runCatching { ws.send(msg.toString()) }.getOrDefault(false)
    }

    /**
     * R3.6: answer one function call. [resultJson] is a JSON string
     * (the engine's result — evidence or an "ERROR: ..." refusal);
     * it is wrapped as the response object so the model can speak
     * it. Dropped silently before setupComplete or after close.
     */
    fun sendFunctionResponse(
        callId: String, name: String, resultJson: String,
        scheduling: String = "WHEN_IDLE"
    ): Boolean {
        if (closed.get() || !setupComplete) return false
        val ws = webSocket ?: return false
        val msg = JSONObject().apply {
            put("toolResponse", JSONObject().apply {
                put("functionResponses", org.json.JSONArray().put(
                    JSONObject().apply {
                        put("id", callId)
                        put("name", name)
                        put("response", JSONObject().apply {
                            put("result", resultJson)
                        })
                        put("scheduling", scheduling)
                    }
                ))
            })
        }
        return runCatching { ws.send(msg.toString()) }.getOrDefault(false)
    }

    private fun handleServerText(text: String) {
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        // Server error object: rate exhaustion maps to LIMIT so
        // the service speaks the limit fallback, not generic.
        if (json.has("error")) {
            val err = json.optJSONObject("error")
            val code = err?.optInt("code", 0) ?: 0
            val msg = err?.optString("message", "") ?: ""
            val status = err?.optString("status", "") ?: ""
            val kind = if (code == 429 || status == "RESOURCE_EXHAUSTED" ||
                msg.contains("rate", ignoreCase = true) ||
                msg.contains("quota", ignoreCase = true)
            ) EndKind.LIMIT else EndKind.ERROR
            deliverEnded(kind)
            closeSocket()
            return
        }
        if (json.has("setupComplete")) {
            setupComplete = true
            watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
            watchdogRunnable = null
            listener?.onSetupComplete()
            return
        }
        if (json.has("goAway")) {
            // 2.3.0: handle ho to peeche naya connection, wahi
            // session — user ko pata na chale. 3 koshish seema.
            val handle = resumeHandle
            if (!handle.isNullOrBlank() && resumeTries < 3 && !closed.get()) {
                resumeTries++
                setupComplete = false
                closeSocket()
                if (connect()) return
            }
            deliverEnded(EndKind.GOAWAY)
            closeSocket()
            return
        }
        json.optJSONObject("sessionResumptionUpdate")?.let { upd ->
            val handle = upd.optString("newHandle", "")
            if (handle.isNotBlank()) {
                resumeHandle = handle
                listener?.onResumptionHandle(handle)
            }
        }
        json.optJSONObject("usageMetadata")?.let { usage ->
            val total = usage.optLong("totalTokenCount", 0L)
            if (total > 0) listener?.onUsage(total)
        }
        if (json.has("toolCallCancellation")) {
            val ids = json.optJSONObject("toolCallCancellation")
                ?.optJSONArray("ids")
            val list = mutableListOf<String>()
            if (ids != null) for (i in 0 until ids.length()) {
                ids.optString(i).takeIf { it.isNotBlank() }?.let { list.add(it) }
            }
            if (list.isNotEmpty()) listener?.onToolCallCancellation(list)
            return
        }
        // R3.6: a toolCall message — parse the function calls and
        // deliver them to the listener (the service dispatches
        // through the engine and answers with sendFunctionResponse).
        // An unparseable call is dropped + logged, never answered,
        // and the session continues as conversation.
        if (json.has("toolCall")) {
            val toolCall = json.optJSONObject("toolCall")
            val calls = toolCall?.optJSONArray("functionCalls")
            if (calls == null || calls.length() == 0) {
                JarvisStateRepository.addDiagnostic(
                    "live", "LIVE_TOOLCALL_DROPPED",
                    "Server sent a toolCall with no functionCalls — dropped, no response sent, session continues."
                )
                return
            }
            for (i in 0 until calls.length()) {
                val call = calls.optJSONObject(i) ?: continue
                val name = call.optString("name", "")
                val id = call.optString("id", "")
                val args = call.optJSONObject("args")?.toString() ?: "{}"
                if (name.isBlank() || id.isBlank()) {
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_TOOLCALL_DROPPED",
                        "Server sent a function call without name/id — dropped, session continues."
                    )
                    continue
                }
                listener?.onToolCall(id, name, args)
            }
            return
        }
        val content = json.optJSONObject("serverContent") ?: return
        // Shown=spoken: transcript chat me. 2.3.3 L1: wahi tukda
        // HUD bade akshar line par bhi (repository flow, overlay
        // seedha collect karta hai) — bolte hue shabd-shabd.
        content.optJSONObject("inputTranscription")
            ?.optString("text", "")?.takeIf { it.isNotBlank() }
            ?.let {
                JarvisStateRepository.appendLiveTranscript(true, it)
                listener?.onTranscript(true, it)
            }
        content.optJSONObject("outputTranscription")
            ?.optString("text", "")?.takeIf { it.isNotBlank() }
            ?.let {
                JarvisStateRepository.appendLiveTranscript(false, it)
                listener?.onTranscript(false, it)
            }
        if (content.optBoolean("turnComplete", false) ||
            content.optBoolean("generationComplete", false)) {
            // Turn khatm — HUD transcript line saaf, purani atki nahi.
            JarvisStateRepository.clearLiveTranscript()
            listener?.onTurnComplete()
        }
        if (content.optBoolean("interrupted", false)) {
            JarvisStateRepository.clearLiveTranscript()
            listener?.onInterrupted()
            return
        }
        val turn = content.optJSONObject("modelTurn") ?: return
        val parts = turn.optJSONArray("parts") ?: return
        for (i in 0 until parts.length()) {
            val inline = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
            val data = inline.optString("data", "")
            if (data.isEmpty()) continue
            val pcm = runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()
                ?: continue
            if (pcm.isNotEmpty()) listener?.onAudioFrame(pcm)
        }
    }

    private fun deliverEnded(kind: EndKind) {
        synchronized(this) {
            if (endedDelivered) return
            endedDelivered = true
        }
        listener?.onEnded(kind)
    }

    private fun closeSocket() {
        runCatching { webSocket?.close(1000, "done") }
        webSocket = null
        runCatching { httpClient?.dispatcher?.executorService?.shutdown() }
        httpClient = null
    }
}
