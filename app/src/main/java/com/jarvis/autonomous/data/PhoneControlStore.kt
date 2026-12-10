package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.65.0-PRO (vc 130) — Phone Control tab state (§6.1):
 * persisted pairing / helper / watchdog / seat state.
 *
 * Storage: a dedicated SharedPreferences file, JSON object
 * (the AutomationStore pattern). No secrets here — the IPC
 * token lives in memory only (HelperProcess), the ADB keypair
 * lives in the Android Keystore, the pairing code is never
 * stored. The cert fingerprint stored here is the release
 * signing cert's SHA-256 (public by nature — it is in every
 * APK signature; it is NOT a secret).
 */
object PhoneControlStore {

    private const val PREFS_NAME = "jarvis_phone_control"
    private const val KEY_STATE = "phone_control_state"

    /** Helper transport the user picked (auto = try Shizuku first, then direct ADB). */
    enum class HelperTransport { AUTO, WIRELESS, SHIZUKU }

    data class State(
        /** The one-time pairing completed (Shizuku wireless-debugging pairing). */
        val paired: Boolean = false,
        val pairedAtMs: Long = 0L,
        /** Last adbd port that worked (port discovery starts here). */
        val lastAdbPort: Int = -1,
        /** The release cert SHA-256 (for the helper launch line). */
        val certSha256: String = "",
        val helperTransport: HelperTransport = HelperTransport.AUTO,
        /** The helper was alive at the last check (a stale true is corrected by ping). */
        val helperAlive: Boolean = false,
        val helperDisplayId: Int = -1,
        val helperTrusted: Boolean = false,
        /** The watchdog grant verified (read-back). */
        val watchdogGrantHeld: Boolean = false,
        val watchdogGrantedAtMs: Long = 0L,
        /** The user approved wireless-debugging auto-restore in the wizard. */
        val wirelessRestoreEnabled: Boolean = false,
        /** Global pause (§4.1). */
        val paused: Boolean = false,
        /** Direct in-app ADB pairing is NOT available in 1.65.0 (SPAKE2 needs native BoringSSL — see C2). */
        val directPairingAvailable: Boolean = false,
        // 1.65.0 (Phone Seats): the seat state, written by the
        // engine on take/release so the tab shows the REAL queue
        // (holder label + waiting labels, "" when free/empty).
        // The engine is the writer; this screen only reads.
        val seatHolderLabel: String = "",
        val seatQueueLabels: List<String> = emptyList()
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("paired", paired)
            put("pairedAtMs", pairedAtMs)
            put("lastAdbPort", lastAdbPort)
            put("certSha256", certSha256)
            put("helperTransport", helperTransport.name)
            put("helperAlive", helperAlive)
            put("helperDisplayId", helperDisplayId)
            put("helperTrusted", helperTrusted)
            put("watchdogGrantHeld", watchdogGrantHeld)
            put("watchdogGrantedAtMs", watchdogGrantedAtMs)
            put("wirelessRestoreEnabled", wirelessRestoreEnabled)
            put("paused", paused)
            put("directPairingAvailable", directPairingAvailable)
            put("seatHolderLabel", seatHolderLabel)
            put("seatQueueLabels", JSONArray(seatQueueLabels))
        }

        companion object {
            fun fromJson(obj: JSONObject?): State {
                if (obj == null) return State()
                val transport = runCatching {
                    HelperTransport.valueOf(obj.optString("helperTransport", "AUTO"))
                }.getOrDefault(HelperTransport.AUTO)
                return State(
                    paired = obj.optBoolean("paired", false),
                    pairedAtMs = obj.optLong("pairedAtMs", 0L),
                    lastAdbPort = obj.optInt("lastAdbPort", -1),
                    certSha256 = obj.optString("certSha256", ""),
                    helperTransport = transport,
                    helperAlive = obj.optBoolean("helperAlive", false),
                    helperDisplayId = obj.optInt("helperDisplayId", -1),
                    helperTrusted = obj.optBoolean("helperTrusted", false),
                    watchdogGrantHeld = obj.optBoolean("watchdogGrantHeld", false),
                    watchdogGrantedAtMs = obj.optLong("watchdogGrantedAtMs", 0L),
                    wirelessRestoreEnabled = obj.optBoolean("wirelessRestoreEnabled", false),
                    paused = obj.optBoolean("paused", false),
                    directPairingAvailable = obj.optBoolean("directPairingAvailable", false),
                    seatHolderLabel = obj.optString("seatHolderLabel", ""),
                    seatQueueLabels = run {
                        val arr = obj.optJSONArray("seatQueueLabels")
                        val out = ArrayList<String>()
                        if (arr != null) {
                            for (i in 0 until arr.length()) out.add(arr.optString(i, ""))
                        }
                        out.filter { it.isNotBlank() }
                    }
                )
            }
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): State {
        val raw = prefs(context).getString(KEY_STATE, null) ?: return State()
        return runCatching { State.fromJson(JSONObject(raw)) }.getOrDefault(State())
    }

    fun save(context: Context, state: State) {
        prefs(context).edit().putString(KEY_STATE, state.toJson().toString()).apply()
    }

    /** The honest status line for the tab ("Not paired — foreground only" when pairing never completed). */
    fun statusLine(state: State): String = when {
        !state.paired -> "Not paired — foreground only (hidden display ke liye ek baar Wi-Fi pairing chahiye)"
        state.helperAlive && state.helperTrusted ->
            "Phone control ready hai — hidden display ${state.helperDisplayId} (trusted)"
        state.helperAlive ->
            "Helper alive hai, lekin display trusted nahi — hidden-display runs band hain"
        else -> "Paired hai, helper down hai — Wi-Fi ON karo aur Jarvis kholo"
    }
}
