package com.jarvis.autonomous.data

import android.Manifest
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.jarvis.autonomous.service.JarvisForegroundService

/**
 * 1.83.0-PRO (vc148) — context triggers, event-based only.
 *
 * No polling anywhere: screen/power/Wi-Fi/Bluetooth arrive as
 * system broadcasts to a runtime receiver registered once by
 * the foreground service (screen broadcasts cannot be manifest
 * receivers on modern Android), geofences ride
 * GeofencingClient hardware events, battery-low is the system
 * protected broadcast. A matching event passes the budget gate
 * (cooldown + per-automation daily cap + global daily cap —
 * [AutomationNeev.shouldFire]) and then re-enters the engine
 * through the SAME automation-run marker an alarm firing uses,
 * so every TRIGGER gate applies unchanged.
 *
 * Honest limits: a named Wi-Fi SSID is only readable when
 * Android exposes it (location permission); when it reads
 * "<unknown ssid>" a named-Wi-Fi automation does not fire on a
 * guess — blank-match (any Wi-Fi) still works. Bluetooth
 * device names likewise need the connect permission; without
 * it only blank-match fires.
 */
object ContextTriggerEngine {

    @Volatile
    private var registered = false

    /** Register the runtime event receiver once (called from the FGS onCreate). */
    fun registerRuntimeReceiver(context: Context) {
        if (registered) return
        registered = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_LOW)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.applicationContext.registerReceiver(
                    EventReceiver(), filter, Context.RECEIVER_NOT_EXPORTED
                )
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.applicationContext.registerReceiver(EventReceiver(), filter)
            }
        }.onFailure {
            registered = false
            JarvisStateRepository.addDiagnostic(
                "automation", "CONTEXT_RECEIVER_FAILED",
                "context trigger receiver register nahi hua (${it.javaClass.simpleName})"
            )
        }
    }

    /** Arm one context automation (geofence add; other kinds need no arming). */
    fun arm(context: Context, automation: AutomationStore.Automation) {
        val spec = AutomationNeev.ContextSpec.decode(automation.contextSpec) ?: return
        if (spec.kind != AutomationNeev.ContextKind.GEOFENCE_ENTER &&
            spec.kind != AutomationNeev.ContextKind.GEOFENCE_EXIT
        ) return
        val lat = spec.latitude ?: return
        val lng = spec.longitude ?: return
        if (!hasLocationPermission(context)) {
            JarvisStateRepository.addDiagnostic(
                "automation", "GEOFENCE_NO_PERMISSION",
                "automation=${automation.id} — location permission nahi, geofence nahi laga"
            )
            return
        }
        val geofence = Geofence.Builder()
            .setRequestId(geofenceRequestId(automation.id))
            .setCircularRegion(lat, lng, spec.radiusM.toFloat())
            .setExpirationDuration(Geofence.NEVER_EXPIRE)
            .setTransitionTypes(
                Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT
            )
            .build()
        val request = GeofencingRequest.Builder()
            .addGeofence(geofence)
            .setInitialTrigger(0)
            .build()
        runCatching {
            geofencingClient(context).addGeofences(request, geofencePendingIntent(context, automation.id))
                .addOnFailureListener {
                    JarvisStateRepository.addDiagnostic(
                        "automation", "GEOFENCE_ARM_FAILED",
                        "automation=${automation.id} — geofence nahi laga (${it.javaClass.simpleName})"
                    )
                }
        }
    }

    /** Disarm one context automation (geofence remove). Never throws. */
    fun disarm(context: Context, automation: AutomationStore.Automation) {
        runCatching {
            geofencingClient(context).removeGeofences(listOf(geofenceRequestId(automation.id)))
        }
    }

    /** Boot / package-replaced re-arm of every enabled geofence automation. */
    fun rearmAll(context: Context) {
        AutomationStore.list(context)
            .filter { it.enabled && it.triggerKind == "context" }
            .forEach { arm(context, it) }
    }

    fun geofenceRequestId(automationId: String): String = "automation-geofence-$automationId"

    private fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    private fun geofencingClient(context: Context): GeofencingClient =
        LocationServices.getGeofencingClient(context.applicationContext)

    private fun geofencePendingIntent(context: Context, automationId: String): PendingIntent {
        val intent = Intent(context.applicationContext, GeofenceReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(
            context.applicationContext, automationId.hashCode(), intent, flags
        )
    }

    /** Current Wi-Fi SSID when Android exposes it, else null (never a guess). */
    fun currentSsid(context: Context): String? = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val ssid = wifi?.connectionInfo?.ssid?.trim()?.trim('"')
        ssid?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    }.getOrNull()

    /**
     * One event happened: fire every matching enabled context
     * automation that passes the budget gate. [matchValue] is
     * the SSID / device name when readable.
     */
    fun onEvent(context: Context, kind: AutomationNeev.ContextKind, matchValue: String?) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val dayStart = AutomationNeev.dayStartMs(now, AutomationScheduler.deviceTzOffsetMinutes())
        val all = AutomationStore.list(appContext)
        var globalRunsToday = all.sumOf { a -> a.runs.count { it.startedAtMs >= dayStart } }
        for (automation in all) {
            if (automation.triggerKind != "context") continue
            val spec = AutomationNeev.ContextSpec.decode(automation.contextSpec) ?: continue
            if (spec.kind != kind) continue
            if (spec.match.isNotBlank()) {
                // Named match needs a readable value — no guessing.
                if (matchValue.isNullOrBlank()) continue
                // 1.84.0 (vc149): notification/app/calendar kinds
                // par keyword substring match; baaki par exact.
                val substringKinds = setOf(
                    AutomationNeev.ContextKind.APP_FOREGROUND,
                    AutomationNeev.ContextKind.NOTIFICATION,
                    AutomationNeev.ContextKind.CALENDAR_START,
                    AutomationNeev.ContextKind.CALENDAR_END,
                    AutomationNeev.ContextKind.SMS_NOTIFICATION,
                    AutomationNeev.ContextKind.CALL_NOTIFICATION
                )
                val matched = if (spec.kind in substringKinds) {
                    matchValue.contains(spec.match, ignoreCase = true)
                } else {
                    matchValue.equals(spec.match, ignoreCase = true)
                }
                if (!matched) continue
            }
            when (val decision = AutomationNeev.shouldFire(automation, now, globalRunsToday, dayStart)) {
                is AutomationNeev.FireDecision.Skip -> {
                    JarvisStateRepository.addDiagnostic(
                        "automation", "CONTEXT_SKIP",
                        "automation='${automation.name}' event=${kind.id} skip=${decision.reason}"
                    )
                }
                AutomationNeev.FireDecision.Fire -> {
                    globalRunsToday++
                    fireAutomation(appContext, automation.id)
                }
            }
        }
    }

    /** Re-enter the engine through the run marker (same choke point as alarms). */
    fun fireAutomation(context: Context, automationId: String) {
        val appContext = context.applicationContext
        val svc = Intent(appContext, JarvisForegroundService::class.java).apply {
            action = JarvisForegroundService.ACTION_TEXT_COMMAND
            putExtra(
                JarvisForegroundService.EXTRA_COMMAND_TEXT,
                AutomationStore.AUTOMATION_RUN_MARKER + automationId
            )
        }
        runCatching {
            ContextCompat.startForegroundService(appContext, svc)
        }.onFailure {
            JarvisStateRepository.addDiagnostic(
                "automation", "CONTEXT_START_FAILED",
                "automation=$automationId — event par FGS start deny hua (${it.javaClass.simpleName})"
            )
        }
    }

    /** Runtime event receiver (screen/power/Wi-Fi/BT/battery). */
    class EventReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val appContext = context.applicationContext
            when (intent.action) {
                Intent.ACTION_SCREEN_ON ->
                    onEvent(appContext, AutomationNeev.ContextKind.SCREEN_ON, null)
                Intent.ACTION_SCREEN_OFF ->
                    onEvent(appContext, AutomationNeev.ContextKind.SCREEN_OFF, null)
                Intent.ACTION_USER_PRESENT ->
                    onEvent(appContext, AutomationNeev.ContextKind.SCREEN_UNLOCK, null)
                Intent.ACTION_POWER_CONNECTED ->
                    onEvent(appContext, AutomationNeev.ContextKind.CHARGER_CONNECTED, null)
                Intent.ACTION_POWER_DISCONNECTED ->
                    onEvent(appContext, AutomationNeev.ContextKind.CHARGER_DISCONNECTED, null)
                Intent.ACTION_BATTERY_LOW ->
                    onEvent(appContext, AutomationNeev.ContextKind.BATTERY_LOW, null)
                WifiManager.NETWORK_STATE_CHANGED_ACTION -> {
                    val ssid = currentSsid(appContext)
                    if (ssid != null) {
                        onEvent(appContext, AutomationNeev.ContextKind.WIFI_CONNECTED, ssid)
                    } else {
                        onEvent(appContext, AutomationNeev.ContextKind.WIFI_DISCONNECTED, null)
                    }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val name = runCatching {
                        @Suppress("DEPRECATION")
                        (intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice)?.name
                    }.getOrNull()
                    onEvent(appContext, AutomationNeev.ContextKind.BT_CONNECTED, name)
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val name = runCatching {
                        @Suppress("DEPRECATION")
                        (intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) as? BluetoothDevice)?.name
                    }.getOrNull()
                    onEvent(appContext, AutomationNeev.ContextKind.BT_DISCONNECTED, name)
                }
            }
        }
    }

    /** Geofence transition receiver (manifest, not exported). */
    class GeofenceReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val event = GeofencingEvent.fromIntent(intent) ?: return
            if (event.hasError()) return
            val kind = when (event.geofenceTransition) {
                Geofence.GEOFENCE_TRANSITION_ENTER -> AutomationNeev.ContextKind.GEOFENCE_ENTER
                Geofence.GEOFENCE_TRANSITION_EXIT -> AutomationNeev.ContextKind.GEOFENCE_EXIT
                else -> return
            }
            // Only automations whose own geofence triggered may fire.
            val triggeredIds = (event.triggeringGeofences ?: return)
                .map { it.requestId.removePrefix("automation-geofence-") }
                .toSet()
            val appContext = context.applicationContext
            val now = System.currentTimeMillis()
            val dayStart = AutomationNeev.dayStartMs(now, AutomationScheduler.deviceTzOffsetMinutes())
            val all = AutomationStore.list(appContext)
            var globalRunsToday = all.sumOf { a -> a.runs.count { it.startedAtMs >= dayStart } }
            for (automation in all) {
                if (automation.id !in triggeredIds) continue
                val spec = AutomationNeev.ContextSpec.decode(automation.contextSpec) ?: continue
                if (spec.kind != kind) continue
                if (AutomationNeev.shouldFire(automation, now, globalRunsToday, dayStart)
                    is AutomationNeev.FireDecision.Fire
                ) {
                    globalRunsToday++
                    fireAutomation(appContext, automation.id)
                }
            }
        }
    }
}
