package com.jarvis.autonomous.shell

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import com.jarvis.autonomous.data.JarvisStateRepository

/**
 * 1.65.0-PRO (vc 130) — Mika §5.4 (second use of the grant):
 * wireless-debugging restore.
 *
 * On boot + on Wi-Fi-connected, if paired and the user allowed
 * auto-restore, write the Global wireless-debugging setting back
 * ON (via the granted WRITE_SECURE_SETTINGS — no shell needed),
 * then reconnect to adbd and restart the helper (no new
 * pairing code — Mika's "Turn on Wireless debugging
 * automatically" + "Restore after restart", both ON by default
 * in Mika; Jarvis defaults them ON after the user approves the
 * restore in the wizard, with a visible toggle on the Phone
 * Control tab). If Wi-Fi is off or it is a new network (I-12),
 * the restore waits and the status page says why.
 *
 * Best-effort, honestly reported: every attempt writes a
 * diagnostic; a failed restore never claims success.
 */
object WirelessDebugRestore {

    /** The Global setting for wireless debugging (hidden name, read/write via the public API). */
    const val SETTING_ADB_WIFI_ENABLED = "adb_wifi_enabled"

    /** The Global setting holding the wireless-debugging port (read-only, best-effort). */
    const val SETTING_ADB_WIFI_PORT = "adb_wifi_port"

    /** True when the phone is on Wi-Fi (restore needs Wi-Fi — mobile data cannot re-enable wireless debugging). */
    fun isOnWifi(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /** True when wireless debugging is currently ON (the Global setting). */
    fun isWirelessDebuggingOn(context: Context): Boolean = runCatching {
        Settings.Global.getInt(context.contentResolver, SETTING_ADB_WIFI_ENABLED, 0) == 1
    }.getOrDefault(false)

    /** The system-reported wireless-debugging port (-1 when unknown). */
    fun reportedPort(context: Context): Int = runCatching {
        Settings.Global.getInt(context.contentResolver, SETTING_ADB_WIFI_PORT, -1)
    }.getOrDefault(-1)

    sealed interface RestoreResult {
        /** Wireless debugging is ON and the helper is alive. */
        data object Ready : RestoreResult
        /** Turned ON + helper restarted (or already alive). */
        data object Restored : RestoreResult
        /** Waiting: Wi-Fi is off / new network / not paired — the status page says why. */
        data class Waiting(val reason: String) : RestoreResult
        /** Tried and failed — the exact reason, never a generic error. */
        data class Failed(val reason: String) : RestoreResult
    }

    /**
     * Attempt the restore. [paired] = the user completed the
     * one-time pairing; [restoreAllowed] = the user approved
     * auto-restore in the wizard; [grantHeld] = the watchdog
     * grant verified (the setting write needs it);
     * [startHelper] restarts the helper (the caller supplies
     * the transport — Shizuku or direct ADB).
     */
    suspend fun attempt(
        context: Context,
        paired: Boolean,
        restoreAllowed: Boolean,
        grantHeld: Boolean,
        startHelper: suspend () -> Boolean
    ): RestoreResult {
        if (!paired) return RestoreResult.Waiting("not paired — Phone Control wizard se ek baar pair karo")
        if (!restoreAllowed) return RestoreResult.Waiting("auto-restore OFF hai — Phone Control se ON karo")
        if (!isOnWifi(context)) {
            return RestoreResult.Waiting("Wi-Fi OFF hai — helper dobara tabhi aayega jab Wi-Fi ON ho")
        }
        if (isWirelessDebuggingOn(context)) {
            val alive = HelperProcess.ping()
            if (alive) return RestoreResult.Ready
            val started = runCatching { startHelper() }.getOrDefault(false)
            return if (started) RestoreResult.Restored
            else RestoreResult.Failed("wireless debugging ON hai, lekin helper restart nahi hua")
        }
        if (!grantHeld) {
            return RestoreResult.Failed("watchdog grant nahi hai — setting wapas ON karne ke liye grant chahiye (wizard se dobara grant karo)")
        }
        val written = runCatching {
            Settings.Global.putInt(context.contentResolver, SETTING_ADB_WIFI_ENABLED, 1)
        }.getOrDefault(false)
        if (!written) {
            return RestoreResult.Failed("wireless debugging setting likhi nahi gayi (grant verify karo)")
        }
        JarvisStateRepository.addDiagnostic(
            "phone-control", "WIFI_RESTORE",
            "Wireless debugging khud ON kar diya (grant se) — helper restart ho raha hai"
        )
        val started = runCatching { startHelper() }.getOrDefault(false)
        return if (started) RestoreResult.Restored
        else RestoreResult.Failed("wireless debugging ON hui, lekin helper restart nahi hua")
    }
}
