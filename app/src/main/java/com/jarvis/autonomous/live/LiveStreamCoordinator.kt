package com.jarvis.autonomous.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 1.37.0 (YouTube Live v1) — the single hub the Live tab and
 * [LiveStreamService] share. The UI collects [status]; the
 * service reports through [updateStatus]; MainActivity wires the
 * screen-capture consent launcher here.
 *
 * Flow (Android 14 rule: the capture intent MUST be launched
 * before the mediaProjection foreground service starts):
 *   Live tab Go Live (after the confirm gate) ->
 *   [requestGoLive] checks the key + state, stores the pending
 *   settings, launches the system consent dialog ->
 *   MainActivity's launcher result -> [onProjectionResult] ->
 *   starts [LiveStreamService] with the result -> the service
 *   calls getMediaProjection, prepares the stream and pushes
 *   RTMPS to YouTube.
 *
 * The coordinator NEVER holds a stream key or an RTMP URL — only
 * the picture settings and the projection result (which the
 * service consumes once). The key lives only in
 * [LiveStreamKeyStore] (encrypted) and in the service's memory
 * while live.
 */
object LiveStreamCoordinator {

    private val _status = MutableStateFlow(LiveStatus.IDLE)
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    /** Set by MainActivity in onCreate: launches the system
     *  screen-capture consent dialog (MediaProjectionManager
     *  .createScreenCaptureIntent). */
    var launchProjectionIntent: (() -> Unit)? = null

    @Volatile
    private var pendingSettings: LiveSettings = LiveSettings()

    sealed class GoLiveCheck {
        /** Consent dialog launched; the service starts on result. */
        object Ready : GoLiveCheck()
        /** No stream key saved yet — the Live tab must ask for it. */
        object NoKey : GoLiveCheck()
        /** Already live / preparing / reconnecting. */
        object AlreadyLive : GoLiveCheck()
        /** MainActivity has not bound the consent launcher yet. */
        object NoLauncher : GoLiveCheck()
    }

    fun requestGoLive(context: Context, settings: LiveSettings): GoLiveCheck {
        when (_status.value.state) {
            LiveState.LIVE, LiveState.PREPARING, LiveState.RECONNECTING ->
                return GoLiveCheck.AlreadyLive
            else -> {}
        }
        if (!LiveStreamKeyStore.has(context)) return GoLiveCheck.NoKey
        val launch = launchProjectionIntent ?: return GoLiveCheck.NoLauncher
        pendingSettings = settings
        saveSettings(context, settings)
        _status.value = LiveStatus(LiveState.PREPARING, settings = settings)
        launch()
        return GoLiveCheck.Ready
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
        val intent = Intent(context, LiveStreamService::class.java).apply {
            action = LiveStreamService.ACTION_START
            putExtra(LiveStreamService.EXTRA_RESULT_CODE, resultCode)
            putExtra(LiveStreamService.EXTRA_RESULT_DATA, data)
            putExtra(LiveStreamService.EXTRA_USE_1080P, pendingSettings.use1080p)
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

    /** Service-side status updates (same module — internal). */
    internal fun updateStatus(status: LiveStatus) {
        _status.value = status
    }

    // ---- Picture settings (plain prefs; not a secret) ----

    private const val SETTINGS_FILE = "jarvis_live_settings"
    private const val KEY_RESOLUTION_1080P = "resolution_1080p"

    fun loadSettings(context: Context): LiveSettings {
        val use1080p = runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .getBoolean(KEY_RESOLUTION_1080P, false)
        }.getOrDefault(false)
        return LiveSettings(use1080p = use1080p)
    }

    fun saveSettings(context: Context, settings: LiveSettings) {
        runCatching {
            context.getSharedPreferences(SETTINGS_FILE, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_RESOLUTION_1080P, settings.use1080p).apply()
        }
    }
}
