package com.jarvis.autonomous.service

/**
 * 1.22.0 + 1.36.6: classifies a foreground-service start failure —
 * the decision point that breaks the launch-bounce loop. A match
 * must NOT rethrow out of JarvisForegroundService.onCreate: the
 * service survives without foreground state and the mic restore
 * retries on the next open. Any other exception keeps the 1.4.2
 * crash behaviour (record + rethrow). Pure function (JVM unit
 * test seam — no Android runtime).
 *
 * 1.22.0 rule: a foregroundServiceType IllegalArgumentException
 * (the 2026-11-25 report: "foregroundServiceType 0x40000000 is
 * not a subset of foregroundServiceType attribute 0x00000000").
 *
 * 1.36.6 widening: the Android 14 none-prohibition —
 * InvalidForegroundServiceTypeException ("Starting FGS with type
 * none callerApp=... targetSDK=34 has been prohibited", the
 * 2026-12-08 launch-bounce report). Verified via javap on the
 * android-34 android.jar, that exception extends
 * ForegroundServiceTypeException (NOT IllegalArgumentException)
 * and its message contains no "foregroundServiceType", so the
 * 1.22.0 check missed it on BOTH counts and onCreate would
 * rethrow it into a crash loop. Two extra rules close the hole:
 * the exception family name (any class whose simple name
 * contains "ForegroundServiceType"), and the none-prohibition
 * message (contains "type none" AND "FGS").
 */
internal fun isForegroundServiceTypeError(e: Exception): Boolean {
    if (e is IllegalArgumentException &&
        e.message?.contains("foregroundServiceType") == true
    ) return true
    if (e.javaClass.simpleName.contains("ForegroundServiceType")) return true
    val msg = e.message ?: return false
    return msg.contains("type none") && msg.contains("FGS")
}
