package com.jarvis.autonomous.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 1.37.0 (YouTube Live v1) + 1.53.0 (L2/L3 + camera + SL-17) —
 * the single hub the Live tab and [LiveStreamService] share. The
 * UI collects [status]; the service reports through
 * [updateStatus]; MainActivity wires the screen-capture consent
 * launcher here.
 *
 * Flow (Android 14 rule: the capture intent MUST be launched
 * before the mediaProjection foreground service starts):
 *   Live tab Go Live (after the confirm gate) ->
 *   [requestGoLive] checks the keys + the multistream policy,
 *   stores the pending config, launches the system consent
 *   dialog -> MainActivity's launcher result ->
 *   [onProjectionResult] -> starts [LiveStreamService] with the
 *   result -> the service calls getMediaProjection, prepares
 *   one stream per destination and pushes RTMPS.
 *
 * The coordinator NEVER holds a stream key or an RTMP URL — only
 * the picture settings, the destination set and the projection
 * result (which the service consumes once). Keys live only in
 * [LiveStreamKeyStore] (encrypted) and in the service's memory
 * while live. The Instagram server URL is not a secret (it
 * carries no key) and lives in plain settings prefs.
 *
 * SL-17: [pauseForPrivacy] stops the stream(s) the moment
 * private content appears (called by [LivePrivacyWatch] or the
 * Live tab's manual pause). Resume is a fresh tap ([resumeLive])
 * — a new public act (SL-13) — never automatic.
 */
object LiveStreamCoordinator {

    private val _status = MutableStateFlow(LiveStatus.IDLE)
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    /**
     * 2.3.5 voice/agent live trigger: Jarvis taiyaari kare,
     * confirm DIALOG user tap se de — voice "haan" akela
     * kabhi live nahi karega (Audit C S1). Live tab ye
     * request dekh kar wahi purana confirm dialog kholta hai.
     * Stream key yahan kabhi nahi aati.
     */
    private val _agentConfirmRequest = MutableStateFlow(false)
    val agentConfirmRequest: StateFlow<Boolean> =
        _agentConfirmRequest.asStateFlow()

    fun requestConfirmFromAgent() {
        _agentConfirmRequest.value = true
    }

    fun consumeAgentConfirmRequest() {
        _agentConfirmRequest.value = false
    }

    /**
     * 2.3.7 L1: taiyaar broadcast ke transition ki sach-line
     * (LIVE hua / nahi hua / complete hua / Studio se karo).
     * LiveScreen dikhata hai; isme key/token kabhi nahi aata.
     */
    private val _broadcastSach = MutableStateFlow("")
    val broadcastSach: StateFlow<String> = _broadcastSach.asStateFlow()

    internal fun setBroadcastSach(line: String) {
        _broadcastSach.value = line
    }

    /** Set by MainActivity in onCreate: launches the system
     *  screen-capture consent dialog (MediaProjectionManager
     *  .createScreenCaptureIntent). */
    var launchProjectionIntent: (() -> Unit)? = null

    /** The full pending Go Live config (settings + destinations +
     *  chat). Set by [requestGoLive], consumed once by
     *  [onProjectionResult]. */
    data class PendingLiveConfig(
        val settings: LiveSettings = LiveSettings(),
        val destinations: Set<LiveDestination> = setOf(LiveDestination.YOUTUBE),
        val chatId: String = "",
        // 2.4.4 N2: default OFF — auto-jawab bina spasht
        // opt-in chalu nahi milega (saved haan kayam).
        val autoReply: Boolean = false,
        val instagramServerUrl: String = "",
    )

    @Volatile
    private var pendingConfig: PendingLiveConfig = PendingLiveConfig()

    sealed class GoLiveCheck {
        /** Consent dialog launched; the service starts on result. */
        object Ready : GoLiveCheck()
        /** No stream key saved for [dest] — the Live tab must ask for it. */
        data class NoKey(val dest: LiveDestination) : GoLiveCheck()
        /** A requested destination is blocked by the multistream
         *  policy ([reason] is the human line). */
        data class Blocked(val dest: LiveDestination, val reason: String) : GoLiveCheck()
        /** Already live / preparing / reconnecting / paused. */
        object AlreadyLive : GoLiveCheck()
        /** MainActivity has not bound the consent launcher yet. */
        object NoLauncher : GoLiveCheck()
    }

    /**
     * Validates a Go Live request: state → keys → multistream
     * policy. On success stores the pending config and launches
     * the consent dialog. [eligible] is the user-attested
     * eligibility set (Live tab checkboxes). The effective
     * destination set is the policy-allowed subset of
     * [requested]; blocked destinations are reported (the Live
     * tab shows the reason) but do not block YouTube.
     */
    fun requestGoLive(
        context: Context,
        settings: LiveSettings,
        requested: Set<LiveDestination>,
        eligible: Set<LiveDestination>,
        chatId: String,
        autoReply: Boolean,
        instagramServerUrl: String,
    ): GoLiveCheck {
        when (_status.value.state) {
            LiveState.LIVE, LiveState.PREPARING, LiveState.RECONNECTING,
            LiveState.PRIVACY_PAUSED -> return GoLiveCheck.AlreadyLive
            else -> {}
        }
        val blocked = mutableMapOf<LiveDestination, String>()
        val allowed = MultiStreamPolicy.allowedDestinations(
            requested, eligible, settings, blocked
        )
        if (allowed.isEmpty()) {
            val first = blocked.entries.firstOrNull()
            if (first != null) return GoLiveCheck.Blocked(first.key, first.value)
            return GoLiveCheck.NoKey(LiveDestination.YOUTUBE)
        }
        // Keys: every allowed destination needs its key (the
        // Instagram server URL is checked with the key).
        for (dest in allowed) {
            if (!LiveStreamKeyStore.hasFor(context, dest)) {
                return GoLiveCheck.NoKey(dest)
            }
            if (dest == LiveDestination.INSTAGRAM && instagramServerUrl.isBlank()) {
                return GoLiveCheck.NoKey(dest)
            }
        }
        val launch = if (settings.source == LiveVideoSource.SCREEN) {
            launchProjectionIntent ?: return GoLiveCheck.NoLauncher
        } else {
            null
        }
        val config = PendingLiveConfig(
            settings = settings,
            destinations = allowed,
            chatId = chatId,
            autoReply = autoReply,
            instagramServerUrl = instagramServerUrl,
        )
        pendingConfig = config
        saveFullConfig(context, config)
        _status.value = LiveStatus(LiveState.PREPARING, settings = settings)
        if (settings.source == LiveVideoSource.CAMERA) {
            // Camera mode streams the camera, not the screen —
            // there is no screen-capture consent to ask for. Start
            // the service directly (it checks the CAMERA runtime
            // permission itself and fails honestly without it).
            startServiceDirect(context)
            return GoLiveCheck.Ready
        }
        launch?.invoke()
        return GoLiveCheck.Ready
    }

    /** Camera mode only: starts the service without a projection
     *  result (no consent dialog exists for a camera live). */
    private fun startServiceDirect(context: Context) {
        val config = pendingConfig
        val intent = Intent(context, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_START
            putExtra(LiveStreamService.EXTRA_USE_1080P, config.settings.use1080p)
            putExtra(LiveStreamService.EXTRA_SOURCE, config.settings.source.name)
            putExtra(LiveStreamService.EXTRA_FRONT_CAMERA, config.settings.frontCamera)
            putExtra(LiveStreamService.EXTRA_MIC_IN_STREAM, config.settings.micInStream)
            putExtra(
                LiveStreamService.EXTRA_DESTINATIONS,
                config.destinations.joinToString(",") { it.name }
            )
            putExtra(LiveStreamService.EXTRA_CHAT_ID, config.chatId)
            putExtra(LiveStreamService.EXTRA_AUTO_REPLY, config.autoReply)
            putExtra(LiveStreamService.EXTRA_INSTAGRAM_URL, config.instagramServerUrl)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    /** Called by MainActivity's projection launcher with the
     *  user's consent result. A denied result returns the tab to
     *  IDLE with an honest line — no service is started. */
    fun onProjectionResult(context: Context, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            _status.value = LiveStatus(
                LiveState.IDLE,
                lastError = "Screen capture ki permission nahi mili — dobara Go Live dabao."
            )
            return
        }
        val config = pendingConfig
        val intent = Intent(context, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_START
            putExtra(LiveStreamService.EXTRA_RESULT_CODE, resultCode)
            putExtra(LiveStreamService.EXTRA_RESULT_DATA, data)
            putExtra(LiveStreamService.EXTRA_USE_1080P, config.settings.use1080p)
            putExtra(LiveStreamService.EXTRA_SOURCE, config.settings.source.name)
            putExtra(LiveStreamService.EXTRA_FRONT_CAMERA, config.settings.frontCamera)
            putExtra(LiveStreamService.EXTRA_MIC_IN_STREAM, config.settings.micInStream)
            putExtra(
                LiveStreamService.EXTRA_DESTINATIONS,
                config.destinations.joinToString(",") { it.name }
            )
            putExtra(LiveStreamService.EXTRA_CHAT_ID, config.chatId)
            putExtra(LiveStreamService.EXTRA_AUTO_REPLY, config.autoReply)
            putExtra(LiveStreamService.EXTRA_INSTAGRAM_URL, config.instagramServerUrl)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun stopLive(context: Context) {
        val intent = Intent(context, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_STOP
        }
        runCatching { context.startService(intent) }
    }

    /** SL-17: pauses the stream(s) because private content
     *  appeared ([kind] from LivePrivacyPolicy). Called by the
     *  privacy watch or the Live tab's manual pause. The state
     *  flips immediately; the service stops the streams and
     *  confirms. Resume is NEVER automatic. */
    fun pauseForPrivacy(kind: String) {
        val current = _status.value
        if (current.state != LiveState.LIVE) return
        _status.value = current.copy(
            state = LiveState.PRIVACY_PAUSED,
            privacyKind = kind,
        )
        LiveStreamService.INSTANCE?.pauseForPrivacy(kind)
    }

    /** SL-13: resumes a privacy-paused stream. The Live tab
     *  confirm-gates this (a new public act). The service
     *  re-starts the streams on the same endpoints; the same
     *  broadcast continues if the pause was short (~1–2 min). */
    fun resumeLive(context: Context) {
        if (_status.value.state != LiveState.PRIVACY_PAUSED) return
        _status.value = _status.value.copy(
            state = LiveState.PREPARING,
            privacyKind = "",
        )
        val intent = Intent(context, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_RESUME
        }
        runCatching { context.startService(intent) }
    }

    /** Camera mode only: switches front/back while live. */
    fun switchCamera(context: Context) {
        if (_status.value.state != LiveState.LIVE) return
        if (_status.value.settings.source != LiveVideoSource.CAMERA) return
        val intent = Intent(context, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_SWITCH_CAMERA
        }
        runCatching { context.startService(intent) }
    }

    /** Service-side status updates (same module — internal). */
    internal fun updateStatus(status: LiveStatus) {
        _status.value = status
    }

    // ---- Settings (plain prefs; keys are NEVER here) ----

    private const val SETTINGS_FILE = "jarvis_live_settings"
    private const val KEY_RESOLUTION_1080P = "resolution_1080p"
    private const val KEY_SOURCE = "source"
    private const val KEY_FRONT_CAMERA = "front_camera"
    private const val KEY_MIC_IN_STREAM = "mic_in_stream"
    private const val KEY_DESTINATIONS = "destinations"
    private const val KEY_ELIGIBLE = "eligible"
    private const val KEY_CHAT_ID = "chat_id"
    private const val KEY_AUTO_REPLY = "auto_reply"
    private const val KEY_INSTAGRAM_URL = "instagram_server_url"

    fun loadSettings(context: Context): LiveSettings {
        val prefs = runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
        }.getOrNull() ?: return LiveSettings()
        val source = runCatching {
            LiveVideoSource.valueOf(prefs.getString(KEY_SOURCE, "SCREEN") ?: "SCREEN")
        }.getOrDefault(LiveVideoSource.SCREEN)
        return LiveSettings(
            use1080p = prefs.getBoolean(KEY_RESOLUTION_1080P, false),
            source = source,
            frontCamera = prefs.getBoolean(KEY_FRONT_CAMERA, true),
            micInStream = prefs.getBoolean(KEY_MIC_IN_STREAM, false),
        )
    }

    fun saveSettings(context: Context, settings: LiveSettings) {
        runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_RESOLUTION_1080P, settings.use1080p)
                .putString(KEY_SOURCE, settings.source.name)
                .putBoolean(KEY_FRONT_CAMERA, settings.frontCamera)
                .putBoolean(KEY_MIC_IN_STREAM, settings.micInStream)
                .apply()
        }
    }

    fun loadDestinations(context: Context): Set<LiveDestination> {
        val csv = runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .getString(KEY_DESTINATIONS, "YOUTUBE") ?: "YOUTUBE"
        }.getOrDefault("YOUTUBE")
        return parseDestinations(csv).ifEmpty { setOf(LiveDestination.YOUTUBE) }
    }

    fun loadEligible(context: Context): Set<LiveDestination> {
        val csv = runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .getString(KEY_ELIGIBLE, "") ?: ""
        }.getOrDefault("")
        return parseDestinations(csv)
    }

    fun saveDestinations(
        context: Context,
        destinations: Set<LiveDestination>,
        eligible: Set<LiveDestination>,
    ) {
        runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DESTINATIONS, destinations.joinToString(",") { it.name })
                .putString(KEY_ELIGIBLE, eligible.joinToString(",") { it.name })
                .apply()
        }
    }

    fun loadChatId(context: Context): String {
        return runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .getString(KEY_CHAT_ID, "") ?: ""
        }.getOrDefault("")
    }

    /** 2.4.4 N2 pure faisla: saved haan ho tabhi ON;
     *  pehli baar (saved nahi) ya load-fail = OFF
     *  (fail-closed, band kiya ON nahi dikhega). */
    fun autoReplyLoadFaisla(
        hasSaved: Boolean,
        saved: Boolean
    ): Boolean = hasSaved && saved

    fun loadAutoReply(context: Context): Boolean {
        return runCatching {
            val prefs = context.getSharedPreferences(
                SETTINGS_FILE, Context.MODE_PRIVATE)
            autoReplyLoadFaisla(
                prefs.contains(KEY_AUTO_REPLY),
                prefs.getBoolean(KEY_AUTO_REPLY, false))
        }.getOrDefault(false)
    }

    fun loadInstagramUrl(context: Context): String {
        return runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .getString(KEY_INSTAGRAM_URL, "") ?: ""
        }.getOrDefault("")
    }

    fun saveChatConfig(context: Context, chatId: String, autoReply: Boolean, instagramUrl: String) {
        runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_CHAT_ID, chatId.trim())
                .putBoolean(KEY_AUTO_REPLY, autoReply)
                .putString(KEY_INSTAGRAM_URL, instagramUrl.trim())
                .apply()
        }
    }

    private fun saveFullConfig(context: Context, config: PendingLiveConfig) {
        saveSettings(context, config.settings)
        saveDestinations(context, config.destinations, loadEligible(context))
        saveChatConfig(context, config.chatId, config.autoReply, config.instagramServerUrl)
    }

    private fun parseDestinations(csv: String): Set<LiveDestination> {
        return csv.split(",").mapNotNull { token ->
            runCatching { LiveDestination.valueOf(token.trim()) }.getOrNull()
        }.toSet()
    }
}
