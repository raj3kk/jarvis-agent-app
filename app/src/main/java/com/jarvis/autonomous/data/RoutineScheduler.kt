package com.jarvis.autonomous.data

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.jarvis.autonomous.service.JarvisForegroundService
import kotlinx.coroutines.tasks.await

/**
 * 1.42.0 (N5 routines — cat-saved-routines): arms and disarms a
 * routine's trigger. TIME triggers ride LocalScheduler (exact
 * alarms — the same mechanism as the reminders skill, so boot
 * re-arm, at-most-once claims and the backstop due-check all
 * apply unchanged). LOCATION triggers ride GeofencingClient
 * (hardware geofence, no polling). EVENT triggers need no arming
 * — [BatteryLowReceiver] checks the store on each broadcast.
 *
 * Boot: [rearmAll] is called from BootCompletedReceiver. TIME
 * routines are re-derived from `triggerRaw` with the CURRENT
 * device timezone offset (travel updates the UTC cron);
 * LOCATION geofences are re-added (Android clears them on
 * reboot). One-shot routines that already fired are never
 * re-armed (runRoutine disables them after firing).
 *
 * A firing re-enters the engine through the routine-run marker
 * (FGS ACTION_TEXT_COMMAND — exactly the alarm path), never by
 * calling the engine directly: the FGS is the single choke
 * point for commands, and a receiver must not assume the engine
 * is alive.
 */
object RoutineScheduler {

    sealed interface ArmResult {
        /** The routine with its scheduler/geofence id filled in (persisted by the caller). */
        data class Armed(val routine: RoutineStore.Routine) : ArmResult
        /** The location permission is missing — the engine asks for it at creation. */
        data class NeedsPermission(val message: String) : ArmResult
        /** Human-readable failure (never a crash). */
        data class Error(val message: String) : ArmResult
    }

    /** Arm one routine's trigger. TIME is synchronous (LocalScheduler); LOCATION awaits the geofence add. */
    suspend fun arm(context: Context, routine: RoutineStore.Routine): ArmResult {
        if (!routine.enabled) return ArmResult.Error("Routine '${routine.name}' band hai — pehle on karo.")
        val marker = RoutineStore.ROUTINE_RUN_MARKER + routine.id
        return when (routine.triggerKind) {
            RoutineStore.TriggerKind.TIME -> {
                val result = if (routine.cronExpr != null) {
                    LocalScheduler.createCron(context, marker, routine.cronExpr, RoutineStore.schedulerLabel(routine))
                } else if (routine.oneShotAtMs != null) {
                    LocalScheduler.createOneShot(context, marker, routine.oneShotAtMs, RoutineStore.schedulerLabel(routine))
                } else {
                    return ArmResult.Error("Routine '${routine.name}' ka time trigger khaali hai.")
                }
                when (result) {
                    is LocalScheduler.ScheduleResult.Ok -> ArmResult.Armed(routine.copy(schedulerJobId = result.job.id))
                    is LocalScheduler.ScheduleResult.Err -> ArmResult.Error("Routine '${routine.name}' ka alarm nahi lag paya — ${result.message}")
                }
            }
            RoutineStore.TriggerKind.LOCATION -> {
                val lat = routine.latitude
                val lng = routine.longitude
                if (lat == null || lng == null) {
                    return ArmResult.Error("Routine '${routine.name}' ki location resolve nahi hui — coordinates ya ghar ka address dobara do.")
                }
                if (!hasLocationPermission(context)) {
                    return ArmResult.NeedsPermission("Location routine ke liye location permission chahiye — allow karo to routine ban jayegi.")
                }
                val requestId = RoutineStore.geofenceRequestId(routine.id)
                val geofence = Geofence.Builder()
                    .setRequestId(requestId)
                    .setCircularRegion(lat, lng, routine.radiusM.toFloat())
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(
                        Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT
                    )
                    .build()
                val request = GeofencingRequest.Builder()
                    .addGeofence(geofence)
                    .setInitialTrigger(0)
                    .build()
                val added = runCatching {
                    geofencingClient(context).addGeofences(request, geofencePendingIntent(context, routine.id)).await()
                }.isSuccess
                if (!added) {
                    return ArmResult.Error("Routine '${routine.name}' ka geofence nahi lag paya — location on karke dobara koshish karo.")
                }
                ArmResult.Armed(routine.copy(geofenceRequestId = requestId))
            }
            RoutineStore.TriggerKind.EVENT -> ArmResult.Armed(routine)
        }
    }

    /** Disarm one routine's trigger (cancel the alarm / remove the geofence). Never throws. */
    fun disarm(context: Context, routine: RoutineStore.Routine) {
        routine.schedulerJobId?.let { jobId ->
            runCatching { LocalScheduler.cancelScheduled(context, jobId) }
        }
        routine.geofenceRequestId?.let { requestId ->
            runCatching {
                geofencingClient(context).removeGeofences(listOf(requestId))
                    .addOnFailureListener {
                        JarvisStateRepository.addDiagnostic(
                            "routine", "GEOFENCE_REMOVE_FAILED",
                            "routine=${routine.id} — geofence remove fail hua (${it.javaClass.simpleName})"
                        )
                    }
            }
        }
    }

    /**
     * Boot re-arm (called from BootCompletedReceiver.onReceive —
     * synchronous, so the geofence adds are fire-and-forget with
     * a failure diagnostic). TIME routines are re-derived from
     * `triggerRaw` with the current offset (travel updates the
     * UTC cron); LOCATION geofences are re-added; EVENT routines
     * need nothing. Fired one-shots and disabled routines are
     * skipped. Never throws.
     */
    fun rearmAll(context: Context) {
        val now = System.currentTimeMillis()
        val offset = RoutineStore.deviceTzOffsetMinutes(now)
        val routines = RoutineStore.load(context)
        var changed = false
        val updated = routines.map { routine ->
            if (!routine.enabled) return@map routine
            if (routine.triggerKind == RoutineStore.TriggerKind.TIME && routine.oneShotAtMs != null && routine.runCount > 0) {
                return@map routine
            }
            when (routine.triggerKind) {
                RoutineStore.TriggerKind.TIME -> {
                    val parsed = RoutineStore.parseTrigger(routine.triggerRaw, now, offset) ?: return@map routine
                    val time = parsed.time ?: return@map routine
                    val refreshed = routine.copy(cronExpr = time.cronExpr, oneShotAtMs = time.oneShotAtMs)
                    routine.schedulerJobId?.let { runCatching { LocalScheduler.cancelScheduled(context, it) } }
                    val marker = RoutineStore.ROUTINE_RUN_MARKER + routine.id
                    val result = if (refreshed.cronExpr != null) {
                        LocalScheduler.createCron(context, marker, refreshed.cronExpr, RoutineStore.schedulerLabel(refreshed))
                    } else if (refreshed.oneShotAtMs != null) {
                        LocalScheduler.createOneShot(context, marker, refreshed.oneShotAtMs, RoutineStore.schedulerLabel(refreshed))
                    } else {
                        null
                    }
                    val armed = (result as? LocalScheduler.ScheduleResult.Ok)?.job?.id
                    if (armed != null) {
                        changed = true
                        refreshed.copy(schedulerJobId = armed)
                    } else {
                        refreshed.copy(schedulerJobId = null)
                    }
                }
                RoutineStore.TriggerKind.LOCATION -> {
                    val lat = routine.latitude
                    val lng = routine.longitude
                    if (lat == null || lng == null || !hasLocationPermission(context)) return@map routine
                    val requestId = RoutineStore.geofenceRequestId(routine.id)
                    val geofence = Geofence.Builder()
                        .setRequestId(requestId)
                        .setCircularRegion(lat, lng, routine.radiusM.toFloat())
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
                        geofencingClient(context).addGeofences(request, geofencePendingIntent(context, routine.id))
                            .addOnFailureListener {
                                JarvisStateRepository.addDiagnostic(
                                    "routine", "GEOFENCE_REARM_FAILED",
                                    "routine=${routine.id} — boot par geofence dobara nahi lag paya (${it.javaClass.simpleName})"
                                )
                            }
                    }
                    changed = true
                    routine.copy(geofenceRequestId = requestId)
                }
                RoutineStore.TriggerKind.EVENT -> routine
            }
        }
        if (changed) RoutineStore.save(context, updated)
    }

    /** True when fine or coarse location is granted (geofencing works on either; fine is preferred). */
    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    private fun geofencingClient(context: Context): GeofencingClient =
        LocationServices.getGeofencingClient(context.applicationContext)

    private fun geofencePendingIntent(context: Context, routineId: String): PendingIntent {
        val intent = Intent(context.applicationContext, GeofenceReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(
            context.applicationContext,
            routineId.hashCode(),
            intent,
            flags
        )
    }

    /** Start the FGS with the routine-run marker (the single choke point — same as the alarm path). */
    private fun fireRoutine(context: Context, routineId: String) {
        val appContext = context.applicationContext
        val svc = Intent(appContext, JarvisForegroundService::class.java).apply {
            action = JarvisForegroundService.ACTION_TEXT_COMMAND
            putExtra(
                JarvisForegroundService.EXTRA_COMMAND_TEXT,
                RoutineStore.ROUTINE_RUN_MARKER + routineId
            )
        }
        runCatching {
            ContextCompat.startForegroundService(appContext, svc)
        }.onFailure {
            runCatching {
                JarvisStateRepository.addDiagnostic(
                    "routine", "ROUTINE_START_FAILED",
                    "routine=$routineId — firing par FGS start deny hua (${it.javaClass.simpleName})"
                )
            }
        }
    }

    /**
     * Geofence transition receiver (manifest-registered, not
     * exported — only this app's GeofencingClient targets it).
     * Fires each matching enabled routine whose transition
     * (enter/exit) matches the event.
     */
    class GeofenceReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val event = GeofencingEvent.fromIntent(intent) ?: return
            if (event.hasError()) {
                runCatching {
                    JarvisStateRepository.addDiagnostic(
                        "routine", "GEOFENCE_ERROR",
                        "geofence event error ${event.errorCode}"
                    )
                }
                return
            }
            val transition = event.geofenceTransition
            if (transition != Geofence.GEOFENCE_TRANSITION_ENTER &&
                transition != Geofence.GEOFENCE_TRANSITION_EXIT
            ) return
            val routines = RoutineStore.load(context.applicationContext)
            for (geofence in event.triggeringGeofences ?: return) {
                val routineId = geofence.requestId.removePrefix("routine-geofence-")
                val routine = routines.firstOrNull { it.id == routineId } ?: continue
                if (!routine.enabled) continue
                if (routine.triggerKind != RoutineStore.TriggerKind.LOCATION) continue
                if (routine.transitionEnter && transition != Geofence.GEOFENCE_TRANSITION_ENTER) continue
                if (!routine.transitionEnter && transition != Geofence.GEOFENCE_TRANSITION_EXIT) continue
                fireRoutine(context, routine.id)
            }
        }
    }

    /**
     * Battery-low receiver (manifest-registered for the system
     * ACTION_BATTERY_LOW broadcast — a protected broadcast only
     * the system can send; exempt from the background implicit-
     * broadcast restriction). Fires each enabled battery-low
     * routine, at most once per hour per routine (the broadcast
     * can repeat while the battery stays low).
     */
    class BatteryLowReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BATTERY_LOW) return
            val now = System.currentTimeMillis()
            val appContext = context.applicationContext
            for (routine in RoutineStore.load(appContext)) {
                if (!routine.enabled) continue
                if (routine.triggerKind != RoutineStore.TriggerKind.EVENT) continue
                if (routine.eventKind != RoutineStore.EVENT_BATTERY_LOW) continue
                val last = routine.lastRunMs
                if (last != null && now - last < 60L * 60 * 1000) continue
                fireRoutine(appContext, routine.id)
            }
        }
    }
}
